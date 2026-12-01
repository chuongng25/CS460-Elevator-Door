import javafx.geometry.Insets;
import javafx.scene.Scene;
import javafx.scene.layout.HBox;
import javafx.stage.Stage;

/**
 * A class that displays one window showing the cabin panels for all 4 elevator
 * cars side by side.
 * The elevator panels GUI was provided by T02
 * -a passenger facing floor button lgiths it and CabinCalls publishes CABIN_CALL
 * to the bus
 * - a press from another device on the bus will light the button as well
 * - the light will reset to dark when CabinCalls.reset(cabin,floor) is called,
 * which is when the car arrives,
 */
public class CabinPanelWindow
{
	private static final String header = "Elevator Cabin Panels";
	private static final double spacer = 12;
	private final Stage stage;

	/**
	 * Window is composed of 4 seperate ElevatorPanelGUI's (T02)
	 * THere will be one per elevator.
	 * @param cabinCalls - supplies one panel for each cabin.
	 */
	public CabinPanelWindow(CabinCalls cabinCalls)
	{
		HBox panel = new HBox(spacer);

		panel.setPadding(new Insets(spacer));
		panel.setStyle("-fx-background-color: #b8b8b8;");

		for (int i = 1; i <= cabinCalls.NUM_CARS; i++) {
			panel.getChildren().add(cabinCalls.getGui(i));
		}

		stage = new Stage();
		stage.setTitle(header);
		stage.setScene(new Scene(panel));
		stage.setResizable(false);
	}

	/**
	 * Call to show the window.
	 */
	public void show()
	{
		stage.show();
	}

	/**
	 * call to hide the window.
	 */
	public void hide()
	{
		stage.hide();
	}

}
