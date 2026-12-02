package io.github.banks4004.ctsdic;

import android.content.Context;

import java.io.BufferedWriter;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Arrays;
import java.util.Date;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Records every line from the Class 2 board to a file on the unit, when switched on in Debug, so a
 * listen-only test needs no PC in the car. The files stay on the unit, in the app's folder
 * (Android/data/<package>/files/logs). The format: class2-yyyyMMdd-HHmmss.log, each line
 * "HH:mm:ss.SSS  line". Lines the app sent to the board are kept too, marked "> ".
 *
 * A new file starts with each recording and after each "# bus quiet", so a drive is one file. The
 * messages app/class2.json marks private are left out (Class2.isPrivate): OnStar's GPS position and the
 * VIN are never logged, so a log can be shared.
 *
 * Lines arrive on the serial thread and sends come from the main thread, hence synchronized.
 */
final class BusLog {

    /** Oldest files go first once the folder passes this. About 5 MB an hour of driving. */
    private static final long MAX_TOTAL_BYTES = 200L << 20;
    /** At most this much is lost if the unit loses power mid-drive. */
    private static final long FLUSH_MS = 2000;
    static final Pattern NAME = Pattern.compile("class2-\\d{8}-\\d{6}\\.log");

    private static final SimpleDateFormat FILE_TIME = new SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US);
    private static final SimpleDateFormat LINE_TIME = new SimpleDateFormat("HH:mm:ss.SSS", Locale.US);

    private static File dir;
    private static volatile boolean on;
    private static Writer out;
    private static File current;
    private static long flushedAt;
    /** For the Debug screen: blank while all is well. */
    static volatile String error = "";

    private BusLog() {
    }

    /** Called when the service starts. */
    static synchronized void init(Context context) {
        File d = context.getExternalFilesDir("logs");        // reachable with a file manager too
        if (d == null) {
            d = new File(context.getFilesDir(), "logs");
        }
        d.mkdirs();
        dir = d;
        on = Prefs.recordLog(context);
    }

    static synchronized void setRecording(Context context, boolean record) {
        Prefs.setRecordLog(context, record);
        on = record;
        if (!record) {
            close();
        }
    }

    /** The service is stopping: write out what is buffered. Recording carries on with the next line. */
    static synchronized void finish() {
        close();
    }

    static boolean recording() {
        return on;
    }

    /** A line from the board (or injected on the emulator). */
    static void received(String line) {
        if (!on || Class2.isPrivate(line)) {
            return;
        }
        write(line);
        if (line.startsWith("# bus quiet")) {
            synchronized (BusLog.class) {
                close();                  // the drive is over: the next line starts a new file
            }
        }
    }

    /** A line the app sent to the board. */
    static void sent(String line) {
        if (on) {
            write("> " + line);
        }
    }

    private static synchronized void write(String line) {
        if (!on || dir == null) {
            return;
        }
        try {
            if (out == null) {
                open();
            }
            long now = System.currentTimeMillis();
            out.write(LINE_TIME.format(new Date(now)));
            out.write("  ");
            out.write(line);
            out.write('\n');
            if (now - flushedAt >= FLUSH_MS) {
                out.flush();
                flushedAt = now;
            }
        } catch (IOException e) {
            error = e.getClass().getSimpleName() + (e.getMessage() == null ? "" : ": " + e.getMessage());
            close();
        }
    }

    private static void open() throws IOException {
        prune();
        current = new File(dir, "class2-" + FILE_TIME.format(new Date()) + ".log");
        // Append: a file reopened within the same second must not lose what is already in it.
        out = new BufferedWriter(new OutputStreamWriter(
            new FileOutputStream(current, true), StandardCharsets.UTF_8), 16384);
        flushedAt = System.currentTimeMillis();
        error = "";
    }

    private static void close() {
        if (out != null) {
            try {
                out.close();
            } catch (IOException ignored) {
                // Nothing more to do with it.
            }
        }
        out = null;
        current = null;
    }

    private static void prune() {
        File[] files = files();
        long total = 0;
        for (File f : files) {
            total += f.length();
        }
        for (int i = 0; i < files.length && total > MAX_TOTAL_BYTES; i++) {
            total -= files[i].length();
            files[i].delete();
        }
    }

    /** The log files, oldest first (the names sort by time). */
    static synchronized File[] files() {
        if (dir == null) {
            return new File[0];
        }
        File[] files = dir.listFiles(new java.io.FilenameFilter() {
            @Override
            public boolean accept(File d, String name) {
                return NAME.matcher(name).matches();
            }
        });
        if (files == null) {
            return new File[0];
        }
        Arrays.sort(files);
        return files;
    }
}
