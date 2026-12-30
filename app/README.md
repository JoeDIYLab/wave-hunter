# Wave Hunter for Android

Connects to the scanner board over a USB-OTG cable, runs Wi-Fi and Bluetooth LE
scans, and lists what it finds. Needs Android 8 or newer. The only thing it
talks to is the USB cable: it has no internet access and asks for no location
permission.

## Install the app

1. Open the [**Releases** page](https://github.com/JoeDIYLab/wave-hunter/releases/latest)
   and download the `wave-hunter-*.apk` asset from the newest release.
2. Copy it to the phone and open it. Android asks to allow installs from that
   source — allow it and tap **Install**. If Play Protect warns about an unknown
   app, choose to install anyway.
3. Plug in a board that runs the [scanner firmware](../firmware/README.md).
4. Allow USB access when Android asks. The status row at the top turns green.

Release APKs are signed with the project's own key, so a later release installs
straight over an earlier one. Install the signed release, not a build from source
or a local preview APK: those use a different key and Android won't update over them.

If the phone never notices the board, check that the adapter is a real **OTG**
adapter, that the cable carries data, and that the board's **USB** port is used.
Some phones have an OTG switch in Settings.

## What changed?

Save a scan, then run another, and the app flags what is **New** or **Gone**
against the saved one. Good for watching your lab: save a baseline, then power a
board on or off and see it flagged. Under **Options** you save, resave and
clear the saved scan, and Wi-Fi and Bluetooth each keep their own.

Tap **Changes only** there to hide everything that stayed the same and see
just two lists: **New since the saved scan** and **Gone since the saved scan**.
Handy in a crowded Bluetooth area, where a gone device is easy to miss among the
new ones.

## Copycat alert

When the same Wi-Fi name shows up from more than one radio (more than one BSSID),
the app tags those rows **Copycat** and shows a heads-up banner above the list.
This is normal for a mesh network or a range extender, but it is also what a
lookalike network looks like, so it is worth a glance. Every address is listed,
so you can see which radios are claiming the name. The heads-up starts as a small
**⚠ N copycats** pill so it doesn't crowd the list; tap it to read the full note.
In a busy area with a lot of copycats, tap **Copycats only** beside it to collapse
the list to just the tagged rows; tap it again to see everything.

## A roomy list

In a busy place (90-plus networks) the list is what matters, so the screen keeps
the controls out of the way: a one-line board status at the top, then the list.
**Search** in the top bar slides in a filter box; **Options** slides up a panel
with the channel picker, the compare ("What changed?") controls and CSV export.
Scanning starts and stops from the button at the bottom.

## Channel selection (Wi-Fi)

The **Wi-Fi channel** picker (under **Options**) lets you pin the scan to one channel
instead of sweeping them all. Scanning a single channel is faster, so the list
refreshes more often, and it is handy when you know which channel you care about.
Pick **All channels** to go back to a full sweep. Channels 1-13 are 2.4 GHz. The
5 GHz channels only appear when a dual-band board (the ESP32-C5) is connected; on
a 2.4 GHz board (the S3) they are left out, with a note saying so. Set the channel
before you start the scan. (In some regions, including China, many 5 GHz channels
are restricted and simply come back empty — that is normal, not a fault.)

## Export to CSV

The **Export** button under **Options** writes the current Wi-Fi or Bluetooth list
(whichever tab you are on) to a CSV file and opens the share sheet, so you can
send it to yourself, drop it in a notes app, or open it in a spreadsheet. The
Wi-Fi file has SSID, BSSID, band, channel, RSSI and security; the Bluetooth file
has name, address, type, RSSI and any iBeacon UUID.

## What to test

LabAP, LabBeacon and the lab boards below come from the
[Marauder test lab](https://github.com/JoeDIYLab/marauder-test-lab).

| Do this | You should see |
|---|---|
| Plug in the board | Green dot, chip and firmware version |
| Start Wi-Fi scan | Networks, strongest first, refreshing |
| Stop | The list stays, updates stop |
| Start Bluetooth scan | Devices nearby. Tap `LabBeacon` for its iBeacon details |
| Save a scan, then power a board off | That board is flagged **Gone** on the next scan |
| Power a new board on | It is flagged **New** |
| Run two boards with the same SSID | Both rows tagged **Copycat** + a banner (see below) |
| Tap **Copycats only** in the banner | The list collapses to just the copycat rows |
| Pick a channel, then All channels | Only that channel's APs, then all of them again |
| Tap **Export** with results on screen | A CSV opens in the share sheet |
| Pull the cable during a scan | "No board connected", and the list stays |
| Leave the app during a scan | The scan has stopped when you return |

### Testing the copycat alert

You need two boards advertising the **same** Wi-Fi name from different radios:

1. Flash one board with the lab's `lab_ap_beacon` sketch (its SoftAP is **LabAP**).
2. Flash a second board the same way, so it is a second **LabAP** on a different
   BSSID. (If you like, change its SoftAP channel in the sketch so the two sit on
   different channels; the alert does not require that, only a different BSSID.)
3. Power both on, start a Wi-Fi scan. Two `LabAP` rows appear, each tagged
   **Copycat**, with the heads-up banner above the list.
4. Power one off and rescan: with only one `LabAP` left, the tag and banner go away.

### Testing channel selection

`lab_ap_beacon` puts **LabAP** on **channel 6**.

1. Start a scan with **All channels** — LabAP appears.
2. Set the picker to **Channel 6** and start again — LabAP still appears (faster refresh).
3. Set it to another channel, say **Channel 1**, and start again — LabAP is gone.
4. Back to **All channels** — LabAP returns.

## Build it yourself

Open this folder in Android Studio and press **Run**, or:

```
./gradlew :app:testDebugUnitTest :app:assemblePreview
```

The preview APK is signed with a throwaway key, so never publish it. To make a
public release, follow [SIGNING.md](SIGNING.md).
