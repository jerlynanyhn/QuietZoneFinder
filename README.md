# Quiet Zones (Quiet Zone Finder)

An Android app that lets BatStateU Alangilan students measure, share, and view the noise level of 12 study spots. Built for CS 312 Mobile Computing.

*Final version:* tag v1.3-final

## Team
- *Kate Nicole Hepuller:* Project Leader, Frontend
- *Jerlyn P. Anyayahan:* Backend
- *Jeily Ann S. Merhan:* Documentation and Integration

## What it does
- Measures noise for 10 seconds with the phone microphone (A-weighting, calibrated dBA estimate). No audio is stored.
- Saves a reading to one of 12 fixed study spots and shows each spot's latest dBA, level (Quiet below 50, Moderate 50 to 64, Loud 65 and up), and time since the last reading.
- Live sync across phones and offline support using Firebase Realtime Database. Readings saved offline upload automatically when the connection returns.
- Follows the phone's dark mode.
- Hidden Demo tools (long-press the "Quiet Zones" title): Seed (simulated data) and Clear all.

Readings are estimates for comparing study spots, not certified sound-level measurements. Accuracy results and limitations are in the project documentation.

## Tech
Kotlin, Jetpack Compose (Material 3), Firebase Realtime Database, Android AudioRecord. Min SDK 26, target SDK 37. Tested on a Realme 6 (Android 11).

### Main files (app/src/main/java/com/batstateu/quietzonefinder/)
- NoiseMeter.kt: 10-second measurement, A-weighting, calibration
- FirebaseRepository.kt: save, live updates, offline cache, connection status
- StudyLocation.kt: spot data model and noise levels
- MainActivity.kt: screens and flow

## Build and run
1. Clone the repository and check out v1.3-final.
2. Open the project in Android Studio (it creates local.properties with your SDK path).
3. Run ./gradlew assembleDebug, or press Run with an Android phone or emulator connected. The Firebase configuration file (app/google-services.json) is included.
4. Unit tests: ./gradlew testDebugUnitTest.

APK for installing on a phone: see the link in the documentation (Section 3.2).

## Notes
- The app needs the microphone permission and, for syncing, an internet connection.
- The database has no login, and anyone with the app can write valid readings. See the limitations in the documentation.
