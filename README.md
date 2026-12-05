# AirLink Android

AirLink is the Android companion app for the AirLink owner dashboard.

## Project layout

- **Owner dashboard:** hosted separately at https://ibtesamspy105.floot.app
- **Android app source and APK builds:** this GitHub repository
- **Connection:** the Android app uses HTTPS APIs on the dashboard to pair and send permitted device status.

The dashboard remains on Floot. The Android APK is built by GitHub Actions; connecting a Google Play developer account is not required to download the debug APK.

## Build and download the APK

A GitHub Actions workflow builds the debug APK on every push to `main`, or when manually started:

1. Open the **Actions** tab in this repository.
2. Select **Build AirLink APK**.
3. Open the latest successful run.
4. Under **Artifacts**, download **AirLink-debug-APK**.
5. Extract the ZIP file and install the APK on an Android device. Android may ask you to allow installation from the browser or file manager you used.

GitHub Actions uses a hosted build machine, so Android Studio does not need to run on your Windows PC. The artifact is a debug build for testing, not a Play Store release.

## App details

- App name: AirLink
- Package: `com.ibtesam.airlink`
- Minimum Android: Android 10 (API 29)
- Dashboard: https://ibtesamspy105.floot.app

## Current features and privacy

- Pairing uses a one-time 8-digit code created on the owner dashboard.
- Device heartbeat reports basic connection and battery status while AirLink is open.
- Optional location sharing requires Android location permission and an explicit Start action; it stops when the user chooses Stop.
- Optional daily screen-time/app-usage sync requires the phone user to enable Android Usage Access and then explicitly start sharing.
- Notification previews are separately opt-in through Android Notification Access.
- The phone user can disconnect the device and stop supported sharing at any time.

## Not implemented yet

Remote camera streaming, microphone streaming, live screen streaming, background monitoring, file transfer, and device administration are not implemented. Dashboard camera, microphone, and screen commands must not be treated as working capture features until the Android-side service is implemented and tested. Any future media capture must use Android's permission/consent screens, visible indicators, and phone-user approval.
