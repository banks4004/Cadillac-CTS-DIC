# CLAUDE.md

Guidance for AI coding agents working in this repository. Read it before changing anything.

## What this is

Driver information for a 2003-07 Cadillac CTS whose factory radio was replaced by an aftermarket Android
head unit. An Arduino Nano R4 on a small interface board listens to (and optionally transmits on) the
car's GM Class 2 bus, SAE J1850 VPW at 10.4 kbps, and passes every frame to an Android app over USB
serial. The app decodes the frames and shows a 3D car, gauges, DIC warnings as overlays, the Bose amp's
settings and the car's personalization settings.

Everything was worked out on one car: a 2006 CTS-V (LS2, 6-speed manual, navigation radio, Bose amp).
Treat other years and trims as untested; the app's This Car page (`CarCheck`) exists for that.

## Layout

| Path | What |
|---|---|
| `app/` | The Android app. Plain Java, no Gradle, no libraries. See `app/README.md`. |
| `app/src/io/github/banks4004/ctsdic/` | All app sources, one package. |
| `app/build.py`, `app/class2_tables.py` | The build, and the Class 2 table generator it runs. |
| `firmware/src/main.cpp` | The board's firmware: the one source. |
| `firmware/arduino/` | Arduino IDE sketches: copies of `main.cpp` (the no-GPS one adds `#define NO_GPS`). |
| `hardware/` | Wiring diagrams and circuit schematics (full and read-only board) as PDF, with PNG copies in `hardware/PNGs/`; the enclosure STL. Their SVG sources aren't in the repo. |
| `app/class2.json` | **The single source of truth** for every Class 2 message, warning, amp item, setting and command. |
| `cars/cts2003/` | The 3D car (`car.bin`) and its license credit (`CREDITS.txt`). |

## Commands

```
python app/build.py                    # builds app/build/ctsdic.apk (also regenerates the Class 2 tables)
python app/build.py --release          # the same, signed with a release key (see the top of build.py)
cd firmware && pio run                 # builds the no-GPS firmware (default env); -e nano_r4_with_gps for the other
```

Testing the app without a car (Android 10 emulator, landscape 1280x800, density 160):

```
adb install -r app/build/ctsdic.apk
adb shell appops set io.github.banks4004.ctsdic SYSTEM_ALERT_WINDOW allow
adb shell am broadcast -n io.github.banks4004.ctsdic/.InjectReceiver -a io.github.banks4004.ctsdic.INJECT \
    --es lines "100000  8A EA 60 A0 9F 00 11  ok"     # FUEL LEVEL LOW, as if the board had sent it
```

- Injected lines go through `InjectReceiver` (several lines per broadcast, split by `|` or newlines; the
  explicit `-n` is needed, Android 8+ drops implicit broadcasts) into the same
  `Class2LinkService.onSerialLine` path as real board lines. They skip `SerialReader`, so the Debug
  page's recent-lines box stays empty.
- A test line needs a CRC byte (any value; it isn't checked) and `ok`: the app takes the last hex byte
  before `ok` as the CRC, so without one it eats your last data byte.
- If the emulator screen stays black after a reinstall, force-stop the app and relaunch it. If it won't
  render at all, start it with `-gpu swiftshader_indirect`.
- `build.py` assumes Windows default locations: the SDK under `%LOCALAPPDATA%\Android\Sdk` with
  build-tools 31.0.0 and platform android-31, and the debug keystore at `~/.android/debug.keystore`. On
  another OS, adjust the paths at the top of `build.py`.

## Rules that must hold

- **`app/class2.json` is the only place a decode lives.** Code never compares header bytes itself: it
  asks `Class2` which message a frame is and reads values by name. To add or fix a decode, edit the JSON;
  the build turns it into `Class2Table.java` and checks it. It also writes a readable
  `app/class2-reference.html`, which isn't committed.
- **GPS position and VIN stay private.** Both are marked `"private": true` in `class2.json`, and
  `Class2.isPrivate` keeps those frames out of the bus logs (`BusLog`) and the recent lines
  (`SerialReader`). Never log, display or export them raw. Mark any new identifying message `private`
  too. The VIN may be shown decoded on the This Car page only.
- **Sending to the car is opt-in.** Every transmit goes through `Class2LinkService.sendToBoard`, which
  drops anything while Settings → This Car → Send to the car (`AppSettings.SEND`, default off) is off,
  and holds or drops it until the board's transmit check passes. Never write to the board around that
  path, and never add automatic transmits that bypass it.
- **Every feature that sends is declared.** Add it to `features` in `class2.json` with `"sends": true` and
  the modules it `needs`, and check `CarCheck.blocks(context, "<feature>")` before sending. That is what
  grays it out on cars without the module, on read-only boards and while sending is off.
- **Only send frames seen on the car's bus.** Every command in `class2.json` was first captured on the
  bus, from the factory radio or between the car's own modules. Don't invent frames or write to modules
  nothing on the car writes to.
- **No logos or non-redistributable assets.** The Cadillac crest is deliberately removed from the 3D car;
  never add GM logos, badges or trademarked artwork. The 3D car is CC BY 4.0: its `CREDITS.txt` must ship
  with it and stay visible in Settings → About (which reads `CREDITS.txt` from the APK's assets). A new
  car in `cars/<name>/` needs its own `CREDITS.txt` and a license that allows redistribution.
- **No dependencies.** The app has no Gradle, AndroidX or third-party libraries, by design. Use the
  platform APIs, and write a small class rather than pull in a library.

## How it fits together

1. The firmware reports each frame as one line: `<ms>  <hex bytes, CRC last>  ok|CRC|ERR <why>  [IFR ..]`,
   plus report lines starting `#` (for example `# bus quiet` at key-off, `# TX echo ok`). It accepts
   `TX ON`, `TX OFF` and `TX <hex bytes, no CRC>`. USB CDC serial; nothing is printed until the host
   raises DTR.
2. `UsbSerial` and `SerialReader` read lines on their own thread (the USB bulk reads block, so never on
   the main thread) and post them to the main thread.
3. `Class2LinkService` (a foreground service, so it outlives the activities) handles each line on the
   main thread: the transmit check, `CarStatus.apply`, banners (`AlertOverlay`), the corner dots and door
   icon (`StatusOverlay`), trips, per-driver sound (`DriverSound`) and the car's identity (`CarIdentity`).
4. `CarStatus` holds the decoded state. It is main-thread only, except a few `volatile` fields the UI
   reads and the module-setting and amp-item maps, which are `synchronized`. Keep new state the same way.
   Screens read it through `Class2LinkService.carStatus()`.
5. `CarCheck` compares the car and board with the reference car in `class2.json` and decides, per
   feature, whether it works, is untested, limited or unavailable.
6. Every view is built in code (no layout XML). `res/` holds only the launcher icon, colors and the USB
   device filter. Warnings are `TYPE_APPLICATION_OVERLAY` windows (they need the "display over other
   apps" grant), not notifications: these units suppress heads-up notifications over fullscreen apps.

## The UI

Head units are landscape screens used while driving: developed at 1280x800, density 160 (1 dp = 1 px).
Keep touch targets big (Settings rows are 56-64 dp) and text readable at a glance.

- **Colors come from `Palette`** (Dark, Light, or Auto, which follows the headlights; Auto is the
  default). Never hard-code a color in a screen. A theme change recreates the activity. The overlays
  (banners, dots, door icon) keep their own look in either theme.
- **Home screen (`MainActivity`):** the 3D car fills the screen; across the top trips A and B (hold to
  reset), MPG (tap cycles instant, trip A average, trip B average), fuel, oil life, battery and outside
  temperature; optional extra readouts in a row under the car; the launch timers on the left and the
  g-meter on the right; the amp volume at the bottom; the warnings triangle top left (`WarningsActivity`)
  and the gear top right (`SettingsActivity`). A main-thread handler refreshes it every 100 ms.
- **How values look (`MainActivity.show`):** `--` in dim when there's no data; dim when the value is only
  remembered from before (`DashPrefs` keeps fuel, oil life, battery, outside, coolant and transmission
  temperature across restarts, so the screen isn't empty before the car speaks); bright when heard this
  session. Messages the car sends only on change (speed, RPM, oil pressure, pedal, gear) hold their value
  while the bus is talking (speed until 6 s after the last frame); streamed ones go stale: fuel flow after
  3 s, instant economy after 5 s.
- **Units:** `CarStatus` keeps base units (°C, mph, kPa, meters, US gallons). Convert only for display,
  following `AppSettings.METRIC`.
- **Adding a readout:** decode it in `class2.json`; add a field to `CarStatus`, set in `apply()` by
  message name; add an `AppSettings.SHOW_*` key (keys starting `show_` default to off); add its row in
  `SettingsActivity.readouts()`; add its cell in `MainActivity.buildExtraRow()` and its value in
  `refreshExtras()`, with a `DashPrefs` entry if it should survive a restart.
- **Settings (`SettingsActivity`):** a rail of pages in groups (DISPLAY, CAR, APP). The page constants,
  `TITLES` and `GROUP_AT` (where each group starts) must stay in step when you add a page; `EXTRA_PAGE`
  opens a page directly (the car notice's Details opens This Car). A page is rebuilt when shown, and
  `tick()` refreshes its live parts every 500 ms. Build rows with the helpers (`block`, `row`,
  `appToggle`, `words`, `segments`) so pages look alike.
- **Changing the car's settings:** a row can only be changed while parked (under 0.5 mph; the factory
  radio refused while moving too), for the driver in the seat, once the module has answered since they
  got in. The write is followed by the module's read. A change shows "Sending…" and only reports success
  when the module's own answer confirms the new value (`CarFeatures.answeredAt`); otherwise it says it
  wasn't confirmed. Keep that pattern: never say a change worked before the car does.
- **The 3D car:** `CarView` is a `GLSurfaceView` that renders only when something moves
  (render-when-dirty). Call `CarView.poke()` when the car's state changes what it should show (the
  service does this for doors and lamps). `Turntable` is touched from the UI thread and stepped on the GL
  thread, so it is synchronized; keep shared state between those threads guarded too.
- **Overlays:** `AlertOverlay` shows the banners; `StatusOverlay` draws a dot per standing warning, its
  symbol picked by the warning's `dot` in `class2.json` (`DotGlyphs`), and the door icon. Both are
  untouchable, so taps reach the map underneath. `CarNotice` is the only touchable overlay.
- **The warning chime:** a warning or alert banner (`AlertOverlay.Msg.warning`) plays `WarningChime` as
  it actually appears, if Settings → Pop-ups → Chime with warnings is on. The sound is made in code (no
  sound file) and plays on the media stream with no audio focus, so music isn't paused. The traction
  button's banners and systems at work (TRACTION ENGAGED) don't chime.
- **Warnings page:** one card per warning that is on now; swipe to dismiss. A warning the car is still
  sending (they repeat about every 0.7 s) comes straight back.

## app/class2.json

Its `how_to_read` section is the full specification. The traps:

- Frames are written **without** the CRC; the board's lines carry it as the last byte.
- Matching is by prefix: a longer frame still matches unless `exact_length`. Bytes in `[brackets]` may be
  missing. `??` is any byte; `A0-A3` a range; `CF|97` either.
- Lowercase letters are data bytes, two letters per byte, read big-endian across the letters a value
  lists. `where` restricts a lettered byte, so the same letters can be both matched and read.
- `answers_only`: the first byte's low hex digit is not 9. A 9 there marks a read request, not an
  answer; without it, a read and its answer both count.
- No two messages may match the same frame, except one marked `also` (read alongside the other). A broad
  `??` pattern easily creates an overlap, and the build rejects it.
- Messages decode what the car sends. Commands are what the app sends, their letters filled through
  `encode` (the reverse of a decode). Settings have a read, an answer, a decode and a write; a write
  always lands on the driver currently in the seat.
- `features` gates the UI and all sending (see the rules above); `read_only` says what is left of a
  feature on a receive-only board.

The build (`app/class2_tables.py`, run by `build.py`) fails if a name is used twice, a value or
`where` names a letter not in its frame, two messages overlap, or Java code asks `Class2` for a name the
JSON lacks. That last check scans the source for literal names, so renaming or removing an entry breaks
the build where it is used; a name built at runtime is not checked.

## Firmware

- `main.cpp` is the only source. `NO_GPS` (the recommended build) drops the OnStar module's GPS frames
  (`xx E9 97 ...`) by their header, so the position never reaches the head unit. After every change,
  copy `main.cpp` into both `.ino` sketches below their header lines (the no-GPS one keeps its
  `#define NO_GPS`), so the Arduino IDE builds match PlatformIO's.
- Symbol timing uses the Cortex-M4 cycle counter (48 ticks per µs). It wraps every ~89 s, so always
  compare the difference of two readings, never absolute values. If the counter isn't running at 48 MHz,
  transmit is refused on purpose.
- D8 (receive) comes from an inverting stage: bus active (~7 V) reads LOW. D10 (transmit) HIGH drives
  the bus active.
- Pin access in the timing paths is through the port registers; `digitalRead`/`digitalWrite` are too
  slow. Only ever write `BUS_OUT` (D10): `R_BSP_PinWrite` clears a pin's interrupt select, so writing D8
  that way silences receive.
- Transmit sends a whole frame (~15 ms at most) in a tight loop with interrupts off, timing each symbol
  from the bus edge that starts it. A competing dominant bit shows up ~64 µs from our edge; the
  arbitration threshold is 30 µs. Every sent frame comes back through the decoder as an echo and is
  checked. Lost arbitration and a disturbed frame are retried; `TX_NO_FOLLOW` (the bus never followed
  us, e.g. no 8 V on a read-only board) never is.
- EOF has no edge (the bus just stays passive), so `loop()` times it out; otherwise the last frame on a
  quiet bus would wait for the next one to be reported.
- USB writes block while the host isn't reading, and the bus can't wait: lines are built whole in a
  buffer and written or dropped. Never add a `Serial.print` in a timing path.
- Never open the R4's port at 1200 baud: 1200 with DTR down is the bootloader request, and the port
  disappears into DFU (the app sets DTR last and never uses 1200). Flashing on Windows needs the Arduino
  Renesas DFU driver.
- Uploads (Arduino IDE and PlatformIO) ask the running firmware to detach into the bootloader, and the core
  gets there by letting the watchdog run out. So `loop()` stops refreshing the watchdog once the core sets
  `is_watchdog_reset_in_progress_for_upload`; without that, uploads fail with "Lost device after RESET?".
  A board that still won't take an upload: double-press reset, and the bootloader waits (LED fading).
- The Arduino IDE writes its own declaration of every function at the first function in the file
  (`ticks()`), so a function taking a type defined further down needs its own declaration after that type
  (see `Frame`), or the sketches stop compiling. PlatformIO doesn't do this, so check both builds.
- J1850 CRC: polynomial 0x1D, initial 0xFF, result inverted.
- Timing changes can't be checked by building alone: test them on a bench bus or the car, watching
  the board's `# TX` report lines and the echo check, before trusting them.

## Head unit quirks

These are Android 10 aftermarket units (developed on a Unisoc UIS8581A).

- `BOOT_COMPLETED` and the `QUICKBOOT_POWERON` variants are never delivered after a real reboot. The app
  starts from the USB attach instead: the `USB_DEVICE_ATTACHED` filter sits on `UsbLaunchActivity`, a
  separate `Theme.NoDisplay` activity marked `android:directBootAware="true"`. Android sends the attach
  during Direct Boot and rebuilds its USB permission map as it does; without Direct Boot awareness there
  is no auto-start and a permission dialog on every boot. Don't move the filter onto `MainActivity`:
  finishing it brings the app's task forward.
- A short key-off only sleeps the unit and the app keeps running. A real reboot takes minutes off or the
  RST pinhole, so short cycles test nothing.
- There is no ADB on the units. Install is by sideloading the APK.

## Learned on the car

Behavior found by driving and bench testing, which explains code that might otherwise look odd.

### Wake, sleep and power mode

- Every module sends a heartbeat, `08 FF <address> 03`, about every 2 s with the key on (the amp about
  every 1.5 s). `CarCheck` counts a module missing once the car has run 10 s without its heartbeat.
- Power mode is the DIM's `28 FF 40 06 pm`: `03` off with the bus awake, `06` accessory, `07` run, `09`
  off with retained accessory power (`09` becomes `03` when a door opens). Opening a door alone wakes the
  bus.
- Any node can ask for the power mode with `49 FE F1 06`, and the DIM answers within milliseconds. That's
  the app's transmit check: the safest first transmit, a read whose echo and answer can both be verified.
- Key-on brings a burst of traffic. After a board connects, the app waits 1.5 s past the first frame
  before its transmit check; the key-on reads wait 8 s. At key-off the firmware reports `# bus quiet`,
  which ends a bus log and clears the overlays.
- The OnStar module broadcasts its GPS fix every second even with the key off, so the bus can be busy
  while parked.

### What the car broadcasts, and what must be asked for

- **Streamed:** the fuel-used counter every 0.5 s, the four wheel speeds about 1.7 a second, battery
  voltage about every 5 s.
- **On change only:** vehicle speed (about 10 a second while it changes), RPM (every ~30 rpm, so
  near-constant while the engine runs), coolant, gear, intake air, sideways g (quiet on a straight road,
  gaps up to ~30 s), transmission temperature now and then.
- **At wake and on change, never repeated:** lamps, power mode, the driver.
- **Only at key-on:** the outside temperature the dash shows, the VIN (characters 2-17; the first isn't
  broadcast), the traction state.
- A head unit that boots after key-on misses all of that, which is why the app sends a few reads at start
  (`LAUNCH_READS`, with sending on) and why the ECM's heartbeat stands in for RUN when the power mode is
  unknown. Show "unknown" until a value is heard, or ask for it once.
- **Reads have a fixed shape:** a request to function X (first byte's low digit 9) is answered on X+1.
  Modules answer the scan-tool address `F1` just as they answered the factory radio (`80`), with no
  diagnostic session or security; the ECM answers within about 1-20 ms.
- **No OBD-II on Class 2:** legislated requests (`68 6A F1 01 00`) get no answer; this car's ECM does OBD
  over the high-speed CAN bus. Don't expect standard PIDs.
- DIC warnings repeat every 0.6-0.8 s while active. React to a warning turning on or off, never to each
  repeat.

### Decodes that fooled us

- The brake pedal (EBCM `68 33 28`) was first taken for the parking brake, reverse (RIM `AA DB 42 88`) for
  the brake, and DIM item 1 (headlamps) for the clutch; the seat belt reads the opposite way to the first
  guess. Watch one control at a time, with a narrated timeline, before trusting a decode.
- `xx DB <module> ii` frames carry an item ID (bits 0-6) and its state (bit 7), and one header carries
  several items (the DIM sends item 1, then item 6 about 30 ms later). Decode by item, not by header.
- There are two fuel levels: the readout uses the ECM's `fuel_level` (`A8 83 10 12`); the cluster's
  (`A8 83 60 20`) comes only as an answer or once the engine runs. Fuel level sloshes about 10 % while
  driving.
- Outside temperature: the dash showed the HVAC's filtered value (`68 F3 99 10`), which comes only at
  key-on (or when asked). Between key-ons the app follows the raw sensor (`88 B3 99 20`), which heat-soaks
  when parked, so it shows a drop at once but lets a rise creep in at 1 °C per 10 minutes; the next
  key-on value resets it.
- Distance comes from the ECM's counter (4000 a mile). The cluster's odometer frame reads 1-2 miles more
  than the dash.
- TRAC OFF is two steps: the first press already turns traction control off, the second sets a second
  flag and the dash light, the third turns everything back on.
- DIM `88 72 40 24` looks like a light sensor and isn't (the same values day and night).
- Not on Class 2 at all: turn signals, hazards, flash-to-pass, wipers, horn, steering angle and engine oil
  temperature (wired straight to the cluster).

### What fights what

- **The head unit's radio interface** (the harness adapter that stands in for the factory radio, at
  address `80`) sends the Bose amp a set-up burst at every power-mode change (each key-on, engine start
  and stop) that resets the volume to 14 (`8A 94 80 16 80 80`). Anything sent to the amp before is lost.
  The app puts the driver's sound back about a second later, at most three times a minute so it can never
  fight the interface in a loop, and not when the burst set the volume to 0. Otherwise the interface
  leaves the amp alone.
- **The amp echoes every frame it accepts** as `AA 95 81` plus the same bytes, 5-20 ms later. An echo
  means it took the frame, not that the sound changed.
- The amp asks for the radio's settings (`CB 95 81 xx 80`); with the factory radio gone nothing answers,
  which is harmless. In the tone frame, `19 80 F0 ..` answers the amp and `19 80 C0 ..` is a new
  setting; bass, mid and treble always go together. Volume byte = round(level × 255 / 28), level 0-28;
  level 0 is sent as mute then volume 0, and leaving 0 as unmute then the volume.
- A driver change (memory buttons or fob, door module `88 CF A4 07 0n`) also triggers the car's own seat,
  mirror and climate recall and a chime.
- The cluster answers a units change with a query the factory radio answered with the language; the app
  sends that answer too, or the change doesn't stick.

### Before sending a new frame

- Start with a read, and verify both the board's echo and the module's answer. `TX_NO_FOLLOW` means the
  transmit stage isn't powered or the bus is asleep; don't retry blindly.
- Reads go out from `F1`, the scan-tool address. Everything that changes something (amp, car settings,
  units, oil reset, the chime) goes out from `80`, the factory radio's address, exactly as the radio sent
  it: the app stands in for the radio. Never send as any other module. A module's own frames impersonate
  it and move real hardware: the driver door switch's frames (`8A C5 A4 A0/A1 22`) really lock and unlock
  the doors.
- **Never replay the immobilizer / theft-deterrent exchange at crank** (`28 93 C0 ..`, `49 92 C0 42`).
- A setting write changes the car for the seated driver, with no undo beyond writing the old value back.
  Changes should be one-off and opt-in; automatic sends should be few, rate-limited and gated by
  `CarCheck`.

### USB

- While the connection settles after a boot, a bulk read can report a length without refilling its
  buffer, which once replayed one line thousands of times. `UsbSerial` clears the buffer before every
  read and `SerialReader` drops an exact repeat within 1 s. Keep the firmware's millisecond count at the
  start of every line: it's what makes every genuine line unique.

## Logic that looks odd but is deliberate

Each of these exists because of something the car, the head unit or the bus does. Keep them when
refactoring.

### Sending

- **The app and the harness adapter share the radio's address.** Both send to the amp as `80`, and the
  board decodes the app's own frames as they come back off the bus. `CarStatus` remembers what the app
  sent in the last 2 s (`noteAmpSent` / `oursJustSent`), so its own frames aren't mistaken for the
  adapter's, which is how the volume reset is noticed.
- **The transmit check runs once per board connection** before anything else is sent: sends wait up to
  3 s for it, and are dropped if it fails. It is tried again at the next key-on. When the bus never
  followed the board, the failure is reported as a read-only board, so features degrade to their
  read-only form instead of erroring. Its failure banner shows once per connection.
- **The board transmits only between `TX ON` and `TX OFF`.** The app turns the transmitter off 4 s after
  its last send. On the hardware side, a 1 µF capacitor in series with D10 and the firmware's watchdog
  both release a stuck-high D10, so a hung board can't hold the bus.
- **Key-on reads retry:** 8 s after key-on (past the burst) the app asks for voltage and oil life, checks
  5 s later and asks again for whatever wasn't answered, three tries at most, then turns TX off.

### Each driver

- **Sound is kept per driver.** Every amp frame the app sends is recorded for the driver in the seat
  (`DriverSound.noteSent`). When the door module names a different driver from last time (remembered
  across restarts, so a change while the head unit was off still counts), that driver's whole set goes
  out 1.5 s later, as the factory radio did. A change made for the other driver in Settings → Audio is
  kept and sent when they get in.
- **Car settings are kept per driver** (`CarFeatures`), refreshed whenever a module answers. The car only
  ever changes the seated driver's, so the other driver's are shown as last read, read-only.

### Knowing the car

- **The car is remembered between drives** (`CarIdentity`): a start where the board powered up too late
  to hear the VIN still knows the car from last time. The 10 s module census starts when the app first
  knows the car is running, not at key-on, because the board powers up with the key and can miss it.
- **The car notice waits** until the module census has settled and the car is stopped. "Don't show again
  for this car" holds only while the VIN and the list of differences stay the same.

### What the screen shows

- **Auto theme:** dark while the low beams are on. Until the car has reported the headlamps, the dash
  backlight's night setting stands in (it follows the parking lamps, and the start-up read always gets
  it). While the bus sleeps the last choice holds, because at key-off the lamps read off and it would
  flip to light; the choice is remembered for the next start.
- **Banners are driven by state changes,** so one that can't show yet waits rather than being dropped
  (it would never come again). Only the latest waits, so a flood still yields one banner; the traction
  button's banners interrupt instead, so each press answers at once.
- **Trip averages count only while the fuel counter is arriving,** so a stretch driven with the board
  unplugged doesn't skew them. Resetting a trip resets its average.
- **The launch timers** put the start where the first few speeds extrapolate to zero (the ECM reads
  nothing below about 1 mph) and interpolate the finish between the speeds either side of it. There is
  no drag-strip rollout, and wheelspin flatters the time, since the ECM's speed comes from the driven
  wheels.
- **The g-meter centers when stopped,** because sideways g is sent only on change and would otherwise
  hold the last turn's value while standing.

### Logs

- **Bus logs** start a new file at each `# bus quiet` (one file per drive), flush every 2 s (at most 2 s
  is lost if power drops), delete the oldest past 200 MB, and leave out the private frames.

## The 3D car

- `car.bin` is format v6, little-endian, read by `CarModel` (which is its reference). Each chunk has
  16-bit indices, so a part over 65535 vertices is split.
- Groups: -1 fixed, 0-3 wheels (told apart by position, so their order doesn't matter), 4-7 doors LF RF
  LR RR, 8 hood, 9 trunk lid. An empty group never moves: `cts2003` has no hood hinge.
- Textures are looked up by file name beside `car.bin` in the APK's assets.
- The car is exported from Blender with a tool that isn't in this repo; a new car needs its own exporter
  writing the same format, modeled closed and unlit.

### Bringing your own car

A user's own model goes in `cars/<name>/` and is built with `python app/build.py --car <name>`. Write a
small exporter for that model (in Blender, for example) rather than a general one.

- **The byte layout is `CarModel.parse()`**, field by field, and the comments on `CarModel.Chunk` say what
  each field means. In short: `"CTSV"`, version 6, bounds (min, max), camera position, camera target, lens
  and sensor width (mm), the lamp count and each lamp (direction toward it, energy), the chunk count, then
  per chunk: name; the three-color paint ramp; alpha, metallic, roughness, roughness where the metal map is
  1, coat; flags; color and metal texture names (empty for none); group; pivot; axis; three numbers
  (wheels: rolling radius, rim radius, rim face along the axle; hinges: full opening angle in radians);
  lamp color, strength and its eight function weights; vertex count; index count; vertices; 16-bit
  indices, plus 2 bytes of padding when the index count is odd. Strings are a 16-bit length then UTF-8.
- **Exactly three header lamps** (key, shadow, fill): the renderer reads all three. The easiest start is to
  copy the camera and lamps from `cars/cts2003/car.bin` and scale the new car to the same length (about
  4.8 m), so the existing framing fits it.
- **Name the body paint material `CTSV_Paint…`.** Only chunks whose name starts with that are recolored by
  Settings → Appearance → Paint; anything else keeps its own color.
- **Per-vertex ambient occlusion** is the seventh float of each vertex: 1 open, 0 enclosed. All 1s works
  if you don't bake it.
- **Moving parts:** wheels are groups 0-3, spinning about their axle (camber included in the axis). Doors
  (4-7), hood (8) and trunk lid (9) swing about their hinge axis by the opening angle; check the sign by
  opening a door in the emulator. Leave a group out if the model can't move it.
- **Lamps light by function:** set a part's eight weights (low, high, parking, brake, turn L, turn R,
  reverse, fog) to make it light with the real car; all zeros for anything that isn't a lamp.
- **Ship a `CREDITS.txt`** beside `car.bin` (Settings → About shows it), use a model whose license allows
  redistribution, and remove manufacturer logos and badges.

## Conventions

- Java 8 language level (`javac --release 8`); minSdk 26, targetSdk 29. The code uses anonymous classes,
  not lambdas: match it.
- Package `io.github.banks4004.ctsdic`; one flat package.
- Comments explain why, in full sentences, at the density of the surrounding code.
- American English in text, comments, docs and identifiers.
- User-facing text is short, plain and specific ("Not available: this board is read only. See This
  Car."). Settings rows have a title and one line of detail.
- `build.py` writes generated sources (`Class2Table.java`, `BuildInfo.java`) to `app/build/gen`; nothing
  in `src/` is generated.

## Before you finish a change

- `python app/build.py` succeeds (it also fails on a `class2.json` conflict or an unknown name).
- For firmware changes: `pio run` for both environments, and both sketches updated and compiling in the
  Arduino IDE.
- Try the change in the emulator, feeding frames through `InjectReceiver`, when it affects what the app
  shows.
- Check that nothing new logs or shows GPS position or the VIN, and that nothing new sends outside
  `sendToBoard` and `CarCheck`.
