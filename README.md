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

This first build is a WebView wrapper for the existing dashboard. It does not implement native background monitoring, remote camera/microphone access, screen capture, or device administration. Any future sensitive device features must use Android's supported permission flows, clear on-device indicators, and the device user's approval.
