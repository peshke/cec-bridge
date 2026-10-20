package net.cecbridge;

import android.content.Context;
import android.util.Base64;

import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.math.BigInteger;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.interfaces.RSAPublicKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.X509EncodedKeySpec;

import javax.crypto.Cipher;

/**
 * Minimal ADB client (legacy TCP transport) used to run one shell command on
 * this same TV through its network debugging port. The first connection makes
 * the TV show an "Allow debugging?" prompt for this app's key.
 */
final class AdbShell {
    private static final int A_CNXN = 0x4e584e43;
    private static final int A_AUTH = 0x48545541;
    private static final int A_OPEN = 0x4e45504f;
    private static final int A_OKAY = 0x59414b4f;
    private static final int A_WRTE = 0x45545257;
    private static final int A_CLSE = 0x45534c43;
    private static final int A_VERSION = 0x01000001;
    private static final int MAX_PAYLOAD = 256 * 1024;
    private static final int AUTH_TOKEN = 1;
    private static final int AUTH_SIGNATURE = 2;
    private static final int AUTH_RSAPUBLICKEY = 3;

    // PKCS#1 v1.5 type-1 padding + SHA-1 DigestInfo for a 2048-bit key; adbd's token is the "digest".
    private static final byte[] SHA1_DIGEST_INFO = {
            0x30, 0x21, 0x30, 0x09, 0x06, 0x05, 0x2b, 0x0e, 0x03, 0x02, 0x1a, 0x05, 0x00, 0x04, 0x14};

    private final KeyPair keys;

    AdbShell(Context context) throws Exception {
        keys = loadOrCreateKeys(new File(context.getFilesDir(), "adbkey"));
    }

    /** Runs {@code command} via "shell:" and returns its output. Waits up to promptTimeoutMs for the TV's prompt. */
    String run(String command, int promptTimeoutMs) throws Exception {
        try (Socket s = new Socket()) {
            s.connect(new InetSocketAddress(Config.ADB_HOST, Config.ADB_PORT), 3000);
            s.setSoTimeout(promptTimeoutMs);
            DataInputStream in = new DataInputStream(s.getInputStream());
            OutputStream out = s.getOutputStream();

            send(out, A_CNXN, A_VERSION, MAX_PAYLOAD, "host::\0".getBytes(StandardCharsets.UTF_8));
            boolean sentSignature = false;
            while (true) {
                Msg m = read(in);
                if (m.cmd == A_CNXN) break;
                if (m.cmd != A_AUTH || m.arg0 != AUTH_TOKEN) throw new IOException("unexpected adb reply " + m.cmd);
                if (!sentSignature) {
                    send(out, A_AUTH, AUTH_SIGNATURE, 0, sign(m.data));
                    sentSignature = true;
                } else {
                    // Key not known yet: offer it, which shows the prompt on the TV.
                    send(out, A_AUTH, AUTH_RSAPUBLICKEY, 0, publicKeyBlob());
                }
            }

            int localId = 1;
            send(out, A_OPEN, localId, 0, ("shell:" + command + "\0").getBytes(StandardCharsets.UTF_8));
            ByteArrayOutputStream output = new ByteArrayOutputStream();
            while (true) {
                Msg m = read(in);
                if (m.cmd == A_WRTE) {
                    output.write(m.data);
                    send(out, A_OKAY, localId, m.arg0, new byte[0]);
                } else if (m.cmd == A_CLSE) {
                    send(out, A_CLSE, localId, m.arg0, new byte[0]);
                    break;
                }
            }
            return output.toString("UTF-8");
        }
    }

    private static final class Msg {
        int cmd, arg0, arg1;
        byte[] data;
    }

    private static void send(OutputStream out, int cmd, int arg0, int arg1, byte[] data) throws IOException {
        int sum = 0;
        for (byte b : data) sum += b & 0xff;
        ByteBuffer h = ByteBuffer.allocate(24).order(ByteOrder.LITTLE_ENDIAN);
        h.putInt(cmd).putInt(arg0).putInt(arg1).putInt(data.length).putInt(sum).putInt(~cmd);
        out.write(h.array());
        out.write(data);
        out.flush();
    }

    private static Msg read(DataInputStream in) throws IOException {
        byte[] hdr = new byte[24];
        in.readFully(hdr);
        ByteBuffer h = ByteBuffer.wrap(hdr).order(ByteOrder.LITTLE_ENDIAN);
        Msg m = new Msg();
        m.cmd = h.getInt();
        m.arg0 = h.getInt();
        m.arg1 = h.getInt();
        int len = h.getInt();
        m.data = new byte[len];
        in.readFully(m.data);
        return m;
    }

    private byte[] sign(byte[] token) throws Exception {
        int keyBytes = 256;
        byte[] block = new byte[keyBytes];
        int padEnd = keyBytes - SHA1_DIGEST_INFO.length - token.length;
        block[0] = 0x00;
        block[1] = 0x01;
        for (int i = 2; i < padEnd - 1; i++) block[i] = (byte) 0xff;
        block[padEnd - 1] = 0x00;
        System.arraycopy(SHA1_DIGEST_INFO, 0, block, padEnd, SHA1_DIGEST_INFO.length);
        System.arraycopy(token, 0, block, padEnd + SHA1_DIGEST_INFO.length, token.length);
        Cipher c = Cipher.getInstance("RSA/ECB/NoPadding");
        c.init(Cipher.ENCRYPT_MODE, keys.getPrivate());
        return c.doFinal(block);
    }

    /** Android's mincrypt RSAPublicKey struct, base64-encoded, plus a name. */
    private byte[] publicKeyBlob() {
        RSAPublicKey pub = (RSAPublicKey) keys.getPublic();
        BigInteger n = pub.getModulus();
        int words = 64;
        BigInteger r32 = BigInteger.ONE.shiftLeft(32);
        BigInteger n0inv = r32.subtract(n.mod(r32).modInverse(r32));
        BigInteger rr = BigInteger.ONE.shiftLeft(words * 32 * 2).mod(n);
        ByteBuffer b = ByteBuffer.allocate(4 + 4 + words * 4 + words * 4 + 4).order(ByteOrder.LITTLE_ENDIAN);
        b.putInt(words);
        b.putInt(n0inv.intValue());
        b.put(littleEndian(n, words * 4));
        b.put(littleEndian(rr, words * 4));
        b.putInt(pub.getPublicExponent().intValue());
        String s = Base64.encodeToString(b.array(), Base64.NO_WRAP) + " CEC-Bridge@tv\0";
        return s.getBytes(StandardCharsets.UTF_8);
    }

    private static byte[] littleEndian(BigInteger v, int len) {
        byte[] be = v.toByteArray();
        byte[] le = new byte[len];
        for (int i = 0; i < len && i < be.length; i++) le[i] = be[be.length - 1 - i];
        return le;
    }

    private static KeyPair loadOrCreateKeys(File dir) throws Exception {
        File priv = new File(dir, "private.der");
        File pub = new File(dir, "public.der");
        KeyFactory kf = KeyFactory.getInstance("RSA");
        if (priv.exists() && pub.exists()) {
            return new KeyPair(
                    kf.generatePublic(new X509EncodedKeySpec(readAll(pub))),
                    kf.generatePrivate(new PKCS8EncodedKeySpec(readAll(priv))));
        }
        dir.mkdirs();
        KeyPairGenerator g = KeyPairGenerator.getInstance("RSA");
        g.initialize(2048);
        KeyPair kp = g.generateKeyPair();
        Files.write(pub.toPath(), kp.getPublic().getEncoded());
        Files.write(priv.toPath(), kp.getPrivate().getEncoded());
        return kp;
    }

    private static byte[] readAll(File f) throws IOException {
        // InputStream.readAllBytes() is API 33; this TV is API 31.
        return Files.readAllBytes(f.toPath());
    }
}
