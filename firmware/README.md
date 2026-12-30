# Scanner firmware

Scans for Wi-Fi networks and Bluetooth LE devices and reports them over USB.
One sketch works on both boards.

| | ESP32-S3 | ESP32-C5 |
|---|---|---|
| Wi-Fi | 2.4 GHz | 2.4 GHz and 5 GHz |
| Bluetooth | LE only | LE only |
| Time for one Wi-Fi pass | about 2 seconds | longer, because 5 GHz adds more channels |

An S3 can't see 5 GHz networks at all. Neither board sees classic Bluetooth
devices, such as many older headphones and speakers.

## Flash it with Arduino IDE

1. Use the **esp32 by Espressif Systems** board package, version 3.3.12. No
   extra libraries are needed.
2. Open `scanner/scanner.ino`. Keep `protocol.h` in the same folder.
3. Plug into the board's own USB port. On boards with two ports it is often
   marked **USB**, not UART or COM.
4. In the **Tools** menu, set:

   | Setting | Value |
   |---|---|
   | Board | **ESP32S3 Dev Module** or **ESP32C5 Dev Module** |
   | USB CDC On Boot | **Enabled** |
   | Partition Scheme | **Huge APP (3MB No OTA/1MB SPIFFS)** |

5. Select the port and click **Upload**.

The C5 build does not fit the default partition scheme, so don't skip that
setting.

## Or flash the ready-made file

```
pip install esptool
esptool --chip esp32s3 write-flash 0x0 prebuilt/scanner-esp32s3.bin
esptool --chip esp32c5 write-flash 0x0 prebuilt/scanner-esp32c5.bin
```

If the board isn't found, hold **BOOT**, tap **RESET**, release **BOOT** and try
again. Press **RESET** after flashing.

## Test it

Open the Serial Monitor at **115200** with the line ending set to **New Line**.
For the best test, have the `lab_ap_beacon` board from the test lab running.

| Type | You should see |
|---|---|
| `hello` | One line with the version, the chip and `"can":["wifi_scan","wifi_channel","ble_scan"]` |
| `wifi_scan` | A line per network, including `LabAP` on channel 6, repeating |
| `{"cmd":"wifi_scan","channel":6}` | Only channel 6, so `LabAP` shows; use another channel and it won't |
| `{"cmd":"wifi_scan","channel":149}` on an S3 | An `error` saying that channel is 5 GHz and needs a C5 |
| `ble_scan` | A line per device, including `LabBeacon` with iBeacon 1 and 1 |
| `stop` | `"type":"stopped"`, and the list stops |

A scan also stops by itself after 60 seconds without a command.

## Messages

Every message is one line of JSON. The app should ignore any line that doesn't
start with `{`, such as the board's own startup text.

Commands: `{"cmd":"hello"}`, and the same for `wifi_scan`, `ble_scan`, `stop`
and `ping`. During a scan the app sends `ping` every few seconds, so the board
knows it is still there.

`wifi_scan` takes an optional `"channel"` field, e.g.
`{"cmd":"wifi_scan","channel":6}`. The board then scans only that channel, which
is faster; `0` or a missing field means every channel. The `started` reply echoes
the channel it is using. Asking a 2.4 GHz board (the S3) for a 5 GHz channel
(above 14) returns an `error` instead of starting; only the C5 can scan those.

| `type` | Meaning | Other fields |
|---|---|---|
| `hello` | About the board. Also sent at startup | `name`, `fw`, `protocol`, `chip`, `wifi_bands`, `can` |
| `started` | A scan began | `scan` (`wifi` or `ble`); for Wi-Fi also `channel` (`0` = all) |
| `wifi` | One network | `ssid` (empty if hidden), `bssid`, `band`, `ch`, `rssi`, `sec` |
| `ble` | One device | `name` (may be empty), `addr`, `addr_type`, `rssi`, and `ibeacon` with `uuid`, `major`, `minor` |
| `round` | One full pass is done and the next begins | `scan`, `count` |
| `stopped` | The scan ended | `reason` (`command`, `idle` or `error`) |
| `pong` | Answer to `ping` | |
| `error` | Something was wrong | `msg` |

## What it sends over the air

Wi-Fi scanning only listens. Bluetooth scanning sends the normal scan request
that asks nearby devices for their names. It never connects to anything, and
there are no attacks in this version.
