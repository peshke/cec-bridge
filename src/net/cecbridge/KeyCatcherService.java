package net.cecbridge;

import android.accessibilityservice.AccessibilityService;
import android.view.KeyEvent;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityWindowInfo;

import java.util.List;

/**
 * Catches CH+/CH- and 0-9 and hands them to the CEC daemon, which forwards
 * them over HDMI-CEC to the device on the active input. Keys are caught
 * while an enabled HDMI input is showing; on any other screen they are
 * caught only if a "from anywhere" input is chosen, and the TV switches to
 * it first. Keys pass through untouched while typing, or when the daemon is
 * not running.
 */
public class KeyCatcherService extends AccessibilityService {
    private static DaemonLink link;
    private volatile boolean tvAppInFront;

    static DaemonLink link() {
        return link;
    }

    @Override
    protected void onServiceConnected() {
        if (link == null) link = new DaemonLink(this);
        link.ensureDaemon(false);
        AccessibilityNodeInfo root = getRootInActiveWindow();
        tvAppInFront = root != null && root.getPackageName() != null
                && Config.TV_APP_PACKAGE.contentEquals(root.getPackageName());
        link.setTrackRoute(tvAppInFront);
    }

    @Override
    protected boolean onKeyEvent(KeyEvent event) {
        int k = event.getKeyCode();
        boolean channel = k == KeyEvent.KEYCODE_CHANNEL_UP || k == KeyEvent.KEYCODE_CHANNEL_DOWN;
        boolean digit = k >= KeyEvent.KEYCODE_0 && k <= KeyEvent.KEYCODE_9;
        boolean extra = ExtraKey.isExtra(k) && Prefs.extraKeys(this).contains(k);
        if (!channel && !digit && !extra) return false;
        if (!Prefs.masterOn(this)) return false;
        if (link == null || !link.isAlive()) {
            if (link != null) link.ensureDaemon(false);
            return false;
        }

        String route = tvAppInFront ? link.currentRoute() : null;
        boolean onEnabledInput = route != null && Prefs.enabledRoutes(this).contains(route);
        HdmiInput switchTo = null;
        if (!onEnabledInput) {
            // Extra keys (Guide, Info...) never switch inputs; elsewhere they stay with the TV.
            if (extra) return false;
            switchTo = anywhereTarget();
            if (switchTo == null) return false;
        }
        if (digit && isTyping()) return false;

        if (event.getAction() == KeyEvent.ACTION_DOWN && (channel || event.getRepeatCount() == 0)) {
            // Holding CH repeats; digits and extra keys send once per press.
            boolean switching = switchTo != null && !switchTo.route.equals(route);
            if (!(switching && showSwitching(switchTo)) && Prefs.sentNotice(this)) {
                HdmiInput target = switchTo != null ? switchTo : HdmiInput.byRoute(Prefs.cachedInputs(this), route);
                showNotice(keyName(k) + " → " + (target == null ? "HDMI device"
                        : target.deviceName.isEmpty() ? target.title() : target.deviceName));
            }
            link.sendKey(k, switchTo);
        }
        return true;
    }

    private long lastSwitchToast;
    private android.widget.Toast notice;

    /**
     * The input switch takes about a second; say what's happening (once per burst of keys).
     * Returns whether the notice was shown.
     */
    private boolean showSwitching(HdmiInput target) {
        if (!Prefs.switchNotice(this)) return false;
        long now = System.currentTimeMillis();
        if (now - lastSwitchToast < 4000) return false;
        lastSwitchToast = now;
        showNotice("Switching to " + target.label() + "…");
        return true;
    }

    /** One notice at a time: a new one replaces the previous instead of queueing behind it. */
    private void showNotice(String text) {
        if (notice != null) notice.cancel();
        notice = android.widget.Toast.makeText(this, text, android.widget.Toast.LENGTH_SHORT);
        notice.show();
    }

    private static String keyName(int k) {
        if (k == KeyEvent.KEYCODE_CHANNEL_UP) return "CH+";
        if (k == KeyEvent.KEYCODE_CHANNEL_DOWN) return "CH−";
        if (k >= KeyEvent.KEYCODE_0 && k <= KeyEvent.KEYCODE_9) return String.valueOf(k - KeyEvent.KEYCODE_0);
        for (ExtraKey e : ExtraKey.ALL) if (e.keyCode == k) return e.title;
        return KeyEvent.keyCodeToString(k);
    }

    private HdmiInput anywhereTarget() {
        String route = Prefs.anywhereRoute(this);
        if (route.isEmpty()) return null;
        HdmiInput in = HdmiInput.byRoute(Prefs.cachedInputs(this), route);
        if (in == null && route.equals(Config.DEFAULT_ROUTE)) in = Config.DEFAULT_INPUT;
        return in;
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        if (event.getEventType() != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED || link == null) return;
        CharSequence pkg = event.getPackageName();
        // Ignore transient system overlays (volume bar etc.); they don't mean the TV app left.
        if (pkg == null || "com.android.systemui".contentEquals(pkg)) return;
        tvAppInFront = Config.TV_APP_PACKAGE.contentEquals(pkg);
        link.setTrackRoute(tvAppInFront);
        link.refreshRouteSoon();
    }

    private boolean isTyping() {
        List<AccessibilityWindowInfo> windows = getWindows();
        for (AccessibilityWindowInfo w : windows) {
            if (w.getType() == AccessibilityWindowInfo.TYPE_INPUT_METHOD) return true;
        }
        AccessibilityNodeInfo focus = findFocus(AccessibilityNodeInfo.FOCUS_INPUT);
        return focus != null && focus.isEditable();
    }

    @Override
    public void onInterrupt() {
    }
}
