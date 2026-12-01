import javafx.geometry.Insets;
import javafx.scene.Scene;
import javafx.scene.layout.HBox;
import javafx.stage.Screen;
import javafx.stage.Stage;

/**
 * Displays one window showing the cabin panels for all 4 elevator cars side by side.
 */
public class CabinPanelWindow {
    private static final String HEADER = "Elevator Cabin Panels";
    private static final double SPACER = 12;
    private final Stage stage;

    public CabinPanelWindow(CabinCalls cabinCalls) {
        HBox panel = new HBox(SPACER);
        panel.setPadding(new Insets(SPACER));
        panel.setStyle("-fx-background-color: #b8b8b8;");

        for (int i = 1; i <= CabinCalls.NUM_CARS; i++) {
            panel.getChildren().add(cabinCalls.getGui(i));
        }

        stage = new Stage();
        stage.setTitle(HEADER);
        stage.setScene(new Scene(panel));
        stage.setResizable(false);
        stage.setOnShown(e -> {
            var bounds = Screen.getPrimary().getVisualBounds();
            stage.setX(Math.max(bounds.getMinX(), bounds.getMaxX() - stage.getWidth() - 16));
            stage.setY(bounds.getMinY() + 16);
        });
    }

    public void show() {
        stage.show();
    }

    public void hide() {
        stage.hide();
    }
}
