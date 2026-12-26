# Router Control

A Windows and Android app for the Huawei DN8245V-56, in place of the router's own web page. One Compose Multiplatform codebase.

| Screen | What it does |
|---|---|
| Overview | Live download and upload speed, line speed and quality, router health |
| Devices | Who is online, signal, block and unblock, speed limits, names, website filter per device |
| Wi-Fi | Name, password, security, channel, width, hiding, WPS, on and off, off hours |
| Network | DNS, blocked websites, port forwarding, address range, DMZ, dynamic DNS |
| More | Firewall, attack protection, UPnP, lights, app helpers, restart, light or dark colors, and the router's own pages already signed in |

## Status

Every feature passes tests against a simulated router (`FakeRouter.kt`). On a real DN8245V-56, the Android app signs in and loads its screens. **Changes, such as blocking a device or saving Wi-Fi settings, have not been confirmed on a real one yet.**

## Good to know

- The router allows one admin session. If you sign in to its web page while the app is open, the app steps aside for two minutes.
- The router answers slowly and only one request at a time. The app shows what it last knew, asks again in the background, and lets the screen you opened go first.
- Three wrong passwords lock the router for a while. The app never repeats a refused password.
- The password is stored encrypted: by Windows for your account, and by the Android keystore on the phone. It is sent only to the router.
- The router signs its own certificate. The app remembers the first one it sees and refuses a different one.
- Before blocking or limiting a device, the app checks that the change can't cut off or slow anyone else.

## Build

Needs JDK 21 and, for Android, the Android SDK.

```
./gradlew :desktopApp:run                 # run on this computer
./gradlew :shared:desktopTest             # tests, and pictures of every screen in shared/build/screens
./gradlew :desktopApp:packageExe          # Windows installer, on Windows
./gradlew :androidApp:assembleRelease     # Android app
```

GitHub Actions builds the Windows installer on every push to `main`. Get it from the run's **RouterControl-Windows** artifact.

Android only installs an update signed with the same key as before. Set `ROUTER_KEYSTORE` (path) and `ROUTER_KEYSTORE_PASSWORD` to sign with your release key. Without them the build uses this computer's debug key.

## Layout

- `shared` holds the router client, app state and screens
- `androidApp` and `desktopApp` hold the small platform parts
