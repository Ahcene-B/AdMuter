# Ad Muter (YouTube)

[![AdMuter](docs/banner.png)](docs/screenshot.jpg)

Detects ads in the YouTube Android app and, while an ad plays, does one of:

1. **Mute only** – YouTube goes silent, nothing plays.
2. **Sound file** – YouTube muted, your audio file plays (continues where it stopped at the next ad).
3. **Alarm sound** – YouTube muted, one of the phone's alarm sounds plays.
4. **Volume level** – YouTube is just turned down to the level you set (never louder than you had it).

When the video comes back, the sound fades out and YouTube's volume goes back to what it was.

Ad Muter doesn't block ads: they still play (silently), so creators are still paid.

## Install

1. Download [`AdMuter.apk`](https://github.com/Ahcene-B/AdMuter/raw/main/AdMuter.apk) on your phone (Android 8 or newer)
   and open it. Android asks once to allow installing apps from your browser or file manager.
2. Open Ad Muter, tap **Open accessibility settings** → *Installed apps / Downloaded apps* → **Ad Muter** → turn it on.
   - Android 13+: if the toggle is greyed out ("Restricted setting"), go to
     *Settings → Apps → Ad Muter → ⋮ → Allow restricted settings*, then try again.
3. Choose a mode and press **Test** to hear what an ad will sound like.

If you installed an earlier build (app id `com.example.admuter`), uninstall it first: the current one is a
different app for Android.

## Privacy

- **No internet access:** the app doesn't have the permission, so nothing it sees can leave your phone.
- **Reads YouTube only:** its accessibility service is restricted to the YouTube app
  (`android:packageNames="com.google.android.youtube"`) and looks only for ad signs on screen.
- **Stores only its settings** (mode, volume, sound file, keywords) and, during an ad, the volume to restore.
- Its two permissions: changing the audio volume, and asking to be exempt from battery optimisation (so Android
  doesn't stop it in the background).

## Build & install

1. Open the `AdMuter` folder in Android Studio (Koala or newer). Let it sync; if it asks to
   create/update the Gradle wrapper, say yes.
2. Plug in your phone (USB debugging on) and press **Run**.
3. In the app, tap **Open accessibility settings** → *Installed apps / Downloaded apps* → **Ad Muter** → turn it on.
   - Android 13+: if you installed the APK from a file instead of from Android Studio, the toggle may be
     greyed out ("Restricted setting"). Go to *Settings → Apps → Ad Muter → ⋮ → Allow restricted settings*.
4. Choose a mode and press **Test** to hear what an ad will sound like.

## How it works

- `AdDetectorService` – accessibility service that only reads the YouTube app. It looks for ad
  view IDs (`skip_ad_button`, `ad_progress_text`, …), "Skip ad" text, or an "Ad · 0:15" countdown.
  It checks on every YouTube UI change plus every 500 ms, and waits 1.5 s without ad signs before
  deciding the ad is over.
- `AdAudioController` – mutes/lowers the **media** stream (YouTube) and plays your sound on the
  **alarm** stream (`USAGE_ALARM`), without requesting audio focus, so YouTube keeps playing the ad
  silently instead of pausing it. The old volume is saved to disk, so it gets restored even if the
  app is killed mid-ad.

## Notes / troubleshooting

- **No sound in modes 2/3?** Your sound follows the phone's **alarm** volume slider. Turn it up.
- **Ads not detected?** YouTube renames its views now and then, and non-English YouTube uses other words.
  - Add your language's word for "ad" in *Extra keywords* (e.g. `Werbung`, `Annonce`, `Anuncio`).
  - Or tick *Debug*, play a video with an ad, and run `adb logcat -s AdMuter`. You'll see every view ID
    and text on the YouTube screen; add new ad IDs to `AD_VIEW_IDS` in `AdDetectorService.kt`.
- **Muting while just browsing?** A keyword is too broad; make it more specific.
- Works with the YouTube app only (not YouTube in a browser).
- Google Play doesn't allow accessibility services for this kind of use, so this is meant for
  installing on your own phone.

## Building from the command line (Linux)

    chmod +x build.sh
    ./build.sh             # builds AdMuter.apk in this folder (debug build)
    ./build.sh --release   # builds a signed release AdMuter.apk (see below)
    ./build.sh --install   # builds and installs on a USB-connected phone

The script downloads JDK 17, the Android SDK (into ~/android-sdk) and Gradle if they're missing.
No sudo needed. First run takes a while (~1–2 GB download).

If `adb devices` shows "no permissions": run `sudo usermod -aG plugdev $USER`, install your distro's
android udev rules (`sudo apt install android-sdk-platform-tools-common` on Ubuntu/Debian), log out
and back in, then replug the phone.

## Release builds

A debug build is signed with your machine's debug key: a build from another machine can't update it (Android
asks to uninstall first). For an APK to share, sign it with a key of your own, created once:

    keytool -genkeypair -v -keystore admuter-release.jks -alias admuter -keyalg RSA -keysize 4096 -validity 10000

Then create `keystore.properties` next to `build.sh`:

    storeFile=admuter-release.jks
    storePassword=<your store password>
    keyAlias=admuter
    keyPassword=<your key password>

and run `./build.sh --release`. Both files stay on your machine (`.gitignore` excludes them): keep a backup of
the key, since every future update must be signed with it.

## License

MIT, see [LICENSE](LICENSE).
