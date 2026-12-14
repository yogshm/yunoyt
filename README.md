<div align="center">

<br/>

<h1>GYTube</h1>

### Fast, Ad-Free YouTube & Built-In YouTube Music Client for Android (120Hz Jetpack Compose)

<br/>

[![Latest release](https://img.shields.io/github/v/release/yogshm/yunoyt?style=for-the-badge&labelColor=0d1117&color=FF0033)](https://github.com/yogshm/yunoyt/releases)
[![Build Status](https://img.shields.io/github/actions/workflow/status/yogshm/yunoyt/build.yml?style=for-the-badge&labelColor=0d1117)](https://github.com/yogshm/yunoyt/actions)
[![License](https://img.shields.io/github/license/yogshm/yunoyt?style=for-the-badge&labelColor=0d1117)](https://github.com/yogshm/yunoyt/blob/main/LICENSE)

<br/>

[**Download**](#download) · [**Video Features**](#video-features) · [**Music Mode**](#music-mode) · [**UI & Sync**](#ui-sync) · [**Building**](#building) · [**Disclaimer**](#disclaimer)

<br/>

</div>

> [!IMPORTANT]
> **GYTube** is an independent open-source client (evolved from Yuno, retaining the existing internal package ID so updates install cleanly in-place without wiping your signed-in account, watch history, queue, or settings). It is **not** affiliated with, endorsed by, or connected to YouTube or Google LLC in any way.

---

<h1><a id="features"></a>Features</h1>

<table>
  <tr>
    <td width="50%" valign="top">

#### <a id="video-features"></a>Video Engine & Pro Player UI
- **Dual-Layer 1080p/4K Streaming Engine:** Combines **NewTube `sabr-media3` (`com.yuno.engine`)** native SABR playback + **Smart Route Memory** (`RouteMemory`) + bounded preload with the untouched **official `NewPipeExtractor v0.26.5` / `OkHttp` fallback** on **AndroidX Media3 `1.10.1`**.
- **Most Replayed Heatmap, Chapters & Filmstrip Scrubbing:** Cubic Bezier Most Replayed intensity wave, segmented chapter gaps with live active chapter pill, floating scrub thumbnail preview, and drag-up **storyboard filmstrip** frame-accurate seeking.
- **Fullscreen Right-Hand Side Panels:** Open **Comments**, **Description**, **Chapters**, or **Queue** cleanly beside landscape video without leaving fullscreen, plus a translucent bottom-right **"More videos"** drawer with filter chips.
- **8× Pinch-to-Zoom & Clamped Pan:** Three-state zoom (`Original 1.0×` → magnetic haptic snap to `Zoomed to fill` → free `8.0×` zoom & clamped pan) with a sleek auto-fading Zoom HUD pill.
- **VLC-Smooth Brightness & Volume Gestures:** Continuous zero-step vertical drags with live HUD percentages — **0%–150% Ultra Brightness** (screen + HDR headroom lift) and **0%–200% Ultra Volume** (`LoudnessEnhancer` safe gain boost).
- **Premium Controls & SponsorBlock:** Speed **`0.25×`–`4.0×`** + 2× long-press hold, **In-Player Screen Lock**, **Audio Track picker & Original Audio Lock** (prevents silent AI auto-dubs), **Stable Volume**, **Sleep Timer** (`10m`–`60m` / `End of video` with fade-out), **SponsorBlock**, and **Jump Ahead** pill.

#### Floating Mini Player, Queue & Autoplay
- **Floating 16:9 Video Mini Player:** Elevated corner-snapping floating card with red progress seam & thumb, two-finger **pinch-to-resize** (`55%`–`85%`), auto-hiding tap overlay, swipe-to-dismiss, and **single-owner `VideoSurface`** handoff across Mini Player, Portrait, and Fullscreen (zero Adreno surface freezes).
- **Play Next & Interactive Queue:** `Play next in queue` and `Add to queue` across overflow menus, shared across both Video and Music playback.
- **YouTube Autoplay & Up Next:** 3-tier server recommendation resolver with anti-loop session tracking, 5-second interactive **Up Next** countdown card, quick Autoplay toggle pill, and background/lock-screen advance.

    </td>
    <td width="50%" valign="top">

#### <a id="music-mode"></a>Built-In GYTube Music Mode (`WEB_REMIX`)
- **BitChord-Inspired Full-Screen Player & Mini Bar:** Smooth interactive swipe-down minimize sheet (`MusicPlayerSheet`), floating `FrostedSurface` compact **`MusicMiniPlayer`** docked above the bottom bar in Song mode, **`1200×1200`** sharp square artwork with play/pause spring physics, horizontal swipe-to-skip cover gestures, and breathing ambient palette gradients (`ArtworkPalette` + `MusicBackdrop`).
- **3-Tab Expandable Player Drawer (`UP NEXT` | `LYRICS` | `RELATED`):**
  - **`UP NEXT`:** Unified `skipToNextSong` / `skipToPreviousSong` / `jumpToQueueIndex`, Shuffle & Repeat (`Off` / `All` / `One`), infinite **`RDAMVM` Radio**, swipe-right **Play next**, swipe-left **Remove with UNDO**, and long-press **multi-select** (batch *Add to playlist* / *Remove*).
  - **`LYRICS`:** Multi-provider **word-synced karaoke lyrics** (**BetterLyrics** TTML, **LyricsPlus**, **LRCLIB**, and YouTube Music timed lyrics) with tap-to-seek, duet alignment, shareable lyric card generator (`LyricCardGenerator`), and on-device **ML Kit** line translation.
  - **`RELATED`:** Similar songs, recommended albums/playlists, and *About the artist*.
- **Synced YouTube Music Playlist & Library Manager:** Full `WEB_REMIX` CRUD for signed-in accounts (`Create`, `Rename`, `Delete`, single/batch `Add to playlist`, swipe-to-remove with **UNDO**, live song reordering, **Save to Library**, and pinned playlists) — **100% cloud-synced with zero local file scanning**.
- **Music Search Power Pack:** Segmented **`YouTube Music | Your Library`** toggle, category chips (`All`, `Songs`, `Videos`, `Albums`, `Artists`, `Playlists`), and swipe-right (**Play next**) / swipe-left (**Add to queue**) on every song row.
- **Gapless Lookahead, Equal-Power Crossfade & 5-Band EQ:** Pre-resolves next 2 tracks + cover art, **`0ms` native gapless** or **`1s`–`12s` dual-ExoPlayer `cos`/`sin` crossfade**, **`100 MB` audio cache**, Float32 sink, **Skip Silence**, **5-band Equalizer + Bass Boost**, and instant **`Song | Video`** switch at exact playback position.

#### <a id="ui-sync"></a>Home, Watch History Sync, Deep Links & UX
- **Clean 120Hz YouTube UI:** Crisp GYTube adaptive vector + monochrome Android 13+ themed icon, single-header **Home** recommendations & real InnerTube chips, **Subscriptions**, **Shorts** (with Clear Screen & `0 min` toggle), **Library**, **True AMOLED Black (`#000000`)**, and **tap-active-tab scroll-to-top** (pops nested Music routes or smoothly scrolls back to top).
- **Full Watch History Sync:** Date-grouped **Today / Yesterday / Older** `FEhistory` parser (`lockupViewModel` + `videoRenderer` + Shorts shelf), watched-progress red bars, live watchtime sync (`stats/playback` + `stats/watchtime`), infinite scroll, search-within-history, and delete item / pause history.
- **Open YouTube Links by Default:** Deep-link routing for `youtube.com`, `m.youtube.com`, `music.youtube.com`, and `youtu.be` (`/watch?t=`, `/shorts/`, `/live/`, `/playlist?list=`, `/@handle`, `/channel/`) with system verification shortcut in Settings.

    </td>
  </tr>
</table>

---

<div align="center">

<h1><a id="download"></a>Download</h1>

**[Yuno.apk](https://github.com/yogshm/yunoyt/releases/latest/download/Yuno.apk)** — latest signed release APK (installs **GYTube** and updates in-place).  
Also available under [**GitHub Releases**](https://github.com/yogshm/yunoyt/releases) (`Yuno.apk`, `app-release.apk`, and `app-debug.apk`).  
Releases keep the same internal application ID and persistent release keystore so newer versions upgrade directly over your existing installation without losing your signed-in session, watch history, queue, or settings.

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
./gradlew assembleRelease    # app/build/outputs/apk/release/app-release.apk (R8-minified)
```

Key directories:
- `app/src/main/java/com/yuno/` — Core video UI, Media3 `PlaybackService`, `QueueManager`, `VideoSurface` handoff, feeds, Watch History, Shorts, Settings, and deep-link routing
- `app/src/main/java/com/yuno/engine/` — Lightweight `sabr-media3` SABR streaming engine & smart `RouteMemory`
- `app/src/main/java/com/yuno/music/` — YouTube Music `WEB_REMIX` API, BitChord-inspired Player & Mini Player, synced playlist CRUD, synced lyrics + lyric card share, 5-band EQ, `100 MB` audio cache, gapless lookahead, and equal-power crossfade

</div>

---

<div align="center">

<h2>Credits & Inspirations</h2>

- [danielkanan/Yuno](https://github.com/danielkanan/Yuno): Original Yuno codebase & `NewPipeExtractor` video extraction core (`GPL-3.0`)
- [aleixrodriala/newtube](https://github.com/aleixrodriala/newtube): MIT-licensed `sabr-media3` SABR streaming & smart route memory
- [BitChord](https://github.com/kushagrasinghx/BitChord): Inspiration for Music Player visuals, synced lyrics karaoke sweep, and equal-power crossfade patterns
- [NewPipeExtractor](https://github.com/TeamNewPipe/NewPipeExtractor): YouTube stream extraction (`GPL-3.0`)
- [AndroidX Media3](https://github.com/androidx/media): ExoPlayer, MediaSession, and AudioSink playback engine
- [SponsorBlock](https://sponsor.ajay.app): Crowd-sourced sponsor segments (`CC BY-NC-SA 4.0`)
- [LRCLIB](https://lrclib.net) · BetterLyrics · LyricsPlus: Synced lyrics metadata providers

<h1><a id="disclaimer"></a>Disclaimer</h1>

GYTube is an independent, sideloaded **YouTube & YouTube Music client**. It is **not** associated with Google LLC, YouTube, or any of their services, and is not distributed through the Google Play Store.

* **No hosting:** GYTube does not host media; it streams directly from YouTube via [NewPipeExtractor](https://github.com/TeamNewPipe/NewPipeExtractor) and YouTube's playback endpoints.
* **Your responsibility:** Use at your own discretion in accordance with applicable terms and local laws.
* **SponsorBlock** data is `CC BY-NC-SA 4.0` ([SponsorBlock](https://sponsor.ajay.app)); non-commercial use only.
* **Copyleft:** Licensed under **GPL-3.0**. See [LICENSE](LICENSE).

</div>
