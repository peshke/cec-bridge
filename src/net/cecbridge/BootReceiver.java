package net.cecbridge;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.util.Log;

/** Starts the CEC daemon after boot, even before the accessibility service connects. */
public class BootReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        PendingResult pending = goAsync();
        new Thread(() -> {
            try {
                // adbd's network port can come up a little after boot completes.
                for (int i = 0; i < 12; i++) {
                    try {
                        DaemonLink.startDaemon(context);
                        break;
                    } catch (java.net.ConnectException notYet) {
                        Thread.sleep(5000);
                    }
                }
            } catch (Throwable e) {
                Log.w("CecBridge", "boot start failed: " + e);
            } finally {
                pending.finish();
            }
        }).start();
    }
}
