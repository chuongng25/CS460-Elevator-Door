/**
 * Team 01's side of the T03 Software Bus message format. This file contains no
 * networking: the door only builds and reads 8-byte messages, and whatever
 * connects the door to the bus (the "transport") carries them.
 *
 * Every message is 8 bytes: [topic][subtopic][6-byte big-endian body].
 * The bus knows nothing about doors; the subtopic is the elevator number
 * (1..255, 0 = all elevators).
 *
 * Door topics (numbers from the T03 message catalog, same as T03 Topics):
 *   7   DOOR_STATUS   DoorManager -> bus   P1 fully open, P2 fully closed, P3 obstructed,
 *                                          P4 overweight (1 = yes). Opening or closing = P1 and P2 both 0.
 *   11  DOOR_COMMAND  bus -> DoorManager   P1: 1 = open, 0 = close
 * P1..P6 are the six body bytes, P1 first (wire index 2). The subtopic is the elevator number.
 */
public final class DoorBus {

    public static final int TOPIC_DOOR_STATUS = 7;
    public static final int TOPIC_DOOR_COMMAND = 11;

    public static final int SIZE = 8;

    // T03 bus requests: the first byte of the message is the request, not a topic.
    public static final int SUBSCRIBE = 0xF1;   // [0xF1][topic][0 0 0 0 0 subtopic]  no reply
    public static final int GET = 0xF3;         // [0xF3][topic][0 0 0 0 0 subtopic]  reply: a message, or NO_MESSAGE
    public static final int NO_MESSAGE = 0xF4;  // first byte of the reply when nothing is waiting
    private static final long MAX_VALUE = (1L << 48) - 1;

    private DoorBus() {
    }

    /**
     * Where the door's outgoing 8-byte messages go. The bus layer supplies this:
     * send() should publish the message on the Software Bus.
     */
    @FunctionalInterface
    public interface Link {
        void send(byte[] message);
    }

    /**
     * Builds the 8-byte wire form of a message. The value fills the 6-byte body.
     */
    public static byte[] encode(int topic, int subtopic, long value) {
        if (topic < 0 || topic > 255 || subtopic < 0 || subtopic > 255 || value < 0 || value > MAX_VALUE) {
            throw new IllegalArgumentException("message field out of range: " + topic + "/" + subtopic + "/" + value);
        }
        byte[] wire = new byte[SIZE];
        wire[0] = (byte) topic;
        wire[1] = (byte) subtopic;
        for (int i = SIZE - 1; i >= 2; i--) {
            wire[i] = (byte) (value & 0xFF);
            value >>>= 8;
        }
        return wire;
    }

    /**
     * Builds a message from payload bytes P1..Pn (P1 goes first in the body, as in the T03 catalog).
     * Payload bytes that are not given are 0.
     */
    public static byte[] encodePayload(int topic, int subtopic, int... payload) {
        if (topic < 0 || topic > 255 || subtopic < 0 || subtopic > 255 || payload.length > SIZE - 2) {
            throw new IllegalArgumentException("message field out of range: " + topic + "/" + subtopic);
        }
        byte[] wire = new byte[SIZE];
        wire[0] = (byte) topic;
        wire[1] = (byte) subtopic;
        for (int i = 0; i < payload.length; i++) {
            if (payload[i] < 0 || payload[i] > 255) {
                throw new IllegalArgumentException("payload byte out of range: " + payload[i]);
            }
            wire[2 + i] = (byte) payload[i];
        }
        return wire;
    }

    /** Payload byte n (1..6) as an unsigned number. P1 is the first body byte (wire index 2). */
    public static int payload(byte[] message, int n) {
        return message[n + 1] & 0xFF;
    }

    /** DOOR_STATUS: P1 fully open, P2 fully closed, P3 obstructed, P4 overweight. */
    public static byte[] doorStatus(int elevator, boolean fullyOpen, boolean fullyClosed,
                                    boolean obstructed, boolean overweight) {
        return encodePayload(TOPIC_DOOR_STATUS, elevator,
                fullyOpen ? 1 : 0, fullyClosed ? 1 : 0, obstructed ? 1 : 0, overweight ? 1 : 0);
    }

    /** DOOR_COMMAND: P1 = 1 open, 0 close. */
    public static byte[] doorCommand(int elevator, boolean open) {
        return encodePayload(TOPIC_DOOR_COMMAND, elevator, open ? 1 : 0);
    }

    public static int topic(byte[] message) {
        return message[0] & 0xFF;
    }

    public static int subtopic(byte[] message) {
        return message[1] & 0xFF;
    }

    /**
     * The 6-byte body read as a big-endian unsigned number.
     */
    public static long value(byte[] message) {
        long v = 0;
        for (int i = 2; i < SIZE; i++) {
            v = (v << 8) | (message[i] & 0xFF);
        }
        return v;
    }
}
