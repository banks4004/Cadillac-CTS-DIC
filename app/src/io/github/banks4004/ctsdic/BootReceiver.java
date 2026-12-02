package io.github.banks4004.ctsdic;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.hardware.usb.UsbManager;

/**
 * Starts the service when the head unit boots with the Class 2 board already plugged in, since on a
 * real power-up there is data to read. Some head units hold apps out of their auto-start list, in
 * which case this never fires (the USB attach still starts it).
 */
public class BootReceiver extends BroadcastReceiver {

    @Override
    public void onReceive(Context context, Intent intent) {
        UsbManager usb = (UsbManager) context.getSystemService(Context.USB_SERVICE);
        if (usb != null && UsbSerial.findDevice(usb) != null) {
            context.startForegroundService(new Intent(context, Class2LinkService.class));
        }
    }
}
