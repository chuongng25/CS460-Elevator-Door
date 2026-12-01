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
 * Software Bus adapter for the fire alarm (T03 protocol + message catalog).
 * FIRE (subtopic 0): P1 = 1 fire alert or test fire, 0 = reset.
 * A background thread keeps the latest state up to date, so nobody has to call poll().
 */
public class Fire implements CCManager.FireAlarmApi, AutoCloseable {

    private static final int CONNECT_TIMEOUT_MS = 3000;
    private static final int READ_TIMEOUT_MS = 5000;
    private static final long POLL_MS = 20;

    private final Socket socket;
    private final InputStream in;
    private final OutputStream out;
    private volatile boolean fireActive = false;
    private volatile boolean closed;

    public Fire(String host, int port) throws IOException {
        Socket s = new Socket();
        try {
            s.connect(new InetSocketAddress(host, port), CONNECT_TIMEOUT_MS);
            s.setSoTimeout(READ_TIMEOUT_MS);
            s.setTcpNoDelay(true);
            socket = s;
            in = s.getInputStream();
            out = s.getOutputStream();
            Protocol.writeMessage(out, Message.of(Protocol.SUBSCRIBE, Topics.FIRE, Topics.NONE));
        } catch (IOException e) {
            try {
                s.close();
            } catch (IOException ignored) {
            }
            throw e;
        }
        Thread poller = new Thread(this::pollLoop, "Fire-bus");
        poller.setDaemon(true);
        poller.start();
    }

    /** True from a fire alert (or test fire) until the Command Center resets it. */
    @Override
    public boolean isFireDetected() {
        return fireActive;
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
                Message m;
                while ((m = get()) != null) {
                    boolean next = m.flag(1);
                    if (fireActive && !next) {
                        for (int car = 1; car <= CCManager.CARS; car++) {
                            Protocol.writeMessage(out, Message.key(car, true));
                        }
                        Thread.sleep(40);
                    }
                    fireActive = next;
                }
                Thread.sleep(POLL_MS);
            }
        } catch (InterruptedException ignored) {
        } catch (IOException e) {
            if (!closed) {
                System.err.println("[Fire] Bus error: " + e.getMessage());
                close();
            }
        }
    }

    /** Takes the oldest waiting FIRE message, or null if there is none. */
    private Message get() throws IOException {
        Protocol.writeMessage(out, Message.of(Protocol.GET, Topics.FIRE, Topics.NONE));
        Message m = Protocol.readMessage(in);
        if (m == null) throw new EOFException("Connection to the bus is closed");
        return m.topic() == Protocol.NO_MESSAGE ? null : m;
    }
}
