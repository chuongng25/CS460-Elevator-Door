import Utilities.Message;
import Utilities.Protocol;
import Utilities.Topics;
import javafx.application.Platform;
import javafx.scene.Node;

import java.io.*;
import java.net.ConnectException;
import java.net.Socket;
import java.sql.SQLOutput;
import java.util.*;

public class CabinCalls
{
	/*
	Software Bus connection parts
	 */
	private final Socket socket;
	private final InputStream in;
	private final OutputStream out;
	private final boolean closed = false;
	private final Object lock = new Object(); //locks bus so only one request/reply at a time
	public static final int NUM_CARS = 4;
	public static final int NUM_FLOORS = 10;
	public static final int MIN_FLOOR = 1;
	public static final int MAX_FLOOR = NUM_FLOORS;
	private static final int RETRY_TIMEOUT = 5; //ms
	private static final int RETRY_ATTEMPTS = 5;

	/*
	Messages (T03 Catalog):
	subtopic: elevator # (1-4)
	payload byte 1 = floor # (1-10)
	in: Topics.CABIN_CALL
	out: Topics.CLEAR_BUTTONS
	 */
	private static final int PAYLOAD_FLOOR = 1;
	private final ArrayDeque<Integer>[] pendingCalls;
	private final boolean[][] lit;

	/*
	From T02 Passener Facing Devices Elevator Panel
	 */
	private final ElevatorPanelGUI[] gui;
	private final boolean[] keyInserted;
	private final boolean[] buzzerOn;

	/**
	 * Connects to the Software Bus, registers with it, and subscribes to CABIN_CALL
	 * for each cabin, then starts polling for button request
	 * @param host - host of bus
	 * @param port - port of bus
	 * @throws IOException if bus fails to connect.  There's a 5s retry timeout.
	 */
	public CabinCalls(String host, int port) throws IOException
	{
		this.pendingCalls = new ArrayDeque[NUM_CARS +1];
		this.lit = new boolean[NUM_CARS+1][NUM_FLOORS+1];
		this.gui = new ElevatorPanelGUI[NUM_CARS+1];
		this.keyInserted = new boolean[NUM_CARS +1];
		this.buzzerOn = new boolean[NUM_CARS+1];

		for(int i = 1; i <= NUM_CARS; i++)
		{
			final int cabin = i;
			gui[i] = new ElevatorPanelGUI(cabin,
							floor -> pressFloorButton(cabin,floor),
							inserted-> setKeyInserted(cabin, inserted),
							on -> setBuzzerOn(cabin, on));
			pendingCalls[i] = new ArrayDeque<>();
		}
		socket = connect(host,port);
		try
		{
			socket.setSoTimeout(5000);
			in = socket.getInputStream();
			out = socket.getOutputStream();

			Protocol.writeMessage(out, Message.of(Protocol.REGISTER,0,0));

			Message reply = Protocol.readMessage(in); //immediatly read reply

			if (reply == null || reply.subtopic() == 0)
			{
				throw new IOException("Bus registration failed!");
			}

			for(int i = 1; i <= NUM_CARS; i++)
			{
				Protocol.writeMessage(out, Message.of(Protocol.SUBSCRIBE, Topics.CABIN_CALL, i));
			}
		}
		catch (IOException e)
		{
			socket.close();
			throw e;
		}

		Thread poller = new Thread(this::pollBus, "cabin-calls-bus");
		poller.setDaemon(true);
		poller.start();
	}

	/**
	 * Reads the next unread destination floor selected by the given cabin.
	 * Oldest requests will be read first.
	 * OptionalInt- may have null or empty value if no floor is selected.
	 * @param cabin - cabin requesting the service
	 * @return - the floor requested, or empty if none.
	 */
	public synchronized OptionalInt getNewRequest(int cabin)
	{
		checkCabin(cabin);
		Integer floor = pendingCalls[cabin].poll();
		return floor == null ? OptionalInt.empty() : OptionalInt.of(floor);
	}

	/**
	 * Tunrs of the specific cabin button when the cabin arrives at that floor
	 * and clears the stored values.  then it publishes a CLEAR_BUTTONS message to
	 * the bus.
	 * @param cabin - the cabin servicing the request
	 * @param floor - the floor button to be reset
	 */
	public synchronized void reset(int cabin, int floor)
	{
		checkCabin(cabin);
		checkFloor(floor);
		lit[cabin][floor] = false;
		fx(() -> gui[cabin].setFloorButtonStatus(floor, false));
		pendingCalls[cabin].remove(Integer.valueOf(floor));
		publishClear(cabin,floor);
	}

	/**
	 * Turn off every button in every cabin (used for firemode)
	 * will send a CLEAR_BUTTON message for each one (40 total)
	 */
	public synchronized void resetAll()
	{
		for (int i = 1; i <= NUM_CARS; i++)
		{
			pendingCalls[i].clear();
			Arrays.fill(lit[i], false);
			for (int j = 1; j <= NUM_FLOORS; j++)
			{
				final int car = i, fl = j;
				fx(() -> gui[car].setFloorButtonStatus(fl, false));
				publishClear(i,j);
			}
		}
	}

	public synchronized void addMessage(Message m) //todo message comes from T03 bus, need ot integrate
	{
		int cabin = m.subtopic();
		int floor = m.payload(PAYLOAD_FLOOR);

		if(!verifyCabin(cabin) || !verifyFloor(floor))
		{
			return; //bad message
		}

		if(lit[cabin][floor])
		{
			return; //request already exists, no need to add agian
		}

		registerPress(cabin,floor); //will ignore if already lit, otherwise light button and queue
	}

	private boolean verifyCabin(int cabin)
	{
		return cabin >= 1 && cabin <= NUM_CARS;
	}

	private boolean verifyFloor(int floor)
	{
		return floor >= MIN_FLOOR && floor <= MAX_FLOOR;
	}

	/*
	 * T02 Passenger Facing Devices- Elevator Panel Code
	 */

	/**
	 * Panel controls may only be changed on the JavaFX thread. The bus thread and the Manager call in from
	 * other threads, so every panel change goes through here.
	 */
	private static void fx(Runnable change)
	{
		if (Platform.isFxApplicationThread())
		{
			change.run();
		}
		else
		{
			Platform.runLater(change);
		}
	}

	/**
	 * The elevator panel of one cabin, so a window can show it (see CabinPanelWindow).
	 * @param cabin - cabin number 1-4
	 * @return - the panel to put in a scene
	 */
	public Node getGui(int cabin)
	{
		checkCabin(cabin);
		return gui[cabin].getView();
	}

	/**
	 * From T02 Elevator Panel
	 * True if floor button in this cabin is lit
	 * @param cabin
	 * @param floor
	 * @return - true if lit false if not.
	 */
	public synchronized boolean btnPressed(int cabin, int floor)
	{
		checkCabin(cabin);
		checkFloor(floor);
		return lit[cabin][floor];
	}

	/**
	 * From T02 Elevator Panel
	 * Changes the status of the key (Called by gui, puts system in manager/manual mode)
	 * @param cabin
	 * @param inserted
	 */
	public synchronized void setKeyInserted(int cabin, boolean inserted)
	{
		checkCabin(cabin);
		keyInserted[cabin] = inserted;
		fx(() -> gui[cabin].setKeyInserted(inserted));
	}

	/**
	 * From T02 Elevator Panel
	 * Ding for the door opening
	 * @param cabin
	 */
	public void ding(int cabin)
	{
		checkCabin(cabin);
		SoundEffects.playDing();
		fx(() -> gui[cabin].flashBuzzerImage());
	}

	/**
	 * From T02 Elevator Panel
	 * start the buzzer
	 * @param cabin
	 */
	public synchronized void playBuzz(int cabin)
	{
		checkCabin(cabin);
		if (buzzerOn[cabin]) return;

		buzzerOn[cabin] = true;
		SoundEffects.startBuzzer();
		fx(() -> gui[cabin].setBuzzerActive(true));
	}

	/**
	 * From T02 Elevator Panel
	 * Stops the buzzer.
	 * @param cabin
	 */
	public synchronized void stopBuzz(int cabin)
	{
		checkCabin(cabin);
		if (!buzzerOn[cabin]) return;

		buzzerOn[cabin] = false;
		SoundEffects.stopBuzzer();
		fx(() -> gui[cabin].setBuzzerActive(false));
	}

	/**
	 * From T02 Elevator Panel
	 * tru if the cabins buzzer is on.
	 * @param cabin
	 * @return
	 */
	public synchronized boolean isBuzzerOn(int cabin)
	{
		checkCabin(cabin);
		return buzzerOn[cabin];
	}

	/**
	 * From T02 Elevator Panel
	 * show the cabins current floor.
	 * @param cabin
	 * @param newFloor
	 */
	public void updateFloorDisplay(int cabin, int newFloor)
	{
		checkCabin(cabin);
		checkFloor(newFloor);
		fx(() -> gui[cabin].updateFloorDisplay(newFloor));
	}

	/**
	 * From T02 Elevator Panel
	 * show cabins direction.
	 * @param cabin
	 * @param newDirection
	 */
	public void updateDirDisplay(int cabin, Direction newDirection)
	{
		checkCabin(cabin);
		Objects.requireNonNull(newDirection, "Direction cannot be null.");
		fx(() -> gui[cabin].setDirection(newDirection));
	}

	/**
	 *From T02 Elevator Panel.
	 * called by GUI when passenger presses floor button.
	 * @param cabin
	 * @param floor
	 */
	private synchronized void pressFloorButton(int cabin, int floor)
	{
		checkFloor(floor);
		registerPress(cabin, floor);
		// The bus may echo this back to onMessage; the lit check there ignores the repeat.
		publish(Message.cabinCall(cabin,floor));
	}

	/**
	 * From T02 Elevator Panel
	 * Called by GUI to toggle buzzer.
	 * @param cabin
	 * @param on
	 */
	private void setBuzzerOn(int cabin, boolean on)
	{
		if (on) {
			playBuzz(cabin);
		} else {
			stopBuzz(cabin);
		}
	}

	/**
	 * Shared by GUI presses and bus presses
	 * Light the buttion and queues it to manager.
	 * @param cabin
	 * @param floor
	 */
	private void registerPress(int cabin, int floor)
	{
		if (lit[cabin][floor]) {
			return; // button already lit, repeat press adds nothing
		}
		lit[cabin][floor] = true;
		fx(() -> gui[cabin].setFloorButtonStatus(floor, true));
		pendingCalls[cabin].add(floor);
	}

	private void publishClear(int cabin, int floor)
	{
		publish(Message.clearButtons(cabin,floor));
	}


	// check that the cabin number is valid
	private static void checkCabin(int cabin)
	{
		if (cabin < 1 || cabin > NUM_CARS) {
			throw new IllegalArgumentException("Cabin must be 1-" + NUM_CARS + ": " + cabin);
		}
	}

	// check that the floor number is valid (from ElevatorPanel.checkFloor)
	private static void checkFloor(int floor)
	{
		if (floor < MIN_FLOOR || floor > MAX_FLOOR) {
			throw new IllegalArgumentException(
							"Floor number must be between " + MIN_FLOOR + " and " + MAX_FLOOR + ".");
		}
	}

	/*
	Software Bus Connection
	 */

	private static Socket connect(String host, int port) throws IOException
	{
		for (int i = 1; i <= RETRY_ATTEMPTS; i ++)
		{
			try
			{
				return new Socket(host,port);
			}
			catch (ConnectException e)
			{
				if(i == RETRY_ATTEMPTS)
				{
					throw e;
				}
			}
		}
		throw new ConnectException("Cannot reach the Software Bus at " + host + ":" + port);
	}

	private void publish(Message m)
	{
		synchronized (lock)
		{
			try
			{
				Protocol.writeMessage(out,m);
			} catch (IOException e) {
				throw new UncheckedIOException("Write Failed",e);
			}
		}
	}

	private void pollBus()
	{
		try
		{
			while(!closed) {
				for (int i = 1; i <= NUM_CARS; i++)
				{
					while(true)
					{
						Message m;
						synchronized (lock)
						{
							Protocol.writeMessage(out,Message.of(Protocol.GET, Topics.CABIN_CALL, i));
							m = Protocol.readMessage(in);
						}
						if(m ==null)
						{
							throw new EOFException("Connection to bus is closed");
						}
						if(m.topic() == Protocol.NO_MESSAGE)
						{
							break;
						}
						addMessage(m); //a press from another device: light the button and queue it
					}
				}
				Thread.sleep(20); //don't spin
			}
		} catch (InterruptedException e)
		{
			Thread.currentThread().interrupt();
		} catch (IOException e)
		{
			if(!closed)
			{
				System.out.println("Lost Software bus!!");
				System.exit(1);
			}
		}
	}
}
