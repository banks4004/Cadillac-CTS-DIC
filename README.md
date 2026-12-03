# Cadillac CTS DIC

***Use at your own risk. This is a personal project tested on only one car.***

This project restores the Driver Information Center (DIC) functionality to 2003-2007 Cadillac CTS cars that have had their factory head units swapped to an aftermarket Android unit. It does this with an Arduino Nano R4, a simple circuit board, a few wires from the car, and an Android app for the aftermarket head unit. Much of the code was written with Claude Code, and a [CLAUDE.md](CLAUDE.md) is included to make assisted changes easier and more accurate.

I do not plan to update and continue work on this; however, if you choose to use it and find bugs or issues, please report them. I will try to address them as soon as I can.

The project has a read-only variant if you do not want to transmit to the car, and instead just listen for data. Why might you want a read-only version of the board? A transmitting board that misbehaves can disrupt the car's shared Class 2 wire. See [Risks of communicating on the Class 2 bus](#risks-of-communicating-on-the-class-2-bus).

## Gallery

<table>
  <tr>
    <td align="center" width="33%">
      <a href="media/home.jpg"><img src="media/home.jpg" width="280" alt="The app's home screen with every readout switched on"></a><br>
      <sub>The home screen, with every readout switched on</sub>
    </td>
    <td align="center" width="33%">
      <a href="media/settings-features.jpg"><img src="media/settings-features.jpg" width="280" alt="Settings, Features: the car's own settings for each driver"></a><br>
      <sub>Settings: the car's own features, kept for each driver</sub>
    </td>
    <td align="center" width="33%">
      <a href="media/settings-audio.jpg"><img src="media/settings-audio.jpg" width="280" alt="Settings, Audio: the factory Bose amp's settings for each driver"></a><br>
      <sub>Settings: the Bose amp's sound, kept for each driver</sub>
    </td>
  </tr>
  <tr>
    <td align="center" width="33%">
      <a href="media/settings-popups.jpg"><img src="media/settings-popups.jpg" width="280" alt="Settings, Pop-ups: the warning banners and corner indicators"></a><br>
      <sub>Settings: warning pop-ups over any app</sub>
    </td>
    <td align="center" width="33%">
      <a href="media/warning.jpg"><img src="media/warning.jpg" width="280" alt="The TRACTION ENGAGED banner over the home screen while driving"></a><br>
      <sub>A warning banner while driving: traction control engaged</sub>
    </td>
    <td align="center" width="33%">
      <a href="media/board.jpg"><img src="media/board.jpg" width="280" alt="The interface board in its printed enclosure"></a><br>
      <sub>The board in its printed enclosure</sub>
    </td>
  </tr>
  <tr>
    <td align="center" width="33%">
      <a href="media/warning-over-apps.jpg"><img src="media/warning-over-apps.jpg" width="280" alt="The FUEL LEVEL LOW banner over another app, with its dot in the corner"></a><br>
      <sub>A warning over another app, with its dot left in the corner</sub>
    </td>
    <td align="center" width="33%">
      <a href="hardware/PNGs/Hardware-Setup-And-Wiring.png"><img src="hardware/PNGs/Hardware-Setup-And-Wiring.png" width="280" alt="Wiring diagram for the full board"></a><br>
      <sub>Wiring the full board (receive and transmit)</sub>
    </td>
    <td align="center" width="33%">
      <a href="hardware/PNGs/Read-Only_Hardware-Setup-And-Wiring.png"><img src="hardware/PNGs/Read-Only_Hardware-Setup-And-Wiring.png" width="280" alt="Wiring diagram for the read-only board"></a><br>
      <sub>Wiring the read-only board</sub>
    </td>
  </tr>
</table>

## Functionality you get back

- Traction control feedback - Visual feedback when setting all 4 TC modes
- Warning messages the old radio showed - About 40 warnings like "Fuel Level Low", "Change Engine Oil", "Traction Engaged", and "Service Transmission", shown as pop-ups over any app with an optional soft chime
- Feature programming (including per-driver) - lights at unlock, twilight delay, delayed locking, doors unlock at key off, horn at lock, enhanced chime volumes, recall seat positions / auto seat exit, lock passenger window, mirrors tilt to curb in reverse, personalization on/off
- Imperial/metric units option for the gauge cluster
- Bose amp control - Adjust the amp's volume like the OEM radio (my aftermarket head unit keeps its volume at 50%), as well as the amp's EQ, balance, fade, sound field, and AVC
- Vehicle info - fuel economy, trip readouts, outside temp, oil life, etc
- Status - door open, trunk open, reverse, etc
- Oil life reset

If you choose the read-only version you will lose these:
- Bose amp control
- Feature Programming
- Oil life reset
- Cluster units change
- Consistent read values on startup (some values we request at startup instead of just waiting for the next report)

Things I found sent on Class 2 that I did not include in the app (see the Class 2 tables near the bottom of the page):
- Parking brake (it already appears on the gauge cluster)
- Ability to send window up/down commands (risky without knowing their positions)
- Lock status and ability to lock/unlock the car (didn't seem necessary)
- Seat belt status
- Some HVAC things like A/C, rear defrost, and heated seats (left out because the HVAC screen wouldn't reflect a change made from the app)
- Rough-road value from ABS reporting how bumpy the ride is
- XM radio channel and text info

Things I tested that are not sent by the car on Class 2 (or I couldn't find them):
- Turn signals and hazards
- Hood popped
- Sunroof
- Engine oil temp
- Wipers
- Horn
- Clutch pedal
- Steering angle
- Window positions
- HVAC fan speed, temp, air position, and recirculation mode
- Steering wheel buttons other than traction control (at least for my car)
- OBD-II requests

## App UI and additional features

The UI of the app is a simple home screen with a color customizable [free model from Sketchfab](https://sketchfab.com/3d-models/cadillac-cts-2003-b2513829cdf4410daf821ade477e657c). In my app I used a fancier 3D model I bought from CGTrader but cannot distribute. (If you want to use your own model, I recommend using Blender and having Claude modify it to work after reading the [CLAUDE.md](CLAUDE.md).) There is a top row of the basic parameters the OEM radio had, and then in the settings there are many extras you can enable. The settings are also where the feature programming and OEM settings live.

Extra and optional readouts:
- Intake air temp
- Transmission temp
- Fuel rate
- Oil pressure
- Accelerator pedal
- Coolant temp
- Speed
- Gear - The car reports gear based on speed and RPM (no gear sensor other than reverse). So it doesn't know the difference between clutch and neutral.
- RPM
- G-meter (lateral g from the stability control module, the same reading the CTS-V's cluster shows; fore-aft g calculated from the change in speed)
- 0-60 and 1/4 mile timers (My own additions for fun)

## What you need

- **An Android head unit** running Android 8 or later with a USB port that can host devices. It was
  developed on a [Toeeklsa unit](https://www.amazon.com/dp/B0DHRNF222) (Unisoc UIS8581A, Android 10).
- [**An Arduino Nano R4 ABX00142**](https://store-usa.arduino.cc/products/nano-r4)  
- **Solderable breadboard** - I used the small one from [this pack](https://www.amazon.com/dp/B07ZYPCXZ3?th=1)
- **Electronic components** - A handful of components listed in the wiring diagrams.
- Optional **3D printed enclosure** - Here is a ready to print one that fits the Nano and the board above: [`hardware/`](hardware/usb-enclosure-print.stl)

## Getting started

1. **Build the circuit board** from one of the wiring diagrams: the
   [full board](hardware/PNGs/Hardware-Setup-And-Wiring.png) ([PDF](hardware/Hardware-Setup-And-Wiring.pdf)), or the
   [read-only board](hardware/PNGs/Read-Only_Hardware-Setup-And-Wiring.png) ([PDF](hardware/Read-Only_Hardware-Setup-And-Wiring.pdf)).
   Their circuit schematics: the [full board](hardware/PNGs/Board-Schematic.png) ([PDF](hardware/Board-Schematic.pdf))
   and the [read-only board](hardware/PNGs/Read-Only_Board-Schematic.png) ([PDF](hardware/Read-Only_Board-Schematic.pdf)).

   I recommend putting the 3 wires from the car on a connector. I keep the housing behind the HVAC
   controls which do not need tools to remove. If anything acted up or malfunctioned, it's easy to just
   disconnect it.
2. **Flash the firmware.** Open `firmware/arduino/class2_board_no_gps/class2_board_no_gps.ino` in the
   Arduino IDE, pick the Arduino Nano R4 board and upload. If an upload ever stops with "Lost device
   after RESET?", press the board's reset button twice quickly (its LED starts fading in and out) and
   upload again.

   Note: the no-GPS sketch is recommended. The app doesn't use the car's GPS position, and with this
   sketch the position (sent by OnStar) never leaves the board. The `class2_board_with_gps` sketch is otherwise
   identical and passes the GPS frames through, if you want to use them for something yourself.
3. **Install the app.** Download the APK from the
   [latest release](https://github.com/banks4004/Cadillac-CTS-DIC/releases/latest) and install it on the
   head unit (USB stick or browser download; allow installing from unknown sources).
4. **Allow the banners.** Open the app, go to Settings → Debug and tap the red line to allow
   "display over other apps".
5. **Plug the board into the head unit.** The first time, Android asks whether to open the app for this
   USB device: tick "always" (or "use by default") and allow it. After that the app starts on its own at
   every power-up.

## Safety

Out of the box the app only **listens** to the car. It sends nothing until you switch on **Settings →
This Car → Send to the car**. With it on, the app sends only messages already seen on the car's bus (from the factory
radio or between the car's own modules): reads, the car's own settings, amplifier commands, the units and
the oil life reset. It first checks that the board
transmits cleanly, and it grays out anything that needs a module your car doesn't have.

The switch only matters with the [full board](hardware/PNGs/Hardware-Setup-And-Wiring.png), the one wired to transmit. The
[read-only board](hardware/PNGs/Read-Only_Hardware-Setup-And-Wiring.png) has nothing to drive the bus with, so it can't send to the car
whatever the switch says: leave it off. If it's switched on anyway, the transmit check fails and the app
reports the board as read only.

Again, this is a hobby project that talks to your car's data bus. Use it at your own risk.

## Privacy

The car broadcasts its GPS position (from OnStar) and its VIN on the bus. The app never records, shows
or shares the position. It uses the VIN to work out which car it's in and shows it on the This Car page,
but never writes it to its logs or shares it over the network.

Additionally, if you choose the no GPS firmware, your GPS signal never reaches the head unit through the board.

## Building it yourself

- **The app** is plain Java built straight from the Android SDK, with no Gradle: `python app/build.py`.
  See [app/README.md](app/README.md) for the details, the emulator setup and how it works inside.
- **The firmware** builds with PlatformIO (`pio run -e nano_r4_no_gps` in `firmware/`) or the Arduino IDE.
- **What the bus's bytes mean** is in one table, [`app/class2.json`](app/class2.json); the Class 2
  tables below are taken from it.

| Folder | What's in it |
|---|---|
| [`app/`](app/) | The Android app, and `class2.json`, the Class 2 message table |
| [`firmware/`](firmware/) | The interface board's firmware (Arduino Nano R4) |
| [`hardware/`](hardware/) | Wiring diagrams, circuit schematics and the enclosure |
| [`cars/`](cars/) | The 3D car |

## Risks of communicating on the Class 2 bus

Everything on the car's Class 2 bus shares one wire, so a board that transmits badly can disrupt the car. A stuck transmitter that holds the line can silence every module and even block the theft-deterrent check at start-up, flooding the bus can crowd out real messages, and a wrong message can change settings or set trouble codes. The read-only board leaves out the transmit stage entirely, so it physically can't send anything: it only listens, and it can never affect the car. If you build the full board, several safety nets stand between a mistake and the bus:

- A capacitor in series with the transmit pin: it passes the short pulses of a real message but blocks a steady signal, so an output stuck on can't hold the line.
- The firmware's watchdog: it resets the board if the program hangs.
- A transmit switch the board keeps off unless told otherwise: the app turns transmit on only for a moment, and turns it off again after each send.
- A test at start-up: before sending anything else, the app sends one harmless read and checks both that the board heard its own message come back cleanly and that the car answered.
- Sending to the car is off by default: you turn it on yourself. Even then, the app only ever sends messages captured from the car's own factory radio or modules, never invented ones.

The engine doesn't run over Class 2: its computer controls it from its own sensors, and per GM's service manual, losing the bus while driving won't stall it. The one exception is starting, because the anti-theft check that lets the engine start travels over Class 2.

## Class 2 messages

What the app reads from the bus and what it sends, taken from [`app/class2.json`](app/class2.json). Bytes are in hex, header first; `??` is any byte, and lowercase letters are data (`xx` one byte, `hh ll` a 16-bit number). These were worked out on my 2006 CTS-V (6-speed manual), but may be helpful for others working with the GM Class 2 bus.

### What the app reads

| Bytes | What it is |
|---|---|
| `68 33 28 ss` | Brake pedal: A2 pressed, 22 released. |
| `?? DB 42 ii` (ii = 08, 88) | Reverse: RIM item 8, bit 7 on. |
| `?? DB 40 ii` (ii = 01, 81) | Headlamps (low beams): DIM item 1, bit 7 on. |
| `AA DB 40 ii` (ii = 06, 86) | High beams and flash-to-pass: DIM item 6, bit 7 on. |
| `?? DB 40 ii` (ii = 09, 89) | Fog lamps: DIM item 9, bit 7 on. |
| `?? DB 40 ii` (ii = 04, 84) | Exterior (parking) lamps: DIM item 4, bit 7 on. |
| `48 DF 40 ii [dd]` (ii = 11, 91) | Dash backlight at night, which follows the parking lamps (bit 7), and the dimmer's level when sent. |
| `A8 83 60 07 hh ll` | Instant fuel economy, as the cluster shows it. |
| `C8 73 40 08 hh ll` | Battery voltage. |
| `A8 83 60 20 hh ll` | Fuel level as the cluster keeps it (answer to C9 82 F1 20). |
| `C8 4B 10 14 xx` | Engine oil life left. |
| `?? F3 99 10 xx` | Outside temperature as the DIC and radio show it (the HVAC module's filtered value), sent at key-on. |
| `88 B3 99 20 xx` | The raw outside air sensor. |
| `28 FF 40 06 pm` | Power mode, to every module. |
| `68 85 28 03 xx` | Sideways g, + turning right. |
| `88 25 28 09 aa bb cc dd` | The four wheel speeds, about 1.7 a second. |
| `88 29 10 02 hh ll` | Vehicle speed, about 10 a second while it changes, down to about 1 mph. |
| `88 7B 10 06 hh ll` | The ECM's distance counter: 16 bits, wraps, 4000 counts a mile. |
| `88 3B 10 03 gg` | The gear the ECM works out from rpm and speed. |
| `A8 0B 10 20 xx` | Intake air temperature; reads warm near a hot engine until air flows. |
| `C8 3B 10 10 xx` | Transmission temperature, as on the cluster; sent only now and then. |
| `A8 83 10 12 xx` | Fuel level, the FUEL readout. |
| `88 1B 10 10 hh ll` | Engine rpm, sent on change (about every 30 rpm), up to about 3 a second. |
| `68 49 10 10 xx` | Coolant temperature, sent on change. |
| `A9 EA 60 48` | The cluster asking for the units after the app changes them (Settings). |
| `88 4B 10 11 xx` | Oil pressure, as on the gauge. |
| `68 13 10 11 xx` | Accelerator pedal, 00 released to FE floored; 10 a second while it moves. |
| `88 CF A4 07 dd` | The current driver, 1 or 2, as picked by the fob or the memory buttons. |
| `88 83 10 0A hh ll` | A fuel-used counter: 16 bits, wraps, every 0.5 s. |
| `08 FF mm 03` | Each module's heartbeat, about every 2 s with the key on. |
| `8A 94 80 cc` | The radio's setting for the amp: item cc, then its bytes (see the amp items in class2.json). |
| `ee 95 81 cc` (ee = AA, 8A) | The amp echoing a setting it took, same item and bytes, 5-20 ms later. |
| `ff EA mm ss id` (ff = 0A, 2A, 4A, 6A, 8A, AA, CA, EA) | A DIC warning from module mm: A0 on, 20 off, then the warning's id (see the warning codes below). |
| `8A C7 dd ss` (dd = A0-A3) | A door: dd is its module (A0 driver, A1 passenger, A2 rear left, A3 rear right), bit 7 of ss is ajar. |
| `AA C7 42 ss` | Trunk: A1 open, 21 closed (bit 7). |
| `?? fn mm ii` (fn = CF, 97, DB, C9, C5, CB, C3; mm = A4, 81, 40, A6, 42, A1) | A module answering a read of one of the driver's settings, or echoing a write: function fn, module mm, item ii (bit 7 is a state), then data. |
| `?? E9 97 ii` (ii = 18-1A, 1C-1E, 98-9A, 9C-9E) | Part of the GPS fix: 18 latitude, 19 longitude, and the rest of the fix (not 1B, the date and time). |
| `?? E9 97 ii` (ii = 1B, 9B) | GPS date and time, UTC, BCD: 1B, then year from 1980, month, day, hour, minute, second. |
| `A8 FB 40 nn aa bb cc dd` (nn = 02-05) | The VIN's last 16 characters, 4 ASCII characters (aa-dd) per frame: nn 02 has characters 2-5, 03 6-9, 04 10-13, 05 14-17. |
| `88 2B 60 ss` | The TRAC OFF button: A0 pressed, 20 not pressed (repeats for a few seconds after a press). |
| `88 2B 28 ss` | Traction control: 07 on, 87 off. |
| `AA C7 A4 81 34` | The trunk release button pressed. |
| `8A C5 A4 ss 22` | The door lock switch: A0 lock, A1 unlock pressed. |
| `6A C4 42 ss` | Lock state: 8A locked, 8B unlocked. |
| `28 C7 86 A0 ss` | Key fob button: 12 lock, 11 unlock, 13 trunk release. |
| `88 15 99 10 ss` | The A/C button: 00 A/C on, 01 A/C off. |
| `68 F9 40 05 hh mm` | The car's clock, 12-hour, BCD. |
| `AA EB 89` | XM channel text in ASCII. |

### What the app sends

| Bytes | What it does |
|---|---|
| `49 FE F1 06` | Ask for the power mode. |
| `C9 72 F1 08` | Ask for battery voltage (at key-on). |
| `E9 4A F1 14` | Ask for oil life (at key-on). |
| `89 CE F1 07` | Ask for the current driver (at app start). |
| `A9 DE F1 11` | Ask for the backlight / night state (at app start). |
| `A9 DA F1 01` | Ask for DIM item 1, headlamps; answered on DB (at app start). |
| `A9 DA F1 04` | Ask for DIM item 4, parking lamps (at app start). |
| `A9 DA F1 09` | Ask for DIM item 9, fog lamps (at app start). |
| `89 F2 F1 10` | Ask for outside temp display (at app start). |
| `88 EB 80 uu` | The display units: 88 metric, 08 English. |
| `88 EB 80 09 ll` | The display language, sent after the units. |
| `C8 4A 80 94 FF` | Reset engine oil life, as the factory radio sends it (Settings). |
| `68 96 80 91 50 01` | One confirmation beep, played by the amp. |
| `8A 94 80 16 80 vv` | Volume level 0-28. |
| `8A 94 80 16 A0 vv` | Navigation voice volume, the same scale as volume. |
| `8A 94 80 18 80 bb` | Balance, -15 left to +15 right. |
| `8A 94 80 17 80 ff` | Fade, -15 front to +15 rear. |
| `8A 94 80 19 80 kk bb mm tt` | Bass, mid and treble, -6 to +6, always sent together. |
| `8A 94 80 A4 80 dd FF` | Sound field (DSP) other than Normal. |
| `8A 94 80 24 80 00 FF` | Sound field Normal (DSP off). |
| `8A 94 80 A1 80 01 FF` | Auto volume on. |
| `8A 94 80 21 80 01 FF` | Auto volume off. |
| `8A 94 80 93 80 00` | Mute, as the radio sends it around a source change or at power off. |
| `8A 94 80 93 80 00 00` | Mute when the volume is turned down to 0 (one byte longer). |
| `8A 94 80 13 80 00` | Unmute. |

### DIC warning codes

The `id` byte of a warning message (`ff EA mm ss id`).

| Code | Warning |
|---|---|
| `82` | CHANGE ENGINE OIL |
| `83` | OIL PRESSURE LOW - STOP ENGINE |
| `84` | CHECK OIL LEVEL |
| `85` | ENGINE OVERHEATED - STOP ENGINE |
| `8D` | VEHICLE OVERSPEED |
| `8E` | BATTERY NOT CHARGING |
| `8F` | SERVICE VEHICLE SOON |
| `9A` | TRACTION ENGAGED |
| `9B` | TRACTION CONTROL OFF |
| `9C` | CHECK COOLANT LEVEL |
| `9D` | COOLANT HOT - IDLE ENGINE |
| `9F` | FUEL LEVEL LOW |
| `A0` | BATTERY VOLTAGE LOW |
| `A1` | CHECK WASHER FLUID |
| `AA` | CHANGE TRANS FLUID |
| `B3` | BATTERY SAVER ACTIVE |
| `B4` | ENGINE HOT - A/C OFF |
| `B7` | ENGINE POWER REDUCED |
| `B8` | SERVICE STABILITY SYS |
| `B9` | SERVICE AC SYSTEM |
| `BA` | SERVICE ELECTRICAL SYS |
| `BD` | SERVICE FUEL SYSTEM |
| `BE` | SERVICE IDLE CONTROL |
| `C2` | STABILITY SYS ENGAGED |
| `C3` | TOP SPEED FUEL CUT OFF |
| `C6` | STARTING DISABLED - REMOVE KEY |
| `C7` | SERVICE THEFT SYSTEM |
| `C9` | SERVICE STEERING SYS |
| `CB` | TRANS HOT - IDLE ENGINE |
| `CC` | CHECK GAS CAP |
| `CE` | HEADLAMPS SUGGESTED |
| `D2` | THEFT ATTEMPTED |
| `D4` | STABILITY SYS READY |
| `D6` | SERVICE TRANSMISSION |
| `D7` | SERVICE ELECTRICAL SYS |
| `E1` | TURN SIGNAL ON |
| `E3` | BATTERY VOLTAGE HIGH |
| `E7` | STARTING DISABLED - THROTTLE |
| `E8` | COMPETITIVE DRIVING MODE |
| `ED` | STABILITY SYS OFF |

## Credits

The 3D car is ["Cadillac CTS (2003)"](https://sketchfab.com/3d-models/cadillac-cts-2003-b2513829cdf4410daf821ade477e657c)
by [3DDomino](https://sketchfab.com/3DDomino), licensed under
[CC BY 4.0](http://creativecommons.org/licenses/by/4.0/) and modified for this app (see
[`cars/cts2003/CREDITS.txt`](cars/cts2003/CREDITS.txt)). The app shows the credit in Settings → About.

## Trademarks

Cadillac and CTS are trademarks of General Motors. This project is not affiliated with or endorsed by
General Motors. The Cadillac crest has been removed from the 3D model.

## License

The code, firmware and hardware files are under the [MIT License](LICENSE). The 3D car in `cars/cts2003/`
is not: it's "Cadillac CTS (2003)" by 3DDomino under CC BY 4.0, as described in [Credits](#credits).
