import java.io.DataInputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Queue;

// Minimal standalone test for FloorPanels over a local T03-protocol loopback bus.
public class FloorPanelsTest {

    private static int failures = 0;

    private static void check(String name, boolean ok) {
        System.out.println((ok ? "  PASS  " : "  FAIL  ") + name);
        if (!ok) {
            failures++;
        }
    }

    public static void main(String[] args) throws Exception {
        try (ServerSocket server = new ServerSocket(0)) {
            List<byte[]> received = new ArrayList<>();
            Queue<byte[]> upQueue = new ArrayDeque<>();
            Queue<byte[]> downQueue = new ArrayDeque<>();
            upQueue.add(new byte[]{5, 0, 3, 0, 0, 0, 0, 0});   // UP_CALL floor 3
            upQueue.add(new byte[]{5, 0, 99, 0, 0, 0, 0, 0});  // invalid floor -> ignored
            downQueue.add(new byte[]{8, 0, 7, 0, 0, 0, 0, 0}); // DOWN_CALL floor 7

            Thread bus = new Thread(() -> serveMockBus(server, received, upQueue, downQueue), "mock-t03-bus");
            bus.setDaemon(true);
            bus.start();

            List<String> events = new ArrayList<>();
            try (FloorPanels fp = new FloorPanels("127.0.0.1", server.getLocalPort())) {
                fp.setListener(new FloorPanels.Listener() {
                    @Override
                    public void onButtonChanged(int floor, CCManager.Direction dir, boolean lit) {
                        events.add("btn:" + floor + ":" + dir + ":" + lit);
                    }

                    @Override
                    public void onFireChanged(boolean active) {
                        events.add("fire:" + active);
                    }

                    @Override
                    public void onCarStatusChanged(int car, int floor, int dir, boolean stopped) {
                        events.add("car:" + car + ":" + floor + ":" + dir + ":" + stopped);
                    }
                });

                List<CCManager.HallRequest> reqs = fp.getNewRequests();
                check("drains valid UP_CALL and DOWN_CALL and ignores out-of-range floor",
                        reqs.equals(List.of(
                                new CCManager.HallRequest(3, CCManager.Direction.UP),
                                new CCManager.HallRequest(7, CCManager.Direction.DOWN))));
                check("bus requests light buttons on listener",
                        events.contains("btn:3:UP:true") && events.contains("btn:7:DOWN:true"));
                check("second getNewRequests is empty when bus has no new calls",
                        fp.getNewRequests().isEmpty());

                fp.pressFloor(5, CCManager.Direction.UP);
                check("local pressFloor queues HallRequest for CCManager",
                        fp.getNewRequests().equals(List.of(new CCManager.HallRequest(5, CCManager.Direction.UP))));
                fp.setFire(true);
                check("setFire updates fireActive state and notifies listener",
                        fp.isFireActive() && events.contains("fire:true"));
                fp.setFire(false);

                fp.resetFloor(3, CCManager.Direction.UP);
                fp.resetFloor(7, CCManager.Direction.DOWN);
                check("resetFloor turns off button light on listener",
                        events.contains("btn:3:UP:false") && events.contains("btn:7:DOWN:false"));
                fp.resetAll();
            }
            bus.join(1000);

            check("subscribed to UP_CALL (5) and DOWN_CALL (8) via 0xF1",
                    contains(received, new byte[]{(byte) 0xF1, 5, 0, 0, 0, 0, 0, 0})
                            && contains(received, new byte[]{(byte) 0xF1, 8, 0, 0, 0, 0, 0, 0}));
            check("resetFloor sends CLEAR_REQUEST (17) for UP and DOWN",
                    contains(received, new byte[]{17, 0, 3, 1, 0, 0, 0, 0})
                            && contains(received, new byte[]{17, 0, 7, 2, 0, 0, 0, 0}));
            int clearBothCount = countTopic(received, 17, 3);
            check("resetAll sends CLEAR_REQUEST DIR_BOTH for all 10 floors", clearBothCount == 10);
            check("pressFloor publishes UP_CALL (5) and setFire publishes FIRE (1)",
                    contains(received, new byte[]{5, 0, 5, 0, 0, 0, 0, 0})
                            && contains(received, new byte[]{1, 0, 1, 0, 0, 0, 0, 0})
                            && contains(received, new byte[]{1, 0, 0, 0, 0, 0, 0, 0}));
        }
        System.out.println(failures == 0 ? "\nALL PASSED" : "\n" + failures + " FAILED");
        System.exit(failures == 0 ? 0 : 1);
    }

    private static void serveMockBus(ServerSocket server, List<byte[]> received,
                                     Queue<byte[]> upQueue, Queue<byte[]> downQueue) {
        try (Socket s = server.accept();
             DataInputStream in = new DataInputStream(s.getInputStream());
             OutputStream out = s.getOutputStream()) {
            byte[] msg = new byte[8];
            while (true) {
                in.readFully(msg);
                byte[] copy = Arrays.copyOf(msg, 8);
                int cmd = copy[0] & 0xFF;
                if (cmd == 0xF3) {
                    int topic = copy[1] & 0xFF;
                    Queue<byte[]> q = (topic == 5) ? upQueue : (topic == 8 ? downQueue : null);
                    byte[] next = (q == null) ? null : q.poll();
                    if (next == null) {
                        next = new byte[]{(byte) 0xF4, (byte) topic, 0, 0, 0, 0, 0, 0};
                    }
                    out.write(next);
                    out.flush();
                } else {
                    synchronized (received) {
                        received.add(copy);
                    }
                }
            }
        } catch (IOException ignored) {
        }
    }

    private static boolean contains(List<byte[]> msgs, byte[] target) {
        synchronized (msgs) {
            for (byte[] m : msgs) {
                if (Arrays.equals(m, target)) {
                    return true;
                }
            }
            return false;
        }
    }

    private static int countTopic(List<byte[]> msgs, int topic, int dirCode) {
        int count = 0;
        synchronized (msgs) {
            for (byte[] m : msgs) {
                if ((m[0] & 0xFF) == topic && (m[3] & 0xFF) == dirCode) {
                    count++;
                }
            }
        }
        return count;
    }
}
