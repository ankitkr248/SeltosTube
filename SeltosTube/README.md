# SeltosTube – your own YouTube app for Android Auto

Shows YouTube (m.youtube.com) on the Kia Seltos screen through Android Auto. No ads in the app itself (YouTube's own ads may still play unless you have YouTube Premium).

**Watch only when parked.**

## What you need
- A Windows/Mac/Linux computer with Android Studio (free): https://developer.android.com/studio
- Your POCO X5 Pro and a USB cable

## 1. Build the app
1. Install Android Studio and open it once so it finishes downloading the Android SDK.
2. Unzip `SeltosTube.zip`.
3. In Android Studio: File → Open → select the `SeltosTube` folder → Trust project.
4. Wait for "Gradle sync" to finish (first time takes a few minutes, needs internet).
5. Menu: Build → Build App Bundle(s) / APK(s) → Build APK(s).
6. Click "locate" in the popup. The file is `app/build/outputs/apk/debug/app-debug.apk`.

## 2. Install on the POCO X5 Pro
Easiest: copy `app-debug.apk` to the phone (USB, Google Drive, Telegram to yourself), open it with the file manager, allow "install unknown apps", and tap Install. Tap "Install anyway" if HyperOS warns.

Or install directly from Android Studio:
1. Phone: Settings → About phone → tap "OS version" 7 times (Developer options on).
2. Settings → Additional settings → Developer options → turn on "USB debugging" and "Install via USB" (needs a Mi account sign-in).
3. Connect the phone, pick it in the device list at the top of Android Studio, press the green ▶ Run button.

## 3. Let Android Auto show it
1. Android Auto settings → tap "Version" 10 times → OK (developer mode).
2. ⋮ menu → Developer settings → turn on **Unknown sources**.
3. Android Auto settings → Customize launcher → tick **SeltosTube**.
4. HyperOS: Settings → Apps → SeltosTube → Autostart ON, Battery saver "No restrictions". Same for Android Auto.

## 4. Use it
- Connect Android Auto in the car and tap **SeltosTube** on the car screen.
- Tap videos on the car screen to play them. Swipe to scroll (tap the pan/arrows button first if swiping does nothing).
- Use **Back** and **Home** at the top of the car screen.
- Use the **⏪ 10s / ▶ Play-Pause / ⏩ 10s** buttons on the right side of the car screen instead of YouTube's small controls.
- To search: open SeltosTube on the phone, type a search, tap "Show on car screen". Or in the YouTube app tap Share → SeltosTube. Your recent searches appear as buttons on the phone screen.
- **Driving lock:** the first time, the phone asks for permission to read car speed – tap Allow. When the car moves faster than about 2 km/h, the video is hidden (audio keeps playing) and taps are ignored. It comes back 3 seconds after the car stops. If the car can't report speed, a message on the car screen says the lock is off.
- Sign in to YouTube once on the car screen (avatar → Sign in) and you stay signed in. With YouTube Premium that means no ads.

## Troubleshooting
- **App not on car screen:** Unknown sources got switched off (often after an Android Auto update). Turn it on again and re-tick it in Customize launcher.
- **Black screen:** disconnect and reconnect Android Auto; check phone has internet.
- **Taps land in the wrong place:** your Android Auto version may scale the screen; tell me and we can adjust.
- **"Parked lock is off" message:** you refused the speed permission or the car doesn't send speed. Allow it in Settings → Apps → SeltosTube → Permissions, then reconnect.
- **A link does nothing:** only YouTube pages open on the car screen ("Open App" and outside links are blocked on purpose).
- **No sound:** turn up media volume on the car; make sure the car source is Android Auto.

## How it works (files)
- `TubeCarAppService.kt` – the entry point Android Auto starts.
- `PlayerScreen.kt` – registers as a navigation-style app so it gets a drawing surface on the car screen, puts a WebView on it, forwards taps and swipes, and adds the playback buttons and driving overlay.
- `SpeedWatcher.kt` – reads car speed through Android Auto and reports moving/stopped.
- `MainActivity.kt` – phone screen for typing searches, recent searches, and receiving shared YouTube links.
- `CarBrowser.kt` – connects the phone screen to the car screen; cleans up YouTube links and keeps the car screen on YouTube.
