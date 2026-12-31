# senior-phone

Photo speed-dial launcher and phone app for an elderly user (target: low-end Android 12 Go phone).
Plain Java, platform views, WebRTC as the only library. `app` is the elder's phone, `family` the relatives' app, `net` the internet calls between them.

- Names, numbers, photos and recordings are entered on the phone. Never commit them.
- 1669 starts in test mode; the caregiver page switches it to real calls. Never call 1669 to test.
- Caregiver page: hold two fingers on the clock bar for 3 seconds, then the PIN.
- Build: GitHub Actions makes an unsigned APK. It is signed outside GitHub; the key is never stored here.
