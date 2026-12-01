import Utilities.Message;
import Utilities.Protocol;
import Utilities.Topics;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Socket;
import java.util.HashMap;
import java.util.Map;

// Fake passenger / Command Center for testing the Control Center with real cars (local test tool).
// Run:  make drive STEPS="up:5 wait:30"     (start the bus, the cars and "make control" first)
// Usage: Drive port step...
//   up:F  down:F  cabin:CAR:F  fire:on|off  oos:CAR  ins:CAR  key:CAR:on|off  wait:SECONDS
public class Drive {
    static final int[] WATCH = {Topics.CABIN_STATUS, Topics.SERVICE, Topics.GOTO, Topics.CLEAR_REQUEST,
            Topics.CLEAR_BUTTONS, Topics.DOOR_COMMAND, Topics.ALIGN, Topics.ARRIVAL_CHIME, Topics.BUZZER,
            Topics.ELEVATOR_COMMAND, Topics.FIRE, Topics.KEY, Topics.MOTOR_COMMAND, Topics.CABIN_CALL, Topics.UP_CALL, Topics.DOWN_CALL};
    static long t0 = System.currentTimeMillis();
    static Socket s;
    static OutputStream out;
    static InputStream in;
    static Map<String, String> last = new HashMap<>();

    static String now() {
        return String.format("%5.1fs", (System.currentTimeMillis() - t0) / 1000.0);
    }

    static void pump() throws IOException {
        for (int topic : WATCH) {
            while (true) {
                Protocol.writeMessage(out, Message.of(Protocol.GET, topic, 0));
                Message m = Protocol.readMessage(in);
                if (m == null || m.topic() == Protocol.NO_MESSAGE) break;
                show(m);
            }
        }
    }

    static void show(Message m) {
        String text = m.toString();
        if (m.topic() == Topics.CABIN_STATUS) {
            String key = "CS" + m.subtopic();
            String sig = m.payload(1) + "/" + m.payload(2) + "/" + m.payload(3);
            if (sig.equals(last.get(key))) return;
            last.put(key, sig);
            text = "CABIN_STATUS car " + m.subtopic() + ": " + (m.payload(1) == 1 ? "stopped" : "moving")
                    + ", floor " + m.payload(2) + ", dir " + m.payload(3);
        }
        System.out.println(now() + "  " + text);
    }

    static void wait(double sec) throws Exception {
        long end = System.currentTimeMillis() + (long) (sec * 1000);
        while (System.currentTimeMillis() < end) {
            pump();
            Thread.sleep(40);
        }
    }

    static void send(String what, Message m) throws IOException {
        System.out.println(now() + "  >>> " + what);
        Protocol.writeMessage(out, m);
    }

    public static void main(String[] args) throws Exception {
        s = new Socket("localhost", Integer.parseInt(args[0]));
        s.setSoTimeout(5000);
        out = s.getOutputStream();
        in = s.getInputStream();
        for (int topic : WATCH) Protocol.writeMessage(out, Message.of(Protocol.SUBSCRIBE, topic, 0));
        for (int i = 1; i < args.length; i++) {
            String[] p = args[i].split(":");
            switch (p[0]) {
                case "up" -> send("press UP at floor " + p[1], Message.upCall(Integer.parseInt(p[1])));
                case "down" -> send("press DOWN at floor " + p[1], Message.downCall(Integer.parseInt(p[1])));
                case "cabin" -> send("car " + p[1] + " panel: floor " + p[2],
                        Message.cabinCall(Integer.parseInt(p[1]), Integer.parseInt(p[2])));
                case "fire" -> send("FIRE " + p[1], Message.fire(p[1].equals("on")));
                case "oos" -> send("car " + p[1] + " OUT of service", Message.elevatorCommand(Integer.parseInt(p[1]), false));
                case "ins" -> send("car " + p[1] + " back IN service", Message.elevatorCommand(Integer.parseInt(p[1]), true));
                case "key" -> send("car " + p[1] + " key " + p[2], Message.key(Integer.parseInt(p[1]), p[2].equals("on")));
                case "wait" -> wait(Double.parseDouble(p[1]));
                default -> throw new IllegalArgumentException(args[i]);
            }
            pump();
        }
        s.close();
    }
}
