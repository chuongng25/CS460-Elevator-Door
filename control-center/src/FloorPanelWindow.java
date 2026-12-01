import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import javafx.stage.Screen;
import javafx.stage.Stage;

// JavaFX window for the 10 hallway floor panels, fire alarm toggle, and live car positions.
public class FloorPanelWindow implements FloorPanels.Listener {

    private static final int MIN_FLOOR = 1;
    private static final int MAX_FLOOR = 10;
    private static final String OFF_BTN = "-fx-background-color: #2e3440; -fx-text-fill: #eceff4; -fx-font-weight: bold; -fx-min-width: 58;";
    private static final String ON_BTN = "-fx-background-color: #ebcb8b; -fx-text-fill: #2e3440; -fx-font-weight: bold; -fx-min-width: 58;";
    private static final String FIRE_OFF = "-fx-background-color: #4c566a; -fx-text-fill: white; -fx-font-weight: bold; -fx-padding: 6 14;";
    private static final String FIRE_ON = "-fx-background-color: #bf616a; -fx-text-fill: white; -fx-font-weight: bold; -fx-padding: 6 14;";
    private static final String CAR_HERE = "-fx-background-color: #88c0d0; -fx-text-fill: #2e3440; -fx-font-weight: bold; -fx-padding: 2 6; -fx-background-radius: 4;";
    private static final String CAR_AWAY = "-fx-background-color: #3b4252; -fx-text-fill: #616e88; -fx-padding: 2 6; -fx-background-radius: 4;";

    private final FloorPanels floorPanels;
    private final Stage stage;
    private final Button fireButton = new Button();
    private final Button[] upButtons = new Button[MAX_FLOOR + 1];
    private final Button[] downButtons = new Button[MAX_FLOOR + 1];
    private final Label[] carSummary = new Label[FloorPanels.NUM_CARS + 1];
    private final Label[][] floorCarCells = new Label[MAX_FLOOR + 1][FloorPanels.NUM_CARS + 1];
    private final int[] carFloors = new int[FloorPanels.NUM_CARS + 1];

    public FloorPanelWindow(FloorPanels floorPanels) {
        this.floorPanels = floorPanels;

        fireButton.setOnAction(e -> floorPanels.setFire(!floorPanels.isFireActive()));
        updateFireUi(floorPanels.isFireActive());

        HBox carBar = new HBox(8);
        carBar.setAlignment(Pos.CENTER_LEFT);
        for (int car = 1; car <= FloorPanels.NUM_CARS; car++) {
            carFloors[car] = MIN_FLOOR;
            carSummary[car] = new Label("C" + car + ": F1 •");
            carSummary[car].setStyle("-fx-background-color: #3b4252; -fx-text-fill: #e5e9f0; -fx-padding: 4 8; -fx-background-radius: 4; -fx-font-weight: bold;");
            carBar.getChildren().add(carSummary[car]);
        }

        GridPane grid = new GridPane();
        grid.setHgap(8);
        grid.setVgap(5);

        for (int floor = MAX_FLOOR; floor >= MIN_FLOOR; floor--) {
            int row = MAX_FLOOR - floor;
            int f = floor;

            Label floorLbl = new Label(String.format("Floor %2d", floor));
            floorLbl.setStyle("-fx-text-fill: #eceff4; -fx-font-weight: bold; -fx-min-width: 64;");
            grid.add(floorLbl, 0, row);

            if (floor < MAX_FLOOR) {
                Button up = new Button("▲ UP");
                up.setStyle(OFF_BTN);
                up.setOnAction(e -> floorPanels.pressFloor(f, CCManager.Direction.UP));
                upButtons[floor] = up;
                grid.add(up, 1, row);
            }
            if (floor > MIN_FLOOR) {
                Button down = new Button("▼ DN");
                down.setStyle(OFF_BTN);
                down.setOnAction(e -> floorPanels.pressFloor(f, CCManager.Direction.DOWN));
                downButtons[floor] = down;
                grid.add(down, 2, row);
            }

            HBox carsAtFloor = new HBox(4);
            carsAtFloor.setAlignment(Pos.CENTER_LEFT);
            for (int car = 1; car <= FloorPanels.NUM_CARS; car++) {
                Label cell = new Label("C" + car);
                cell.setStyle(floor == MIN_FLOOR ? CAR_HERE : CAR_AWAY);
                floorCarCells[floor][car] = cell;
                carsAtFloor.getChildren().add(cell);
            }
            grid.add(carsAtFloor, 3, row);
        }

        HBox header = new HBox(12, fireButton, carBar);
        header.setAlignment(Pos.CENTER_LEFT);

        VBox root = new VBox(10, header, grid);
        root.setPadding(new Insets(12));
        root.setStyle("-fx-background-color: #242933;");

        stage = new Stage();
        stage.setTitle("Hallway Floor Panels");
        stage.setScene(new Scene(root));
        stage.setResizable(false);
        var bounds = Screen.getPrimary().getVisualBounds();
        stage.setX(bounds.getMinX() + 16);
        stage.setY(bounds.getMinY() + 16);

        floorPanels.setListener(this);
    }

    public void show() {
        stage.show();
    }

    @Override
    public void onButtonChanged(int floor, CCManager.Direction dir, boolean lit) {
        runFx(() -> {
            Button btn = (dir == CCManager.Direction.UP) ? upButtons[floor] : downButtons[floor];
            if (btn != null) {
                btn.setStyle(lit ? ON_BTN : OFF_BTN);
            }
        });
    }

    @Override
    public void onFireChanged(boolean active) {
        runFx(() -> updateFireUi(active));
    }

    @Override
    public void onCarStatusChanged(int car, int floor, int dir, boolean stopped) {
        runFx(() -> {
            int prev = carFloors[car];
            if (prev >= MIN_FLOOR && prev <= MAX_FLOOR) {
                floorCarCells[prev][car].setStyle(CAR_AWAY);
                floorCarCells[prev][car].setText("C" + car);
            }
            carFloors[car] = floor;
            String arrow = dir == 1 ? "↑" : (dir == 2 ? "↓" : "•");
            floorCarCells[floor][car].setStyle(CAR_HERE);
            floorCarCells[floor][car].setText("C" + car + arrow);
            carSummary[car].setText("C" + car + ": F" + floor + " " + arrow + (stopped ? "" : "*"));
        });
    }

    private void updateFireUi(boolean active) {
        fireButton.setText(active ? "FIRE ALARM: ACTIVE" : "FIRE ALARM: OFF");
        fireButton.setStyle(active ? FIRE_ON : FIRE_OFF);
    }

    private static void runFx(Runnable action) {
        if (Platform.isFxApplicationThread()) {
            action.run();
        } else {
            Platform.runLater(action);
        }
    }
}
