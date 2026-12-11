package com.gathin.tvhome;

import android.app.PendingIntent;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.Outline;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.MediaSessionManager;
import android.media.session.PlaybackState;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.transition.AutoTransition;
import android.transition.TransitionManager;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.view.animation.DecelerateInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.List;

/**
 * Now playing (Home settings: Other, Now playing card): a glass card in the top-left corner of Home for
 * what plays in the background (Spotify, YouTube Music, SmartTube, any app with a media session).
 *
 * Expanded it shows the artwork, the title, the artist and app, and a sound wave in the artwork's colour.
 * A few seconds after the last change it shrinks to a small pill (artwork and wave); a new song, play or
 * pause, or focus brings it back. A short press of Up on the dock moves focus onto it, where a row of glass
 * buttons controls the player: previous, play/pause, next, and open the player. Down or Back returns.
 *
 * Reading other apps' sessions needs notification access for MediaListener (granted once over adb).
 * Without it the card never shows.
 */
final class NowPlaying {

    private static final long COMPACT_AFTER_MS = 8000;

    private final Context ctx;
    private final FrameLayout root;
    private final Runnable leave;
    private final float d;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final MediaSessionManager msm;
    private final ComponentName listener;
    private MediaController current;
    private boolean started, shown, compact, wasPlaying;

    private LinearLayout card, text, controls;
    private ImageView art;
    private TextView title, subtitle;
    private WaveBars wave;
    private ImageView btnPrev, btnPlay, btnNext, btnMusic, btnOpen;
    /** The full-screen music mode, told about every change; null until Home sets it. */
    private MusicMode music;
    private String lastArtist, lastApp;
    private int accent = 0xFFFFFFFF;
    private String shownKey = "";
    private Bitmap shownArt;
    /** The card shows the song's real artwork (not the app's icon). */
    private boolean coverIsArt;

    /** @param leave puts focus back on the dock (Down or Back on the card's buttons). */
    NowPlaying(Context ctx, FrameLayout root, Runnable leave) {
        this.ctx = ctx;
        this.root = root;
        this.leave = leave;
        this.d = ctx.getResources().getDisplayMetrics().density;
        this.msm = ctx.getSystemService(MediaSessionManager.class);
        this.listener = new ComponentName(ctx, MediaListener.class);
    }

    void start() {
        if (started || msm == null) return;
        if (!LauncherPrefs.get(ctx).getBool(LauncherPrefs.NOW_PLAYING, true)) {
            hide();
            return;
        }
        try {
            msm.addOnActiveSessionsChangedListener(sessions, listener, main);
            started = true;
            pick(msm.getActiveSessions(listener));
        } catch (SecurityException e) {
            hide();   // no notification access yet: nothing to show
        }
    }

    void stop() {
        if (started) {
            try {
                msm.removeOnActiveSessionsChangedListener(sessions);
            } catch (RuntimeException ignored) {
            }
        }
        started = false;
        main.removeCallbacks(toCompact);
        follow(null);
        if (wave != null) wave.setPlaying(false);
    }

    /** Whether there is a card to move focus to. */
    boolean canFocus() {
        return shown && card != null && card.getVisibility() == View.VISIBLE;
    }

    /** Short Up on the dock: open the card's controls and focus Play/Pause. */
    void focus() {
        if (!canFocus()) return;
        expand();
        setControls(true);
        btnPlay.requestFocus();
    }

    private final MediaSessionManager.OnActiveSessionsChangedListener sessions = this::pick;

    /** The session to show: one that is playing, else the most recent paused one with a title. */
    private void pick(List<MediaController> list) {
        MediaController best = null;
        if (list != null) {
            for (MediaController m : list) {
                if (ctx.getPackageName().equals(m.getPackageName())) continue;
                int s = state(m);
                if (s == PlaybackState.STATE_PLAYING || s == PlaybackState.STATE_BUFFERING) {
                    best = m;
                    break;
                }
                if (best == null && s == PlaybackState.STATE_PAUSED && !TextUtils.isEmpty(titleOf(m))) best = m;
            }
        }
        follow(best);
        render();
    }

    private void follow(MediaController m) {
        if (current != null && (m == null || !current.getSessionToken().equals(m.getSessionToken()))) {
            current.unregisterCallback(callback);
            current = null;
        }
        if (m != null && current == null) {
            current = m;
            current.registerCallback(callback, main);
        }
    }

    private final MediaController.Callback callback = new MediaController.Callback() {
        @Override
        public void onPlaybackStateChanged(PlaybackState state) {
            render();
        }

        @Override
        public void onMetadataChanged(MediaMetadata metadata) {
            render();
        }

        @Override
        public void onSessionDestroyed() {
            follow(null);
            render();
        }
    };

    private static int state(MediaController m) {
        PlaybackState s = m.getPlaybackState();
        return s == null ? PlaybackState.STATE_NONE : s.getState();
    }

    private static boolean isPlaying(MediaController m) {
        int s = state(m);
        return s == PlaybackState.STATE_PLAYING || s == PlaybackState.STATE_BUFFERING;
    }

    private static String titleOf(MediaController m) {
        MediaMetadata md = m.getMetadata();
        if (md == null) return null;
        CharSequence t = md.getText(MediaMetadata.METADATA_KEY_TITLE);
        if (TextUtils.isEmpty(t)) t = md.getText(MediaMetadata.METADATA_KEY_DISPLAY_TITLE);
        return t == null ? null : t.toString().trim();
    }

    private void render() {
        MediaController m = current;
        int s = m == null ? PlaybackState.STATE_NONE : state(m);
        boolean playing = s == PlaybackState.STATE_PLAYING || s == PlaybackState.STATE_BUFFERING;
        String t = m == null ? null : titleOf(m);
        if (m == null || TextUtils.isEmpty(t) || !(playing || s == PlaybackState.STATE_PAUSED)) {
            hide();
            return;
        }
        build();
        MediaMetadata md = m.getMetadata();
        String artist = null;
        Bitmap bmp = null;
        boolean isArt = false;   // bmp is the song's artwork, not the app's display icon
        String songKey = m.getPackageName() + "|" + t;
        boolean haveCover = songKey.equals(shownKey) && coverIsArt;
        if (md != null) {
            CharSequence a = md.getText(MediaMetadata.METADATA_KEY_ARTIST);
            if (TextUtils.isEmpty(a)) a = md.getText(MediaMetadata.METADATA_KEY_ALBUM_ARTIST);
            if (TextUtils.isEmpty(a)) a = md.getText(MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE);
            artist = a == null ? null : a.toString().trim();
            bmp = md.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART);
            if (bmp == null) bmp = md.getBitmap(MediaMetadata.METADATA_KEY_ART);
            isArt = bmp != null;
            // The display icon is often the app's own logo (Spotify sends it on every volume change, without
            // the album art): only for a song that has no cover at all.
            if (bmp == null && !haveCover) bmp = md.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON);
        }
        StringBuilder sub = new StringBuilder();
        if (!playing) sub.append(ctx.getString(R.string.now_playing_paused)).append(" · ");
        if (!TextUtils.isEmpty(artist)) sub.append(artist).append(" · ");
        lastArtist = artist;
        lastApp = appLabel(m.getPackageName());
        sub.append(lastApp);

        String key = m.getPackageName() + "|" + t;
        boolean newSong = !key.equals(shownKey);
        boolean stateChanged = playing != wasPlaying;
        wasPlaying = playing;
        // Players often send the title first and the artwork in a second update: follow the artwork itself.
        // But an update without artwork for the same song (Spotify sends one on every volume change) keeps
        // the cover: only a new song may fall back to the app's icon.
        boolean keepCover = bmp == null && !newSong && art.getDrawable() != null;
        if (newSong) haveCover = false;
        if (!keepCover) coverIsArt = isArt;
        if (!keepCover && (newSong || bmp != shownArt || art.getDrawable() == null)) {
            shownArt = bmp;
            Drawable cover = bmp != null ? new BitmapDrawable(ctx.getResources(), bmp) : appIcon(m.getPackageName());
            art.setImageDrawable(cover);
            accent = AppAdapter.vividColor(cover);
            wave.setColor(accent);
        }
        shownKey = key;
        title.setText(t);
        subtitle.setText(sub);
        wave.setPlaying(playing);
        btnPlay.setImageResource(playing ? R.drawable.ic_np_pause : R.drawable.ic_np_play);
        btnPlay.setContentDescription(ctx.getString(playing ? R.string.now_playing_pause : R.string.now_playing_play));
        fitBesideDate();
        root.post(this::fitBesideDate);   // again once Home is laid out (the date has no width before)
        boolean appearing = !shown;
        show();
        if (music != null) music.refresh();
        // Something happened worth reading: show it in full, then shrink again a little later.
        if (appearing || newSong || stateChanged) expand();
        else scheduleCompact();
    }

    // ---- actions -----------------------------------------------------------------------------------

    // ---- for music mode ----------------------------------------------------------------------------

    void setMusicMode(MusicMode m) {
        music = m;
    }

    boolean isPlaying() {
        return shown && current != null && isPlaying(current);
    }

    MediaController controller() {
        return shown ? current : null;
    }

    /** The song's artwork, or null when the card shows the app's icon instead. */
    Bitmap cover() {
        return coverIsArt ? shownArt : null;
    }

    Drawable coverDrawable() {
        return art == null ? null : art.getDrawable();
    }

    CharSequence titleText() {
        return title == null ? "" : title.getText();
    }

    String artistText() {
        return lastArtist;
    }

    String appName() {
        return lastApp;
    }

    int accent() {
        return accent;
    }

    void playPause() {
        MediaController m = current;
        if (m == null) return;
        if (isPlaying(m)) m.getTransportControls().pause();
        else m.getTransportControls().play();
    }

    void skip(boolean next) {
        MediaController m = current;
        if (m == null) return;
        if (next) m.getTransportControls().skipToNext();
        else m.getTransportControls().skipToPrevious();
    }

    /** The player itself: the screen the app asks for (its now playing view), else the app. */
    private void openPlayer() {
        MediaController m = current;
        if (m == null) return;
        PendingIntent pi = m.getSessionActivity();
        if (pi != null) {
            try {
                pi.send();
                return;
            } catch (PendingIntent.CanceledException ignored) {
            }
        }
        PackageManager pm = ctx.getPackageManager();
        Intent i = pm.getLeanbackLaunchIntentForPackage(m.getPackageName());
        if (i == null) i = pm.getLaunchIntentForPackage(m.getPackageName());
        if (i != null) ctx.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
    }

    private String appLabel(String pkg) {
        PackageManager pm = ctx.getPackageManager();
        try {
            ApplicationInfo ai = pm.getApplicationInfo(pkg, 0);
            return String.valueOf(pm.getApplicationLabel(ai));
        } catch (PackageManager.NameNotFoundException e) {
            return pkg;
        }
    }

    private Drawable appIcon(String pkg) {
        try {
            return ctx.getPackageManager().getApplicationIcon(pkg);
        } catch (PackageManager.NameNotFoundException e) {
            return null;
        }
    }

    // ---- expanded / compact ------------------------------------------------------------------------

    private final Runnable toCompact = () -> {
        if (card == null || card.hasFocus()) return;
        morph(() -> {
            compact = true;
            text.setVisibility(View.GONE);
            sizeArt(40);
            card.setPadding(dp(8), dp(8), dp(14), dp(8));
            ((LinearLayout.LayoutParams) wave.getLayoutParams()).setMarginStart(dp(12));
        });
    };

    private void expand() {
        main.removeCallbacks(toCompact);
        if (compact) {
            morph(() -> {
                compact = false;
                text.setVisibility(View.VISIBLE);
                sizeArt(50);
                card.setPadding(dp(10), dp(10), dp(18), dp(10));
                ((LinearLayout.LayoutParams) wave.getLayoutParams()).setMarginStart(dp(18));
            });
        }
        scheduleCompact();
    }

    private void scheduleCompact() {
        main.removeCallbacks(toCompact);
        if (!compact) main.postDelayed(toCompact, COMPACT_AFTER_MS);
    }

    /** Animates the card's change of size and contents (a glassy morph, not a jump). */
    private void morph(Runnable change) {
        AutoTransition t = new AutoTransition();
        t.setDuration(340);
        t.setInterpolator(new DecelerateInterpolator(1.6f));
        t.addTarget(card).addTarget(text).addTarget(art).addTarget(wave).addTarget(controls);
        TransitionManager.beginDelayedTransition(root, t);
        change.run();
        card.requestLayout();
    }

    private void sizeArt(int sizeDp) {
        ViewGroup.LayoutParams lp = art.getLayoutParams();
        lp.width = lp.height = dp(sizeDp);
        art.setLayoutParams(lp);
    }

    private void setControls(boolean on) {
        if ((controls.getVisibility() == View.VISIBLE) == on) return;
        morph(() -> controls.setVisibility(on ? View.VISIBLE : View.GONE));
    }

    /** Long titles end in "…" before the card would reach the date (wherever the clock style puts it). */
    private void fitBesideDate() {
        if (title == null) return;
        View date = root.findViewById(R.id.dateRow);
        if (date == null || date.getVisibility() != View.VISIBLE || date.getWidth() == 0) {
            setTextMax(dp(250));
            return;
        }
        // Where the date is laid out, ignoring any animation moving it right now (Home's entrance).
        android.graphics.Rect r = new android.graphics.Rect(0, 0, date.getWidth(), date.getHeight());
        root.offsetDescendantRectToMyCoords(date, r);
        // Everything in the card but the text: padding, artwork, gaps and the wave.
        int fixed = dp(10 + 50 + 13 + 18 + 30 + 18);
        int room = r.left - dp(44) - dp(24) - fixed;
        setTextMax(Math.max(dp(110), Math.min(dp(250), room)));
    }

    private void setTextMax(int px) {
        if (title.getMaxWidth() == px) return;
        title.setMaxWidth(px);
        subtitle.setMaxWidth(px);
    }

    // ---- the card ----------------------------------------------------------------------------------

    private int dp(float v) {
        return Math.round(v * d);
    }

    private void build() {
        if (card != null) return;
        card = new LinearLayout(ctx);
        card.setOrientation(LinearLayout.HORIZONTAL);
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.setPadding(dp(10), dp(10), dp(18), dp(10));
        // The same frosted glass as the dock and the top-bar pills.
        GradientDrawable glass = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{0x33FFFFFF, 0x17FFFFFF});
        glass.setCornerRadius(dp(22));
        glass.setStroke(Math.max(1, dp(1)), 0x40FFFFFF);
        card.setBackground(glass);

        art = new ImageView(ctx);
        art.setScaleType(ImageView.ScaleType.CENTER_CROP);
        art.setOutlineProvider(new ViewOutlineProvider() {
            @Override
            public void getOutline(View v, Outline o) {
                o.setRoundRect(0, 0, v.getWidth(), v.getHeight(), dp(13));
            }
        });
        art.setClipToOutline(true);
        card.addView(art, new LinearLayout.LayoutParams(dp(50), dp(50)));

        text = new LinearLayout(ctx);
        text.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams textLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        textLp.setMarginStart(dp(13));
        title = label(15, "'wght' 600", 0xF7FFFFFF);
        subtitle = label(12.5f, "'wght' 400", 0xB3FFFFFF);
        subtitle.setPadding(0, dp(2), 0, 0);
        text.addView(title);
        text.addView(subtitle);

        // The controls: hidden until focus arrives (short Up on the dock).
        controls = new LinearLayout(ctx);
        controls.setOrientation(LinearLayout.HORIZONTAL);
        controls.setPadding(0, dp(10), 0, dp(2));
        controls.setVisibility(View.GONE);
        // A focused button grows a little: let it spill over its row instead of being cut flat.
        controls.setClipChildren(false);
        controls.setClipToPadding(false);
        btnPrev = button(R.drawable.ic_np_prev, R.string.now_playing_previous, v -> skip(false));
        btnPlay = button(R.drawable.ic_np_pause, R.string.now_playing_pause, v -> playPause());
        btnNext = button(R.drawable.ic_np_next, R.string.now_playing_next, v -> skip(true));
        btnMusic = button(R.drawable.ic_np_music, R.string.music_mode, v -> {
            if (music != null) music.open();
        });
        btnOpen = button(R.drawable.ic_np_open, R.string.now_playing_open, v -> openPlayer());
        ImageView[] row = {btnPrev, btnPlay, btnNext, btnMusic, btnOpen};
        for (int i = 0; i < row.length; i++) {
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(38), dp(38));
            if (i > 0) lp.setMarginStart(dp(i == 3 ? 16 : 8));   // Open stands a little apart
            controls.addView(row[i], lp);
        }
        text.addView(controls);
        text.setClipChildren(false);
        text.setClipToPadding(false);
        card.addView(text, textLp);
        card.setClipChildren(false);
        card.setClipToPadding(false);

        wave = new WaveBars(ctx);
        LinearLayout.LayoutParams waveLp = new LinearLayout.LayoutParams(dp(30), dp(24));
        waveLp.setMarginStart(dp(18));
        card.addView(wave, waveLp);

        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.START);
        lp.setMarginStart(dp(44));
        lp.topMargin = dp(30);
        card.setAlpha(0f);
        card.setVisibility(View.GONE);
        root.addView(card, lp);
        // The date moves with the clock style and the time; keep the card's text short of it.
        View date = root.findViewById(R.id.dateRow);
        if (date != null) date.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> fitBesideDate());
        card.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> fitBesideDate());
    }

    /** A round glass button: frosted at rest, solid white with a dark icon when focused (like the pills). */
    private ImageView button(int icon, int label, View.OnClickListener click) {
        ImageView b = new ImageView(ctx);
        b.setImageResource(icon);
        b.setContentDescription(ctx.getString(label));
        b.setScaleType(ImageView.ScaleType.CENTER);
        b.setBackgroundResource(R.drawable.np_button);
        b.setImageTintList(ctx.getColorStateList(R.drawable.pill_text));
        b.setFocusable(true);
        b.setClickable(true);
        b.setOnClickListener(click);
        b.setOnFocusChangeListener((v, has) -> {
            v.animate().scaleX(has ? 1.12f : 1f).scaleY(has ? 1.12f : 1f).setDuration(160).start();
            if (has) {
                main.removeCallbacks(toCompact);
            } else {
                // Leaving the card altogether (not just moving between its buttons): fold the controls away.
                main.post(() -> {
                    if (card != null && !card.hasFocus()) {
                        setControls(false);
                        scheduleCompact();
                    }
                });
            }
        });
        b.setOnKeyListener((v, code, e) -> {
            if (e.getAction() != KeyEvent.ACTION_DOWN) return false;
            if (code == KeyEvent.KEYCODE_DPAD_DOWN || code == KeyEvent.KEYCODE_BACK) {
                leave.run();
                return true;
            }
            if (code == KeyEvent.KEYCODE_DPAD_UP) return true;   // nothing above the card
            if (code == KeyEvent.KEYCODE_DPAD_LEFT && v == btnPrev) return true;
            if (code == KeyEvent.KEYCODE_DPAD_RIGHT && v == btnOpen) return true;
            return false;
        });
        return b;
    }

    private TextView label(float sp, String weight, int color) {
        TextView t = new TextView(ctx);
        t.setTextSize(sp);
        t.setTextColor(color);
        t.setTypeface(ctx.getResources().getFont(R.font.outfit));
        t.setFontVariationSettings(weight);
        t.setSingleLine(true);
        t.setEllipsize(TextUtils.TruncateAt.END);
        t.setMaxWidth(dp(250));
        t.setShadowLayer(3 * d, 0, d, 0x40000000);
        return t;
    }

    private void show() {
        if (shown) return;
        shown = true;
        card.setVisibility(View.VISIBLE);
        card.setTranslationY(-dp(14));
        card.animate().cancel();
        card.animate().alpha(1f).translationY(0).setDuration(420)
                .setInterpolator(new DecelerateInterpolator(2f)).start();
    }

    private void hide() {
        main.removeCallbacks(toCompact);
        if (!shown || card == null) return;
        shown = false;
        if (music != null) music.close();
        if (card.hasFocus()) leave.run();
        if (wave != null) wave.setPlaying(false);
        card.animate().cancel();
        card.animate().alpha(0f).translationY(-dp(10)).setDuration(300)
                .withEndAction(() -> {
                    card.setVisibility(View.GONE);
                    controls.setVisibility(View.GONE);
                }).start();
    }
}
