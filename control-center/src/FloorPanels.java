import java.io.DataInputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;

// Software Bus adapter for hallway floor panels (T03 protocol + catalog topics).
public class FloorPanels implements CCManager.FloorPanelsApi, AutoCloseable {

    private static final int SIZE = 8;
    private static final int CONNECT_TIMEOUT_MS = 3000;
    private static final int READ_TIMEOUT_MS = 5000;

    // T03 Protocol commands
    private static final int SUBSCRIBE = 0xF1;
    private static final int GET = 0xF3;
    private static final int NO_MESSAGE = 0xF4;

    // T03 Message Catalog topics and constants
    private static final int TOPIC_FIRE = 1;
    private static final int TOPIC_CABIN_STATUS = 3;
    private static final int TOPIC_UP_CALL = 5;
    private static final int TOPIC_DOWN_CALL = 8;
    private static final int TOPIC_CLEAR_REQUEST = 17;
    private static final int DIR_UP = 1;
    private static final int DIR_DOWN = 2;
    private static final int DIR_BOTH = 3;
    private static final int MIN_FLOOR = 1;
    private static final int MAX_FLOOR = 10;
    public static final int NUM_CARS = CCManager.CARS;

    public interface Listener {
        void onButtonChanged(int floor, CCManager.Direction dir, boolean lit);
        void onFireChanged(boolean active);
        void onCarStatusChanged(int car, int floor, int dir, boolean stopped);
    }

    private final Socket socket;
    private final DataInputStream in;
    private final OutputStream out;
    private final ArrayDeque<CCManager.HallRequest> localRequests = new ArrayDeque<>();
    private final boolean[] upLit = new boolean[MAX_FLOOR + 1];
    private final boolean[] downLit = new boolean[MAX_FLOOR + 1];
    private final int[] carFloor = new int[NUM_CARS + 1];
    private final int[] carDir = new int[NUM_CARS + 1];
    private final boolean[] carStopped = new boolean[NUM_CARS + 1];
    private boolean fireActive;
    private Listener listener;
    private volatile boolean closed;

    public FloorPanels(String host, int port) throws IOException {
        for (int car = 1; car <= NUM_CARS; car++) {
            carFloor[car] = MIN_FLOOR;
            carStopped[car] = true;
        }
        Socket s = new Socket();
        try {
            s.connect(new InetSocketAddress(host, port), CONNECT_TIMEOUT_MS);
            s.setSoTimeout(READ_TIMEOUT_MS);
            s.setTcpNoDelay(true);
            this.socket = s;
            this.in = new DataInputStream(s.getInputStream());
            this.out = s.getOutputStream();
            send(command(SUBSCRIBE, TOPIC_UP_CALL, 0));
            send(command(SUBSCRIBE, TOPIC_DOWN_CALL, 0));
            send(command(SUBSCRIBE, TOPIC_FIRE, 0));
            send(command(SUBSCRIBE, TOPIC_CABIN_STATUS, 0));
            send(command(SUBSCRIBE, TOPIC_CLEAR_REQUEST, 0));
        } catch (IOException e) {
            try {
                s.close();
            } catch (IOException ignored) {
            }
            throw e;
        }
    }

    public synchronized void setListener(Listener listener) {
        this.listener = listener;
        if (listener == null) {
            return;
        }
        for (int f = MIN_FLOOR; f <= MAX_FLOOR; f++) {
            if (upLit[f]) listener.onButtonChanged(f, CCManager.Direction.UP, true);
            if (downLit[f]) listener.onButtonChanged(f, CCManager.Direction.DOWN, true);
        }
        listener.onFireChanged(fireActive);
        for (int car = 1; car <= NUM_CARS; car++) {
            listener.onCarStatusChanged(car, carFloor[car], carDir[car], carStopped[car]);
        }
    }

    public synchronized boolean isFireActive() {
        return fireActive;
    }

    public synchronized void pressFloor(int floor, CCManager.Direction direction) {
        checkFloor(floor);
        if (direction == null) {
            throw new IllegalArgumentException("direction must not be null");
        }
        if (fireActive) {
            return;
        }
        boolean[] litArr = (direction == CCManager.Direction.UP) ? upLit : downLit;
        if (!litArr[floor]) {
            litArr[floor] = true;
            localRequests.add(new CCManager.HallRequest(floor, direction));
            if (listener != null) {
                listener.onButtonChanged(floor, direction, true);
            }
        }
        if (!closed) {
            int topic = (direction == CCManager.Direction.UP) ? TOPIC_UP_CALL : TOPIC_DOWN_CALL;
            try {
                send(payloadMessage(topic, 0, floor, 0));
            } catch (IOException e) {
                handleError(e);
            }
        }
    }

    public synchronized void setFire(boolean active) {
        fireActive = active;
        if (listener != null) {
            listener.onFireChanged(active);
        }
        if (!closed) {
            try {
                send(payloadMessage(TOPIC_FIRE, 0, active ? 1 : 0, 0));
            } catch (IOException e) {
                handleError(e);
            }
        }
    }

    @Override
    public synchronized List<CCManager.HallRequest> getNewRequests() {
        List<CCManager.HallRequest> requests = new ArrayList<>();
        while (!localRequests.isEmpty()) {
            requests.add(localRequests.poll());
        }
        if (closed) {
            return requests;
        }
        try {
            drain(TOPIC_UP_CALL, CCManager.Direction.UP, requests);
            drain(TOPIC_DOWN_CALL, CCManager.Direction.DOWN, requests);
            drainDisplay();
        } catch (IOException e) {
            handleError(e);
        }
        return requests;
    }

    @Override
    public synchronized void resetFloor(int floor, CCManager.Direction direction) {
        checkFloor(floor);
        if (direction == null) {
            throw new IllegalArgumentException("direction must not be null");
        }
        setLit(floor, direction, false);
        if (closed) {
            return;
        }
        int dirCode = (direction == CCManager.Direction.UP) ? DIR_UP : DIR_DOWN;
        try {
            send(clearMessage(floor, dirCode));
        } catch (IOException e) {
            handleError(e);
        }
    }

    @Override
    public synchronized void resetAll() {
        for (int floor = MIN_FLOOR; floor <= MAX_FLOOR; floor++) {
            setLit(floor, CCManager.Direction.UP, false);
            setLit(floor, CCManager.Direction.DOWN, false);
        }
        if (closed) {
            return;
        }
        try {
            for (int floor = MIN_FLOOR; floor <= MAX_FLOOR; floor++) {
                send(clearMessage(floor, DIR_BOTH));
            }
        } catch (IOException e) {
            handleError(e);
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

    private void drain(int topic, CCManager.Direction dir, List<CCManager.HallRequest> outList) throws IOException {
        byte[] getReq = command(GET, topic, 0);
        byte[] reply = new byte[SIZE];
        while (!closed) {
            send(getReq);
            in.readFully(reply);
            if ((reply[0] & 0xFF) == NO_MESSAGE) {
                return;
            }
            int floor = reply[2] & 0xFF;
            if (floor >= MIN_FLOOR && floor <= MAX_FLOOR) {
                setLit(floor, dir, true);
                outList.add(new CCManager.HallRequest(floor, dir));
            }
        }
    }

    private void drainDisplay() throws IOException {
        byte[] reply = new byte[SIZE];
        byte[] getFire = command(GET, TOPIC_FIRE, 0);
        while (!closed) {
            send(getFire);
            in.readFully(reply);
            if ((reply[0] & 0xFF) == NO_MESSAGE) break;
            fireActive = (reply[2] & 0xFF) != 0;
            if (listener != null) listener.onFireChanged(fireActive);
        }
        byte[] getCabin = command(GET, TOPIC_CABIN_STATUS, 0);
        while (!closed) {
            send(getCabin);
            in.readFully(reply);
            if ((reply[0] & 0xFF) == NO_MESSAGE) break;
            int car = reply[1] & 0xFF;
            int stopped = reply[2] & 0xFF;
            int floor = reply[3] & 0xFF;
            int dir = reply[4] & 0xFF;
            if (car >= 1 && car <= NUM_CARS && floor >= MIN_FLOOR && floor <= MAX_FLOOR) {
                carFloor[car] = floor;
                carDir[car] = dir;
                carStopped[car] = stopped != 0;
                if (listener != null) {
                    listener.onCarStatusChanged(car, floor, dir, carStopped[car]);
                }
            }
        }
        byte[] getClear = command(GET, TOPIC_CLEAR_REQUEST, 0);
        while (!closed) {
            send(getClear);
            in.readFully(reply);
            if ((reply[0] & 0xFF) == NO_MESSAGE) break;
            int floor = reply[2] & 0xFF;
            int dirCode = reply[3] & 0xFF;
            if (floor >= MIN_FLOOR && floor <= MAX_FLOOR) {
                if (dirCode == DIR_UP || dirCode == DIR_BOTH) setLit(floor, CCManager.Direction.UP, false);
                if (dirCode == DIR_DOWN || dirCode == DIR_BOTH) setLit(floor, CCManager.Direction.DOWN, false);
            }
        }
    }

    private void setLit(int floor, CCManager.Direction dir, boolean lit) {
        boolean[] arr = (dir == CCManager.Direction.UP) ? upLit : downLit;
        if (arr[floor] != lit) {
            arr[floor] = lit;
            if (listener != null) {
                listener.onButtonChanged(floor, dir, lit);
            }
        }
    }

    private void send(byte[] msg) throws IOException {
        out.write(msg);
        out.flush();
    }

    private void handleError(IOException e) {
        if (!closed) {
            System.err.println("[FloorPanels] Bus error: " + e.getMessage());
            close();
        }
    }

    private static byte[] command(int cmd, int topic, int subtopic) {
        byte[] wire = new byte[SIZE];
        wire[0] = (byte) cmd;
        wire[1] = (byte) topic;
        wire[7] = (byte) subtopic;
        return wire;
    }

    private static byte[] payloadMessage(int topic, int subtopic, int p1, int p2) {
        byte[] wire = new byte[SIZE];
        wire[0] = (byte) topic;
        wire[1] = (byte) subtopic;
        wire[2] = (byte) p1;
        wire[3] = (byte) p2;
        return wire;
    }

    private static byte[] clearMessage(int floor, int dirCode) {
        return payloadMessage(TOPIC_CLEAR_REQUEST, 0, floor, dirCode);
    }

    private static void checkFloor(int floor) {
        if (floor < MIN_FLOOR || floor > MAX_FLOOR) {
            throw new IllegalArgumentException("floor must be 1-10, got " + floor);
        }
    }
}
