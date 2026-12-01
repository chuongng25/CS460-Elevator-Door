import bus.MessageBus;
import bus.SoftwareBusServer;
import javafx.application.Application;
import javafx.stage.Stage;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;

/**
 * Class to demonstrate functionality of CabinCalls and
 * CabinPanelWindow.
 */
public class CabinDemo extends Application
{
	private volatile boolean isFireActive;
	private static final String host = "localhost";
	private static final int port = 6000;
	private Fire fire;
	private Elevators elevators;
	private FloorPanels floorPanels;
	private CabinCalls cabinCalls;

	/**
	 * Starts the T03 software bus and seperate daemon thread
	 */
	public void init()
	{
		Thread swBus = new Thread(() ->
		{
			try
			{
				new SoftwareBusServer(port, new MessageBus()).start();
			}
			catch (IOException e)
			{
				throw new RuntimeException(e);
			}
		}, "software-bus");

		swBus.setDaemon(true);
		swBus.start();
	}

	/**
	 * Makes javafx application and connects demo components to the bus
	 * @param stage
	 * @throws IOException
	 */
	public void start(Stage stage) throws IOException {
		try
		{
			cabinCalls = new CabinCalls(host,port);

		} catch (IOException e) {
			throw new RuntimeException(e);
		} catch (InterruptedException e) {
			throw new RuntimeException(e);
		}

		new CabinPanelWindow(cabinCalls).show();
		fire = new Fire(host,port);
		elevators = new Elevators(host,port);
		floorPanels = new FloorPanels(host,port);
		new CCManager(() -> isFireActive,cabinCalls,floorPanels,elevators);

		Thread listener = new Thread(this::readIn, "demo-events");
		listener.setDaemon(true);
		listener.start();
	}

	/**
	 * Reads console input to simulate the fire alarm being triggered
	 * Enter Fire to activate the alarm
	 * Enter Clear to clear the alarm
	 */
	private void readIn()
	{
		try (BufferedReader in = new BufferedReader(new InputStreamReader(System.in)))
		{
			String line;
			while((line = in.readLine())!= null)
			{
				if(line.trim().equalsIgnoreCase("fire"))
				{
					isFireActive = true;
					System.out.println("Fire Alarm is On");
				}
				else if(line.trim().equalsIgnoreCase("clear"))
				{
					isFireActive =false;
					System.out.println("Fire alarm has been turned off");
				}
			}
		}
		catch (IOException e)
		{
			e.printStackTrace();
		}
	}
	public static void main(String[] args)
	{
		launch(args);
	}
}
