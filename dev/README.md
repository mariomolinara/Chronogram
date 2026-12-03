# Development builds

Builds for internal testing. They are **not** store releases.

| File | Version | Built | Notes |
|---|---|---|---|
| `Chronogram-1.1-debug.apk` | 1.1 (versionCode 2) | 3 December 2026 | Android debug build pointing at https://devaidalab.unicas.it/chronogram. Adds start/end times, "Log again" and day navigation. |

## Installing the Android build

1. Download the `.apk` on the phone (open the file on GitHub and choose **Download raw file**).
2. Open it and, when asked, allow installation from this source (the app is not on the Play Store).
3. If a previous Chronogram is installed and the installation is refused, uninstall the old one first. Nothing is lost: the diary is stored on the server.

The build is signed with a debug key: fine for testing on your own devices, not for distribution through a store.
