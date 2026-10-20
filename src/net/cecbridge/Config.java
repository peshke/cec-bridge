package net.cecbridge;

/** Values specific to this TV (TCL 55C6K, Android TV 12) and its HDMI setup. */
public final class Config {
    private Config() {}

    /** Loopback port the shell-side daemon listens on. */
    public static final int DAEMON_PORT = 47821;

    /** First-run default: HDMI 2 (CEC address 2.0.0.0), where the Yettel TV Box is connected. */
    public static final String DEFAULT_ROUTE = "2000";
    public static final HdmiInput DEFAULT_INPUT =
            new HdmiInput(2, DEFAULT_ROUTE, "com.tcl.tvinput/.TvPassThroughService/HW16", "");

    /** The TV's own ADB-over-network endpoint, used to start the daemon with shell rights. */
    public static final String ADB_HOST = "127.0.0.1";
    public static final int ADB_PORT = 5555;

    public static final String DAEMON_CLASS = "net.cecbridge.CecDaemon";

    /** Bumped whenever the daemon protocol changes; an older running daemon gets replaced. */
    public static final int DAEMON_VERSION = 4;

    public static final String APP_PACKAGE = "net.cecbridge";

    /** Environment variable carrying the app's secret to the daemon. */
    public static final String TOKEN_ENV = "CECBRIDGE_TOKEN";

    /** Package of TCL's TV app, which shows the HDMI inputs. */
    public static final String TV_APP_PACKAGE = "com.tcl.tv";
}
