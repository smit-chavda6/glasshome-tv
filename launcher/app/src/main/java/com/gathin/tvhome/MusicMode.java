package com.gathin.tvhome;

import android.animation.ValueAnimator;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.PlaybackState;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.LinearInterpolator;
import android.view.animation.OvershootInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextClock;
import android.widget.TextView;

import java.util.Locale;

/**
 * Music mode (Home settings: Other, Music mode): while music plays and Home is left alone, or from the
 * Now playing card's full-screen button, the screen becomes the song: a large cover over the artwork's
 * colours flowing slowly behind it (AmbientBackground), the title and artist, a live progress bar and a
 * big sound wave, or synced lyrics when LRCLIB has them. OK plays or pauses, Left and Right skip, Back
 * (or Up and Down) returns to Home.
 */
final class MusicMode {

    private final Context ctx;
    private final FrameLayout root;
    private final NowPlaying np;
    private final float d;
    private final Handler main = new Handler(Looper.getMainLooper());

    private FrameLayout view;
    private ImageView art;
    private AmbientBackground ambient;
    /** The cover and the glass pause badge over it (shown while paused). */
    private FrameLayout artBox;
    private ImageView pauseBadge;
    private boolean shownPlaying = true;
    private TextView app, title, artist, elapsed, remaining, hint;
    private ProgressLine progress, miniProgress;
    private WaveBars wave;
    /** Lyrics layout: the cover moves left with a compact song block under it; lyrics fill the right. */
    private LinearLayout row, info, mini;
    private TextView miniTitle, miniArtist, miniElapsed, miniRemaining;
    private LyricsView lyrics;
    private boolean lyricsOn;
    private String lyricsFor = "";
    private boolean open;
    private Bitmap shownCover;

    // Hold Left/Right to seek; a tap skips.
    private boolean seeking;
    private long seekTarget, seekStartedAt;

    // Up next (when the player shares its queue).
    private LinearLayout upNext;
    private ImageView upNextArt;
    private TextView upNextTitle;

    // Sleep timer: Up cycles through these minutes; the music pauses at the end.
    private static final int[] SLEEP_MIN = {0, 15, 30, 60};
    private int sleepIdx;
    private long sleepAt;
    private TextView sleepChip;

    // Down: a row of the music apps on this TV.
    private static final String[] MUSIC_APPS = {
            "com.spotify.tv.android", "com.google.android.youtube.tvmusic", "com.google.android.apps.youtube.music",
            "org.smarttube.stable", "com.google.android.youtube.tv", "com.jio.media.jiobeats", "com.gaana",
            "com.amazon.mp3", "com.apple.android.music", "com.bsbportal.music", "com.soundcloud.android"};
    private LinearLayout appRow;
    private TextView appLabel;
    private final java.util.List<String> rowApps = new java.util.ArrayList<>();
    private boolean appsShown;
    private int appSel;

    /** Paused this long, the screen may sleep or show the screensaver again. */
    private static final long AWAKE_WHILE_PAUSED_MS = 5 * 60_000L;
    private String shownTitle = "";

    MusicMode(Context ctx, FrameLayout root, NowPlaying np) {
        this.ctx = ctx;
        this.root = root;
        this.np = np;
        this.d = ctx.getResources().getDisplayMetrics().density;
    }

    boolean isOpen() {
        return open;
    }

    void open() {
        if (open || np.controller() == null) return;
        build();
        open = true;
        view.setVisibility(View.VISIBLE);
        view.setAlpha(0f);
        view.bringToFront();
        refresh();
        view.animate().cancel();
        view.animate().alpha(1f).setDuration(650).setInterpolator(new DecelerateInterpolator(1.5f)).start();
        art.setScaleX(0.9f);
        art.setScaleY(0.9f);
        art.animate().scaleX(1f).scaleY(1f).setDuration(700).setInterpolator(new OvershootInterpolator(1.1f)).start();
        ambient.setRunning(true);
        view.setKeepScreenOn(true);   // music mode is the screensaver while music plays
        main.post(tick);
        hint.setAlpha(1f);
        hint.animate().alpha(0f).setStartDelay(4500).setDuration(900).start();
    }

    void close() {
        if (!open) return;
        open = false;
        main.removeCallbacks(tick);
        main.removeCallbacks(letSleep);
        ambient.setRunning(false);
        view.setKeepScreenOn(false);
        seeking = false;
        if (appsShown) hideApps();
        wave.setPlaying(false);
        view.animate().cancel();
        view.animate().alpha(0f).setDuration(400).withEndAction(() -> view.setVisibility(View.GONE)).start();
    }

    /**
     * Keys while open. OK: play/pause (or open the chosen app). Left/Right: tap skips, hold seeks.
     * Up: sleep timer. Down: music apps. Back: hide the apps, or return to Home. Volume and media keys
     * pass through.
     */
    boolean onKey(KeyEvent e) {
        if (!open) return false;
        int code = e.getKeyCode();
        switch (code) {
            case KeyEvent.KEYCODE_VOLUME_UP:
            case KeyEvent.KEYCODE_VOLUME_DOWN:
            case KeyEvent.KEYCODE_VOLUME_MUTE:
            case KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE:
            case KeyEvent.KEYCODE_MEDIA_PLAY:
            case KeyEvent.KEYCODE_MEDIA_PAUSE:
            case KeyEvent.KEYCODE_MEDIA_NEXT:
            case KeyEvent.KEYCODE_MEDIA_PREVIOUS:
                return false;
            case KeyEvent.KEYCODE_HOME:
                close();
                return false;
            default:
                break;
        }
        boolean down = e.getAction() == KeyEvent.ACTION_DOWN;
        if (code == KeyEvent.KEYCODE_DPAD_LEFT || code == KeyEvent.KEYCODE_DPAD_RIGHT) {
            int dir = code == KeyEvent.KEYCODE_DPAD_RIGHT ? 1 : -1;
            if (appsShown) {
                if (down && e.getRepeatCount() == 0) selectApp(appSel + dir);
                return true;
            }
            if (down) {
                if (e.getRepeatCount() == 0) {
                    seeking = false;
                } else {
                    if (!seeking) {
                        seeking = true;
                        seekTarget = positionMs();
                        seekStartedAt = SystemClock.uptimeMillis();
                    }
                    seekBy(dir);
                }
                return true;
            }
            if (seeking) {
                commitSeek();
            } else {
                np.skip(dir > 0);
                nudge(dir);
            }
            seeking = false;
            return true;
        }
        if (!down || e.getRepeatCount() > 0) return true;   // the up of a key handled here, or a repeat
        switch (code) {
            case KeyEvent.KEYCODE_DPAD_CENTER:
            case KeyEvent.KEYCODE_ENTER:
                if (appsShown) {
                    openApp();
                } else {
                    np.playPause();
                    pulse(art);
                }
                return true;
            case KeyEvent.KEYCODE_DPAD_UP:
                if (appsShown) hideApps();
                else cycleSleep();
                return true;
            case KeyEvent.KEYCODE_DPAD_DOWN:
                if (appsShown) hideApps();
                else showApps();
                return true;
            case KeyEvent.KEYCODE_BACK:
                if (appsShown) hideApps();
                else close();
                return true;
            default:
                close();
                return true;
        }
    }

    /** Called by the Now playing card on every change of song or state. */
    void refresh() {
        if (!open || view == null) return;
        MediaController m = np.controller();
        if (m == null) {
            close();
            return;
        }
        boolean playing = np.isPlaying();
        String t = String.valueOf(np.titleText());
        Bitmap cover = np.cover();
        boolean sameCover = sameImage(cover, shownCover);
        if (t.equals(shownTitle) && sameCover && cover != shownCover) shownCover = cover;   // a re-sent copy
        if (!t.equals(shownTitle) || !sameCover || art.getDrawable() == null) {
            boolean first = art.getDrawable() == null;
            shownTitle = t;
            shownCover = cover;
            Drawable artD = cover != null ? new BitmapDrawable(ctx.getResources(), cover) : np.coverDrawable();
            int accent = np.accent();
            Runnable swap = () -> {
                art.setImageDrawable(artD);
                if (cover != null) {
                    // The song's own artwork, edge to edge.
                    art.setScaleType(ImageView.ScaleType.CENTER_CROP);
                    art.setPadding(0, 0, 0, 0);
                    art.setBackground(null);
                } else {
                    // No artwork (SmartTube, some players): the app's icon on a glass tile in its colour.
                    art.setScaleType(ImageView.ScaleType.FIT_CENTER);
                    art.setPadding(dp(78), dp(78), dp(78), dp(78));
                    GradientDrawable tile = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                            new int[]{mix(accent, 0xFFFFFFFF, 0.18f), darken(accent)});
                    tile.setCornerRadius(dp(26));
                    tile.setStroke(Math.max(1, dp(1)), 0x40FFFFFF);
                    art.setBackground(tile);
                }
                ambient.setPalette(cover, accent);   // the colours melt over, no cut
                wave.setColor(accent);
            };
            if (first) {
                swap.run();
            } else {
                // Crossfade: out, swap, back in.
                art.animate().alpha(0f).setDuration(220).withEndAction(() -> {
                    swap.run();
                    art.animate().alpha(1f).setDuration(380).start();
                }).start();
            }
        }
        title.setText(t);
        String a = np.artistText();
        artist.setText(TextUtils.isEmpty(a) ? "" : a);
        artist.setVisibility(TextUtils.isEmpty(a) ? View.GONE : View.VISIBLE);
        miniTitle.setText(t);
        String who = TextUtils.isEmpty(a) ? np.appName() : a;
        miniArtist.setText(playing ? who : ctx.getString(R.string.now_playing_paused) + "  ·  " + who);
        findLyrics(m, t, a);
        String appName = np.appName();
        app.setText(playing ? appName : ctx.getString(R.string.now_playing_paused) + "  ·  " + appName);
        wave.setPlaying(playing);
        showPaused(!playing);
        updateUpNext(m);
        main.removeCallbacks(letSleep);
        if (playing) view.setKeepScreenOn(true);
        else main.postDelayed(letSleep, AWAKE_WHILE_PAUSED_MS);
        updateProgress();
    }

    /** The whole screen rests while paused: badge in, cover dimmer and a little smaller, lyrics dimmer. */
    private void showPaused(boolean paused) {
        boolean playing = !paused;
        if (playing == shownPlaying && pauseBadge.getTag() != null) return;
        shownPlaying = playing;
        pauseBadge.setTag(Boolean.TRUE);
        art.animate().scaleX(paused ? 0.94f : 1f).scaleY(paused ? 0.94f : 1f).alpha(paused ? 0.6f : 1f)
                .setDuration(420).setInterpolator(new DecelerateInterpolator(1.6f)).start();
        pauseBadge.animate().cancel();
        if (paused) {
            pauseBadge.setScaleY(0.6f);
            pauseBadge.setScaleX(0.6f);
            pauseBadge.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(380)
                    .setInterpolator(new OvershootInterpolator(1.8f)).start();
        } else {
            pauseBadge.animate().alpha(0f).scaleX(0.7f).scaleY(0.7f).setDuration(220).start();
        }
        lyrics.animate().alpha(paused ? 0.45f : 1f).setDuration(420).start();
        ambient.setCalm(paused);
    }

    // ---- progress ----------------------------------------------------------------------------------

    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            if (!open) return;
            updateProgress();
            updateSleepChip();
            main.postDelayed(this, 500);
        }
    };

    private void updateProgress() {
        MediaController m = np.controller();
        if (m == null) return;
        MediaMetadata md = m.getMetadata();
        long dur = md == null ? 0 : md.getLong(MediaMetadata.METADATA_KEY_DURATION);
        PlaybackState s = m.getPlaybackState();
        if (s == null || dur <= 0) {
            progress.setVisibility(View.INVISIBLE);
            miniProgress.setVisibility(View.INVISIBLE);
            elapsed.setText("");
            remaining.setText("");
            miniElapsed.setText("");
            miniRemaining.setText("");
            return;
        }
        long pos = s.getPosition();
        if (s.getState() == PlaybackState.STATE_PLAYING) {
            pos += (long) ((SystemClock.elapsedRealtime() - s.getLastPositionUpdateTime()) * s.getPlaybackSpeed());
        }
        if (seeking) pos = seekTarget;   // the preview of where the hold will land
        pos = Math.max(0, Math.min(dur, pos));
        progress.setVisibility(View.VISIBLE);
        progress.set(pos / (float) dur);
        elapsed.setText(time(pos));
        remaining.setText("-" + time(dur - pos));
        miniProgress.setVisibility(View.VISIBLE);
        miniProgress.set(pos / (float) dur);
        miniElapsed.setText(time(pos));
        miniRemaining.setText("-" + time(dur - pos));
    }

    /** Where the song is now (ms), moving on between the player's updates; read by the lyrics every frame. */
    private long positionMs() {
        MediaController m = np.controller();
        PlaybackState s = m == null ? null : m.getPlaybackState();
        if (s == null) return 0;
        long pos = s.getPosition();
        if (s.getState() == PlaybackState.STATE_PLAYING) {
            pos += (long) ((SystemClock.elapsedRealtime() - s.getLastPositionUpdateTime()) * s.getPlaybackSpeed());
        }
        return Math.max(0, pos);
    }

    // ---- lyrics ------------------------------------------------------------------------------------

    private void findLyrics(MediaController m, String t, String artist) {
        String want = Lyrics.key(t, artist);
        if (want.equals(lyricsFor)) return;
        lyricsFor = want;
        showLyrics(false);   // the old song's lyrics go at once; the new ones come in when found
        MediaMetadata md = m.getMetadata();
        long dur = md == null ? 0 : md.getLong(MediaMetadata.METADATA_KEY_DURATION);
        int script = LauncherPrefs.get(ctx).getInt(LauncherPrefs.LYRICS_SCRIPT, 0);
        Lyrics.find(t, artist, dur, script, (key, lines, synced) -> {
            if (!key.equals(lyricsFor) || lines == null) return;   // a later song, or nothing found
            lyrics.setLines(lines, synced, this::positionMs);
            showLyrics(true);
        });
    }

    private void showLyrics(boolean on) {
        if (lyricsOn == on || row == null) return;
        lyricsOn = on;
        android.transition.AutoTransition t = new android.transition.AutoTransition();
        t.setDuration(520);
        t.setInterpolator(new DecelerateInterpolator(1.6f));
        android.transition.TransitionManager.beginDelayedTransition(row, t);
        info.setVisibility(on ? View.GONE : View.VISIBLE);
        mini.setVisibility(on ? View.VISIBLE : View.GONE);
        lyrics.setVisibility(on ? View.VISIBLE : View.GONE);
        ViewGroup.LayoutParams lp = artBox.getLayoutParams();
        lp.width = lp.height = dp(on ? 250 : 290);
        artBox.setLayoutParams(lp);
    }

    private static String time(long ms) {
        long s = ms / 1000;
        return String.format(Locale.ROOT, "%d:%02d", s / 60, s % 60);
    }

    // ---- seek ----------------------------------------------------------------------------------------

    /** Each repeat of a held Left/Right moves the preview: 2 s at first, up to 10 s after a couple of seconds. */
    private void seekBy(int dir) {
        MediaController m = np.controller();
        MediaMetadata md = m == null ? null : m.getMetadata();
        long dur = md == null ? 0 : md.getLong(MediaMetadata.METADATA_KEY_DURATION);
        if (dur <= 0) return;
        long held = SystemClock.uptimeMillis() - seekStartedAt;
        long step = held < 1500 ? 2000 : held < 3500 ? 5000 : 10000;
        seekTarget = Math.max(0, Math.min(dur - 1000, seekTarget + dir * step));
        updateProgress();
    }

    private void commitSeek() {
        MediaController m = np.controller();
        if (m != null) m.getTransportControls().seekTo(seekTarget);
        seeking = false;
        updateProgress();
    }

    // ---- up next -------------------------------------------------------------------------------------

    /** The next song in the player's queue, if it shares one (Spotify often does). */
    private void updateUpNext(MediaController m) {
        android.media.session.MediaSession.QueueItem next = null;
        try {
            java.util.List<android.media.session.MediaSession.QueueItem> q = m.getQueue();
            PlaybackState st = m.getPlaybackState();
            if (q != null && st != null) {
                long active = st.getActiveQueueItemId();
                for (int i = 0; i < q.size() - 1; i++) {
                    if (q.get(i).getQueueId() == active) {
                        next = q.get(i + 1);
                        break;
                    }
                }
            }
        } catch (RuntimeException ignored) {
        }
        CharSequence t = next == null ? null : next.getDescription().getTitle();
        if (TextUtils.isEmpty(t)) {
            if (upNext.getVisibility() == View.VISIBLE) {
                upNext.animate().alpha(0f).setDuration(250).withEndAction(() -> upNext.setVisibility(View.GONE)).start();
            }
            return;
        }
        CharSequence sub = next.getDescription().getSubtitle();
        upNextTitle.setText(TextUtils.isEmpty(sub) ? t : t + "  ·  " + sub);
        Bitmap icon = next.getDescription().getIconBitmap();
        upNextArt.setImageBitmap(icon);
        upNextArt.setVisibility(icon == null ? View.GONE : View.VISIBLE);
        if (upNext.getVisibility() != View.VISIBLE) {
            upNext.setVisibility(View.VISIBLE);
            upNext.setAlpha(0f);
            upNext.animate().alpha(1f).setDuration(400).start();
        }
    }

    // ---- sleep timer ---------------------------------------------------------------------------------

    private void cycleSleep() {
        sleepIdx = (sleepIdx + 1) % SLEEP_MIN.length;
        main.removeCallbacks(sleepFire);
        if (SLEEP_MIN[sleepIdx] > 0) {
            long ms = SLEEP_MIN[sleepIdx] * 60_000L;
            sleepAt = SystemClock.uptimeMillis() + ms;
            main.postDelayed(sleepFire, ms);
        } else {
            sleepAt = 0;
        }
        flashChip(SLEEP_MIN[sleepIdx] > 0 ? null : ctx.getString(R.string.sleep_off));
        pulse(sleepChip);
    }

    /** The timer runs on even after music mode closes; at the end the music pauses. */
    private final Runnable sleepFire = this::sleepNow;

    private void sleepNow() {
        sleepIdx = 0;
        sleepAt = 0;
        MediaController m = np.controller();
        if (m != null) m.getTransportControls().pause();
        if (open) flashChip(ctx.getString(R.string.sleep_done));
    }

    private void updateSleepChip() {
        if (sleepAt == 0 || sleepChip.getTag() != null) return;   // off, or a message is showing
        long left = Math.max(0, sleepAt - SystemClock.uptimeMillis());
        sleepChip.setText(ctx.getString(R.string.sleep_in, (int) Math.ceil(left / 60000.0)));
        if (sleepChip.getVisibility() != View.VISIBLE) {
            sleepChip.setVisibility(View.VISIBLE);
            sleepChip.setAlpha(0f);
            sleepChip.animate().alpha(1f).setDuration(300).start();
        }
    }

    /** A message in the chip for a few seconds (timer off, music paused), or the countdown when null. */
    private void flashChip(String message) {
        sleepChip.animate().cancel();
        sleepChip.setVisibility(View.VISIBLE);
        sleepChip.setAlpha(1f);
        if (message == null) {
            sleepChip.setTag(null);
            updateSleepChip();
            return;
        }
        sleepChip.setTag(Boolean.TRUE);
        sleepChip.setText(message);
        sleepChip.animate().alpha(0f).setStartDelay(2800).setDuration(500).withEndAction(() -> {
            sleepChip.setTag(null);
            if (sleepAt == 0) sleepChip.setVisibility(View.GONE);
            else {
                sleepChip.setAlpha(1f);
                updateSleepChip();
            }
        }).start();
    }

    // ---- music apps ----------------------------------------------------------------------------------

    private void showApps() {
        PackageManager pm = ctx.getPackageManager();
        rowApps.clear();
        appRow.removeAllViews();
        MediaController m = np.controller();
        String playingPkg = m == null ? null : m.getPackageName();
        for (String pkg : MUSIC_APPS) {
            Intent launch = launchIntent(pm, pkg);
            if (launch == null) continue;
            rowApps.add(pkg);
            ImageView tile = new ImageView(ctx);
            try {
                tile.setImageDrawable(pm.getApplicationIcon(pkg));
            } catch (PackageManager.NameNotFoundException e) {
                continue;
            }
            tile.setScaleType(ImageView.ScaleType.FIT_CENTER);
            tile.setPadding(dp(10), dp(10), dp(10), dp(10));
            GradientDrawable g = new GradientDrawable();
            g.setCornerRadius(dp(20));
            g.setColor(0x1FFFFFFF);
            g.setStroke(Math.max(1, dp(1)), 0x33FFFFFF);
            tile.setBackground(g);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(76), dp(76));
            lp.setMarginStart(dp(9));
            lp.setMarginEnd(dp(9));
            appRow.addView(tile, lp);
        }
        if (rowApps.isEmpty()) return;
        appsShown = true;
        int start = playingPkg == null ? 0 : Math.max(0, rowApps.indexOf(playingPkg));
        selectApp(start);
        for (View v : new View[]{appRow, appLabel}) {
            v.setVisibility(View.VISIBLE);
            v.setAlpha(0f);
            v.setTranslationY(dp(24));
            v.animate().alpha(1f).translationY(0).setDuration(320).setInterpolator(new DecelerateInterpolator(1.6f)).start();
        }
        hint.animate().cancel();
        hint.setAlpha(0f);
        lyrics.animate().alpha(0.18f).setDuration(250).start();
        info.animate().alpha(0.35f).setDuration(250).start();
        mini.animate().alpha(0.35f).setDuration(250).start();
    }

    private void hideApps() {
        appsShown = false;
        lyrics.animate().alpha(shownPlaying ? 1f : 0.45f).setDuration(250).start();
        info.animate().alpha(1f).setDuration(250).start();
        mini.animate().alpha(1f).setDuration(250).start();
        for (View v : new View[]{appRow, appLabel}) {
            v.animate().alpha(0f).translationY(dp(16)).setDuration(220).withEndAction(() -> v.setVisibility(View.GONE)).start();
        }
    }

    private void selectApp(int i) {
        if (rowApps.isEmpty()) return;
        appSel = Math.max(0, Math.min(rowApps.size() - 1, i));
        for (int k = 0; k < appRow.getChildCount(); k++) {
            View t = appRow.getChildAt(k);
            boolean on = k == appSel;
            GradientDrawable g = (GradientDrawable) t.getBackground();
            g.setColor(on ? 0x4DFFFFFF : 0x1FFFFFFF);
            g.setStroke(Math.max(1, dp(on ? 2.5f : 1f)), on ? 0xF2FFFFFF : 0x33FFFFFF);
            t.animate().scaleX(on ? 1.14f : 1f).scaleY(on ? 1.14f : 1f).alpha(on ? 1f : 0.7f)
                    .setDuration(180).start();
        }
        PackageManager pm = ctx.getPackageManager();
        try {
            appLabel.setText(pm.getApplicationLabel(pm.getApplicationInfo(rowApps.get(appSel), 0)));
        } catch (PackageManager.NameNotFoundException e) {
            appLabel.setText(rowApps.get(appSel));
        }
    }

    private void openApp() {
        if (rowApps.isEmpty()) return;
        Intent i = launchIntent(ctx.getPackageManager(), rowApps.get(appSel));
        hideApps();
        close();
        if (i != null) ctx.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
    }

    private static Intent launchIntent(PackageManager pm, String pkg) {
        Intent i = pm.getLeanbackLaunchIntentForPackage(pkg);
        return i != null ? i : pm.getLaunchIntentForPackage(pkg);
    }

    /** Paused a while: let the TV sleep or show its screensaver again. */
    private final Runnable letSleep = () -> {
        if (view != null) view.setKeepScreenOn(false);
    };

    // ---- motion ------------------------------------------------------------------------------------


    private void pulse(View v) {
        v.animate().scaleX(0.95f).scaleY(0.95f).setDuration(110).withEndAction(() ->
                v.animate().scaleX(1f).scaleY(1f).setDuration(260)
                        .setInterpolator(new OvershootInterpolator(2f)).start()).start();
    }

    /** A small push the way the song went (Left: previous, Right: next). */
    private void nudge(int dir) {
        art.animate().translationX(dir * 18 * d).setDuration(120).withEndAction(() ->
                art.animate().translationX(0).setDuration(320).setInterpolator(new OvershootInterpolator(1.5f)).start())
                .start();
    }

    // ---- images ------------------------------------------------------------------------------------


    /** The same picture (players re-send the cover as a new bitmap): size and a grid of sampled pixels. */
    private static boolean sameImage(Bitmap a, Bitmap b) {
        if (a == b) return true;
        if (a == null || b == null || a.isRecycled() || b.isRecycled()) return false;
        if (a.getWidth() != b.getWidth() || a.getHeight() != b.getHeight()) return false;
        int w = a.getWidth(), h = a.getHeight();
        for (int y = 1; y < 6; y++) {
            for (int x = 1; x < 6; x++) {
                int px = w * x / 6, py = h * y / 6;
                if (a.getPixel(px, py) != b.getPixel(px, py)) return false;
            }
        }
        return true;
    }

    /** c moved towards o by t (0 = c, 1 = o). */
    private static int mix(int c, int o, float t) {
        int r = (int) (((c >> 16) & 0xFF) * (1 - t) + ((o >> 16) & 0xFF) * t);
        int g = (int) (((c >> 8) & 0xFF) * (1 - t) + ((o >> 8) & 0xFF) * t);
        int b = (int) ((c & 0xFF) * (1 - t) + (o & 0xFF) * t);
        return 0xFF000000 | (r << 16) | (g << 8) | b;
    }

    private static int darken(int c) {
        int r = ((c >> 16) & 0xFF) / 4, g = ((c >> 8) & 0xFF) / 4, b = (c & 0xFF) / 4;
        return 0xFF000000 | (r << 16) | (g << 8) | b;
    }

    // ---- the screen --------------------------------------------------------------------------------

    private int dp(float v) {
        return Math.round(v * d);
    }

    private void build() {
        if (view != null) return;
        view = new FrameLayout(ctx);
        view.setBackgroundColor(0xFF000000);
        view.setClickable(true);   // nothing under it takes a stray click

        ambient = new AmbientBackground(ctx);
        view.addView(ambient, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        // Darker towards the left, where the text sits, and at the bottom.
        View shade = new View(ctx);
        GradientDrawable g1 = new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
                new int[]{0x4D000000, 0x12000000, 0x2E000000});
        shade.setBackground(g1);
        view.addView(shade, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        View shade2 = new View(ctx);
        shade2.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{0x14000000, 0x00000000, 0x5C000000}));
        view.addView(shade2, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        row = new LinearLayout(ctx);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(96), 0, dp(80), 0);

        art = new ImageView(ctx);
        art.setScaleType(ImageView.ScaleType.CENTER_CROP);
        art.setOutlineProvider(new ViewOutlineProvider() {
            @Override
            public void getOutline(View v, Outline o) {
                o.setRoundRect(0, 0, v.getWidth(), v.getHeight(), dp(26));
            }
        });
        art.setClipToOutline(true);
        art.setElevation(dp(24));   // a soft shadow under the cover
        LinearLayout left = new LinearLayout(ctx);
        left.setOrientation(LinearLayout.VERTICAL);
        left.setClipChildren(false);
        left.setClipToPadding(false);
        artBox = new FrameLayout(ctx);
        artBox.setClipChildren(false);
        artBox.addView(art, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
        // Paused: a frosted glass circle with a pause sign over the middle of the cover.
        pauseBadge = new ImageView(ctx);
        pauseBadge.setImageResource(R.drawable.ic_np_pause);
        pauseBadge.setImageTintList(android.content.res.ColorStateList.valueOf(0xFFFFFFFF));
        pauseBadge.setScaleType(ImageView.ScaleType.FIT_CENTER);
        pauseBadge.setPadding(dp(24), dp(24), dp(24), dp(24));   // a 36dp sign in its 84dp circle
        GradientDrawable frost = new GradientDrawable();
        frost.setShape(GradientDrawable.OVAL);
        frost.setColor(0x73000000);
        frost.setStroke(Math.max(1, dp(1.5f)), 0x59FFFFFF);
        pauseBadge.setBackground(frost);
        pauseBadge.setElevation(dp(30));
        pauseBadge.setAlpha(0f);
        pauseBadge.setContentDescription(ctx.getString(R.string.now_playing_paused));
        FrameLayout.LayoutParams bLp = new FrameLayout.LayoutParams(dp(84), dp(84), Gravity.CENTER);
        artBox.addView(pauseBadge, bLp);
        left.addView(artBox, new LinearLayout.LayoutParams(dp(290), dp(290)));
        // The compact song block under the cover, shown with lyrics.
        mini = new LinearLayout(ctx);
        mini.setOrientation(LinearLayout.VERTICAL);
        mini.setVisibility(View.GONE);
        miniTitle = label(20, "'wght' 600", 0xFFFFFFFF);
        miniTitle.setMaxWidth(dp(250));
        miniArtist = label(14, "'wght' 400", 0xBFFFFFFF);
        miniArtist.setMaxWidth(dp(250));
        miniArtist.setPadding(0, dp(3), 0, 0);
        mini.addView(miniTitle);
        mini.addView(miniArtist);
        miniProgress = new ProgressLine(ctx);
        LinearLayout.LayoutParams mpLp = new LinearLayout.LayoutParams(dp(250), dp(4));
        mpLp.topMargin = dp(14);
        mini.addView(miniProgress, mpLp);
        LinearLayout miniTimes = new LinearLayout(ctx);
        miniElapsed = label(12, "'wght' 500", 0xA6FFFFFF);
        miniRemaining = label(12, "'wght' 500", 0xA6FFFFFF);
        miniElapsed.setFontFeatureSettings("tnum");
        miniRemaining.setFontFeatureSettings("tnum");
        miniRemaining.setGravity(Gravity.END);
        miniTimes.addView(miniElapsed, new LinearLayout.LayoutParams(dp(125), ViewGroup.LayoutParams.WRAP_CONTENT));
        miniTimes.addView(miniRemaining, new LinearLayout.LayoutParams(dp(125), ViewGroup.LayoutParams.WRAP_CONTENT));
        LinearLayout.LayoutParams mtLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        mtLp.topMargin = dp(6);
        mini.addView(miniTimes, mtLp);
        LinearLayout.LayoutParams miniLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        miniLp.topMargin = dp(24);
        left.addView(mini, miniLp);
        row.addView(left, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout text = new LinearLayout(ctx);
        info = text;
        text.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams textLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        textLp.setMarginStart(dp(56));
        app = label(13, "'wght' 500", 0x99FFFFFF);
        app.setLetterSpacing(0.14f);
        app.setAllCaps(true);
        title = label(38, "'wght' 600", 0xFFFFFFFF);
        title.setSingleLine(false);   // first: setSingleLine(false) would undo the line limit
        title.setMaxLines(2);
        title.setLineSpacing(0, 0.95f);
        title.setPadding(0, dp(10), 0, 0);
        artist = label(21, "'wght' 400", 0xC7FFFFFF);
        artist.setPadding(0, dp(8), 0, 0);
        text.addView(app);
        text.addView(title);
        text.addView(artist);

        progress = new ProgressLine(ctx);
        LinearLayout.LayoutParams pLp = new LinearLayout.LayoutParams(dp(380), dp(5));
        pLp.topMargin = dp(32);
        text.addView(progress, pLp);
        LinearLayout times = new LinearLayout(ctx);
        times.setOrientation(LinearLayout.HORIZONTAL);
        elapsed = label(13, "'wght' 500", 0xB3FFFFFF);
        remaining = label(13, "'wght' 500", 0xB3FFFFFF);
        elapsed.setFontFeatureSettings("tnum");
        remaining.setFontFeatureSettings("tnum");
        remaining.setGravity(Gravity.END);
        times.addView(elapsed, new LinearLayout.LayoutParams(dp(190), ViewGroup.LayoutParams.WRAP_CONTENT));
        times.addView(remaining, new LinearLayout.LayoutParams(dp(190), ViewGroup.LayoutParams.WRAP_CONTENT));
        LinearLayout.LayoutParams tLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        tLp.topMargin = dp(8);
        text.addView(times, tLp);

        wave = new WaveBars(ctx);
        LinearLayout.LayoutParams wLp = new LinearLayout.LayoutParams(dp(64), dp(40));
        wLp.topMargin = dp(26);
        text.addView(wave, wLp);

        row.addView(text, textLp);

        lyrics = new LyricsView(ctx);
        lyrics.setVisibility(View.GONE);
        LinearLayout.LayoutParams lyLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f);
        lyLp.setMarginStart(dp(72));
        row.addView(lyrics, lyLp);
        view.addView(row, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        TextClock clock = new TextClock(ctx);
        clock.setFormat12Hour("h:mm");
        clock.setFormat24Hour("HH:mm");
        clock.setTextSize(24);
        clock.setTextColor(0xD9FFFFFF);
        clock.setTypeface(ctx.getResources().getFont(R.font.outfit));
        clock.setFontVariationSettings("'wght' 500");
        FrameLayout.LayoutParams cLp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.END);
        cLp.topMargin = dp(32);
        cLp.setMarginEnd(dp(48));
        view.addView(clock, cLp);

        // Up next: bottom right, when the player shares its queue.
        upNext = new LinearLayout(ctx);
        upNext.setOrientation(LinearLayout.HORIZONTAL);
        upNext.setGravity(Gravity.CENTER_VERTICAL);
        upNext.setPadding(dp(10), dp(10), dp(18), dp(10));
        GradientDrawable unBg = new GradientDrawable();
        unBg.setCornerRadius(dp(18));
        unBg.setColor(0x26FFFFFF);
        unBg.setStroke(Math.max(1, dp(1)), 0x33FFFFFF);
        upNext.setBackground(unBg);
        upNextArt = new ImageView(ctx);
        upNextArt.setScaleType(ImageView.ScaleType.CENTER_CROP);
        upNextArt.setOutlineProvider(new ViewOutlineProvider() {
            @Override
            public void getOutline(View v, Outline o) {
                o.setRoundRect(0, 0, v.getWidth(), v.getHeight(), dp(9));
            }
        });
        upNextArt.setClipToOutline(true);
        upNext.addView(upNextArt, new LinearLayout.LayoutParams(dp(42), dp(42)));
        LinearLayout unText = new LinearLayout(ctx);
        unText.setOrientation(LinearLayout.VERTICAL);
        TextView unLabel = label(11, "'wght' 600", 0x99FFFFFF);
        unLabel.setText(R.string.up_next);
        unLabel.setAllCaps(true);
        unLabel.setLetterSpacing(0.14f);
        upNextTitle = label(15, "'wght' 500", 0xF2FFFFFF);
        upNextTitle.setMaxWidth(dp(300));
        unText.addView(unLabel);
        unText.addView(upNextTitle);
        LinearLayout.LayoutParams untLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        untLp.setMarginStart(dp(12));
        upNext.addView(unText, untLp);
        upNext.setVisibility(View.GONE);
        FrameLayout.LayoutParams unLp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM | Gravity.END);
        unLp.setMarginEnd(dp(48));
        unLp.bottomMargin = dp(40);
        view.addView(upNext, unLp);

        // Sleep timer chip: top left.
        sleepChip = label(15, "'wght' 500", 0xF2FFFFFF);
        sleepChip.setPadding(dp(16), dp(8), dp(18), dp(8));
        GradientDrawable scBg = new GradientDrawable();
        scBg.setCornerRadius(dp(20));
        scBg.setColor(0x33FFFFFF);
        scBg.setStroke(Math.max(1, dp(1)), 0x40FFFFFF);
        sleepChip.setBackground(scBg);
        sleepChip.setVisibility(View.GONE);
        FrameLayout.LayoutParams scLp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.START);
        scLp.setMarginStart(dp(48));
        scLp.topMargin = dp(34);
        view.addView(sleepChip, scLp);

        // Music apps: Down shows them along the bottom.
        appRow = new LinearLayout(ctx);
        appRow.setOrientation(LinearLayout.HORIZONTAL);
        appRow.setGravity(Gravity.CENTER);
        appRow.setClipChildren(false);
        appRow.setClipToPadding(false);
        appRow.setPadding(dp(18), dp(16), dp(18), dp(16));
        // Its own dark frosted panel, so nothing behind (lyrics, progress) shows through the tiles.
        GradientDrawable panel = new GradientDrawable();
        panel.setCornerRadius(dp(30));
        panel.setColor(0xD9121418);
        panel.setStroke(Math.max(1, dp(1)), 0x2EFFFFFF);
        appRow.setBackground(panel);
        appRow.setElevation(dp(16));
        appRow.setVisibility(View.GONE);
        FrameLayout.LayoutParams arLp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        arLp.bottomMargin = dp(78);
        view.addView(appRow, arLp);
        appLabel = label(14, "'wght' 500", 0xE6FFFFFF);
        appLabel.setVisibility(View.GONE);
        appLabel.setElevation(dp(17));
        FrameLayout.LayoutParams alLp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        alLp.bottomMargin = dp(40);
        view.addView(appLabel, alLp);

        hint = label(13, "'wght' 400", 0x8CFFFFFF);
        hint.setText(R.string.music_mode_hint);
        FrameLayout.LayoutParams hLp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        hLp.bottomMargin = dp(30);
        view.addView(hint, hLp);

        view.setVisibility(View.GONE);
        root.addView(view, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
    }

    private TextView label(float sp, String weight, int color) {
        TextView t = new TextView(ctx);
        t.setTextSize(sp);
        t.setTextColor(color);
        t.setTypeface(ctx.getResources().getFont(R.font.outfit));
        t.setFontVariationSettings(weight);
        t.setSingleLine(true);
        t.setEllipsize(TextUtils.TruncateAt.END);
        t.setShadowLayer(6 * d, 0, d, 0x59000000);
        return t;
    }

    /** A thin rounded progress line: a faint track and a bright fill. */
    private static final class ProgressLine extends View {
        private final Paint track = new Paint(Paint.ANTI_ALIAS_FLAG), fill = new Paint(Paint.ANTI_ALIAS_FLAG);
        private float value;

        ProgressLine(Context c) {
            super(c);
            track.setColor(0x38FFFFFF);
            fill.setColor(0xF2FFFFFF);
        }

        void set(float v) {
            if (Math.abs(v - value) < 0.0005f) return;
            value = v;
            invalidate();
        }

        @Override
        protected void onDraw(Canvas c) {
            float h = getHeight(), r = h / 2f;
            c.drawRoundRect(0, 0, getWidth(), h, r, r, track);
            c.drawRoundRect(0, 0, Math.max(h, getWidth() * value), h, r, r, fill);
        }
    }
}
