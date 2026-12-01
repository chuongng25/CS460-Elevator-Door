import java.io.IOException;

/**
 * Doors with no window, one for each car given. The Door GUI only controls car 1, so this
 * gives the other cars a door that answers on the bus, which is what the Command Center
 * reads (DOOR_STATUS). Each door is the same simulated door and the same rules as the GUI's.
 *
 *   java DoorFleet [host] [port] [car ...]
 *
 * Defaults: localhost 6000, cars 2 3 4. Start the Software Bus first.
 * Stops with Ctrl+C.
 */
public class DoorFleet {

    public static void main(String[] args) throws Exception {
        String host = args.length > 0 ? args[0] : "localhost";
        int port = args.length > 1 ? Integer.parseInt(args[1]) : 6000;
        int[] cars = {2, 3, 4};
        if (args.length > 2) {
            cars = new int[args.length - 2];
            for (int i = 2; i < args.length; i++) cars[i - 2] = Integer.parseInt(args[i]);
        }

        for (int car : cars) {
            DoorTwin twin = new DoorTwin(car);
            DoorManager manager = new DoorManager(twin, car);
            manager.start();
            DoorDash dash = new DoorDash(manager, host, port);
            try {
                dash.start();
            } catch (IOException e) {
                System.out.println("Car " + car + ": " + e.getMessage());
                System.exit(1);
            }
        }
        System.out.println("[DoorFleet] " + cars.length + " door(s) running on " + host + ":" + port + ". Ctrl+C to stop.");
        Thread.currentThread().join();
    }
}
