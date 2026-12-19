package vn.thitham;

import java.io.*;
import java.net.*;
import java.util.*;
import static java.nio.charset.StandardCharsets.UTF_8;

// Chỉ tìm người đang chờ trong phòng đã bật hiển thị. Không truyền mã mời.
final class Discovery implements AutoCloseable {
    static final int PORT = 45831;
    private final DatagramSocket listener;

    record User(String name, String ip, int port) {
        @Override public String toString() { return name + "   ·   " + ip + ":" + port; }
        boolean matches(String code) { return code.startsWith(ip + ":" + port + ":"); }
    }

    private static InterfaceAddress network(InetAddress local) throws IOException {
        NetworkInterface card = NetworkInterface.getByInetAddress(local);
        if (card == null) throw new IOException();
        return card.getInterfaceAddresses().stream().filter(a -> a.getAddress().equals(local))
                .findFirst().orElseThrow(IOException::new);
    }

    private static boolean sameLan(InterfaceAddress net, InetAddress source) {
        if (!(source instanceof Inet4Address)) return false;
        if (net.getAddress().isLoopbackAddress()) return source.equals(net.getAddress());
        if (!source.isSiteLocalAddress()) return false;
        byte[] a = net.getAddress().getAddress(), b = source.getAddress();
        for (int i = 0; i < net.getNetworkPrefixLength(); i++) {
            if (((a[i/8] ^ b[i/8]) & (128 >> (i%8))) != 0) return false;
        }
        return true;
    }

    private static void send(DatagramSocket socket, String text, InetAddress target, int port)
            throws IOException {
        byte[] data = text.getBytes(UTF_8);
        socket.send(new DatagramPacket(data, data.length, target, port));
    }

    Discovery(InetAddress local, String name, int roomPort) throws IOException {
        InterfaceAddress net = network(local);
        String publicInfo = roomPort + " " + Room.name(name);
        listener = new DatagramSocket(PORT, local.isLoopbackAddress() ? local : null);
        Thread.startVirtualThread(() -> {
            try {
                while (!listener.isClosed()) {
                    var request = new DatagramPacket(new byte[96], 96);
                    listener.receive(request);
                    if (!sameLan(net, request.getAddress())) continue;
                    String query = new String(request.getData(), 0, request.getLength(), UTF_8);
                    if (!query.matches("TT2 FIND [A-Za-z0-9_-]{16}")) continue;
                    send(listener, "TT2 HERE " + query.substring(9) + " " + publicInfo,
                            request.getAddress(), request.getPort());
                }
            } catch (IOException ignored) {
                // Đóng phòng sẽ đánh thức receive().
            } finally { close(); }
        });
    }

    static List<User> find(String ip) throws IOException {
        InetAddress local = Room.local(ip);
        InterfaceAddress net = network(local);
        InetAddress target = local.isLoopbackAddress() ? local : net.getBroadcast();
        if (target == null) throw new IOException();
        String id = Identity.encode(Identity.randomBytes(12));
        String prefix = "TT2 HERE " + id + " ";
        Set<User> users = new LinkedHashSet<>();
        try (DatagramSocket socket = new DatagramSocket(0, local)) {
            socket.setBroadcast(true);
            send(socket, "TT2 FIND " + id, target, PORT);
            long end = System.nanoTime() + 1_200_000_000L;
            while (System.nanoTime() < end && users.size() < 64) {
                var p = new DatagramPacket(new byte[256], 256);
                socket.setSoTimeout((int)Math.max(1, (end - System.nanoTime()) / 1_000_000));
                try { socket.receive(p); } catch (SocketTimeoutException done) { break; }
                if (p.getPort() != PORT || !sameLan(net, p.getAddress())) continue;
                String response = new String(p.getData(), 0, p.getLength(), UTF_8);
                if (!response.startsWith(prefix)) continue;
                String[] info = response.substring(prefix.length()).split(" ", 2);
                if (info.length != 2) continue;
                try {
                    int port = Integer.parseInt(info[0]);
                    if (port > 0 && port <= 65535)
                        users.add(new User(Room.name(info[1]), p.getAddress().getHostAddress(), port));
                } catch (NumberFormatException | IOException invalid) { /* Bỏ phản hồi sai. */ }
            }
        }
        return List.copyOf(users);
    }

    @Override public void close() { listener.close(); }
}
