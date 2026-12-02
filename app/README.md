# CTSDIC, the app

An Android app (package `io.github.banks4004.ctsdic`) for an aftermarket head unit in a 2003-07 Cadillac
CTS. It reads the car's Class 2 bus through the USB interface board (`../firmware`, `../hardware`), shows
a 3D model of the car and its readouts, and raises warnings as overlays that appear over any app, Android
Auto included. Developed on a Unisoc UIS8581A unit running Android 10; any Android 8+ unit with USB host
mode should do.

## What it does

**Home screen: the car in 3D.** The car (`../cars/<car>/car.bin`, packed by `build.py`) is drawn with
OpenGL ES 2.0 on a lit ground with its shadows; ambient occlusion is baked per vertex at export. Drag to
turn it; a flick coasts and slows (`Turntable`), and 5 s after the last touch it swings back on a damped
spring. Frames are drawn only while it moves. The gear (top right) opens Settings, the triangle (top
left) the warnings that are on.

Along the top: trips A and B (hold to reset a trip and its average), MPG (tap: instant, trip A's average,
trip B's; an average is the trip's miles over the fuel the ECM's counter says it used, idling included),
fuel, oil life, battery and outside temperature. Settings → Readouts adds rows under the car, each off
by default: speed, gear, RPM, coolant, transmission temperature, oil pressure, intake air, fuel flow,
pedal; launch timers (0-60 and quarter mile with trap speed: tap to arm, hold to reset); and a g-meter
beside the car. Speed and distance come only from Class 2: the ECM's speed and distance counter.

Settings → Features → Metric units switches the app to km, km/h, L/100 km, °C, kPa and L/h, and (with
sending on) tells the cluster too. Settings → Appearance has the theme, Auto by default (light,
dark while the headlights are on) or always Dark or Light, and the 3D car's paint.

**The 3D car follows the real one**: the doors and trunk lid swing open and shut on their hinges and the
lamps fade on and off from the same Class 2 messages: parking lamps, headlamps, high beams, fogs, brake
pedal, reverse. The headlamps, brakes and reverse throw light on the ground. The wheels roll at the
measured speed. Not shown: the hood (no message found, and the included car has no hood hinge) and the
turn signals (not on Class 2).

**Over every app** (overlays that can't be touched, so taps fall through to the map):
- A banner when something comes on: DIC warnings (amber) and alerts (red), TRUNK OPEN, traction and
  stability events, and the traction button's modes. Banners queue; the traction button's replace the
  one showing, so each press answers at once.
- A dot per standing warning, bottom left, for as long as it is on.
- The door icon, bottom right, while any door is ajar.

`# bus quiet` from the board (key off) clears all of it; the car re-announces at wake-up.

**The car's own settings** (Settings → Drivers and Features): personalization, lighting, locks and remote,
memory seat, mirrors and windows, as the factory radio's Feature Programming offered them, kept by the
car for each driver. The modules only ever change the seated driver's, so the other driver's are shown
as last read. Also the oil life reset.

**The factory Bose amplifier** (`Amp`, `DriverSound`): the home screen's AMP VOLUME −/+ sets the amp's
own level, 0-28; Settings → Audio has balance, fade, bass/mid/treble, the tone presets, sound field and
auto volume, kept for each driver and sent when they are in the seat.

## Sending to the car: off until you turn it on

Out of the box the app only **listens**. Settings → This Car → **Send to the car** lets it transmit:
- a transmit check when the car wakes (the power-mode read every module answers anyway),
- a few reads at start (driver, lamps, outside temperature) and at key-on (voltage, oil life),
- and what you change: car settings, sound, units, the oil life reset, restoring each driver's sound.

Everything was worked out and tested on one car, a 2006 CTS-V (LS2, 6-speed manual, navigation radio,
Bose amp). On another, This Car says what differs and which features are untested or unavailable.

## Which car, and This Car

The app works out which car it is on from what the car broadcasts anyway: the VIN (model year and GM's
model and engine codes) and the modules it hears. A module counts as missing once the car has run 10 s
without it. `CarCheck` compares that with the reference car in `app/class2.json` and with the board's
transmit check, and gives each feature in the table's `features` list a status: works, untested (another
year or engine), not available (a module it needs is missing, or sending is off), or limited.

Settings → This Car shows all of it; when something differs, the rail item turns amber and `CarNotice`
says so once the car is stopped ("Don't show again for this car"). Blocked features are grayed out with
a note and send nothing.

## Using it

1. Build it (below) and sideload `build/ctsdic.apk` (USB stick or browser download, then allow unknown
   sources). Install a later build the same way, over the top.
2. Open it and tap the red line in Settings → Debug to allow **display over other apps** (for the banners).
3. Plug in the Class 2 board. The service starts with it, and at power-up if it is already plugged in.
4. Optional: Settings → This Car → Send to the car.

## Privacy

The OnStar module broadcasts the car's GPS position on Class 2, and the dash module the VIN. Both are
marked `private` in `app/class2.json`, and the app never logs or shows those frames
(`Class2.isPrivate`): not in the bus logs and not in Debug's recent lines. The VIN is kept on the unit
to tell which car it is on, and shown on Settings → This Car. The firmware's no-GPS
build goes further: the position never leaves the board.

## Bus logs

With **Record bus log** on (Settings → Debug), the app saves every line from the board on the head unit,
in the app's folder: `Android/data/io.github.banks4004.ctsdic/files/logs/`. One file per drive, named
`class2-yyyyMMdd-HHmmss.log`, each line "HH:mm:ss.SSS  line", plus the lines the app sent (marked `> `).
GPS position and VIN frames are left out. The oldest files are deleted past 200 MB, and uninstalling the
app deletes them all.

## Surviving a power cycle

What was found on the development unit:

- **A short key-off is only sleep.** The app keeps running; it takes minutes off, or the RST pinhole, to
  get a real power-down.
- **A real reboot kills the app**, and that unit never delivers `BOOT_COMPLETED`,
  `LOCKED_BOOT_COMPLETED` or `QUICKBOOT_POWERON`. They are registered anyway in case yours does.
- **What works is the USB attach**, once the app is Direct Boot aware. Android 7+ sends
  `USB_DEVICE_ATTACHED` during Direct Boot, before unlock, and rebuilds its USB permission map as it does.
  An activity that is not `directBootAware` never sees it, so a board plugged in at power-up neither
  launches the app nor keeps its permission.
- The filter lives on `UsbLaunchActivity`, a separate `Theme.NoDisplay` activity: on the main screen,
  finishing it brought the app forward over whatever was in front.

With the board plugged in, none of the unit's own autostart settings are needed: the service comes up
within about 45 seconds of a reboot, with no permission dialog. Reinstalling can silently clear such
settings on some units.

## Building

```
python app/build.py                  # the default car, cars/cts2003
python app/build.py --car <name>     # another folder of cars/
python app/build.py --release        # signed with your own release key
```

No Gradle and no downloads: it drives the SDK build-tools directly (aapt2 → javac → d8 → zipalign →
apksigner) and signs with the SDK's debug key (`~/.android/debug.keystore`). `--release` signs with your
own key instead (`CTSDIC_KEYSTORE`, default `~/.android/ctsdic-release.jks`, alias `ctsdic`; the
password in a `.pass` file beside it or in `CTSDIC_KEY_PASS`). An update installs over an earlier
build only when both were signed with the same key. Needs Python 3, a JDK, and
the Android SDK at `%LOCALAPPDATA%\Android\Sdk` with build-tools 31.0.0 and platform android-31 (paths at
the top of `build.py`). The APK lands in `app/build/`.

- `d8.bat` and `apksigner.bat` pass `-Djava.ext.dirs`, which JDK 9+ rejects, so the script runs
  `lib/d8.jar` and `lib/apksigner.jar` directly instead.
- Every view is built in code; `res/` holds only the launcher icon, colors and the USB device filter.
- The build stamp (`BuildInfo`) is generated into `build/gen`, so building leaves the sources untouched.

**Class 2.** What the bus's bytes mean lives in one file, `app/class2.json`: every message the app
reads, the DIC warnings, the amp's items, the driver's settings and every command it sends. Each build
turns it (with `app/class2_tables.py`) into `Class2Table.java` (in `build/gen`) and a readable
`app/class2-reference.html` (not committed), and stops if two messages could match the same frame
or the code asks `Class2` for a name the table lacks. The code never compares header bytes itself: it
asks `Class2` which message a frame is and reads its values by name. Change a decode in the JSON, not
in the code.

**The 3D car.** `car.bin` (format v6, read by `CarModel`) was exported from Blender with a tool that
isn't included. Any folder of `cars/` with a `car.bin` and a `CREDITS.txt` can be packed; Settings →
About shows the credit.

## Trying it on a PC (emulator)

An Android 10 (API 29) emulator shaped like the head unit: 1280x800 landscape, density 160.

```
adb install -r app/build/ctsdic.apk
adb shell appops set io.github.banks4004.ctsdic SYSTEM_ALERT_WINDOW allow
adb shell am broadcast -n io.github.banks4004.ctsdic/.InjectReceiver -a io.github.banks4004.ctsdic.INJECT \
    --es lines "100000  8A EA 60 A0 9F 00 11  ok"     # FUEL LEVEL LOW, as if the board had sent it
```

The emulator has no USB board, so lines go in through `InjectReceiver`, an explicit broadcast guarded by
the DUMP permission (only the shell holds it, so no other app can fake a warning). Several lines can go in
one broadcast, split by `|`. They go through the same path as the board's lines; each needs a CRC byte
(any value) before `ok`. On Windows, use a recent emulator.
