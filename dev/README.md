# Development builds

Builds for internal testing. They are **not** store releases.

| File | Version | Built | Notes |
|---|---|---|---|
| `Chronogram-1.2-debug.apk` | 1.2 (versionCode 3) | 12 December 2026 | Android debug build pointing at https://devaidalab.unicas.it/chronogram. Fixes "Continue with Google", which always failed in 1.1, and the reminders, which were never scheduled on the phone in 1.1. Reminders can now be delivered at the exact time. |

Version 1.2 replaces 1.1 and installs over it as a normal update: there is no need to uninstall first.

## Installing the Android build

1. Download the `.apk` on the phone (open the file on GitHub and choose **Download raw file**).
2. Open it and, when asked, allow installation from this source (the app is not on the Play Store).
3. If a previous Chronogram is installed and the installation is refused, uninstall the old one first. Nothing is lost: the diary is stored on the server.

## Reminders on Android

Reminders are off until the participant turns them on:

1. Open **Settings → Notifications** in the app and turn on **Push notifications**. Android asks for permission to show notifications: choose **Allow**.
2. On the same page, if the box "Reminders may arrive late" is shown, tap **Allow exact timing** and turn on Chronogram in the Android screen "Alarms & reminders", then go back. Without this step Android may deliver a reminder up to one hour late.
3. Use **Send test notification** to check that a reminder appears.

The build is signed with a debug key: fine for testing on your own devices, not for distribution through a store.
