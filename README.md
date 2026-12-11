<h1 align="center">GlassHome TV</h1>

<p align="center">
  <b>A Liquid Glass home screen for Android TV.</b><br>
  Free, ad-free launcher with a macOS-style dock, a frosted lock-screen clock, iOS-style icon looks,
  photo wallpapers and settings you change from the sofa. Light enough for a 1 GB TV.
</p>

<p align="center">
  <img src="docs/glassos/home.jpg" alt="GlassHome TV: the clock sits behind misty hills at sunrise, over a glass capsule dock with Prime Video focused" width="820">
</p>

<p align="center">
  <a href="https://github.com/smit-chavda6"><img src="https://github.com/smit-chavda6.png?size=160" alt="Smit Chavda" width="64"></a><br>
  Made by <a href="https://github.com/smit-chavda6"><b>Smit Chavda</b></a>
</p>

> GlassHome TV is a modified version of [jmarknavarro/glassOS-tv](https://github.com/jmarknavarro/glassOS-tv), which
> grew from [CleanYourTV](https://github.com/Gathin23/cleanyourtv). See [what's new](#whats-new-in-this-version).
> The app and its scripts keep the name glassOS-tv.

| Before (stock Google TV) | After (GlassHome TV) |
|---|---|
| ![Stock Google TV home with ad rows](docs/glassos/stock.png) | ![GlassHome TV home screen](docs/glassos/home.jpg) |

## What's new in this version

Added on top of the original glassOS-tv, and used daily on a Xiaomi Mi TV 4A:

| New | Turn it on or use it |
|---|---|
| **Depth wallpapers**: the clock sits behind mountains and trees | Home settings → Wallpaper, or [make your own from a photo](docs/DEPTH-WALLPAPERS.md) |
| **Now playing card** with controls, for music in the background | One command, see [docs/MUSIC.md](docs/MUSIC.md) |
| **Music mode**: full screen, flowing colours, synced lyrics, sleep timer | Opens after 25 s on Home while music plays; [docs/MUSIC.md](docs/MUSIC.md) |
| **Aerial video wallpaper**, up to 4K | Home settings → Wallpaper → Aerial (online) |
| **Capsule dock**: round icons, the focused one lifts and a streak of light crosses it | Home settings → Dock → Dock style → Capsule |
| **App name** over the dock, and **auto-hide** after 15 seconds | Home settings → Dock |
| **Big glass clock** on any wallpaper | Home settings → Clock → Clock style → Big glass |
| **Weather** beside the date | Home settings → Weather |
| **Memory pill**: free RAM, storage, Free up memory | Hold Up on the dock |
| **New line icons** for the top bar and menus | Always on |
| **PatchWall fix** for Xiaomi TVs that start it at power-on | [docs/TROUBLESHOOTING.md](docs/TROUBLESHOOTING.md) |

Open **Home settings** by holding OK on the Settings icon at the end of the dock.

## Features

- **Glass dock.** One row of square app icons in a translucent band, macOS style. Scrolls sideways when
  there are more apps than fit; Settings is always last. A single glass highlight follows your focus.
- **Lock-screen clock.** Big centred time and date in frosted, see-through type with a soft shadow, so it
  reads on dark and bright wallpapers alike.
- **Icon styles.** Original, **Dark**, **Clear** and **Tinted** (pick the tint colour), made on the TV
  from each app's own icon, plus optional glass edges on every icon.
- **Wallpapers.** Six built-in gradients, 14 photos (Earth from the Space Station, landscapes, cities),
  your own pictures, or **Change daily** for a new one each day. Changes crossfade smoothly.
- **Home settings on the TV.** Hold OK on the Settings icon: a floating panel opens over Home, and Home
  updates live behind it as you change icon size, spacing, dock height, clock size and thickness, date
  size and position, shadows, wallpaper, dimming, and app order and visibility.
- **Inputs and Wi-Fi.** Hold Up on the dock for Memory, Inputs (HDMI, AV, Live TV), Wi-Fi and Settings pills.
- **Depth wallpapers.** Four scenes where mountains and trees stand in front of the clock, iPhone
  lock-screen style, and its digits are frosted glass of the photo behind them (the method and scenes
  of [couch-tv](https://github.com/Seagey/couch-tv), MIT). The clock moves itself behind the skyline.
  Make your own from any photo with open sky: [docs/DEPTH-WALLPAPERS.md](docs/DEPTH-WALLPAPERS.md).
- **Aerial wallpaper (online).** Apple TV's aerial videos (the ones the Aerial Views screensaver
  shows) streamed behind Home: Space, Landscapes, Cities or Underwater, a new one every 1 to 30
  minutes, in 1080p, 1080p HEVC or 4K (max), the place's name in the corner. Next video from the remote: hold Down on the dock, or the
  Next video pill (hold Up). Plays only while Home is on screen; offline,
  today's photo shows. About 3–4 GB an hour while Home is showing.
- **Big glass clock (optional).** Home settings → Clock → Clock style → Big glass: the depth wallpapers'
  clock (large Antonio digits frosted from the picture behind them) on any wallpaper, Aerial included,
  where the frost follows the video.
- **Memory.** The Memory pill shows free RAM; it opens RAM and storage use and **Free up memory**, which
  ends idle background apps and says how much it freed.
- **Weather (optional).** Temperature and a symbol beside the date, updated hourly from Open-Meteo, for
  the place your internet connection is in. Off until you turn it on in Home settings.
- **Lightweight.** About 390 KB. It goes online only for what you use: Weather, the Aerial wallpaper, and
  lyrics in music mode.

<p align="center">
  <img src="docs/glassos/panel.jpg" alt="Home settings panel floating on the right with Home visible behind it" width="410">
  <img src="docs/glassos/inputs.jpg" alt="Inputs menu under the Inputs pill listing HDMI 1, HDMI 2, HDMI 3 and AV" width="410">
</p>

<p align="center">
  <img src="docs/glassos/memory.jpg" alt="Memory menu showing free RAM and storage, with Free up memory selected" width="820">
</p>

<p align="center">
  <img src="docs/glassos/icon-styles.png" alt="The same dock icons in the Original, Dark, Clear and Tinted styles" width="820">
</p>

## Install with Claude Code

This repo is also a Claude Code plugin. In Claude Code, on a computer on the same Wi-Fi as the TV:

```
/plugin marketplace add smit-chavda6/glasshome-tv
/plugin install glassos-tv@glassos-tv
```

Then run `/glassos-tv:install 192.168.1.50` (your TV's IP). It clones this repo to `~/glassOS-tv` if
needed, checks the build tools, builds and installs the launcher, and checks the result with screenshots
from the TV. The plugin also has `/glassos-tv:debloat`, `/glassos-tv:wallpapers` and `/glassos-tv:check`.
Do step 1 below on the TV first.

## Install

First get this repo: `git clone https://github.com/smit-chavda6/glasshome-tv.git`, then `cd glasshome-tv`.

You need a computer on the same Wi-Fi as the TV, with Python 3, JDK 17 and the Android SDK
(`platforms;android-34`, `build-tools;34.0.0`). On Windows, installing Android Studio gives you the last two.
On macOS:

```bash
brew install openjdk@17 && brew install --cask android-commandlinetools
```

1. On the TV: **Settings → System → About**, press OK on **Build** 7 times, then turn on
   **Developer options → USB debugging** (and Network/Wireless debugging if your TV has it).
2. Set up the ADB client (no `adb` binary needed):

   ```bash
   python3 -m venv tools/venv && tools/venv/bin/pip install -r tools/requirements.txt
   ```

   On Windows (PowerShell):

   ```powershell
   python -m venv tools\venv; tools\venv\Scripts\pip install -r tools\requirements.txt
   ```

3. Build, install and make it the home screen (accept the "Allow USB debugging?" prompt on the TV):

   ```bash
   TV_HOST=192.168.1.50 launcher/build-and-install.sh
   ```

   On Windows (PowerShell):

   ```powershell
   powershell -ExecutionPolicy Bypass -File launcher\build-and-install.ps1 -TvHost 192.168.1.50
   ```

   On Google TV, the setup wizard also claims Home; see
   [docs/TROUBLESHOOTING.md](docs/TROUBLESHOOTING.md) before disabling it, because it can own your
   saved Wi-Fi network.

4. Optional, the photo wallpapers:

   ```bash
   TV_HOST=192.168.1.50 tools/push-wallpapers.sh
   ```

   On Windows, run this one in Git Bash.

5. Optional, the Now playing card and music mode: give the one permission they need, see
   [docs/MUSIC.md](docs/MUSIC.md).

When you're done, turn USB debugging off again and revoke the authorisations: port 5555 is plaintext.

### Debloat (optional)

This project keeps CleanYourTV's debloat tooling: back up, disable telemetry and ad rows in small
batches, and restore with one script. See [docs/CLEANYOURTV.md](docs/CLEANYOURTV.md) and the
159 TV lists in [examples/](examples), one per model, including
[examples/xiaomi-mitv-axfu0](examples/xiaomi-mitv-axfu0/debloat.txt). Nothing is uninstalled.

## Using it

| On the remote | Does |
|---|---|
| Left / Right on the dock | Move between apps (the dock scrolls) |
| OK | Open the app |
| Up on the dock, with music playing | Now playing card's buttons |
| Hold Up on the dock | Show the Memory, Inputs, USB, Wi-Fi and Settings pills |
| Hold Down on the dock | Next Aerial video, when that wallpaper is on |
| OK on Settings (last icon) | TV settings |
| **Hold OK on Settings** | **Home settings** panel |
| Home | Back to the first app |

In Home settings: Left/Right change a value, OK switches it, and in the app list OK picks an app up,
Up/Down moves it, OK drops it, Right hides or shows it.

### Your own wallpapers

Drop a 1920×1080 JPEG into `wallpapers/` and push it. The file name becomes its name in the list
(`tahoe_day.jpg` shows as "Tahoe Day"):

```bash
TV_HOST=192.168.1.50 tools/push-wallpapers.sh wallpapers/tahoe_day.jpg
```

To put the clock **behind** the scenery, follow [docs/DEPTH-WALLPAPERS.md](docs/DEPTH-WALLPAPERS.md): one command
turns a photo with open sky into a depth wallpaper. You can send yours in too.

## Tested on

| TV | OS | Notes |
|---|---|---|
| Xiaomi MiTV-AXFU0 (arctictale, Amlogic, 1 GB) | Google TV 14 | Everything above; setup-wizard and Wi-Fi notes in the debloat list |
| Xiaomi Mi TV 4A (MiTV-MOOQ1) | Android TV 10 | Everything new in this version; PatchWall notes in troubleshooting |

It should work on most Android TV and Google TV sets (Xiaomi, TCL, Hisense, Sony, Philips, Nvidia
Shield). Not on Samsung Tizen, LG webOS or Fire TV. Tried it on another TV? Open an issue or PR with your
model.

## Author

GlassHome TV is developed by **[Smit Chavda](https://github.com/smit-chavda6)**. Questions, ideas, a depth
wallpaper to share, or a TV to add to the list? Open an
[issue](https://github.com/smit-chavda6/glasshome-tv/issues) or a pull request.

## Credits

- The original [glassOS-tv](https://github.com/jmarknavarro/glassOS-tv) by jmarknavarro (MIT).
- Built on [CleanYourTV](https://github.com/Gathin23/cleanyourtv) by Gathin (MIT): the debloat tools and
  the launcher this project grew from.
- Typeface: [Outfit](https://fonts.google.com/specimen/Outfit), SIL Open Font License
  ([launcher/FONT-LICENSE-OFL.txt](launcher/FONT-LICENSE-OFL.txt)), and
  [Antonio](https://fonts.google.com/specimen/Antonio) for the big clock, also OFL
  ([launcher/FONT-LICENSE-ANTONIO-OFL.txt](launcher/FONT-LICENSE-ANTONIO-OFL.txt)).
- Depth wallpapers: method, code and the four scenes from [couch-tv](https://github.com/Seagey/couch-tv) by
  Seagey (MIT).
- Lyrics: [LRCLIB](https://lrclib.net). Weather: [Open-Meteo](https://open-meteo.com), with the place from
  [geojs.io](https://www.geojs.io). Aerial videos are streamed from Apple's servers and belong to Apple; none
  are in this repo.
- Wallpapers: NASA (public domain) and Wikimedia Commons photographers (Creative Commons). Names and
  licences in [wallpapers/CREDITS.md](wallpapers/CREDITS.md); keep that file with the pictures.
- Inspired by Apple's Liquid Glass design. glassOS-tv is an independent project, not affiliated with or
  endorsed by Apple or Google.

## License

MIT, see [LICENSE](LICENSE). The wallpaper photos keep their own licences.
