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
import javafx.scene.image.*;
import javafx.stage.FileChooser;
import java.io.File;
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
    @FXML HBox callBar, results;
    @FXML VBox compose;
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
        setup();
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
        refreshBook();
        users.setValue(null);
        show(results, false);
        found.setText("Chỉ hiện người đang chờ và cho phép tìm thấy.");
    }

    @FXML void findUsers() {
        clearSearch();
        int request = searchId;
        String ip = address.getValue();
        if (!name.getText().isBlank()) book = new Contacts(name.getText().strip());
        search.setDisable(true);
        found.setText("Đang tìm trên " + ip + "…");
        Thread.startVirtualThread(() -> {
            try {
                var matches = Discovery.find(ip);
                Platform.runLater(() -> {
                    if (request != searchId) return;
                    search.setDisable(false);
                    var visible = matches.stream().filter(u -> book == null || !book.blocked(u.name(),u.ip())).toList();
                    users.getItems().setAll(visible);
                    refreshBook();
                    show(results, !visible.isEmpty());
                    found.setText(visible.isEmpty() ? "Không tìm thấy ai. Kiểm tra địa chỉ mạng đã chọn."
                            : "Tìm thấy " + visible.size() + " người đang chờ. Vẫn cần mã mời riêng.");
                    if (visible.size() == 1) users.getSelectionModel().selectFirst();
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
        this.hosting = hosting;
        show(contactsPane,false);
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
        startExtras(current,friend);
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
        if (chat == null) return;
        chat.send(bytes,false);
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
        append(row);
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
            default -> extraFrame(frame);
        }
    }

    private void change(State next) {
        if (next != State.IDLE) stopNote();
        recordButton.setDisable(next != State.IDLE);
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
        stopExtras();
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

    @FXML Label replyLabel, transferLabel, transferInfo, typingLabel, contactHint, meInitial;
    @FXML HBox replyBar, transferBar, friendBar;
    @FXML Button fileButton, saveButton, cancelFile, recordButton, cancelNote, friendButton, mode;
    @FXML ProgressBar progress;
    @FXML ImageView myImage, peerImage;
    @FXML StackPane myPortrait;
    @FXML VBox contactsPane, people;
    @FXML TextField filter;
    @FXML BorderPane root;
    @FXML ScrollPane railScroll;
    private Chat chat;
    private boolean hosting, invited;
    private Contacts book;
    private String remoteIP;
    private byte[] avatar = new byte[0];
    private VoiceNote note;
    private boolean recording;
    private Button playing;
    private FileTransfer files;
    private FileTransfer.Status transfer;
    private final Timeline recordClock = new Timeline(new KeyFrame(Duration.seconds(1), e -> recordingTick()));
    private int elapsed;

    private void setup() {
        peerImage.setClip(new javafx.scene.shape.Circle(22,22,22));
        myImage.setClip(new javafx.scene.shape.Circle(18,18,18));
        recordButton.setTooltip(new Tooltip("Ghi âm tối đa 20 giây rồi tự gửi. Bấm Hủy ghi để bỏ."));
        recordClock.setCycleCount(Animation.INDEFINITE);
        draft.textProperty().addListener((o,a,b) -> { if (chat != null) chat.editing(b); });
        scroll.vvalueProperty().addListener(o -> checkRead());
        messages.heightProperty().addListener(o -> checkRead());
        root.sceneProperty().addListener((o,old,scene) -> {
            if (scene != null) scene.windowProperty().addListener((w,prev,window) -> {
                if (window != null) window.focusedProperty().addListener((v,a,b) -> checkRead());
            });
        });
        name.textProperty().addListener((o,a,b) -> {
            meInitial.setText(b.isBlank() ? "?" : b.substring(0,b.offsetByCodePoints(0,1)).toUpperCase());
            show(contactsPane,false);
            if (room == null) show(welcome,true);
            book = null;
            clearSearch();
        });
        filter.textProperty().addListener((o,a,b) -> refreshBook());
    }

    private void checkRead() {
        Platform.runLater(() -> { if (chat != null) chat.seen(); });
    }

    @FunctionalInterface interface Task { void run() throws Exception; }
    void enqueue(Room current, Task task) {
        if (room != current || writer == null || writer.isShutdown()) return;
        writer.execute(() -> {
            try { task.run(); }
            catch (Exception e) { current.close(); }
        });
    }

    void post(Room current, Room.Type type, byte[] data) {
        enqueue(current, () -> current.send(type, data));
    }

    private void startExtras(Room current, String friend) {
        chat = new Chat(this,current,hosting);
        files = new FileTransfer((type,data) -> onScreen(current, () -> post(current,type,data)),
                update -> onScreen(current, () -> fileStatus(update)));
        book = new Contacts(name.getText().strip());
        remoteIP = current.peerIP();
        if (book.blocked(friend,remoteIP)) {
            leave();
            hint.setText("Liên hệ này đang bị chặn trong danh bạ.");
            return;
        }
        show(contactsPane,false);
        friendButton.setDisable(false);
        friendButton.setText("Kết bạn");
        if (book.saved(friend,remoteIP)) { friendButton.setText("Đã lưu"); friendButton.setDisable(true); }
        if (avatar.length > 0) post(current, AVATAR, avatar);
    }

    private void stopExtras() {
        invited = false;
        if (chat != null) chat.close();
        if (files != null) files.close();
        files = null;
        transfer = null;
        chat = null;
        stopNote();
        show(transferBar,false);
        show(friendBar,false);
        transferLabel.setText("");
        transferLabel.setTooltip(null);
        fileButton.setDisable(false);
        peerImage.setImage(null);
        initial.setVisible(true);
    }

    private void extraFrame(Room.Frame frame) {
        if (chat == null) return;
        switch (frame.type()) {
            case FILE_OFFER, FILE_DATA, FILE_NEXT, FILE_CANCEL, FILE_HASH, FILE_OK -> files.receive(frame);
            case AVATAR -> {
                peerImage.setImage(portrait(frame.data()));
                initial.setVisible(peerImage.getImage() == null);
            }
            case FRIEND -> { if (book.saved(peer.getText(),remoteIP)) post(room,FRIEND_OK,new byte[0]); else show(friendBar,true); }
            case FRIEND_OK -> { if (invited) saveFriend(); }
            case FRIEND_NO -> {
                if (!invited) return;
                invited = false;
                friendButton.setDisable(false);
                friendButton.setText("Kết bạn");
                notice("Đối phương đã từ chối lời mời.");
            }
            default -> chat.receive(frame);
        }
    }

    void append(Node row) {
        if (messages.getChildren().size() >= 250) messages.getChildren().removeFirst();
        messages.getChildren().add(row);
    }

    void typing(boolean value) {
        show(typingLabel,value);
        typingLabel.setText(value ? peer.getText() + " đang nhập…" : "");
    }
    void replyTo(String title) {
        show(replyBar,!title.isEmpty());
        replyLabel.setText("Trả lời " + title);
    }
    @FXML void unquote() { chat.quote(0); }

    @FXML void emoji() {
        ContextMenu menu = new ContextMenu();
        TilePane grid = new TilePane(4,4);
        grid.setPrefColumns(5);
        for (String icon : "😀 😊 😂 😍 🥰 😅 😎 🤔 😢 😮 😴 😡 👍 👏 🙏 ❤ 💯 🎉 🔥 ⭐".split(" ")) {
            Button b = new Button(icon);
            b.getStyleClass().add("emoji");
            b.setOnAction(e -> { draft.replaceSelection(icon); menu.hide(); draft.requestFocus(); });
            grid.getChildren().add(b);
        }
        menu.getItems().add(new CustomMenuItem(grid,false));
        menu.show(draft, javafx.geometry.Side.TOP,0,0);
    }

    @FXML void theme() {
        boolean dark = !root.getStyleClass().contains("dark");
        if (dark) root.getStyleClass().add("dark");
        else root.getStyleClass().remove("dark");
        mode.setText(dark ? "Sáng" : "Tối");
    }

    // Chỉ chuyển ảnh RGB 80 x 80, không gửi đường dẫn hay siêu dữ liệu ảnh gốc.
    private Image portrait(byte[] rgb) {
        if (rgb.length == 0) return null;
        WritableImage picture = new WritableImage(80,80);
        picture.getPixelWriter().setPixels(0,0,80,80,PixelFormat.getByteRgbInstance(),rgb,0,240);
        return picture;
    }

    @FXML void chooseAvatar() {
        FileChooser chooser = new FileChooser();
        chooser.setTitle("Chọn ảnh đại diện");
        chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("Ảnh PNG, JPEG","*.png","*.jpg","*.jpeg"));
        File file = chooser.showOpenDialog(root.getScene().getWindow());
        if (file == null) return;
        try {
            Image original = new Image(file.toURI().toString(), 512,512,true,true);
            int side = (int)Math.min(original.getWidth(),original.getHeight());
            if (original.isError() || side == 0) throw new IllegalArgumentException();
            byte[] rgb = new byte[19200];
            int pos = 0;
            for (int y=0; y<80; y++) for (int x=0; x<80; x++) {
                int color = original.getPixelReader().getArgb((int)(original.getWidth()-side)/2+x*side/80,
                        (int)(original.getHeight()-side)/2+y*side/80);
                rgb[pos++] = (byte)(color >> 16);
                rgb[pos++] = (byte)(color >> 8);
                rgb[pos++] = (byte)color;
            }
            avatar = rgb;
            updateAvatar();
        } catch (Exception e) { hint.setText("Ảnh không đọc được. Hãy chọn PNG hoặc JPEG khác."); }
    }

    @FXML void removeAvatar() { avatar = new byte[0]; updateAvatar(); }
    private void updateAvatar() {
        myImage.setImage(portrait(avatar));
        meInitial.setVisible(avatar.length == 0);
        if (chat != null) post(room, AVATAR, avatar);
    }

    @FXML void inviteFriend() {
        invited = true;
        post(room,FRIEND,new byte[0]);
        friendButton.setDisable(true);
        friendButton.setText("Đã mời");
    }

    private void saveFriend() {
        invited = false;
        book.save(peer.getText(),remoteIP,false);
        friendButton.setText("Đã lưu");
        friendButton.setDisable(true);
        show(friendBar,false);
        notice("Đã lưu " + peer.getText() + " vào danh bạ trên máy.");
    }
    @FXML void agree() { post(room,FRIEND_OK,new byte[0]); saveFriend(); }
    @FXML void decline() { post(room,FRIEND_NO,new byte[0]); show(friendBar,false); }
    @FXML void block() {
        book.save(peer.getText(),remoteIP,true);
        leave();
        hint.setText("Đã chặn liên hệ theo tên và IP. Có thể bỏ chặn trong Danh bạ.");
    }

    @FXML void contacts() {
        if (!contactsPane.isVisible()) {
            try { book = new Contacts(Room.name(name.getText())); }
            catch (Exception e) { hint.setText("Nhập tên của bạn để xem danh bạ."); name.requestFocus(); return; }
            show(contactsPane,true);
            show(welcome,false);
            refreshBook();
            findUsers();
        } else {
            show(contactsPane,false);
            show(welcome,true);
        }
    }

    private void refreshBook() {
        if (!contactsPane.isVisible()) return;
        people.getChildren().clear();
        try {
            String query = filter.getText().strip().toLowerCase();
            for (Contacts.Entry p : book.all()) {
                if (!(p.name()+" "+p.ip()).toLowerCase().contains(query)) continue;
                var foundRoom = users.getItems().stream().filter(p::matches).findFirst();
                Label title = new Label(p.name() + "   ·   " + p.ip());
                title.getStyleClass().add("peer");
                Label info = new Label(p.blocked() ? "Đã chặn" : foundRoom.isPresent() ? "Đang chờ trong LAN" : "Chưa thấy phòng");
                info.getStyleClass().add("caption");
                VBox entry = new VBox(3,title,info);
                entry.setMinWidth(0);
                entry.setMaxWidth(Double.MAX_VALUE);
                HBox.setHgrow(entry,Priority.ALWAYS);
                Button remove = new Button(p.blocked() ? "Bỏ chặn" : "Xóa");
                remove.getStyleClass().add("secondary");
                remove.setOnAction(e -> { book.remove(p); refreshBook(); });
                HBox row = new HBox(8,entry);
                if (!p.blocked() && foundRoom.isPresent()) {
                    Button pick = new Button("Chọn");
                    pick.getStyleClass().add("primary");
                    pick.setOnAction(e -> { contacts(); users.setValue(foundRoom.get()); code.requestFocus(); });
                    row.getChildren().add(pick);
                }
                row.getChildren().add(remove);
                row.setAlignment(Pos.CENTER_LEFT);
                people.getChildren().add(row);
            }
            contactHint.setText(people.getChildren().isEmpty() ? "Chưa có kết quả. Bấm Kết bạn trong phòng để thêm người." :
                    "Chọn người đang chờ, sau đó dán mã mời riêng.");
        } catch (Exception e) { contactHint.setText("Không thể đọc danh bạ cục bộ."); }
    }

    @FXML void chooseFile() {
        FileChooser chooser = new FileChooser();
        chooser.setTitle("Chọn tệp gửi riêng • tối đa 512 MiB");
        FileTransfer session = files;
        File file = chooser.showOpenDialog(root.getScene().getWindow());
        if (file != null && files == session) session.offer(file.toPath());
    }

    private void fileStatus(FileTransfer.Status update) {
        transfer = update;
        show(transferBar,update.active());
        fileButton.setDisable(update.active());
        String summary = update.name() + "  ·  " + update.label();
        if (!update.active()) { notice(summary); return; }
        transferLabel.setText(summary);
        transferLabel.setTooltip(new Tooltip(summary));
        double ratio = update.size()==0 ? 0 : (double)update.done()/update.size();
        progress.setProgress(ratio);
        transferInfo.setText(String.format("%.0f%%   •   %,d byte   •   %.1f KiB/s",ratio*100,update.size(),update.speed()/1024.0));
        show(saveButton,update.waiting());
        cancelFile.setText(update.waiting() ? "Từ chối" : "Hủy");
    }

    @FXML void saveFile() {
        var offer = transfer;
        FileChooser chooser = new FileChooser();
        chooser.setTitle("Chọn tên mới để lưu tệp");
        String safe = offer.name().replaceAll("[^\\p{L}\\p{N} _.-]","_");
        chooser.setInitialFileName("Nhan-" + safe);
        File file = chooser.showSaveDialog(root.getScene().getWindow());
        if (file != null && files != null && transfer == offer) files.accept(offer.id(),file.toPath());
    }
    @FXML void cancelTransfer() { files.cancel(transfer.id()); }

    private void recordingTick() {
        elapsed++;
        recordButton.setText("Gửi " + Math.min(20, elapsed) + "s");
    }
    @FXML void record() {
        if (recording) { note.stop(); return; }
        if (state != State.IDLE) { notice("Hãy kết thúc cuộc gọi trước khi ghi âm."); return; }
        stopNote();
        VoiceNote active = note = new VoiceNote();
        recording = true;
        show(cancelNote,true);
        recordButton.setText("Gửi 0s");
        elapsed = 0;
        recordClock.playFromStart();
        hint.setText("Đang ghi âm. Tự gửi sau 20 giây. Bấm Hủy ghi để bỏ.");
        active.record(data -> {
            if (note != active) return;
            stopNote();
            if (data.length < 3200) notice("Không có âm thanh. Kiểm tra mic hoặc ghi lâu hơn.");
            else chat.send(data,true);
        });
    }

    boolean isPlaying(VBox box) { return playing != null && box.getChildren().contains(playing); }
    void play(byte[] data, Button button) {
        if (recording || state != State.IDLE) { notice("Dừng ghi âm hoặc cuộc gọi để nghe tin."); return; }
        boolean same = playing == button;
        stopNote();
        if (same) return;
        playing = button;
        button.setText(button.getText().replace("▶  Nghe","■  Dừng"));
        VoiceNote active = note = new VoiceNote();
        active.play(data, ok -> {
            if (note != active) return;
            stopNote();
            if (!ok) notice("Không mở được loa.");
        });
    }
    @FXML void stopNote() {
        if (note != null) note.stop();
        note = null;
        if (playing != null) playing.setText(playing.getText().replace("■  Dừng","▶  Nghe"));
        playing = null;
        if (recording && room != null) hint.setText("Tin nhắn chỉ hiện trong phiên này.");
        recording = false;
        recordClock.stop();
        show(cancelNote,false);
        recordButton.setText("Ghi âm");
    }


}

