<div align="center">

<br/>
<br/>

<img src="app/src/main/res/drawable-nodpi/wordmark.png" alt="Yuno" width="240" />

<hr />

### Ad-free YouTube & Built-in YouTube Music client for Android (120Hz Jetpack Compose)

<br/>

[![Latest release](https://img.shields.io/github/v/release/yogshm/yunoyt?style=for-the-badge&labelColor=0d1117)](https://github.com/yogshm/yunoyt/releases)
[![Build Status](https://img.shields.io/github/actions/workflow/status/yogshm/yunoyt/build.yml?style=for-the-badge&labelColor=0d1117)](https://github.com/yogshm/yunoyt/actions)
[![License](https://img.shields.io/github/license/yogshm/yunoyt?style=for-the-badge&labelColor=0d1117)](https://github.com/yogshm/yunoyt/blob/main/LICENSE)

<br/>

[**Download**](#download) · [**Features**](#features) · [**Music Mode**](#music-mode) · [**Building**](#building) · [**Disclaimer**](#disclaimer)

<br/>

</div>

> [!IMPORTANT]
> Yuno is an independent client and is not affiliated with, endorsed by, or connected to YouTube or Google in any way. Use at your own discretion.

---

<h1><a id="features"></a>Features</h1>

<table>
  <tr>
    <td width="50%" valign="top">

#### Video Player & Gestures
- **Up to 1080p adaptive DASH playback** via `NewPipeExtractor v0.26.5` & AndroidX Media3 `1.10.1` (`OkHttp` HTTP/2 connection pool + fast-start buffering).
- **8× Pinch-to-Zoom & Clamped Pan:** Smooth 3-state zoom (`Original 1.0x` → magnetic haptic snap to `Zoomed to fill` → free `8.0×` zoom & clamped pan) with a sleek auto-fading Zoom HUD pill.
- **VLC-Smooth Brightness & Volume Gestures:** Continuous zero-step vertical drags with live HUD percentages — **0%–150% Ultra Brightness** (screen + HDR headroom + real-time contrast lift) and **0%–200% Ultra Volume** (`LoudnessEnhancer` safe gain boost).
- **In-Player Screen Lock:** Blocks accidental taps, seeks, swipes, and pinches; tap anywhere for `"Tap to unlock"`.
- **Premium Controls:** Speed **`0.25×`–`4.0×`** + 2× long-press hold, **Mute + Auto-Captions**, **Audio Track picker & Original Audio Lock** (prevents silent AI auto-dubbing), **Stable Volume**, **Sleep Timer** (`10m`–`60m` / `End of video` with 2s fade-out), **SponsorBlock** + **Jump Ahead** pill.
- **Fullscreen "More videos" Drawer:** Bottom-right pill & swipe-up drawer with live YouTube filter chips and horizontal video carousel.

#### Floating Mini Player, Queue & Autoplay
- **YouTube Floating Mini Player:** Elevated 16:9 card with red progress seam & thumb, free drag + safe corner snapping, two-finger **pinch-to-resize** (`55%`–`85%`), auto-hiding tap overlay (`X`, Expand, Play/Pause, Next/Previous), swipe-to-dismiss, and **single-owner `VideoSurface`** handoff (zero freezes across Mini Player, Portrait, and Fullscreen).
- **Play Next & Queue Management:** `Play next in queue` and `Add to queue` in every `⋮` overflow menu, plus an interactive **Queue** sheet and fullscreen drawer with drag/reorder, removal, and live count badge.
- **YouTube Autoplay & Up Next:** 3-tier recommendation resolver with anti-loop protection, 5-second interactive foreground **Up Next** countdown card, top-bar Autoplay toggle pill, and automatic background/lock-screen playback.

    </td>
    <td width="50%" valign="top">

#### <a id="music-mode"></a>Built-In YouTube Music Mode
- **Dedicated Music Tab (`WEB_REMIX`):** Quick Picks multi-row track grid, dynamic Mood & Genre filter chips, Listen Again / New Releases / Albums / Artists shelves, Music Search (`Songs`, `Videos`, `Albums`, `Artists`, `Playlists`), and infinite **`RDAMVM` Radio**.
- **Apple Music-Inspired Now Playing Screen:** Animated 120Hz ambient gradients (`ArtworkPalette`), `1080×1080` 1:1 square cover with play/pause spring scale, Shuffle & Repeat (`Off` / `All` / `One`), codec badge (`OPUS`/`AAC`), and an instant **`Song | Video`** toggle at the exact millisecond.
- **Synced Word-Level Lyrics & Translation:** Multi-provider lookup (**BetterLyrics** TTML, **LyricsPlus**, **LRCLIB**, and YouTube Music timed/plain lyrics) with 120Hz karaoke word sweep, duet alignment, tap-to-seek, manual search/retry, and on-device **ML Kit** line translation.
- **Gapless Lookahead, Equal-Power Crossfade & 5-Band EQ:** Pre-resolves the next 2 tracks + square artwork in advance, supports **0ms native Media3 gapless playback** (`Off`) or **`1s`–`12s` dual-ExoPlayer equal-power (`cos`/`sin`) crossfade**, dedicated **`100 MB` audio cache**, Float32 audio sink, **Skip Silence**, separate **Wi-Fi / Mobile quality tiers**, and a **5-band Equalizer + Bass Boost** with presets.

#### UI, Feeds, Deep Links & Privacy
- **Late-2026 YouTube UI & 120Hz Smoothness:** Single-header Home recommendations & real InnerTube filter chips, **Subscriptions**, **Shorts** (with Clear Screen mode & `0 min` kill-switch), **Library**, lightweight `FrostedSurface` chrome (no heavy blur passes), and **True AMOLED Black (`#000000`)** theme.
- **Open YouTube Links by Default:** Deep-link routing for `youtube.com`, `m.youtube.com`, `music.youtube.com`, and `youtu.be` (`/watch?t=`, `/shorts/`, `/live/`, `/playlist?list=`, `/@handle`, `/channel/`) with system verification shortcut in Settings.
- **Optional Google Sign-In:** Encrypted session cookies (`Android Keystore`), full library/history/playlist/comment sync, and persistent-keystore GitHub Releases updates.

    </td>
  </tr>
</table>

---

<div align="center">

<h1><a id="download"></a>Download</h1>

**[Yuno.apk](https://github.com/yogshm/yunoyt/releases/latest/download/Yuno.apk)** — latest signed release APK.  
Also available under [**GitHub Releases**](https://github.com/yogshm/yunoyt/releases) (`Yuno.apk`, `app-release.apk`, and `app-debug.apk`).  
Releases are signed persistently so newer versions update in-place over your existing install while keeping your account and settings intact.

</div>

---

<div align="center">

<h1><a id="building"></a>Building</h1>

Requires **JDK 17+** (CI uses Temurin JDK 21) and Android SDK (`compileSdk = android-37.0`, `targetSdk = 36`, `minSdk = 26`).

```powershell
# Windows PowerShell
$env:JAVA_HOME = "C:\Program Files\Eclipse Adoptium\jdk-21"
$env:ANDROID_HOME = "$env:LOCALAPPDATA\Android\Sdk"
.\gradlew.bat assembleDebug assembleRelease --console=plain
```

```sh
# Linux / macOS
./gradlew assembleDebug      # app/build/outputs/apk/debug/app-debug.apk
./gradlew assembleRelease    # R8-minified, resource-shrunk APK
```

Key directories:
- `app/src/main/java/com/yuno/` — Core video engine, Media3 `PlaybackService`, player UI, feeds, Shorts, settings, and deep-link routing
- `app/src/main/java/com/yuno/music/` — YouTube Music `WEB_REMIX` API, Music Home/Player UI, synced lyrics, 5-band EQ, 100 MB audio cache, gapless lookahead, and crossfade controller

</div>

---

<div align="center">

<h2>Credits & Inspirations</h2>

- [danielkanan/Yuno](https://github.com/danielkanan/Yuno): Original Yuno codebase & video extraction core (`GPL-3.0`)
- [BitChord](https://github.com/kushagrasinghx/BitChord): Inspiration for Music Player visuals, synced lyrics sweep, and equal-power crossfade patterns
- [NewPipeExtractor](https://github.com/TeamNewPipe/NewPipeExtractor): YouTube stream extraction (`GPL-3.0`)
- [AndroidX Media3](https://github.com/androidx/media): ExoPlayer, MediaSession, and AudioSink playback engine
- [SponsorBlock](https://sponsor.ajay.app): Crowd-sourced sponsor segments (`CC BY-NC-SA 4.0`)
- [LRCLIB](https://lrclib.net) · BetterLyrics · LyricsPlus: Synced lyrics metadata providers

<h1><a id="disclaimer"></a>Disclaimer</h1>

Yuno is an independent, sideloaded **YouTube & YouTube Music client**. It is **not** associated with Google LLC, YouTube, or any of their services, and is not distributed through the Google Play Store.

* **No hosting:** Yuno does not host media; it streams directly from YouTube via [NewPipeExtractor](https://github.com/TeamNewPipe/NewPipeExtractor).
* **Your responsibility:** Use at your own discretion in accordance with applicable terms and local laws.
* **SponsorBlock** data is `CC BY-NC-SA 4.0` ([SponsorBlock](https://sponsor.ajay.app)); non-commercial use only.
* **Copyleft:** Licensed under **GPL-3.0**. See [LICENSE](LICENSE).

</div>
