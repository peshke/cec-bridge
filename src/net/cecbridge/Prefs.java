package net.cecbridge;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** User choices from the settings screen, plus the last known input list. */
final class Prefs {
    private static final String FILE = "cecbridge";
    private static final String KEY_ENABLED = "enabled_routes";
    private static final String KEY_ANYWHERE = "anywhere_route";
    private static final String KEY_INPUTS = "inputs_cache";
    private static final String KEY_OLD_EVERYWHERE = "forward_everywhere"; // v1.1
    private static final String KEY_MASTER = "master_on";
    private static final String KEY_TOKEN = "daemon_token";
    private static final String KEY_EXTRA = "extra_keys";
    private static final String KEY_NOTICE_SWITCH = "notice_switch";
    private static final String KEY_NOTICE_SENT = "notice_sent";

    private Prefs() {}

    private static SharedPreferences sp(Context c) {
        return c.getApplicationContext().getSharedPreferences(FILE, Context.MODE_PRIVATE);
    }

    /** Master switch: when off, every key passes through untouched. */
    static boolean masterOn(Context c) {
        return sp(c).getBoolean(KEY_MASTER, true);
    }

    static void setMasterOn(Context c, boolean on) {
        sp(c).edit().putBoolean(KEY_MASTER, on).apply();
    }

    /** "Switching to …" message when a key from another screen changes the input. */
    static boolean switchNotice(Context c) {
        return sp(c).getBoolean(KEY_NOTICE_SWITCH, true);
    }

    static void setSwitchNotice(Context c, boolean on) {
        sp(c).edit().putBoolean(KEY_NOTICE_SWITCH, on).apply();
    }

    /** Brief "CH+ → device" message for every forwarded key. */
    static boolean sentNotice(Context c) {
        return sp(c).getBoolean(KEY_NOTICE_SENT, false);
    }

    static void setSentNotice(Context c, boolean on) {
        sp(c).edit().putBoolean(KEY_NOTICE_SENT, on).apply();
    }

    /** Extra keycodes (beyond CH and digits) forwarded while an enabled input is showing. */
    static Set<Integer> extraKeys(Context c) {
        Set<Integer> out = new HashSet<>();
        for (String s : sp(c).getStringSet(KEY_EXTRA, Collections.emptySet())) out.add(Integer.parseInt(s));
        return out;
    }

    static void setExtraKey(Context c, int keyCode, boolean on) {
        Set<String> set = new HashSet<>(sp(c).getStringSet(KEY_EXTRA, Collections.emptySet()));
        if (on) set.add(String.valueOf(keyCode));
        else set.remove(String.valueOf(keyCode));
        sp(c).edit().putStringSet(KEY_EXTRA, set).apply();
    }

    /** Random secret shared with the daemon so other apps can't use it to send keys. */
    static synchronized String token(Context c) {
        String t = sp(c).getString(KEY_TOKEN, null);
        if (t == null) {
            byte[] b = new byte[24];
            new java.security.SecureRandom().nextBytes(b);
            StringBuilder sb = new StringBuilder();
            for (byte x : b) sb.append(String.format("%02x", x));
            t = sb.toString();
            sp(c).edit().putString(KEY_TOKEN, t).commit();
        }
        return t;
    }

    /** Routes (CEC addresses, hex) whose CH/number keys get forwarded while that input is showing. */
    static Set<String> enabledRoutes(Context c) {
        return new HashSet<>(sp(c).getStringSet(KEY_ENABLED, Collections.singleton(Config.DEFAULT_ROUTE)));
    }

    static void setEnabled(Context c, String route, boolean enabled) {
        Set<String> set = enabledRoutes(c);
        if (enabled) set.add(route);
        else set.remove(route);
        SharedPreferences.Editor e = sp(c).edit().putStringSet(KEY_ENABLED, set);
        if (!enabled && route.equals(anywhereRoute(c))) e.putString(KEY_ANYWHERE, "");
        e.apply();
    }

    /** Route the TV switches to when CH/numbers are pressed elsewhere; "" means off. */
    static String anywhereRoute(Context c) {
        SharedPreferences sp = sp(c);
        if (sp.contains(KEY_ANYWHERE)) return sp.getString(KEY_ANYWHERE, "");
        return sp.getBoolean(KEY_OLD_EVERYWHERE, true) ? Config.DEFAULT_ROUTE : "";
    }

    static void setAnywhereRoute(Context c, String route) {
        sp(c).edit().putString(KEY_ANYWHERE, route).apply();
    }

    static List<HdmiInput> cachedInputs(Context c) {
        return HdmiInput.parseAll(sp(c).getString(KEY_INPUTS, null));
    }

    static void setCachedInputs(Context c, List<HdmiInput> inputs) {
        StringBuilder sb = new StringBuilder();
        for (HdmiInput in : inputs) sb.append(in.serialize()).append('\n');
        sp(c).edit().putString(KEY_INPUTS, sb.toString()).apply();
    }
}
