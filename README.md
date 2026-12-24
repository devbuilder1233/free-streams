# Free Stream (Vela)

**Free Stream** (previously Vela) is an Android streaming client that is compatible with **CloudStream repositories and `.cs3` extensions**, built with Jetpack Compose and Material 3. It runs on phones, Android TV, Fire TV, and AOSP TV boxes such as the X96Q.

**Website:** https://devbuilder1233.github.io/free-streams/ — **Download:** [release APK](https://github.com/devbuilder1233/free-streams/releases/download/v1.1.3/free-stream-1.1.3.apk)

## Features

- **CloudStream repositories & extensions**
  - Preconfigured with only the official CloudStream extensions repository (`https://raw.githubusercontent.com/recloudstream/extensions/master/repo.json`).
  - Add your own repositories (repo.json URL or `cloudstreamrepo://` address), refresh the catalog, and install/update/uninstall/enable extensions — or sideload a local `.cs3` file.
  - Extension providers add their own Home rows of movies and series and appear in Search; Home refreshes automatically when you install or enable an extension.
  - Downloads are verified with SHA-256 (`fileHash`), plugins are loaded in a `PathClassLoader` with a real `manifest.json`, and a broken extension is isolated so it cannot crash the app.
  - Sideload a local `.cs3` file from device storage (with manifest validation), and open extension-provided settings screens when the plugin exposes one.
  - Extension updates can be checked and applied automatically (off by default; enable in Settings).
- **Built-in public-domain provider**
  - Internet Archive (archive.org) home rows, search, details, MP4 streams and sidecar subtitles. No third-party repo is required to start browsing legally.
- **Streaming player**
  - Media3 ExoPlayer with HLS, DASH and progressive playback, custom Compose controls, D-pad support, resume position, next episode, speed picker (0.25x–3x), aspect ratio modes (Fit / Zoom / Fill), and error recovery.
  - Picture-in-Picture (button on Android 8+, automatic on Android 12+ when leaving the app), external player handoff, audio-track selection for multi-audio sources, and in-player source/mirror switching.
  - Touch gestures: double-tap play/pause, swipe up/down on the left half for brightness, on the right half for volume, plus a restart-from-beginning button.
  - Subtitle size (Small–Extra large) and style (Outline / Box / Plain) options.
- **Offline downloads**
  - Progressive (HTTP range resume) and HLS downloads (master/media playlists, AES-128 decryption, `EXT-X-MAP` init segments, separate audio renditions) via a foreground WorkManager worker with progress notifications.
  - Completed downloads play offline from local storage, with saved subtitles.
  - DASH and live HLS streams are intentionally not downloadable.
- **Subtitles**
  - Provider-supplied subtitle candidates, auto-selection of your preferred language.
  - Optional OpenSubtitles REST API search/download using your own API key.
  - SRT → WebVTT conversion, sidecar `.vtt` files for offline downloads, and local subtitle import from device storage.
- **Library & backup**
  - Watchlist and watch history are stored locally; **Settings → Library & Backup** exports them to a JSON file and merges imports from another device.
  - Home can be filtered by provider, and search supports per-provider chips and recent searches.
- **Automatic updates (opt-in)**
  - Off by default to save data and battery; enable **Auto-update extensions** and **Auto-check for app updates** under **Settings → Extensions** / **App Updates**.
  - Extensions: periodic background maintenance (`MaintenanceWorker`, every 12 h on network) refreshes repositories and updates installed extensions when enabled.
  - App: self-hosted update manifest with SHA-256 verification, download, and system installer launch. Android always requires the user to confirm installation.
- **Parental controls**
  - 4-digit PIN (salted PBKDF2-HMAC-SHA256, never stored in plain text), optional Settings lock, app lock on relaunch, Kids Mode, hide adult content, blocked keywords, and blocked providers.
- **TV-first details**
  - Leanback launcher entry + TV banner, D-pad focus rings and scaling on cards, `NavigationRail` on TV / `NavigationBar` on phones, and hardware key support (D-pad, Enter, Back, Media keys).
  - Dark mode is the default on fresh installs; switch between System, Dark and Light in **Settings → Appearance**.

## Legal notice

Free Stream does **not** host, bundle, or link to any copyrighted content or piracy repositories. The only bundled provider indexes publicly available items on archive.org. Only the official CloudStream extensions repository is preconfigured; extensions and repositories you add yourself are your own responsibility, and extensions run third-party code with Free Stream's network access — only install what you trust. Free Stream does not bypass DRM. Because the app links the open-source CloudStream library, it is distributed under **GPL-3.0**.

## Building

Requirements: JDK 17+ (Android Studio's JBR works) and Android SDK with platform 37.

`local.properties` (use forward slashes):

```properties
sdk.dir=C:/Users/you/AppData/Local/Android/Sdk
```

Build a debug APK:

```bash
./gradlew :app:assembleDebug
```

Output: `app/build/outputs/apk/debug/app-debug.apk` (package `com.vela.stream.debug`).

A prebuilt debug APK is committed at [`dist/free-stream-debug.apk`](dist/free-stream-debug.apk) for direct sideloading (enable "Install unknown apps" on the device). A signed release build (`com.vela.stream`, version 1.1.3) is at [`dist/free-stream-1.1.3.apk`](dist/free-stream-1.1.3.apk) and attached to the GitHub release. Both are signed with the local keystore created for the 1.1.0 release (`vela-release.jks`, not committed) — keep that keystore safe if you plan to ship updates, since Android only installs updates signed by the same key.

Release build signing is read from environment variables `VELA_KEYSTORE`, `VELA_STORE_PASSWORD`, `VELA_KEY_ALIAS`, `VELA_KEY_PASSWORD` (or pass `-Pvela.updateManifestUrl=https://.../vela-update.json` to bake in a default update manifest URL).

## App update manifest

The manifest is hosted in this repo at [`update/vela-update.json`](update/vela-update.json) and its raw URL is baked into every build via `vela.updateManifestUrl` in `gradle.properties`, so manual update checks work out of the box (automatic checks are opt-in in **Settings → App Updates**). Users can still override it in **Settings → App Updates → Update manifest URL**, or pass `-Pvela.updateManifestUrl=...` at build time.

Manifest format:

```json
{
  "versionCode": 5,
  "versionName": "1.1.3",
  "apkUrl": "https://example.com/vela/vela-1.1.3.apk",
  "sha256": "<64-char hex sha256 of the apk>",
  "changelog": "What's new in 1.1.3",
  "minSdk": 23,
  "mandatory": false
}
```

When `versionCode` is higher than the installed build, Free Stream shows an update banner, downloads the APK to its cache, verifies the SHA-256, and launches the system installer via `FileProvider`. On Android 8+ the user may first need to allow "Install unknown apps" for Free Stream. Installation confirmation is always required by Android.

To publish an update: bump `versionCode`/`versionName` in `app/build.gradle.kts`, build `:app:assembleRelease`, upload the new APK to a GitHub release, then update `versionCode`, `versionName`, `apkUrl`, `sha256` and `changelog` in `update/vela-update.json` and push to `main`.

## CloudStream extension notes

- Supported artifacts: `.cs3` plugins listed in a repo's `plugins.json` (declared through `pluginLists` in `repo.json`). Legacy `.jar` entries are shown but marked not installable.
- Plugin loading mirrors CloudStream: `PathClassLoader`, `manifest.json` from the plugin resources, `BasePlugin`/`Plugin` instantiation and `load(context)`. A small `Plugin` shim is included because the CloudStream library AAR does not ship that class.
- `ExtractorLinkType.TORRENT` / `MAGNET` links are skipped. `M3U8` links are treated as HLS, `DASH` as DASH, everything else as progressive video.
- Extension code is third-party code. Each provider call is wrapped so failures surface as per-provider errors rather than crashes.

## Downloads

- Save location: `Android/data/<package>/files/Movies/downloads` (falls back to internal `files/downloads`), one folder per download.
- Progressive downloads resume from `.part` files using HTTP Range.
- HLS downloads select the highest variant at or below **Settings → Downloads → Maximum download quality**, decrypt AES-128 segments to local files, and rewrite playlists to local relative URIs. Live playlists (no `ENDLIST`) and `EXT-X-BYTERANGE` playlists are rejected.
- Subtitles are fetched automatically when **Auto-download subtitles** is on: preferred-language extension subtitle first, then OpenSubtitles if an API key is configured.

## Subtitles

- OpenSubtitles requires a free API key from opensubtitles.com, entered under **Settings → Playback & Subtitles**.
- The player lets you switch provider subtitles, search OpenSubtitles, import a subtitle file from device storage, or turn subtitles off.

## Parental controls

Set up a PIN under **Settings → Parental Controls**. Options:

- **Enable parental controls** – master switch for all filters and locks.
- **Lock Settings with PIN** – requires the PIN for Settings, Extensions & Repositories, Parental Controls, and playback from the source picker; also locks the app when it returns from the background (cold start always locks).
- **Kids mode** – enables protection, hides adult content, and locks the app on relaunch.
- **Hide adult content** – hides NSFW-typed providers, adult keywords and TV-MA/18+ rated titles.
- **Blocked keywords / blocked providers** – filtered from Home, Search, My List, History and Details.

## Project layout

```
app/src/main/java/com/vela/stream/
  core/         models, preferences, library store, AppContainer (manual DI)
  provider/     MediaProvider, Internet Archive provider
  provider/cs/  repo manager, CloudStream runtime + provider bridge
  download/     download store, engine (progressive + HLS/AES), worker, notifications
  subtitle/     subtitle manager (provider + OpenSubtitles + SRT→VTT)
  update/       app update manifest, download, installer
  parental/     PIN hashing and content filtering
  player/       PlayerActivity + Compose player UI
  work/         periodic maintenance worker
  ui/           ViewModel, theme, components, screens
```

## Known limitations

- Android requires user confirmation for app installation; "automatic" app updates stop at the system installer prompt.
- DASH streams and live HLS streams cannot be downloaded.
- Trakt/MyAnimeList sync is not implemented; library backup is manual JSON export/import.
- Some CloudStream extensions rely on CloudStream-specific UI hooks or legacy APIs that cannot be supported in a standalone client; failing providers show an error instead of crashing.
