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

- Pairing uses a stable account-specific code shown in the owner's dashboard; every new phone still requires owner approval and receives its own revocable device token.
- Device heartbeat reports basic connection and battery status while AirLink is open.
- Foreground-only Android WebRTC camera sender is wired to the dashboard's signaling channel. Each camera request still requires an on-phone approval dialog and Android camera permission; the Android camera privacy indicator stays visible. The phone-to-dashboard stream still needs a real-device test.
- Foreground-only Android WebRTC microphone sender is now wired to the dashboard's audio signaling channel. Each audio request requires an on-phone approval dialog and Android microphone permission; the Android microphone privacy indicator stays visible. The phone-to-dashboard audio still needs a real-device test.
- Flashlight on/off commands are supported on phones with a rear LED; hardware results are shown in the AirLink phone app.
- Remote screen lock is implemented using Android's official Device Admin force-lock policy. The phone user must approve each lock request and explicitly enable Device Admin in Android settings; the dashboard cannot silently enroll or lock the phone.
- Optional location sharing requires Android location permission and an explicit Start action; it stops when the user chooses Stop.
- Optional daily screen-time/app-usage sync requires the phone user to enable Android Usage Access and then explicitly start sharing.
- Notification previews are separately opt-in through Android Notification Access.
- The phone user can disconnect the device and stop supported sharing at any time.

## Not implemented yet

Background monitoring and file transfer are not implemented. Live screen streaming has a dashboard receiver and Android MediaProjection sender path but still requires end-to-end device testing. Remote lock requires explicit Device Admin enrollment on the phone. Camera and microphone streaming are integrated in the Android source but have not yet been verified end-to-end on a physical phone; some networks may also require a TURN relay. Any media capture must use Android's permission/consent screens, visible indicators, and phone-user approval.


## Stable signed release APK (one-time setup)

The workflow can build a production-style, consistently signed release APK once the owner configures a private Android upload keystore. **Never commit the keystore or paste its passwords into source code, issues, chat, or workflow logs.** Keep an encrypted offline backup: losing this key can prevent seamless updates to devices already using the signed app.

On Windows, install a JDK 17 (or use the `keytool.exe` included with Android Studio), open PowerShell in a private folder, and create the keystore:

```powershell
keytool -genkeypair -v -keystore airlink-release.jks -alias airlink -keyalg RSA -keysize 2048 -validity 10000
```

Choose and save a strong keystore password and key password. Do not upload the `.jks` file to this repository. Convert it to a single-line Base64 value locally:

```powershell
[Convert]::ToBase64String([IO.File]::ReadAllBytes(".\airlink-release.jks")) | Set-Clipboard
```

In GitHub, open **Settings → Secrets and variables → Actions → New repository secret** and add these four secrets (the keystore Base64 is pasted from the clipboard):

- `AIRLINK_KEYSTORE_BASE64` — Base64 content of the private `airlink-release.jks` file
- `AIRLINK_KEYSTORE_PASSWORD` — keystore password
- `AIRLINK_KEY_ALIAS` — `airlink`
- `AIRLINK_KEY_PASSWORD` — key password

Then open **Actions → Build AirLink APK → Run workflow**. A successful run will upload both `AirLink-debug-APK` and `AirLink-signed-release-APK`; the latter is the stable-signed release artifact. The workflow verifies the APK signature before upload. Until all four secrets are configured, only the debug APK is built; the workflow will clearly mark the signed release as skipped.

Keep the same keystore and alias for every future update. Increment `versionCode` in `app/build.gradle` before publishing an update. Do not rotate or recreate the key for routine builds.
