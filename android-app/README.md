# Botsilog Android App

Native Android shell (Java, package `com.botsilog.app`) around the Botsilog
website: **https://drewcabs17-c.github.io/Botsilog/**

The website is the single source of truth — menu, ordering, tracking, and
staff admin are identical in the app and browser, and both share the same
Supabase database. Updating the website updates the app instantly, no
reinstall needed.

Features: official Botsilog logo icon + splash, internet permission,
back-button navigation inside the shop, external links (Facebook, maps,
phone) open in their own apps, loading progress bar, and a friendly
offline / not-yet-live screen with a **Try again** button.

## Install the ready APK (fastest)

`Botsilog.apk` in the package root is a debug-signed, installable build.

1. Send `Botsilog.apk` to the Android phone (Messenger, USB cable, or
   download link) and tap the file.
2. If Android warns about installing from this source, tap
   **Settings → Allow from this source** (wording varies), then go back
   and tap **Install**.
3. Open **Botsilog** from the home screen. It fully works once the
   website is published (see the package `README.md`); before that it
   shows the retry screen.

## Build it yourself

Requirements: JDK 17 + Android SDK (platform 34, build-tools 34).

```bash
cd android-app
./gradlew assembleDebug
# APK: app/build/outputs/apk/debug/app-debug.apk
```

Or open the `android-app/` folder in **Android Studio** and press Run.

A GitHub Actions workflow is included at
`.github/workflows/build-apk.yml`: push this project to a GitHub repo
(or run the workflow manually) and download the **Botsilog-apk**
artifact from the Actions tab.

> Note: the APK in this package was compiled and signed locally with the
> official Android build-tools (aapt2/javac/d8/zipalign/apksigner) and
> verified with `apksigner verify`. The Gradle project above builds the
> same app in Android Studio / GitHub Actions.

## Google Play Store (optional, later)

1. Create a Google Play developer account (one-time US$25 fee).
2. Build a **signed release AAB**: in Android Studio,
   **Build → Generate Signed App Bundle**, create a keystore, and keep
   the keystore file + passwords somewhere safe and private — losing
   them means you can't update the app.
3. Upload the `.aab` in Play Console, fill in the store listing
   (name, description, screenshots, privacy policy), and submit for
   review.

Until then, sharing the APK directly and the installable website
(Add to Home Screen) cover customers without any store fees.
