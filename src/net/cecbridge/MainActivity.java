package net.cecbridge;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Typeface;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.List;
import java.util.Set;

/**
 * Settings screen: which HDMI inputs get CH/number keys forwarded, which input
 * (if any) the TV switches to from other screens, and service status.
 */
public class MainActivity extends Activity {
    private final Handler ui = new Handler(Looper.getMainLooper());
    private Ui u;
    private LinearLayout cards;
    private TextView chipForwarding;
    private TextView chipHelper;
    private Ui.Row forwardingRow;
    private Ui.Row helperRow;
    private boolean loadingInputs;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        u = new Ui(this);
        getWindow().getDecorView().setBackgroundColor(Ui.BG);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.HORIZONTAL);
        root.setBackgroundColor(Ui.BG);
        root.setClipChildren(false);
        root.setPadding(u.dp(56), u.dp(40), u.dp(56), 0);

        // Left: One UI-style large title area with status.
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.VERTICAL);
        header.setPadding(u.dp(8), u.dp(40), u.dp(40), 0);
        android.widget.ImageView logo = new android.widget.ImageView(this);
        logo.setImageDrawable(getApplicationInfo().loadIcon(getPackageManager()));
        LinearLayout.LayoutParams logoLp = new LinearLayout.LayoutParams(u.dp(72), u.dp(72));
        logoLp.bottomMargin = u.dp(20);
        header.addView(logo, logoLp);
        header.addView(u.text("CEC Bridge", 46, Ui.TEXT, "sans-serif-medium", Typeface.NORMAL));
        TextView sub = u.text("Sends your TV remote's channel and number keys to the device on an HDMI input.",
                18, Ui.SUBTEXT, "sans-serif", Typeface.NORMAL);
        sub.setPadding(0, u.dp(12), 0, u.dp(20));
        header.addView(sub);
        chipForwarding = u.statusChip();
        chipHelper = u.statusChip();
        header.addView(chipForwarding);
        header.addView(chipHelper);
        root.addView(header, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 4f));

        // Right: scrolling cards.
        ScrollView scroll = new ScrollView(this);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setClipToPadding(false);
        scroll.setClipChildren(false);
        scroll.setPadding(u.dp(12), u.dp(8), u.dp(12), u.dp(48));
        cards = new LinearLayout(this);
        cards.setOrientation(LinearLayout.VERTICAL);
        cards.setClipChildren(false);
        cards.setClipToPadding(false);
        scroll.addView(cards);
        root.addView(scroll, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 6f));

        setContentView(root);
        render(null);
    }

    @Override
    protected void onResume() {
        super.onResume();
        render(focusedTag());
        loadInputs();
        refreshStatus();
    }

    @Override
    protected void onPause() {
        super.onPause();
        ui.removeCallbacksAndMessages(null);
    }

    private void loadInputs() {
        DaemonLink link = KeyCatcherService.link();
        if (link == null || !link.isAlive() || loadingInputs) return;
        loadingInputs = true;
        link.loadInputs(list -> ui.post(() -> {
            loadingInputs = false;
            if (list != null && !list.isEmpty()) {
                Prefs.setCachedInputs(this, list);
                render(focusedTag());
            }
        }));
    }

    private String focusedTag() {
        View f = getCurrentFocus();
        return f != null && f.getTag() instanceof String ? (String) f.getTag() : null;
    }

    /** Rebuilds the cards from preferences and the cached input list, keeping focus on the same row. */
    private void render(String focusTag) {
        cards.removeAllViews();
        List<HdmiInput> inputs = Prefs.cachedInputs(this);
        Set<String> enabled = Prefs.enabledRoutes(this);
        String anywhere = Prefs.anywhereRoute(this);
        boolean master = Prefs.masterOn(this);

        // Master switch
        cards.addView(u.master("master", master, v -> {
            Prefs.setMasterOn(this, !Prefs.masterOn(this));
            render("master");
        }).view);
        float dim = master ? 1f : 0.45f;

        // Inputs
        cards.addView(u.sectionLabel("Forward keys while watching"));
        LinearLayout inputCard = u.card();
        inputCard.setAlpha(dim);
        if (inputs.isEmpty()) {
            inputCard.addView(u.row("noinputs", "Looking for HDMI inputs…",
                    "Inputs appear once the CEC helper is running", null, null).view);
        }
        for (int i = 0; i < inputs.size(); i++) {
            HdmiInput in = inputs.get(i);
            boolean on = enabled.contains(in.route);
            View sw = u.toggle(on);
            String subtitle = in.deviceName.isEmpty() ? "No CEC device detected" : in.deviceName;
            Ui.Row r = u.row("in:" + in.route, in.title(), subtitle, sw, v -> {
                Prefs.setEnabled(this, in.route, !Prefs.enabledRoutes(this).contains(in.route));
                render("in:" + in.route);
            });
            if (i > 0) inputCard.addView(u.divider());
            inputCard.addView(r.view);
        }
        cards.addView(inputCard);

        // From anywhere
        cards.addView(u.sectionLabel("From other screens and apps"));
        LinearLayout anyCard = u.card();
        anyCard.setAlpha(dim);
        anyCard.addView(u.row("any:", "Off", "CH and number keys work normally outside the inputs above",
                u.radio(anywhere.isEmpty()), v -> {
                    Prefs.setAnywhereRoute(this, "");
                    render("any:");
                }).view);
        for (HdmiInput in : inputs) {
            if (!enabled.contains(in.route)) continue;
            anyCard.addView(u.divider());
            anyCard.addView(u.row("any:" + in.route, "Switch to " + in.label(),
                    "Pressing CH or a number anywhere jumps to this input",
                    u.radio(in.route.equals(anywhere)), v -> {
                        Prefs.setAnywhereRoute(this, in.route);
                        render("any:" + in.route);
                    }).view);
        }
        cards.addView(anyCard);

        // Extra keys
        cards.addView(u.sectionLabel("Extra keys · sent only while watching an enabled input"));
        LinearLayout extraCard = u.card();
        extraCard.setAlpha(dim);
        Set<Integer> extras = Prefs.extraKeys(this);
        ExtraKey[] all = ExtraKey.ALL;
        for (int i = 0; i < all.length; i++) {
            ExtraKey ek = all[i];
            if (i > 0) extraCard.addView(u.divider());
            extraCard.addView(u.row("x:" + ek.keyCode, ek.title, ek.subtitle,
                    u.toggle(extras.contains(ek.keyCode)), v -> {
                        Prefs.setExtraKey(this, ek.keyCode, !Prefs.extraKeys(this).contains(ek.keyCode));
                        render("x:" + ek.keyCode);
                    }).view);
        }
        cards.addView(extraCard);

        // Notices
        cards.addView(u.sectionLabel("Notices"));
        LinearLayout noticeCard = u.card();
        noticeCard.setAlpha(dim);
        noticeCard.addView(u.row("n:switch", "Input switch notice",
                "\"Switching to HDMI 2 · …\" when a key changes the input",
                u.toggle(Prefs.switchNotice(this)), v -> {
                    Prefs.setSwitchNotice(this, !Prefs.switchNotice(this));
                    render("n:switch");
                }).view);
        noticeCard.addView(u.divider());
        noticeCard.addView(u.row("n:sent", "Key sent confirmation",
                "Brief \"CH+ → Yettel TV Box\" for every forwarded key",
                u.toggle(Prefs.sentNotice(this)), v -> {
                    Prefs.setSentNotice(this, !Prefs.sentNotice(this));
                    render("n:sent");
                }).view);
        cards.addView(noticeCard);

        // Service
        cards.addView(u.sectionLabel("Service"));
        LinearLayout svcCard = u.card();
        forwardingRow = u.row("svc:a11y", "Accessibility service", "", u.chevron(),
                v -> startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)));
        svcCard.addView(forwardingRow.view);
        svcCard.addView(u.divider());
        helperRow = u.row("svc:helper", "CEC helper", "", u.chevron(), v -> restartHelper());
        svcCard.addView(helperRow.view);
        cards.addView(svcCard);

        TextView version = u.text("Version 1.6", 14, Ui.SUBTEXT, "sans-serif", Typeface.NORMAL);
        version.setPadding(u.dp(22), 0, 0, 0);
        cards.addView(version);

        updateStatusTexts();
        View target = focusTag == null ? null : cards.findViewWithTag(focusTag);
        if (target == null) target = firstFocusable(cards);
        if (target != null) target.requestFocus();
    }

    private View firstFocusable(ViewGroup g) {
        for (int i = 0; i < g.getChildCount(); i++) {
            View v = g.getChildAt(i);
            if (v.isFocusable()) return v;
            if (v instanceof ViewGroup) {
                View f = firstFocusable((ViewGroup) v);
                if (f != null) return f;
            }
        }
        return null;
    }

    private void restartHelper() {
        helperRow.subtitle.setText("Starting… if the TV asks \"Allow debugging?\", tick Always allow and press Allow.");
        new Thread(() -> {
            String error = null;
            try {
                DaemonLink.startDaemon(this);
            } catch (Throwable e) {
                error = DaemonLink.friendlyError(e);
            }
            String err = error;
            ui.postDelayed(() -> {
                updateStatusTexts();
                if (err != null) helperRow.subtitle.setText("Start failed: " + err);
                loadInputs();
            }, 1500);
        }).start();
    }

    private void refreshStatus() {
        updateStatusTexts();
        if (Prefs.cachedInputs(this).isEmpty()) loadInputs();
        ui.postDelayed(this::refreshStatus, 2000);
    }

    private void updateStatusTexts() {
        DaemonLink link = KeyCatcherService.link();
        boolean forwarding = link != null;
        boolean helper = link != null && link.isAlive();
        boolean master = Prefs.masterOn(this);
        u.setChip(chipForwarding, !master ? "Paused" : forwarding ? "Key forwarding on" : "Key forwarding off",
                master && forwarding);
        u.setChip(chipHelper, helper ? "CEC helper running" : "CEC helper not running", helper);
        if (forwardingRow != null) {
            forwardingRow.subtitle.setText(forwarding ? "On" : "Off — turn on \"CEC Bridge key forwarding\"");
        }
        if (helperRow != null && !helperRow.subtitle.getText().toString().startsWith("Start")) {
            String s = helper ? "Running · select to restart" : "Not running · select to start";
            if (!helper && link != null && link.lastStartError() != null) s += "\n" + link.lastStartError();
            helperRow.subtitle.setText(s);
        }
    }
}
