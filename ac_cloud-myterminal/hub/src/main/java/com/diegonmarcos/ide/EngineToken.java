package com.diegonmarcos.ide;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

/**
 * #2363 The my-konsole engine token on the phone: what is written into Termux, how it is named in a UI (fingerprint only) and how the
 * engine on 127.0.0.1:7333 is asked whether it really demands it. Pure JVM so test/test-engine-token.sh runs it. The value is in no
 * log, argv or URL: it travels on the stdin of `sh -s` (CloudSessionService.exec, or an ssh exec channel) and in the first ws frame.
 */
public final class EngineToken {
    private EngineToken() {}

    /** Cloud Account hands this phone its own token under this id. */
    public static final String CREDENTIAL = "myk.engine_token";
    public static final String NOT_DELIVERED = "token not delivered";
    public static final int PORT = 7333;

    /** CI mints 64 hex characters. Anything else is refused, so the value can never break out of the script's quotes. */
    public static boolean valid(String token) {
        return token != null && token.matches("[0-9a-fA-F]{32,128}");
    }

    public static String fingerprint(String token) {
        try {
            byte[] d = MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.UTF_8));
            StringBuilder b = new StringBuilder("sha256:");
            for (int i = 0; i < 6; i++) b.append(String.format("%02x", d[i] & 0xff));
            return b.toString();
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /** The sh script that files the token, mode 600, never world-readable even for an instant. `printf` is a shell builtin: no argv. */
    public static String writeScript(String token) {
        if (!valid(token)) throw new IllegalArgumentException(NOT_DELIVERED + ": not a token");
        return "umask 077\n"
            + "d=\"$HOME/.config/my-konsole\"\n"
            + "mkdir -p \"$d\" && chmod 700 \"$d\" || exit 1\n"
            + "printf '%s\\n' '" + token + "' > \"$d/engine.token.new\" || exit 1\n"
            + "chmod 600 \"$d/engine.token.new\" && mv -f \"$d/engine.token.new\" \"$d/engine.token\"\n";
    }

    /** What a connection to the engine showed. */
    public enum Gate { NOT_LISTENING, REFUSED, ACCEPTED, UNCLEAR }

    /**
     * Connects to the engine and asks for a file that cannot exist (no shell is started). With [token] null no auth frame is sent:
     * a sound engine answers REFUSED. With the delivered token it must answer ACCEPTED.
     */
    public static Gate probe(String host, int port, String token, int timeoutMs) {
        try (Socket s = new Socket()) {
            try {
                s.connect(new InetSocketAddress(host, port), timeoutMs);
            } catch (IOException e) {
                return Gate.NOT_LISTENING;
            }
            s.setSoTimeout(timeoutMs);
            OutputStream out = s.getOutputStream();
            InputStream in = new BufferedInputStream(s.getInputStream());
            out.write(("GET / HTTP/1.1\r\nHost: " + host + ":" + port + "\r\nUpgrade: websocket\r\nConnection: Upgrade\r\n"
                + "Sec-WebSocket-Key: " + nonce() + "\r\nSec-WebSocket-Version: 13\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
            if (!header(in).startsWith("HTTP/1.1 101")) return Gate.UNCLEAR;
            if (token != null) send(out, "{\"op\":\"auth\",\"token\":\"" + token + "\"}");
            send(out, "{\"op\":\"fs_list\",\"rid\":1,\"path\":\"/nonexistent-2363\"}");
            String reply = text(new DataInputStream(in));
            if (reply.contains("\"fs_result\"")) return Gate.ACCEPTED;
            return reply.contains("unauthorized") ? Gate.REFUSED : Gate.UNCLEAR;
        } catch (IOException e) {
            return Gate.UNCLEAR;
        }
    }

    private static String nonce() {
        byte[] n = new byte[16];
        new java.security.SecureRandom().nextBytes(n);
        return java.util.Base64.getEncoder().encodeToString(n);
    }

    private static String header(InputStream in) throws IOException {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        int c, seen = 0;
        while (seen < 4 && b.size() < 8192 && (c = in.read()) >= 0) {
            b.write(c);
            seen = (c == "\r\n\r\n".charAt(seen)) ? seen + 1 : (c == '\r' ? 1 : 0);
        }
        return b.toString("US-ASCII");
    }

    /** One masked client text frame (payloads here are under 64 KiB). */
    private static void send(OutputStream out, String payload) throws IOException {
        byte[] p = payload.getBytes(StandardCharsets.UTF_8);
        ByteArrayOutputStream f = new ByteArrayOutputStream();
        f.write(0x81);
        if (p.length < 126) f.write(0x80 | p.length);
        else { f.write(0x80 | 126); f.write(p.length >> 8); f.write(p.length & 0xff); }
        byte[] mask = new byte[4];
        new java.security.SecureRandom().nextBytes(mask);
        f.write(mask);
        for (int i = 0; i < p.length; i++) f.write(p[i] ^ mask[i & 3]);
        out.write(f.toByteArray());
        out.flush();
    }

    /** The first server text frame. */
    private static String text(DataInputStream in) throws IOException {
        int op = in.readUnsignedByte() & 0x0f;
        int n = in.readUnsignedByte() & 0x7f;
        if (n == 126) n = in.readUnsignedShort();
        if (op != 1 || n == 127) return "";
        byte[] p = new byte[n];
        in.readFully(p);
        return new String(p, StandardCharsets.UTF_8);
    }

    /** The one sentence about an engine, from a probe without and a probe with the token. */
    public static String verdict(Gate without, Gate with) {
        if (without == Gate.NOT_LISTENING) return "engine not running on " + PORT;
        if (without == Gate.ACCEPTED) return "UNSAFE: the engine on " + PORT + " answers without a token; update it";
        if (without != Gate.REFUSED) return "engine on " + PORT + " gave an unreadable answer";
        if (with == null) return "engine refuses without a token; " + NOT_DELIVERED;
        return with == Gate.ACCEPTED ? "engine answers only with the token"
            : "engine refuses this phone's token: restart it after delivery";
    }
}
