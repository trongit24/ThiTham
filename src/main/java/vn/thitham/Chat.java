package vn.thitham;

import javafx.animation.PauseTransition;
import javafx.application.Platform;
import javafx.geometry.*;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import javafx.util.Duration;
import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.util.*;
import java.util.function.*;
import static java.nio.charset.StandardCharsets.UTF_8;
import static vn.thitham.Room.Type.*;

// Một Chat thuộc đúng một phiên. Số dương do chủ phòng cấp, số âm do khách cấp.
final class Chat {
    private final Controller ui;
    private final Room room;
    private final boolean host;
    private final Map<Long, Item> items = new LinkedHashMap<>();
    private final PauseTransition typing = new PauseTransition(Duration.seconds(2));
    private final PauseTransition hideTyping = new PauseTransition(Duration.seconds(3));
    private final ByteArrayOutputStream parts = new ByteArrayOutputStream();
    private long number, lastPeer, reply, lastTyping;
    private boolean closed;

    Chat(Controller ui, Room room, boolean host) {
        this.ui = ui;
        this.room = room;
        this.host = host;
        typing.setOnFinished(e -> stopTyping());
        hideTyping.setOnFinished(e -> ui.typing(false));
    }

    void editing(String value) {
        if (value.isBlank()) { stopTyping(); return; }
        long now = System.currentTimeMillis();
        if (now - lastTyping > 900) {
            ui.post(room, TYPING, new byte[]{1});
            lastTyping = now;
        }
        typing.playFromStart();
    }

    private void stopTyping() {
        typing.stop();
        if (lastTyping != 0) ui.post(room, TYPING, new byte[]{0});
        lastTyping = 0;
    }

    private void ack(Room.Type type, long id) {
        ui.post(room, type, ByteBuffer.allocate(8).putLong(id).array());
    }

    void quote(long id) {
        Item item = items.get(id);
        reply = item == null || item.removed ? 0 : id;
        ui.replyTo(reply == 0 ? "" : item.preview());
        ui.draft.requestFocus();
    }

    void send(byte[] data, boolean audio) {
        long id = host ? ++number : -(++number);
        long target = reply;
        Item item = add(id, target, data, audio, true);
        quote(0);
        ui.enqueue(room, () -> {
            int offset = 0;
            while (data.length - offset > 32000) {
                room.send(NOTE_PART, Arrays.copyOfRange(data, offset, offset + 32000));
                offset += 32000;
            }
            byte[] frame = ByteBuffer.allocate(16 + data.length - offset).putLong(id).putLong(target)
                    .put(data, offset, data.length - offset).array();
            room.send(audio ? NOTE : CHAT, frame);
            Platform.runLater(() -> { if (!closed) item.mark(1); });
        });
    }

    void receive(Room.Frame frame) {
        ByteBuffer bytes = ByteBuffer.wrap(frame.data());
        switch (frame.type()) {
            case TYPING -> {
                ui.typing(bytes.get() != 0);
                hideTyping.playFromStart();
            }
            case DELIVERED, SEEN, RECALL -> {
                Item item = items.get(bytes.getLong());
                if (item == null) return;
                if (frame.type() == RECALL && !item.mine) item.retract();
                else if (item.mine && frame.type() != RECALL) item.mark(frame.type() == SEEN ? 3 : 2);
            }
            case NOTE_PART -> {
                if (parts.size() + bytes.remaining() >= VoiceNote.LIMIT) { room.close(); return; }
                parts.writeBytes(frame.data());
            }
            case CHAT, NOTE -> {
                long id = bytes.getLong(), target = bytes.getLong();
                boolean audio = frame.type() == NOTE;
                byte[] data = Arrays.copyOfRange(frame.data(), 16, frame.data().length);
                if (audio) {
                    parts.writeBytes(data);
                    data = parts.toByteArray();
                    parts.reset();
                }
                if ((host ? id >= 0 || id >= lastPeer : id <= lastPeer) ||
                        (audio && (data.length > VoiceNote.LIMIT || data.length % 2 != 0))) {
                    room.close();
                    return;
                }
                lastPeer = id;
                add(id, target, data, audio, false);
                ui.typing(false);
                ack(DELIVERED, id);
                Platform.runLater(this::seen);
            }
            default -> {}
        }
    }

    void seen() {
        if (closed || ui.scroll.getScene() == null || !ui.scroll.getScene().getWindow().isFocused()) return;
        var viewport = ui.scroll.lookup(".viewport");
        if (viewport == null || !ui.scroll.isVisible()) return;
        Bounds visible = viewport.localToScene(viewport.getBoundsInLocal());
        for (Item item : items.values()) {
            if (item.mine || item.read || item.removed || item.box.getScene() == null) continue;
            Bounds b = item.box.localToScene(item.box.getBoundsInLocal());
            if (b.getHeight() > 0 && visible.intersects(b)) {
                item.read = true;
                ack(SEEN, item.id);
            }
        }
    }

    private Item add(long id, long target, byte[] data, boolean audio, boolean mine) {
        Item item = new Item(id, target, data, audio, mine);
        HBox row = new HBox(item.box);
        row.setAlignment(mine ? Pos.CENTER_RIGHT : Pos.CENTER_LEFT);
        ui.append(row);
        items.values().removeIf(i -> {
            if (i.box.getScene() != null) return false;
            if (i.id == reply) quote(0);
            for (Item other : items.values())
                if (other.target == i.id) other.quoted.setText("↪ Tin trước đó");
            return true;
        });
        items.put(id, item);
        return item;
    }

    void close() {
        closed = true;
        typing.stop();
        hideTyping.stop();
        ui.typing(false);
        ui.replyTo("");
        items.clear();
        parts.reset();
    }

    private final class Item {
        final long id, target;
        final boolean mine;
        final VBox box = new VBox(4);
        final Label status = new Label("Đang gửi…");
        final Label quoted = new Label();
        String text;
        boolean removed, read;
        int phase;

        Item(long id, long target, byte[] data, boolean audio, boolean mine) {
            this.id = id;
            this.target = target;
            this.mine = mine;
            box.getStyleClass().addAll("bubble", mine ? "mine" : "theirs");
            box.maxWidthProperty().bind(ui.scroll.widthProperty().multiply(.74));
            box.setMinWidth(0);
            if (target != 0) {
                Item original = items.get(target);
                quoted.setText("↪ " + (original == null ? "Tin trước đó" : original.preview()));
                quoted.getStyleClass().add("quote");
                box.getChildren().add(quoted);
            }
            if (audio) {
                text = "Tin nhắn thoại";
                Button play = new Button("▶  Nghe   " + Math.max(1,(data.length+31999)/32000) + " giây");
                play.getStyleClass().add("play");
                play.setOnAction(e -> ui.play(data,play));
                box.getChildren().add(play);
            } else {
                text = new String(data, UTF_8);
                Label label = new Label(text);
                label.setWrapText(true);
                label.getStyleClass().add("contentText");
                label.setMinWidth(0);
                box.getChildren().add(label);
            }
            Button answer = action("Trả lời", () -> quote(id));
            HBox actions = new HBox(8, answer);
            actions.setAlignment(Pos.CENTER_RIGHT);
            if (mine) {
                status.getStyleClass().add("receipt");
                actions.getChildren().addAll(action("Thu hồi", () -> { ack(RECALL, id); retract(); }),status);
            }
            box.getChildren().add(actions);
        }

        Button action(String title, Runnable run) {
            Button button = new Button(title);
            button.getStyleClass().add("inline");
            button.setOnAction(e -> run.run());
            return button;
        }

        String preview() {
            String shortText = text.codePointCount(0,text.length()) <= 42 ? text : text.substring(0,text.offsetByCodePoints(0,40)) + "…";
            return (mine ? "Bạn" : ui.peer.getText()) + " · " + shortText;
        }

        void mark(int value) {
            if (value <= phase || removed) return;
            phase = value;
            status.setText(switch (phase) { case 1 -> "Đã gửi"; case 2 -> "Đã nhận"; default -> "Đã xem"; });
        }

        void retract() {
            if (removed) return;
            removed = true;
            if (reply == id) quote(0);
            if (ui.isPlaying(box)) ui.stopNote();
            text = "Tin nhắn đã thu hồi";
            box.getChildren().setAll(new Label(text));
            box.getStyleClass().setAll("withdrawn");
            for (Item item : items.values()) if (item.target == id) item.quoted.setText("↪ " + text);
        }
    }
}
