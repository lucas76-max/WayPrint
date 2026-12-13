# WayPrint

**An Android client for WalkPrint thermal printers.**

WayPrint prints images and photos from your phone without the official app.
It talks to the printer over Bluetooth Classic SPP, using the same raster
commands as WalkPrint (YHK) firmware.

The interface is built with **Material 3 Expressive** and **Material You**.
On Android 12 and later the colours come from your wallpaper.

## Features

- **Printer discovery**: lists paired devices and scans for nearby printers.
- **One-tap connection**: opens the serial port and reads the printer status.
- **Image picker**: choose any picture with the Android photo picker.
- **1-bit preview**: shows exactly the dots that will be printed.
- **Paper widths**: 58 mm (384 dots), 80 mm (576 dots) and A4 (1664 dots).
- **Print density**: 0 to 30, with a default of 15.
- **Several copies** in one job.
- **No network access**: the app only uses Bluetooth.

## Screens

The home screen has three parts:

1. **Printer**: connection state, the device list, and a search button.
2. **Image**: the dithered preview, the file name, and the paper width.
3. **Print**: a summary of the density and copies, then the print button.

Print settings open in a bottom sheet from the top bar or the "Adjust" button.

## Build

Requirements:

- Android Studio with Android SDK 37
- JDK 17 or newer

From a terminal:

```bash
./gradlew assembleDebug
```

The APK is written to `app/build/outputs/apk/debug/app-debug.apk`.
Install it with:

```bash
adb install app/build/outputs/apk/debug/app-debug.apk
```

Or open the project in Android Studio and press Run.

## Use

1. Turn the printer on and put it in pairing mode.
2. Open WayPrint and tap **Search for printer**.
3. Allow the Bluetooth permissions. On Android 11 and older, allow location
   too: Android needs it for Bluetooth scanning.
4. Tap your printer in the list. The first connection may ask for the PIN
   `0000`.
5. Choose an image.
6. Pick the paper width, the density and the copies.
7. Tap **Print**.

The app remembers the last printer and connects to it at the next start.

## How it works

| Step | Bytes |
| --- | --- |
| Density | `1D 49 F0 <0..30>` |
| Init | `1B 40` |
| Raster header | `1D 76 30 00 <xL xH> <yL yH>` |
| Raster data | 1 bit per dot, MSB first, black = 1 |
| Feed | `0A 0A 0A 0A` |

Grayscale uses `(R*38 + G*75 + B*15) >> 7`. The dithering is Floyd–Steinberg,
applied column by column like the official app. Data is sent in blocks of
500 bytes over RFCOMM, service UUID `00001101-0000-1000-8000-00805F9B34FB`.

Status query: `1E 47 03`. Serial number: `1D 67 39`.

## Project layout

```
app/src/main/java/dev/wayprint/client/
  MainActivity.kt
  PrintViewModel.kt              Bluetooth, image, state
  print/PrinterProtocol.kt       dithering and raster encoding
  print/PrinterConnection.kt     RFCOMM socket
  ui/HomeScreen.kt               Compose UI
  ui/theme/Theme.kt              Material 3 Expressive + Material You
```

## Limits

- Bluetooth Classic (SPP) only. The official app also contains BLE code, but
  these printers expose the serial profile.
- Documents and A4 PDFs are out of scope. This client prints images.
- The A4 setting uses the full 1664-dot width of the print head.

## Disclaimer

WayPrint is an independent project. It is not affiliated with WalkPrint or
YHK. Use it with a printer that you own.
