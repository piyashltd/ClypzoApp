# Clypzo Android App (v3.6)

Clypzo-র native Android app — Kotlin দিয়ে তৈরি। এটা Clypzo ওয়েবসাইটের
native companion app: ফোনে সরাসরি browse, play আর download করে offline দেখা যায়।

> **v3.6:** MovieBox-style prompt phases 1-8 adapted to the existing Clypzo package/API. Guest browsing — login/register নেই।
> Build হয় GitHub Actions দিয়ে, ফলাফল একটি **debug APK** (Play Store release নয়)।

---

## Features (v1) / যা যা আছে

- **Guest browsing** — v1-এ কোনো login/account লাগে না, app খুলেই browse করা যায়।
- **Home / Browse** — movie, series আর anime catalog browse করা।
- **Search** — title দিয়ে খোঁজা।
- **Details** — poster, তথ্য, season/episode list (series/anime-এর ক্ষেত্রে)।
- **Streaming playback** — HLS (`.m3u8`) stream play করা, quality বেছে নেওয়া যায়
  (stream-এ যতগুলো quality থাকবে, তার মধ্যে থেকে)।
- **Download for offline** — পরে internet ছাড়া দেখার জন্য download:
  - **Quality বেছে নেওয়া যায়** — download শুরুর আগে পছন্দের quality select করুন
    (বেশি quality = বড় file, বেশি data/storage)।
  - **Season download** — series/anime হলে পুরো season-এর episode গুলো একসাথে
    download করা যায়, অথবা আলাদা আলাদা episode-ও নেওয়া যায়।
  - Download করা episode/movie **offline** play হয় — internet লাগে না।
  - Storage বাঁচাতে download মুছে ফেলা যায়।
- **Native Kotlin** — WebView wrapper নয়, সত্যিকারের native app, তাই দ্রুত ও smooth।

---

## How to build via GitHub Actions / Actions দিয়ে APK বানানো

নিজের computer-এ কিছু install না করেই APK পাওয়া যায় — GitHub-ই build করে দেয়।

1. Code **push** করুন। `android/` folder-এ কোনো change push হলেই
   (অথবা workflow file-টা বদলালে) build নিজে থেকে শুরু হবে।
   চাইলে manually-ও চালানো যায়: repo → **Actions** tab →
   **Build Clypzo APK** → **Run workflow**।
2. Repo-র **Actions** tab-এ যান, সবচেয়ে উপরের (সর্বশেষ) **Build Clypzo APK**
   run-টা খুলুন। সবুজ tick (✓) মানে build সফল।
3. Run-এর page-এর নিচে **Artifacts** section-এ **`clypzo-debug-apk`** নামে
   একটি file পাবেন — ওটা **download** করুন। এটা একটা `.zip`, ভেতরে `.apk` আছে।
   (Artifact 30 দিন পর্যন্ত থাকে, তারপর মুছে যায় — দরকার হলে আবার build চালান।)
4. Zip থেকে `.apk` বের করে ফোনে পাঠান/কপি করুন, তারপর tap করে **install** করুন।
5. প্রথমবার Android বলতে পারে "unknown apps" থেকে install করা যাবে না —
   তখন **Settings → Install unknown apps**-এ গিয়ে যে app দিয়ে APK খুলছেন
   (যেমন Files বা Chrome) সেটাকে **Allow** করে দিন, তারপর আবার install করুন।
   এটা debug APK-এর জন্য স্বাভাবিক; Play Store-এর বাইরে থেকে install করলেই
   Android এই সতর্কতা দেয়।

> ⚠️ শুধু নিজের repo-র Actions artifact থেকে পাওয়া APK-ই install করুন।
> অচেনা জায়গার APK install করা নিরাপদ নয়।

---

## Local build / নিজের computer-এ build

Local build করতে লাগবে:

- **JDK 17** (Temurin recommended — CI-তেও এটাই ব্যবহার হয়)
- **Android SDK** (Android Studio install করলেই SDK সহ আসে; অথবা
  command-line tools আলাদাভাবে)
- **Gradle 8.9** — repo-তে Gradle wrapper jar commit করা হয়নি, তাই
  হয় নিজে Gradle 8.9 install করুন, অথবা Android Studio দিয়ে project
  খুলুন (Studio নিজের Gradle ব্যবহার করে)।

তারপর Android project folder (`android/`) থেকে:

```bash
gradle assembleDebug
```

APK পাওয়া যাবে এখানে:

```
android/app/build/outputs/apk/debug/*.apk
```

`local.properties` file-এ আপনার computer-এর SDK path থাকে — এটা
`.gitignore`-এ আছে, commit করবেন না।

---

## Downloads: quality, season, offline — খেয়াল রাখুন

- Download শুরুর আগে **quality** বেছে নিন। পরে quality বদলাতে চাইলে
  পুরোনো download মুছে আবার download করতে হবে।
- **Season download** দিলে ওই season-এর সব episode queue-তে যাবে —
  বড় season হলে অনেক storage আর data লাগতে পারে, Wi-Fi ব্যবহার করা ভালো।
- Download শেষ হলে episode/movie **internet ছাড়াই** চলবে।
- Download করা file app-এর নিজের storage-এ থাকে; app uninstall করলে
  download গুলোও মুছে যাবে।

---

## Limits (v1) / সীমাবদ্ধতা

- **DRM-protected stream চলবে না।** Widevine/DRM দিয়ে সুরক্ষিত content
  v1-এ play বা download কোনোটাই হবে না — শুধু সাধারণ (non-DRM) HLS stream চলবে।
- **Separate audio rendition:** কোনো stream-এ audio যদি video থেকে আলাদা
  track/rendition হিসেবে থাকে, v1-এ সেটা আলাদাভাবে select করা বা
  download-এর সঙ্গে ঠিকমতো মেলানো নাও যেতে পারে — এমন stream-এ শব্দ
  না আসা বা default audio-ই চলা সম্ভব। এটা v1-এর জানা সীমাবদ্ধতা।
- **Debug APK:** Actions থেকে পাওয়া APK debug-signed। এটা নিজের ফোনে
  test/ব্যবহারের জন্য; **Play Store-এ দেওয়া যাবে না** এবং এটা
  production release নয়।
- **No login (v1):** account, watchlist sync বা Continue Watching sync
  v1-এ নেই — সবকিছু guest হিসেবে, শুধু এই ফোনেই থাকে।
- Stream-এর quality/availability নির্ভর করে source-এর উপর; source বন্ধ
  থাকলে play/download হবে না।

---

## Release signing, later / পরে release signing

ভবিষ্যতে Play Store বা proper release-এর জন্য signed release build লাগবে।
তখন:

- একটা **keystore** (`.jks`) তৈরি করে সেটা ও তার password গুলো
  **GitHub Secrets**-এ রাখতে হবে (repo → Settings → Secrets and variables →
  Actions), আর workflow সেখান থেকে নিয়ে sign করবে।
- Keystore বা password **কখনোই repo-তে commit করবেন না, chat-এও পাঠাবেন না** —
  `.gitignore`-এ `*.jks`, `*.keystore` আর `key.properties` ইতিমধ্যে block করা আছে।
- Keystore হারিয়ে ফেললে একই app-এর update আর দেওয়া যাবে না, তাই
  নিরাপদ জায়গায় backup রাখতে হবে।

v1-এ এসবের কিছুই নেই — শুধু debug build।

---

## Project structure / প্রজেক্টের গঠন

Repo-তে (GitHub-এ) গঠনটা এমন হবে:

```
<repo root>/
├── .github/
│   └── workflows/
│       └── build-apk.yml     # CI: push হলেই debug APK build করে
├── android/                  # Android project (Kotlin)
│   ├── app/
│   │   ├── build.gradle.kts
│   │   └── src/main/         # Kotlin source, resources, AndroidManifest
│   ├── build.gradle.kts
│   └── settings.gradle.kts
├── .gitignore
└── README.md                 # এই file
```

- Workflow শুধু তখনই চলে যখন `android/`-এর ভেতরে কিছু বদলায়
  (বা workflow file-টা নিজে বদলায়), অথবা Actions tab থেকে manually চালালে।
- Build environment: `ubuntu-latest`, JDK 17 (Temurin), Gradle 8.9
  (wrapper jar commit করা হয়নি বলে CI নিজে Gradle install করে)।
- Output: `clypzo-debug-apk` artifact (30 দিন থাকে), ভেতরে
  `android/app/build/outputs/apk/debug/*.apk`।


## Architecture (prompt phases 1-8)

```text
app/src/main/java/com/clypzo/app/
  ClypzoApp.kt
  MainActivity.kt
  di/AppContainer.kt
  data/model/MediaModels.kt
  data/remote/ApiService.kt, NetworkClient.kt, SampleCatalog.kt
  data/local/Entities.kt, Daos.kt, AppDatabase.kt, PreferencesManager.kt
  data/repository/MediaRepository.kt
  data/download/DownloadService.kt
  ui/theme/Color.kt, Theme.kt, Type.kt
  ui/components/MediaCards.kt, HeroBanner.kt
  ui/screens/home/HomeViewModel.kt, HomeScreen.kt
  ui/screens/search/SearchViewModel.kt, SearchScreen.kt
  ui/screens/detail/DetailViewModel.kt, DetailScreen.kt
  ui/player/PlayerViewModel.kt, PlayerGestureOverlay.kt, PlayerScreen.kt
```

Kotlin + Compose Material 3, MVVM + Repository, manual AppContainer DI,
Retrofit/Gson + existing Clypzo API client, Coil, Room/KSP, DataStore,
Media3 HLS/DASH/MP4, Navigation Compose dependency, GitHub Actions APK/AAB.
