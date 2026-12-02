package io.github.banks4004.ctsdic;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/**
 * Feeds lines into the app as if they had come from the Class 2 board, for the emulator on the PC:
 *
 *   adb shell am broadcast -n io.github.banks4004.ctsdic/.InjectReceiver -a io.github.banks4004.ctsdic.INJECT \
 *       --es lines "8A EA 28 A0 9B 00 DB  ok"
 *
 * Several lines can go in one broadcast, separated by newlines or "|" (easier through adb's shell), so
 * a capture can be fed in fast enough to keep up. The manifest guards this with the DUMP permission,
 * which only the shell and the system hold, so no app on the head unit can fake a warning (and the unit
 * has no ADB anyway).
 */
public class InjectReceiver extends BroadcastReceiver {

    @Override
    public void onReceive(Context context, Intent intent) {
        String lines = intent.getStringExtra("lines");
        if (lines == null) {
            return;
        }
        for (String line : lines.split("[\n|]")) {
            if (!line.trim().isEmpty()) {
                Class2LinkService.inject(line);
            }
        }
    }
}
