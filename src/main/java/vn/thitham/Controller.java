package vn.thitham;

import javafx.animation.*;
import javafx.application.Platform;
import javafx.fxml.FXML;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.*;
import javafx.scene.input.*;
import javafx.scene.layout.*;
import javafx.util.Duration;
import java.net.*;
import java.util.concurrent.*;
import static java.nio.charset.StandardCharsets.UTF_8;
import static vn.thitham.Room.Type.*;

public class Controller {
    @FXML CheckBox visibleLan;
    @FXML Button search;
    @FXML Label waiting, found;
    @FXML ComboBox<Discovery.User> users;
    private Discovery discovery;
    private VoiceUdp udp;
    private byte[] pending;
    private int searchId;
    @FXML TextField name, code, draft;
    @FXML Button host, join, leave, call, accept, mute, end;
    @FXML ComboBox<String> address;
    @FXML VBox details, profile, messages, welcome;
    @FXML HBox callBar, compose, results;
    @FXML Label localName, remoteName, status, initial, peer, hint, codeLabel, callInfo;
    @FXML ScrollPane scroll;

    private Room room;
    private ScheduledExecutorService writer;
    private enum State { IDLE, OUTGOING, INCOMING, TALKING }
    private State state = State.IDLE;
    private volatile Voice voice;
    private int seconds;
    private final Timeline clock = new Timeline(new KeyFrame(Duration.seconds(1), e -> tick()));
    private static final String TIP = "Chỉ chia sẻ mã mời qua kênh riêng tư mà bạn tin cậy.";

    @FXML void initialize() throws Exception {
        address.getItems().add("127.0.0.1");
        NetworkInterface.networkInterfaces().flatMap(NetworkInterface::inetAddresses)
                .filter(a -> a instanceof Inet4Address && a.isSiteLocalAddress())
                .forEach(a -> address.getItems().add(a.getHostAddress()));
        address.getSelectionModel().selectFirst();
        address.valueProperty().addListener((o, old, ip) -> clearSearch());
        users.setOnAction(e -> {
            if (users.getValue() != null) {
                hint.setText("Dán mã mời riêng của người đã chọn để vào phòng.");
                code.requestFocus();
            }
        });
        messages.heightProperty().addListener((o, before, after) -> scroll.setVvalue(1));
        clock.setCycleCount(Animation.INDEFINITE);
        hint.setText("Dùng 127.0.0.1 khi thử trên một máy. Với hai máy, chọn IP mạng LAN.");
    }

    private void show(Node node, boolean visible) {
        node.setManaged(visible);
        node.setVisible(visible);
    }

    @FXML void clearSearch() {
        searchId++;
        if (room == null) hint.setText(TIP);
        search.setDisable(false);
        users.getItems().clear();
        users.setValue(null);
        show(results, false);
        found.setText("Chỉ hiện người đang chờ và cho phép tìm thấy.");
    }

    @FXML void findUsers() {
        clearSearch();
        int request = searchId;
        String ip = address.getValue();
        search.setDisable(true);
        found.setText("Đang tìm trên " + ip + "…");
        Thread.startVirtualThread(() -> {
            try {
                var matches = Discovery.find(ip);
                Platform.runLater(() -> {
                    if (request != searchId) return;
                    search.setDisable(false);
                    users.getItems().setAll(matches);
                    show(results, !matches.isEmpty());
                    found.setText(matches.isEmpty() ? "Không tìm thấy ai. Kiểm tra địa chỉ mạng đã chọn."
                            : "Tìm thấy " + matches.size() + " người đang chờ. Vẫn cần mã mời riêng.");
                    if (matches.size() == 1) users.getSelectionModel().selectFirst();
                });
            } catch (Exception e) {
                Platform.runLater(() -> {
                    if (request != searchId) return;
                    search.setDisable(false);
                    found.setText("Không tìm được trên mạng này. Bạn vẫn có thể dùng mã mời.");
                });
            }
        });
    }

    @FXML void create() { connect(true); }
    @FXML void join() {
        if (room == null) { connect(false); return; }
        if (!code.isEditable() && !code.getText().isBlank()) {
            var value = new ClipboardContent();
            value.putString(code.getText());
            Clipboard.getSystemClipboard().setContent(value);
            hint.setText("Đã sao chép mã. " + TIP);
        }
    }

    private void connect(boolean hosting) {
        if (room != null) return;
        String me;
        try { me = Room.name(name.getText()); }
        catch (Exception e) { hint.setText("Nhập tên từ 1 đến 24 ký tự."); return; }
        String invite = code.getText().strip(), ip = address.getValue();
        if (!hosting && invite.isEmpty()) { hint.setText("Hãy dán mã do người tạo phòng gửi."); return; }
        Discovery.User selected = users.getValue();
        if (!hosting && selected != null && !selected.matches(invite)) {
            hint.setText("Mã mời không khớp phòng đã chọn. Tìm lại hoặc dùng đúng mã.");
            return;
        }
        boolean discoverable = hosting && visibleLan.isSelected();
        clearSearch();
        show(welcome, false);
        Room current = new Room();
        show(waiting, true);
        waiting.setText(hosting ? "Đang chuẩn bị phòng riêng…" : "Đang xác nhận mã mời…");
        room = current;
        profile.setDisable(true);
        code.setEditable(false);
        join.setDisable(true);
        show(leave, true);
        leave.setText("Hủy kết nối");
        status.setText(hosting ? "Đang tạo phòng…" : "Đang kết nối…");
        hint.setText(TIP);
        if (hosting) code.clear();
        Thread.startVirtualThread(() -> {
            try {
                String friend = hosting ? current.host(ip, me, value -> onScreen(current, () -> {
                    if (discoverable) {
                        try {
                            discovery = new Discovery(Room.local(ip), me, Integer.parseInt(value.split(":")[1]));
                            hint.setText("Đang cho phép tìm thấy tên và địa chỉ phòng. " + TIP);
                        } catch (Exception busy) {
                            hint.setText("Chưa thể hiện trên LAN. Bạn vẫn có thể chia sẻ mã riêng.");
                        }
                    }
                    waiting.setText("Đang chờ người tham gia\nChia sẻ mã mời qua kênh riêng.");
                    code.setText(value);
                    join.setText("Sao chép mã mời");
                    join.setDisable(false);
                    status.setText("Đang chờ người tham gia");
                })) : current.join(invite, me);
                onScreen(current, () -> connected(friend, current));
                while (true) {
                    Room.Frame frame = current.read();
                    if (frame.type() != PING) onScreen(current, () -> receive(frame));
                }
            } catch (Exception e) {
                onScreen(current, () -> {
                    boolean active = !compose.isDisabled();
                    leave();
                    hint.setText(active ? "Kết nối đã đóng. Hãy tạo phòng mới để tiếp tục."
                            : hosting ? "Tạo phòng thất bại. Kiểm tra JDK và IP đã chọn."
                            : "Không thể tham gia. Kiểm tra mã mời và mạng LAN.");
                });
            } finally { current.close(); }
        });
    }

    private void onScreen(Room source, Runnable action) {
        Platform.runLater(() -> { if (room == source) action.run(); });
    }

    private void hideRoom() {
        if (discovery != null) { discovery.close(); discovery = null; }
    }

    private void connected(String friend, Room current) {
        show(waiting, false);
        hideRoom();
        writer = Executors.newSingleThreadScheduledExecutor(Thread.ofVirtual().factory());
        writer.scheduleAtFixedRate(() -> write(current, PING, new byte[0]), 2, 2, TimeUnit.SECONDS);
        show(profile, false);
        show(details, true);
        localName.setText(name.getText().strip() + " (bạn)");
        remoteName.setText(friend);
        peer.setText(friend);
        initial.setText(friend.substring(0, friend.offsetByCodePoints(0, 1)).toUpperCase());
        status.setText("Đã kết nối   •   " + current.protocol() + " trực tiếp");
        show(welcome, false);
        code.clear();
        for (Node item : new Node[]{codeLabel, code, join}) show(item, false);
        leave.setText("Rời phòng");
        hint.setText("Tin nhắn chỉ hiện trong phiên này. Rời phòng sẽ xóa cuộc trò chuyện khỏi cửa sổ.");
        compose.setDisable(false);
        call.setDisable(false);
        notice("Đã kết nối với " + friend);
        draft.requestFocus();
    }

    private void write(Room current, Room.Type type, byte[] data) {
        try { current.send(type, data); }
        catch (Exception e) { current.close(); }
    }

    private void signal(Room.Type type) {
        Room current = room;
        byte[] data = type == CALL || type == ACCEPT ? udp.offer() : new byte[0];
        writer.execute(() -> write(current, type, data));
    }

    @FXML void send() {
        String value = draft.getText().strip();
        if (value.isEmpty()) return;
        byte[] bytes = value.getBytes(UTF_8);
        if (bytes.length > 8192) { notice("Tin quá dài. Hãy chia thành nhiều tin nhỏ hơn."); return; }
        Room current = room;
        writer.execute(() -> write(current, TEXT, bytes));
        line(value, "mine", Pos.CENTER_RIGHT);
        draft.clear();
        draft.requestFocus();
    }

    private void notice(String value) { line(value, "notice", Pos.CENTER); }
    private void line(String value, String style, Pos position) {
        Label label = new Label(value);
        label.setWrapText(true);
        label.maxWidthProperty().bind(scroll.widthProperty().multiply(.76));
        label.getStyleClass().add(style);
        HBox row = new HBox(label);
        row.setAlignment(position);
        if (messages.getChildren().size() >= 250) messages.getChildren().removeFirst();
        messages.getChildren().add(row);
    }

    private void receive(Room.Frame frame) {
        switch (frame.type()) {
            case TEXT -> line(frame.text(), "theirs", Pos.CENTER_LEFT);
            case CALL -> {
                if (state == State.IDLE) { pending = frame.data(); change(State.INCOMING); }
                else if (state == State.OUTGOING) { signal(END); finish("Hai người cùng gọi. Hãy gọi lại."); }
            }
            case ACCEPT -> { if (state == State.OUTGOING) startVoice(frame.data()); }
            case END -> { if (state != State.IDLE) finish("Cuộc gọi đã kết thúc."); }
            default -> { }
        }
    }

    private void change(State next) {
        state = next;
        seconds = 0;
        clock.stop();
        call.setDisable(next != State.IDLE || compose.isDisabled());
        show(callBar, next != State.IDLE);
        show(accept, next == State.INCOMING);
        show(mute, next == State.TALKING);
        mute.setText("Tắt mic");
        end.setText(next == State.INCOMING ? "Từ chối" : "Kết thúc");
        callInfo.setText(switch (next) {
            case INCOMING -> "Cuộc gọi đến";
            case OUTGOING -> "Đang gọi…";
            case TALKING -> "Đang nói  00:00";
            default -> "";
        });
        if (next != State.IDLE) clock.playFromStart();
    }

    private void tick() {
        seconds++;
        if (state == State.TALKING) callInfo.setText("Đang nói  %02d:%02d".formatted(seconds/60, seconds%60));
        else if (seconds >= 30) hangUp();
    }

    @FXML void dial() {
        try {
            udp = room.openVoice();
            change(State.OUTGOING);
            signal(CALL);
        } catch (SocketException e) { notice("Không thể mở cổng UDP cho cuộc gọi."); }
    }

    @FXML void answer() { if (state == State.INCOMING) startVoice(pending); }

    private void startVoice(byte[] offer) {
        Voice audio = new Voice();
        Room current = room;
        voice = audio;
        try {
            if (state == State.INCOMING) udp = current.openVoice();
            VoiceUdp channel = udp;
            channel.connect(offer);
            Runnable failure = () -> onScreen(current, () -> {
                if (voice == audio) {
                    signal(END);
                    finish("Cuộc gọi bị gián đoạn. Kiểm tra thiết bị và kết nối UDP.");
                }
            });
            channel.listen(audio::play, failure);
            audio.start(data -> {
                if (voice != audio) return;
                try { channel.send(data); }
                catch (Exception e) { failure.run(); }
            }, failure);
            if (state == State.INCOMING) signal(ACCEPT);
            pending = null;
            change(State.TALKING);
        } catch (Exception e) {
            signal(END);
            finish("Không mở được cuộc gọi. Kiểm tra mic, loa và kết nối UDP.");
        }
    }

    @FXML void toggleMic() {
        voice.muted = !voice.muted;
        mute.setText(voice.muted ? "Bật mic" : "Tắt mic");
    }
    @FXML void hangUp() {
        signal(END);
        finish(state == State.INCOMING ? "Đã từ chối cuộc gọi." : "Cuộc gọi đã kết thúc.");
    }
    private void finish(String text) {
        pending = null;
        Voice oldVoice = voice;
        voice = null;
        if (udp != null) { udp.close(); udp = null; }
        if (oldVoice != null) oldVoice.close();
        change(State.IDLE);
        if (text != null) notice(text);
    }

    @FXML void leave() {
        show(waiting, false);
        hideRoom();
        clearSearch();
        Room old = room;
        room = null;
        compose.setDisable(true);
        finish(null);
        if (writer != null) writer.shutdownNow();
        if (old != null) Thread.startVirtualThread(old::close);
        messages.getChildren().clear();
        draft.clear();
        code.clear();
        show(profile, true);
        show(details, false);
        remoteName.setText("");
        profile.setDisable(false);
        code.setEditable(true);
        join.setDisable(false);
        join.setText("Tham gia phòng");
        for (Node item : new Node[]{codeLabel, code, join, welcome}) show(item, true);
        show(leave, false);
        visibleLan.setSelected(false);
        status.setText("Chưa kết nối");
        peer.setText("Phòng riêng");
        initial.setText("?");
        hint.setText(TIP);
    }
}

