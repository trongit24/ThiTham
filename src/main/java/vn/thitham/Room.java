package vn.thitham;

import javax.net.ssl.*;
import java.io.*;
import java.net.*;
import java.security.MessageDigest;
import java.util.function.Consumer;
import static java.nio.charset.StandardCharsets.UTF_8;

final class Room implements AutoCloseable {
    enum Type { TEXT, CALL, ACCEPT, END, PING, CHAT, NOTE_PART, NOTE, RECALL, DELIVERED, SEEN, TYPING, AVATAR,
        FRIEND, FRIEND_OK, FRIEND_NO, FILE_OFFER, FILE_NEXT, FILE_DATA, FILE_HASH, FILE_OK, FILE_CANCEL }
    record Frame(Type type, byte[] data) {
        String text() { return new String(data, UTF_8); }
    }
    private volatile SSLServerSocket listener;
    private volatile SSLSocket socket;
    private volatile boolean closed;
    private DataOutputStream out;
    private DataInputStream in;

    static InetAddress local(String ip) throws IOException {
        if (!ip.matches("[0-9]{1,3}(\\.[0-9]{1,3}){3}")) throw new IOException();
        InetAddress address = InetAddress.getByName(ip);
        if (!address.isSiteLocalAddress() && !address.isLoopbackAddress()) throw new IOException();
        return address;
    }

    static String name(String value) throws IOException {
        if (value.isBlank() || value.length() > 24 || value.chars().anyMatch(Character::isISOControl))
            throw new IOException();
        return value.strip();
    }

    String host(String ip, String me, Consumer<String> showCode) throws Exception {
        Identity id = Identity.create();
        String token = Identity.encode(Identity.randomBytes(18));
        try (var server = (SSLServerSocket)id.context().getServerSocketFactory()
                .createServerSocket(0, 4, local(ip))) {
            listener = server;
            if (closed) throw new IOException();
            showCode.accept(String.join(":", ip, "" + server.getLocalPort(), id.fingerprint(), token));
            while (!closed) {
                socket = (SSLSocket)server.accept();
                try {
                    prepare();
                    if (!MessageDigest.isEqual(token.getBytes(UTF_8), in.readUTF().getBytes(UTF_8)))
                        throw new IOException();
                    String peer = name(in.readUTF());
                    out.writeUTF(name(me));
                    out.flush();
                    return peer;
                } catch (IOException refused) {
                    socket.close(); // Mã sai hoặc hết thời gian bắt tay, tiếp tục chờ.
                }
            }
            throw new IOException();
        }
    }

    String join(String code, String me) throws Exception {
        String[] fields = code.strip().split(":");
        if (fields.length != 4 || !fields[2].matches("[A-Za-z0-9_-]{43}") ||
                !fields[3].matches("[A-Za-z0-9_-]{24}")) throw new IOException();
        var context = Identity.guest(fields[2]);
        socket = (SSLSocket)context.getSocketFactory().createSocket();
        if (closed) { socket.close(); throw new IOException(); }
        socket.connect(new InetSocketAddress(local(fields[0]), Integer.parseInt(fields[1])), 6000);
        prepare();
        out.writeUTF(fields[3]);
        out.writeUTF(name(me));
        out.flush();
        return name(in.readUTF());
    }

    private void prepare() throws IOException {
        if (closed) throw new IOException();
        socket.setEnabledProtocols(new String[]{"TLSv1.3"});
        socket.setSoTimeout(8000);
        socket.setTcpNoDelay(true);
        socket.startHandshake();
        in = new DataInputStream(socket.getInputStream());
        out = new DataOutputStream(new BufferedOutputStream(socket.getOutputStream()));
    }

    VoiceUdp openVoice() throws SocketException {
        return new VoiceUdp(socket.getLocalAddress(), socket.getInetAddress());
    }

    private static void validate(Type type, int size) throws IOException {
        boolean valid = switch (type) {
            case CALL, ACCEPT -> size == VoiceUdp.OFFER_SIZE;
            case TEXT -> size > 0 && size <= 8192;
            case END, PING, FRIEND, FRIEND_OK, FRIEND_NO -> size == 0;
            case CHAT -> size > 16 && size <= 8208;
            case NOTE_PART -> size == 32000;
            case NOTE -> size > 16 && size <= 32016 && size % 2 == 0;
            case RECALL, DELIVERED, SEEN, FILE_NEXT, FILE_OK, FILE_CANCEL -> size == 8;
            case AVATAR -> size == 0 || size == 19200;
            case TYPING -> size == 1;
            case FILE_OFFER -> size > 16 && size <= 1040;
            case FILE_DATA -> size > 8 && size <= 8 + FileTransfer.BLOCK;
            case FILE_HASH -> size == 40;
        };
        if (!valid) throw new IOException("Khung dữ liệu không hợp lệ");
    }

    String peerIP() { return socket.getInetAddress().getHostAddress(); }
    String protocol() { return socket.getSession().getProtocol(); }
    synchronized void send(Type type, byte[] bytes) throws IOException {
        if (closed) throw new IOException();
        validate(type, bytes.length);
        out.writeByte(type.ordinal());
        out.writeShort(bytes.length);
        out.write(bytes);
        out.flush();
    }

    Frame read() throws IOException {
        int tag = in.readUnsignedByte();
        int size = in.readUnsignedShort();
        if (tag >= Type.values().length) throw new IOException();
        Type type = Type.values()[tag];
        validate(type, size);
        byte[] data = new byte[size];
        in.readFully(data);
        return new Frame(type, data);
    }

    @Override public void close() {
        closed = true;
        try { if (listener != null) listener.close(); } catch (IOException ignored) {}
        try { if (socket != null) socket.close(); } catch (IOException ignored) {}
    }
}
