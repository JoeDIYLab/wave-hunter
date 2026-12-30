# Wave Hunter

Our own Android app for ESP32 security work, by Joe's DIY Lab. The phone
connects to a spare ESP32 board over a USB cable.

- `firmware/`: runs on the ESP32. Works on an ESP32-S3. The ESP32-C5 is built but not yet tested.
- `app/`: the Android app. Tested on a real phone with an ESP32-S3. Scans Wi-Fi and Bluetooth LE, compares scans ("What changed?"), flags copycat networks (with a "Copycats only" filter), lets you pin the Wi-Fi scan to one channel, and exports results to CSV.

Download the signed app from the
[**Releases** page](https://github.com/JoeDIYLab/wave-hunter/releases/latest).
Start with the [firmware](firmware/README.md), then the [app](app/README.md).

## Why an external ESP32, instead of a phone-only app?

For a quick "what's around me right now?" check, a phone app that uses Android's
own Wi-Fi is simpler and needs no extra hardware. Wave Hunter takes the other
road: a small ESP32 board does the scanning and the phone just drives it and
shows the results. That costs a cheap board and a USB-OTG cable, and it buys a
few things a phone-only app can't do:

- **No Android scan throttling.** Since Android 9, apps are limited to a handful
  of Wi-Fi scans every two minutes. The ESP32 scans continuously, so the list
  keeps refreshing in real time.
- **A separate, placeable radio.** The board scans even while your phone's own
  Wi-Fi stays connected to the internet. Put it on a USB extension, add an
  external antenna, mount it where the signal is, or leave it running on its own.
- **Firmware you control.** The board runs our code, so we can add things
  Android's Wi-Fi API won't expose — channel selection is already in, and more
  can follow — rather than being limited to what the phone OS hands us.
- **Hardware you can grow.** A better antenna, a battery, a GPS module, or the
  dual-band ESP32-C5 for 5 GHz: the board is open and extendable in ways a phone
  isn't.
- **Open and DIY.** The firmware and the app are both yours to read, change, and
  build on. That's the whole point of the project.

Wave Hunter stays a passive, listen-only scanner: it lists the Wi-Fi networks and
Bluetooth LE devices that are advertising around you. It does not capture raw
traffic or track individual client devices.

## License

MIT — see [LICENSE](LICENSE). Use it, change it, build on it.
