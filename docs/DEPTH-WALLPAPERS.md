# Make your own depth wallpaper

On a depth wallpaper the clock sits **behind** the mountains, trees or buildings and in front of the sky,
like an iPhone lock screen. You can make one from your own photo with one command. Everything runs on your
computer: the photo is not uploaded, and its location and camera data are not copied.

![The three files of a depth wallpaper: the photo, the frosted copy, and the cut-out over magenta](glassos/depth-layers.jpg)

A depth wallpaper is three files with the same name:

| File | What it is |
|---|---|
| `depth_valley.jpg` | The photo, 1920×1080 |
| `depth_valley-glass.jpg` | A blurred, brighter copy that fills the clock's digits |
| `depth_valley-fg.webp` | The scenery with the sky cut out, drawn over the clock (magenta above = sky) |

## 1. Pick a good photo

- **Works well:** clear or evenly coloured sky at the top, with a sharp skyline below it (mountains, a
  city, a temple, trees against the sunset). The sky should fill about a third to half of the picture.
- **Hard:** busy clouds touching the skyline, fog, wires, thin bare branches, or no sky at the top.
- A landscape photo at least 1920 pixels wide is best. A taller photo is cut to 16:9; `--top` says where.

## 2. Install what the tool needs (once)

You need Python 3 and a copy of this repo. In the repo folder:

```bash
pip install numpy Pillow scipy
```

Optional: `pip install pymatting` for a more exact edge, `pip install pillow-heif` for iPhone HEIC photos.

## 3. Make it

```bash
python tools/make-depth-wallpaper.py my-photo.jpg depth_valley --depth --preview
```

`depth_valley` is the name: lowercase letters, digits and `_` only. The TV shows it as "Depth Valley". The
three files go into `wallpapers/`.

## 4. Check the edge

Open `build/scenes/depth_valley-check.jpg`. Magenta is where the clock will show. You want all of the sky
magenta and none of the scenery. If it isn't right, run step 3 again with one of these added:

| What you see | Try |
|---|---|
| Sky left over (a gradient, light cloud) | `--far 60`, or `--step 14` |
| Soft cloud or fog left over | `--smooth 4` |
| Scenery below the horizon went magenta | `--floor 0.5` (nothing below half the height is sky) |
| Wires or poles stay in the sky | `--thin 6` |
| Narrow magenta cuts in snow or walls | `--fill 40` |
| The wrong part of a tall photo | `--top 0` (top) to `--top 1` (bottom) |

Small scraps of cloud near the peaks usually can't be seen on the TV. If no setting gives a clean sky,
use the other route: have an image editor or image model paint the sky flat magenta (`#FF00FF`) without
moving anything else, then:

```bash
python tools/make-depth-wallpaper.py my-photo.jpg depth_valley --sky-edit my-photo-magenta.png --preview
```

## 5. Put it on the TV

```bash
TV_HOST=192.168.1.50 tools/push-wallpapers.sh wallpapers/depth_valley.jpg wallpapers/depth_valley-glass.jpg wallpapers/depth_valley-fg.webp
```

Use your TV's IP address. This needs the ADB client from the README's install steps. On Windows, run it in
Git Bash, or copy the files with `adb`:

```powershell
adb connect 192.168.1.50:5555
adb push wallpapers/depth_valley.jpg wallpapers/depth_valley-glass.jpg wallpapers/depth_valley-fg.webp /sdcard/Android/data/com.gathin.tvhome/files/wallpapers/
```

On the TV: hold OK on **Settings** in the dock, then **Wallpaper → Wallpaper → Depth Valley**. Only the photo
is listed; its two layers are picked up by name, and the clock finds its own place behind the skyline.

## Share it

Pull requests with new depth wallpapers are welcome. Please:

1. Only send a photo **you took**, or one whose licence allows sharing (public domain, CC0, CC BY,
   CC BY-SA). Wallpaper-site downloads, film stills and game screenshots can't be accepted.
2. Include all three files, under about 1 MB each.
3. Add a line to [wallpapers/CREDITS.md](../wallpapers/CREDITS.md) with the file name, who took it, the
   licence and a link to the original.

## Credit

The method and the sky-finding code come from [couch-tv](https://github.com/Seagey/couch-tv) by Seagey (MIT),
with the no-AI route by [roliusz](https://github.com/roliusz). The four built-in scenes are couch-tv's too.
