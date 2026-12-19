package vn.thitham;

import javax.net.ssl.*;
import java.nio.file.*;
import java.security.*;
import java.security.cert.CertificateException;
import java.security.cert.X509Certificate;
import java.util.Base64;

// Chứng chỉ chỉ dùng cho một phòng. Người tham gia nhận dấu vân tay qua mã mời.
record Identity(SSLContext context, String fingerprint) {
    static String encode(byte[] data) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(data);
    }

    static Identity create() throws Exception {
        Path folder = Files.createTempDirectory("thitham-");
        Path file = folder.resolve("room.p12");
        String password = encode(randomBytes(24));
        try {
            String tool = Path.of(System.getProperty("java.home"), "bin",
                    System.getProperty("os.name").startsWith("Windows") ? "keytool.exe" : "keytool").toString();
            ProcessBuilder builder = new ProcessBuilder(tool, "-genkeypair", "-alias", "room",
                    "-keystore", file.toString(), "-storetype", "PKCS12", "-storepass:env", "ROOM_PASS",
                    "-keyalg", "EC", "-groupname", "secp256r1", "-validity", "2", "-dname", "CN=ThiTham");
            builder.environment().put("ROOM_PASS", password);
            Process process = builder.redirectErrorStream(true).start();
            process.getInputStream().readAllBytes();
            if (process.waitFor() != 0) throw new GeneralSecurityException("keytool");
            KeyStore store = KeyStore.getInstance(file.toFile(), password.toCharArray());
            var managers = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
            managers.init(store, password.toCharArray());
            SSLContext tls = SSLContext.getInstance("TLSv1.3");
            tls.init(managers.getKeyManagers(), null, null);
            return new Identity(tls, encode(hash((X509Certificate)store.getCertificate("room"))));
        } finally {
            Files.deleteIfExists(file);
            Files.deleteIfExists(folder);
        }
    }

    static byte[] randomBytes(int size) {
        byte[] bytes = new byte[size];
        new SecureRandom().nextBytes(bytes);
        return bytes;
    }

    private static byte[] hash(X509Certificate cert) throws CertificateException {
        try {
            return MessageDigest.getInstance("SHA-256").digest(cert.getEncoded());
        } catch (NoSuchAlgorithmException e) { throw new CertificateException(e); }
    }

    static SSLContext guest(String fingerprint) throws Exception {
        byte[] expected = Base64.getUrlDecoder().decode(fingerprint);
        X509TrustManager pin = new X509TrustManager() {
            public X509Certificate[] getAcceptedIssuers() { return new X509Certificate[0]; }
            public void checkClientTrusted(X509Certificate[] chain, String type) throws CertificateException {
                throw new CertificateException();
            }
            public void checkServerTrusted(X509Certificate[] chain, String type) throws CertificateException {
                if (chain == null || chain.length == 0 || !MessageDigest.isEqual(expected, hash(chain[0])))
                    throw new CertificateException("Sai chứng chỉ phòng");
                chain[0].checkValidity();
            }
        };
        SSLContext context = SSLContext.getInstance("TLSv1.3");
        context.init(null, new TrustManager[]{pin}, null);
        return context;
    }
}
