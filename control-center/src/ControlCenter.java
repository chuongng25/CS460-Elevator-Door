import java.util.ArrayList;
import java.util.List;
import java.util.OptionalInt;

// Main: connects the four objects to the Software Bus, creates the Manager and starts it. No logic here.
public class ControlCenter {

    // Builds the Manager from the four objects and starts its control loop.
    public static CCManager start(CCManager.FireAlarmApi fireAlarm, CCManager.CabinCallsApi cabinCalls,
                                  CCManager.FloorPanelsApi floorPanels, CCManager.ElevatorsApi elevators) {
        CCManager manager = new CCManager(fireAlarm, cabinCalls, floorPanels, elevators);
        manager.start();
        return manager;
    }

    // java ControlCenter [host] [port]   (default localhost 6000; the Software Bus must be running)
    public static void main(String[] args) throws Exception {
        String host = args.length > 0 ? args[0] : "localhost";
        int port = args.length > 1 ? Integer.parseInt(args[1]) : 6000;

        // The cabin panels are JavaFX controls, so the JavaFX toolkit has to be running first.
        javafx.application.Platform.startup(() -> { });
        javafx.application.Platform.setImplicitExit(false);

        Fire fire = new Fire(host, port);
        CabinCalls cabinCalls = new CabinCalls(host, port);
        FloorPanels floorPanels = new FloorPanels(host, port);
        Elevators elevators = new Elevators(host, port);

        javafx.application.Platform.runLater(() -> {
            new FloorPanelWindow(floorPanels).show();
            new CabinPanelWindow(cabinCalls).show();
        });
        CCManager manager = start(fire, adapt(cabinCalls), floorPanels, elevators);
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            manager.stop();
            fire.close();
            floorPanels.close();
            elevators.close();
        }));

        System.out.println("Control Center running on the Software Bus at " + host + ":" + port);
        Thread.currentThread().join();
    }

    // CabinCalls hands out one request at a time and calls the reset "reset"; the Manager wants a list
    // and "resetButton". This translates between the two so CabinCalls itself stays as it is.
    static CCManager.CabinCallsApi adapt(CabinCalls cabinCalls) {
        return new CCManager.CabinCallsApi() {
            @Override
            public List<Integer> getNewRequests(int cabin) {
                List<Integer> floors = new ArrayList<>();
                OptionalInt floor;
                while ((floor = cabinCalls.getNewRequest(cabin)).isPresent()) {
                    floors.add(floor.getAsInt());
                }
                return floors;
            }

            @Override
            public void resetButton(int cabin, int floor) {
                cabinCalls.reset(cabin, floor);
            }

            @Override
            public void resetAll() {
                cabinCalls.resetAll();
            }
        };
    }
}
