package vn.thitham;

import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.*;
import java.nio.ByteBuffer;
import java.util.concurrent.*;
import static org.junit.jupiter.api.Assertions.*;
import static vn.thitham.Room.Type.*;

@Timeout(20)
class TransferTest {
    @TempDir Path folder;
    final BlockingQueue<FileTransfer.Status> left = new LinkedBlockingQueue<>();
    final BlockingQueue<FileTransfer.Status> right = new LinkedBlockingQueue<>();
    FileTransfer a, b;
    boolean corrupt;

    @BeforeEach void setup() {
        a = new FileTransfer((type,data) -> {
            if (corrupt && type == FILE_HASH) data[8] ^= 1;
            b.receive(new Room.Frame(type,data));
        },left::add);
        b = new FileTransfer((type,data) -> a.receive(new Room.Frame(type,data)),right::add);
    }

    @AfterEach void close() { a.close(); b.close(); }

    FileTransfer.Status ended(BlockingQueue<FileTransfer.Status> queue) throws Exception {
        FileTransfer.Status s;
        do { s = queue.take(); } while (s.active());
        return s;
    }

    long offer(int size) throws Exception {
        byte[] bytes = new byte[size];
        new java.util.Random(5).nextBytes(bytes);
        Path path = Files.write(folder.resolve("Đồ án.txt"),bytes);
        a.offer(path);
        var invitation = right.take();
        assertTrue(invitation.waiting());
        assertEquals("Đồ án.txt",invitation.name());
        return invitation.id();
    }

    @Test void multiBlockAndEmpty() throws Exception {
        for (int n : new int[]{1024001,0}) {
            long id = offer(n);
            Path received = folder.resolve("nhận" + n);
            assertFalse(Files.exists(received));
            b.accept(id,received);
            assertEquals(n,ended(right).done());
            assertEquals("Bên kia đã nhận đủ",ended(left).label());
            assertEquals(-1,Files.mismatch(folder.resolve("Đồ án.txt"),received));
        }
    }

    @Test void rejectAndRetryWithoutOverwrite() throws Exception {
        long id = offer(777);
        Path old = Files.writeString(folder.resolve("cũ.txt"),"giữ nguyên");
        b.accept(id,old);
        assertTrue(right.take().waiting());
        b.cancel(id);
        assertFalse(ended(left).active());
        ended(right);
        assertEquals("giữ nguyên",Files.readString(old));
    }

    @Test void wrongChecksumLeavesNoFile() throws Exception {
        corrupt = true;
        long id = offer(72000);
        b.accept(id,folder.resolve("không lưu"));
        assertTrue(ended(right).label().contains("SHA-256"));
        ended(left);
        try (var paths = Files.list(folder)) { assertEquals(1,paths.count()); }
    }

    @Test void cancelDuringReceiveDeletesPartial() throws Exception {
        long id = offer(4_000_000);
        b.accept(id,folder.resolve("dang-nhan"));
        assertTrue(right.take().active());
        b.cancel(id);
        assertEquals("Đã hủy",ended(right).label());
        ended(left);
        try (var paths = Files.list(folder)) { assertEquals(1,paths.count()); }
    }
}
