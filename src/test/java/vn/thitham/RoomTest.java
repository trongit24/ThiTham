package vn.thitham;

import org.junit.jupiter.api.*;
import java.io.IOException;
import java.util.concurrent.*;
import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.*;
import static vn.thitham.Room.Type.*;

@Timeout(45)
class RoomTest {
    @Test void checkInputs() {
        assertThrows(IOException.class, () -> Room.name("  "));
        assertThrows(IOException.class, () -> Room.name("x".repeat(25)));
        assertThrows(IOException.class, () -> Room.local("example.com"));
        assertThrows(IOException.class, () -> new Room().join("abc", "An"));
    }

    @Test void session() throws Exception {
        try (Room a = new Room(); Room b = new Room()) {
            var invitation = new CompletableFuture<String>();
            var waiting = new FutureTask<>(() -> a.host("127.0.0.1", "An", invitation::complete));
            Thread.startVirtualThread(waiting);
            String code = invitation.get(12, TimeUnit.SECONDS);
            String[] parts = code.split(":");
            try (Room wrong = new Room()) {
                assertThrows(IOException.class, () -> wrong.join(code.replace(parts[2], "A".repeat(43)), "Sai"));
            }
            try (Room wrong = new Room()) {
                assertThrows(IOException.class, () -> wrong.join(code.replace(parts[3], "X".repeat(24)), "Sai"));
            }
            assertEquals("An", b.join(code, "Bình"));
            assertEquals("Bình", waiting.get());
            assertEquals("TLSv1.3", a.protocol());
            assertEquals("TLSv1.3", b.protocol());
            try (Room extra = new Room()) {
                assertThrows(IOException.class, () -> extra.join(code, "Khách"));
            }
            a.send(TEXT, "Xin chào Bình!".getBytes(UTF_8));
            assertEquals("Xin chào Bình!", b.read().text());
            b.send(TEXT, "Chào An".getBytes(UTF_8));
            assertEquals("Chào An", a.read().text());
            assertThrows(IOException.class, () -> a.send(TEXT, new byte[8193]));
            assertThrows(IOException.class, () -> a.send(CALL, new byte[0]));
            try (VoiceUdp left = a.openVoice(); VoiceUdp right = b.openVoice()) {
                a.send(CALL, left.offer());
                var call = b.read();
                assertEquals(CALL, call.type());
                right.connect(call.data());
                b.send(ACCEPT, right.offer());
                var answer = a.read();
                assertEquals(ACCEPT, answer.type());
                left.connect(answer.data());
                var toA = new LinkedBlockingQueue<byte[]>();
                var toB = new LinkedBlockingQueue<byte[]>();
                left.listen(toA::offer, () -> toA.offer(new byte[0]));
                right.listen(toB::offer, () -> toB.offer(new byte[0]));
                for (int i=0; i<50; i++) {
                    byte[] pcm = new byte[640];
                    for (int j=0; j<320; j++) {
                        short sample = (short)(8000 * Math.sin(2*Math.PI*440*(320*i+j)/16000));
                        pcm[2*j] = (byte)sample;
                        pcm[2*j+1] = (byte)(sample >> 8);
                    }
                    left.send(pcm);
                    assertArrayEquals(pcm, toB.poll(2, TimeUnit.SECONDS));
                    right.send(pcm);
                    assertArrayEquals(pcm, toA.poll(2, TimeUnit.SECONDS));
                }
            }
            b.send(END, new byte[0]);
            assertEquals(END, a.read().type());
            a.send(TEXT, "Vẫn nhắn tin được".getBytes(UTF_8));
            assertEquals("Vẫn nhắn tin được", b.read().text());
            a.close();
            assertThrows(IOException.class, b::read);
        }
    }

    @Test void packetOrderAndAuthentication() throws Exception {
        var ip = Room.local("127.0.0.1");
        try (var a = new VoiceUdp(ip, ip); var b = new VoiceUdp(ip, ip);
             var other = new VoiceUdp(ip, ip)) {
            b.connect(a.offer());
            byte[] pcm = new byte[640];
            byte[] first = a.seal(pcm), second = a.seal(pcm), third = a.seal(pcm);
            assertEquals(664, first.length);
            assertNull(b.open(first, 663));
            assertArrayEquals(pcm, b.open(first, 664));
            assertNull(b.open(first, 664));
            byte[] invalid = third.clone();
            invalid[10] ^= 1;
            assertNull(b.open(invalid, 664));
            assertArrayEquals(pcm, b.open(third, 664));
            assertNull(b.open(second, 664));
            other.connect(other.offer());
            assertNull(other.open(a.seal(pcm), 664));
        }
    }

    @Test void discoverOnlyWhileVisible() throws Exception {
        String ip = "127.0.0.1";
        try (var visible = new Discovery(Room.local(ip), "An Bình", 23456)) {
            var found = Discovery.find(ip);
            assertEquals(1, found.size());
            assertEquals("An Bình", found.getFirst().name());
            assertTrue(found.getFirst().matches(ip + ":23456:abc:def"));
            assertFalse(found.getFirst().matches(ip + ":12345:abc:def"));
        }
        assertTrue(Discovery.find(ip).isEmpty());
    }
}
