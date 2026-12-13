# Actually Smart

A small, fast, ad-free controller for Smart Life / Tuya lights, smart TVs and IR robot vacuums —
for Android and Windows. Everything runs on your own network: no accounts, no cloud relay, no
analytics. Tuya's cloud is used only once, to fetch each light's local key when you add it.

| | Android | Windows |
|---|---|---|
| Lights: power, brightness, white warmth, colour, saved looks | ✓ | ✓ |
| Countdown timers (run inside the bulb) | ✓ | ✓ |
| Schedules, incl. sunset/sunrise for a city you pick (no location access) | ✓ | ✓ (while the app or its tray icon is running) |
| TVs: Google TV / Android TV, Samsung (Tizen and 2013-era), LG webOS | ✓ | ✓ |
| Theatre mode | Phone audio or microphone → lights | Screen colour → colour, PC audio → intensity (each optional) |
| Robot vacuum remote (iRobot Roomba 500/600, via the phone's IR blaster) | ✓ | — |

## Repository layout

| Path | What it is |
|---|---|
| `shared/` | Plain Kotlin/JVM library used by both apps: Tuya LAN protocol 3.3/3.5, device store, schedules and sun times, theatre sound engine, TV protocols |
| `app/` | Android app (Jetpack Compose) |
| `desktop/` | Windows app (Compose Desktop): tray, scheduler, screen + system-audio theatre |

Both apps are thin shells over `shared/`; platform details (storage, discovery, background work)
sit behind the `Platform` interface in `shared/.../core/Platform.kt`.

## Building

Requirements: JDK 17+ (Android Studio's bundled JDK works for building and running), Android SDK
for the phone app.

### Android

Open the folder in Android Studio and press Run, or:

```powershell
.\gradlew.bat :app:assembleRelease
```

The release APK is signed with your local debug key, for sideloading.

### Windows

```powershell
.\gradlew.bat :desktop:run
```

The installer (`desktop/build/compose/binaries/main/msi/`) needs a full JDK with `jpackage`
(e.g. Eclipse Temurin 25). Point the build at it in `local.properties` (not committed):

```properties
packagingJdk=C:/path/to/jdk-25
```

then:

```powershell
.\gradlew.bat :desktop:packageMsi
```

For trying changes next to an installed copy, start the build with
`-Dactuallysmart.profile=dev`: it uses its own data folder and doesn't hand over to the running app.

## Adding devices

- **Smart Life / Tuya lights:** pair them in the Smart Life app as usual. Then, in Actually Smart,
  enter the Access ID and Secret of a (free) project on iot.tuya.com and press *Get my devices*,
  or import a `devices.json` made by `python -m tinytuya wizard`. From then on the lights are
  controlled directly over the LAN.
- **TVs:** *Find TVs* (or add by IP), then confirm on the TV once.
- **Roomba (Android):** needs a phone with an IR emitter; aim it at the robot.

## Privacy and security

- Device keys, TV pairing tokens and the optional saved Tuya login are stored only on the device:
  Android app-private storage (excluded from backups), or `%APPDATA%\ActuallySmart` encrypted
  with your Windows account (DPAPI).
- Never commit `devices.json`, `tinytuya.json` or other exports: they contain the keys to your
  lights. `.gitignore` excludes the usual names.
- Theatre mode analyses sound and screen live; nothing is recorded, stored or sent anywhere.
  The Android microphone mode is opt-in; the PC app never uses the microphone.
- Sun times come from a city you choose from a bundled offline list; location is never read.

## Credits

City list: [GeoNames](https://www.geonames.org/) (CC BY 4.0).

## License

© 2026 Stuker0. Licensed under the
[PolyForm Noncommercial License 1.0.0](https://polyformproject.org/licenses/noncommercial/1.0.0);
the full text is in [LICENSE](LICENSE).

You are free — and encouraged — to use, fork, modify and share it for any noncommercial
purpose (personal use, hobby projects, study, research, charities, schools…), as long as:

- **you keep the credit**: anyone who gets a copy from you must also get the licence terms and the
  `Required Notice` line at the top of [LICENSE](LICENSE), which credits this project;
- **it isn't used commercially**: no selling it or products built on it, and no paid services based on it.

The bundled city list (`app/src/main/assets/cities.tsv`) comes from GeoNames under its own
CC BY 4.0 licence.
