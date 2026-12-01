import Utilities.Message;
import Utilities.Protocol;
import Utilities.Topics;

import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;

/**
 * Software Bus adapter for the four elevators (T03 protocol + message catalog).
 *
 * Reads what each car reports:
 *   CABIN_STATUS  P1 stopped, P2 floor
 *   DOOR_STATUS   P3 obstructed, P4 overweight
 *   ELEVATOR_COMMAND  P1 in service (1) or out of service (0), sent by the Command Center
 * and sends the Control Center's orders:
 *   SERVICE  go to the floor and open the doors
 *   GOTO     go to the floor and keep the doors closed
 *
 * A background thread keeps the latest status up to date, so nobody has to call poll().
 */
public class Elevators implements CCManager.ElevatorsApi, AutoCloseable {

    public static final int CARS = 4;
    private static final int CONNECT_TIMEOUT_MS = 3000;
    private static final int READ_TIMEOUT_MS = 5000;
    private static final long POLL_MS = 20;

    private final Socket socket;
    private final InputStream in;
    private final OutputStream out;
    private final Object busLock = new Object();    // one request and reply on the bus at a time
    private final Object stateLock = new Object();  // guards the status arrays
    private volatile boolean closed;

    // latest report per car (index 1..CARS). Until a car reports, assume it is stopped at floor 1.
    private final int[] floor = new int[CARS + 1];
    private final boolean[] stopped = new boolean[CARS + 1];
    private final boolean[] obstructed = new boolean[CARS + 1];
    private final boolean[] overweight = new boolean[CARS + 1];
    private final boolean[] doorClosed = new boolean[CARS + 1];
    private final boolean[] inService = new boolean[CARS + 1];

    public Elevators(String host, int port) throws IOException {
        for (int car = 1; car <= CARS; car++) {
            floor[car] = 1;
            stopped[car] = true;
            inService[car] = true;
        }
        Socket s = new Socket();
        try {
            s.connect(new InetSocketAddress(host, port), CONNECT_TIMEOUT_MS);
            s.setSoTimeout(READ_TIMEOUT_MS);
            s.setTcpNoDelay(true);
            socket = s;
            in = s.getInputStream();
            out = s.getOutputStream();
            for (int car = 1; car <= CARS; car++) {
                Protocol.writeMessage(out, Message.of(Protocol.SUBSCRIBE, Topics.CABIN_STATUS, car));
                Protocol.writeMessage(out, Message.of(Protocol.SUBSCRIBE, Topics.DOOR_STATUS, car));
                Protocol.writeMessage(out, Message.of(Protocol.SUBSCRIBE, Topics.ELEVATOR_COMMAND, car));
            }
        } catch (IOException e) {
            try {
                s.close();
            } catch (IOException ignored) {
            }
            throw e;
        }
        Thread poller = new Thread(this::pollLoop, "Elevators-bus");
        poller.setDaemon(true);
        poller.start();
    }

    /** Sends the elevator to the floor and opens the doors there. */
    @Override
    public void service(int elevator, int floor) {
        publish(Message.service(elevator, floor));
    }
    public void openDoor(int elevator){
        publish(Message.doorCommand(elevator, true));
    }

    public boolean isDoorClosed(int elevator) {
        synchronized (stateLock) {
            return doorClosed[elevator];
        }
    }

    /** Sends the elevator to the floor and keeps the doors closed. */
    public void gotoFloor(int elevator, int floor) {
        publish(Message.gotoFloor(elevator, floor));
    }

    /** The latest the elevator has reported. */
    @Override
    public CCManager.Status getStatus(int elevator) {
        checkCar(elevator);
        synchronized (stateLock) {
            return new CCManager.Status(floor[elevator], stopped[elevator], obstructed[elevator], overweight[elevator],
                    inService[elevator]);
        }
    }

    @Override
    public void close() {
        closed = true;
        try {
            socket.close();
        } catch (IOException ignored) {
        }
    }

    private void pollLoop() {
        try {
            while (!closed) {
                for (int car = 1; car <= CARS; car++) {
                    Message m;
                    while ((m = get(Topics.CABIN_STATUS, car)) != null) {
                        int f = m.payload(2);
                        synchronized (stateLock) {
                            stopped[car] = m.flag(1);
                            if (f >= 1 && f <= 10) floor[car] = f;
                        }
                    }
                    while ((m = get(Topics.DOOR_STATUS, car)) != null) {
                        synchronized (stateLock) {
                            obstructed[car] = m.flag(3);
                            overweight[car] = m.flag(4);
                            doorClosed[car] = m.flag(2);
                        }
                    }
                    while ((m = get(Topics.ELEVATOR_COMMAND, car)) != null) {
                        synchronized (stateLock) {
                            inService[car] = m.flag(1);
                        }
                    }
                }
                Thread.sleep(POLL_MS);
            }
        } catch (InterruptedException ignored) {
        } catch (IOException e) {
            handleError(e);
        }
    }

    /** Takes the oldest waiting message for this topic and car, or null if there is none. */
    private Message get(int topic, int car) throws IOException {
        Message m;
        synchronized (busLock) {
            Protocol.writeMessage(out, Message.of(Protocol.GET, topic, car));
            m = Protocol.readMessage(in);
        }
        if (m == null) throw new EOFException("Connection to the bus is closed");
        return m.topic() == Protocol.NO_MESSAGE ? null : m;
    }

    private void publish(Message m) {
        if (closed) return;
        try {
            synchronized (busLock) {
                Protocol.writeMessage(out, m);
            }
        } catch (IOException e) {
            handleError(e);
        }
    }

    private void handleError(IOException e) {
        if (!closed) {
            System.err.println("[Elevators] Bus error: " + e.getMessage());
            close();
        }
    }

    private static void checkCar(int car) {
        if (car < 1 || car > CARS) {
            throw new IllegalArgumentException("elevator must be 1-" + CARS + ", got " + car);
        }
    }
}
