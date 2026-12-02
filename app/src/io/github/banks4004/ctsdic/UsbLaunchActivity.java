package io.github.banks4004.ctsdic;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;

/**
 * Exists only to catch the adapter being plugged in. Android grants permission for a USB device to
 * whichever activity its filter launches, so there has to be one — but it must not put anything on
 * screen in front of the radio. This starts the service and finishes before it ever draws, which is
 * what the NoDisplay theme in the manifest requires.
 *
 * Pointing the filter at MainActivity instead looked right but was not: finishing it brought the
 * app's own task forward and revealed the screen underneath.
 */
public class UsbLaunchActivity extends Activity {

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        // During Direct Boot the service cannot start yet, and that is fine: simply receiving this
        // intent is what makes Android remember our permission for the device. The auto-launch
        // starts the service once boot completes, and by then the permission is already granted.
        try {
            startForegroundService(new Intent(this, Class2LinkService.class));
        } catch (RuntimeException ignored) {
            // Too early in boot; the service comes up by itself shortly.
        }
        finish();
    }
}
