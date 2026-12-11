# Now playing card and music mode

glassOS-tv can show and control what plays in the background: Spotify, SmartTube, and any other app that
shares an Android media session.

## Turn it on (once)

Android only lets an app see another app's media session if it has notification access. glassOS-tv uses it
for that and nothing else; it does not read or keep notifications. From your computer:

```bash
TV_HOST=192.168.1.50 tools/tvsh cmd notification allow_listener com.gathin.tvhome/com.gathin.tvhome.MediaListener
```

or with `adb`:

```powershell
adb shell cmd notification allow_listener com.gathin.tvhome/com.gathin.tvhome.MediaListener
```

Undo it with `disallow_listener` in place of `allow_listener`. Then start a song and press Home.

## The card

It sits in the top-left of Home: artwork, title, artist, and a sound wave in the artwork's colour. After 8
seconds it shrinks to a small pill, and grows back when the song changes.

| On the remote | Does |
|---|---|
| Up (short press) on the dock | Moves to the card's buttons |
| Left / Right, OK | Previous, play/pause, next, music mode, open the player |
| Down or Back | Returns to the dock |

## Music mode

Full screen, with the artwork's colours flowing behind the cover and synced lyrics when they are found. It
opens by itself after 25 seconds on Home while music plays, or from the card's full-screen button.

| On the remote | Does |
|---|---|
| OK | Play or pause |
| Left / Right, tap | Previous or next song |
| Left / Right, hold | Rewind or fast-forward; let go to jump there |
| Up | Sleep timer: 15, 30, 60 minutes, off |
| Down | Your music apps; Left/Right to pick, OK to open |
| Back | Return to Home |

Settings are under **Home settings → Other**: Now playing card, Music mode when idle, and Lyrics script
(best match, Roman letters, or Hindi script).

## Good to know

- **Lyrics** come from [LRCLIB](https://lrclib.net), a free community database. To find them the TV sends
  the song's title and artist to lrclib.net. Turn off music mode if you don't want that, and don't open it
  from the card. Songs it doesn't know show the cover and title instead.
- **The wave and the background's pulse are animations**, not the real audio. Android doesn't give a
  launcher another app's sound.
- **Up next** appears only for players that share their queue. Spotify's TV app doesn't.
- **The YouTube and YouTube Music TV apps stop when you leave them**, so there is nothing to show on Home.
