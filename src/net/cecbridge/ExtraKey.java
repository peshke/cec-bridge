package net.cecbridge;

import android.view.KeyEvent;

/**
 * Optional keys the TV's HDMI-CEC framework can translate (checked against this TV's
 * HdmiCecKeycode table). A plain class rather than an enum: build-tools 34's d8 crashes
 * on enums compiled by JDK 21.
 */
final class ExtraKey {
    static final ExtraKey[] ALL = {
            new ExtraKey(KeyEvent.KEYCODE_GUIDE, "Guide", "Opens the box's TV guide (CEC 0x53)"),
            new ExtraKey(KeyEvent.KEYCODE_INFO, "Info", "Shows programme info (CEC 0x35)"),
            new ExtraKey(KeyEvent.KEYCODE_LAST_CHANNEL, "Last channel", "Jumps back to the previous channel (CEC 0x32)"),
            new ExtraKey(KeyEvent.KEYCODE_CAPTIONS, "Subtitles", "Subtitle menu or toggle (CEC 0x51)"),
            new ExtraKey(KeyEvent.KEYCODE_MEDIA_AUDIO_TRACK, "Audio track", "Switches audio language (CEC 0x33)"),
    };

    final int keyCode;
    final String title;
    final String subtitle;

    private ExtraKey(int keyCode, String title, String subtitle) {
        this.keyCode = keyCode;
        this.title = title;
        this.subtitle = subtitle;
    }

    static boolean isExtra(int keyCode) {
        for (ExtraKey k : ALL) if (k.keyCode == keyCode) return true;
        return false;
    }
}
