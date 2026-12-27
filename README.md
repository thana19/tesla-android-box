# Tesla Android Box

**English** | [ภาษาไทย](README.th.md)

Turn a spare Android 10 phone into an always-in-the-car "box" whose screen, sound and touch work in the **Tesla web browser**, over the phone's own Wi-Fi hotspot. No adapter, no cable to the screen, and nothing to install in the car.

This is a modified version of [WebMirror](https://github.com/danyk20/WebMirror) 0.3.9 by Daniel Košč (MIT). It adds a big-button launcher, one-tap start, automatic stop, and fixes for Android 10 and MIUI. It is not affiliated with Tesla or with the WebMirror project.

![The launcher shown on a Tesla Model 3 screen](docs/screenshots/car-launcher.jpg)

> [!WARNING]
> **For passengers, or while parked.** The driver must never watch or operate the mirrored screen while driving. This app does not lock video while the car is moving. Follow the traffic laws of your country.

## Contents

- [Features](#features)
- [Requirements](#requirements)
- [Installation](#installation)
- [First-time setup on the phone](#first-time-setup-on-the-phone)
- [First-time setup in the car](#first-time-setup-in-the-car)
- [Everyday use](#everyday-use)
- [Button guide (Thai to English)](#button-guide-thai-to-english)
- [Updating and uninstalling](#updating-and-uninstalling)
- [Troubleshooting](#troubleshooting)
- [Known limits](#known-limits)
- [How it works](#how-it-works)
- [Development](#development)
- [Credits and license](#credits-and-license)

## Features

**Added in this version**

- **Launcher** with six large buttons (Maps, YouTube, Music, LINE, Chrome, All apps) that are easy to hit on the car screen. Five of them can be changed.
- **One-tap start:** turns on the hotspot, then starts mirroring.
- **Automatic stop** after 5 minutes without charging power, or 15 minutes without a car connected.
- **Home and Back buttons** on the car page, so you can leave any app without touching the phone.
- **Quiet phone speaker:** the phone mutes itself while sound plays in the car, and restores the volume when you stop.
- **HTTPS on Android 10**, which the original app could not serve on the test phone. HTTPS is what makes smooth H.264 video possible.
- **Opus sound through a software encoder** for phones that hide Android's own encoder.
- **Smoother video and stable lip sync** on an unsteady Wi-Fi link.

**From WebMirror**

- H.264 video in the browser, with JPEG as a fallback
- Sound in the browser, in sync with the picture
- Touch control from the car screen
- PIN pairing, and a free HTTPS certificate created on the phone

## Requirements

| Item | Details |
|---|---|
| Phone | Android 10 (API 29) or newer, able to share a hotspot. **Only tested on a Redmi 8 with MIUI 12.5.3 (Android 10).** |
| Mobile data | A SIM whose plan allows hotspot use |
| Car | A Tesla with a web browser. **Only tested on a Model 3 Highland.** |
| Power | A USB port or charger in the car |
| Computer | Optional. Needed only to build from source, or for the `adb` commands below. |
| DuckDNS account | Free. Needed for HTTPS, and so for smooth video |

## Installation

### Option A: download the APK

1. On the phone, open the [latest release](https://github.com/thana19/tesla-android-box/releases/latest) and download the `.apk` file.
2. Open the file. Allow installs from your browser or file manager when Android asks, for that app only.
3. Tap **Install**, then continue with [First-time setup on the phone](#first-time-setup-on-the-phone).

You can also install it from a computer with `adb install -r <file>.apk`.

To check that the file is genuine, compare the certificate with this one:

```bash
apksigner verify --print-certs Tesla-Android-Box-<version>.apk
```

```
SHA-256: 9E:18:9B:15:5D:AA:D5:BD:42:E6:1B:9B:B3:74:46:D6:67:35:AC:19:D3:FE:F2:A7:98:79:5C:35:0B:54:7F:05
```

The app is called **WebMirror A10**. It can stay installed next to the original WebMirror, but do not run both at once because they use the same ports.

### Option B: build from source

#### 1. Get the source and the tools

```bash
git clone https://github.com/thana19/tesla-android-box.git
cd tesla-android-box/webmirror-android10
```

Install JDK 17 and the [Android SDK command-line tools](https://developer.android.com/studio#command-line-tools-only). Then point the build at them. The paths below are for Homebrew on a Mac, so change them to match your computer:

```bash
export JAVA_HOME=/opt/homebrew/opt/openjdk@17/libexec/openjdk.jdk/Contents/Home
export ANDROID_HOME=/opt/homebrew/share/android-commandlinetools

sdkmanager "platform-tools" "platforms;android-37.0"
sdkmanager --licenses
```

#### 2. Create a signing key (once)

Android only installs an update over an existing app when both are signed with the same key. **Keep this file and its password safe, and never commit them.**

```bash
keytool -genkeypair -v -keystore ~/tesla-box.keystore -alias teslabox \
  -keyalg RSA -keysize 2048 -validity 10000
```

#### 3. Build

```bash
export SIGNING_KEYSTORE_FILE=~/tesla-box.keystore
export SIGNING_KEY_ALIAS=teslabox
read -rs SIGNING_STORE_PASSWORD && export SIGNING_STORE_PASSWORD   # type the password, then press Enter
export SIGNING_KEY_PASSWORD="$SIGNING_STORE_PASSWORD"

./gradlew assembleGithubRelease
```

The APK is written to `app/build/outputs/apk/github/release/app-github-release.apk`.

#### 4. Install on the phone

1. On the phone, open **Settings > About phone** and tap **MIUI version** (or **Build number**) seven times to unlock Developer options.
2. In **Developer options**, turn on **USB debugging**. On Xiaomi phones also turn on **Install via USB**.
3. Connect the phone by USB, unlock it, and accept the debugging prompt.
4. Keep the phone in your hand and run:

   ```bash
   adb devices     # the phone must be listed as "device"
   adb install -r app/build/outputs/apk/github/release/app-github-release.apk
   ```

5. On Xiaomi phones, tap **Install** on the phone as soon as the prompt appears. If you miss it, MIUI treats that as a refusal (see [Troubleshooting](#troubleshooting)).

An app you build yourself has a different signature, so it cannot update an app installed from the APK above, or the other way round.

## First-time setup on the phone

### 1. Complete the WebMirror checklist

Open **WebMirror A10** and follow the setup checklist on its Home tab.

<img src="docs/screenshots/webmirror-home.png" width="260" alt="WebMirror Home tab with the car address and QR code (image from the original project)">

- Turn on **Allow control from the car**, then turn on the app under **Accessibility settings**. Touch, Home and Back need this.
- Note the **PIN for the car**. You enter it once in the car browser.

### 2. Get a free HTTPS certificate

Without HTTPS the car only gets JPEG pictures at about 15 fps. With HTTPS it gets H.264 video at up to about 30 fps.

1. Sign in at [duckdns.org](https://www.duckdns.org) and add a name, for example `mycar-mirror`.
2. Copy the token shown at the top of the DuckDNS page. Treat it like a password.
3. In the app, open **Settings > Secure connection (HTTPS) > Get a free certificate**.
4. Enter the name and token, accept the Let's Encrypt terms, and tap **Get certificate**. It takes one to two minutes.

Your address is now `https://<your-name>.duckdns.org:8443`. The certificate renews itself. More detail: [HTTPS-CERTIFICATE.md](webmirror-android10/docs/HTTPS-CERTIFICATE.md).

### 3. Set up the hotspot

In the phone's settings, choose a hotspot name and a strong password. Turn off any option that switches the hotspot off when nothing is connected.

### 4. Allow the app to keep running (Xiaomi / MIUI)

In the phone's settings for **WebMirror A10**:

- Turn on **Autostart**.
- Set **Battery saver** to **No restrictions**.

Without these, MIUI can stop the touch service after the app closes.

### 5. Make the launcher the home screen

Open the phone's default home app setting and choose **WebMirror A10**. You can switch back to the original home screen in the same place at any time.

![Choosing WebMirror A10 as the default home app](docs/screenshots/default-home.png)

### 6. Allow the hotspot permission

The first time you press **เริ่ม** (Start), the launcher asks for permission to change system settings, which it needs to turn on the hotspot. Tap **ให้สิทธิ์** (Grant), allow it, and go back.

![The launcher asking for the system settings permission](docs/screenshots/permission.png)

If your phone does not let the app control the hotspot, tap **เปิดหน้า hotspot** (Open hotspot settings), turn it on yourself, and go back. The launcher then continues by itself.

### 7. Optional: skip the screen capture prompt

Android normally asks for permission each time mirroring starts. On a phone used only as the box, you can allow it permanently from the computer:

```bash
adb shell appops set app.webmirror.android10 PROJECT_MEDIA allow
```

This lets the app capture the screen without asking. To undo it:

```bash
adb shell appops set app.webmirror.android10 PROJECT_MEDIA default
```

## First-time setup in the car

1. Place the phone where air can move around it, and connect it to power. The position matters: moving the phone made a large difference to the Wi-Fi speed in our tests.
2. On the phone, press **เริ่ม** (Start).
3. In the car, open **Wi-Fi** and join the phone's hotspot.
4. In that network's options, turn on **Remain connected in Drive**. Otherwise the car drops the connection when you shift out of Park.
5. Open the car browser and go to `https://<your-name>.duckdns.org:8443`. Type both `https://` and `:8443`.
6. Enter the PIN from the phone.
7. Tap **Control off** so that it changes to **Control on**.
8. Tap **Tap for sound** to hear sound through the car speakers.
9. Save the page as a favourite.

## Everyday use

### Start

1. Unlock the phone and connect it to power.
2. Press the large blue **เริ่ม** (Start) button.

   ![Launcher before starting](docs/screenshots/box-ready.png)

3. Wait while the phone checks its permissions, turns on the hotspot and starts mirroring.

   ![Start progress](docs/screenshots/starting.png)

4. When the six large buttons appear, open the saved page in the car browser.

   ![Launcher while running](docs/screenshots/box-running.png)

The top row shows the time, hotspot state, number of connected car screens, charging state and battery temperature.

### Use it from the car screen

| To do this | Do this |
|---|---|
| Open an app | Tap its button on the launcher |
| Go to the launcher | Tap **หน้าหลัก** (Home) under the picture |
| Go back one page | Tap **ย้อนกลับ** (Back) under the picture |
| Rotate the picture | Tap **Rotate** |
| Turn sound on or off | Tap the sound button |
| Type text | Tap a text field, then **Keyboard** if it appears (not yet tested in our car) |

**Leave the phone's screen on.** If you press the side button, the picture in the car goes black, although sound keeps playing.

### Change an app button

Press and hold one of the first five buttons, then pick another app. **ใช้แอปเดิม** restores the default. The sixth button, All apps, cannot be changed.

![Choosing an app for a button](docs/screenshots/pick-app.png)

### Stop

Press **หยุด** (Stop) and confirm. If the launcher turned on the hotspot, it also turns it off.

The box also stops by itself:

- 5 minutes after it loses charging power, or
- 15 minutes after the last car screen disconnects.

The reason is shown under the Start button. If you started without a charger connected, only the 15-minute rule applies.

## Button guide (Thai to English)

The launcher is currently in Thai only. The rest of the app is in English.

| Thai | English |
|---|---|
| เริ่ม | Start |
| หยุด | Stop |
| แผนที่ | Maps |
| เพลง | Music (YouTube Music) |
| แอปทั้งหมด | All apps |
| หน้าหลัก | Home |
| ย้อนกลับ | Back |
| จอรถ | Connected car screens |
| ไฟชาร์จ / ไม่ได้ชาร์จ | Charging / Not charging |
| เปิด / ปิด (after "hotspot") | On / Off |
| ให้สิทธิ์ | Grant permission |
| เปิดหน้า hotspot | Open hotspot settings |
| ลองอีกครั้ง | Try again |
| ยกเลิก | Cancel |
| ใช้แอปเดิม | Use the default app |
| การตั้งค่าเครื่อง | Phone settings |
| ตั้งค่า WebMirror | WebMirror settings |

## Updating and uninstalling

**Update:** press **หยุด** (Stop) and install the new APK over the old one. If you build it yourself, use the same signing key. Then **reload the page in the car browser**. The car can reconnect with the old page still open, and changes to the page only take effect after a reload. Versions after 0.3.9-a10.1 (source only for now) reload the page by themselves.

**Uninstall:** choose your original home app first, then run:

```bash
adb uninstall app.webmirror.android10
```

## Troubleshooting

| Problem | What to try |
|---|---|
| `INSTALL_FAILED_USER_RESTRICTED` on a Xiaomi phone | Turn on **Install via USB** and tap **Install** quickly. If MIUI has blocked the app, open its "installation blocked" notification and turn off the switch next to the app name. |
| `INSTALL_FAILED_UPDATE_INCOMPATIBLE` | The installed copy was signed with a different key. Uninstall it, then install again. This deletes the app's settings and certificate. |
| The car page does not open | Check that the car is on the phone's hotspot and that the address has `https://` and `:8443`. As a test, open `http://169.254.77.1:8080`, which works without a certificate but is less smooth. |
| Video is only about 15 fps | You are probably on the HTTP address. Use the HTTPS address. |
| Video stutters | Move the phone closer to the screen, away from metal and closed compartments. Turn off Bluetooth on the phone if you do not need it. In **Settings > Video & quality**, choose **Smoother**. |
| Lips and sound do not match | Reload the car page, especially after an update. |
| Touch does not work | Check that the car page says **Control on**. If the phone still ignores touches, turn on Autostart, set the battery option to No restrictions, force stop the app, turn its accessibility service off and on, and start again. |
| The connection drops when you shift into Drive | Turn on **Remain connected in Drive** for the hotspot in the car's Wi-Fi settings. |
| Connected to the hotspot, but no internet | Your carrier's hotspot APN may be wrong. On our phone, the main APN needed the type `default,supl,dun`. Note the original value before you change it. |
| No sound in the car | Tap **Tap for sound** and check the car volume. Some apps do not allow their sound to be captured. |
| An app shows a black picture | Protected (DRM) video and secure screens cannot be mirrored. |
| The phone gets hot | Improve the airflow and keep it out of the sun. We measured 39°C after 24 minutes in the car. |

## Known limits

- The whole phone screen is mirrored. It is not a second display.
- While sound plays, the picture runs about 0.6 seconds behind the phone, to keep it in sync with the sound. Taps therefore show their result a little late.
- Short stutters can still happen when the Wi-Fi link is interrupted.
- Two-finger zoom may not work. Our car browser only reported one finger.
- The Tesla USB port is used for power only.

**Measured in a Model 3 Highland with a Redmi 8**

| Connection | Video | Typical rate | Average delay |
|---|---|---|---|
| HTTPS, no sound | H.264 | 29 fps | 73 ms |
| HTTPS, YouTube with sound | H.264 | about 24.5 fps (median) | about 0.6 s |
| HTTP | JPEG | 15 fps | 181 ms |

## How it works

```mermaid
flowchart LR
  A[Android phone<br>launcher and apps] -->|screen and sound| B[WebMirror A10<br>H.264 + Opus]
  B -->|HTTPS over the phone's hotspot| C[Tesla browser]
  C -->|touch, Home, Back| B
  B -->|accessibility service| A
```

The phone captures its own screen and sound, encodes them, and serves them from a small web server inside the app. The car browser decodes and plays them, and sends touches back. Screen data goes straight from the phone to the car, not through a cloud service.

**Privacy:** anyone paired with the PIN can see everything on the phone's screen, including notifications and messages. Use a strong hotspot password, and consider a separate Google account on the box. See [PRIVACY.md](webmirror-android10/PRIVACY.md).

## Development

**Tech stack:** Kotlin, Jetpack Compose, Android MediaProjection and MediaCodec, NanoHTTPD, Concentus (Opus), and a plain JavaScript page using WebCodecs and Web Audio.

```
webmirror-android10/
  app/src/main/java/app/webmirror/android/
    launcher/   big-button home screen, app slots and app list
    box/        one-tap start, hotspot, automatic stop, speaker mute
    capture/    screen capture
    encode/     video encoders
    audio/      sound capture and Opus encoding
    stream/     packets, flow control and bitrate
    server/     HTTP, HTTPS and WebSocket server
    input/      touch, Home and Back from the car
  app/src/main/assets/web/   the page the car opens
  app/src/test/              unit tests (java/ and js/)
docs/
  adr/          design decision (in Thai)
  screenshots/  images used in this file
```

Run the tests from `webmirror-android10/`:

```bash
./gradlew testGithubDebugUnitTest
for f in app/src/test/js/*.test.js; do node "$f"; done
```

To see live statistics from the car while it is connected:

```bash
adb logcat -v time | grep "viewer stats"
```

There is no server to deploy. A new version is installed on the phone as described in [Updating](#updating-and-uninstalling).

## Credits and license

Based on [WebMirror](https://github.com/danyk20/WebMirror), copyright (c) 2026 Daniel Košč, released under the [MIT License](LICENSE). Changes in this repository are released under the same license. Third-party notices, including Concentus, are in [THIRD_PARTY_NOTICES.md](webmirror-android10/THIRD_PARTY_NOTICES.md). Versions after 0.3.9-a10.1 also show the credits and full licenses in the app, under **เกี่ยวกับแอป** (About) on the launcher.

The README inside `webmirror-android10/` is the original project's, and its download links and signing fingerprint refer to the original app, not to this version.

Tesla, YouTube, LINE, Chrome and other names are trademarks of their owners.
