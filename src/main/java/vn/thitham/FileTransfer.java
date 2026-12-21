package vn.thitham;

import java.io.*;
import java.nio.ByteBuffer;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.UUID;
import java.util.concurrent.*;
import java.util.function.*;
import static java.nio.charset.StandardCharsets.UTF_8;
import static vn.thitham.Room.Type.*;

// Mỗi phòng truyền một tệp tại một thời điểm. Mọi thao tác đĩa chạy theo thứ tự.
final class FileTransfer implements AutoCloseable {
    static final long LIMIT = 512L * 1024 * 1024;
    static final int BLOCK = 32768;
    record Status(long id, String name, String label, long done, long size, long speed,
                  boolean waiting, boolean active) {}

    private final ExecutorService worker = Executors.newSingleThreadExecutor(Thread.ofVirtual().factory());
    private final BiConsumer<Room.Type, byte[]> send;
    private final Consumer<Status> view;
    private long id, size, done, start, lastUpdate;
    private String name;
    private Path source, destination, temp;
    private InputStream input;
    private OutputStream output;
    private MessageDigest digest;
    private boolean waiting, sentHash;
    private volatile boolean closed;

    FileTransfer(BiConsumer<Room.Type, byte[]> send, Consumer<Status> view) {
        this.send = send;
        this.view = view;
    }

    private void status(String text, boolean active) {
        long now = System.nanoTime();
        long rate = start == 0 ? 0 : (long)(done * 1e9 / Math.max(1, now - start));
        view.accept(new Status(id, name, text, done, size, rate, waiting, active));
        lastUpdate = now;
    }

    private void emit(Room.Type type, long key, byte[] body) {
        send.accept(type, ByteBuffer.allocate(8 + body.length).putLong(key).put(body).array());
    }

    private void signal(Room.Type type) { emit(type, id, new byte[0]); }

    private void begin(long key, String title, long length) throws IOException {
        id = key;
        name = title;
        size = length;
        if (id == 0 || size < 0 || size > LIMIT || name.isBlank() || name.length() > 255 ||
                name.codePoints().anyMatch(c -> Character.isISOControl(c) || Character.getType(c) == Character.FORMAT))
            throw new IOException();
    }

    void offer(Path file) {
        worker.execute(() -> {
            if (id != 0 || closed) return;
            try {
                begin(UUID.randomUUID().getLeastSignificantBits(), file.getFileName().toString(), Files.size(file));
                source = file;
                byte[] title = name.getBytes(UTF_8);
                emit(FILE_OFFER, id, ByteBuffer.allocate(8 + title.length).putLong(size).put(title).array());
                status("Chờ đồng ý", true);
            } catch (IOException e) { finish("Không đọc được tệp hoặc vượt 512 MiB"); }
        });
    }

    void accept(long key, Path path) {
        worker.execute(() -> {
            if (id != key || !waiting || closed) return;
            try {
                destination = path.toAbsolutePath();
                if (Files.exists(destination, LinkOption.NOFOLLOW_LINKS)) {
                    status("Tên đã có, chọn tên khác", true);
                    return;
                }
                temp = Files.createTempFile(destination.getParent(), ".thitham-", ".part");
                output = new BufferedOutputStream(Files.newOutputStream(temp));
                digest = MessageDigest.getInstance("SHA-256");
                start = System.nanoTime();
                waiting = false;
                status("Đang nhận", true);
                signal(FILE_NEXT);
            } catch (Exception e) { abort("Không thể tạo tệp"); }
        });
    }

    void cancel(long key) {
        worker.execute(() -> { if (key == id && id != 0) abort(waiting ? "Đã từ chối" : "Đã hủy"); });
    }

    void receive(Room.Frame frame) {
        if (closed) return;
        worker.execute(() -> {
            if (closed) return;
            ByteBuffer b = ByteBuffer.wrap(frame.data());
            long key = b.getLong();
            try {
                if (frame.type() == FILE_OFFER) {
                    if (id != 0 || key == 0) { emit(FILE_CANCEL, key, new byte[0]); return; }
                    long bytes = b.getLong();
                    begin(key, UTF_8.decode(b).toString(), bytes);
                    waiting = true;
                    status("Muốn gửi cho bạn", true);
                    return;
                }
                if (key != id || id == 0) return;
                switch (frame.type()) {
                    case FILE_NEXT -> sendBlock();
                    case FILE_DATA -> {
                        if (output == null || done + b.remaining() > size) throw new IOException();
                        output.write(b.array(), 8, b.remaining());
                        digest.update(b.array(), 8, b.remaining());
                        progress(b.remaining(), "Đang nhận");
                        signal(FILE_NEXT);
                    }
                    case FILE_HASH -> {
                        if (output == null || done != size ||
                                !MessageDigest.isEqual(digest.digest(), Arrays.copyOfRange(b.array(), 8, 40))) {
                            abort("Tệp sai kích thước hoặc SHA-256");
                            return;
                        }
                        output.close();
                        Files.move(temp, destination);
                        temp = null;
                        signal(FILE_OK);
                        finish("Đã lưu và kiểm tra SHA-256");
                    }
                    case FILE_OK -> { if (sentHash) finish("Bên kia đã nhận đủ"); }
                    case FILE_CANCEL -> finish("Đối phương đã từ chối hoặc hủy");
                    default -> throw new IOException();
                }
            } catch (Exception e) { abort("Truyền tệp thất bại"); }
        });
    }

    // Chỉ đọc khối kế tiếp khi máy nhận đã ghi khối trước.
    private void sendBlock() throws Exception {
        if (source == null || sentHash) throw new IOException();
        if (input == null) {
            input = new BufferedInputStream(Files.newInputStream(source));
            digest = MessageDigest.getInstance("SHA-256");
            start = System.nanoTime();
            status("Đang gửi", true);
        }
        if (done == size) {
            if (input.read() != -1) throw new IOException();
            sentHash = true;
            emit(FILE_HASH, id, digest.digest());
            status("Đang xác minh", true);
            return;
        }
        int count = (int)Math.min(BLOCK, size - done);
        byte[] data = input.readNBytes(count);
        if (data.length != count) throw new EOFException();
        digest.update(data);
        emit(FILE_DATA, id, data);
        progress(count, "Đang gửi");
    }

    private void progress(int count, String text) {
        done += count;
        if (done == size || System.nanoTime() - lastUpdate > 100_000_000) status(text, true);
    }

    private void abort(String reason) {
        if (id != 0 && !closed) signal(FILE_CANCEL);
        finish(reason);
    }

    private void finish(String result) {
        try { if (input != null) input.close(); } catch (IOException ignored) {}
        try { if (output != null) output.close(); } catch (IOException ignored) {}
        try { if (temp != null) Files.deleteIfExists(temp); } catch (IOException ignored) {}
        waiting = false;
        if (!closed) status(result, false);
        input = null;
        output = null;
        source = destination = temp = null;
        id = size = done = start = lastUpdate = 0;
        sentHash = false;
    }

    @Override public void close() {
        closed = true;
        worker.execute(() -> finish(""));
        worker.shutdown();
    }
}
