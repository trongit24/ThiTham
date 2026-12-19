package vn.thitham;

import javax.crypto.*;
import javax.crypto.spec.*;
import java.io.*;
import java.net.*;
import java.nio.ByteBuffer;
import java.security.GeneralSecurityException;
import java.util.function.Consumer;

// Mỗi cuộc gọi có hai khóa ngẫu nhiên độc lập, mỗi chiều một khóa.
// Chỉ gửi offer() qua kết nối TLS đã xác thực của Room.
final class VoiceUdp implements AutoCloseable {
    static final int OFFER_SIZE = 2 + 32;
    static final int PCM_SIZE = 640;
    private static final int PACKET_SIZE = 8 + PCM_SIZE + 16;
    private final DatagramSocket socket;
    private final InetAddress peer;
    private final SecretKeySpec sendKey = new SecretKeySpec(Identity.randomBytes(32), "AES");
    private SecretKeySpec receiveKey;
    private long sent, received;

    VoiceUdp(InetAddress local, InetAddress peer) throws SocketException {
        this.peer = peer;
        socket = new DatagramSocket(0, local);
    }

    byte[] offer() {
        return ByteBuffer.allocate(OFFER_SIZE).putShort((short)socket.getLocalPort())
                .put(sendKey.getEncoded()).array();
    }

    void connect(byte[] offer) throws IOException {
        if (receiveKey != null || offer.length != OFFER_SIZE) throw new IOException();
        int port = Short.toUnsignedInt(ByteBuffer.wrap(offer).getShort());
        if (port == 0) throw new IOException();
        // Địa chỉ đích luôn lấy từ kết nối TCP, không nhận IP từ gói UDP.
        socket.connect(new InetSocketAddress(peer, port));
        receiveKey = new SecretKeySpec(offer, 2, 32, "AES");
    }

    private static Cipher cipher(int mode, SecretKey key, long seq) throws GeneralSecurityException {
        byte[] nonce = ByteBuffer.allocate(12).putInt(0).putLong(seq).array();
        Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
        c.init(mode, key, new GCMParameterSpec(128, nonce));
        return c;
    }

    synchronized byte[] seal(byte[] pcm) throws GeneralSecurityException {
        if (pcm.length != PCM_SIZE || sent == Long.MAX_VALUE) throw new GeneralSecurityException();
        long seq = ++sent;
        byte[] encrypted = cipher(Cipher.ENCRYPT_MODE, sendKey, seq).doFinal(pcm);
        return ByteBuffer.allocate(PACKET_SIZE).putLong(seq).put(encrypted).array();
    }

    byte[] open(byte[] packet, int length) throws GeneralSecurityException {
        if (length != PACKET_SIZE) return null;
        long seq = ByteBuffer.wrap(packet).getLong();
        if (seq <= received) return null; // Bỏ gói lặp hoặc đến muộn.
        try {
            byte[] pcm = cipher(Cipher.DECRYPT_MODE, receiveKey, seq).doFinal(packet, 8, length - 8);
            received = seq; // Chỉ cập nhật sau khi xác thực thành công.
            return pcm;
        } catch (AEADBadTagException invalid) { return null; }
    }

    void send(byte[] pcm) throws IOException, GeneralSecurityException {
        byte[] data = seal(pcm);
        socket.send(new DatagramPacket(data, data.length));
    }

    void listen(Consumer<byte[]> play, Runnable failure) {
        Thread.startVirtualThread(() -> {
            byte[] buffer = new byte[PACKET_SIZE + 1];
            try {
                while (!socket.isClosed()) {
                    DatagramPacket packet = new DatagramPacket(buffer, buffer.length);
                    socket.receive(packet);
                    byte[] pcm = open(buffer, packet.getLength());
                    if (pcm != null) play.accept(pcm);
                }
            } catch (Exception e) {
                if (!socket.isClosed()) failure.run();
            }
        });
    }

    @Override public void close() { socket.close(); }
}
