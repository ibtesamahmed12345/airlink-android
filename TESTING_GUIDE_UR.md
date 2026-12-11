# AirLink — Mobile Testing Guide (Roman Urdu)

Yeh guide phone milne se pehle test ki tayari ke liye hai. APK ka successful build hona app ke har feature ke working hone ka proof nahi hai.

## Phone requirements
- Android 10 (API 29) ya newer.
- Camera, microphone aur location hardware/permissions optional features ke liye.
- Internet connection. Phone aur dashboard dono online hon.
- Pehli testing ke liye stable Wi-Fi behtar hai.

## APK install karne se pehle
1. GitHub Actions ke latest successful **Build AirLink APK** run se **AirLink-debug-APK** artifact download karein.
2. ZIP ko phone par extract karein.
3. Andar wali APK file install karein. Android agar poochay to sirf us browser/file manager ke liye temporary **Install unknown apps** allow karein.
4. Install ke baad AirLink open karein.

## Pehli testing — safety
- Camera, microphone, location, notification access aur screen sharing default OFF rehne chahiye.
- Sirf apne phone aur apne dashboard account ke saath test karein.
- Android permission prompt aaye to feature samajh kar hi Allow karein.
- Camera/mic/screen use ke waqt Android privacy indicators/notifications visible rahenge.
- Har test ke baad Stop ya Stop ALL sharing use karein.

## Pairing status
Secure owner-approval backend fix aur end-to-end verification pending hai. Is fix ke publish aur verify hone se pehle QR/code pairing ko production-ready na samjhein; real phone par pairing test shuru na karein.

## Planned test order (backend fix ke baad)
1. Dashboard par one-time pairing code/QR banayein.
2. Phone par code enter karke pairing request bhejein.
3. Dashboard par pending request verify karke owner ke taur par Approve karein.
4. Approval ke baad diya gaya one-time token phone app mein paste karein.
5. Dashboard par phone ka online/heartbeat status confirm karein.
6. Camera test: dashboard request bheje; phone par request aur Android permission/consent approve karein; dashboard par live video verify karein.
7. Camera Stop karein; phir location, flashlight aur screen sharing ko alag alag test karein.
8. End mein Stop ALL sharing aur Disconnect test karein.

## Abhi tak ki confirmed state
- Android debug APK build workflow successful: Build #69.
- APK artifact generated and downloadable from GitHub Actions.
- Physical Android phone par install/pairing/camera streaming abhi test nahi hui.
- Live camera ke liye WebRTC signaling ke saath network par TURN relay ki zaroorat ho sakti hai.

## Agar issue aaye
Test ke waqt exact error text, Android version, phone model aur kis step par issue aya note karein. Passwords, one-time tokens ya private account details share na karein.
