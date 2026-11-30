import java.io.DataInputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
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
    private static final int TOPIC_UP_CALL = 5;
    private static final int TOPIC_DOWN_CALL = 8;
    private static final int TOPIC_CLEAR_REQUEST = 17;
    private static final int DIR_UP = 1;
    private static final int DIR_DOWN = 2;
    private static final int DIR_BOTH = 3;
    private static final int MIN_FLOOR = 1;
    private static final int MAX_FLOOR = 10;

    private final Socket socket;
    private final DataInputStream in;
    private final OutputStream out;
    private volatile boolean closed;

    public FloorPanels(String host, int port) throws IOException {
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
        } catch (IOException e) {
            try {
                s.close();
            } catch (IOException ignored) {
            }
            throw e;
        }
    }

    @Override
    public synchronized List<CCManager.HallRequest> getNewRequests() {
        List<CCManager.HallRequest> requests = new ArrayList<>();
        if (closed) {
            return requests;
        }
        try {
            drain(TOPIC_UP_CALL, CCManager.Direction.UP, requests);
            drain(TOPIC_DOWN_CALL, CCManager.Direction.DOWN, requests);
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
                outList.add(new CCManager.HallRequest(floor, dir));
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

    private static byte[] clearMessage(int floor, int dirCode) {
        byte[] wire = new byte[SIZE];
        wire[0] = (byte) TOPIC_CLEAR_REQUEST;
        wire[2] = (byte) floor;
        wire[3] = (byte) dirCode;
        return wire;
    }

    private static void checkFloor(int floor) {
        if (floor < MIN_FLOOR || floor > MAX_FLOOR) {
            throw new IllegalArgumentException("floor must be 1-10, got " + floor);
        }
    }
}
