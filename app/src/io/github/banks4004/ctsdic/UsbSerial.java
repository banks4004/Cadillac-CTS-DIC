package io.github.banks4004.ctsdic;

import android.hardware.usb.UsbConstants;
import android.hardware.usb.UsbDevice;
import android.hardware.usb.UsbDeviceConnection;
import android.hardware.usb.UsbEndpoint;
import android.hardware.usb.UsbInterface;
import android.hardware.usb.UsbManager;

import java.util.Map;

/**
 * A serial stream from the Class 2 board over the plain Android USB host API, so the app needs no
 * library and no root. The board is a Nano R4, a USB CDC-ACM device (its own chip does USB): a
 * communications interface takes the standard class requests and a separate data interface carries
 * the bytes.
 */
public final class UsbSerial {

    /** Arduino SA. Only the Nano R4's running firmware (0x0074); 0x0374 is its bootloader. */
    public static final int VENDOR_ARDUINO = 0x2341;
    public static final int PRODUCT_NANO_R4 = 0x0074;

    // CDC-ACM class requests, sent to the communications interface.
    private static final int CDC_REQ_TYPE = UsbConstants.USB_TYPE_CLASS | 0x01;  // class, to an interface
    private static final int CDC_SET_LINE_CODING = 0x20;
    private static final int CDC_SET_CONTROL_LINE_STATE = 0x22;
    private static final int CDC_DTR_RTS = 0x03;

    private static final int TIMEOUT_MS = 200;

    private final UsbDeviceConnection connection;
    private final UsbInterface[] claimed;
    private final UsbInterface comm;     // where the class requests go
    private final UsbEndpoint in;
    private final UsbEndpoint out;
    private final byte[] packet;

    private UsbSerial(UsbDeviceConnection connection, UsbInterface[] claimed, UsbInterface comm,
                      UsbEndpoint in, UsbEndpoint out) {
        this.connection = connection;
        this.claimed = claimed;
        this.comm = comm;
        this.in = in;
        this.out = out;
        this.packet = new byte[in.getMaxPacketSize()];
    }

    static boolean isSupported(UsbDevice device) {
        return device.getVendorId() == VENDOR_ARDUINO && device.getProductId() == PRODUCT_NANO_R4;
    }

    /** The first attached device we can read, or null. */
    public static UsbDevice findDevice(UsbManager manager) {
        Map<String, UsbDevice> devices = manager.getDeviceList();
        for (UsbDevice device : devices.values()) {
            if (isSupported(device)) {
                return device;
            }
        }
        return null;
    }

    /** A one-line description of everything attached, for the status display. */
    public static String describeAttached(UsbManager manager) {
        Map<String, UsbDevice> devices = manager.getDeviceList();
        if (devices.isEmpty()) {
            return "no USB devices attached";
        }
        StringBuilder s = new StringBuilder();
        for (UsbDevice device : devices.values()) {
            if (s.length() > 0) {
                s.append('\n');
            }
            s.append(String.format("%04X:%04X %s", device.getVendorId(), device.getProductId(),
                device.getDeviceName()));
        }
        return s.toString();
    }

    /** Opens the device at `baud` 8N1. Returns null if it cannot be claimed. */
    public static UsbSerial open(UsbManager manager, UsbDevice device, int baud) {
        UsbInterface comm = null, data = null;
        for (int i = 0; i < device.getInterfaceCount(); i++) {
            UsbInterface f = device.getInterface(i);
            if (f.getInterfaceClass() == UsbConstants.USB_CLASS_COMM && comm == null) {
                comm = f;
            } else if (f.getInterfaceClass() == UsbConstants.USB_CLASS_CDC_DATA && data == null) {
                data = f;
            }
        }
        if (comm == null || data == null) {
            return null;
        }
        UsbEndpoint[] eps = bulkEndpoints(data);
        if (eps[0] == null || eps[1] == null) {
            return null;
        }
        UsbDeviceConnection connection = manager.openDevice(device);
        if (connection == null) {
            return null;
        }
        // Forced, so they are taken from the kernel's own CDC driver if it bound them first.
        if (!connection.claimInterface(comm, true) || !connection.claimInterface(data, true)) {
            connection.close();
            return null;
        }
        // Never 1200 baud: on these boards 1200 with DTR down is the signal to reboot into the
        // bootloader, where the port vanishes. The firmware ignores the rate anyway.
        if (baud == 1200) {
            baud = 250000;
        }
        byte[] coding = {(byte) baud, (byte) (baud >> 8), (byte) (baud >> 16), (byte) (baud >> 24),
            0 /* 1 stop bit */, 0 /* no parity */, 8 /* data bits */};
        connection.controlTransfer(CDC_REQ_TYPE, CDC_SET_LINE_CODING, 0, comm.getId(), coding,
            coding.length, TIMEOUT_MS);
        // DTR last: the board's firmware treats it as "a host has the port open" and only starts
        // sending once it is up.
        connection.controlTransfer(CDC_REQ_TYPE, CDC_SET_CONTROL_LINE_STATE, CDC_DTR_RTS, comm.getId(),
            null, 0, TIMEOUT_MS);
        return new UsbSerial(connection, new UsbInterface[] {comm, data}, comm, eps[0], eps[1]);
    }

    /** The interface's bulk IN and OUT endpoints, either of which may be null. */
    private static UsbEndpoint[] bulkEndpoints(UsbInterface iface) {
        UsbEndpoint in = null, out = null;
        for (int i = 0; i < iface.getEndpointCount(); i++) {
            UsbEndpoint ep = iface.getEndpoint(i);
            if (ep.getType() != UsbConstants.USB_ENDPOINT_XFER_BULK) {
                continue;
            }
            if (ep.getDirection() == UsbConstants.USB_DIR_IN) {
                in = ep;
            } else {
                out = ep;
            }
        }
        return new UsbEndpoint[] {in, out};
    }

    /** Reads whatever has arrived, as a string. Returns an empty string when nothing is waiting. */
    public String read() {
        // Cleared before every read. In the seconds after a boot, while the USB connection is still
        // settling, the transfer can report a length without refilling the buffer; reusing it then
        // replayed one line thousands of times (seen on the head unit). A cleared buffer turns
        // that into NULs, which are dropped below, instead of a stale copy of real data.
        java.util.Arrays.fill(packet, (byte) 0);
        int n = connection.bulkTransfer(in, packet, packet.length, TIMEOUT_MS);
        if (n < 0) {
            // No answer at all, which also happens while settling and returns at once: back off
            // briefly so the reader does not spin.
            try {
                Thread.sleep(5);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            return "";
        }
        if (n == 0) {
            return "";            // nothing: the line is idle
        }
        return new String(packet, 0, n, java.nio.charset.StandardCharsets.ISO_8859_1)
            .replace("\u0000", "");
    }

    /** Sends a line. */
    public boolean write(String line) {
        if (out == null) {
            return false;
        }
        byte[] data = line.getBytes(java.nio.charset.StandardCharsets.ISO_8859_1);
        return connection.bulkTransfer(out, data, data.length, TIMEOUT_MS) == data.length;
    }

    public void close() {
        try {
            // DTR down tells the firmware nobody is reading, so it stops sending at once. Safe:
            // the line coding is never 1200, so this can't trigger the bootloader.
            connection.controlTransfer(CDC_REQ_TYPE, CDC_SET_CONTROL_LINE_STATE, 0, comm.getId(),
                null, 0, TIMEOUT_MS);
        } catch (RuntimeException ignored) {
            // Already gone.
        }
        for (UsbInterface iface : claimed) {
            try {
                connection.releaseInterface(iface);
            } catch (RuntimeException ignored) {
                // Already gone.
            }
        }
        connection.close();
    }
}
