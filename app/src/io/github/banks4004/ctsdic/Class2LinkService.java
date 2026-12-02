package io.github.banks4004.ctsdic;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.hardware.usb.UsbDevice;
import android.hardware.usb.UsbManager;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;

/**
 * Does the job that has to outlive our own screen, which is why it is a foreground service: it reads
 * the Class 2 board over USB, and raises a banner over whatever is in front, Android Auto included.
 *
 * Its notification doubles as a health display: the counts climbing means it is alive, and counts
 * back at zero mean something killed and restarted it.
 */
public class Class2LinkService extends Service {

    public static final String CHANNEL = "ctsdic";
    public static final int NOTIFICATION_ID = 1;
    private static final String ACTION_USB_PERMISSION = "io.github.banks4004.ctsdic.USB_PERMISSION";

    /** The Class 2 sketch runs at 250000 (it has to keep up with a busy bus). */
    public static final int BAUD = 250000;

    /** Read by MainActivity. Single process, so plain fields are enough. */
    public static volatile boolean running = false;
    public static volatile String usbStatus = "not started";

    private Handler handler;
    private NotificationManager notifications;
    private UsbManager usb;
    private static SerialReader reader;
    private BroadcastReceiver usbEvents;
    /** The running service, for lines injected from the PC. Main thread only. */
    private static Class2LinkService instance;

    /** Treats `line` as if the board had sent it. Used by InjectReceiver (emulator testing). */
    static void inject(String line) {
        if (instance != null) {
            BusLog.received(line);
            instance.onSerialLine(line);
        }
    }

    @Override
    public void onCreate() {
        super.onCreate();
        instance = this;
        notifications = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        usb = (UsbManager) getSystemService(Context.USB_SERVICE);
        createChannel();
        startForeground(NOTIFICATION_ID, buildNotification());

        running = true;
        BusLog.init(this);

        if (reader != null) {       // a previous instance of this service that never got tidied up
            reader.stop();
            reader = null;
        }

        handler = new Handler(Looper.getMainLooper());

        usbEvents = new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                if (UsbManager.ACTION_USB_DEVICE_DETACHED.equals(intent.getAction())
                    && reader != null) {
                    reader.stop();
                    reader = null;
                    usbStatus = "Adapter unplugged";
                    resetCheck();
                }
                // Attach, detach, or the answer to our permission request: in every case just
                // re-evaluate what is plugged in.
                connectUsb();
            }
        };
        IntentFilter filter = new IntentFilter(ACTION_USB_PERMISSION);
        filter.addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED);
        filter.addAction(UsbManager.ACTION_USB_DEVICE_DETACHED);
        registerReceiver(usbEvents, filter);

        connectUsb();

        trips = new Trips(this);
    }

    /** Finds the adapter, asks for permission if needed, and starts reading. */
    private void connectUsb() {
        if (reader != null) {
            return;                       // already reading
        }
        UsbDevice device = UsbSerial.findDevice(usb);
        if (device == null) {
            usbStatus = "No Class 2 board found.\n" + UsbSerial.describeAttached(usb);
            refreshNotification();
            return;
        }
        if (!usb.hasPermission(device)) {
            usbStatus = "Asking for permission to use the adapter…";
            PendingIntent reply = PendingIntent.getBroadcast(this, 0,
                new Intent(ACTION_USB_PERMISSION).setPackage(getPackageName()),
                PendingIntent.FLAG_IMMUTABLE);
            usb.requestPermission(device, reply);
            return;
        }
        UsbSerial port = UsbSerial.open(usb, device, BAUD);
        if (port == null) {
            usbStatus = "Found the adapter but could not open it.";
            refreshNotification();
            return;
        }
        usbStatus = String.format("Connected %04X:%04X at %d baud",
            device.getVendorId(), device.getProductId(), BAUD);
        reader = new SerialReader(port, new SerialReader.Listener() {
            @Override
            public void onLine(final String line) {
                BusLog.received(line);             // here, on the serial thread: no disk on the main one
                handler.post(new Runnable() {
                    @Override
                    public void run() {
                        onSerialLine(line);
                    }
                });
            }
        });
        launchAsked = false;                       // a new connection: ask for the car's state again
        launchReadsSent = false;
        resetCheck();                              // and check the board can transmit before it does
        reader.start();
        refreshNotification();
    }

    /**
     * A line arrived: update what we know about the car, raise a banner for anything that just came
     * on, and redraw the corner dots and door icon when they changed.
     */
    private void onSerialLine(String line) {
        watchCheck(line);
        long kept = remembered();
        CarStatus.Change change = status.apply(line);
        if (!launchAsked && reader != null && status.busAwake(android.os.SystemClock.uptimeMillis())) {
            launchAsked = true;
            handler.postDelayed(launchAsk, LAUNCH_AFTER_MS);
        }
        AlertOverlay.Msg message = change.banner;
        // The Settings switches: the traction button's pop-ups and the warnings' are separate.
        if (message != null && !AppSettings.on(this, message.interrupt ? AppSettings.TRACTION : AppSettings.BANNERS)) {
            message = null;
        }
        if (message != null) {
            AlertOverlay.show(getApplicationContext(), message);
        }
        if (change.indicators) {
            StatusOverlay.update(this, status);
        }
        if (change.visual) {
            CarView.poke();                        // a door, the trunk or a lamp: show it at once
        }
        if (trips != null && change.fuelCounts > 0) {
            trips.onFuel(change.fuelCounts, android.os.SystemClock.uptimeMillis());
        }
        if (trips != null && change.distCounts > 0) {
            trips.onDistance(change.distCounts, android.os.SystemClock.uptimeMillis());
        }
        if ((status.driver == 1 || status.driver == 2) && status.driver != seenDriver) {
            onDriver(status.driver);
        }
        if (status.carVolumeAt != keepSeenAt) {
            keepSeenAt = status.carVolumeAt;
            handler.removeCallbacks(keepVolume);
            handler.postDelayed(keepVolume, KEEP_AFTER_MS);       // once the radio interface is done
        }
        if (trips != null && line.startsWith("# bus quiet")) {
            trips.onBusQuiet();
        }
        if (kept != remembered()) {
            DashPrefs.remember(this, status);
        }
        if (change.keyOn) {
            onKeyOn();
            handler.removeCallbacks(keepIdentity);   // once every module has had time to be heard
            handler.postDelayed(keepIdentity, CarStatus.CENSUS_MS + 500);
            noticeDone = false;
        }
        // which car this is: kept as soon as the VIN is whole, else once a second at most
        long now = android.os.SystemClock.uptimeMillis();
        if ((status.vin != null && !status.vin.equals(identityVin)) || now - identityAt >= 1000) {
            identityAt = now;
            identityVin = status.vin;
            CarIdentity.update(this, status, now);
        }
        refreshNotification();
    }

    private long identityAt;
    private String identityVin;
    private final Runnable keepIdentity = new Runnable() {
        @Override
        public void run() {
            CarIdentity.update(Class2LinkService.this, status, android.os.SystemClock.uptimeMillis());
            handler.post(carNotice);
        }
    };

    // ---- The car notice (Settings, Pop-ups; on by default) ----
    // Once the module check has settled each drive: if this car or board differs from the tested car
    // (CarCheck), a pop-up says what differs, unless the user asked not to see these differences again.
    // Never while moving: it waits until the car stops.
    private boolean noticeDone;                          // judged (and shown if needed) this drive
    private final Runnable carNotice = new Runnable() {
        @Override
        public void run() {
            if (noticeDone || !AppSettings.on(Class2LinkService.this, AppSettings.CAR_NOTICE)) {
                return;
            }
            CarCheck.Verdict v = CarCheck.now(Class2LinkService.this);
            if (v.state != CarCheck.DIFFERS || v.fingerprint().equals(CarIdentity.noticeDismissed(Class2LinkService.this))) {
                noticeDone = v.state != CarCheck.CHECKING;
                return;
            }
            if (status.busMph > 0) {
                handler.postDelayed(this, 3000);           // never while moving
                return;
            }
            noticeDone = true;
            CarNotice.show(getApplicationContext(), v);
        }
    };

    /** A fingerprint of the values DashPrefs keeps, to save them only when one changes. */
    private long remembered() {
        return status.voltAt + status.oilAt + status.fuelAt + status.outsideShownC + status.coolantC * 7L
            + status.driver * 13L + status.fuelEcm * 17L
            + status.transTempC * 23L;
    }

    /** The car as decoded from the board's lines; starts empty with each service. */
    private final CarStatus status = new CarStatus();

    // ---- Each driver's sound (Settings, on by default) ----
    // The car's radio interface puts the amp back to its defaults (volume 14, 16 80 80) about 2 s after
    // each key-on and engine start or stop. A second after it last did, send the driver's whole sound
    // set (DriverSound), as the radio would. Not when it sent 0 (its radio off), and at most 3 times a
    // minute, so it can never fight the interface in a loop. And when the door module names a different
    // driver than last time, send that driver's set, as the factory radio did. Only once the transmit
    // check has passed (below).
    private static final long KEEP_AFTER_MS = 1000;
    private static final long DRIVER_AFTER_MS = 1500;
    private long keepSeenAt;
    private int seenDriver = -1;
    private final long[] keptAt = new long[3];
    private final Runnable keepVolume = new Runnable() {
        @Override
        public void run() {
            int car = status.carVolumeLevel;
            if (!AppSettings.on(Class2LinkService.this, AppSettings.KEEP_AMP_VOLUME) || car <= 0 || !mayRestore()) {
                return;
            }
            DriverSound.apply(Class2LinkService.this, DriverSound.active(Class2LinkService.this));
        }
    };
    private final Runnable driverSound = new Runnable() {
        @Override
        public void run() {
            if (AppSettings.on(Class2LinkService.this, AppSettings.KEEP_AMP_VOLUME) && mayRestore()) {
                DriverSound.apply(Class2LinkService.this, DriverSound.active(Class2LinkService.this));
            }
        }
    };

    /** At most three restores a minute, whatever asks for them; none where the amp isn't (CarCheck). */
    private boolean mayRestore() {
        if (CarCheck.blocks(this, "sound_restore")) {
            return false;
        }
        long now = android.os.SystemClock.uptimeMillis();
        if (keptAt[0] != 0 && now - keptAt[0] < 60000) {
            return false;                                // three already this minute
        }
        System.arraycopy(keptAt, 1, keptAt, 0, keptAt.length - 1);
        keptAt[keptAt.length - 1] = now;
        return true;
    }

    /** The door module named driver d: if it isn't the one it named last (kept across restarts), theirs. */
    private void onDriver(int d) {
        seenDriver = d;
        int last = DriverSound.lastDriver(this);
        DriverSound.setLastDriver(this, d);
        if (last != -1 && last != d) {
            handler.removeCallbacks(driverSound);
            handler.postDelayed(driverSound, DRIVER_AFTER_MS);
        }
    }
    private Trips trips;

    /** The running service, as a context for what it keeps (DriverSound), or null. */
    static Context context() {
        return instance;
    }

    /** For the home screen's row of values: the running service's decoded state, or null. */
    static CarStatus carStatus() {
        return instance != null ? instance.status : null;
    }

    /**
     * Sends command lines to the Class 2 board. False if no board is connected. Lines that transmit
     * wait for the transmit check (below): they go at once after it has passed, wait for it while it
     * hasn't run (3 s at most), and are dropped if it failed. A dropped batch sets CarStatus.txRefusedAt,
     * so the screen that asked can say why (txBlockedReason).
     */
    static boolean sendToBoard(final String... lines) {
        final Class2LinkService s = instance;
        if (reader == null || s == null) {
            return false;
        }
        if (Looper.myLooper() == Looper.getMainLooper()) {
            s.submit(lines);
        } else {
            s.handler.post(new Runnable() {
                @Override
                public void run() {
                    s.submit(lines);
                }
            });
        }
        return true;
    }

    /** Whether the user has let the app transmit on the bus (Settings, This Car); off, it only listens. */
    private boolean sending() {
        return AppSettings.on(this, AppSettings.SEND);
    }

    /**
     * Settings, This Car's switch changed. On: run the transmit check now if the car is awake (it was
     * skipped at start), then the start-up reads if they haven't gone. Off: drop anything waiting and
     * turn the board's transmitter off. Main thread.
     */
    static void sendingSwitched() {
        Class2LinkService s = instance;
        if (s == null || reader == null) {
            return;
        }
        if (s.sending()) {
            if (s.launchAsked && txCheck == CHECK_NOT_RUN) {
                s.runCheck(s.launchReadsSent ? null : s.launchReads);
            }
        } else {
            s.handler.removeCallbacks(s.asker);
            s.asking = false;
            s.resetCheck();
            write("TX OFF");
        }
    }

    /** Writes lines to the board as they are. */
    private static void write(String... lines) {
        SerialReader r = reader;
        if (r == null) {
            return;
        }
        for (String l : lines) {
            r.send(l + "\n");
            BusLog.sent(l);
        }
    }

    // ---- The transmit check ----
    // Before the app transmits anything on a board connection, it checks that the board transmits
    // cleanly. With the bus awake, 1.5 s after the first frame (past any wake burst): TX ON and the
    // power-mode read (power_mode_request in app/class2.json), which every module sends at wake and
    // which changes nothing. It passes when the board reports its own frame came back off the bus intact
    // ("# TX echo ok") and the DIM answers (power_mode), both within 1.5 s. Until then anything else the app would transmit waits;
    // after a failure nothing is transmitted, and the check is tried again at the next key-on.
    // A failure is shown once per connection as a banner (Settings, Pop-ups, on by default). One where
    // the bus never followed the board is worded as the board not being able to transmit: a read-only
    // board has no transmit stage, and a full board's may have no power.
    static final int CHECK_NOT_RUN = 0, CHECK_RUNNING = 1, CHECK_PASSED = 2, CHECK_FAILED = 3;
    static volatile int txCheck = CHECK_NOT_RUN;
    private static volatile String checkNote = "";       // why it failed, or when it passed
    private static volatile boolean cannotTransmit;      // it failed because the bus never followed the board
    private static final String CANNOT_TRANSMIT = "This board can't transmit (read only, or its transmit stage "
        + "has no power)";
    private static final String CHECK_READ = "TX " + Class2.commandText("power_mode_request");   // answered by power_mode
    private static final long CHECK_WAIT_MS = 1500;
    private static final long HOLD_MS = 3000;
    private boolean checkEcho;
    private boolean checkAnswer;
    private Runnable afterCheck;                         // what passing lets run (the launch reads)
    private final java.util.ArrayList<String[]> held = new java.util.ArrayList<>();
    private final Runnable checkTimeout = new Runnable() {
        @Override
        public void run() {
            failCheck(checkEcho ? "no answer from the car" : "the board didn't report its frame back");
        }
    };
    private final Runnable holdExpired = new Runnable() {
        @Override
        public void run() {
            if (txCheck != CHECK_PASSED && !held.isEmpty()) {
                held.clear();
                status.txRefusedAt = android.os.SystemClock.uptimeMillis();
            }
        }
    };

    /** The check, for the Debug page. */
    static String txCheckText() {
        Class2LinkService s = instance;
        if (s != null && !s.sending()) {
            return "not run: sending to the car is off (Settings, This Car), so the app only listens";
        }
        switch (txCheck) {
            case CHECK_RUNNING:
                return "running…";
            case CHECK_PASSED:
                return "passed " + checkNote + ": the board's frame came back intact and the DIM answered";
            case CHECK_FAILED:
                return "failed: " + (cannotTransmit ? CANNOT_TRANSMIT.toLowerCase(java.util.Locale.US) : checkNote)
                    + ". Nothing is transmitted; it tries again at the next key-on";
            default:
                return "not run yet: it runs once the car is awake";
        }
    }

    /** Why a transmit was held back, for the screen that asked for it. */
    static String txBlockedReason() {
        Class2LinkService s = instance;
        if (s != null && !s.sending()) {
            return "Sending to the car is off (Settings, This Car)";
        }
        if (txCheck != CHECK_FAILED) {
            return "Transmit isn't checked yet (is the car on?)";
        }
        return cannotTransmit ? CANNOT_TRANSMIT : "The transmit check failed (" + checkNote + ")";
    }

    /** The check failed because the bus never followed the board: it has no working transmit stage. */
    static boolean boardCannotTransmit() {
        return txCheck == CHECK_FAILED && cannotTransmit;
    }

    private static boolean transmits(String[] lines) {
        for (String l : lines) {
            if (l.startsWith("TX ") && !l.equals("TX OFF")) {
                return true;
            }
        }
        return false;
    }

    /** Main thread. */
    private void submit(String[] lines) {
        if (transmits(lines) && !sending()) {
            status.txRefusedAt = android.os.SystemClock.uptimeMillis();
        } else if (txCheck == CHECK_PASSED || !transmits(lines)) {
            write(lines);
        } else if (txCheck == CHECK_FAILED) {
            status.txRefusedAt = android.os.SystemClock.uptimeMillis();
        } else {
            if (held.isEmpty()) {
                handler.removeCallbacks(holdExpired);
                handler.postDelayed(holdExpired, HOLD_MS);
            }
            held.add(lines);
        }
    }

    private void resetCheck() {
        txCheck = CHECK_NOT_RUN;
        checkNote = "";
        cannotTransmit = false;
        held.clear();
        afterCheck = null;
        if (handler != null) {
            handler.removeCallbacks(checkTimeout);
            handler.removeCallbacks(holdExpired);
        }
    }

    /** Runs the check, then `next` if it passes. */
    private void runCheck(Runnable next) {
        if (reader == null || txCheck == CHECK_RUNNING || txCheck == CHECK_PASSED || !sending()) {
            return;
        }
        afterCheck = next;
        txCheck = CHECK_RUNNING;
        checkEcho = false;
        checkAnswer = false;
        write("TX ON", CHECK_READ);
        handler.removeCallbacks(checkTimeout);
        handler.postDelayed(checkTimeout, CHECK_WAIT_MS);
    }

    /** The board's lines while the check runs: its report on its frame, and the DIM's answer. */
    private void watchCheck(String line) {
        if (txCheck != CHECK_RUNNING) {
            return;
        }
        if (line.startsWith("# TX echo ok")) {
            checkEcho = true;
        } else if (line.startsWith("# TX echo MISMATCH")) {
            failCheck("the board's frame came back changed");
            return;
        } else if (line.startsWith("# TX no echo")) {
            failCheck("the board's frame never came back");
            return;
        } else if (line.startsWith("# TX fault")) {
            boolean noFollow = line.contains("follow");
            failCheck(noFollow ? "the bus didn't follow the board" : "the board stopped driving the bus", noFollow);
            return;
        } else if (line.startsWith("# TX") && line.contains("gave up")) {
            failCheck("the board couldn't get a turn on the bus");
            return;
        } else if (line.startsWith("# cycle counter")) {
            failCheck("the board's clock isn't running right");
            return;
        } else {
            int[] f = CarStatus.frame(line);
            if (f != null && Class2.match("power_mode", f, 0) != null) {
                checkAnswer = true;
            }
        }
        if (checkEcho && checkAnswer) {
            passCheck();
        }
    }

    private void passCheck() {
        handler.removeCallbacks(checkTimeout);
        handler.removeCallbacks(holdExpired);
        txCheck = CHECK_PASSED;
        checkNote = android.text.format.DateFormat.format("HH:mm:ss", System.currentTimeMillis()).toString();
        Runnable next = afterCheck;
        afterCheck = null;
        boolean any = !held.isEmpty() || next != null;
        for (String[] lines : held) {
            write(lines);
        }
        held.clear();
        if (next != null) {
            next.run();
        }
        if (!any) {
            write("TX OFF");
        }
    }

    private void failCheck(String why) {
        failCheck(why, false);
    }

    private void failCheck(String why, boolean noFollow) {
        handler.removeCallbacks(checkTimeout);
        handler.removeCallbacks(holdExpired);
        txCheck = CHECK_FAILED;
        checkNote = why;
        cannotTransmit = noFollow;
        afterCheck = null;
        write("TX OFF");
        if (!held.isEmpty()) {
            held.clear();
            status.txRefusedAt = android.os.SystemClock.uptimeMillis();
        }
        // the board's state is one of the car notice's differences: show it again if it now differs
        noticeDone = false;
        if (status.censusSettled(android.os.SystemClock.uptimeMillis())) {
            handler.post(carNotice);
        }
    }

    static Trips trips() {
        return instance != null ? instance.trips : null;
    }

    // ---- Requests at key-on: voltage and oil life, nothing else ----
    // Oil life is only sent when asked (voltage is broadcast too, but asking gets it at once). After the
    // key-on burst, ask once for each, then check after 5 s and ask again for any not answered, 3 tries
    // at most; then TX OFF. Fuel level now comes from the ECM's own broadcast, so it is not asked for.
    // Only once the transmit check has passed.
    private static final String ASK_VOLTAGE = "TX " + Class2.commandText("read_voltage");   // answered by battery_voltage
    private static final String ASK_OIL = "TX " + Class2.commandText("read_oil_life");      // answered by oil_life
    private static final long AFTER_KEY_ON_MS = 8000;
    private int askTries;
    private long askedAt;
    private boolean asking;               // between the asker's TX ON and its TX OFF
    private final Runnable asker = new Runnable() {
        @Override
        public void run() {
            if (reader == null) {
                return;
            }
            boolean volt = askedAt == 0 || status.voltAt < askedAt;     // not answered since we asked
            boolean oil = askedAt == 0 || status.oilAt < askedAt;
            if ((!volt && !oil) || askTries >= 3) {
                sendToBoard("TX OFF");
                asking = false;
                return;
            }
            asking = true;
            askTries++;
            askedAt = android.os.SystemClock.uptimeMillis();
            sendToBoard("TX ON");
            if (volt) {
                sendToBoard(ASK_VOLTAGE);
            }
            if (oil) {
                sendToBoard(ASK_OIL);
            }
            handler.postDelayed(this, 5000);
        }
    };

    // ---- Asking for the car's state when the app starts ----
    // The car sends its lamps, power mode, driver and outside temperature only at wake and when they
    // change, so an app started after key-on (the head unit booting late) would know none of them.
    // Once per connection to the board, 1.5 s after the first frame (past any wake burst), send the
    // reads the modules use with each other, from the scan-tool address. Read-only; then TX OFF. The
    // power-mode read (49 FE F1 06) is the transmit check's, so these follow it once it passes. Doors,
    // the trunk and the locks have no known read: they are only sent at wake and when they change.
    private static final String[] LAUNCH_READS = {
        "TX " + Class2.commandText("read_driver"),        // the radio's start-up read
        "TX " + Class2.commandText("read_backlight"),     // park lamps / night (the cluster's read)
        "TX " + Class2.commandText("read_headlamps"),     // DA reads of DIM items are answered on DB
        "TX " + Class2.commandText("read_park_lamps"),
        "TX " + Class2.commandText("read_fog_lamps"),
        "TX " + Class2.commandText("read_outside_temp"),  // the DIM's read
    };
    private static final long LAUNCH_AFTER_MS = 1500;
    private boolean launchAsked;
    private boolean launchReadsSent;
    private final Runnable launchReads = new Runnable() {
        @Override
        public void run() {
            if (reader == null) {
                return;
            }
            launchReadsSent = true;
            String[] lines = new String[LAUNCH_READS.length + 1];
            lines[0] = "TX ON";
            System.arraycopy(LAUNCH_READS, 0, lines, 1, LAUNCH_READS.length);
            sendToBoard(lines);
            handler.postDelayed(new Runnable() {
                @Override
                public void run() {
                    if (!asking) {                           // else the key-on asker turns it off
                        sendToBoard("TX OFF");
                    }
                }
            }, 3000);
        }
    };
    private final Runnable launchAsk = new Runnable() {
        @Override
        public void run() {
            runCheck(launchReads);
        }
    };
    private final Runnable checkAgain = new Runnable() {
        @Override
        public void run() {
            if (txCheck == CHECK_FAILED) {
                txCheck = CHECK_NOT_RUN;
                runCheck(launchReadsSent ? null : launchReads);
            }
        }
    };

    private void onKeyOn() {
        handler.removeCallbacks(asker);
        if (!sending()) {
            return;                               // listening only: nothing is asked for
        }
        askTries = 0;
        askedAt = 0;
        handler.postDelayed(asker, AFTER_KEY_ON_MS);
        if (txCheck == CHECK_FAILED) {
            handler.removeCallbacks(checkAgain);
            handler.postDelayed(checkAgain, LAUNCH_AFTER_MS);
        }
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        connectUsb();     // e.g. started from the activity after a device was attached
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        running = false;
        if (instance == this) {
            instance = null;
        }
        StatusOverlay.hide(this);
        if (handler != null) {
            handler.removeCallbacks(asker);
        }
        if (trips != null) {
            trips.save();
        }
        DashPrefs.remember(this, status);
        if (handler != null) {
            handler.removeCallbacksAndMessages(null);
        }
        if (reader != null) {
            reader.stop();
            reader = null;
        }
        BusLog.finish();
        if (usbEvents != null) {
            try {
                unregisterReceiver(usbEvents);
            } catch (RuntimeException ignored) {
                // Never registered.
            }
        }
        usbStatus = "stopped";
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    private void createChannel() {
        if (notifications == null) {
            return;
        }
        NotificationChannel channel = new NotificationChannel(
            CHANNEL, "Class 2 link", NotificationManager.IMPORTANCE_LOW);
        channel.setDescription("Keeps reading the car through the Class 2 board");
        notifications.createNotificationChannel(channel);
    }

    private void refreshNotification() {
        if (notifications != null) {
            notifications.notify(NOTIFICATION_ID, buildNotification());
        }
    }

    private Notification buildNotification() {
        PendingIntent open = PendingIntent.getActivity(
            this, 0, new Intent(this, MainActivity.class), PendingIntent.FLAG_IMMUTABLE);

        String text = reader != null ? SerialReader.totalLines() + " lines read" : "No Class 2 board connected";

        return new Notification.Builder(this, CHANNEL)
            .setContentTitle("CTSDIC running")
            .setContentText(text)
            .setSmallIcon(android.R.drawable.stat_sys_warning)
            .setContentIntent(open)
            .setOngoing(true)
            .build();
    }
}
