# AirLink Android

A lightweight Android WebView companion for the AirLink dashboard.

## Build

GitHub Actions builds a debug APK when code is pushed to `main`, or when the workflow is started manually.

1. Open the **Actions** tab.
2. Select **Build AirLink APK**.
3. Choose **Run workflow** if a run has not started automatically.
4. Open the completed run and download the `AirLink-debug-APK` artifact.

## App details

- App name: AirLink
- Package: `com.ibtesam.airlink`
- Minimum Android: Android 10 (API 29)
- Dashboard: https://ibtesamspy105.floot.app

## Current scope

The Android companion pairs with the owner dashboard and sends device heartbeats while the app is open. Optional location sharing requires location permission and an on-device Start action. Optional daily screen-time/app-usage sync requires the phone user to enable Android Usage Access and then tap “Share daily screen time with owner”; it uploads today's foreground-use totals and app names while AirLink is open. The phone user can tap Stop screen-time sharing at any time. Notification previews are separately opt-in through Android Notification Access.

Remote camera/microphone streaming, live screen streaming, background monitoring, file transfer, and device administration are not implemented. Any future sensitive device features must use Android's supported permission flows, clear on-device indicators, and the device user's approval.
