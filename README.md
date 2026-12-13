# WayPrint

**An Android client for WalkPrint thermal printers.**

WayPrint prints images, PDF documents and formatted text from your phone
without the official app. It speaks Bluetooth Classic SPP (with a Bluetooth LE
fallback) and sends the same raster commands as WalkPrint (YHK) firmware.

The interface uses **Material 3 Expressive** and **Material You**: on Android 12
and later, the colours come from your wallpaper. English and French are
included.

## Features

- **Printer discovery**: paired devices and nearby Bluetooth printers.
- **Connection**: serial port, status query, and a BLE fallback if SPP fails.
- **Images**: photo picker, 1-bit preview, and adjustments: rotation,
  brightness, contrast, colour inversion and a fixed threshold.
- **PDF documents**: every page is rendered and printed in order, with page
  progress on screen.
- **Text**: bold, italic, left/center/right alignment, three font families
  and a size slider.
- **AI (optional)**: rephrase text with any OpenAI-compatible chat endpoint.
  The base URL, model and key are set by the user on the phone.
- **Paper widths**: 58 mm (384 dots), 80 mm (576 dots) and A4 (1664 dots).
- **Presets**: density and copies are saved for each paper width.
- **History**: the last 12 prints, with one-tap reprint.
- **Printer status**: battery estimate, paper, temperature, serial number and
  clear error names (cover open, too hot, no paper).
- **Test page**: checks the link, density and paper feed.
- **Share sheet**: send an image or a PDF from any app to WayPrint.
- **In-app updates**: a banner at the bottom offers each new GitHub release,
  downloads the APK in the app and opens the system installer.

## Linux desktop app

The `desktop/` folder is a Linux client built with Compose Multiplatform. It
uses the same raster protocol, paper widths, image adjustments and text
options as the Android app. It has no update banner, no AI helper and no
print history.

### Requirements

- Linux with BlueZ (`bluetoothctl`)
- JDK 21

### Run

```bash
cd desktop
gradle run
```

### Build a Linux package

```bash
cd desktop
gradle createDistributable
gradle packageDeb
```

`createDistributable` writes an application image to
`desktop/build/compose/binaries/main/app/wayprint`. `packageDeb` writes a
`.deb` to `desktop/build/compose/binaries/main/deb`.

The desktop app pairs the printer with `bluetoothctl` and opens an RFCOMM
socket directly through `libc`, so it needs no root access and no `rfcomm`
device.

Headless protocol check:

```bash
cd desktop
gradle run --args="--selftest"
```

## Install

Download the APK from [Releases](https://github.com/lucas76-max/WayPrint/releases)
or build it yourself.

## Use

1. Turn the printer on and put it in pairing mode.
2. Tap **Search for printer** and allow the Bluetooth permissions.
3. Tap your printer. The first connection may ask for PIN `0000`.
4. Open an image or a PDF, or write text.
5. Choose the paper width, density and copies.
6. Tap **Print**. Use **Print test page** to check the printer first.

The app remembers the last printer and reconnects at the next start.

### Text and AI

The **Text** button opens an editor. Pick bold, italic, alignment, font and
size, then print. Long text continues on the paper as one tall page.

To use AI, open **Settings → AI** and fill in:

- **Base URL**, for example `https://api.openai.com/v1`
- **API key**
- **Model**, for example `gpt-4o-mini`

The key is stored in the app's private preferences and is sent only to the
endpoint you choose.

### Updates

At start, WayPrint reads the latest release from GitHub. If the version is
newer, a banner appears at the bottom. **Download** fetches the APK, then
**Install** opens the installer. Android asks you to allow installs from
WayPrint the first time.

The APK must be signed with the same key as the installed app. Keep your
keystore safe.

## Build

Requirements:

- Android Studio with Android SDK 37.2
- JDK 17 or newer

```bash
./gradlew assembleDebug
```

The APK is written to `app/build/outputs/apk/debug/app-debug.apk`.

## Release signing

Create a keystore once:

```bash
keytool -genkeypair -keystore wayprint-release.jks -alias wayprint \
  -keyalg RSA -keysize 2048 -validity 10000
```

Create `keystore.properties` in the project root (it is git-ignored):

```properties
storeFile=../wayprint-release.jks
storePassword=...
keyAlias=wayprint
keyPassword=...
```

Then run:

```bash
./gradlew assembleRelease
```

The signed APK is in `app/build/outputs/apk/release/`.

## Continuous integration

`.github/workflows/android.yml` builds a debug APK on each push and pull
request. On a `v*` tag it builds the release APK and publishes a GitHub
release, which feeds the in-app updater.

For signed CI builds, add these repository secrets:

| Secret | Value |
| --- | --- |
| `KEYSTORE_BASE64` | `base64 -w0 wayprint-release.jks` |
| `STORE_PASSWORD` | keystore password |
| `KEY_ALIAS` | `wayprint` |
| `KEY_PASSWORD` | key password |

Publish a version with:

```bash
git tag v1.1
git push origin v1.1
```

## How it works

| Step | Bytes |
| --- | --- |
| Density | `1D 49 F0 <0..30>` |
| Init | `1B 40` |
| Raster header | `1D 76 30 00 <xL xH> <yL yH>` |
| Raster data | 1 bit per dot, MSB first, black = 1 |
| Feed | `0A 0A 0A 0A` |

Grayscale uses `(R*38 + G*75 + B*15) >> 7`. The default dithering is
Floyd–Steinberg, applied column by column like the official app. Data is sent
in blocks of 500 bytes over RFCOMM, service UUID
`00001101-0000-1000-8000-00805F9B34FB`.

Status query: `1E 47 03`. Paper: `1D 67 53`. Serial number: `1D 67 39`.

## Project layout

```
app/src/main/java/dev/wayprint/client/
  MainActivity.kt                share intents, installer
  PrintViewModel.kt              Bluetooth, printing, updates
  print/PrinterProtocol.kt       dithering, adjustments, raster
  print/PrinterConnection.kt     RFCOMM (SPP)
  print/BlePrinterConnection.kt  Bluetooth LE fallback
  print/PdfDocument.kt           PDF page rendering
  print/TextRenderer.kt          formatted text to bitmap
  print/PrinterStatus.kt         status decoding
  data/HistoryStore.kt           last prints
  data/SettingsStore.kt          presets, AI settings
  net/UpdateChecker.kt           GitHub releases
  net/AiClient.kt                OpenAI-compatible client
  ui/HomeScreen.kt               main screen
  ui/Sheets.kt                   settings, image, history, text
  ui/theme/Theme.kt              Material 3 Expressive, Material You

desktop/src/main/kotlin/dev/wayprint/desktop/
  Main.kt                        entry point, --selftest switch
  Controller.kt                  state, printing, status
  ImageEngine.kt                 dithering, raster, text, PDF
  Bluetooth.kt                   scan, pairing, RFCOMM socket
  Ui.kt                          window layout
  SelfTest.kt                    headless checks
```

## Privacy

- Images, PDFs and text stay on the phone. They are sent only to the printer.
- Network access is used for the GitHub update check and, if you configure it,
  for your AI endpoint.
- The AI key is stored in private app preferences, not in the source code.

## Limits

- Bluetooth Classic is the main transport. The BLE fallback uses the service
  identifiers found in the official app and may not work on every model.
- Documents must be PDF. Office files and web pages are not supported.
- A4 uses the full 1664-dot width of the print head.

## Disclaimer

WayPrint is an independent project. It is not affiliated with WalkPrint or
YHK. Use it with a printer that you own.
