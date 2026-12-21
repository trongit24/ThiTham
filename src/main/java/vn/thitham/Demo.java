package vn.thitham;

import javafx.application.Application;
import javafx.stage.Screen;
import javafx.stage.Stage;

// Chạy tệp này khi muốn thử hai người trên cùng máy.
public class Demo {
    public static void main(String[] args) {
        Application.launch(DemoApp.class, args);
    }

    public static class DemoApp extends Main.ChatApp {
        @Override public void start(Stage first) throws Exception {
            Stage second = new Stage();
            super.start(first);
            super.start(second);
            first.setTitle("Thì Thầm  •  Cửa sổ A");
            second.setTitle("Thì Thầm  •  Cửa sổ B");

            var area = Screen.getPrimary().getVisualBounds();
            double width = Math.max(first.getMinWidth(), Math.min(first.getWidth(), area.getWidth() / 2));
            first.setWidth(width);
            second.setWidth(width);
            first.setX(area.getMinX());
            second.setX(area.getMaxX() - width);
        }
    }
}
