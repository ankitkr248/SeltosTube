# SeltosTube – your own video app for Android Auto

Shows YouTube, Netflix, Prime Video and JioHotstar (their websites) on the Kia Seltos screen through Android Auto. No ads in the app itself (YouTube's own ads may still play unless you have YouTube Premium).

**The driver must not watch while driving.** When the car moves, video is hidden until a passenger taps "Allow video".

## What you need
- A Windows/Mac/Linux computer with Android Studio (free): https://developer.android.com/studio
- Your POCO X5 Pro and a USB cable

## 1. Build the app
1. Install Android Studio and open it once so it finishes downloading the Android SDK.
2. Unzip `SeltosTube.zip`.
3. In Android Studio: File → Open → select the `SeltosTube` folder → Trust project.
4. Wait for "Gradle sync" to finish (first time takes a few minutes, needs internet).
5. Menu: Build → Build App Bundle(s) / APK(s) → Build APK(s).
   If sync fails with a Java version error: Settings → Build, Execution, Deployment → Build Tools → Gradle → Gradle JDK → pick a JDK 17 or 21 (e.g. jbr-21).
6. Click "locate" in the popup. The file is `app/build/outputs/apk/debug/SeltosTube.apk`.

## 2. Install on the POCO X5 Pro
Easiest: copy `SeltosTube.apk` to the phone (USB, Google Drive, Telegram to yourself), open it with the file manager, allow "install unknown apps", and tap Install. Tap "Install anyway" if HyperOS warns.

Or install directly from Android Studio:
1. Phone: Settings → About phone → tap "OS version" 7 times (Developer options on).
2. Settings → Additional settings → Developer options → turn on "USB debugging" and "Install via USB" (needs a Mi account sign-in).
3. Connect the phone, pick it in the device list at the top of Android Studio, press the green ▶ Run button.

## 3. Let Android Auto show it
1. Android Auto settings → tap "Version" 10 times → OK (developer mode).
2. ⋮ menu → Developer settings → turn on **Unknown sources**.
3. Android Auto settings → Customize launcher → tick **SeltosTube** (it appears twice: the video screen, and the music-style one for steering-wheel buttons and "Hey Google").
4. HyperOS: Settings → Apps → SeltosTube → Autostart ON, Battery saver "No restrictions". Same for Android Auto.

## 4. Use it
- Connect Android Auto in the car and tap **SeltosTube** on the car screen.
- Tap videos on the car screen to play them. Swipe to scroll (tap the pan/arrows button first if swiping does nothing).
- Buttons at the top of the car screen: **Back**, **Browse**, **🎤** (voice search) and, while moving, **Allow video / Hide video**.
- **Browse** shows big car-style lists: *Type a search* (Android Auto's own keyboard – only while parked), *Continue watching*, *Apps* (YouTube / Netflix / Prime Video / JioHotstar) and *Recent searches*. Lists get shorter while driving.
- **Steering wheel:** play/pause works, next = forward 10 s, previous = back 10 s. The "Now playing" card in Android Auto's split screen shows the video's title. These need the SeltosTube video screen to have been opened once in this drive.
- **"Hey Google, play lofi music on SeltosTube"** in the car: searches and, on YouTube, starts the first result. Say a service name to pick it ("…stranger things on Netflix on SeltosTube"). If the video screen isn't open, the media view says "Open the SeltosTube video screen to watch" – open it and it plays.
- **Day/night:** pages follow the car's day/night mode (YouTube turns dark at night). If a video is playing, it switches at the next page so the video isn't interrupted.
- **Car alerts** ("Video allowed", voice search, lock off) show as Android Auto notifications. The first time, the phone asks to allow notifications.
- Use the **⏪ 10s / ▶ Play-Pause / ⏩ 10s** buttons on the right side of the car screen instead of the sites' small controls.
- **Sign in** on the phone: open SeltosTube on the phone → "Sign in to Netflix" (etc.). The car screen uses the same login. Do this once per service.
- **Search by typing:** open SeltosTube on the phone, pick the service, type, tap "Show on car screen". Or in the YouTube/Netflix/Prime Video/JioHotstar app tap Share → SeltosTube. Recent searches appear as buttons.
- **Search by voice:** tap 🎤 on the car screen and say what to find. It searches the service you're on. The first time, the phone asks for microphone permission – tap Allow. Uses the car's microphone on Android 13+, otherwise the phone's.
- **"Hey Google, play … on SeltosTube"** on the phone works the same way.
- **While driving:** the first time, the phone asks for permission to read car speed – tap Allow. When the car moves faster than about 2 km/h, the video is hidden (audio keeps playing). A passenger can tap **Allow video**; it then plays until Android Auto disconnects, and the next drive asks again. **Hide video** turns the lock back on.

## Troubleshooting
- **App not on car screen:** Unknown sources got switched off (often after an Android Auto update). Turn it on again and re-tick it in Customize launcher.
- **Black screen:** disconnect and reconnect Android Auto; check phone has internet.
- **Taps land in the wrong place:** your Android Auto version may scale the screen; tell me and we can adjust.
- **"Parked lock is off" message:** you refused the speed permission or the car doesn't send speed. Allow it in Settings → Apps → SeltosTube → Permissions, then reconnect.
- **A link does nothing:** only YouTube, Netflix, Prime Video and JioHotstar pages open ("Open App" and outside links are blocked on purpose).
- **Netflix / Prime Video / JioHotstar shows a black video or an error:** these use copy protection (DRM). Their websites may refuse to play inside an app, or the protected picture may not show on the Android Auto screen. Not something the app can fully fix.
- **YouTube sign-in says "This browser or app may not be secure":** Google blocks sign-in inside apps. YouTube still works without signing in.
- **Steering-wheel buttons control another app:** in Android Auto, open SeltosTube's music-style icon once, or start the video from the SeltosTube video screen.
- **Voice search: "Didn't catch that":** speak right after "Listening…"; make sure SeltosTube has Microphone permission and the Google app is installed.
- **No sound:** turn up media volume on the car; make sure the car source is Android Auto.

## How it works (files)
- `TubeCarAppService.kt` – the entry point Android Auto starts.
- `PlayerScreen.kt` – registers as a navigation-style app so it gets a drawing surface on the car screen, puts a WebView on it, forwards taps and swipes, and adds the buttons and driving overlay.
- `Service.kt` – the supported services: start page, search address, desktop or mobile site.
- `CarBrowser.kt` – connects the phone screen to the car screen; start page, allowed sites, DRM permission, desktop/mobile site switching.
- `SpeedWatcher.kt` – reads car speed through Android Auto and reports moving/stopped.
- `VoiceSearch.kt` – the 🎤 button: car microphone → speech recognition → search.
- `MediaService.kt` – music-style side: steering wheel, Now playing, "Hey Google", media lists.
- `BrowseScreen.kt` / `SearchScreen.kt` – car-style lists and the car keyboard.
- `History.kt` – recent searches and Continue watching.
- `CarNotifier.kt` – car-screen alerts.
- `MainActivity.kt` – phone screen: search, recent searches, sign-in buttons, shared links, "Hey Google".
- `SignInActivity.kt` – phone browser for signing in; the car screen shares its login.
