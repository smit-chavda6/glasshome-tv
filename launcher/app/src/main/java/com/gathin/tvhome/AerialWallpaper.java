package com.gathin.tvhome;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.SurfaceTexture;
import android.media.MediaPlayer;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.Surface;
import android.view.TextureView;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;

/**
 * The Aerial wallpaper (Home settings: Wallpaper, Aerial (online)): Apple TV's aerial videos, the ones
 * the Aerial Views screensaver shows, streamed from Apple's server behind Home. 1080p H.264, which TVs
 * decode in hardware; muted; one at a time. It plays only while Home is on screen (resume/pause), so
 * an app never shares the decoder or the connection with it.
 *
 * Never a flash of another picture: while the next video loads, the last frame of the one before stays
 * on screen as a still and the new one crossfades in over it. That frame is kept on disk, so Home also
 * opens on the aerial it last showed; only the very first time, or offline, does the fallback show.
 *
 * The list (assets/aerials.json: name, category, URL) is taken from Apple's own manifest,
 * sylvan.apple.com/Aerials/resources-15.tar entries.json. Apple's server is signed by Apple's own root,
 * trusted for that host only in res/xml/network_security_config.xml.
 */
final class AerialWallpaper extends FrameLayout implements TextureView.SurfaceTextureListener,
        android.view.SurfaceHolder.Callback {

    /** Home settings choices: which videos, and how often the next one comes. */
    static final String[] CATEGORIES = {null, "space", "landscapes", "cities", "underwater"};
    static final int[] MINUTES = {1, 2, 5, 10, 30};
    static final int DEF_EVERY = 2;   // 5 minutes
    /** Quality: Apple's 1080p H.264, 1080p HEVC (cleaner, less data) or 4K HEVC (its best; SDR). */
    static final String[] QUALITY_KEYS = {"u", "h", "k"};

    private static final String STORE = "aerial";
    private static final long RETRY_MS = 60_000L;

    private final List<String[]> videos = new ArrayList<>();   // {name, url, 1080p H.264 url}
    /**
     * Two ways onto the screen. H.264 (1080p): a TextureView, faded in over the still. HEVC (1080p HEVC,
     * 4K): the TV's hardware video layer, a SurfaceView behind the window (an MStar TV's HEVC decoder
     * comes out as garbled stripes through a TextureView); there the still is the cover, faded out.
     */
    private final boolean hw;
    private final TextureView texture;
    private final android.view.SurfaceView layer;
    /** Over the video layer: the fallback picture and the still. */
    private final FrameLayout cover;
    /**
     * The hardware layer can't be read back (PixelCopy gives noise on an MStar TV), so there a still is
     * one frame of the video's own 1080p H.264 copy, about a second in, read in the background. The next
     * video's is fetched while this one plays, ready for the crossfade.
     */
    private final java.util.concurrent.ExecutorService frameIo = java.util.concurrent.Executors.newSingleThreadExecutor();
    private android.graphics.Bitmap nextStill;
    private int nextStillPos = Integer.MIN_VALUE;
    /** The last frame shown, as a still: under the video, over the fallback. */
    private final android.widget.ImageView still;
    private final java.io.File stillFile;
    /** Between videos: the still is up and the next one is loading. */
    private boolean switching;

    /** Told each frame kept as the still (the big glass clock fills its digits from it). */
    interface FrameListener {
        void onFrame(android.graphics.Bitmap frame);
    }

    private FrameListener frames;

    void setFrameListener(FrameListener l) {
        frames = l;
    }

    /** The still on screen now (the last frame kept), or null before the first. */
    android.graphics.Bitmap lastFrame() {
        android.graphics.drawable.Drawable d = still.getDrawable();
        return d instanceof android.graphics.drawable.BitmapDrawable
                ? ((android.graphics.drawable.BitmapDrawable) d).getBitmap() : null;
    }
    private final TextView label;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final SharedPreferences store;
    private final long everyMs;
    private final boolean showName;
    private MediaPlayer player;
    private Surface surface;
    private boolean resumed;
    private int failures;

    AerialWallpaper(Context ctx, View fallback, LauncherPrefs prefs) {
        super(ctx);
        store = ctx.getSharedPreferences(STORE, Context.MODE_PRIVATE);
        int cat = Math.max(0, Math.min(CATEGORIES.length - 1, prefs.getInt(LauncherPrefs.AERIAL_CAT, 0)));
        int every = Math.max(0, Math.min(MINUTES.length - 1, prefs.getInt(LauncherPrefs.AERIAL_EVERY, DEF_EVERY)));
        everyMs = MINUTES[every] * 60_000L;
        showName = prefs.getBool(LauncherPrefs.AERIAL_NAME, true);
        int q = Math.max(0, Math.min(QUALITY_KEYS.length - 1, prefs.getInt(LauncherPrefs.AERIAL_QUALITY, 0)));
        hw = q > 0;
        load(ctx, CATEGORIES[cat], QUALITY_KEYS[q]);
        // Home settings' Next video: a counter; one step on for every press since we last looked.
        int next = prefs.getInt(LauncherPrefs.AERIAL_NEXT, 0), seen = store.getInt("seen_next", 0);
        if (next != seen) store.edit().putInt("pos", store.getInt("pos", 0) + 1).putInt("seen_next", next).apply();

        LayoutParams fill = new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT);
        android.util.DisplayMetrics dm = ctx.getResources().getDisplayMetrics();
        if (hw) {
            // 1.2% larger than the screen, centred: the overscan that hides the junk rows at the top.
            layer = new android.view.SurfaceView(ctx);
            layer.getHolder().addCallback(this);
            addView(layer, new LayoutParams(Math.round(dm.widthPixels * 1.012f), Math.round(dm.heightPixels * 1.012f),
                    Gravity.CENTER));
        } else {
            layer = null;
        }
        cover = new FrameLayout(ctx);
        addView(cover, new LayoutParams(fill));
        if (fallback != null) cover.addView(fallback, new LayoutParams(fill));
        still = new android.widget.ImageView(ctx);
        still.setScaleType(android.widget.ImageView.ScaleType.CENTER_CROP);
        stillFile = new java.io.File(ctx.getCacheDir(), "aerial_frame.jpg");   // was aerial_last_frame.jpg; that one may hold noise
        if (stillFile.isFile()) {
            android.graphics.BitmapFactory.Options o = new android.graphics.BitmapFactory.Options();
            o.inPreferredConfig = android.graphics.Bitmap.Config.RGB_565;
            still.setImageBitmap(android.graphics.BitmapFactory.decodeFile(stillFile.getPath(), o));
        }
        cover.addView(still, new LayoutParams(fill));
        if (hw) {
            texture = null;
        } else {
            texture = new TextureView(ctx);
            texture.setAlpha(0f);
            texture.setSurfaceTextureListener(this);
            addView(texture, new LayoutParams(fill));
        }
        float d = ctx.getResources().getDisplayMetrics().density;
        label = new TextView(ctx);
        label.setTextColor(0xCCFFFFFF);
        label.setTextSize(13);
        label.setTypeface(ctx.getResources().getFont(R.font.outfit));
        label.setLetterSpacing(0.04f);
        label.setShadowLayer(6 * d, 0, d, 0x99000000);
        label.setSingleLine(true);
        label.setEllipsize(TextUtils.TruncateAt.END);
        label.setMaxWidth(Math.round(150 * d));
        label.setAlpha(0f);
        // Top left, as on Apple TV: the bottom of the screen is under the dock's shade.
        LayoutParams lp = new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.START);
        lp.setMargins(Math.round(40 * d), Math.round(30 * d), 0, 0);
        addView(label, lp);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
    }

    /**
     * The videos of one category (null: all) at one quality (its 1080p H.264 where that one is missing),
     * in a fixed shuffled order so neighbours aren't alike.
     */
    private void load(Context ctx, String category, String quality) {
        try (InputStream in = ctx.getAssets().open("aerials.json")) {
            JSONArray all = new JSONArray(new String(readAll(in), "UTF-8"));
            for (int i = 0; i < all.length(); i++) {
                JSONObject o = all.getJSONObject(i);
                if (category == null || category.equals(o.optString("c"))) {
                    videos.add(new String[]{o.optString("n"), o.optString(quality, o.getString("u")), o.getString("u")});
                }
            }
        } catch (Exception e) {
            android.util.Log.w("Aerial", "no video list", e);
        }
        Collections.shuffle(videos, new Random(7));
    }

    private static byte[] readAll(InputStream in) throws java.io.IOException {
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        for (int n; (n = in.read(buf)) > 0; ) out.write(buf, 0, n);
        return out.toByteArray();
    }

    /** Home came to the front: play. */
    void resume() {
        resumed = true;
        play();
    }

    /** Home left the front: keep the frame on screen as a still, stop, and give the decoder back. */
    void pause() {
        resumed = false;
        handler.removeCallbacksAndMessages(null);
        holdFrame(null);
        stop();
        hideVideo();
        label.setAlpha(0f);
        switching = false;
    }

    /** The video fades in: the TextureView over the still, or the still away from the video layer. */
    private void showVideo() {
        if (hw) cover.animate().alpha(0f).setDuration(900).start();
        else texture.animate().alpha(1f).setDuration(900).start();
    }

    /** The still (the same picture) over the video at once, so taking the video away changes nothing. */
    private void hideVideo() {
        if (hw) {
            cover.animate().cancel();
            cover.setAlpha(1f);
        } else {
            texture.animate().cancel();
            texture.setAlpha(0f);
        }
    }

    private boolean videoShown() {
        return hw ? cover.getAlpha() < 0.01f : texture.getAlpha() > 0.99f;
    }

    /** Next video now (the remote: hold Down on the dock, the Next video pill, or a media Next key). */
    void next() {
        if (!resumed || switching || videos.isEmpty()) return;
        handler.removeCallbacksAndMessages(null);
        advance();
    }

    /**
     * The video's current frame becomes the still under it (and is saved for next time), so taking the
     * video away shows the same picture. Half size: it is only seen for a moment, while the next loads.
     */
    private void holdFrame(Runnable then) {
        if (player == null || !videoShown() || surface == null) {
            if (then != null) then.run();
            return;
        }
        int w = Math.max(1, getWidth() / 2), h = Math.max(1, getHeight() / 2);
        if (!hw) {
            keep(texture.isAvailable() ? texture.getBitmap(w, h) : null);
            if (then != null) then.run();
            return;
        }
        // The hardware layer: the still already is this video's own frame (fetchFrame).
        if (then != null) then.run();
    }

    /** One frame of video `pos` from its 1080p H.264 copy, at half size, handed back on the main thread. */
    private void fetchFrame(int pos, java.util.function.Consumer<android.graphics.Bitmap> done) {
        if (videos.isEmpty()) return;
        String url = videos.get(Math.floorMod(pos, videos.size()))[2];
        int w = Math.max(1, getResources().getDisplayMetrics().widthPixels / 2);
        int h = Math.max(1, getResources().getDisplayMetrics().heightPixels / 2);
        frameIo.execute(() -> {
            android.graphics.Bitmap out = null;
            android.media.MediaMetadataRetriever r = new android.media.MediaMetadataRetriever();
            try {
                r.setDataSource(url, new java.util.HashMap<>());
                android.graphics.Bitmap f = r.getFrameAtTime(1_000_000L, android.media.MediaMetadataRetriever.OPTION_CLOSEST_SYNC);
                if (f != null) out = android.graphics.Bitmap.createScaledBitmap(f, w, h, true);
            } catch (Exception e) {
                android.util.Log.w("Aerial", "no frame from " + url, e);
            } finally {
                try {
                    r.release();
                } catch (Exception ignored) {
                }
            }
            android.graphics.Bitmap result = out;
            if (result != null) handler.post(() -> done.accept(result));
        });
    }

    private void keep(android.graphics.Bitmap frame) {
        if (frame == null) return;
        still.setImageBitmap(frame);
        if (frames != null) frames.onFrame(frame);
        new Thread(() -> {
            try (java.io.FileOutputStream out = new java.io.FileOutputStream(stillFile)) {
                frame.compress(android.graphics.Bitmap.CompressFormat.JPEG, 85, out);
            } catch (Exception ignored) {
            }
        }).start();
    }

    /** The wallpaper was replaced. */
    void release() {
        pause();
        frameIo.shutdownNow();
        if (surface != null && !hw) surface.release();   // the SurfaceView's own surface is the system's
        surface = null;
    }

    private void play() {
        handler.removeCallbacksAndMessages(null);
        if (!resumed || surface == null || videos.isEmpty()) return;
        stop();
        String[] v = videos.get(Math.floorMod(store.getInt("pos", 0), videos.size()));
        android.util.Log.i("Aerial", "playing " + v[0] + ": " + v[1]);
        label.setText(v[0]);
        if (hw) {
            int pos = store.getInt("pos", 0);
            if (nextStillPos == pos && nextStill != null) keep(nextStill);
            else fetchFrame(pos, f -> {
                if (store.getInt("pos", 0) == pos) keep(f);
            });
        }
        MediaPlayer mp = new MediaPlayer();
        player = mp;
        try {
            mp.setSurface(surface);
            mp.setVolume(0f, 0f);
            mp.setLooping(true);   // shorter than the interval: loop until the next one is due
            mp.setDataSource(v[1]);
            mp.setOnPreparedListener(MediaPlayer::start);
            mp.setOnInfoListener((p, what, extra) -> {
                if (what == MediaPlayer.MEDIA_INFO_VIDEO_RENDERING_START && p == player) {
                    failures = 0;
                    switching = false;
                    showVideo();
                    if (showName) label.animate().alpha(1f).setDuration(900).start();
                    handler.postDelayed(this::advance, everyMs);
                    // Keep this video's frame on disk now too, so a restart of Home opens on it.
                    if (!hw) handler.postDelayed(() -> holdFrame(null), 4_000L);
                    else {
                        int upcoming = store.getInt("pos", 0) + 1;
                        fetchFrame(upcoming, f -> {
                            nextStill = f;
                            nextStillPos = upcoming;
                        });
                    }
                }
                return false;
            });
            mp.setOnErrorListener((p, what, extra) -> {
                android.util.Log.w("Aerial", "can't play " + v[1] + " (" + what + "/" + extra + ")");
                failed();
                return true;
            });
            mp.prepareAsync();
        } catch (Exception e) {
            android.util.Log.w("Aerial", "can't play " + v[1], e);
            failed();
        }
    }

    /** Offline or a missing video: the picture underneath shows; try the next one, then wait a minute. */
    private void failed() {
        stop();
        hideVideo();
        label.setAlpha(0f);
        switching = false;
        failures++;
        store.edit().putInt("pos", store.getInt("pos", 0) + 1).apply();
        if (resumed) handler.postDelayed(this::play, failures < 3 ? 2_000L : RETRY_MS);
    }

    /** The next video: the current frame stays as a still, and the next one crossfades in over it. */
    private void advance() {
        switching = true;
        int upcoming = store.getInt("pos", 0) + 1;
        if (hw && nextStillPos == upcoming && nextStill != null) {
            // Crossfade from this video to the next one's first frame, then start it underneath.
            still.setImageBitmap(nextStill);
            label.animate().alpha(0f).setDuration(400).start();
            cover.animate().cancel();
            cover.animate().alpha(1f).setDuration(700).withEndAction(() -> {
                store.edit().putInt("pos", upcoming).apply();
                play();
            }).start();
            return;
        }
        holdFrame(() -> {
            hideVideo();   // the still is the same picture: nothing visibly changes
            label.animate().alpha(0f).setDuration(400).start();
            store.edit().putInt("pos", store.getInt("pos", 0) + 1).apply();
            play();
        });
    }

    private void stop() {
        MediaPlayer mp = player;
        player = null;
        if (mp != null) {
            try {
                mp.release();
            } catch (Exception ignored) {
            }
        }
    }

    @Override
    public void onSurfaceTextureAvailable(SurfaceTexture st, int w, int h) {
        overscan(w, h);
        surface = new Surface(st);
        play();
    }

    @Override
    public void onSurfaceTextureSizeChanged(SurfaceTexture st, int w, int h) {
        overscan(w, h);
    }

    /**
     * Apple's aerial videos carry a few rows of speckled junk at their very top edge, which a TV's own
     * player hides with overscan. Zoom 1.2% about the centre: about 6 px off the top and bottom.
     */
    private void overscan(int w, int h) {
        android.graphics.Matrix m = new android.graphics.Matrix();
        m.setScale(1.012f, 1.012f, w / 2f, h / 2f);
        texture.setTransform(m);
    }

    @Override
    public void surfaceCreated(android.view.SurfaceHolder holder) {
        surface = holder.getSurface();
        play();
    }

    @Override
    public void surfaceChanged(android.view.SurfaceHolder holder, int format, int w, int h) {
    }

    @Override
    public void surfaceDestroyed(android.view.SurfaceHolder holder) {
        stop();
        surface = null;
    }

    @Override
    public boolean onSurfaceTextureDestroyed(SurfaceTexture st) {
        stop();
        if (surface != null) surface.release();
        surface = null;
        return true;
    }

    @Override
    public void onSurfaceTextureUpdated(SurfaceTexture st) {
    }
}
