package vn.thitham;

import javafx.application.Application;
import javafx.fxml.FXMLLoader;
import javafx.scene.Scene;
import javafx.stage.Stage;

public class Main {
    public static void main(String[] args) { Application.launch(ChatApp.class, args); }

    public static class ChatApp extends Application {
        @Override public void start(Stage stage) throws Exception {
            FXMLLoader loader = new FXMLLoader(Main.class.getResource("/chat.fxml"));
            stage.setScene(new Scene(loader.load()));
            Controller controller = loader.getController();
            stage.setTitle("Thì Thầm  •  Trò chuyện trong LAN");
            stage.setMinWidth(815);
            stage.setMinHeight(630);
            stage.setOnCloseRequest(e -> controller.leave());
            stage.show();
        }
    }
}

