package net.cecbridge;

import android.content.Context;
import android.os.Handler;
import android.os.HandlerThread;
import android.util.Log;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;

/**
 * Keeps a socket to the shell-side CecDaemon, starts (or replaces an outdated)
 * daemon over local ADB, and tracks whether the box's HDMI input is active.
 */
final class DaemonLink {
    private static final String TAG = "CecBridge";
    private static final long PING_INTERVAL_MS = 5000;
    private static final long ROUTE_INTERVAL_MS = 1500;
    private static final long START_RETRY_MS = 30_000;

    private final Context context;
    private final Handler io;
    private Socket socket;
    private OutputStream out;
    private BufferedReader in;
    private volatile boolean alive;
    private volatile String currentRoute;
    private volatile boolean trackRoute;
    private volatile long lastStartAttempt;
    private volatile boolean starting;
    private volatile String lastStartError;

    DaemonLink(Context context) {
        this.context = context.getApplicationContext();
        HandlerThread t = new HandlerThread("cec-link");
        t.start();
        io = new Handler(t.getLooper());
        io.post(this::pingLoop);
        io.post(this::routeLoop);
    }

    boolean isAlive() {
        return alive;
    }

    /** Active HDMI route (hex) while TCL's TV app is in front, else null. */
    String currentRoute() {
        return currentRoute;
    }

    String lastStartError() {
        return lastStartError;
    }

    /** Poll the active input while TCL's TV app is in front. */
    void setTrackRoute(boolean track) {
        if (track && !trackRoute) io.post(this::refreshRoute);
        trackRoute = track;
        if (!track) currentRoute = null;
    }

    void refreshRouteSoon() {
        if (trackRoute) io.post(this::refreshRoute);
    }

    /** Sends a key to the active source; with a target, the TV first switches to that input if needed. */
    void sendKey(int keyCode, HdmiInput switchTo) {
        String cmd = "KEY " + keyCode + (switchTo == null ? "" : " " + switchTo.route + " " + switchTo.inputId);
        io.post(() -> {
            if (request(cmd) == null) alive = false;
        });
    }

    interface InputsCallback {
        void onInputs(java.util.List<HdmiInput> inputs);
    }

    /** Asks the daemon for the HDMI ports; the callback runs on the io thread, with null on failure. */
    void loadInputs(InputsCallback callback) {
        io.post(() -> {
            java.util.List<String> lines = requestLines("INPUTS");
            callback.onInputs(lines == null ? null : HdmiInput.parseAll(String.join("\n", lines)));
        });
    }

    /**
     * Starts the daemon unless a start is already running or (without force) one was tried
     * recently. Safe to call from any thread.
     */
    synchronized void ensureDaemon(boolean force) {
        long now = System.currentTimeMillis();
        if (starting || (!force && now - lastStartAttempt < START_RETRY_MS)) return;
        starting = true;
        lastStartAttempt = now;
        new Thread(() -> {
            try {
                startDaemon(context);
                lastStartError = null;
            } catch (Throwable e) {
                lastStartError = friendlyError(e);
                Log.w(TAG, "daemon start failed: " + e);
            } finally {
                starting = false;
            }
            io.postDelayed(this::checkAlive, 1500);
        }, "cec-start").start();
    }

    /**
     * (Re)starts the daemon: stops any running one (outdated, or holding another token),
     * then launches a fresh one with this app's token.
     */
    static String startDaemon(Context context) throws Exception {
        String apk = context.getPackageCodePath();
        // Anchored at the start of the command line: matches the daemon ("app_process ...") but
        // not this shell, whose command line also contains the class name.
        // nohup + setsid detach it from the adb session; the sleep keeps the session open until
        // it has detached, otherwise closing the session can kill it first.
        String cmd = "pkill -f '^app_process /system/bin net[.]cecbridge[.]CecDaemon'; sleep 0.3; "
                + Config.TOKEN_ENV + "=" + Prefs.token(context) + " CLASSPATH=" + apk
                + " nohup setsid app_process /system/bin " + Config.DAEMON_CLASS
                + " </dev/null >/dev/null 2>&1 & sleep 1; echo started";
        // Allow a minute for the person to accept the TV's "Allow debugging?" prompt the first time.
        return new AdbShell(context).run(cmd, 60_000);
    }

    /** Turns start failures into something a person can act on. */
    static String friendlyError(Throwable e) {
        if (e instanceof java.net.ConnectException) {
            return "Network debugging is off. Turn it on in Settings › System › Developer options › Network debugging.";
        }
        if (e instanceof java.net.SocketTimeoutException) {
            return "Waiting for approval: on the TV's \"Allow debugging?\" prompt, tick Always allow and press Allow.";
        }
        if (e instanceof java.io.EOFException || e instanceof java.net.SocketException) {
            return "The TV closed the debugging connection. Select CEC helper to try again, and accept the prompt.";
        }
        return e.toString();
    }

    private void pingLoop() {
        checkAlive();
        if (!alive) ensureDaemon(false);
        io.postDelayed(this::pingLoop, PING_INTERVAL_MS);
    }

    private void routeLoop() {
        if (trackRoute) refreshRoute();
        io.postDelayed(this::routeLoop, ROUTE_INTERVAL_MS);
    }

    private void refreshRoute() {
        String reply = request("ROUTE");
        currentRoute = reply == null || !trackRoute ? null : reply.substring(3).trim();
    }

    /**
     * Pings the daemon. An outdated daemon, or one that rejects our token (older versions
     * can't even parse AUTH), is replaced: starting a daemon stops the running one first.
     */
    private void checkAlive() {
        String reply = request("PING");
        if (reply == null) {
            alive = false;
            return;
        }
        String[] parts = reply.split(" ");
        int version = parts.length >= 3 ? Integer.parseInt(parts[2]) : 1;
        if (version != Config.DAEMON_VERSION) {
            Log.i(TAG, "replacing daemon v" + version);
            close();
            alive = false;
            ensureDaemon(true);
            return;
        }
        if (!alive) {
            // Freshly (re)connected: refresh the port list used for switching inputs.
            java.util.List<String> lines = requestLines("INPUTS");
            if (lines != null && !lines.isEmpty()) {
                Prefs.setCachedInputs(context, HdmiInput.parseAll(String.join("\n", lines)));
            }
        }
        alive = true;
    }

    /** Sends one line and returns the reply, or null on failure; reconnects once. Runs on the io thread. */
    private String request(String line) {
        for (int attempt = 0; attempt < 2; attempt++) {
            try {
                if (socket == null) connect();
                out.write((line + "\n").getBytes(StandardCharsets.UTF_8));
                out.flush();
                String reply = in.readLine();
                if (reply != null && (reply.startsWith("OK") || reply.startsWith("BYE"))) return reply;
                throw new IOException("bad reply " + reply);
            } catch (IOException e) {
                close();
            }
        }
        return null;
    }

    /** For replies of the form "OK <n>" followed by n lines. Runs on the io thread. */
    private java.util.List<String> requestLines(String line) {
        String head = request(line);
        if (head == null) return null;
        try {
            int n = Integer.parseInt(head.substring(3).trim());
            java.util.List<String> lines = new java.util.ArrayList<>();
            for (int i = 0; i < n; i++) lines.add(in.readLine());
            return lines;
        } catch (IOException | RuntimeException e) {
            close();
            return null;
        }
    }

    private void connect() throws IOException {
        Socket s = new Socket();
        s.connect(new InetSocketAddress("127.0.0.1", Config.DAEMON_PORT), 500);
        s.setSoTimeout(2000);
        s.setTcpNoDelay(true);
        socket = s;
        out = s.getOutputStream();
        in = new BufferedReader(new InputStreamReader(s.getInputStream(), StandardCharsets.UTF_8));
        out.write(("AUTH " + Prefs.token(context) + "\n").getBytes(StandardCharsets.UTF_8));
        out.flush();
        String reply = in.readLine();
        if (!"OK".equals(reply)) {
            // An old daemon (no AUTH support) or one started with another token: replace it.
            close();
            Log.i(TAG, "daemon rejected auth (" + reply + "), replacing it");
            ensureDaemon(true);
            throw new IOException("auth rejected");
        }
    }

    private void close() {
        try {
            if (socket != null) socket.close();
        } catch (IOException ignored) {
        }
        socket = null;
        out = null;
        in = null;
    }
}
