package net.cecbridge;

import android.os.IBinder;
import android.os.Parcel;
import android.util.Log;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Runs as the shell user (started through adb with app_process), which holds
 * android.permission.HDMI_CEC. Accepts "KEY <keycode>" lines on a loopback
 * socket and sends them to the box as CEC User Control Pressed/Released,
 * switching the TV to the box's HDMI input first if needed.
 */
public final class CecDaemon {
    private static final String TAG = "CecBridgeDaemon";
    private static final String HDMI_DESCRIPTOR = "android.hardware.hdmi.IHdmiControlService";
    // IHdmiControlService.Stub.TRANSACTION_sendKeyEvent in this TV's framework.jar.
    private static final int TRANSACTION_SEND_KEY_EVENT = 16;
    private static final int DEVICE_TYPE_TV = 0;
    private static final Pattern ROUTING = Pattern.compile("mActiveRoutingPath: 0x([0-9a-fA-F]+)");
    private static final long ROUTING_CACHE_MS = 1500;

    private final ExecutorService keyQueue = Executors.newSingleThreadExecutor();
    private IBinder hdmi;
    private long routingCheckedAt;
    private int cachedRouting = -1;
    /** Shared secret from the app (environment, invisible to other apps under hidepid=2). */
    private String token;

    public static void main(String[] args) throws Exception {
        new CecDaemon().run();
    }

    private void run() throws Exception {
        token = System.getenv(Config.TOKEN_ENV);
        if (token == null || token.isEmpty()) {
            Log.w(TAG, "no token, refusing to start");
            return;
        }
        ServerSocket server;
        try {
            server = new ServerSocket(Config.DAEMON_PORT, 4, InetAddress.getByName("127.0.0.1"));
        } catch (IOException alreadyRunning) {
            Log.i(TAG, "port busy, another daemon is running");
            return;
        }
        hdmi = (IBinder) Class.forName("android.os.ServiceManager")
                .getMethod("getService", String.class).invoke(null, "hdmi_control");
        Log.i(TAG, "started, pid " + android.os.Process.myPid());
        keepAutoStartAllowed();
        while (true) {
            Socket client = server.accept();
            Thread t = new Thread(() -> serve(client));
            t.setDaemon(true);
            t.start();
        }
    }

    private void serve(Socket client) {
        try (Socket s = client;
             BufferedReader in = new BufferedReader(new InputStreamReader(s.getInputStream(), StandardCharsets.UTF_8))) {
            OutputStream out = s.getOutputStream();
            // First line must be "AUTH <token>"; anything else closes the connection.
            String auth = in.readLine();
            if (auth == null || !java.security.MessageDigest.isEqual(
                    auth.getBytes(StandardCharsets.UTF_8),
                    ("AUTH " + token).getBytes(StandardCharsets.UTF_8))) {
                out.write("DENIED\n".getBytes(StandardCharsets.UTF_8));
                out.flush();
                return;
            }
            out.write("OK\n".getBytes(StandardCharsets.UTF_8));
            out.flush();
            String line;
            while ((line = in.readLine()) != null) {
                if (line.equals("PING")) {
                    out.write(("OK " + android.os.Process.myPid() + " " + Config.DAEMON_VERSION + "\n")
                            .getBytes(StandardCharsets.UTF_8));
                } else if (line.equals("ROUTE")) {
                    int route = routingPath(true);
                    out.write(("OK " + Integer.toHexString(route) + "\n").getBytes(StandardCharsets.UTF_8));
                } else if (line.equals("INPUTS")) {
                    String list = listInputs();
                    int n = list.isEmpty() ? 0 : list.split("\n").length;
                    out.write(("OK " + n + "\n" + list).getBytes(StandardCharsets.UTF_8));
                } else if (line.startsWith("KEY ")) {
                    // KEY <keycode> [<route hex> <input id>]: with a target, switch there first if needed.
                    String[] p = line.split(" ");
                    int keyCode = Integer.parseInt(p[1]);
                    int route = p.length >= 4 ? Integer.parseInt(p[2], 16) : -1;
                    String inputId = p.length >= 4 ? p[3] : null;
                    keyQueue.execute(() -> handleKey(keyCode, route, inputId));
                    out.write("OK\n".getBytes(StandardCharsets.UTF_8));
                } else if (line.equals("QUIT")) {
                    out.write("BYE\n".getBytes(StandardCharsets.UTF_8));
                    out.flush();
                    System.exit(0);
                } else {
                    out.write("ERR\n".getBytes(StandardCharsets.UTF_8));
                }
                out.flush();
            }
        } catch (Exception e) {
            Log.w(TAG, "client error: " + e);
        }
    }

    /**
     * A TCL firmware update can reset the app's auto-start permission, which makes TCL
     * block the key catcher after boot; with shell rights we can quietly set it back.
     */
    private static void keepAutoStartAllowed() {
        try {
            String state = exec("appops", "get", Config.APP_PACKAGE, "APP_AUTO_START");
            if (!state.contains("allow")) {
                exec("appops", "set", Config.APP_PACKAGE, "APP_AUTO_START", "allow");
                Log.i(TAG, "restored APP_AUTO_START (was: " + state.trim() + ")");
            }
        } catch (Exception e) {
            Log.w(TAG, "appops check failed: " + e);
        }
    }

    private void handleKey(int keyCode, int route, String inputId) {
        try {
            if (inputId != null && routingPath(false) != route) {
                switchTo(inputId, route);
            }
            sendKey(keyCode, true);
            sendKey(keyCode, false);
        } catch (Exception e) {
            Log.w(TAG, "key " + keyCode + " failed: " + e);
        }
    }

    private void switchTo(String inputId, int route) throws Exception {
        String uri = "content://android.media.tv/passthrough/" + inputId.replace("/", "%2F");
        exec("am", "start", "-a", "android.intent.action.VIEW", "-d", uri);
        long deadline = System.currentTimeMillis() + 5000;
        while (System.currentTimeMillis() < deadline) {
            Thread.sleep(250);
            if (routingPath(true) == route) break;
        }
        // Give the device a moment to become active source before the first key.
        Thread.sleep(700);
    }

    private static final Pattern PORT = Pattern.compile(
            "port_id: (\\d+), type: HDMI_IN, address: 0x([0-9a-fA-F]+)");
    private static final Pattern CEC_DEVICE = Pattern.compile(
            "CEC: logical_address: 0x([0-9a-fA-F]+) .*?display_name: (.*?) power_status: .*?port_id: (\\d+)");
    private static final Pattern HW_PORT = Pattern.compile(
            "TvInputHardwareInfo \\{id=(\\d+), type=9,.*?hdmi_port=(\\d+)");
    private static final Pattern HW_INPUT = Pattern.compile("(\\S+/HW(\\d+)): info:");

    /** One line per HDMI port: port, route (hex), TV input id, CEC device names; tab-separated. */
    private static String listInputs() throws Exception {
        String hdmi = exec("dumpsys", "hdmi_control");
        String tv = exec("dumpsys", "tv_input");

        java.util.Map<String, String> inputIdByHw = new java.util.HashMap<>();
        for (Matcher m = HW_INPUT.matcher(tv); m.find(); ) inputIdByHw.put(m.group(2), m.group(1));
        java.util.Map<String, String> inputIdByPort = new java.util.HashMap<>();
        for (Matcher m = HW_PORT.matcher(tv); m.find(); ) {
            String id = inputIdByHw.get(m.group(1));
            if (id != null) inputIdByPort.put(m.group(2), id);
        }
        java.util.Map<String, java.util.LinkedHashSet<String>> names = new java.util.HashMap<>();
        for (Matcher m = CEC_DEVICE.matcher(hdmi); m.find(); ) {
            if (Integer.parseInt(m.group(1), 16) == 0) continue; // the TV itself
            names.computeIfAbsent(m.group(3), k -> new java.util.LinkedHashSet<>()).add(m.group(2).trim());
        }
        StringBuilder sb = new StringBuilder();
        java.util.Set<String> seen = new java.util.HashSet<>();
        for (Matcher m = PORT.matcher(hdmi); m.find(); ) {
            String port = m.group(1);
            String inputId = inputIdByPort.get(port);
            if (inputId == null || !seen.add(port)) continue;
            java.util.Set<String> n = names.get(port);
            sb.append(port).append('\t').append(m.group(2).toLowerCase()).append('\t').append(inputId)
                    .append('\t').append(n == null ? "" : String.join(", ", n)).append('\n');
        }
        return sb.toString();
    }

    private synchronized int routingPath(boolean fresh) throws Exception {
        long now = System.currentTimeMillis();
        if (fresh || now - routingCheckedAt > ROUTING_CACHE_MS) {
            Matcher m = ROUTING.matcher(exec("dumpsys", "hdmi_control"));
            cachedRouting = m.find() ? Integer.parseInt(m.group(1), 16) : -1;
            routingCheckedAt = now;
        }
        return cachedRouting;
    }

    private void sendKey(int keyCode, boolean pressed) throws Exception {
        Parcel data = Parcel.obtain();
        Parcel reply = Parcel.obtain();
        try {
            data.writeInterfaceToken(HDMI_DESCRIPTOR);
            data.writeInt(DEVICE_TYPE_TV);
            data.writeInt(keyCode);
            data.writeInt(pressed ? 1 : 0);
            hdmi.transact(TRANSACTION_SEND_KEY_EVENT, data, reply, 0);
            reply.readException();
        } finally {
            data.recycle();
            reply.recycle();
        }
    }

    private static String exec(String... cmd) throws Exception {
        Process p = new ProcessBuilder(cmd).redirectErrorStream(true).start();
        StringBuilder sb = new StringBuilder();
        try (BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream(), StandardCharsets.UTF_8))) {
            String l;
            while ((l = r.readLine()) != null) sb.append(l).append('\n');
        }
        p.waitFor();
        return sb.toString();
    }
}
