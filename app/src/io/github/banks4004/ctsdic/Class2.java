package io.github.banks4004.ctsdic;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * What Class 2 bytes mean, looked up from one table: app/class2.json, which build.py turns into
 * Class2Table (generated, never edited). Every class that reads or sends a frame asks here: which
 * message a frame is and its values by name, the DIC warnings, the amp's items, the driver's settings
 * and the commands the app sends. The table owns what bytes mean; the classes own what the app does
 * with them. See the JSON's how_to_read for the frame patterns.
 */
final class Class2 {

    // DIC warning levels: how the app shows a warning (app/class2.json, "dic")
    static final int NONE = -1, INFO = 0, WARN = 1, ALERT = 2, ACTIVE = 3, TRAC = 4, HIDDEN = 5;

    private static final Map<String, Message> MESSAGES = new LinkedHashMap<>();
    private static final List<Message> MATCHABLE = new ArrayList<>();
    /** The messages app/class2.json marks private: the GPS position and the VIN. */
    private static final List<Message> PRIVATE_MESSAGES = new ArrayList<>();
    private static final Map<String, Command> COMMANDS = new LinkedHashMap<>();
    private static final Map<Integer, Warning> WARNINGS = new LinkedHashMap<>();
    private static final Map<String, Setting> SETTINGS = new LinkedHashMap<>();
    private static final List<String> READ_ORDER = new ArrayList<>();
    private static final List<AmpItem> AMP_ITEMS = new ArrayList<>();
    private static final Map<String, double[]> STEPS = new HashMap<>();
    private static final Map<String, int[]> PRESETS = new LinkedHashMap<>();
    private static final Map<Integer, String> SOUND_FIELDS = new LinkedHashMap<>();
    private static final Map<Integer, String[]> MODULES = new LinkedHashMap<>();
    private static final Map<Character, Integer> VIN_YEARS = new HashMap<>();
    private static final Map<Character, String> VIN_ENGINES = new HashMap<>();
    private static int vinYearAt, vinEngineAt, vinReferenceAt, vinReferenceYear;
    private static String vinReferenceCodes, vinReferenceCar, vinReferenceTested, cannotTell;
    private static final Map<String, Feature> FEATURES = new LinkedHashMap<>();

    static {
        Class2Table.load(new Table());
        for (Message m : MESSAGES.values()) {
            if (!m.also) {
                MATCHABLE.add(m);
            }
            if (m.secret) {
                PRIVATE_MESSAGES.add(m);
            }
        }
    }

    private Class2() {
    }

    // ---------- incoming ----------

    /** The message a frame is, read from byte j (the board's lines can start with its ms count), or null. */
    static Match match(int[] f, int j) {
        for (Message m : MATCHABLE) {
            if (m.pattern.matches(f, j, m.exactLength, m.answersOnly)) {
                return new Match(m, f, j);
            }
        }
        return null;
    }

    /**
     * Whether a board line is a message app/class2.json marks private (the GPS position, the VIN): those
     * are never logged or shown raw. The frame can start at byte 0 or 1 (the sketch's ms count).
     */
    static boolean isPrivate(String line) {
        int[] f = CarStatus.frame(line);
        if (f == null) {
            return false;
        }
        for (Message m : PRIVATE_MESSAGES) {
            for (int j = 0; j <= 1 && j + 4 <= f.length; j++) {
                if (m.pattern.matches(f, j, m.exactLength, m.answersOnly)) {
                    return true;
                }
            }
        }
        return false;
    }

    /** The frame read from byte j as this message, or null if it isn't one. */
    static Match match(String message, int[] f, int j) {
        Message m = message(message);
        return m.pattern.matches(f, j, m.exactLength, m.answersOnly) ? new Match(m, f, j) : null;
    }

    static Message message(String name) {
        Message m = MESSAGES.get(name);
        if (m == null) {
            throw new IllegalArgumentException("not in app/class2.json: message " + name);
        }
        return m;
    }

    /** A value worked out from its raw number, for a raw value kept elsewhere (e.g. CarStatus.voltRaw). */
    static double convert(String message, String value, int raw) {
        return message(message).value(value).decodeDouble(raw);
    }

    /** The raw byte a value's label stands for, e.g. code("power_mode", "mode", "run") = 07. */
    static int code(String message, String value, String label) {
        for (Map.Entry<Integer, String> e : message(message).value(value).labels.entrySet()) {
            if (e.getValue().equals(label)) {
                return e.getKey();
            }
        }
        throw new IllegalArgumentException("not in app/class2.json: " + message + " " + value + " label " + label);
    }

    /** One of a message's constants, e.g. the fuel counter's counts per gallon. */
    static double constant(String message, String key) {
        Double d = message(message).constants.get(key);
        if (d == null) {
            throw new IllegalArgumentException("not in app/class2.json: " + message + " constant " + key);
        }
        return d;
    }

    /** One message matched in a frame: its values by name. */
    static final class Match {
        final Message message;
        private final int[] f;
        private final int j;

        Match(Message message, int[] f, int j) {
            this.message = message;
            this.f = f;
            this.j = j;
        }

        String name() {
            return message.name;
        }

        boolean is(String name) {
            return message.name.equals(name);
        }

        /** Whether the frame is long enough to hold this value (for [optional] bytes). */
        boolean has(String value) {
            return message.value(value).present(f, j, message.pattern);
        }

        int raw(String value) {
            return message.value(value).raw(f, j, message.pattern);
        }

        int intValue(String value) {
            Value v = message.value(value);
            return v.decodeInt(v.raw(f, j, message.pattern));
        }

        double doubleValue(String value) {
            Value v = message.value(value);
            return v.decodeDouble(v.raw(f, j, message.pattern));
        }

        float floatValue(String value) {
            Value v = message.value(value);
            return v.decodeFloat(v.raw(f, j, message.pattern));
        }

        boolean flag(String value) {
            return intValue(value) != 0;
        }

        /** The bytes from this letter's place to the end, without the CRC. */
        int[] from(String letter) {
            int start = j + message.pattern.position(letter);
            return java.util.Arrays.copyOfRange(f, start, f.length - 1);
        }

        /** The bytes after the pattern, without the CRC. */
        int[] rest() {
            return java.util.Arrays.copyOfRange(f, Math.min(j + message.pattern.size, f.length - 1), f.length - 1);
        }
    }

    // ---------- the car: modules and VIN ----------

    /** What the app does that depends on the car or the board (app/class2.json, "features"). */
    static final class Feature {
        final String name, label, readOnly;     // readOnly: what is left on a read-only board, or null
        final boolean sends;
        final int[] needs;                      // module addresses

        Feature(String name, String label, boolean sends, String readOnly, int[] needs) {
            this.name = name;
            this.label = label;
            this.sends = sends;
            this.readOnly = readOnly;
            this.needs = needs;
        }
    }

    static Feature feature(String name) {
        Feature f = FEATURES.get(name);
        if (f == null) {
            throw new IllegalArgumentException("not in app/class2.json: feature " + name);
        }
        return f;
    }

    static Iterable<Feature> features() {
        return FEATURES.values();
    }

    /** What the bus doesn't say about a car (transmission, the radio it came with). */
    static String cannotTell() {
        return cannotTell;
    }

    /** How to say a module is missing, e.g. "No Bose amp found". */
    static String moduleMissing(int address) {
        String[] m = MODULES.get(address);
        if (m != null && m[2] != null) {
            return m[2];
        }
        return "No " + moduleName(address) + " module found";
    }

    /** A module's short name by address (app/class2.json, modules), or its address in hex if unknown. */
    static String moduleName(int address) {
        String[] m = MODULES.get(address);
        return m != null ? m[0] : String.format(Locale.US, "%02X", address);
    }

    /** A module's address by its short name in the table (e.g. "Tester" = F1). */
    static int moduleAddress(String name) {
        for (Map.Entry<Integer, String[]> e : MODULES.entrySet()) {
            if (e.getValue()[0].equals(name)) {
                return e.getKey();
            }
        }
        throw new IllegalArgumentException("not in app/class2.json: module " + name);
    }

    /** The modules the table knows, by address: {short name, what it is}. */
    static Map<Integer, String[]> modules() {
        return MODULES;
    }

    /**
     * The model year from a VIN as the bus gives it (characters 2-17, so position p is at p - 2), or -1
     * if the table doesn't know the code.
     */
    static int vinYear(String vin) {
        Integer y = vin != null && vin.length() >= vinYearAt - 1 ? VIN_YEARS.get(vin.charAt(vinYearAt - 2)) : null;
        return y != null ? y : -1;
    }

    /** GM's engine code letter in a VIN (characters 2-17), or 0 if too short. */
    static char vinEngineCode(String vin) {
        return vin != null && vin.length() >= vinEngineAt - 1 ? vin.charAt(vinEngineAt - 2) : 0;
    }

    /** The engine a code stands for, where a real car has confirmed it, else null. */
    static String vinEngineName(char code) {
        return VIN_ENGINES.get(code);
    }

    /** The VIN's model, body and engine codes (characters 2-17 given), or null if too short. */
    static String vinCodes(String vin) {
        int from = vinReferenceAt - 2, to = from + vinReferenceCodes.length();
        return vin != null && vin.length() >= to ? vin.substring(from, to) : null;
    }

    /** The reference car's codes, its year and what it is: the car the app was built and tested on. */
    static String referenceCodes() {
        return vinReferenceCodes;
    }

    /** The tested car's engine code letter. */
    static char referenceEngineCode() {
        return vinReferenceCodes.charAt(vinEngineAt - vinReferenceAt);
    }

    static int referenceYear() {
        return vinReferenceYear;
    }

    static String referenceCar() {
        return vinReferenceCar;
    }

    /** The whole tested car, including what the bus can't confirm (transmission, radio, amp). */
    static String referenceTested() {
        return vinReferenceTested;
    }

    // ---------- DIC warnings ----------

    static final class Warning {
        final int id, level;
        final String text, dot, bannerOn, bannerOff;

        Warning(int id, int level, String text, String dot, String bannerOn, String bannerOff) {
            this.id = id;
            this.level = level;
            this.text = text;
            this.dot = dot;
            this.bannerOn = bannerOn;
            this.bannerOff = bannerOff;
        }
    }

    /** Every DIC warning the table knows, by id. */
    static Iterable<Warning> warnings() {
        return WARNINGS.values();
    }

    static Warning warning(int id) {
        return WARNINGS.get(id);
    }

    // ---------- the amp ----------

    static final class AmpItem {
        final int item, sub;
        final String name, about;          // about: more detail, or null
        final int[] known;

        AmpItem(int item, int sub, String name, int[] known, String about) {
            this.item = item;
            this.sub = sub;
            this.name = name;
            this.known = known;
            this.about = about;
        }
    }

    static List<AmpItem> ampItems() {
        return AMP_ITEMS;
    }

    /** A step range: {min, max, bytes per step}. */
    static double[] steps(String name) {
        double[] s = STEPS.get(name);
        if (s == null) {
            throw new IllegalArgumentException("not in app/class2.json: amp steps " + name);
        }
        return s;
    }

    /** The radio's tone presets, by name: bass, mid, treble bytes. */
    static Map<String, int[]> presets() {
        return PRESETS;
    }

    /** The sound fields, by code, in the radio's order. */
    static Map<Integer, String> soundFields() {
        return SOUND_FIELDS;
    }

    /** A command to the amp as the bytes after its 8A 94 80 header (what Amp.send takes). */
    static int[] ampItem(String command, Object... values) {
        int[] f = command(command, values);
        if (f.length < 4 || f[0] != 0x8A || f[1] != 0x94 || f[2] != 0x80) {
            throw new IllegalArgumentException("not an amp command: " + command);
        }
        return java.util.Arrays.copyOfRange(f, 3, f.length);
    }

    /**
     * The same as ampItem, but the values given as the bytes themselves (name, byte pairs), for bytes
     * the app already holds, such as DriverSound's balance or tone bytes.
     */
    static int[] ampItemRaw(String command, Object... raw) {
        Command c = COMMANDS.get(command);
        if (c == null) {
            throw new IllegalArgumentException("not in app/class2.json: command " + command);
        }
        Object[] letters = new Object[raw.length];
        for (int i = 0; i + 1 < raw.length; i += 2) {
            Value v = c.values.get((String) raw[i]);
            if (v == null) {
                throw new IllegalArgumentException("not in app/class2.json: " + command + " value " + raw[i]);
            }
            letters[i] = v.letters[0];
            letters[i + 1] = raw[i + 1];
        }
        int[] f = fill(c.frame, letters);
        return java.util.Arrays.copyOfRange(f, 3, f.length);
    }

    /** An amp command's item byte (e.g. 19 for amp_tone). */
    static int itemCode(String command) {
        Command c = COMMANDS.get(command);
        if (c == null) {
            throw new IllegalArgumentException("not in app/class2.json: command " + command);
        }
        return Integer.parseInt(c.frame.trim().split("\\s+")[3], 16);
    }

    /** The key Amp keeps an amp command's item by: item, then its first byte (e.g. 19 80 for amp_tone). */
    static int ampKey(String command) {
        Command c = COMMANDS.get(command);
        if (c == null) {
            throw new IllegalArgumentException("not in app/class2.json: command " + command);
        }
        String[] t = c.frame.trim().split("\\s+");
        return Integer.parseInt(t[3], 16) << 8 | Integer.parseInt(t[4], 16);
    }

    // ---------- the driver's settings ----------

    static final class Setting {
        final String name, label, read;
        final int function, module, item;
        boolean decodeOn;               // on/off, else a number
        int index = -1, bit = -1, equals = -1;
        int whenIndex = -1, whenBit = -1, otherwise;
        int maxIndex;
        final Map<String, Integer> bits = new LinkedHashMap<>();
        String[] writeOn = new String[0], writeOff = new String[0], writeValue = new String[0];
        int[] choices = new int[0];
        String valueLetter;

        Setting(String name, String label, String read, int function, int module, int item) {
            this.name = name;
            this.label = label;
            this.read = read;
            this.function = function;
            this.module = module;
            this.item = item;
        }

        /** The value in a module's answer (CarStatus.moduleSetting: the item byte, then the data), or -1. */
        int decode(int[] a) {
            if (a == null || a.length <= maxIndex) {
                return -1;
            }
            if (decodeOn) {
                return bit >= 0 ? (a[index] >> bit) & 1 : (a[index] == equals ? 1 : 0);
            }
            if (whenIndex >= 0 && ((a[whenIndex] >> whenBit) & 1) == 0) {
                return otherwise;
            }
            return a[index];
        }

        /** The frames that write this value: on/off, or the number put in the value's letter. */
        String[] write(int value) {
            if (decodeOn) {
                return (value != 0 ? writeOn : writeOff).clone();
            }
            if (value == 0 && writeOff.length > 0) {
                return writeOff.clone();
            }
            String[] out = new String[writeValue.length];
            for (int i = 0; i < out.length; i++) {
                out[i] = text(fill(writeValue[i], valueLetter, value));
            }
            return out;
        }
    }

    static Setting setting(String name) {
        Setting s = SETTINGS.get(name);
        if (s == null) {
            throw new IllegalArgumentException("not in app/class2.json: setting " + name);
        }
        return s;
    }

    static Iterable<Setting> settings() {
        return SETTINGS.values();
    }

    /** The settings' reads, in the order the radio sent them. */
    static String[] settingReads() {
        String[] out = new String[READ_ORDER.size()];
        for (int i = 0; i < out.length; i++) {
            out[i] = setting(READ_ORDER.get(i)).read;
        }
        return out;
    }

    // ---------- commands ----------

    static final class Command {
        final String name, frame, to;
        final Map<String, Value> values = new LinkedHashMap<>();

        Command(String name, String frame, String to) {
            this.name = name;
            this.frame = frame;
            this.to = to;
        }
    }

    /**
     * A command's frame bytes, its values given as name, value pairs: a number goes through the value's
     * encode, a word through its map (e.g. "language", "french").
     */
    static int[] command(String name, Object... values) {
        Command c = COMMANDS.get(name);
        if (c == null) {
            throw new IllegalArgumentException("not in app/class2.json: command " + name);
        }
        Object[] letters = new Object[values.length];
        for (int i = 0; i + 1 < values.length; i += 2) {
            Value v = c.values.get((String) values[i]);
            if (v == null) {
                throw new IllegalArgumentException("not in app/class2.json: " + name + " value " + values[i]);
            }
            letters[i] = v.letters[0];
            letters[i + 1] = v.encode(values[i + 1]);
        }
        return fill(c.frame, letters);
    }

    /** The same as command, as hex text ("88 EB 80 88"), for the board's TX lines. */
    static String commandText(String name, Object... values) {
        return text(command(name, values));
    }

    /** A command's value worked out from a byte (e.g. the volume level from 16 80 xx). */
    static double decode(String command, String value, int raw) {
        Command c = COMMANDS.get(command);
        Value v = c != null ? c.values.get(value) : null;
        if (v == null) {
            throw new IllegalArgumentException("not in app/class2.json: " + command + " value " + value);
        }
        return v.decodeDouble(raw);
    }

    static int decodeInt(String command, String value, int raw) {
        Command c = COMMANDS.get(command);
        Value v = c != null ? c.values.get(value) : null;
        if (v == null) {
            throw new IllegalArgumentException("not in app/class2.json: " + command + " value " + value);
        }
        return v.decodeInt(raw);
    }

    /** The byte a command value's label stands for, e.g. commandCode("amp_tone", "kind", "a new setting") = C0. */
    static int commandCode(String command, String value, String label) {
        Command c = COMMANDS.get(command);
        Value v = c != null ? c.values.get(value) : null;
        if (v != null) {
            for (Map.Entry<Integer, String> e : v.labels.entrySet()) {
                if (e.getValue().equals(label)) {
                    return e.getKey();
                }
            }
        }
        throw new IllegalArgumentException("not in app/class2.json: " + command + " " + value + " label " + label);
    }

    /** A value's byte for a command, without building the frame (e.g. the volume byte for a level). */
    static int encode(String command, String value, double v) {
        Command c = COMMANDS.get(command);
        Value val = c != null ? c.values.get(value) : null;
        if (val == null) {
            throw new IllegalArgumentException("not in app/class2.json: " + command + " value " + value);
        }
        return val.encode(v);
    }

    /** A frame from a pattern of hex bytes and letters, the letters' bytes given as letter, byte pairs. */
    static int[] fill(String frame, Object... letters) {
        String[] t = frame.trim().split("\\s+");
        int[] out = new int[t.length];
        for (int i = 0; i < t.length; i++) {
            if (t[i].matches("[0-9A-F]{2}")) {
                out[i] = Integer.parseInt(t[i], 16);
                continue;
            }
            Integer b = null;
            for (int k = 0; k + 1 < letters.length; k += 2) {
                if (t[i].equals(letters[k])) {
                    b = (Integer) letters[k + 1];
                }
            }
            if (b == null) {
                throw new IllegalArgumentException("no byte for " + t[i] + " in " + frame);
            }
            out[i] = b & 0xFF;
        }
        return out;
    }

    static String text(int[] f) {
        StringBuilder b = new StringBuilder();
        for (int x : f) {
            b.append(b.length() > 0 ? " " : "").append(String.format(Locale.US, "%02X", x));
        }
        return b.toString();
    }

    // ---------- messages, values and patterns ----------

    static final class Message {
        final String name, from;
        final Pattern pattern;
        final boolean exactLength, answersOnly, also, secret;
        final Map<String, Value> values = new LinkedHashMap<>();
        final Map<String, Double> constants = new HashMap<>();

        Message(String name, String frame, String from, String where, int flags) {
            this.name = name;
            this.from = from;
            this.pattern = new Pattern(frame, where);
            this.exactLength = (flags & EXACT) != 0;
            this.answersOnly = (flags & ANSWERS_ONLY) != 0;
            this.also = (flags & ALSO) != 0;
            this.secret = (flags & PRIVATE) != 0;
        }

        Value value(String name) {
            Value v = values.get(name);
            if (v == null) {
                throw new IllegalArgumentException("not in app/class2.json: " + this.name + " value " + name);
            }
            return v;
        }
    }

    static final int EXACT = 1, ANSWERS_ONLY = 2, ALSO = 4, PRIVATE = 8;

    /** One value: which bytes, and how they become a number (decode) and back (encode). */
    static final class Value {
        final String name;
        final String[] letters;
        boolean signed;
        String type = "int";
        double zero, multiply = 1, divide = 1, add;
        String round;
        int bit = -1, mask = -1, percentOf;
        Map<Integer, Integer> map;
        final Map<Integer, String> labels = new LinkedHashMap<>();
        int otherwise;
        boolean hasElse;
        // encode
        boolean encodes;
        double eMultiply = 1, eDivide = 1, eAdd;
        String eRound;
        Integer eMin, eMax;
        final Map<String, Integer> eMap = new HashMap<>();

        Value(String name, String bytes) {
            this.name = name;
            this.letters = bytes.trim().split("\\s+");
        }

        boolean present(int[] f, int j, Pattern p) {
            for (String l : letters) {
                if (j + p.position(l) >= f.length - 1) {
                    return false;
                }
            }
            return true;
        }

        int raw(int[] f, int j, Pattern p) {
            int raw = 0;
            for (String l : letters) {
                raw = raw << 8 | f[j + p.position(l)];
            }
            if (signed) {
                int bits = 8 * letters.length;
                if ((raw & 1 << (bits - 1)) != 0) {
                    raw -= 1 << bits;
                }
            }
            return raw;
        }

        int decodeInt(int raw) {
            if (bit >= 0) {
                return (raw >> bit) & 1;
            }
            if (mask >= 0) {
                raw &= mask;
            }
            if (map != null) {
                Integer m = map.get(raw);
                return m != null ? m : otherwise;
            }
            if (percentOf > 0) {
                return Math.min(100, Math.round(raw * 100f / percentOf));
            }
            if (round == null && whole(zero) && whole(multiply) && whole(divide) && whole(add)) {
                long x = raw;
                x -= (long) zero;
                x *= (long) multiply;
                x /= (long) divide;
                x += (long) add;
                return (int) x;
            }
            return (int) decodeDouble(raw);
        }

        double decodeDouble(int raw) {
            if ("int".equals(type) && (bit >= 0 || mask >= 0 || map != null || percentOf > 0
                    || (round == null && whole(zero) && whole(multiply) && whole(divide) && whole(add)))) {
                return decodeInt(raw);
            }
            if ("float".equals(type)) {
                return decodeFloat(raw);
            }
            double x = raw;
            if (zero != 0) {
                x -= zero;
            }
            if (multiply != 1) {
                x *= multiply;
            }
            if (divide != 1) {
                x /= divide;
            }
            if (add != 0) {
                x += add;
            }
            return rounded(x, round);
        }

        float decodeFloat(int raw) {
            float x = raw;
            if (zero != 0) {
                x -= (float) zero;
            }
            if (multiply != 1) {
                x *= (float) multiply;
            }
            if (divide != 1) {
                x /= (float) divide;
            }
            if (add != 0) {
                x += (float) add;
            }
            return x;
        }

        int encode(Object v) {
            if (v instanceof String) {
                Integer b = eMap.get(v);
                if (b == null) {
                    throw new IllegalArgumentException("no byte for " + v + " in value " + name);
                }
                return b;
            }
            if (!eMap.isEmpty()) {
                Integer b = eMap.get(String.valueOf(((Number) v).intValue()));
                if (b == null) {
                    throw new IllegalArgumentException("no byte for " + v + " in value " + name);
                }
                return b;
            }
            return encode(((Number) v).doubleValue());
        }

        int encode(double v) {
            if (!encodes) {
                return (int) v;
            }
            double x = v;
            if (eMultiply != 1) {
                x *= eMultiply;
            }
            if (eDivide != 1) {
                x /= eDivide;
            }
            if (eAdd != 0) {
                x += eAdd;
            }
            int b = (int) rounded(x, eRound);
            if (eMin != null) {
                b = Math.max(eMin, b);
            }
            if (eMax != null) {
                b = Math.min(eMax, b);
            }
            return b;
        }

        private static boolean whole(double d) {
            return d == Math.rint(d);
        }

        private static double rounded(double x, String round) {
            if (round == null) {
                return x;
            }
            switch (round) {
                case "nearest": return Math.round(x);
                case "down": return Math.floor(x);
                case "half_away": return x >= 0 ? Math.floor(x + 0.5) : -Math.floor(-x + 0.5);
                default: throw new IllegalArgumentException("round " + round);
            }
        }
    }

    /**
     * A frame pattern, compiled: the byte values each place allows (8A, ??, ?A, A0-A3, CF|97, or a
     * lowercase letter pair for data, limited by 'where'), and where each letter is. Bytes in [brackets]
     * may be missing.
     */
    static final class Pattern {
        final String text;
        final long[][] allowed;
        final int need, size;
        private final Map<String, Integer> letters = new HashMap<>();

        Pattern(String text, String where) {
            this.text = text;
            Map<String, String> limits = new HashMap<>();
            if (where != null && !where.isEmpty()) {
                for (String w : where.split(";")) {
                    String[] kv = w.split("=", 2);
                    limits.put(kv[0].trim(), kv[1].trim());
                }
            }
            String[] t = text.trim().split("\\s+");
            allowed = new long[t.length][];
            int firstOptional = t.length;
            for (int i = 0; i < t.length; i++) {
                String tok = t[i];
                if (tok.startsWith("[")) {
                    firstOptional = Math.min(firstOptional, i);
                    tok = tok.substring(1);
                }
                if (tok.endsWith("]")) {
                    tok = tok.substring(0, tok.length() - 1);
                }
                if (tok.matches("[a-z]{2}")) {
                    letters.put(tok, i);
                    String limit = limits.get(tok);
                    allowed[i] = limit != null ? set(limit) : any();
                } else {
                    allowed[i] = set(tok);
                }
            }
            need = firstOptional;
            size = t.length;
        }

        int position(String letter) {
            Integer p = letters.get(letter);
            if (p == null) {
                throw new IllegalArgumentException("no " + letter + " in " + text);
            }
            return p;
        }

        /** Whether f, read from byte j (its last byte is the CRC), is this pattern. */
        boolean matches(int[] f, int j, boolean exact, boolean answersOnly) {
            int available = f.length - 1 - j;
            if (available < need || (exact && available != size)) {
                return false;
            }
            int n = Math.min(size, available);
            for (int i = 0; i < n; i++) {
                int b = f[j + i];
                if ((allowed[i][b >> 6] & 1L << (b & 63)) == 0) {
                    return false;
                }
            }
            return !answersOnly || (f[j] & 0x0F) != 0x09;
        }

        private static long[] any() {
            return new long[] {-1L, -1L, -1L, -1L};
        }

        /** The bytes an alternatives token allows: 8A, ??, ?A, A?, A0-A3, joined with |. */
        static long[] set(String spec) {
            long[] s = new long[4];
            for (String alt : spec.split("\\|")) {
                int lo, hi;
                if (alt.equals("??")) {
                    return any();
                } else if (alt.contains("-")) {
                    lo = Integer.parseInt(alt.substring(0, 2), 16);
                    hi = Integer.parseInt(alt.substring(3, 5), 16);
                } else if (alt.charAt(0) == '?') {
                    int low = Integer.parseInt(alt.substring(1), 16);
                    for (int b = low; b < 256; b += 16) {
                        s[b >> 6] |= 1L << (b & 63);
                    }
                    continue;
                } else if (alt.charAt(1) == '?') {
                    lo = Integer.parseInt(alt.substring(0, 1), 16) << 4;
                    hi = lo + 15;
                } else {
                    lo = hi = Integer.parseInt(alt, 16);
                }
                for (int b = lo; b <= hi; b++) {
                    s[b >> 6] |= 1L << (b & 63);
                }
            }
            return s;
        }
    }

    // ---------- loading (called by the generated Class2Table) ----------

    /** What Class2Table calls, once, to fill the lookups from app/class2.json. */
    static final class Table {
        Value value;
        Message message;
        Command command;
        Setting setting;

        Table message(String name, String frame, String from, String where, int flags) {
            message = new Message(name, frame, from, where, flags);
            MESSAGES.put(name, message);
            command = null;
            return this;
        }

        Table command(String name, String frame, String to) {
            command = new Command(name, frame, to);
            COMMANDS.put(name, command);
            message = null;
            return this;
        }

        Table value(String name, String bytes) {
            value = new Value(name, bytes);
            if (message != null) {
                message.values.put(name, value);
            } else {
                command.values.put(name, value);
            }
            return this;
        }

        Table constant(String key, double v) {
            message.constants.put(key, v);
            return this;
        }

        Table signed() {
            value.signed = true;
            return this;
        }

        Table type(String t) {
            value.type = t;
            return this;
        }

        Table zero(double v) {
            value.zero = v;
            return this;
        }

        Table multiply(double v) {
            value.multiply = v;
            return this;
        }

        Table divide(double v) {
            value.divide = v;
            return this;
        }

        Table add(double v) {
            value.add = v;
            return this;
        }

        Table round(String r) {
            value.round = r;
            return this;
        }

        Table bit(int b) {
            value.bit = b;
            return this;
        }

        Table mask(int m) {
            value.mask = m;
            return this;
        }

        Table percentOf(int p) {
            value.percentOf = p;
            return this;
        }

        Table map(int from, int to) {
            if (value.map == null) {
                value.map = new HashMap<>();
            }
            value.map.put(from, to);
            return this;
        }

        Table label(int raw, String text) {
            value.labels.put(raw, text);
            return this;
        }

        Table otherwise(int v) {
            value.otherwise = v;
            value.hasElse = true;
            return this;
        }

        Table encode(double multiply, double divide, double add, String round, Integer min, Integer max) {
            value.encodes = true;
            value.eMultiply = multiply;
            value.eDivide = divide;
            value.eAdd = add;
            value.eRound = round;
            value.eMin = min;
            value.eMax = max;
            return this;
        }

        Table encodeMap(String key, int b) {
            value.eMap.put(key, b);
            return this;
        }

        Table module(int address, String name, String full, String missing) {
            MODULES.put(address, new String[] {name, full, missing});
            return this;
        }

        Table feature(String name, String label, boolean sends, String readOnly, int... needs) {
            FEATURES.put(name, new Feature(name, label, sends, readOnly, needs));
            return this;
        }

        Table cannotTell(String text) {
            cannotTell = text;
            return this;
        }

        Table vinYear(int position, char code, int year) {
            vinYearAt = position;
            VIN_YEARS.put(code, year);
            return this;
        }

        Table vinEngine(int position) {
            vinEngineAt = position;
            return this;
        }

        Table vinEngineName(char code, String name) {
            VIN_ENGINES.put(code, name);
            return this;
        }

        Table vinReference(int position, String codes, int year, String car, String tested) {
            vinReferenceAt = position;
            vinReferenceCodes = codes;
            vinReferenceYear = year;
            vinReferenceCar = car;
            vinReferenceTested = tested;
            return this;
        }

        Table warning(int id, int level, String text, String dot, String bannerOn, String bannerOff) {
            WARNINGS.put(id, new Warning(id, level, text, dot, bannerOn, bannerOff));
            return this;
        }

        Table ampItem(int item, int sub, String name, String known, String about) {
            AMP_ITEMS.add(new AmpItem(item, sub, name, fill(known), about));
            return this;
        }

        Table steps(String name, double min, double max, double perStep) {
            STEPS.put(name, new double[] {min, max, perStep});
            return this;
        }

        Table preset(String name, String bytes) {
            PRESETS.put(name, fill(bytes));
            return this;
        }

        Table soundField(int code, String name) {
            SOUND_FIELDS.put(code, name);
            return this;
        }

        Table setting(String name, String label, String read, int function, int module, int item) {
            setting = new Setting(name, label, read, function, module, item);
            SETTINGS.put(name, setting);
            return this;
        }

        /** An on/off setting: bit of the byte at index (in the answer from the item byte), or equal to a byte. */
        Table decodeOn(int index, int bit, int equals) {
            setting.decodeOn = true;
            setting.index = index;
            setting.bit = bit;
            setting.equals = equals;
            setting.maxIndex = index;
            return this;
        }

        /** A number setting: the byte at index, or otherwise when the bit of the byte at whenIndex is clear. */
        Table decodeValue(int index, String letter, int whenIndex, int whenBit, int otherwise) {
            setting.decodeOn = false;
            setting.index = index;
            setting.valueLetter = letter;
            setting.whenIndex = whenIndex;
            setting.whenBit = whenBit;
            setting.otherwise = otherwise;
            setting.maxIndex = Math.max(index, whenIndex);
            return this;
        }

        Table settingBit(String name, int bit) {
            setting.bits.put(name, bit);
            return this;
        }

        Table writeOn(String... frames) {
            setting.writeOn = frames;
            return this;
        }

        Table writeOff(String... frames) {
            setting.writeOff = frames;
            return this;
        }

        Table writeValue(String... frames) {
            setting.writeValue = frames;
            return this;
        }

        Table choices(int... c) {
            setting.choices = c;
            return this;
        }

        Table readOrder(String... names) {
            for (String n : names) {
                READ_ORDER.add(n);
            }
            return this;
        }
    }
}
