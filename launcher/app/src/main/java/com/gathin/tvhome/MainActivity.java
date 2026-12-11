package com.gathin.tvhome;

import android.app.Activity;
import android.app.ActivityManager;
import android.app.Dialog;
import android.content.ActivityNotFoundException;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ApplicationInfo;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.Rect;
import android.graphics.Shader;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.hardware.usb.UsbConstants;
import android.hardware.usb.UsbDevice;
import android.hardware.usb.UsbManager;
import android.media.tv.TvContract;
import android.media.tv.TvInputInfo;
import android.media.tv.TvInputManager;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.NetworkRequest;
import android.net.Uri;
import android.net.wifi.WifiInfo;
import android.net.wifi.WifiManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.os.storage.StorageManager;
import android.os.storage.StorageVolume;
import android.provider.Settings;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.TextPaint;
import android.text.TextUtils;
import android.transition.ChangeBounds;
import android.transition.TransitionManager;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewTreeObserver;
import android.view.ViewGroup;
import android.view.Window;
import android.view.animation.AnimationUtils;
import android.view.animation.LayoutAnimationController;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.PopupWindow;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.dynamicanimation.animation.DynamicAnimation;
import androidx.dynamicanimation.animation.FloatPropertyCompat;
import androidx.dynamicanimation.animation.SpringAnimation;
import androidx.dynamicanimation.animation.SpringForce;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import java.io.File;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * tvOS style home: black, a pinned dock row, an app grid, and one glass highlight that springs between tiles.
 */
public class MainActivity extends Activity implements AppAdapter.TileListener {

    /** Tiles per row and dock slots (res/values/config.xml, columns). Set in onCreate. */
    static int COLUMNS = 4;
    private static final long MINUTE_MS = 60_000L;
    private String liveTvPkg;
    private String liveTvAction;
    private String inputAction;
    private String sourcePanelService;
    private String sourcePanelAction;

    private AppAdapter adapter;
    private RecyclerView grid;
    private FrameLayout root;
    /** The glass card for what plays in the background (Home settings: Now playing card). */
    private NowPlaying nowPlaying;
    /** Full-screen music mode: opens after MUSIC_IDLE_MS on Home with music playing (or from the card). */
    private MusicMode musicMode;
    private static final long MUSIC_IDLE_MS = 25_000L;
    private final Runnable openMusic = this::maybeOpenMusic;
    /** Up is being held (a repeat arrived): its release opens the pills' path, not the Now playing card. */
    private boolean upHeld;
    private GlassView glass;
    private View ambient;
    private TextView heroName;
    private int ambientColor = -1;
    private boolean heroShown;
    private TextView greeting;
    private View btnInputs;
    private View btnUsb;
    private TextView btnMemory;
    private TextView btnAerial;
    private TextView btnWifi;
    private TextView weather;
    private boolean weatherOn, fahrenheit;
    /** The top-bar pills, left to right. Memory leads, so the right-aligned others keep their places. */
    private static final int[] PILLS = {R.id.btnAerial, R.id.btnMemory, R.id.btnInputs, R.id.btnUsb, R.id.btnWifi, R.id.btnSettings};
    private ViewGroup topButtons;
    private TextView shamsiDate;
    private boolean shamsi;
    private String vpnApp;
    /** Null until the first Wi-Fi check, then tracks state so a toast fires only on an actual change. */
    private Boolean wifiTransportUp;
    private SpringAnimation springX, springY;
    private float glassTargetX, glassTargetY;
    // How far the grid has scrolled the glass. springY works without it, in grid content space, so a
    // scroll moves the glass in lockstep with its tile instead of becoming a moving spring target.
    private float glassScrollShift;
    private float glassScrollShiftX;
    /** Focus changes closer together than this snap the glow instead of springing it. */
    private static final long FAST_MOVE_MS = 220;
    private long lastGlassMoveAt;
    /** Left/Right is being held (key repeats arriving). */
    private boolean holdingDpad;
    /** LauncherPrefs revision this Home was built with; a newer one rebuilds it on resume. */
    private int prefsRev;
    /** Rebuilds Home shortly after a settings change, so the panel over it previews the result. */
    private final Runnable rebuildForPrefs = this::recreate;
    private final android.content.SharedPreferences.OnSharedPreferenceChangeListener prefsListener = (sp, key) -> {
        if (LauncherPrefs.REV.equals(key)) return;
        if (LauncherPrefs.WALLPAPER_KEYS.contains(key)) {
            // Wallpaper only: crossfade it in place instead of rebuilding Home.
            this.handler.removeCallbacks(this.fadeWallpaper);
            this.handler.postDelayed(this.fadeWallpaper, 250);
            return;
        }
        this.rebuildPending = true;
        this.handler.removeCallbacks(this.rebuildForPrefs);
        this.handler.postDelayed(this.rebuildForPrefs, 350);   // a held Left/Right only rebuilds once it settles
    };
    private boolean rebuildPending;
    private final Runnable fadeWallpaper = () -> {
        LauncherPrefs p = LauncherPrefs.get(this);
        applyWallpaper(p, true);
        if (!rebuildPending) prefsRev = p.rev();   // nothing else changed: no rebuild when the panel closes
    };
    /** The view holding the current wallpaper and its dimming; null before the first one is set. */
    private View wallpaperLayer;
    private File themeWallpaper;
    private int backgroundColor;
    private int dockBottomDp;
    /** Day the daily wallpaper was picked for, or -1 when the wallpaper is not the daily one. */
    private long wallpaperDay = -1;
    private boolean glassShown;
    // Static so they survive the activity being destroyed while another app is open (low-memory TVs,
    // or Developer options → "Don't keep activities"); they only reset when the process dies.
    private static int lastFocused = 0;
    /** App of the last focused tile, so focus follows it when the app list changes. */
    private static String lastFocusedKey;
    private float density;
    /** Module cards (res/values/config.xml, module_cards): discovered on resume, shown only after the owner's Show. */
    private boolean moduleCards;
    /** Calmer motion for weak GPUs (config.xml, reduced_motion): stiff spring, short fades, no replay. */
    private boolean reducedMotion;
    /** hidden_apps as the adapter sees them (config.xml or a theme's config.json): a hidden app gets no card either. */
    private Set<String> hiddenApps = Collections.emptySet();
    private List<Cards.Card> cards = Collections.emptyList();
    /** The grid has been laid out and focused since the last resume; the card prompt waits for this. */
    private boolean tilesReady;
    private Dialog cardPrompt;
    /** Set when a decision could not be saved: no more prompts until the next resume, instead of asking in a loop. */
    private boolean promptsPaused;
    /** The Inputs or Module cards dropdown while one is open, so onPause can close it. */
    private PopupWindow openPopup;

    private final Handler handler = new Handler(Looper.getMainLooper());
    /** Refreshes the network pill when the connection changes: at boot Wi-Fi often connects after Home is shown. */
    private final ConnectivityManager.NetworkCallback networkCallback = new ConnectivityManager.NetworkCallback() {
        @Override
        public void onAvailable(@NonNull Network network) {
            handler.post(MainActivity.this::updateWifiLabel);
        }

        @Override
        public void onLost(@NonNull Network network) {
            handler.post(MainActivity.this::updateWifiLabel);
        }
    };
    /** Shows the Inputs pill once the TV registers an input: at boot HDMI inputs can appear after Home is shown. */
    private final TvInputManager.TvInputCallback inputCallback = new TvInputManager.TvInputCallback() {
        @Override
        public void onInputAdded(String inputId) {
            updateInputsButton();
        }

        @Override
        public void onInputRemoved(String inputId) {
            updateInputsButton();
        }
    };
    /** Listens for any VPN coming up or going down, even one this app's traffic is excluded from. */
    private final ConnectivityManager.NetworkCallback vpnCallback = new ConnectivityManager.NetworkCallback() {
        @Override
        public void onAvailable(@NonNull Network network) {
            handler.post(MainActivity.this::updateWifiLabel);
        }

        @Override
        public void onLost(@NonNull Network network) {
            handler.post(MainActivity.this::updateWifiLabel);
        }
    };
    private final IntentFilter packageFilter = new IntentFilter();
    private final BroadcastReceiver packageReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            // Updates send REMOVED followed by ADDED; keep the tile until the new APK is ready.
            if (Intent.ACTION_PACKAGE_REMOVED.equals(intent.getAction())
                    && intent.getBooleanExtra(Intent.EXTRA_REPLACING, false)) return;
            reloadApps(false);
        }
    };
    private final IntentFilter usbFilter = new IntentFilter();
    /** Shows a toast and refreshes the USB pill whenever a drive, controller, keyboard, etc. is plugged or unplugged. */
    private final BroadcastReceiver usbReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            UsbDevice device = intent.getParcelableExtra(UsbManager.EXTRA_DEVICE);
            // Skip the TV's own internal Wi-Fi/Bluetooth chip, which some boards expose as a permanent
            // USB device: a human never "connects" that, so it should not toast or raise the pill.
            if (device != null && !isRelevantUsbDevice(device)) return;
            String name = device != null && device.getProductName() != null && !device.getProductName().trim().isEmpty()
                    ? device.getProductName().trim() : getString(R.string.usb_device);
            boolean attached = UsbManager.ACTION_USB_DEVICE_ATTACHED.equals(intent.getAction());
            Toast.makeText(MainActivity.this,
                    getString(attached ? R.string.usb_connected : R.string.usb_disconnected, name),
                    Toast.LENGTH_SHORT).show();
            updateUsbButton();
        }
    };
    private final Runnable minuteTick = new Runnable() {
        @Override
        public void run() {
            updateGreeting();
            updateWifiLabel();
            updateMemoryLabel();
            refreshWeather();
            // Daily wallpaper: past midnight, rebuild Home with the next one.
            if (wallpaperDay >= 0 && Wallpapers.today() != wallpaperDay) {
                applyWallpaper(LauncherPrefs.get(MainActivity.this), true);   // past midnight: crossfade to the next
            }
            handler.postDelayed(this, MINUTE_MS);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);
        density = getResources().getDisplayMetrics().density;
        // config.xml, overlaid by config.json from a pushed theme (see Config and tools/theme.sh).
        Config cfg = Config.load(this);
        // One scrolling dock row and no grid: every position counts as the dock, so the row logic below
        // (Up stays, Down stays, the ends don't wrap) applies to the whole list.
        COLUMNS = 1000;
        // The owner's choices from the launcher settings (hold OK on the Settings icon).
        LauncherPrefs prefs = LauncherPrefs.get(this);
        prefsRev = prefs.rev();
        AppAdapter.DOCK_DP = prefs.iconDp();
        AppAdapter.DOCK_GAP_DP = prefs.gapDp();
        AppAdapter.DOCK_VISIBLE = prefs.visible();
        AppAdapter.CAPSULE = prefs.getInt(LauncherPrefs.DOCK_STYLE, 0) == 1;
        dockNameOn = prefs.getBool(LauncherPrefs.DOCK_NAME, false);
        autoHide = prefs.getBool(LauncherPrefs.DOCK_AUTOHIDE, false);
        dockBottomDp = prefs.bottomDp();
        applyClockPrefs(prefs);
        addBottomShade(prefs);
        LauncherPrefs.store(this).registerOnSharedPreferenceChangeListener(prefsListener);
        reducedMotion = cfg.reducedMotion;
        liveTvPkg = cfg.liveTvPackage;
        liveTvAction = cfg.liveTvAction;
        inputAction = cfg.inputAction;
        sourcePanelService = cfg.sourcePanelService;
        sourcePanelAction = cfg.sourcePanelAction;

        root = findViewById(R.id.root);
        nowPlaying = new NowPlaying(this, root, () -> focusTile(lastFocused));
        musicMode = new MusicMode(this, root, nowPlaying);
        nowPlaying.setMusicMode(musicMode);
        root.setBackgroundColor(cfg.backgroundColor);
        backgroundColor = cfg.backgroundColor;
        themeWallpaper = cfg.wallpaper;
        applyWallpaper(prefs, false);
        glass = findViewById(R.id.glass);
        ambient = findViewById(R.id.ambient);
        // The focused app's colour glow (Home settings: App colour glow).
        if (!prefs.getBool(LauncherPrefs.GLOW)) ambient.setVisibility(View.GONE);
        heroName = findViewById(R.id.heroName);
        greeting = findViewById(R.id.greeting);
        btnWifi = findViewById(R.id.btnWifi);
        shamsiDate = findViewById(R.id.shamsiDate);
        shamsi = cfg.shamsiDate;
        if (shamsi) {
            shamsiDate.setVisibility(View.VISIBLE);
            TextView date = findViewById(R.id.date);
            date.setTextSize(11f);
            date.setPadding(0, (int) (4 * density), 0, 0);
        }
        vpnApp = cfg.vpnApp;
        moduleCards = cfg.moduleCards;
        hiddenApps = new HashSet<>(cfg.hiddenApps);

        grid = findViewById(R.id.grid);
        grid.setLayoutManager(new LinearLayoutManager(this, LinearLayoutManager.HORIZONTAL, false) {
            @Override
            public boolean requestChildRectangleOnScreen(@NonNull RecyclerView parent, @NonNull View child,
                                                         @NonNull Rect rect, boolean immediate, boolean focusedChildVisible) {
                // Scroll the whole item (icon plus its gap) into view, not just the focused icon, so the
                // first and last icons keep the same inset from the band as when Home opens.
                rect.set(0, 0, child.getWidth(), child.getHeight());
                // Held D-pad: jump instead of animating, so the focused icon is always inside the dock.
                return super.requestChildRectangleOnScreen(parent, child, rect, immediate || holdingDpad,
                        focusedChildVisible);
            }
        });
        grid.setClipChildren(true);   // icons scrolling past the dock's ends are cut at the band
        grid.setClipToPadding(true);  // and scrolling keeps the end icons inside the side padding
        grid.setHasFixedSize(true);
        grid.setItemAnimator(null);
        grid.addItemDecoration(new DockDecoration(COLUMNS, density));
        int enterAnim = reducedMotion ? R.anim.tile_enter_reduced : R.anim.tile_enter;
        float enterDelay = reducedMotion ? 0f : 0.06f;
        grid.setLayoutAnimation(new LayoutAnimationController(
                AnimationUtils.loadAnimation(this, enterAnim), enterDelay));
        adapter = new AppAdapter(this, this, COLUMNS, cfg);
        grid.setAdapter(adapter);

        // tvOS layout: push the dock row towards the bottom of the screen, leaving room for
        // rows_below_dock grid rows under it; the rest of the grid stays below until you press Down.
        grid.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            int h = b - t;
            // Place the dock so the bottom of its band sits dockBottomDp above the screen edge: the icon
            // starts below the item's top padding (8dp) and the decoration's top offset (6dp), and the band
            // reaches PAD_DP below the icon. The item's unused name area just hangs off the bottom.
            int iconTopInItem = (int) ((6 + 8 + AppAdapter.DOCK_HEADROOM_DP) * density);
            int want = Math.max(0, h - (int) ((dockBottomDp + DockDecoration.PAD_DP) * density)
                    - AppAdapter.dockTilePx(density) - iconTopInItem);
            if (grid.getPaddingTop() != want) {
                // Posted: a padding change from inside this layout pass is not laid out again, and the
                // sideways dock never scrolls vertically to make up for it.
                grid.post(() -> {
                    grid.setPadding(grid.getPaddingLeft(), want, grid.getPaddingRight(), grid.getPaddingBottom());
                    realignGlassAfterLayout();
                });
            }
        });
        adapter.registerAdapterDataObserver(new RecyclerView.AdapterDataObserver() {
            @Override
            public void onChanged() {
                sizeDock();
            }
        });
        sizeDock();

        // While the dock scrolls or the D-pad is held, put the glow on the focused icon every frame:
        // shifting it by scroll deltas drifts off the dock over a long held scroll.
        grid.getViewTreeObserver().addOnPreDrawListener(() -> {
            if (glassShown && (grid.getScrollState() != RecyclerView.SCROLL_STATE_IDLE
                    || SystemClock.uptimeMillis() - lastGlassMoveAt < FAST_MOVE_MS)) {
                pinGlassToFocus();
            }
            return true;
        });

        // Keep the glass glued to its tile while the grid scrolls.
        grid.addOnScrollListener(new RecyclerView.OnScrollListener() {
            @Override
            public void onScrolled(@NonNull RecyclerView rv, int dx, int dy) {
                if (!glassShown) return;
                glassTargetX -= dx;
                glassTargetY -= dy;
                glassScrollShiftX -= dx;
                glassScrollShift -= dy;
                glass.setTranslationX(glass.getTranslationX() - dx);
                glass.setTranslationY(glass.getTranslationY() - dy);
            }
        });

        // Liquid feel: soft springs on the highlight's position.
        springX = new SpringAnimation(glass, new FloatPropertyCompat<View>("glassContentX") {
            @Override
            public float getValue(View v) {
                return v.getTranslationX() - glassScrollShiftX;
            }

            @Override
            public void setValue(View v, float value) {
                v.setTranslationX(value + glassScrollShiftX);
            }
        });
        springY = new SpringAnimation(glass, new FloatPropertyCompat<View>("glassContentY") {
            @Override
            public float getValue(View v) {
                return v.getTranslationY() - glassScrollShift;
            }

            @Override
            public void setValue(View v, float value) {
                v.setTranslationY(value + glassScrollShift);
            }
        });
        for (SpringAnimation s : new SpringAnimation[]{springX, springY}) {
            if (reducedMotion) {
                // Stiff and almost critically damped: settles in a few frames instead of oscillating,
                // and stops once the highlight is within 1.5 px of its tile.
                s.setSpring(new SpringForce().setStiffness(1400f).setDampingRatio(0.95f));
                s.setMinimumVisibleChange(1.5f);
            } else {
                // Snappier than before so the glow keeps up with the dock; a little bounce stays.
                s.setSpring(new SpringForce().setStiffness(520f).setDampingRatio(0.72f));
            }
        }

        btnInputs = findViewById(R.id.btnInputs);
        btnUsb = findViewById(R.id.btnUsb);
        btnMemory = findViewById(R.id.btnMemory);
        View btnSettings = findViewById(R.id.btnSettings);
        btnInputs.setOnClickListener(v -> showInputs());
        btnUsb.setOnClickListener(v -> openUsbDevice());
        btnMemory.setOnClickListener(v -> showMemory());
        btnAerial = findViewById(R.id.btnAerial);
        btnAerial.setOnClickListener(v -> {
            if (aerial != null) aerial.next();
        });
        btnAerial.setVisibility(aerial != null ? View.VISIBLE : View.GONE);
        btnWifi.setOnClickListener(v -> openNetworkPill());
        btnWifi.setOnLongClickListener(v -> {
            open(systemIntent(Settings.ACTION_WIFI_SETTINGS));
            return true;
        });
        btnSettings.setOnClickListener(v -> open(systemIntent(Settings.ACTION_SETTINGS)));
        btnSettings.setOnLongClickListener(v -> {
            if (!moduleCards) return false;   // off: a long press does nothing, as before the feature
            showModuleCards();
            return true;
        });

        // Keep focus on the top bar at its ends and at the top: Android's focus finder would otherwise
        // jump to a tile far below when there is nothing in that direction.
        View.OnKeyListener pillKeys = (v, keyCode, event) -> {
            if (event.getAction() != KeyEvent.ACTION_DOWN) return false;
            if (keyCode == KeyEvent.KEYCODE_DPAD_UP) return true;
            if (keyCode == KeyEvent.KEYCODE_DPAD_DOWN) {
                // Back to the dock tile Up came from, not wherever the focus finder lands.
                focusTile(lastFocused % COLUMNS);
                return true;
            }
            if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT) {
                // The left end is the first pill shown: Inputs and USB hide when there is nothing to list.
                for (int id : PILLS) {
                    View pill = findViewById(id);
                    if (pill.getVisibility() == View.VISIBLE) return pill == v;
                }
                return false;
            }
            return keyCode == KeyEvent.KEYCODE_DPAD_RIGHT && v.getId() == R.id.btnSettings;
        };
        btnInputs.setOnKeyListener(pillKeys);
        btnUsb.setOnKeyListener(pillKeys);
        btnMemory.setOnKeyListener(pillKeys);
        btnAerial.setOnKeyListener(pillKeys);
        btnWifi.setOnKeyListener(pillKeys);
        btnSettings.setOnKeyListener(pillKeys);

        // Pills show only their icon until focused, then grow to show the label.
        topButtons = findViewById(R.id.topButtons);
        View.OnFocusChangeListener pillFocus = (v, hasFocus) -> {
            TransitionManager.beginDelayedTransition(topButtons, new ChangeBounds().setDuration(160));
            applyPillLabel((TextView) v);
        };
        for (TextView pill : new TextView[]{btnAerial, (TextView) btnInputs, (TextView) btnUsb, btnMemory, btnWifi, (TextView) btnSettings}) {
            if (pill.getTag() == null) pill.setTag(pill.getText());
            applyPillLabel(pill);
            pill.setOnFocusChangeListener(pillFocus);
        }

        // Hide the glass when focus leaves the tiles.
        getWindow().getDecorView().getViewTreeObserver().addOnGlobalFocusChangeListener((oldF, newF) -> {
            boolean onTile = newF != null && newF.getId() == R.id.card;
            if (!onTile) hideGlass();
            // The pills only stay up while one of them has focus.
            if (newF != null && newF.getParent() != topButtons) showPills(false);
        });

        packageFilter.addAction(Intent.ACTION_PACKAGE_ADDED);
        packageFilter.addAction(Intent.ACTION_PACKAGE_REMOVED);
        packageFilter.addAction(Intent.ACTION_PACKAGE_CHANGED);
        packageFilter.addDataScheme("package");
        usbFilter.addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED);
        usbFilter.addAction(UsbManager.ACTION_USB_DEVICE_DETACHED);

        ConnectivityManager cm = getSystemService(ConnectivityManager.class);
        TvInputManager tim = (TvInputManager) getSystemService(TV_INPUT_SERVICE);
        if (tim != null) tim.registerCallback(inputCallback, handler);
        if (cm != null) {
            cm.registerDefaultNetworkCallback(networkCallback);
            cm.registerNetworkCallback(new NetworkRequest.Builder()
                    .addTransportType(NetworkCapabilities.TRANSPORT_VPN)
                    .removeCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
                    .build(), vpnCallback);
        }
    }

    /**
     * A theme's full-screen picture behind everything. Decoded once, downsampled to the screen so a 4K
     * JPEG costs a 1080p bitmap at most (about 8 MB), which is the price of a wallpaper on a 1 GB TV.
     */
    /** A full-screen view of this picture, or null when it cannot be decoded. */
    private View loadWallpaper(File file) {
        try {
            android.util.DisplayMetrics dm = getResources().getDisplayMetrics();
            android.graphics.BitmapFactory.Options opts = new android.graphics.BitmapFactory.Options();
            opts.inJustDecodeBounds = true;
            android.graphics.BitmapFactory.decodeFile(file.getPath(), opts);
            int sample = 1;
            while (opts.outWidth / (sample * 2) >= dm.widthPixels && opts.outHeight / (sample * 2) >= dm.heightPixels) sample *= 2;
            opts.inJustDecodeBounds = false;
            opts.inSampleSize = sample;
            opts.inPreferredConfig = android.graphics.Bitmap.Config.RGB_565;   // no alpha needed, half the memory
            android.graphics.Bitmap bmp = android.graphics.BitmapFactory.decodeFile(file.getPath(), opts);
            if (bmp == null) return null;
            return wallpaperView(bmp);
        } catch (Exception | OutOfMemoryError e) {
            // A bad or huge picture must never take the home screen down; the plain colour stays.
            return null;
        }
    }

    private View wallpaperView(android.graphics.Bitmap bmp) {
        android.widget.ImageView wall = new android.widget.ImageView(this);
        wall.setScaleType(android.widget.ImageView.ScaleType.CENTER_CROP);
        wall.setImageBitmap(bmp);
        return wall;
    }

    /**
     * Puts the chosen wallpaper (built-in, a photo, the daily one, the theme's picture or none) behind
     * everything, dimmed as set. With fade, the new picture crossfades over the old one, which goes once
     * the fade has finished, so a change never flashes black.
     */
    private void applyWallpaper(LauncherPrefs prefs, boolean fade) {
        int wallpaper = prefs.getInt(LauncherPrefs.WALLPAPER, themeWallpaper != null ? Wallpapers.CUSTOM : Wallpapers.NONE);
        View wall = null;
        File photo = null;
        android.graphics.Bitmap look = null;   // what the big glass clock is frosted from
        wallpaperDay = -1;
        if (wallpaper == Wallpapers.CUSTOM && themeWallpaper != null) {
            wall = loadWallpaper(photo = themeWallpaper);
        } else if (wallpaper == Wallpapers.DAILY) {
            wallpaperDay = Wallpapers.today();
            File today = Wallpapers.dailyFile(this);
            if (today != null) wall = loadWallpaper(photo = today);
            else wallpaper = Wallpapers.dailyPreset();   // no photos: today's built-in one, drawn below
        }
        if (aerial != null) aerial.release();
        aerial = null;
        if (wallpaper == Wallpapers.AERIAL) {
            // Aerial: the videos stream over today's photo (or today's built-in), which shows offline.
            File today = Wallpapers.dailyFile(this);
            View fallback = today != null ? loadWallpaper(today) : null;
            if (fallback == null) {
                android.util.DisplayMetrics dm = getResources().getDisplayMetrics();
                android.graphics.Bitmap bmp = Wallpapers.render(Wallpapers.dailyPreset(), dm.widthPixels, dm.heightPixels);
                if (bmp != null) fallback = wallpaperView(bmp);
            }
            wall = aerial = new AerialWallpaper(this, fallback, prefs);
            if (homeResumed) aerial.resume();
        }
        if (btnAerial != null) btnAerial.setVisibility(aerial != null ? View.VISIBLE : View.GONE);
        if (wall == null && wallpaper == Wallpapers.FILE) {
            File dir = getExternalFilesDir(Wallpapers.FOLDER);
            String name = prefs.getString(LauncherPrefs.WALL_FILE);
            if (dir != null && !name.isEmpty()) wall = loadWallpaper(photo = new File(dir, name));
        } else if (wall == null && wallpaper != Wallpapers.NONE) {
            android.util.DisplayMetrics dm = getResources().getDisplayMetrics();
            android.graphics.Bitmap bmp = Wallpapers.render(wallpaper, dm.widthPixels, dm.heightPixels);
            if (bmp != null) wall = wallpaperView(bmp);
            look = bmp;
        }
        FrameLayout layer = new FrameLayout(this);
        FrameLayout.LayoutParams fill = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT);
        if (wall != null) {
            layer.addView(wall, fill);
            int dim = prefs.getInt(LauncherPrefs.WALL_DIM, LauncherPrefs.DEF_WALL_DIM);
            if (dim > 0) {
                View veil = new View(this);
                veil.setBackgroundColor(Math.round(255 * Math.min(100, dim) / 100f) << 24);
                layer.addView(veil, new FrameLayout.LayoutParams(fill));
            }
        } else {
            layer.setBackgroundColor(backgroundColor);   // none: fade back to the plain colour
        }
        if (aerial != null) {
            look = aerial.lastFrame();
            // The big glass clock's frost follows the aerial video: each kept frame, a new fill.
            aerial.setFrameListener(frame -> {
                if (depth == null && LauncherPrefs.get(this).getInt(LauncherPrefs.CLOCK_STYLE, 0) == 1) frostFrom(frame);
            });
        } else if (photo != null && wall != null) {
            look = decodeLayer(photo, 16, android.graphics.Bitmap.Config.RGB_565);
        }
        applyDepth(wall != null ? photo : null, prefs, look);
        // The new layer goes just above the old wallpaper and under everything else.
        View old = wallpaperLayer;
        root.addView(layer, old != null ? root.indexOfChild(old) + 1 : 0, new FrameLayout.LayoutParams(fill));
        wallpaperLayer = layer;
        if (old == null || !fade) {
            if (old != null) root.removeView(old);
            return;
        }
        layer.setAlpha(0f);
        layer.animate().alpha(1f).setDuration(reducedMotion ? 250 : 700)
                .setInterpolator(new android.view.animation.DecelerateInterpolator())
                .withEndAction(() -> root.removeView(old)).start();
    }

    // ---- depth wallpapers ------------------------------------------------------------------------

    /**
     * A depth wallpaper (couch-tv's scenes, github.com/Seagey/couch-tv, MIT): when the photo has a
     * cut-out beside it, the scenery is drawn over the clock, the digits are filled with the photo's
     * frosted copy, and the clock moves so the skyline crosses its lower third. Any other wallpaper
     * puts the clock back where Home settings has it.
     */
    private void applyDepth(File photo, LauncherPrefs prefs, android.graphics.Bitmap look) {
        GlassClock clock = findViewById(R.id.clock);
        View block = findViewById(R.id.leftBlock);
        if (depth != null) root.removeView(depth);
        depth = null;
        clock.setPhotoFill(null);
        clock.setDarkGlass(false);
        clock.setLightGlass(false);
        ((GlassClock) findViewById(R.id.date)).setDarkGlass(false);
        weather.setTextColor(0xEBFFFFFF);
        block.setTranslationY(0f);
        block.setTranslationX(0f);
        File fgFile = Wallpapers.layer(photo, Wallpapers.FG);
        android.graphics.Bitmap fg = fgFile == null ? null
                : decodeLayer(fgFile, 1, android.graphics.Bitmap.Config.ARGB_8888);
        // Home settings' Clock style, Big glass: the depth wallpapers' clock on any wallpaper, shown whole.
        boolean big = prefs.getInt(LauncherPrefs.CLOCK_STYLE, 0) == 1;
        sceneClock(clock, fg != null || big, prefs);
        if (fg == null) {
            if (big) frostFrom(look);
            return;
        }
        // The header moves down behind the skyline, past its own box: let it draw there.
        ((ViewGroup) block.getParent()).setClipChildren(false);
        ((ViewGroup) block.getParent().getParent()).setClipChildren(false);
        File glassFile = Wallpapers.layer(photo, Wallpapers.GLASS);
        // The frosted copy is a blur anyway: a quarter of the size looks the same and costs 1/16.
        android.graphics.Bitmap glass = glassFile == null ? null
                : decodeLayer(glassFile, 4, android.graphics.Bitmap.Config.RGB_565);
        glassFill(glass);
        depth = new DepthLayer(this, fg, prefs.getInt(LauncherPrefs.WALL_DIM, LauncherPrefs.DEF_WALL_DIM));
        depth.cover(clock);
        View column = (View) block.getParent().getParent();
        root.addView(depth, root.indexOfChild(column) + 1, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        if (!depthFollowing) {
            // Re-place whenever the clock or the screen is laid out again (a wider time, a size change).
            depthFollowing = true;
            View.OnLayoutChangeListener follow = (v, l, t, r, b, ol, ot, or, ob) -> {
                if (depth == null) return;
                placeDepthClock();
                depth.invalidate();
            };
            clock.addOnLayoutChangeListener(follow);
            root.addOnLayoutChangeListener(follow);
        }
        depth.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> placeDepthClock());
    }

    /**
     * Fills the big clock's digits with this frosted copy of what is behind them, and picks the glass
     * for the sky's tone: pale and colourless (fog, overcast) dark glass, mid-dark (dusk, purple) lighter
     * glass. Null: plain white glass.
     */
    private void glassFill(android.graphics.Bitmap glass) {
        GlassClock clock = findViewById(R.id.clock);
        clock.setPhotoFill(glass);
        float[] tone = glass == null ? null : skyTone(glass);
        boolean pale = tone != null && tone[0] > 0.62f && tone[1] < 0.2f;
        clock.setDarkGlass(pale);
        clock.setLightGlass(tone != null && !pale && tone[0] < 0.62f);
        ((GlassClock) findViewById(R.id.date)).setDarkGlass(pale);   // the date and weather go dark with it
        weather.setTextColor(pale ? 0xE0303030 : 0xEBFFFFFF);
    }

    /**
     * The big glass clock without a depth wallpaper's ready-made frosted copy: make one, as couch-tv's
     * make-scene.py does (blurred, 1.3 times brighter, 1.25 times the colour). A copy at 1/16 of the
     * screen, stretched back over it, is the blur.
     */
    private void frostFrom(android.graphics.Bitmap look) {
        if (look == null) {
            glassFill(null);
            return;
        }
        int w = Math.max(1, getResources().getDisplayMetrics().widthPixels / 16);
        int h = Math.max(1, getResources().getDisplayMetrics().heightPixels / 16);
        android.graphics.Bitmap small = android.graphics.Bitmap.createScaledBitmap(look, w, h, true);
        android.graphics.Bitmap frost = android.graphics.Bitmap.createBitmap(w, h, android.graphics.Bitmap.Config.ARGB_8888);
        android.graphics.ColorMatrix m = new android.graphics.ColorMatrix();
        m.setSaturation(1.25f);
        android.graphics.ColorMatrix b = new android.graphics.ColorMatrix();
        b.setScale(1.3f, 1.3f, 1.3f, 1f);
        m.postConcat(b);
        Paint p = new Paint(Paint.FILTER_BITMAP_FLAG);
        p.setColorFilter(new android.graphics.ColorMatrixColorFilter(m));
        new android.graphics.Canvas(frost).drawBitmap(small, 0, 0, p);
        glassFill(frost);
    }

    /**
     * couch-tv's scene clock on a depth wallpaper: Antonio at weight 300, 37% of the screen's height
     * (their 25rem on a 1080p page), letter spacing -0.02em, pulled up under the date by the font's
     * empty space above the digits. Off, the clock goes back to Home settings' size and thickness.
     */
    private void sceneClock(GlassClock clock, boolean on, LauncherPrefs prefs) {
        ViewGroup.MarginLayoutParams lp = (ViewGroup.MarginLayoutParams) clock.getLayoutParams();
        if (on) {
            clock.setTypeface(getResources().getFont(R.font.antonio));
            clock.setFontVariationSettings("'wght' 300");
            clock.setLetterSpacing(-0.02f);
            clock.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, 0.37f * getResources().getDisplayMetrics().heightPixels);
            Paint.FontMetrics fm = clock.getPaint().getFontMetrics();
            Rect ink = new Rect();
            clock.getPaint().getTextBounds("0123456789", 0, 10, ink);
            lp.topMargin = Math.round(fm.ascent - ink.top + 10 * density);   // ascent and ink.top are negative
        } else {
            int size = prefs.clockSp();
            clock.setTypeface(getResources().getFont(R.font.outfit));
            clock.setFontVariationSettings("'wght' " + prefs.clockWeight());
            clock.setLetterSpacing(-0.03f);
            clock.setTextSize(size);
            lp.topMargin = prefs.showDate() || weatherOn ? Math.round(-0.18f * size * density) : 0;
        }
        clock.setLayoutParams(lp);
        clock.setScene(on);
        styleDate(on, prefs);
    }

    /**
     * The date and weather line: crisp white capitals, spaced wide, like a lock screen. Over the big glass
     * clock they take its Antonio, sized with the clock; over the classic clock, Outfit. Home settings'
     * Date size still scales both (20 is the default).
     */
    private void styleDate(boolean big, LauncherPrefs prefs) {
        TextView date = findViewById(R.id.date);
        float scale = prefs.dateSp() / (float) LauncherPrefs.DEF_DATE_SP;
        android.graphics.Typeface face = getResources().getFont(big ? R.font.antonio : R.font.outfit);
        float px = big ? 0.026f * getResources().getDisplayMetrics().heightPixels * scale   // 28px at 1080p
                : 15.5f * scale * getResources().getDisplayMetrics().scaledDensity;
        for (TextView t : new TextView[]{date, weather}) {
            t.setTypeface(face);
            t.setFontVariationSettings(big ? "'wght' 400" : "'wght' 500");
            t.setAllCaps(true);
            t.setLetterSpacing(big ? 0.16f : 0.12f);
            t.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, px);
        }
        weather.setShadowLayer(3 * density, 0, density, 0x66000000);
    }

    private DepthLayer depth;
    private boolean depthFollowing;
    /** Home settings: the focused app's name over the dock, and the dock fading away when idle. */
    private boolean dockNameOn, autoHide, dockHidden, swallowUp;
    private TextView dockName;
    private View bottomShade;
    private static final long IDLE_HIDE_MS = 15_000L;
    private final Runnable hideDock = this::hideDock;
    /** The Aerial wallpaper while it is the one chosen; it plays only while Home is resumed. */
    private AerialWallpaper aerial;
    private boolean homeResumed;
    private final int[] depthAt = new int[2], depthHere = new int[2];

    /**
     * couch-tv's rule: the scenery covers only the lower third of the digits, so the time stays easy to
     * read. Moves the header (date, weather and clock together), kept on screen and clear of the dock.
     */
    private void placeDepthClock() {
        GlassClock clock = findViewById(R.id.clock);
        View block = findViewById(R.id.leftBlock);
        if (depth == null || grid == null || clock.getWidth() == 0 || depth.getWidth() == 0
                || clock.getVisibility() != View.VISIBLE) return;
        float now = block.getTranslationY(), nowX = block.getTranslationX();
        clock.getLocationInWindow(depthAt);
        depth.getLocationInWindow(depthHere);
        float left = depthAt[0] - depthHere[0] - nowX, top = depthAt[1] - depthHere[1] - now;
        Rect ink = new Rect();
        clock.getPaint().getTextBounds("0123456789", 0, 10, ink);
        float digitTop = top + clock.getBaseline() + ink.top, digitH = -ink.top;
        // How far the digits can go: not above the screen's top edge, and (couch-tv's limit) ending in the
        // top 62% of the screen, and at least 24dp above the dock.
        block.getLocationInWindow(depthAt);
        float blockTop = depthAt[1] - depthHere[1] - now;
        grid.getLocationInWindow(depthAt);
        float dockTop = depthAt[1] - depthHere[1] + grid.getPaddingTop();
        float highest = digitTop + 8 * density - blockTop;
        float lowest = Math.min(0.62f * depth.getHeight(), dockTop - 24 * density) - digitH;
        // Where: the centre when no digit's upper two-thirds is mostly hidden there (a peak behind the colon
        // or a gate's beams are fine, a head over a digit is not), else the side (couch-tv picks a side
        // too) that hides the least.
        float cw = clock.getWidth(), edge = 48 * density;
        CharSequence time = clock.getText();
        float[] bands = new float[time.length() * 2];
        int nb = 0;
        float at = 0f;
        for (int c = 0; c < time.length(); c++) {
            float cwid = clock.getPaint().measureText(time, c, c + 1);
            if (Character.isDigit(time.charAt(c))) {
                bands[nb++] = at;
                bands[nb++] = at + cwid;
            }
            at += cwid;
        }
        bands = java.util.Arrays.copyOf(bands, nb);
        float[] xs = {left, edge, depth.getWidth() - edge - cw};
        float bestX = left, want = -1, bestScore = Float.MAX_VALUE;
        for (int i = 0; i < xs.length; i++) {
            float s = depth.skylineY(xs[i], xs[i] + cw, 0.5f);
            if (s < 0) continue;
            // The skyline crosses the lower third of the digits (couch-tv: 0.66 of the way down).
            float top_ = Math.max(highest, Math.min(lowest, s - 0.66f * digitH));
            float[] placed = bands.clone();
            for (int k = 0; k < placed.length; k++) placed[k] += xs[i];
            // The lower third is meant to be behind the skyline; the upper two-thirds must stay readable.
            float cover = depth.worstCover(placed, top_, top_ + 0.66f * digitH);
            boolean ok = cover <= 0.45f;
            // A readable centre wins; then the readable side with the least hidden; then the least hidden.
            float score = (ok ? 0 : 10) + (i == 0 && ok ? -5 : 0) + cover;
            if (score < bestScore) {
                bestScore = score;
                bestX = xs[i];
                want = top_;
            }
        }
        if (want < 0) return;
        float shiftX = bestX - left;
        float shift = want - digitTop;
        if (Math.abs(shift - now) < 1f && Math.abs(shiftX - nowX) < 1f) return;
        block.setTranslationY(shift);
        block.setTranslationX(shiftX);
        clock.invalidate();   // the frosted fill follows the digits
        depth.invalidate();
    }

    /**
     * The sky where the clock usually sits (the middle of the upper half): its average brightness and
     * colourfulness, each 0 to 1.
     */
    private static float[] skyTone(android.graphics.Bitmap b) {
        int w = b.getWidth(), h = b.getHeight(), x0 = w / 5, x1 = w - w / 5, y1 = h / 2;
        int[] row = new int[x1 - x0];
        double light = 0, colour = 0;
        int n = 0;
        for (int y = 0; y < y1; y += 2) {
            b.getPixels(row, 0, row.length, x0, y, row.length, 1);
            for (int c : row) {
                int r = (c >> 16) & 0xFF, g = (c >> 8) & 0xFF, bl = c & 0xFF;
                int max = Math.max(r, Math.max(g, bl)), min = Math.min(r, Math.min(g, bl));
                light += (0.299 * r + 0.587 * g + 0.114 * bl) / 255.0;
                colour += max == 0 ? 0 : (max - min) / (double) max;
                n++;
            }
        }
        return n == 0 ? new float[]{0, 0} : new float[]{(float) (light / n), (float) (colour / n)};
    }

    /** A depth layer, downsampled by `sample`; null when it can't be read. */
    private android.graphics.Bitmap decodeLayer(File file, int sample, android.graphics.Bitmap.Config config) {
        try {
            android.graphics.BitmapFactory.Options opts = new android.graphics.BitmapFactory.Options();
            opts.inSampleSize = sample;
            opts.inPreferredConfig = config;
            return android.graphics.BitmapFactory.decodeFile(file.getPath(), opts);
        } catch (Exception | OutOfMemoryError e) {
            return null;   // the wallpaper still shows, just without depth
        }
    }

    /**
     * Home pressed while Home is already in front: singleTask delivers it here, then onResume runs.
     * Back to the top with the first dock tile focused, like the stock launcher. Back from an app
     * never comes this way, so returning to the app you left from is unchanged (#118).
     */
    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        if (intent == null || !intent.hasCategory(Intent.CATEGORY_HOME)) return;
        grid.scrollToPosition(0);
        lastFocused = 0;
        lastFocusedKey = adapter.getItemCount() > 0 ? adapter.keyAt(0) : null;
        // Home while already on Home: no onResume follows, so move the focus back to the first icon here.
        if (hasWindowFocus() && adapter.getItemCount() > 0) grid.post(() -> focusTile(0));
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (LauncherPrefs.get(this).rev() != prefsRev) {
            // Back from the launcher settings with changes: rebuild with the new sizes and order.
            recreate();
            return;
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(packageReceiver, packageFilter, Context.RECEIVER_NOT_EXPORTED);
            registerReceiver(usbReceiver, usbFilter, Context.RECEIVER_NOT_EXPORTED);
        } else {
            registerReceiver(packageReceiver, packageFilter);
            registerReceiver(usbReceiver, usbFilter);
        }
        tilesReady = false;
        promptsPaused = false;
        reloadApps(true);
        updateGreeting();
        updateWifiLabel();
        updateInputsButton();
        updateUsbButton();
        updateMemoryLabel();
        showWeather();
        refreshWeather();
        handler.postDelayed(minuteTick, MINUTE_MS);
        homeResumed = true;
        if (aerial != null) aerial.resume();
        nowPlaying.start();
        scheduleMusic();
        if (dockHidden) showDock();
        scheduleHide();
    }

    /** Rebuilds the tiles (and the module cards), then puts focus back where it was. */
    private void reloadApps(boolean animate) {
        // Capture the app before rebinding can move focus and overwrite its key.
        final String returnKey = lastFocusedKey;
        final int returnSlot = lastFocused;
        final boolean restoreFocus = animate || grid.hasFocus();
        if (restoreFocus) {
            glassShown = false;
            glass.setAlpha(0f);
            heroShown = false;
            heroName.setAlpha(0f);
            ambient.setAlpha(0f);
        }
        reloadTiles();
        if (animate && !reducedMotion) grid.scheduleLayoutAnimation();

        if (restoreFocus) {
            // Follow the same app, or the nearest remaining slot when it was removed.
            restoreFocus();
        } else {
            // A package change must not steal focus from a top button or the Inputs popup.
            int pos = adapter.positionOf(returnKey);
            lastFocused = Math.max(0, Math.min(pos >= 0 ? pos : returnSlot, adapter.getItemCount() - 1));
            lastFocusedKey = adapter.keyAt(lastFocused);
            if (pos < 0) hideHero();
            // A newly installed app may have brought a card with it.
            tilesReady = true;
            showCardPrompt();
        }
    }

    /**
     * Rebuilds the tiles; the module cards the owner chose to show stand in for their app's tile.
     * Every step into the card code runs under CardFeature: if it fails, the tiles are the ordinary
     * ones and cards stay off for this process.
     */
    private void reloadTiles() {
        // Read these before reload(): rebinding can move focus to the first tile and overwrite them.
        final String returnKey = lastFocusedKey;
        final int returnSlot = lastFocused;
        final List<Cards.Card> none = Collections.emptyList();
        cards = moduleCards ? CardFeature.run(() -> Cards.discover(this, hiddenApps, Cards.load(Cards.storeFile(this))), none) : none;
        adapter.reload(cards.isEmpty() ? none : CardFeature.run(() -> Cards.shown(cards), none));
        lastFocusedKey = returnKey;
        lastFocused = returnSlot;
    }

    /**
     * Return to the app we left from, or the same slot if that app is gone. Always refocus: after
     * reload() the view that holds focus may no longer show the app it had.
     */
    private void restoreFocus() {
        final String returnKey = lastFocusedKey;
        final int returnSlot = lastFocused;
        grid.post(() -> {
            int pos = adapter.positionOf(returnKey);
            focusTile(pos >= 0 ? pos : returnSlot);
            tilesReady = true;
            showCardPrompt();
        });
    }

    @Override
    protected void onPause() {
        super.onPause();
        unregisterReceiver(packageReceiver);
        unregisterReceiver(usbReceiver);
        handler.removeCallbacks(minuteTick);
        homeResumed = false;
        handler.removeCallbacks(hideDock);
        nowPlaying.stop();
        handler.removeCallbacks(openMusic);
        musicMode.close();
        if (aerial != null) aerial.pause();   // an app gets the video decoder and the connection
        // Nothing of ours stays on screen over another app; an undecided prompt simply returns next time.
        if (cardPrompt != null) cardPrompt.dismiss();
        if (openPopup != null) openPopup.dismiss();
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) showCardPrompt();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        handler.removeCallbacks(rebuildForPrefs);
        if (aerial != null) aerial.release();
        LauncherPrefs.store(this).unregisterOnSharedPreferenceChangeListener(prefsListener);
        ConnectivityManager cm = getSystemService(ConnectivityManager.class);
        TvInputManager tim = (TvInputManager) getSystemService(TV_INPUT_SERVICE);
        if (tim != null) tim.unregisterCallback(inputCallback);
        if (cm != null) {
            cm.unregisterNetworkCallback(networkCallback);
            cm.unregisterNetworkCallback(vpnCallback);
        }
    }

    @Override
    public void onBackPressed() {
        // Home screen: Back goes nowhere.
    }

    /** The dock shows at most DOCK_VISIBLE icons, centred; the rest scroll in from the right. */
    private void sizeDock() {
        int shown = Math.min(Math.max(adapter.getItemCount(), 1), AppAdapter.DOCK_VISIBLE);
        int width = Math.round(shown * (AppAdapter.DOCK_DP + AppAdapter.DOCK_GAP_DP) * density
                + 2 * (DockDecoration.PAD_DP - AppAdapter.DOCK_GAP_DP / 2f) * density);
        // Side padding puts the first and last icon PAD_DP inside the band at either end of the scroll.
        int side = Math.round((DockDecoration.PAD_DP - AppAdapter.DOCK_GAP_DP / 2f) * density);
        // No bottom padding: the dock's height comes from the top padding alone (see the layout listener).
        if (grid.getPaddingLeft() != side || grid.getPaddingBottom() != 0) {
            grid.setPadding(side, grid.getPaddingTop(), side, 0);
        }
        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) grid.getLayoutParams();
        if (lp.width == width) return;
        lp.width = width;
        lp.gravity = Gravity.CENTER_HORIZONTAL;
        grid.setLayoutParams(lp);
        realignGlassAfterLayout();
    }

    /** Left edge for a glow of this width centred on centerX, kept within the dock's visible span. */
    private float clampToDock(float centerX, float width) {
        Rect d = new Rect(0, 0, grid.getWidth(), grid.getHeight());
        root.offsetDescendantRectToMyCoords(grid, d);
        float x = centerX - width / 2f;
        if (d.width() <= 0 || width >= d.width()) return x;
        return Math.max(d.left, Math.min(x, d.right - width));
    }

    /** Puts the glow exactly over the focused icon, from where it is laid out now, with no spring. */
    /** The capsule dock lifts the focused icon; the highlight rises with it. */
    private float glassLift() {
        return AppAdapter.CAPSULE ? AppAdapter.LIFT_DP * density : 0f;
    }

    private void pinGlassToFocus() {
        View card = getCurrentFocus();
        if (card == null || card.getId() != R.id.card || card.getWidth() == 0) return;
        Rect r = new Rect(0, 0, card.getWidth(), card.getHeight());
        root.offsetDescendantRectToMyCoords(card, r);
        float x = clampToDock(r.exactCenterX(), glass.getWidth());
        float y = r.exactCenterY() - glass.getHeight() / 2f - glassLift();
        if (glass.getTranslationX() == x && glass.getTranslationY() == y) return;
        springX.cancel();
        springY.cancel();
        glass.setTranslationX(x);
        glass.setTranslationY(y);
    }

    /** The dock moved (padding or width changed): put the highlight back on the focused icon once laid out. */
    private void realignGlassAfterLayout() {
        grid.getViewTreeObserver().addOnGlobalLayoutListener(new ViewTreeObserver.OnGlobalLayoutListener() {
            @Override
            public void onGlobalLayout() {
                grid.getViewTreeObserver().removeOnGlobalLayoutListener(this);
                View f = getCurrentFocus();
                if (f == null || f.getId() != R.id.card) return;
                RecyclerView.ViewHolder vh = grid.findContainingViewHolder(f);
                if (vh != null && vh.getBindingAdapterPosition() != RecyclerView.NO_POSITION) {
                    onTileFocused(vh.getBindingAdapterPosition(), f);
                }
            }
        });
    }

    @Override
    public void onOpenLauncherSettings() {
        open(new Intent(this, LauncherSettingsActivity.class));
    }

    /**
     * A black-to-transparent gradient over the bottom of the screen, under the dock and over any wallpaper
     * or glow, so the dock stays legible on a bright background (Home settings: Bottom shade).
     */
    private void addBottomShade(LauncherPrefs prefs) {
        int strength = prefs.getInt(LauncherPrefs.SHADE, LauncherPrefs.DEF_SHADE);
        if (strength <= 0) return;
        int a = Math.round(255 * Math.min(100, strength) / 100f);
        GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{0x00000000, (Math.round(a * 0.18f) << 24), (Math.round(a * 0.6f) << 24), (a << 24)});
        View shade = new View(this);
        shade.setBackground(g);
        View column = (View) findViewById(R.id.leftBlock).getParent().getParent();
        int height = Math.round(prefs.getInt(LauncherPrefs.SHADE_HEIGHT, LauncherPrefs.DEF_SHADE_HEIGHT) * density);
        bottomShade = shade;
        FrameLayout screen = findViewById(R.id.root);   // runs before the root field is set
        screen.addView(shade, screen.indexOfChild(column),
                new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, height, Gravity.BOTTOM));
    }

    /** Clock size and which of clock and date show, from the launcher settings. */
    private void applyClockPrefs(LauncherPrefs prefs) {
        TextView clock = findViewById(R.id.clock);
        TextView date = findViewById(R.id.date);
        int size = prefs.clockSp();
        clock.setTextSize(size);
        clock.setFontVariationSettings("'wght' " + prefs.clockWeight());
        int shadow = prefs.getInt(LauncherPrefs.CLOCK_SHADOW, LauncherPrefs.DEF_CLOCK_SHADOW);
        ((GlassClock) clock).setShadowStrength(shadow);
        ((GlassClock) date).setShadowStrength(shadow);
        date.setTextSize(prefs.dateSp());
        // Header position, measured from the screen's top edge. The screen column's own top padding would
        // clip a header placed above it, so it goes, and the pills keep their old spot with a margin instead.
        View block = findViewById(R.id.leftBlock);
        View column = (View) block.getParent().getParent();
        column.setPadding(column.getPaddingLeft(), 0, column.getPaddingRight(), column.getPaddingBottom());
        ViewGroup.MarginLayoutParams blp = (ViewGroup.MarginLayoutParams) block.getLayoutParams();
        blp.topMargin = Math.round(prefs.clockTopDp() * density);
        block.setLayoutParams(blp);
        View pills = findViewById(R.id.topButtons);
        ViewGroup.MarginLayoutParams tlp = (ViewGroup.MarginLayoutParams) pills.getLayoutParams();
        tlp.topMargin = Math.round((26 + 8) * density);
        pills.setLayoutParams(tlp);
        clock.setVisibility(prefs.showClock() ? View.VISIBLE : View.GONE);
        date.setVisibility(prefs.showDate() ? View.VISIBLE : View.GONE);
        // Weather beside the date, the same size; on its own when the date is off.
        weather = findViewById(R.id.weather);
        weatherOn = prefs.getBool(LauncherPrefs.WEATHER, false);
        fahrenheit = prefs.getInt(LauncherPrefs.WEATHER_UNIT, 0) == 1;
        weather.setTextSize(prefs.dateSp());
        ViewGroup.MarginLayoutParams wlp = (ViewGroup.MarginLayoutParams) weather.getLayoutParams();
        wlp.setMarginStart(prefs.showDate() ? Math.round(18 * density) : 0);
        weather.setLayoutParams(wlp);
        showWeather();
        // Pull the digits up under the date by most of the font's empty ascent (0.18em), leaving a small gap.
        ViewGroup.MarginLayoutParams lp = (ViewGroup.MarginLayoutParams) clock.getLayoutParams();
        lp.topMargin = prefs.showDate() || weatherOn ? Math.round(-0.18f * size * density) : 0;
        clock.setLayoutParams(lp);
    }

    @Override
    public void onOpenSettings() {
        open(systemIntent(Settings.ACTION_SETTINGS));
    }

    // ---- glass highlight -------------------------------------------------------------------------

    @Override
    public void onTileFocused(int position, View card) {
        lastFocused = position;
        lastFocusedKey = adapter.keyAt(position);
        // Tile rect in root coordinates, using layout positions (ignores the scale animation).
        Rect r = new Rect(0, 0, card.getWidth(), card.getHeight());
        root.offsetDescendantRectToMyCoords(card, r);
        float pad = 6f * density;        // matches GlassView's glow inset
        float w = card.getWidth() * AppAdapter.FOCUS_SCALE + 2 * pad;
        float h = card.getHeight() * AppAdapter.FOCUS_SCALE + 2 * pad;
        float x = clampToDock(r.exactCenterX(), w);
        float y = r.exactCenterY() - h / 2f - glassLift();

        ViewGroup.LayoutParams lp = glass.getLayoutParams();
        if (lp.width != (int) w || lp.height != (int) h) {
            lp.width = (int) w;
            lp.height = (int) h;
            glass.setLayoutParams(lp);
            glass.setRadius(AppAdapter.cornerRadius(card.getWidth(), card.getHeight(), density) * AppAdapter.FOCUS_SCALE + pad);
        }
        glassTargetX = x;
        glassTargetY = y;
        long now = SystemClock.uptimeMillis();
        boolean fast = now - lastGlassMoveAt < FAST_MOVE_MS;
        lastGlassMoveAt = now;
        if (!glassShown) {
            springX.cancel();
            springY.cancel();
            glass.setTranslationX(x);
            glass.setTranslationY(y);
            // A hidden dock keeps its highlight hidden too (focus is restored behind it after a reload);
            // showDock() fades it back in with the rest of the dock.
            glass.animate().alpha(dockHidden ? 0f : 1f).setDuration(reducedMotion ? 100 : 180).start();
            glassShown = true;
        } else if (fast) {
            // Moving quickly (a held or rapidly pressed D-pad): no spring, or the glow trails behind and
            // floats over the wrong icon while the dock scrolls. Snap it onto the icon.
            springX.cancel();
            springY.cancel();
            glass.setTranslationX(x);
            glass.setTranslationY(y);
        } else {
            springX.animateToFinalPosition(x - glassScrollShiftX);
            springY.animateToFinalPosition(y - glassScrollShift);
        }
        View item = (View) card.getParent();
        if (position < COLUMNS) {
            // Dock: park it at the bottom of the screen and show the top shelf for this app.
            int decoratedTop = item.getTop() - (int) (6 * density);
            int dy = decoratedTop - grid.getPaddingTop();
            // A 1px mismatch used to start a scroll on every dock move. Only scroll when the row is
            // actually off; reduced motion does it in one jump so it does not fight the highlight.
            boolean scroll = Math.abs(dy) > (int) (8 * density);
            if (scroll) {
                if (reducedMotion) grid.scrollBy(0, dy);
                else grid.smoothScrollBy(0, dy);
            }
            showHero(position, scroll ? r.top - dy : r.top);
            showDockName(position, r.exactCenterX(), scroll ? r.top - dy : r.top);
        } else {
            hideHero();
            // Scroll just enough so the whole glass (not only the tile) is visible.
            Rect want = new Rect(0, -(int) pad * 2, item.getWidth(), item.getHeight() + (int) pad);
            grid.requestChildRectangleOnScreen(item, want, reducedMotion);
        }
    }

    // ---- music mode --------------------------------------------------------------------------------

    private void scheduleMusic() {
        handler.removeCallbacks(openMusic);
        if (homeResumed && LauncherPrefs.get(this).getBool(LauncherPrefs.MUSIC_MODE, true)) {
            handler.postDelayed(openMusic, MUSIC_IDLE_MS);
        }
    }

    private void maybeOpenMusic() {
        if (!homeResumed || musicMode.isOpen()) return;
        if (nowPlaying.isPlaying() && openPopup == null && topButtons.getVisibility() != View.VISIBLE) {
            musicMode.open();
        } else {
            scheduleMusic();   // nothing playing (or busy): look again later
        }
    }

    // ---- dock name and auto-hide -----------------------------------------------------------------

    /** The focused app's name, small, centred over its icon and just above the dock's band. */
    private void showDockName(int position, float centerX, float tileTop) {
        if (!dockNameOn) return;
        if (dockName == null) {
            dockName = new TextView(this);
            dockName.setTextColor(0xF2FFFFFF);
            dockName.setTextSize(15);
            dockName.setTypeface(getResources().getFont(R.font.outfit));
            dockName.setFontVariationSettings("'wght' 500");
            dockName.setLetterSpacing(0.02f);
            dockName.setSingleLine(true);
            dockName.setShadowLayer(4 * density, 0, density, 0x80000000);
            dockName.setAlpha(0f);
            dockName.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            root.addView(dockName, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT));
        }
        String label = adapter.labelAt(position);
        Runnable place = () -> {
            dockName.setText(label);
            dockName.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED);
            float w = dockName.getMeasuredWidth();
            float x = Math.max(16 * density, Math.min(root.getWidth() - w - 16 * density, centerX - w / 2f));
            dockName.setX(x);
            dockName.setY(tileTop - DockDecoration.PAD_DP * density - 10 * density - dockName.getMeasuredHeight());
        };
        if (dockHidden) {
            place.run();
            return;
        }
        if (reducedMotion || dockName.getAlpha() < 0.01f) {
            place.run();
            dockName.animate().cancel();
            dockName.animate().alpha(1f).setDuration(reducedMotion ? 80 : 200).start();
            return;
        }
        dockName.animate().cancel();
        dockName.animate().alpha(0f).setDuration(90).withEndAction(() -> {
            place.run();
            dockName.animate().alpha(1f).setDuration(180).start();
        }).start();
    }

    /** Auto-hide: fade the dock out after 15 s without a key press on Home. */
    private void scheduleHide() {
        handler.removeCallbacks(hideDock);
        if (autoHide && homeResumed) handler.postDelayed(hideDock, IDLE_HIDE_MS);
    }

    private void dockViews(java.util.function.Consumer<View> each) {
        each.accept((View) grid.getParent());
        if (bottomShade != null) each.accept(bottomShade);
        if (dockName != null) each.accept(dockName);
        each.accept(glass);
    }

    private void hideDock() {
        // Not while something else is up: the top bar, a popup, or the focus off the dock.
        View f = getCurrentFocus();
        if (!autoHide || !homeResumed || openPopup != null || topButtons.getVisibility() == View.VISIBLE
                || f == null || f.getId() != R.id.card) {
            scheduleHide();
            return;
        }
        dockHidden = true;
        dockViews(v -> v.animate().alpha(0f).setDuration(reducedMotion ? 150 : 700).start());
    }

    private void showDock() {
        dockHidden = false;
        dockViews(v -> {
            float to = v == glass ? (glassShown ? 1f : 0f) : 1f;
            v.animate().alpha(to).setDuration(reducedMotion ? 80 : 250).start();
        });
        scheduleHide();
    }

    // ---- top shelf -------------------------------------------------------------------------------

    private void showHero(int position, float dockTopInRoot) {
        String label = adapter.labelAt(position);
        int color = adapter.ambientColorAt(position);
        float y = dockTopInRoot - 14 * density - 26 * density - heroName.getHeight();
        boolean changed = !label.contentEquals(heroName.getText());

        if (reducedMotion) {
            // Snap the shelf instead of sliding and fading it: each of those frames repaints the
            // full-screen panel, and this switch exists for the GPUs that cannot afford it.
            heroName.animate().cancel();
            heroName.setText(label);
            heroName.setY(y);
            heroName.setTranslationX(0f);
            heroName.setAlpha(1f);
            setAmbient(color);
            if (!heroShown) {
                ambient.setAlpha(0f);
                ambient.animate().alpha(1f).setDuration(160).start();
                heroShown = true;
            }
            return;
        }

        if (!heroShown) {
            heroName.setText(label);
            heroName.setY(y);
            heroName.setTranslationX(0f);
            heroName.animate().alpha(1f).setDuration(260).start();
            setAmbient(color);
            ambient.animate().alpha(1f).setDuration(600).start();
            heroShown = true;
        } else if (changed) {
            heroName.animate().alpha(0f).translationX(-12 * density).setDuration(120).withEndAction(() -> {
                heroName.setText(label);
                heroName.setY(y);
                heroName.setTranslationX(12 * density);
                heroName.animate().alpha(1f).translationX(0f).setDuration(200).start();
            }).start();
            if (color != ambientColor) {
                ambient.animate().alpha(0.35f).setDuration(200).withEndAction(() -> {
                    setAmbient(color);
                    ambient.animate().alpha(1f).setDuration(500).start();
                }).start();
            }
        } else {
            heroName.setY(y);
        }
    }

    /**
     * The glow used to be a full-screen radial GradientDrawable. On Android 10 that drawable is
     * drawn on the CPU, so fading it for half a second redrew 1920×1080 every frame and the
     * highlight looked like it was running at a few frames per second. A small bitmap stretched
     * over the screen is one texture; changing apps only uploads it once.
     */
    private void setAmbient(int color) {
        if (color == ambientColor && ambient.getBackground() != null) return;
        ambientColor = color;
        int c = color & 0x00FFFFFF;
        int w = 480;
        int h = 270;
        Bitmap bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bmp);
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        paint.setShader(new RadialGradient(
                w * 0.32f, h * 0.42f, w * 0.62f,
                new int[]{0x5C000000 | c, 0x26000000 | c, 0x00000000 | c},
                new float[]{0f, 0.45f, 1f},
                Shader.TileMode.CLAMP));
        canvas.drawRect(0, 0, w, h, paint);
        BitmapDrawable drawable = new BitmapDrawable(getResources(), bmp);
        drawable.setGravity(Gravity.FILL);
        ambient.setBackground(drawable);
    }

    private void hideHero() {
        if (dockName != null) dockName.animate().alpha(0f).setDuration(120).start();
        if (!heroShown) return;
        heroShown = false;
        heroName.animate().alpha(0f).setDuration(reducedMotion ? 100 : 160).start();
        ambient.animate().alpha(0f).setDuration(reducedMotion ? 140 : 300).start();
    }

    private void hideGlass() {
        if (!glassShown) return;
        glassShown = false;
        glass.animate().alpha(0f).setDuration(160).start();
    }

    // ---- navigation ------------------------------------------------------------------------------

    @Override
    public boolean onTileVerticalKey(int position, int keyCode) {
        int count = adapter.getItemCount();
        int target;
        // Horizontal: swallow the key at a row's ends so focus never wraps to the next row or
        // escapes up into the top bar. Mid-row moves fall through to the default focus search.
        if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT) {
            return position % COLUMNS == 0;
        }
        if (keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) {
            return position % COLUMNS == COLUMNS - 1 || position == count - 1;
        }
        if (keyCode == KeyEvent.KEYCODE_DPAD_UP) {
            if (position < COLUMNS) return true;           // dock row: stay; holding Up opens the pills
            target = position - COLUMNS;
        } else {
            int lastRowStart = ((count - 1) / COLUMNS) * COLUMNS;
            if (position >= lastRowStart) return true;     // already on the last row: stay put
            target = Math.min(position + COLUMNS, count - 1);
        }
        focusTile(target);
        return true;
    }

    /** Holding Up on the dock (a repeat of the key) reveals the top-bar pills and focuses the nearest one. */
    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        int code = event.getKeyCode();
        // Music mode takes the remote while it is open (OK, Left/Right, and anything else to close it).
        if (musicMode != null && musicMode.isOpen() && musicMode.onKey(event)) {
            scheduleMusic();
            return true;
        }
        scheduleMusic();   // any key on Home restarts the idle countdown
        if (autoHide) {
            // A hidden dock: the first press only brings it back (and its key-up is swallowed too).
            if (dockHidden && event.getAction() == KeyEvent.ACTION_DOWN && code != KeyEvent.KEYCODE_HOME) {
                showDock();
                swallowUp = true;
                return true;
            }
            if (swallowUp && event.getAction() == KeyEvent.ACTION_UP) {
                swallowUp = false;
                return true;
            }
            scheduleHide();
        }
        if (aerial != null && event.getAction() == KeyEvent.ACTION_DOWN) {
            // The Aerial wallpaper's next video from the remote: a media Next / fast-forward key, or
            // holding Down on the dock (Down does nothing else there; holding Up opens the pills).
            boolean media = code == KeyEvent.KEYCODE_MEDIA_NEXT || code == KeyEvent.KEYCODE_MEDIA_FAST_FORWARD;
            View f = getCurrentFocus();
            boolean holdDown = code == KeyEvent.KEYCODE_DPAD_DOWN && event.getRepeatCount() == 1
                    && f != null && f.getId() == R.id.card;
            if (media || holdDown) {
                if (event.getRepeatCount() <= 1) aerial.next();
                return true;
            }
        }
        if (code == KeyEvent.KEYCODE_DPAD_LEFT || code == KeyEvent.KEYCODE_DPAD_RIGHT) {
            // A held Left/Right repeats every ~50 ms, faster than a smooth scroll: focus would run ahead onto
            // icons still outside the dock (laid out for the scroll, but clipped), with the glow following.
            holdingDpad = event.getAction() == KeyEvent.ACTION_DOWN && event.getRepeatCount() > 0;
        }
        // A short press of Up on the dock (released before it repeats) moves onto the Now playing card.
        if (code == KeyEvent.KEYCODE_DPAD_UP) {
            if (event.getAction() == KeyEvent.ACTION_DOWN) {
                upHeld = event.getRepeatCount() > 0;
            } else if (event.getAction() == KeyEvent.ACTION_UP && !upHeld
                    && topButtons.getVisibility() != View.VISIBLE && nowPlaying.canFocus()) {
                View f = getCurrentFocus();
                RecyclerView.ViewHolder vh = f != null && f.getId() == R.id.card ? grid.findContainingViewHolder(f) : null;
                int pos = vh != null ? vh.getBindingAdapterPosition() : RecyclerView.NO_POSITION;
                if (pos != RecyclerView.NO_POSITION && pos < COLUMNS) {
                    hideGlass();
                    nowPlaying.focus();
                    return true;
                }
            }
        }
        if (event.getKeyCode() == KeyEvent.KEYCODE_DPAD_UP && event.getAction() == KeyEvent.ACTION_DOWN
                && event.getRepeatCount() > 0 && topButtons.getVisibility() != View.VISIBLE) {
            View f = getCurrentFocus();
            if (f != null && f.getId() == R.id.card) {
                RecyclerView.ViewHolder vh = grid.findContainingViewHolder(f);
                int pos = vh != null ? vh.getBindingAdapterPosition() : RecyclerView.NO_POSITION;
                if (pos != RecyclerView.NO_POSITION && pos < COLUMNS) {
                    showPills(true);
                    focusNearestPill(pos);
                    return true;
                }
            }
        }
        return super.dispatchKeyEvent(event);
    }

    private void showPills(boolean show) {
        if (show == (topButtons.getVisibility() == View.VISIBLE)) return;
        topButtons.animate().cancel();
        if (show) {
            topButtons.setAlpha(0f);
            topButtons.setVisibility(View.VISIBLE);
            topButtons.animate().alpha(1f).setDuration(160).start();
        } else {
            topButtons.animate().alpha(0f).setDuration(120)
                    .withEndAction(() -> topButtons.setVisibility(View.INVISIBLE)).start();
        }
    }

    /** Collapsed pills sit far right, out of the focus finder's reach from the left tiles, so pick one by x. */
    private void focusNearestPill(int position) {
        RecyclerView.ViewHolder vh = grid.findViewHolderForAdapterPosition(position);
        int[] at = new int[2];
        float x = 0;
        if (vh != null) {
            vh.itemView.getLocationOnScreen(at);
            x = at[0] + vh.itemView.getWidth() / 2f;
        }
        View best = null;
        float bestDist = Float.MAX_VALUE;
        for (int id : PILLS) {
            View pill = findViewById(id);
            // Memory is one step Left of the rest; Up lands where it did before it was added.
            if (id == R.id.btnMemory || id == R.id.btnAerial || pill.getVisibility() != View.VISIBLE) continue;
            pill.getLocationOnScreen(at);
            float d = Math.abs(at[0] + pill.getWidth() / 2f - x);
            if (d < bestDist) {
                bestDist = d;
                best = pill;
            }
        }
        if (best != null) best.requestFocus();
    }

    private void focusTile(int position) {
        if (adapter.getItemCount() == 0) {
            showPills(true);
            btnWifi.requestFocus();
            return;
        }
        final int pos = Math.max(0, Math.min(position, adapter.getItemCount() - 1));
        RecyclerView.ViewHolder vh = grid.findViewHolderForAdapterPosition(pos);
        if (vh != null) {
            View card = vh.itemView.findViewById(R.id.card);
            // Already focused (e.g. back from an app): no focus change fires, so restore the glass by hand.
            if (card.isFocused()) onTileFocused(pos, card);
            else card.requestFocus();
            return;
        }
        // Not laid out yet: scroll there, then focus once the scroll settles.
        grid.addOnScrollListener(new RecyclerView.OnScrollListener() {
            @Override
            public void onScrollStateChanged(@NonNull RecyclerView rv, int newState) {
                if (newState != RecyclerView.SCROLL_STATE_IDLE) return;
                rv.removeOnScrollListener(this);
                RecyclerView.ViewHolder h = rv.findViewHolderForAdapterPosition(pos);
                View target = h != null ? h.itemView.findViewById(R.id.card) : rv.getChildAt(0);
                if (target != null) target.requestFocus();
            }
        });
        grid.smoothScrollToPosition(pos);
    }

    // ---- top bar ---------------------------------------------------------------------------------

    private void updateGreeting() {
        int hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY);
        int res;
        if (hour < 5) res = R.string.good_night;
        else if (hour < 12) res = R.string.good_morning;
        else if (hour < 17) res = R.string.good_afternoon;
        else if (hour < 22) res = R.string.good_evening;
        else res = R.string.good_night;
        greeting.setText(res);
        if (shamsi) shamsiDate.setText(Shamsi.today());
    }

    /** Shows the Wi-Fi network name on the button when we can read it, otherwise the connection type. */
    private void updateWifiLabel() {
        String text = getString(R.string.wifi);
        boolean vpn = false, online = false;
        int icon = R.drawable.ic_wifi;
        try {
            ConnectivityManager cm = (ConnectivityManager) getSystemService(Context.CONNECTIVITY_SERVICE);
            boolean wifi = false, ethernet = false;
            // All networks, not just the active one: with a VPN up the active network is the VPN itself.
            for (Network net : cm != null ? cm.getAllNetworks() : new Network[0]) {
                NetworkCapabilities caps = cm.getNetworkCapabilities(net);
                if (caps == null) continue;
                if (caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) {
                    vpn = true;
                    continue;
                }
                if (!caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) continue;
                online = true;
                if (caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)) ethernet = true;
                if (caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) wifi = true;
            }
            // Toast only on an actual Wi-Fi transition, never on the first check (app start/resume) or on
            // every minuteTick refresh while the state hasn't changed.
            if (wifiTransportUp == null) {
                wifiTransportUp = wifi;
            } else if (wifiTransportUp != wifi) {
                wifiTransportUp = wifi;
                Toast.makeText(this, wifi ? R.string.wifi_connected : R.string.wifi_disconnected, Toast.LENGTH_SHORT)
                        .show();
            }
            if (!online) {
                text = getString(R.string.offline);
                vpn = false;
            } else if (ethernet) {
                text = getString(R.string.ethernet);
                icon = R.drawable.ic_ethernet;
            } else if (wifi) {
                WifiManager wm = (WifiManager) getApplicationContext().getSystemService(Context.WIFI_SERVICE);
                WifiInfo info = wm != null ? wm.getConnectionInfo() : null;
                String ssid = info != null ? info.getSSID() : null;
                if (ssid != null) {
                    ssid = ssid.replace("\"", "").trim();
                    if (!ssid.isEmpty() && !ssid.contains("unknown") && !ssid.equals("0x")) text = ssid;
                }
            }
        } catch (Exception ignored) {
        }
        // With a VPN app configured, a VPN that is down matters too: show a red "VPN off" capsule then.
        boolean vpnDown = !vpn && online && !vpnApp.isEmpty();
        if (vpn || vpnDown) {
            // Network name, then the green lock-and-VPN (or red "VPN off") capsule drawn in place of the word.
            String badge = getString(vpn ? R.string.vpn : R.string.vpn_off);
            VpnBadge span = new VpnBadge(vpn ? getDrawable(R.drawable.ic_lock) : null, density);
            // The pill has a maximum width and ellipsizes at the end, which would cut the badge off after
            // a long network name, so shorten the name to whatever room the badge leaves. The total paddings
            // include the Wi-Fi icon.
            // Measured against the expanded pill (paddings 16 + 20, icon 22 and its 9dp gap), whatever it shows now.
            TextPaint paint = btnWifi.getPaint();
            float room = btnWifi.getMaxWidth() - 67 * density
                    - span.getSize(paint, badge, 0, badge.length(), null) - paint.measureText(" ") - 2 * density;
            text = TextUtils.ellipsize(text, paint, Math.max(0, room), TextUtils.TruncateAt.END).toString();
            SpannableString label = new SpannableString(text + " " + badge);
            label.setSpan(span, text.length() + 1, label.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            btnWifi.setTag(label);
        } else {
            btnWifi.setTag(text);
        }
        btnWifi.setCompoundDrawablesRelativeWithIntrinsicBounds(icon, 0, 0, 0);
        applyPillLabel(btnWifi);
    }

    /** Shows a top-bar pill's label (kept in its tag) only while it has focus; unfocused it is a 42dp icon circle. */
    private void applyPillLabel(TextView pill) {
        CharSequence label = (CharSequence) pill.getTag();
        boolean open = pill.isFocused();
        pill.setText(open ? label : "");
        pill.setContentDescription(label);
        pill.setCompoundDrawablePadding(open ? Math.round(9 * density) : 0);
        pill.setPaddingRelative(Math.round((open ? 16 : 10) * density), 0, Math.round((open ? 20 : 10) * density), 0);
    }

    /** The network pill opens the VPN app when one is configured and installed, otherwise Wi-Fi settings. */
    private void openNetworkPill() {
        Intent i = vpnApp.isEmpty() ? null : getPackageManager().getLeanbackLaunchIntentForPackage(vpnApp);
        if (i == null && !vpnApp.isEmpty()) i = getPackageManager().getLaunchIntentForPackage(vpnApp);
        open(i != null ? i : systemIntent(Settings.ACTION_WIFI_SETTINGS));
    }

    // ---- memory and weather ----------------------------------------------------------------------

    private long availRam() {
        ActivityManager.MemoryInfo mi = new ActivityManager.MemoryInfo();
        getSystemService(ActivityManager.class).getMemoryInfo(mi);
        return mi.availMem;
    }

    private String size(long bytes) {
        return android.text.format.Formatter.formatShortFileSize(this, bytes);
    }

    /** The Memory pill reads "1.1 GB free" when focused. */
    private void updateMemoryLabel() {
        btnMemory.setTag(getString(R.string.memory_free, size(availRam())));
        applyPillLabel(btnMemory);
    }

    /** Dropdown under the Memory pill: RAM and storage left, and a button that ends cached background apps. */
    private void showMemory() {
        View panel = getLayoutInflater().inflate(R.layout.popup_inputs, root, false);
        LinearLayout rows = panel.findViewById(R.id.rows);
        int width = Math.max(btnMemory.getWidth(), (int) (240 * density));
        final PopupWindow popup = glassPopup(panel, width);

        ActivityManager.MemoryInfo mi = new ActivityManager.MemoryInfo();
        getSystemService(ActivityManager.class).getMemoryInfo(mi);
        addInfoRow(rows, R.drawable.ic_memory, getString(R.string.memory_ram),
                getString(R.string.memory_of, size(mi.availMem), size(mi.totalMem)));
        android.os.StatFs fs = new android.os.StatFs(android.os.Environment.getDataDirectory().getPath());
        addInfoRow(rows, R.drawable.ic_storage, getString(R.string.memory_storage),
                getString(R.string.memory_of, size(fs.getAvailableBytes()), size(fs.getTotalBytes())));
        addSeparator(rows);
        addInputRow(rows, popup, R.drawable.ic_memory, getString(R.string.memory_clean), -1, this::freeMemory);

        panel.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED);
        popup.setWidth(Math.max(width, panel.getMeasuredWidth()));
        dropIn(popup, panel, btnMemory, Gravity.START);
        rows.getChildAt(rows.getChildCount() - 1).requestFocus();
    }

    /** A row that only shows a value: not focusable, so the D-pad goes straight to the action below. */
    private void addInfoRow(LinearLayout rows, int iconRes, String title, String value) {
        View row = getLayoutInflater().inflate(R.layout.item_input, rows, false);
        ((ImageView) row.findViewById(R.id.icon)).setImageResource(iconRes);
        ((TextView) row.findViewById(R.id.title)).setText(title);
        ((TextView) row.findViewById(R.id.status)).setText(value);
        row.findViewById(R.id.dot).setVisibility(View.GONE);
        row.setFocusable(false);
        row.setClickable(false);
        rows.addView(row);
    }

    /**
     * Asks Android to end every app's cached background processes, as the TV's own cleaner does. Only
     * idle ones go: whatever is on screen, playing or bound as a service (keyboard, accessibility, Key
     * Mapper) keeps running. The apps simply cold-start next time.
     */
    private void freeMemory() {
        ActivityManager am = getSystemService(ActivityManager.class);
        long before = availRam();
        new Thread(() -> {
            for (ApplicationInfo ai : getPackageManager().getInstalledApplications(0)) {
                if (ai.packageName.equals(getPackageName()) || (ai.flags & ApplicationInfo.FLAG_PERSISTENT) != 0) continue;
                am.killBackgroundProcesses(ai.packageName);
            }
            // Give the processes a moment to exit before measuring.
            handler.postDelayed(() -> {
                long now = availRam(), freed = now - before;
                Toast.makeText(this, freed > 32L << 20
                        ? getString(R.string.memory_cleaned, size(freed), size(now))
                        : getString(R.string.memory_clean_none, size(now)), Toast.LENGTH_LONG).show();
                updateMemoryLabel();
            }, 800);
        }).start();
    }

    private void showWeather() {
        String label = weatherOn ? Weather.label(this, fahrenheit) : null;
        weather.setText(label);
        weather.setVisibility(label != null ? View.VISIBLE : View.GONE);
    }

    /** Fetches a new reading when the last one is over an hour old (checked every minute while Home is up). */
    private void refreshWeather() {
        if (weatherOn) Weather.refreshIfStale(this, this::showWeather);
    }


    /**
     * China-market MIUI TV firmware answers no standard Settings intents at all; open Xiaomi's own
     * settings app (com.xiaomi.mitv.settings) there, so the Settings and Wi-Fi pills keep working.
     * On firmware with a standard settings handler the behaviour is unchanged.
     */
    private Intent systemIntent(String standardAction) {
        Intent i = new Intent(standardAction);
        if (i.resolveActivity(getPackageManager()) != null) return i;
        i = new Intent().setComponent(new ComponentName(
                "com.xiaomi.mitv.settings", "com.xiaomi.mitv.settings.entry.MainActivity"));
        if (i.resolveActivity(getPackageManager()) != null) return i;
        return new Intent(standardAction);   // nothing found: let open() show the can't-open toast
    }

    /** Hides the Inputs pill when it would have nothing to list: streaming boxes have no HDMI-in, AV or tuner. */
    private void updateInputsButton() {
        boolean any = liveTvIntent() != null || !sourcePanelService.isEmpty();
        TvInputManager tim = (TvInputManager) getSystemService(TV_INPUT_SERVICE);
        if (!any && tim != null) {
            for (TvInputInfo info : tim.getTvInputList()) {
                if (info.isPassthroughInput()) {
                    any = true;
                    break;
                }
            }
        }
        btnInputs.setVisibility(any ? View.VISIBLE : View.GONE);
    }

    /** Shows the USB pill only while at least one user-pluggable USB device is attached. */
    private void updateUsbButton() {
        UsbManager um = (UsbManager) getSystemService(Context.USB_SERVICE);
        boolean any = false;
        if (um != null) {
            for (UsbDevice d : um.getDeviceList().values()) {
                if (isRelevantUsbDevice(d)) {
                    any = true;
                    break;
                }
            }
        }
        btnUsb.setVisibility(any ? View.VISIBLE : View.GONE);
    }

    /** False for the wireless-controller/misc device classes some boards use for their own built-in
     *  Wi-Fi/Bluetooth chip over an internal USB bus: that is never something a person "connects", so it
     *  should not drive the pill or a toast, unlike an actual drive, keyboard, controller, etc. */
    private static boolean isRelevantUsbDevice(UsbDevice d) {
        int c = d.getDeviceClass();
        return c != UsbConstants.USB_CLASS_WIRELESS_CONTROLLER && c != UsbConstants.USB_CLASS_MISC;
    }

    /** Xiaomi/MIUI TV's own media browser, same family as the Xiaomi settings fallback in systemIntent():
     *  on a box that has it, this is the actual native "Devices" screen listing USB drives (confirmed on
     *  device: this action alone, from a cold start, opens it straight to the Devices tab -- no extra
     *  needed). CLEAR_TASK matters here just like for Settings: without it, a copy of this app already
     *  left open on another tab (Videos, Images...) would resume on that tab instead. */
    private static final String MITV_MEDIA_EXPLORER_PKG = "com.xiaomi.mitv.mediaexplorer";
    private static final String MITV_BROWSE_DEVICES_ACTION = "duokan.mediaexplorer.intent.action.BROWSE_WITH_PATH";

    /**
     * The USB pill opens the TV's own device/storage screen, never a third-party app:
     * 1. Xiaomi/MIUI TV's own media browser's Devices tab, where this box has one.
     * 2. Otherwise, Android's own per-volume access UI (StorageVolume.createAccessIntent), for the first
     *    removable drive that is actually mounted -- on a box with a document-picker component this is the
     *    same native screen Android's own "new USB device" prompt would have offered.
     * 3. Otherwise, Settings, opened fresh at its root (FLAG_ACTIVITY_CLEAR_TASK) rather than wherever
     *    Settings was last left: Device Preferences > Storage from there on stock Android TV. No public,
     *    app-triggerable deep link reaches that screen (or the system's own new-device dialog) directly.
     */
    private void openUsbDevice() {
        Intent mitv = new Intent(MITV_BROWSE_DEVICES_ACTION).setPackage(MITV_MEDIA_EXPLORER_PKG)
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TASK);
        if (mitv.resolveActivity(getPackageManager()) != null) {
            open(mitv);
            return;
        }
        StorageManager sm = (StorageManager) getSystemService(Context.STORAGE_SERVICE);
        if (sm != null) {
            for (StorageVolume v : sm.getStorageVolumes()) {
                if (!v.isRemovable() || v.isPrimary()) continue;
                Intent access = v.createAccessIntent(null);
                if (access != null && access.resolveActivity(getPackageManager()) != null) {
                    open(access);
                    return;
                }
            }
        }
        Intent settings = new Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TASK);
        if (settings.resolveActivity(getPackageManager()) != null) open(settings);
        else Toast.makeText(this, R.string.not_available, Toast.LENGTH_SHORT).show();
    }

    /** The Live TV app's launch intent: its leanback entry point, or the configured action if it has none. */
    private Intent liveTvIntent() {
        if (liveTvPkg.isEmpty()) return null;
        Intent i = getPackageManager().getLeanbackLaunchIntentForPackage(liveTvPkg);
        if (i != null || liveTvAction.isEmpty()) return i;
        Intent byAction = new Intent(liveTvAction).setPackage(liveTvPkg);
        return getPackageManager().resolveActivity(byAction, 0) != null ? byAction : null;
    }

    /** The TV's own source-selection panel, for TVs that have no TvInputManager (TCL Android TV 9). */
    private void openSourcePanel() {
        Intent i = new Intent(sourcePanelAction);
        ComponentName c = ComponentName.unflattenFromString(sourcePanelService);
        if (c != null) i.setComponent(c);
        try {
            startService(i);
        } catch (Exception e) {
            Toast.makeText(this, R.string.not_available, Toast.LENGTH_SHORT).show();
        }
    }

    private void open(Intent i) {
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            startActivity(i);
        } catch (ActivityNotFoundException e) {
            Toast.makeText(this, R.string.not_available, Toast.LENGTH_SHORT).show();
        }
    }

    /** Switches to a passthrough input (HDMI, AV). The standard way is ACTION_VIEW on its channel URI,
     *  which the Live TV app handles; where nothing takes that, the configured `input_action` is sent
     *  with the same URI instead (XGIMI's HDMI player only answers com.xgimi.action.hdmiPlayer). */
    private void openInput(String inputId) {
        Uri uri = TvContract.buildChannelUriForPassthroughInput(inputId);
        Intent view = new Intent(Intent.ACTION_VIEW).setDataAndType(uri, "vnd.android.cursor.item/channel")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            startActivity(view);
            return;
        } catch (ActivityNotFoundException e) {
            if (inputAction.isEmpty()) {
                Toast.makeText(this, R.string.not_available, Toast.LENGTH_SHORT).show();
                return;
            }
        }
        open(new Intent(inputAction).setDataAndType(uri, "vnd.android.cursor.item/channel"));
    }

    /** Dropdown menu under the Inputs pill: HDMI ports (with connection state), AV and Live TV. */
    private void showInputs() {
        View anchor = findViewById(R.id.btnInputs);
        View panel = getLayoutInflater().inflate(R.layout.popup_inputs, root, false);
        LinearLayout rows = panel.findViewById(R.id.rows);

        // Compact: as wide as the Inputs pill (a touch wider so "HDMI 1" fits), hanging right below it.
        int width = Math.max(anchor.getWidth(), (int) (150 * density));
        final PopupWindow popup = glassPopup(panel, width);

        TvInputManager tim = (TvInputManager) getSystemService(TV_INPUT_SERVICE);
        boolean sawNonHdmi = false;
        String tunerId = null;
        boolean tunerIsHw = false;
        if (tim != null) {
            List<TvInputInfo> inputs = new ArrayList<>(tim.getTvInputList());
            // HDMI ports first in port order, then AV and the rest.
            Collections.sort(inputs, (a, b) -> {
                boolean ha = a.getType() == TvInputInfo.TYPE_HDMI, hb = b.getType() == TvInputInfo.TYPE_HDMI;
                if (ha != hb) return ha ? -1 : 1;
                return String.valueOf(a.loadLabel(this)).compareToIgnoreCase(String.valueOf(b.loadLabel(this)));
            });
            // Some TVs (Sony) report every HDMI port as connected whether or not anything is plugged in,
            // so drop the HDMI status then. A TV with every port really in use loses it too.
            int hdmiPorts = 0, hdmiConnected = 0;
            for (TvInputInfo info : inputs) {
                if (!info.isPassthroughInput() || info.getType() != TvInputInfo.TYPE_HDMI) continue;
                hdmiPorts++;
                if (tim.getInputState(info.getId()) == TvInputManager.INPUT_STATE_CONNECTED) hdmiConnected++;
            }
            boolean hdmiStateBogus = hdmiPorts > 1 && hdmiConnected == hdmiPorts;
            for (TvInputInfo info : inputs) {
                if (info.getType() == TvInputInfo.TYPE_TUNER
                        && (info.getServiceInfo().applicationInfo.flags & ApplicationInfo.FLAG_SYSTEM) != 0) {
                    // Prefer a hardware tuner: the framework names those ".../HW<n>". System apps such as
                    // AirPlay also register software inputs of type TUNER and may sort first (seen on TCL G05).
                    boolean hw = info.getId().matches(".*/HW\\d+$");
                    if (tunerId == null || (hw && !tunerIsHw) || (hw == tunerIsHw && info.getId().compareTo(tunerId) < 0)) {
                        tunerId = info.getId();
                        tunerIsHw = hw;
                    }
                }
                if (!info.isPassthroughInput()) continue;
                CharSequence l = info.loadLabel(this);
                String label = l == null ? info.getId() : l.toString();
                boolean hdmi = info.getType() == TvInputInfo.TYPE_HDMI;
                if (hdmi && !label.toUpperCase(Locale.ROOT).contains("HDMI")) label = "HDMI " + label;
                final String id = info.getId();
                int state = hdmi && hdmiStateBogus ? -1 : tim.getInputState(id);
                if (!hdmi && rows.getChildCount() > 0 && !sawNonHdmi) addSeparator(rows);
                if (!hdmi) sawNonHdmi = true;
                addInputRow(rows, popup, hdmi ? R.drawable.ic_input : R.drawable.ic_av, label, state,
                        () -> openInput(id));
            }
        }
        // Nothing to list where there is no TvInputManager: the TV's own source panel switches inputs.
        if (rows.getChildCount() == 0 && !sourcePanelService.isEmpty()) {
            addInputRow(rows, popup, R.drawable.ic_input, getString(R.string.inputs), -1, this::openSourcePanel);
        }
        Intent liveTv = liveTvIntent();
        if (liveTv != null && tunerId != null) {
            liveTv = new Intent(Intent.ACTION_VIEW)
                    .setDataAndType(TvContract.buildChannelUriForPassthroughInput(tunerId), "vnd.android.cursor.item/channel")
                    .setPackage(liveTvPkg);
        }
        if (liveTv != null) {
            if (rows.getChildCount() > 0) addSeparator(rows);
            final Intent liveTvIntent = liveTv;
            addInputRow(rows, popup, R.drawable.ic_livetv, getString(R.string.live_tv), -1, () -> open(liveTvIntent));
        }
        if (rows.getChildCount() == 0) {
            Toast.makeText(this, R.string.no_inputs, Toast.LENGTH_SHORT).show();
            return;
        }

        // Fit the widest row: TVs that report a status on every port (Sony) would otherwise squeeze the names out.
        panel.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED);
        popup.setWidth(Math.max(width, panel.getMeasuredWidth()));

        dropIn(popup, panel, anchor, Gravity.START);
        rows.getChildAt(0).requestFocus();
    }

    private PopupWindow glassPopup(View panel, int width) {
        final PopupWindow popup = new PopupWindow(panel, width, ViewGroup.LayoutParams.WRAP_CONTENT, true);
        popup.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));   // needed for Back to dismiss
        popup.setOutsideTouchable(true);
        popup.setAnimationStyle(0);
        popup.setElevation(0f);
        popup.setOnDismissListener(() -> {
            if (openPopup == popup) openPopup = null;
        });
        openPopup = popup;
        return popup;
    }

    /** Drop in: fade and unfold from the top edge, hanging under the anchor pill. */
    private void dropIn(PopupWindow popup, View panel, View anchor, int gravity) {
        panel.setAlpha(0f);
        panel.setPivotY(0f);
        panel.setScaleY(0.92f);
        panel.setTranslationY(-8 * density);
        popup.showAsDropDown(anchor, 0, (int) (10 * density), gravity);
        panel.animate().alpha(1f).scaleY(1f).translationY(0f).setDuration(220)
                .setInterpolator(new android.view.animation.DecelerateInterpolator(1.6f)).start();
    }

    private void addSeparator(LinearLayout rows) {
        View line = new View(this);
        line.setBackgroundColor(0x1FFFFFFF);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (int) density);
        int m = (int) (6 * density), h = (int) (12 * density);
        lp.setMargins(h, m, h, m);
        rows.addView(line, lp);
    }

    private void addInputRow(LinearLayout rows, PopupWindow popup, int iconRes, String title, int state, Runnable action) {
        View row = getLayoutInflater().inflate(R.layout.item_input, rows, false);
        ((ImageView) row.findViewById(R.id.icon)).setImageResource(iconRes);
        ((TextView) row.findViewById(R.id.title)).setText(title);
        TextView status = row.findViewById(R.id.status);
        View dot = row.findViewById(R.id.dot);
        // This TV reports "standby" for every port whether or not something is plugged in, so only
        // definite states are shown.
        if (state == TvInputManager.INPUT_STATE_CONNECTED) {
            status.setText(R.string.connected);
            dot.setVisibility(View.VISIBLE);
        } else if (state == TvInputManager.INPUT_STATE_DISCONNECTED) {
            status.setText(R.string.not_connected);
            dot.setVisibility(View.GONE);
        } else {
            status.setVisibility(View.GONE);
            dot.setVisibility(View.GONE);
        }
        row.setOnClickListener(v -> {
            popup.dismiss();
            action.run();
        });
        rows.addView(row);
    }

    // ---- module cards ----------------------------------------------------------------------------

    /**
     * Asks about the next card that has no decision for its current signing key. One prompt at a
     * time, only over a laid out grid with window focus (not under a popup or another app), and
     * the next one follows as soon as this one is answered. Nothing is shown until the owner says Show.
     */
    private void showCardPrompt() {
        if (!moduleCards || !tilesReady || promptsPaused || cardPrompt != null || !hasWindowFocus() || isFinishing()) return;
        if (cards.isEmpty() || !CardFeature.working()) return;
        CardFeature.run(() -> {
            showCardPromptNow();
            return null;
        }, null);
    }

    private void showCardPromptNow() {
        final Cards.Card card = Cards.firstPending(cards);
        if (card == null) return;

        View panel = getLayoutInflater().inflate(R.layout.dialog_card_prompt, root, false);
        ((TextView) panel.findViewById(R.id.title)).setText(getString(R.string.card_prompt_title, card.appLabel));
        ((TextView) panel.findViewById(R.id.body)).setText(card.state == Cards.State.RESIGNED
                ? getString(R.string.card_prompt_resigned, card.appLabel)
                : card.state == Cards.State.RELABELLED
                ? getString(R.string.card_prompt_relabelled, card.appLabel)
                : getString(R.string.card_prompt_body, card.appLabel));
        TextView names = panel.findViewById(R.id.names);
        if (Cards.fold(card.label).equals(Cards.fold(card.appLabel))) names.setVisibility(View.GONE);
        else names.setText(getString(R.string.card_prompt_names, card.label, card.appLabel));
        ((TextView) panel.findViewById(R.id.identity)).setText(
                getString(R.string.card_prompt_identity, card.pkg, Cards.shortDigest(card.digest)));
        TextView keep = panel.findViewById(R.id.btnKeep);
        TextView show = panel.findViewById(R.id.btnShow);

        final Dialog dialog = new Dialog(this);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dialog.setContentView(panel);
        dialog.setCanceledOnTouchOutside(false);
        Window w = dialog.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            w.setLayout((int) (440 * density), ViewGroup.LayoutParams.WRAP_CONTENT);
            w.setDimAmount(0.6f);
        }
        // One decision per prompt: the buttons and Back (cancel) all end here.
        final boolean[] decided = {false};
        View.OnClickListener choose = v -> {
            if (decided[0]) return;
            decided[0] = true;
            cardPrompt = null;
            dialog.dismiss();
            decideCard(card, v.getId() == R.id.btnShow);   // guards its own card calls; the tile reload stays outside
            restoreFocus();   // the tiles changed under the prompt; this also chains the next prompt
        };
        keep.setOnClickListener(choose);
        show.setOnClickListener(choose);
        dialog.setOnCancelListener(d -> choose.onClick(keep));
        dialog.setOnDismissListener(d -> {
            if (cardPrompt == dialog) cardPrompt = null;
        });
        // Left and Right move between the two buttons; Up and Down stay put; the ends don't wrap.
        View.OnKeyListener keys = (v, keyCode, event) -> {
            if (event.getAction() != KeyEvent.ACTION_DOWN) return false;
            if (keyCode == KeyEvent.KEYCODE_DPAD_UP || keyCode == KeyEvent.KEYCODE_DPAD_DOWN) return true;
            if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT) return v.getId() == R.id.btnKeep;
            return keyCode == KeyEvent.KEYCODE_DPAD_RIGHT && v.getId() == R.id.btnShow;
        };
        keep.setOnKeyListener(keys);
        show.setOnKeyListener(keys);
        cardPrompt = dialog;
        dialog.show();
        keep.requestFocus();
    }

    /** Writes the owner's decision and rebuilds the tiles; focus is left where it is. */
    private void decideCard(Cards.Card card, boolean show) {
        boolean saved = CardFeature.run(() -> Cards.decide(Cards.storeFile(this), card, show), false);
        if (!saved) {
            Toast.makeText(this, R.string.card_not_saved, Toast.LENGTH_SHORT).show();
            promptsPaused = true;
        }
        reloadTiles();
    }

    /** Dropdown under the Settings pill (hold OK): every discovered card, its package and key; OK toggles Shown and Hidden. */
    private void showModuleCards() {
        if (cards.isEmpty() || !CardFeature.working()) {
            Toast.makeText(this, R.string.no_module_cards, Toast.LENGTH_SHORT).show();
            return;
        }
        CardFeature.run(() -> {
            showModuleCardsNow();
            return null;
        }, null);
    }

    private void showModuleCardsNow() {
        View anchor = findViewById(R.id.btnSettings);
        View panel = getLayoutInflater().inflate(R.layout.popup_cards, root, false);
        LinearLayout rows = panel.findViewById(R.id.rows);
        final PopupWindow popup = glassPopup(panel, (int) (400 * density));
        List<Cards.Card> listed = new ArrayList<>(cards);
        Collections.sort(listed, Cards::byLabel);
        for (Cards.Card card : listed) {
            View row = getLayoutInflater().inflate(R.layout.item_card_row, rows, false);
            row.setTag(card.pkg);
            ((TextView) row.findViewById(R.id.title)).setText(card.label);
            TextView app = row.findViewById(R.id.app);
            if (Cards.fold(card.label).equals(Cards.fold(card.appLabel))) app.setVisibility(View.GONE);
            else app.setText(getString(R.string.card_app_name, card.appLabel));
            ((TextView) row.findViewById(R.id.pkg)).setText(card.pkg);
            ((TextView) row.findViewById(R.id.digest)).setText(Cards.longDigest(card.digest));
            final String pkg = card.pkg;
            row.setOnClickListener(v -> CardFeature.run(() -> {
                // The list stays open; the decision is for the card as it is now, not as it was listed.
                Cards.Card now = cardFor(pkg);
                if (now == null) return null;
                decideCard(now, now.state != Cards.State.SHOWN);
                // Every row, not only this one: a toggle can move another card across the limit of 8.
                updateCardStates(rows);
                return null;
            }, null));
            rows.addView(row);
        }
        updateCardStates(rows);
        // Scroll inside the panel instead of running off the bottom of a 720p screen.
        panel.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED);
        int[] at = new int[2];
        anchor.getLocationInWindow(at);
        int room = root.getHeight() - (at[1] + anchor.getHeight()) - (int) (34 * density);
        popup.setHeight(Math.min(panel.getMeasuredHeight(), Math.max(room, (int) (120 * density))));
        dropIn(popup, panel, anchor, Gravity.END);
        rows.getChildAt(0).requestFocus();
    }

    private Cards.Card cardFor(String pkg) {
        for (Cards.Card c : cards) if (c.pkg.equals(pkg)) return c;
        return null;
    }

    /** Writes the state of every row in the Module cards list from the current card list. */
    private void updateCardStates(LinearLayout rows) {
        List<Cards.Card> drawn = Cards.shown(cards);
        for (int i = 0; i < rows.getChildCount(); i++) {
            View row = rows.getChildAt(i);
            Cards.Card card = row.getTag() instanceof String ? cardFor((String) row.getTag()) : null;
            ((TextView) row.findViewById(R.id.state)).setText(card != null ? stateText(card, drawn.contains(card)) : "");
        }
    }

    /** The row's state: a card the owner set to Shown but which is beyond the eight drawn says so. */
    private String stateText(Cards.Card card, boolean drawn) {
        switch (card.state) {
            case SHOWN:
                return getString(drawn ? R.string.card_state_shown : R.string.card_state_over_limit);
            case HIDDEN:
                return getString(R.string.card_state_hidden);
            case RESIGNED:
                return getString(R.string.card_state_new_key);
            case RELABELLED:
                return getString(R.string.card_state_new_label);
            default:
                return getString(R.string.card_state_new);
        }
    }
}
