<h1 align="center">DOT ● MATTER</h1>

<p align="center"><b>Capture anything in two keys.</b><br>
A Nothing OS-style Android app for screenshots, notes and voice memos, with a pop-up panel, a dot-matrix toolbox, home screen widgets and a phone ↔ PC link.<br>
<sub>Formerly <i>Essential Lite</i>.</sub></p>

<p align="center">
  <img alt="Kotlin" src="https://img.shields.io/badge/Kotlin-111?style=flat-square&logo=kotlin&logoColor=white">
  <img alt="Android" src="https://img.shields.io/badge/Android%208.0%2B-111?style=flat-square&logo=android&logoColor=white">
  <img alt="Languages" src="https://img.shields.io/badge/English%20%C2%B7%20T%C3%BCrk%C3%A7e-111?style=flat-square">
  <img alt="Glyph" src="https://img.shields.io/badge/Nothing%20Glyph-supported-d71921?style=flat-square">
  <img alt="Offline" src="https://img.shields.io/badge/data-on%20device-111?style=flat-square">
</p>

<p align="center"><img src="assets/hero.png" alt="Home screen, pop-up panel with pinned notes and the alarm editor"></p>

> Fan project, not affiliated with Nothing.

## What's new

- **19 small widgets** (1.3) in 1×1, 2×1 and 4×1 sizes.
- **New name:** Essential Lite is now Dotmatter.
- **Screenshots without Shizuku** on Android 11+, through the accessibility service. Shizuku is optional.
- **Smaller pop-up** with line icons. Pinned (or recent) notes open and can be copied right inside it.
- **Alarms:** repeat rings with your own count (2–15) and gap (1–30 min), minute-by-minute time setting, and a fix for repeat series that stopped early.
- **World clock:** search any city or country.
- **Tool settings** for alarm, clock, battery, timer, metronome and memento mori.
- **English and Turkish**, switchable in Settings.
- **13 home screen widgets**, a memento mori tool and QR reading in the assistant.

## Capture

Press **volume up + volume down** together from any app and the pop-up opens on top of it: grab the screen, jot a note, start a voice memo or send the screen to Gemini without leaving what you're doing.

- **Screenshots** with on-device OCR. Phone numbers, IBANs, dates, tracking codes and links become tappable (phone, IBAN and address detection follows Turkish formats). Apps that block screenshots, such as most banking apps, stay black.
- **Notes** with reminders, saved from the clipboard or shared from other apps. Write "tomorrow 3pm", "monday" or "in 2 hours" and it offers a reminder (Turkish phrases work too). Pin the important ones to keep them in the pop-up.
- **Voice memos** (M4A, on device) with a live dot-matrix level meter and a built-in player.
- **Markup editor** to crop and draw on screenshots, export to PDF.
- **Assistant:** long-press the power button, then tap any word on screen to select and copy it, or tap a QR code to read it.

## Widgets

<p align="center"><img src="assets/widgets.png" alt="Dotmatter home screen widgets"></p>

Clock, alarm, stopwatch, timer, calculator, battery, spirit level, metronome, password, PC link and memento mori, plus small clock and battery widgets. There are also 19 compact ones: round 1×1 buttons (screenshot, note, voice, clock, battery, alarm, timer and more), 2×1 pills and 4×1 bars.

## Tools

<p align="center"><img src="assets/tools.png" alt="World clock, tool settings and app settings"></p>

World clock, alarm, stopwatch, timer and focus rounds, basic and scientific calculator (VAT, loan, unit conversion), metronome, spirit level, battery health, password generator and memento mori. Alarms can light up the **Nothing Glyph** interface with breathe, strip and blink patterns (Phone (1)).

## Phone ↔ PC

Pair with your computer by scanning a QR code. The link is encrypted and nothing is stored on a server.

- Send notifications, clipboard and files to the PC
- Mirror the screen (view only) or control the phone from the PC with separate permission
- PC side is a small Node.js app in [`pc/`](pc): run `pc/baslat.bat`

## Privacy

Captures stay on the device. The optional Gemini features (AI tags, summaries, "ask Gemini") send content to Google, and only when you turn them on or tap them. Backups are encrypted with your password (AES-GCM) before they leave the phone. A vault with biometric app lock keeps private captures separate; while app lock is on, notes are hidden from the pop-up.

## Install

Grab **Dotmatter 1.3** from the [Releases](../../releases/latest) page and install it (Android 8.0+). It installs over earlier versions and keeps your data. It is signed with a debug key for now, so Android may ask you to allow installs from your browser or file manager. If screenshots do not work after updating, turn the accessibility service off and on once.

## Build

Requirements: Android Studio (JDK 17), Android SDK 36.

```bash
git clone https://github.com/wwGuGuww/EssentialLite
```

Open the folder in Android Studio and run the `app` configuration. Minimum Android 8.0 (API 26). Glyph features need a Nothing phone; everything else works on any Android device. The package id is still `com.uygar.essentiallite`, so existing installs keep their data.

## Credits

- Dot-matrix type: [Doto](https://fonts.google.com/specimen/Doto) (SIL Open Font License, see `licenses/`)
- Glyph lighting: Nothing Glyph Matrix SDK (`app/libs/`)

## License

[MIT](LICENSE)
