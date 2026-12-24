package dev.glidian.kido;

import android.animation.ArgbEvaluator;
import android.animation.ValueAnimator;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.ActivityManager;
import android.Manifest;
import android.content.ActivityNotFoundException;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.content.pm.ResolveInfo;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.media.MediaScannerConnection;
import android.media.tv.TvContract;
import android.media.tv.TvInputInfo;
import android.media.tv.TvInputManager;
import android.net.ConnectivityManager;
import android.net.NetworkCapabilities;
import android.net.Uri;
import android.net.wifi.WifiInfo;
import android.net.wifi.WifiManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.text.InputType;
import android.text.SpannableStringBuilder;
import android.text.TextUtils;
import android.text.style.ForegroundColorSpan;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.view.animation.AccelerateInterpolator;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.PathInterpolator;
import android.widget.FrameLayout;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

import java.util.HashSet;
import java.util.Set;

/**
 * KIDŌ home screen. The main board holds the main panels, app honeycomb, system controls and Calendar;
 * the Audio Archive and Metro Explorer occupy the rooms left of and below System, respectively. Moving between sections pans the board and the
 * new section draws itself in. A fixed HUD holds the clock, section tabs and focus status.
 */
public class KidoActivity extends Activity {
    private static final int[][] ZONES = {{0, 0}, {1920, 0}, {0, 1180}, {-1920, 1180}};
    // Each section has a big kanji beside its title and a short one on its tab; the words are in strings.xml.
    private static final String[] ZONE_KANJI = {"主要", "アプリ", "制御系統"};
    private static final int METRO_X = 3840, METRO_Y = 1180;
    private static final int TIMELINE_X = 1920, TIMELINE_Y = 2260;
    private static final int CALENDAR_X = 1920, CALENDAR_Y = 1180;
    private static final int RADIO_X = -1920, RADIO_Y = 0;
    private static final int[] ZONE_TITLES = {R.string.zone_main, R.string.zone_apps, R.string.zone_system};
    private static final int[] ZONE_TABS = {R.string.zone_main_tab, R.string.zone_apps_tab, R.string.zone_system_tab};
    // The section tabs under the clock: left edge, step from one tab to the next, and tab width. The data block and
    // the NOW PLAYING panel above them span exactly the same width.
    private static final int TAB_X = 700, TAB_STEP = 92, TAB_W = 86;
    private static final int NP_W = TAB_STEP * 4 + TAB_W;
    private static final long IDLE_MS = 45_000;
    private static final String[] CALENDAR_MONTH_KANJI = {
            "一月", "二月", "三月", "四月", "五月", "六月",
            "七月", "八月", "九月", "十月", "十一月", "十二月"
    };
    private static final int[] CALENDAR_MONTH_COLORS = {
            0xFF35B8FF, 0xFFFF5CA8, 0xFF22C55E, 0xFFA78BFA,
            0xFFA3E635, 0xFF22D3EE, 0xFFFB923C, 0xFFF43F5E,
            0xFF8B5CF6, 0xFFF59E0B, 0xFF60A5FA, 0xFFD946EF
    };

    private final Handler handler = new Handler(Looper.getMainLooper());
    private long startupStartedAt;
    private boolean startupWifiLogged;
    private boolean wifiConnected;
    private boolean startupUpdatedLogged;
    private final PathInterpolator snap = new PathInterpolator(0.77f, 0f, 0.18f, 1f);
    // Starts fast and settles softly: the motion answers the remote at once, so the TV feels quick.
    private final PathInterpolator fluid = new PathInterpolator(0.2f, 0f, 0f, 1f);

    private FrameLayout root, board, launch, menu, hud, systemZone;
    private boolean deferInitialSystemBuild = true;
    private boolean systemBuildPending;
    private MusicView musicView;
    private CalendarView calendarView;
    private TimelineView timelineView;
    private MetroView metroView;
    private RadioView radioView;
    private View calendarAnchor, timelineAnchor, metroAnchor, radioAnchor;
    private List<MusicLibrary.Track> musicTracks;
    private boolean musicActive, musicLoading, musicOpenPending;
    private boolean musicPreparationRequested, musicPreparing, musicReady;
    private boolean timelinePreparationRequested;
    private boolean calendarPreparationRequested;
    private boolean calendarDataPreloadRequested;
    private int calendarDataPreloadGeneration;
    private int musicBuildIndex, musicBuildGeneration;
    private static final int MUSIC_BUILD_BATCH_SIZE = 10;
    private boolean rebuildPending;
    private String rebuildFocusPkg;
    private View musicReturn;
    private View musicStatusReturn;
    private MusicPlayer musicPlayer;
    private static final int REQUEST_MUSIC_PERMISSION = 7101;
    private FrameLayout plate;
    private TextView plateKanji, plateEn, subLeft, subRight, footerZone, toast;
    private View footerMark;
    private int[] musicHudVisibility;
    private String previousFooterZone;
    private GradientDrawable plateBg, subBg;
    private final TextView[] tabText = new TextView[8];
    private final GlowView[] zoneGlow = new GlowView[3];
    private GlowView plateHalo;
    private final GradientDrawable[] tabBg = new GradientDrawable[8];
    private boolean audioTabActive;
    private TextView dateText;
    private View menuOrigin;
    private boolean appsChanged;
    private boolean mainOrderChanged;
    private boolean holding;
    private boolean metroOkLongPressHandled;
    private long lastMoveAt, landedAt;
    private View pendingStatus;
    private static final long HOLD_STEP_MS = 125, MUSIC_HOLD_STEP_MS = 500, EDGE_PAUSE_MS = 550, SETTLE_MS = 180;
    private TextView readLink, readUpdated;
    private float wifiLevel = 1f;
    private String wifiRate = "";
    private final TraceView[] zoneFrames = new TraceView[3];
    private TraceView radioFrame;
    private View radioAccent;
    private final View[] zoneAccents = new View[3];
    private final TextView[] zoneTags = new TextView[3];
    private final String[] zoneTagFormat = new String[3];
    private final int[] zoneTagCount = new int[3];

    private TextView readCh, readName;
    private TextView systemOkDescription;
    private PillsView readPills, detailPills;
    private TextView detailHead, detailRate;
    private final List<TextView> linkRows = new ArrayList<>();
    private LinearLayout linkList;
    private android.widget.ScrollView linkBox;
    private int linkTop;

    private final List<View> favViews = new ArrayList<>();
    private final List<HexView> hexViews = new ArrayList<>();
    // The honeycomb shows two rows at a time and slides up as focus goes down, so no hex is cut off.
    private static final int HEX_PITCH = 214;
    private int hiveTop;
    private boolean hiveMoved;      // the last focus change slid the honeycomb, so the glow travels with it
    private TextView hiveMore;
    private final List<View> sysViews = new ArrayList<>();
    private final List<App> netApps = new ArrayList<>();

    private FrameLayout alert;
    private View scan;
    private TextView alertDetail, ticker, dataLabels, dataValues;
    // NOW PLAYING: an opt-in panel that takes the data block's place while something plays.
    NowPlaying nowPlaying;
    private FrameLayout npPanel;
    private View npAccent;
    private GradientDrawable npBg, npTagBg;
    private TextView npTag, npHead, npTitle, npArtist, npState;
    private String npArtistLine = "";
    private int npColor;
    private View npReturn;      // where focus goes back to when it leaves the panel
    private SegClockView npTime;
    private PlayGlyph npGlyph;
    private PillsView npMeter;
    private String npLast;
    private final Map<String, App> appsByPkg = new HashMap<>();
    private final List<App> deferredApps = new ArrayList<>();
    private volatile int appVisualGeneration;
    private Thread appVisualThread;
    private boolean appVisualsDirty;
    private final Map<String, TextView> inputMeta = new HashMap<>();
    private final Map<String, String> inputLabels = new HashMap<>();
    // HDMI ports by input id: the port's own label ("HDMI 1"), its number, and the views that show the device on it.
    private final Map<String, String> inputPortLabel = new HashMap<>();
    private final Map<String, Integer> inputPortNo = new HashMap<>();
    private final Map<String, String> inputArcType = new HashMap<>();
    private final Map<String, TextView> inputNameViews = new HashMap<>();
    private final Map<String, TextView> inputPortViews = new HashMap<>();
    private final Map<String, String[]> inputStatus = new HashMap<>();
    private int inputNameWidth;     // room for a device name left of the big port number
    private final Map<String, String> cecSeen = new HashMap<>();   // port id -> CEC device last seen on it
    private TvInputManager tvInputs;
    private String alertInput;
    private Beeps beeps;
    SharedPreferences prefs;
    private long lastKeyAt, lastLogAt;
    private View rightPressOrigin;
    private boolean radioLeftStartedOnFirstSlot;
    private long radioLandedAt;
    private int inputCount, channelCount, sysCheck = 41;
    private boolean resumed;
    private ValueAnimator alertPulse;
    private final List<String> logLines = new ArrayList<>();

    private int zone = 0;
    private final ArrayDeque<Integer> roomHistory = new ArrayDeque<>();
    private int historyBackTarget = -1;
    private int plateColor = Kido.RED;
    private boolean calendarPlateInitialized;
    private View lastFocused;
    private boolean idle;

    static final class App {
        final String pkg;
        final String label;
        final ResolveInfo resolveInfo;
        volatile Kido.Look look;
        final Intent launch;
        String ch;
        String customName;

        String displayName() {
            return customName == null || customName.trim().isEmpty() ? label : customName;
        }

        App(String pkg, String label, ResolveInfo resolveInfo, Kido.Look look, Intent launch) {
            this.pkg = pkg;
            this.label = label;
            this.resolveInfo = resolveInfo;
            this.look = look;
            this.launch = launch;
        }
    }

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        startupStartedAt = SystemClock.elapsedRealtime();
        traceStartup("onCreate");
        Kido.scale = getResources().getDisplayMetrics().widthPixels / 1920f;
        traceStartup("display metrics");
        Kido.loadFonts(this);
        traceStartup("fonts loaded");
        root = new FrameLayout(this);
        root.setClipChildren(false);
        root.setBackgroundColor(Kido.VOID);
        setContentView(root);
        traceStartup("content view attached");
        root.getViewTreeObserver().addOnPreDrawListener(new android.view.ViewTreeObserver.OnPreDrawListener() {
            @Override
            public boolean onPreDraw() {
                root.getViewTreeObserver().removeOnPreDrawListener(this);
                traceStartup("first pre-draw");
                scheduleDeferredSystemBuild();
                return true;
            }
        });
        prefs = getSharedPreferences("kido", MODE_PRIVATE);
        //Kido.applyTheme(prefs.getInt("theme", 0));
        Kido.loadTheme(this);
        traceStartup("theme loaded");
        beeps = new Beeps(prefs.getBoolean("sound", true));
        traceStartup("beeps initialized");
        nowPlaying = new NowPlaying(this, handler, this::showNowPlaying);
        traceStartup("now playing initialized");
        build();
        traceStartup("build returned");
        tvInputs = (TvInputManager) getSystemService(TV_INPUT_SERVICE);
        if (tvInputs != null) tvInputs.registerCallback(inputWatch, handler);
        IntentFilter pf = new IntentFilter();
        pf.addAction(Intent.ACTION_PACKAGE_ADDED);
        pf.addAction(Intent.ACTION_PACKAGE_REMOVED);
        pf.addAction(Intent.ACTION_PACKAGE_CHANGED);
        pf.addDataScheme("package");
        registerReceiver(packageWatch, pf);
        traceStartup("system callbacks registered");
        traceStartup("onCreate complete");
    }

    @Override
    protected void onDestroy() {
        cancelAppVisualPreparation();
        musicBuildGeneration++;
        if (tvInputs != null) tvInputs.unregisterCallback(inputWatch);
        unregisterReceiver(packageWatch);
        beeps.release();
        if (musicPlayer != null) musicPlayer.release();
        super.onDestroy();
    }

    // ---------------------------------------------------------------- building

    /** Builds System after the first frame has had three display frames to render. */
    private void scheduleDeferredSystemBuild() {
        if (!systemBuildPending) return;
        root.postOnAnimation(() -> root.postOnAnimation(() -> root.postOnAnimation(() -> {
            if (!systemBuildPending || systemZone == null || isFinishing() || isDestroyed()) return;
            systemBuildPending = false;
            buildSystem(systemZone);
            linkEdges();
            traceStartup("system view built (deferred)");
        })));
    }

    private void traceStartup(String stage) {
        android.util.Log.d("KidoStartup", stage + " at +" + (SystemClock.elapsedRealtime() - startupStartedAt) + "ms");
    }

    private void traceStartupDuration(String stage, long startedAt) {
        android.util.Log.d("KidoStartup", stage + " took " + (SystemClock.elapsedRealtime() - startedAt) + "ms (at +"
                + (SystemClock.elapsedRealtime() - startupStartedAt) + "ms)");
    }

    private void build() {
        traceStartup("build start");
        if (musicActive) {
            rebuildPending = true;
            return;
        }
        cancelAppVisualPreparation();
        deferredApps.clear();
        appVisualsDirty = false;
        root.removeAllViews();
        musicView = null;
        calendarView = null;
        calendarPlateInitialized = false;
        timelineView = null;
        metroView = null;
        radioView = null;
        radioFrame = null;
        radioAccent = null;
        radioAnchor = null;
        calendarAnchor = null;
        timelineAnchor = null;
        metroAnchor = null;
        musicActive = false;
        musicPreparationRequested = false;
        musicPreparing = false;
        musicReady = false;
        timelinePreparationRequested = false;
        calendarPreparationRequested = false;
        calendarDataPreloadRequested = false;
        calendarDataPreloadGeneration++;
        musicOpenPending = false;
        musicBuildIndex = 0;
        musicBuildGeneration++;
        musicReturn = null;
        favViews.clear();
        hexViews.clear();
        hints.clear();
        sysViews.clear();
        netApps.clear();
        linkRows.clear();
        inputMeta.clear();
        inputLabels.clear();
        inputPortLabel.clear();
        inputPortNo.clear();
        inputArcType.clear();
        inputNameViews.clear();
        inputPortViews.clear();
        inputStatus.clear();
        zone = 0;
        roomHistory.clear();
        historyBackTarget = -1;
        menu = null;

        board = new FrameLayout(this);
        board.setClipChildren(false);
        root.addView(board, new FrameLayout.LayoutParams(Kido.px(8460), Kido.px(3340)));

        // The Metro room sits one screen left of the board origin, so extend the tiled backdrop
        // across that negative-X area as one continuous layer.
        View boardBackdrop = new View(this);
        boardBackdrop.setBackground(Backdrop.hexGrid(getResources(), Kido.withAlpha(Kido.AMBER, 0.07f)));
        FrameLayout.LayoutParams backdropRoom = new FrameLayout.LayoutParams(Kido.px(10380), Kido.px(3340));
        backdropRoom.leftMargin = Kido.px(-1920);
        board.addView(boardBackdrop, 0, backdropRoom);
        List<App> apps = loadApps();
        channelCount = apps.size();
        traceStartup("apps discovered: " + channelCount);
        appsByPkg.clear();
        for (App a : apps) appsByPkg.put(a.pkg, a);
        List<App> favs = new ArrayList<>(), rest = new ArrayList<>();
        for (String pkg : pins(apps)) {
            for (App a : apps) if (a.pkg.equals(pkg)) favs.add(a);
        }
		if ("recent".equals(prefs.getString("main_order", "manual"))) {
			Collections.sort(favs, (a, b) -> Long.compare(
				prefs.getLong("last_opened:" + b.pkg, 0L),
				prefs.getLong("last_opened:" + a.pkg, 0L)));
		}         
        PackageManager appPm = getPackageManager();
        long favoritesStartedAt = SystemClock.elapsedRealtime();
        for (App a : favs) {
            long favoriteStartedAt = SystemClock.elapsedRealtime();
            a.look = Kido.lookForFavorite(this, appPm, a.resolveInfo, a.pkg, a.label);
            traceStartupDuration("favorite lookFor [" + a.label + "]", favoriteStartedAt);
        }
        traceStartupDuration("all favorite lookups (" + favs.size() + ")", favoritesStartedAt);
        for (App a : apps) if (!favs.contains(a)) rest.add(a);
        // The honeycomb keeps the order set with MOVER; apps it has never seen go last, alphabetically.
        List<String> order = savedOrder();
        Collections.sort(rest, (a, b) -> {
            int ia = order.indexOf(a.pkg), ib = order.indexOf(b.pkg);
            if (ia < 0 && ib < 0) return 0;
            if (ia < 0) return 1;
            if (ib < 0) return -1;
            return ia - ib;
        });
        deferredApps.addAll(rest);
        int n = 1;
        for (App a : favs) a.ch = String.format(Locale.ROOT, "%02d", n++);
        for (App a : rest) a.ch = String.format(Locale.ROOT, "%02d", n++);

        long mainZoneStartedAt = SystemClock.elapsedRealtime();
        FrameLayout mainZone = zone(0);
        traceStartupDuration("main zone shell", mainZoneStartedAt);
        long mainBuildStartedAt = SystemClock.elapsedRealtime();
        buildMain(mainZone, favs);
        traceStartupDuration("main content/cards/readout", mainBuildStartedAt);
        traceStartup("main view built");
        buildNetwork(zone(1), rest);
        traceStartup("apps view built");
        boolean deferSystem = deferInitialSystemBuild;
        deferInitialSystemBuild = false;
        systemBuildPending = deferSystem;
        systemZone = zone(2);
        if (!deferSystem) {
            buildSystem(systemZone);
            traceStartup("system view built");
        } else {
            traceStartup("system view build deferred");
        }
        createLazyZoneAnchors();
        traceStartup("metro, calendar and timeline views deferred");
        linkEdges();
        traceStartup("navigation links built");

        buildHud();
        traceStartup("HUD built");
        launch = new FrameLayout(this);
        launch.setBackgroundColor(0xFF050403);
        launch.setVisibility(View.GONE);
        root.addView(launch, match());
        buildAlert();
        traceStartup("alert built");
        scan = new View(this);
        scan.setBackground(Backdrop.scanlines(getResources(), 0x30000000));
        root.addView(scan, match());

        if (!favViews.isEmpty()) favViews.get(0).requestFocus();
        traceStartup("build complete; Main view is static");
        scheduleAppVisualPreparation();
    }

    private Set<String> userHiddenApps() {
    	return new HashSet<>(prefs.getStringSet("hidden_apps", Collections.emptySet()));
    }
    
    private void setAppHidden(String pkg, boolean hidden) {
    	Set<String> apps = userHiddenApps();
    	if (hidden) {
    		apps.add(pkg);
    	} else {
    		apps.remove(pkg);
    	}
    	prefs.edit().putStringSet("hidden_apps", apps).apply();
    }


    private List<App> loadApps() {
        PackageManager pm = getPackageManager();
        Intent probe = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LEANBACK_LAUNCHER);
        List<App> out = new ArrayList<>();
        List<String> hidden = Arrays.asList(Kido.HIDDEN);
        Set<String> userHidden = userHiddenApps();
        Set<String> seenPackages = new HashSet<>();

        long queryStartedAt = SystemClock.elapsedRealtime();
        List<ResolveInfo> launchable = pm.queryIntentActivities(probe, 0);
        traceStartupDuration("app discovery query (" + launchable.size() + " results)", queryStartedAt);

        long launchIntentsStartedAt = SystemClock.elapsedRealtime();
        int launchIntentCount = 0;
        long appMetadataStartedAt = 0L;
        for (ResolveInfo ri : launchable) {
            String pkg = ri.activityInfo.packageName;
            if (pkg.equals(getPackageName()) || hidden.contains(pkg) || userHidden.contains(pkg)
                    || seenPackages.contains(pkg)) continue;
            Intent i = pm.getLeanbackLaunchIntentForPackage(pkg);
            if (i == null) continue;
            seenPackages.add(pkg);
            launchIntentCount++;

            if (appMetadataStartedAt == 0L) appMetadataStartedAt = SystemClock.elapsedRealtime();
            String label = String.valueOf(ri.loadLabel(pm));
            Kido.Look basic = new Kido.Look(label, Kido.Cat.APP.kanji,
                    getString(Kido.Cat.APP.label), Kido.Cat.APP.color, 0);
            App app = new App(pkg, label, ri, basic, i);
            app.customName = prefs.getString("app_name:" + pkg, null);
            out.add(app);
        }
        traceStartupDuration("app launch-intent lookups (" + launchIntentCount + ")", launchIntentsStartedAt);        if (appMetadataStartedAt != 0L) {
            traceStartupDuration("app labels, metadata and saved names (" + out.size() + ")", appMetadataStartedAt);
        }

        long sortStartedAt = SystemClock.elapsedRealtime();
        Collections.sort(out, (a, b) -> a.label.compareToIgnoreCase(b.label));
        traceStartupDuration("app list sort (" + out.size() + ")", sortStartedAt);
        return out;
    }

    /**
     * Wait until the rebuilt main board reaches pre-draw, then give it four actual display frames
     * before starting non-essential app artwork preparation.
     */
    private void scheduleAppVisualPreparation() {
        if (deferredApps.isEmpty()) return;
        final int generation = appVisualGeneration;
        root.getViewTreeObserver().addOnPreDrawListener(new android.view.ViewTreeObserver.OnPreDrawListener() {
            @Override
            public boolean onPreDraw() {
                android.view.ViewTreeObserver observer = root.getViewTreeObserver();
                if (observer.isAlive()) observer.removeOnPreDrawListener(this);
                if (generation != appVisualGeneration || isFinishing() || isDestroyed()) return true;
                final android.view.Choreographer choreographer = android.view.Choreographer.getInstance();
                choreographer.postFrameCallback(new android.view.Choreographer.FrameCallback() {
                    private int frames;

                    @Override
                    public void doFrame(long frameTimeNanos) {
                        if (generation != appVisualGeneration || isFinishing() || isDestroyed()) return;
                        if (++frames >= 5) startAppVisualPreparation(generation);
                        else choreographer.postFrameCallback(this);
                    }
                });
                return true;
            }
        });
    }

    private void cancelAppVisualPreparation() {
        appVisualGeneration++;
        if (appVisualThread != null) {
            appVisualThread.interrupt();
            appVisualThread = null;
        }
    }

    /** App category and emblem metadata are prepared off the UI thread; Apps-view indicators use category pastels. */
    private void startAppVisualPreparation(final int generation) {
        if (generation != appVisualGeneration || deferredApps.isEmpty()) return;
        final List<App> targets = new ArrayList<>(deferredApps);
        appVisualThread = new Thread(() -> {
            android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND);
            for (App app : targets) {
                if (Thread.currentThread().isInterrupted() || generation != appVisualGeneration) return;
                Kido.Look prepared = Kido.lookForApp(this, app.resolveInfo, app.pkg, app.label);
                if (Thread.currentThread().isInterrupted() || generation != appVisualGeneration) return;
                app.look = prepared;
                handler.post(() -> {
                    if (generation != appVisualGeneration) return;
                    appVisualsDirty = true;
                    if (zone == 1) applyPreparedAppLooks();
                });
                Thread.yield();
            }
        }, "Kido-AppVisuals");
        appVisualThread.start();
    }

    /** Apply completed metadata only while the Apps sector is active, keeping main navigation untouched. */
    private void applyPreparedAppLooks() {
        if (!appVisualsDirty) return;
        for (int i = 0; i < netApps.size() && i < hexViews.size(); i++) {
            App app = netApps.get(i);
            HexView hex = hexViews.get(i);
            if (hex.look == app.look) continue;
            hex.setLook(app.look);
            if (i < linkRows.size()) {
                linkRows.get(i).setText("  CH." + app.ch + " " + app.displayName().toUpperCase(Locale.ROOT));
            }
        }
        appVisualsDirty = false;
        View current = getCurrentFocus();
        if (current != null && current.getTag() instanceof Item) {
            Item item = (Item) current.getTag();
            if (item.zone == 1 && item.app != null) {
                App app = item.app;
                setStatus(app.look.kanji, app.look.category,
                        app.displayName().toUpperCase(Locale.ROOT) + " // CH." + app.ch,
                        str(R.string.ready), app.look.glow);
                scrollLinkList(app);
                detailHead.setText(str(R.string.link_ok, app.ch));
            }
        }
    }

    private FrameLayout zone(int index) {
        FrameLayout z = new FrameLayout(this);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(Kido.px(1920), Kido.px(1080));
        lp.leftMargin = Kido.px(ZONES[index][0]);
        lp.topMargin = Kido.px(ZONES[index][1]);
        board.addView(z, lp);
        int sector = index + 1 + (index >= 2 ? 1 : 0);
        addSectionChrome(z, ZONES[index][1], ZONE_KANJI[index], str(ZONE_TITLES[index]), sector, index);
        return z;
    }

    /** Shared section frame, accent, ruler and heading used by the standard zones and Radio. */
    private void addSectionChrome(FrameLayout target, int boardY, String kanji,
            String titleText, int sector, int zoneIndex) {
        TraceView frame = new TraceView(this);
        place(target, frame, 30, 432, 1840, 608);
        View accent = new View(this);
        accent.setBackground(new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
                new int[]{Kido.withAlpha(Kido.LIME, 0.55f), Kido.withAlpha(Kido.AMBER, 0.5f), Kido.withAlpha(Kido.RED, 0.55f)}));
        accent.setPivotX(0);
        place(target, accent, 30, 344, 1500, 8);
        place(target, new RulerView(this, boardY + 440), 36, 446, 64, 580);

        if (zoneIndex >= 0) {
            zoneFrames[zoneIndex] = frame;
            zoneAccents[zoneIndex] = accent;
            if (zoneIndex != 1) {
                GlowView g = new GlowView(this, Kido.px(44), false);
                g.setAlpha(0f);
                place(target, g, 0, 0, 10, 10);
                zoneGlow[zoneIndex] = g;
            }
        } else {
            radioFrame = frame;
            radioAccent = accent;
        }

        LinearLayout title = row();
        title.addView(text(kanji, Kido.mincho, 46, Kido.AMBER, 0));
        title.addView(gap(18));
        title.addView(text(titleText, Kido.condBold, 30, Kido.INK, 0.14f));
        title.addView(gap(14));
        title.addView(text(String.format(Locale.ROOT, "SEC-%02d", sector), Kido.mono, 22, Kido.DIM, 0));
        place(target, title, 120, 360, -1, -1);
    }

    private void buildMain(FrameLayout z, List<App> favs) {
        long startedAt = SystemClock.elapsedRealtime();
        TextView tag = counter(0, str(R.string.favorites_count), favs.size());
        traceStartupDuration("main counter", startedAt);
        tag.setGravity(Gravity.END);
        place(z, tag, 1100, 376, 700, -1);

        long cardsStartedAt = SystemClock.elapsedRealtime();
        for (int i = 0; i < favs.size(); i++) {
            View card = card(favs.get(i));
            place(z, card, 122 + i * 340, 452, 316, 372);
            favViews.add(card);
        }
        traceStartupDuration("main favourite cards (" + favs.size() + ")", cardsStartedAt);

        long readoutStartedAt = SystemClock.elapsedRealtime();
        LinearLayout read = row();
        read.setBackground(box(Kido.PANEL, Kido.LINE, 2));
        read.setPadding(Kido.px(28), 0, Kido.px(28), 0);
        read.setGravity(Gravity.CENTER_VERTICAL);
        read.addView(text("CH ", Kido.mono, 25, Kido.DIM, 0));
        readCh = text("01", Kido.mono, 25, Kido.INK, 0);
        read.addView(readCh);
        read.addView(gap(46));
        read.addView(text("WI-FI ", Kido.mono, 25, Kido.DIM, 0));
        readPills = new PillsView(this, 20);
        read.addView(readPills, new LinearLayout.LayoutParams(Kido.px(300), Kido.px(26)));
        read.addView(gap(46));
        read.addView(text(str(R.string.read_updated) + " ", Kido.mono, 25, Kido.DIM, 0));
        readUpdated = text("", Kido.mono, 25, Kido.INK, 0);
        read.addView(readUpdated);
        read.addView(gap(46));
        read.addView(text(str(R.string.read_link) + " ", Kido.mono, 25, Kido.DIM, 0));
        readLink = text("", Kido.mono, 25, Kido.GREEN, 0);
        read.addView(readLink);
        read.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1f));
        read.addView(text("OK ", Kido.mono, 25, Kido.DIM, 0));
        readName = text("", Kido.mono, 25, Kido.INK, 0);
        read.addView(readName);
        place(z, read, 122, 880, 1676, 74);

        place(z, text("▼ 設定 SYSTEM", Kido.condBold, 26, Kido.DIM, 0.14f), 122, 966, -1, -1);
        place(z, hint(), 560, 970, 800, -1);
        TextView right = text("▶ " + "アプリ " + str(R.string.zone_apps_tab), Kido.condBold, 26, Kido.DIM, 0.14f);
        right.setGravity(Gravity.END);
        place(z, right, 1300, 966, 500, -1);
        traceStartupDuration("main readout and navigation hints", readoutStartedAt);
    }

    private View card(App app) {
        long cardStartedAt = SystemClock.elapsedRealtime();
        FrameLayout c = new FrameLayout(this);
        c.setFocusable(true);
        c.setClickable(true);
        GradientDrawable bg = box(Kido.PANEL, Kido.LINE, 2);
        c.setBackground(bg);
        TextView code = text("CH." + app.ch, Kido.mono, 26, Kido.DIM, 0);
        place(c, code, 24, 20, -1, -1);
        LinearLayout cat = row();
        cat.setGravity(Gravity.BOTTOM);
        TextView kanji = text(app.look.kanji, Kido.mincho, 30, Kido.INK, 0);
        TextView en = text(app.look.category, Kido.condBold, 20, Kido.INK, 0.14f);
        cat.addView(kanji);
        cat.addView(gap(8));
        cat.addView(en);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(-2, -2, Gravity.END | Gravity.TOP);
        lp.topMargin = Kido.px(18);
        lp.rightMargin = Kido.px(24);
        c.addView(cat, lp);
        // Long category names (REPRODUCTOR, HERRAMIENTAS) shrink a little so they never run into the channel code.
        float room = Kido.px(316 - 24 - 24 - 12 - 8) - code.getPaint().measureText(code.getText().toString())
                - kanji.getPaint().measureText(app.look.kanji);
        fitLine(en, (int) room);
        TextView name = text(app.displayName().toUpperCase(Locale.ROOT), Kido.mincho, 50, Kido.CREAM, 0);
        final ImageView emblem = app.look.emblem != 0 ? new ImageView(this) : null;
        if (emblem != null) {
            // A themed emblem fills the middle of the card in the theme's color, with the name on one line under it.
            emblem.setImageResource(app.look.emblem);
            emblem.setScaleType(ImageView.ScaleType.FIT_CENTER);
            emblem.setImageTintList(ColorStateList.valueOf(Kido.AMBER));
            place(c, emblem, 24, 66, 268, 136);
            name.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, Kido.px(40));
            name.setSingleLine(true);
            fitLine(name, Kido.px(268));
            place(c, name, 24, 214, 268, -1);
        } else {
            fitWords(name, Kido.px(268));
            name.setGravity(Gravity.BOTTOM);
            name.setMaxLines(2);
            name.setLineSpacing(0, 0.92f);
            place(c, name, 24, 110, 268, 180);
        }
        GlowView stripe = new GlowView(this, Kido.px(14), false);
        stripe.setColor(app.look.glow);
        place(c, stripe, 10, 286, 296, 38);
        TextView ready = text(str(R.string.ready), Kido.mono, 22, Kido.DIM, 0);
        place(c, ready, 24, 326, -1, -1);
        TextView ads = text(str(R.string.ads), Kido.mono, 22, Kido.DIM, 0);
        ads.setGravity(Gravity.END);
        place(c, ads, 160, 326, 132, -1);

        c.setTag(new Item(0, app, -1));
        c.setOnClickListener(v -> launch(app));
        c.setOnLongClickListener(v -> {
            openMenu(v, app, true);
            return true;
        });
        c.setOnFocusChangeListener((v, has) -> {
            bg.setColor(has ? Kido.ORANGE : Kido.PANEL);
            bg.setStroke(Kido.px(has ? 3 : 2), has ? Kido.FOCUS_RIM : Kido.LINE);
            int t = has ? Kido.DARK_TEXT : 0;
            code.setTextColor(has ? 0xFF1A0D00 : Kido.DIM);
            kanji.setTextColor(has ? t : Kido.INK);
            en.setTextColor(has ? t : Kido.INK);
            name.setTextColor(has ? t : Kido.CREAM);
            if (emblem != null) emblem.setImageTintList(ColorStateList.valueOf(has ? t : Kido.AMBER));
            stripe.setColor(has ? 0xFF120800 : app.look.glow);
            stripe.setGlowing(!has);
            ready.setTextColor(has ? 0xFF1A0D00 : Kido.DIM);
            ads.setTextColor(has ? 0xFF1A0D00 : Kido.DIM);
            v.animate().translationY(has ? -Kido.px(12) : 0).setDuration(300).setInterpolator(snap).start();
            if (has) focused(v);
        });
        traceStartupDuration("main card [" + app.label + "]", cardStartedAt);
        return c;
    }

    private void buildNetwork(FrameLayout z, List<App> rest) {
        TextView tag = counter(1, str(R.string.channels_count), rest.size());
        tag.setGravity(Gravity.END);
        place(z, tag, 1100, 376, 700, -1);

        int i = 0, rowIndex = 0;
        while (i < rest.size()) {
            int perRow = rowIndex % 2 == 0 ? 5 : 4;
            for (int c = 0; c < perRow && i < rest.size(); c++, i++) {
                App app = rest.get(i);
                HexView hex = new HexView(this, app.look, "CH." + app.ch);
                hex.setDisplayName(app.displayName());
                hex.setTag(new Item(1, app, rowIndex));
                hex.setOnClickListener(v -> launch(app));
                hex.setOnLongClickListener(v -> {
                    openMenu(v, app, false);
                    return true;
                });
                hex.setOnFocusChangeListener((v, has) -> { if (has) focused(v); });
                float x = 150 + c * 246 + (rowIndex % 2 == 1 ? 123 : 0);
                float y = 452 + rowIndex * 214;
                place(z, hex, x, y, 232, 266);
                hexViews.add(hex);
                netApps.add(app);
            }
            rowIndex++;
        }

        hiveMore = text("", Kido.condBold, 26, Kido.DIM, 0.14f);
        hiveMore.setGravity(Gravity.END);
        place(z, hiveMore, 900, 966, 500, -1);
        scrollHive(0, false);

        // Link status panel: every channel in the honeycomb, plus a detail block for the focused one.
        FrameLayout panel = new FrameLayout(this);
        panel.setBackground(box(Kido.PANEL, Kido.LINE, 2));
        LinearLayout head = row();
        head.setGravity(Gravity.BOTTOM);
        head.addView(text("回線", Kido.mincho, 28, Kido.AMBER, 0));
        head.addView(gap(10));
        head.addView(text(str(R.string.link_status), Kido.condBold, 26, Kido.AMBER, 0.14f));
        place(panel, head, 26, 22, -1, -1);
        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        for (App app : netApps) {
            TextView r = text("  CH." + app.ch + " " + app.displayName().toUpperCase(Locale.ROOT), Kido.mono, 22, Kido.DIM, 0);
            r.setSingleLine(true);
            r.setEllipsize(TextUtils.TruncateAt.END);
            r.setTag(app);
            list.addView(r);
            linkRows.add(r);
        }
        // The list scrolls inside a fixed window so the focused channel is never the clipped last line.
        // A ScrollView only to measure the list at full height and clip it; it never takes focus or scrolls itself.
        linkBox = new android.widget.ScrollView(this);
        linkBox.setFocusable(false);
        linkBox.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);
        linkBox.setVerticalScrollBarEnabled(false);
        linkBox.setOverScrollMode(View.OVER_SCROLL_NEVER);
        linkBox.addView(list, new FrameLayout.LayoutParams(-1, -2));
        linkList = list;
        linkTop = 0;
        place(panel, linkBox, 26, 70, 318, 290);
        View sep = new View(this);
        sep.setBackgroundColor(Kido.LINE);
        place(panel, sep, 0, 370, 370, 2);
        TextView rx = text("受信", Kido.mincho, 44, Kido.AMBER, 0);
        place(panel, rx, 22, 398, -1, -1);
        detailHead = text("", Kido.mono, 19, Kido.DIM, 0);
        place(panel, detailHead, 130, 392, 220, -1);
        detailPills = new PillsView(this, 20);
        place(panel, detailPills, 130, 424, 210, 18);
        detailRate = text("", Kido.mono, 19, Kido.DIM, 0);
        place(panel, detailRate, 130, 452, 220, -1);
        place(z, panel, 1430, 452, 370, 500);

        place(z, text("◀ 主要 " + str(R.string.zone_main_tab), Kido.condBold, 26, Kido.DIM, 0.14f), 122, 966, -1, -1);
        // Centered under the honeycomb rather than the screen, so it stays clear of the "more channels" note.
        place(z, hint(), 365, 970, 800, -1);
    }

    private void buildSystem(FrameLayout z) {
        final long systemStartedAt = SystemClock.elapsedRealtime();
        android.util.Log.d("KidoStartup", "system profiling started");
        List<String[]> entries = new ArrayList<>();      // {label, number, meta-left, meta-right, inputId}
        long stageStartedAt = SystemClock.elapsedRealtime();
        TvInputManager tim = (TvInputManager) getSystemService(TV_INPUT_SERVICE);
        traceStartupDuration("system TV input manager lookup", stageStartedAt);
        if (tim != null) {
            stageStartedAt = SystemClock.elapsedRealtime();
            List<TvInputInfo> inputs = new ArrayList<>();
            List<String> hdmiIds = new ArrayList<>();
            List<TvInputInfo> firstInputList = tim.getTvInputList();
            traceStartupDuration("system TV input list query #1 (" + firstInputList.size() + ")", stageStartedAt);
            stageStartedAt = SystemClock.elapsedRealtime();
            for (TvInputInfo info : firstInputList) {
                if (info.isPassthroughInput() && info.getType() == TvInputInfo.TYPE_HDMI) hdmiIds.add(info.getId());
            }
            traceStartupDuration("system HDMI port ID collection (" + hdmiIds.size() + ")", stageStartedAt);
            // An HDMI-CEC device (a console, a player) is its own input whose parent is the HDMI port it is
            // plugged into. Only the ports become boxes; the devices name them.
            stageStartedAt = SystemClock.elapsedRealtime();
            for (TvInputInfo info : firstInputList) {
                if (!info.isPassthroughInput() || info.getType() != TvInputInfo.TYPE_HDMI) continue;
                String parent = info.getParentId();
                if (parent == null || !hdmiIds.contains(parent)) inputs.add(info);
            }
            traceStartupDuration("system HDMI input filtering (" + inputs.size() + ")", stageStartedAt);
            // Use the physical port number embedded in the TV-provided label, not list order.
            Collections.sort(inputs, (a, b) -> Integer.compare(
                    hdmiPortNumber(nameOf(a, true), Integer.MAX_VALUE),
                    hdmiPortNumber(nameOf(b, true), Integer.MAX_VALUE)));
            int port = 1;
            for (TvInputInfo info : inputs) {
                long inputStartedAt = SystemClock.elapsedRealtime();
                String tvPortLabel = nameOf(info, true);
                int physicalPort = hdmiPortNumber(tvPortLabel, port);
                String label = "HDMI " + physicalPort;
                String arcType = tvPortLabel != null && tvPortLabel.contains("EARC") ? "eARC"
                        : tvPortLabel != null && tvPortLabel.contains("ARC") ? "ARC" : null;
                stageStartedAt = SystemClock.elapsedRealtime();
                String cec = cecDeviceOn(tim, info.getId());
                long cecLookupMs = SystemClock.elapsedRealtime() - stageStartedAt;
                boolean linked = tim.getInputState(info.getId()) == TvInputManager.INPUT_STATE_CONNECTED
                        || cec != null;
                inputPortLabel.put(info.getId(), label);
                inputPortNo.put(info.getId(), physicalPort);
                if (arcType != null) inputArcType.put(info.getId(), arcType);
                cecSeen.put(info.getId(), cec);
                entries.add(new String[]{label, String.valueOf(physicalPort), str(R.string.port_n, physicalPort),
                        str(linked ? R.string.linked : R.string.empty), info.getId()});
                android.util.Log.d("KidoStartup", "system HDMI [" + label + "] CEC lookup " + cecLookupMs
                        + "ms, total " + (SystemClock.elapsedRealtime() - inputStartedAt) + "ms");
                port++;
            }
            traceStartup("system HDMI entries prepared: " + inputs.size());
        } else {
            android.util.Log.d("KidoStartup", "system TV input manager unavailable");
        }
        inputCount = entries.size();
        entries.add(new String[]{"WI-FI", "", str(R.string.wifi_home), str(R.string.wifi_network), null});
        entries.add(new String[]{str(R.string.settings), "", str(R.string.settings_system), str(R.string.settings_config), null});
        traceStartup("system entries prepared: " + entries.size() + " cards, " + inputCount + " HDMI");

        stageStartedAt = SystemClock.elapsedRealtime();
        TextView tag = counter(2, str(R.string.inputs_count), inputCount);
        tag.setGravity(Gravity.END);
        place(z, tag, 1100, 376, 700, -1);
        traceStartupDuration("system input counter", stageStartedAt);

        int n = entries.size();
        float w = Math.min(316, (1676 - 24f * (n - 1)) / n);
        stageStartedAt = SystemClock.elapsedRealtime();
        for (int i = 0; i < n; i++) {
            long cardStartedAt = SystemClock.elapsedRealtime();
            String[] e = entries.get(i);
            boolean isInput = i < inputCount;
            String jp = isInput ? "入力" : i == inputCount ? "無線" : "設定";
            String kanji = isInput ? "入力" : i == inputCount ? "通信" : "設定";
            String en = isInput ? str(R.string.input) : i == inputCount ? str(R.string.wireless) : str(R.string.settings);
            FrameLayout box = new FrameLayout(this);
            box.setFocusable(true);
            box.setClickable(true);
            GradientDrawable bg = box(Kido.PANEL, Kido.LINE, 2);
            box.setBackground(bg);
            TextView k = text(jp, Kido.mincho, 54, Kido.AMBER, 0);
            place(box, k, 24, 18, -1, -1);
            TextView label = text(e[0], Kido.condBold, 30, Kido.CREAM, 0.12f);
            label.setSingleLine(true);
            inputNameWidth = Kido.px(w - 170);
            fitLine(label, isInput ? inputNameWidth : Kido.px(w - 40));
            place(box, label, 24, 90, (int) w - 40, -1);
            TextView num = text(e[1], Kido.condBold, 150, Kido.GREEN, 0);
            num.setShadowLayer(Kido.px(18), 0, 0, Kido.withAlpha(Kido.GREEN, 0.55f));
            num.setGravity(Gravity.END);
            place(box, num, (int) w - 140, 0, 116, -1);
            SysIconView icon = new SysIconView(this,
                    isInput ? SysIconView.PORT : i == inputCount ? SysIconView.WIFI : SysIconView.GEAR);
            place(box, icon, 24, 158, (int) w - 48, 114);
            TextView ml = text(e[2], Kido.mono, 21, Kido.DIM, 0);
            place(box, ml, 24, 288, -1, -1);
            TextView mr = text(e[3], Kido.mono, 21, Kido.DIM, 0);
            mr.setGravity(Gravity.END);
            place(box, mr, (int) w / 2, 288, (int) w / 2 - 24, -1);

            final String inputId = e[4];
            final int idx = i;
            String[] status = {kanji, en, e[0] + " // " + e[2], e[3], inputId};
            if (inputId != null) {
                inputMeta.put(inputId, mr);
                inputLabels.put(inputId, e[0]);
                inputNameViews.put(inputId, label);
                inputPortViews.put(inputId, ml);
                inputStatus.put(inputId, status);
            }
            if (i == inputCount + 1) box.setOnLongClickListener(v -> {
                settingsMenu(v);
                return true;
            });
            box.setTag(new Item(2, null, -1, status));
            box.setOnClickListener(v -> {
                if (inputId != null) openInput(inputId, e[0]);
                else if (idx == inputCount) openSystem(Settings.ACTION_WIFI_SETTINGS, "無線", str(R.string.opening_wifi));
                else openSystem(Settings.ACTION_SETTINGS, "設定", str(R.string.opening_settings));
            });
            box.setOnFocusChangeListener((v, has) -> {
                bg.setColor(has ? Kido.GREEN : Kido.PANEL);
                bg.setStroke(Kido.px(has ? 3 : 2), has ? Kido.FOCUS_RIM : Kido.LINE);
                int t = 0xFF021A0A;
                k.setTextColor(has ? t : Kido.AMBER);
                label.setTextColor(has ? t : Kido.CREAM);
                num.setTextColor(has ? t : Kido.GREEN);
                num.setShadowLayer(has ? 0 : Kido.px(18), 0, 0, Kido.withAlpha(Kido.GREEN, 0.55f));
                icon.setColor(has ? t : Kido.AMBER);
                ml.setTextColor(has ? t : Kido.DIM);
                mr.setTextColor(has ? t : Kido.DIM);
                v.animate().translationY(has ? -Kido.px(12) : 0).setDuration(300).setInterpolator(snap)
                        .withEndAction(() -> {
                            if (has && idx == n - 1 && v.hasFocus()) scheduleTimelineViewPreparation();
                        }).start();
                if (has) focused(v);
            });
            place(z, box, 122 + i * (w + 24), 452, w, 330);
            sysViews.add(box);
            android.util.Log.d("KidoStartup", "system card [" + e[0] + "] construction took "
                    + (SystemClock.elapsedRealtime() - cardStartedAt) + "ms");
        }
        traceStartupDuration("system cards construction (" + n + ")", stageStartedAt);

        stageStartedAt = SystemClock.elapsedRealtime();
        LinearLayout strip = row();
        strip.setGravity(Gravity.CENTER_VERTICAL);
        strip.setBackground(box(Kido.PANEL, Kido.LINE, 2));
        strip.setPadding(Kido.px(28), 0, Kido.px(28), 0);
        toast = text("待機中   " + str(R.string.system_hint), Kido.mono, 25, Kido.INK, 0);
        toast.setSingleLine(true);
        toast.setEllipsize(TextUtils.TruncateAt.END);
        strip.addView(toast, new LinearLayout.LayoutParams(0, -2, 1f));
        strip.addView(text("OK ", Kido.mono, 25, Kido.DIM, 0));
        systemOkDescription = text("", Kido.mono, 25, Kido.INK, 0);
        systemOkDescription.setSingleLine(true);
        systemOkDescription.setGravity(Gravity.END);
        strip.addView(systemOkDescription);
        place(z, strip, 122, 830, 1676, 74);
        place(z, text("▲ 主要 " + str(R.string.zone_main_tab), Kido.condBold, 26, Kido.DIM, 0.14f), 122, 966, -1, -1);
        TextView audioHint = text("▼ 放送  RADIO       ▶ 事象  EVENTS", Kido.condBold, 26, Kido.DIM, 0.14f);        audioHint.setGravity(Gravity.END);
        place(z, audioHint, 122, 966, 1676, 34);
        traceStartupDuration("system footer and navigation hints", stageStartedAt);
        traceStartupDuration("system view total", systemStartedAt);
        scheduleCalendarDataPreload();
    }

    private void updateMetroStatus() {
        if (metroView == null) return;
        MetroView.Station station = metroView.getSelectedStation();
        String line = metroView.getLineName();
        int color = metroView.getLineColor();
        setStatus(metroView.getLineKanji(), line, station != null ? station.name.toUpperCase(Locale.ROOT) : "METRO DATA UNAVAILABLE",
                station != null ? String.format(Locale.ROOT, "%02d / %02d", station.number, metroView.getSelectedCount()) : "OFFLINE", color);
    }

    /** Adds invisible focus targets so directional navigation works before these rooms are built. */
    private void createLazyZoneAnchors() {
        metroAnchor = lazyZoneAnchor(METRO_X, METRO_Y, this::ensureMetroView);
        calendarAnchor = lazyZoneAnchor(CALENDAR_X, CALENDAR_Y, this::ensureCalendarView);
        radioAnchor = lazyZoneAnchor(RADIO_X, RADIO_Y, this::ensureRadioView);
        timelineAnchor = lazyZoneAnchor(TIMELINE_X, TIMELINE_Y, this::ensureTimelineView);
    }

    private View lazyZoneAnchor(int x, int y, Runnable buildOnFocus) {
        View anchor = new View(this);
        anchor.setId(View.generateViewId());
        anchor.setFocusable(true);
        anchor.setFocusableInTouchMode(true);
        FrameLayout.LayoutParams room = new FrameLayout.LayoutParams(Kido.px(1920), Kido.px(1080));
        room.leftMargin = Kido.px(x);
        room.topMargin = Kido.px(y);
        board.addView(anchor, room);
        anchor.setOnFocusChangeListener((view, hasFocus) -> {
            if (hasFocus) buildOnFocus.run();
        });
        return anchor;
    }

    private void ensureMetroView() {
        if (metroView == null) buildMetroView();
        metroView.requestFocus();
    }

    private void ensureCalendarView() {
        if (calendarView == null) buildCalendar();
        calendarView.requestInitialFocus();
    }

    private void ensureTimelineView() {
        if (timelineView == null) buildTimeline();
        timelineView.requestFocus();
    }

    private void ensureRadioView() {
        if (radioView == null) buildRadioView();
        radioView.requestInitialFocus();
    }

    private void scheduleTimelineViewPreparation() {
        if (timelinePreparationRequested) return;
        timelinePreparationRequested = true;
        root.postOnAnimation(() -> {
            if (!timelinePreparationRequested || isFinishing() || isDestroyed() || board == null) return;
            long startedAt = SystemClock.elapsedRealtime();
            if (timelineView == null) buildTimeline();
            traceStartupDuration("timeline view preloaded after System Settings focus", startedAt);
        });
    }

    private void scheduleCalendarDataPreload() {
        if (calendarDataPreloadRequested) return;
        calendarDataPreloadRequested = true;
        final int generation = ++calendarDataPreloadGeneration;
        root.postDelayed(() -> {
            if (generation != calendarDataPreloadGeneration || isFinishing() || isDestroyed() || board == null) return;
            long startedAt = SystemClock.elapsedRealtime();
            CalendarView.preloadTodayEvents(this);
            traceStartupDuration("calendar day data preloaded after System render", startedAt);
        }, 48);
    }

    private void scheduleCalendarViewPreparation() {
        if (calendarPreparationRequested) return;
        calendarPreparationRequested = true;
        root.postOnAnimation(() -> {
            if (!calendarPreparationRequested || isFinishing() || isDestroyed() || board == null) return;
            long startedAt = SystemClock.elapsedRealtime();
            if (calendarView == null) buildCalendar();
            traceStartupDuration("calendar view preloaded after Timeline intro", startedAt);
        });
    }

    private void buildMetroView() {
        int anchorId = metroAnchor != null ? metroAnchor.getId() : View.generateViewId();
        if (metroAnchor != null) board.removeView(metroAnchor);
        metroAnchor = null;
        metroView = new MetroView(this);
        metroView.setId(anchorId);
        FrameLayout.LayoutParams room = new FrameLayout.LayoutParams(Kido.px(1920), Kido.px(1080));
        room.leftMargin = Kido.px(METRO_X);
        room.topMargin = Kido.px(METRO_Y);
        board.addView(metroView, room);
        metroView.setOnFocusChangeListener((view, hasFocus) -> {
            if (!hasFocus) return;
            boolean byKey = SystemClock.uptimeMillis() - lastKeyAt < 400;
            if (zone != 6) {
                if (byKey) beeps.section();
                moveTo(6);
            }
        });
        linkEdges();
        traceStartup("metro view built on first visit");
    }

    private void buildCalendar() {
        long creationStartedAt = SystemClock.elapsedRealtime();
        android.util.Log.d("KidoCalendar", "Calendar view creation START at +"
                + (creationStartedAt - startupStartedAt) + "ms");

        int anchorId = calendarAnchor != null ? calendarAnchor.getId() : View.generateViewId();
        if (calendarAnchor != null) board.removeView(calendarAnchor);
        calendarAnchor = null;
        calendarView = new CalendarView(this);
        calendarView.setId(anchorId);
        FrameLayout.LayoutParams room = new FrameLayout.LayoutParams(Kido.px(1920), Kido.px(1080));
        room.leftMargin = Kido.px(CALENDAR_X);
        room.topMargin = Kido.px(CALENDAR_Y);
        board.addView(calendarView, room);
        calendarView.setOnMonthChangedListener(this::updateCalendarPlate);
        calendarView.setOnSectionFocusListener(() -> {
            long callbackStartedAt = SystemClock.elapsedRealtimeNanos();
            boolean initial = !calendarPlateInitialized;
            long hudStartedAt = SystemClock.elapsedRealtimeNanos();
            updateCalendarPlate(calendarView.getDisplayedMonth(), calendarPlateInitialized);
            long hudDuration = SystemClock.elapsedRealtimeNanos() - hudStartedAt;
            calendarPlateInitialized = true;
            boolean byKey = SystemClock.uptimeMillis() - lastKeyAt < 400;
            long navigationDuration = 0;
            if (zone != 4) {
                if (byKey) beeps.section();
                long navigationStartedAt = SystemClock.elapsedRealtimeNanos();
                moveTo(4);
                navigationDuration = SystemClock.elapsedRealtimeNanos() - navigationStartedAt;
            }
            if (initial) {
                android.util.Log.d("KidoCalendar", "[FOCUS] activity callback HUD="
                        + (hudDuration / 1_000_000f) + "ms navigation="
                        + (navigationDuration / 1_000_000f) + "ms total="
                        + ((SystemClock.elapsedRealtimeNanos() - callbackStartedAt) / 1_000_000f) + "ms");
            }
        });
        linkEdges();
        traceStartup("calendar view built on first visit");
        long creationFinishedAt = SystemClock.elapsedRealtime();
        android.util.Log.d("KidoCalendar", "Calendar view creation END at +"
                + (creationFinishedAt - startupStartedAt) + "ms; duration="
                + (creationFinishedAt - creationStartedAt) + "ms");
    }

    private void buildRadioView() {
        int anchorId = radioAnchor != null ? radioAnchor.getId() : View.generateViewId();
        if (radioAnchor != null) board.removeView(radioAnchor);
        radioAnchor = null;
        radioView = new RadioView(this);
        radioView.setId(anchorId);
        addSectionChrome(radioView, RADIO_Y, "放送", "FREQUENCY MODULATOR", 8, -1);
        FrameLayout.LayoutParams room = new FrameLayout.LayoutParams(Kido.px(1920), Kido.px(1080));
        room.leftMargin = Kido.px(RADIO_X);
        room.topMargin = Kido.px(RADIO_Y);
        board.addView(radioView, room);
        radioView.setStatusListener(this::setStatus);
        radioView.setOnSectionFocusListener(() -> {
            radioLandedAt = SystemClock.uptimeMillis();
            boolean byKey = SystemClock.uptimeMillis() - lastKeyAt < 400;
            if (zone != 7) {
                if (byKey) beeps.section();
                moveTo(7);
            }
        });
        linkEdges();
        traceStartup("radio view built on first visit");
    }

    private void buildTimeline() {
        int anchorId = timelineAnchor != null ? timelineAnchor.getId() : View.generateViewId();
        if (timelineAnchor != null) board.removeView(timelineAnchor);
        timelineAnchor = null;
        timelineView = new TimelineView(this);
        timelineView.setId(anchorId);
        FrameLayout.LayoutParams room = new FrameLayout.LayoutParams(Kido.px(1920), Kido.px(1080));
        room.leftMargin = Kido.px(TIMELINE_X);
        room.topMargin = Kido.px(TIMELINE_Y);
        board.addView(timelineView, room);
        timelineView.setOnFocusChangeListener((view, hasFocus) -> {
            if (!hasFocus) return;
            boolean byKey = SystemClock.uptimeMillis() - lastKeyAt < 400;
            if (zone != 5) {
                if (byKey) beeps.section();
                moveTo(5);
            }
        });
        linkEdges();
        traceStartup("timeline view built on first visit");
    }

    /** Explicit moves at section edges, so the remote always lands where the arrows on screen point. */
    /**
     * Connects focusable controls only within their own room. Room-to-room movement is
     * resolved centrally from the room map by navigateAdjacentRoom().
     */
    private void linkEdges() {
        for (View v : favViews) v.setId(View.generateViewId());
        for (View v : hexViews) v.setId(View.generateViewId());
        for (View v : sysViews) v.setId(View.generateViewId());

        for (int i = 0; i < favViews.size(); i++) {
            View card = favViews.get(i);
            card.setNextFocusUpId(card.getId());
            if (i == 0) card.setNextFocusLeftId(card.getId());
            if (i == favViews.size() - 1) card.setNextFocusRightId(card.getId());
            card.setNextFocusDownId(card.getId());
        }

        for (int i = 0; i < hexViews.size(); i++) {
            HexView hex = hexViews.get(i);
            int row = ((Item) hex.getTag()).row;
            boolean rowStart = i == 0 || ((Item) hexViews.get(i - 1).getTag()).row != row;
            boolean rowEnd = i == hexViews.size() - 1
                    || ((Item) hexViews.get(i + 1).getTag()).row != row;
            if (rowStart) hex.setNextFocusLeftId(i == 0 ? hex.getId() : hexViews.get(i - 1).getId());
            if (rowEnd) hex.setNextFocusRightId(i == hexViews.size() - 1
                    ? hex.getId() : hexViews.get(i + 1).getId());
            if (row == 0) hex.setNextFocusUpId(hex.getId());
            if (i == hexViews.size() - 1
                    || ((Item) hexViews.get(i + 1).getTag()).row != row) {
                hex.setNextFocusDownId(hex.getId());
            }
        }

        // System controls retain Android's native focus search within the room.

        if (radioView != null) {
            for (int i = 0; i < 5; i++) {
                View slot = radioView.getSlot(i);
                if (slot == null) continue;
                slot.setNextFocusLeftId(i == 0 ? slot.getId() : radioView.getSlot(i - 1).getId());
                slot.setNextFocusRightId(i == 4 ? slot.getId() : radioView.getSlot(i + 1).getId());
                slot.setNextFocusUpId(slot.getId());
                slot.setNextFocusDownId(slot.getId());
            }
        }
    }

    private static final class Room {
        final int id, x, y;
        Room(int id, int x, int y) { this.id = id; this.x = x; this.y = y; }
    }

    private static final Room[] ROOM_MAP = {
            new Room(7, RADIO_X, RADIO_Y),
            new Room(0, 0, 0),
            new Room(1, 1920, 0),
            new Room(2, 0, 1180),
            new Room(4, CALENDAR_X, CALENDAR_Y),
            new Room(6, METRO_X, METRO_Y),
            new Room(5, TIMELINE_X, TIMELINE_Y)
    };

    private Room roomById(int id) {
        for (Room room : ROOM_MAP) if (room.id == id) return room;
        return null;
    }

    /** Returns the nearest occupied room in one direction, using only the room map. */
    private Room adjacentRoom(Room source, int direction) {
        if (source == null) return null;
        Room target = null;
        int nearest = Integer.MAX_VALUE;
        for (Room room : ROOM_MAP) {
            int dx = room.x - source.x, dy = room.y - source.y;
            boolean horizontal = direction == View.FOCUS_LEFT || direction == View.FOCUS_RIGHT;
            boolean aligned = horizontal ? dy == 0 : dx == 0;
            boolean ahead = direction == View.FOCUS_LEFT ? dx < 0
                    : direction == View.FOCUS_RIGHT ? dx > 0
                    : direction == View.FOCUS_UP ? dy < 0 : dy > 0;
            int distance = Math.abs(dx) + Math.abs(dy);
            if (room.id != source.id && aligned && ahead && distance < nearest) {
                nearest = distance;
                target = room;
            }
        }
        return target;
    }

    private boolean navigateAdjacentRoom(int from, int direction) {
        Room target = adjacentRoom(roomById(from), direction);
        if (target == null) return false;
        navigateToRoom(target.id);
        return true;
    }

    /**
     * Finds the first hop on the shortest route to Main.
     * Direction order breaks equal-length ties; Calendar therefore returns left to System
     * before considering the equally short route up through Apps.
     */
    private void navigateToRoom(int target) {
        switch (target) {
            case 0:
                if (!favViews.isEmpty()) favViews.get(0).requestFocus();
                break;
            case 1:
                if (!hexViews.isEmpty()) hexViews.get(0).requestFocus();
                break;
            case 2:
                if (!sysViews.isEmpty()) sysViews.get(0).requestFocus();
                break;
            case 4: ensureCalendarView(); break;
            case 5: ensureTimelineView(); break;
            case 6: ensureMetroView(); break;
            case 7: ensureRadioView(); break;
        }
    }

    private int focusDirection(int keyCode) {
        if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT) return View.FOCUS_LEFT;
        if (keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) return View.FOCUS_RIGHT;
        if (keyCode == KeyEvent.KEYCODE_DPAD_UP) return View.FOCUS_UP;
        if (keyCode == KeyEvent.KEYCODE_DPAD_DOWN) return View.FOCUS_DOWN;
        return 0;
    }

    private int roomForView(View view) {
        if (view == null) return -1;
        if (view.getTag() instanceof Item) return ((Item) view.getTag()).zone;

        View[] roomViews = {calendarView, timelineView, metroView, radioView};
        int[] roomIds = {4, 5, 6, 7};
        for (int i = 0; i < roomViews.length; i++) {
            View room = roomViews[i];
            for (View child = view; child != null; ) {
                if (child == room) return roomIds[i];
                android.view.ViewParent parent = child.getParent();
                child = parent instanceof View ? (View) parent : null;
            }
        }
        return -1;
    }

    private boolean handleRoomEdge(KeyEvent event, View current) {
        int direction = focusDirection(event.getKeyCode());
        if (direction == 0 || event.getAction() != KeyEvent.ACTION_DOWN
                || event.getRepeatCount() != 0 || current == null) return false;

        int currentRoom = roomForView(current);
        if (currentRoom < 0) return false;

        // Resolve focus inside the room first, then explicitly apply it.
        // This keeps Android's geometric/native focus rules without relying on
        // dispatchKeyEvent() to perform a second implicit focus search.
        View roomRoot = null;
        if (currentRoom == 4) roomRoot = calendarView;
        else if (currentRoom == 5) roomRoot = timelineView;
        else if (currentRoom == 6) roomRoot = metroView;
        else if (currentRoom == 7) roomRoot = radioView;

        if (roomRoot instanceof ViewGroup) {
            View next = ((ViewGroup) roomRoot).focusSearch(current, direction);
            if (next != null && next != current && roomForView(next) == currentRoom) {
                if (next.requestFocus()) return true;
            }
        } else {
            View next = current.focusSearch(direction);
            if (next != null && next != current && roomForView(next) == currentRoom) return false;
        }

        // An edge belongs to the room map even when the neighbouring grid cell is empty.
        // Consume the key when no room exists there; never let Android jump diagonally.
        navigateAdjacentRoom(currentRoom, direction);
        return true;
    }
    private void buildHud() {
        hud = new FrameLayout(this);
        root.addView(hud, match());
        View mask = new View(this);
        mask.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{Kido.VOID, Kido.VOID, Kido.VOID, 0x00040404}));
        place(hud, mask, 0, 0, 1920, 340);

        LinearLayout lab = row();
        lab.setGravity(Gravity.BOTTOM);
        TextView jp = text("現在時刻", Kido.mincho, 30, 0xFF120800, 0);
        jp.setBackgroundColor(Kido.INK);
        jp.setPadding(Kido.px(10), Kido.px(2), Kido.px(10), Kido.px(4));
        lab.addView(jp);
        lab.addView(gap(16));
        lab.addView(text(str(R.string.local_time), Kido.condBold, 26, Kido.INK, 0.12f));
        place(hud, lab, 100, 54, -1, -1);
        place(hud, new SegClockView(this), 86, 98, 680, 164);
        dateText = text(dateLine(), Kido.mono, 26, Kido.DIM, 0.06f);
        place(hud, dateText, 100, 268, -1, -1);

        dataLabels = text(str(R.string.data_labels), Kido.mono, 17, Kido.DIM, 0.06f);
        dataLabels.setLineSpacing(Kido.px(6), 1f);
        // The data block and the NOW PLAYING panel share one spot, as wide as the row of section tabs below it.
        // Its left edge keeps clear of the clock even at 12:59 PM, the clock's widest.
        place(hud, dataLabels, TAB_X + 18, 76, -1, -1);
        dataValues = text("", Kido.mono, 17, Kido.INK, 0.06f);
        dataValues.setLineSpacing(Kido.px(6), 1f);
        place(hud, dataValues, TAB_X + 148, 76, 220, -1);
        buildNowPlaying(hud);

        // Five-column, three-row map: RADIO / MAIN / APPS, SYS / CALENDAR / METRO, TIMELINE.
        int[] tabRows = {2, 0, 0, 0, 1, 1, 1, 0};
        int[] tabColumns = {3, 2, 2, 3, 2, 3, 4, 1};
        for (int i = 0; i < 8; i++) {
            int x = TAB_X + tabColumns[i] * TAB_STEP;
            int y = 204 + tabRows[i] * 44;
            FrameLayout tab = new FrameLayout(this);
            tabBg[i] = box(Kido.withAlpha(Kido.GREEN, 0.1f), Kido.withAlpha(Kido.GREEN, 0.45f), 2);
            tab.setBackground(tabBg[i]);
            String tabLabel = i == 0 ? "SEQN" : i == 1 ? "AUDIO" : i == 5 ? "EVENT" : i == 6 ? "METRO" : i == 7 ? "RADIO" : str(ZONE_TABS[i - 2]);
            tabText[i] = text(tabLabel, Kido.condBold, 18, Kido.withAlpha(Kido.LIME, 0.85f), 0.1f);
            tabText[i].setGravity(Gravity.CENTER);
            tabText[i].setSingleLine(true);
            place(tab, tabText[i], 0, 0, TAB_W, 36);
            if (i == 1) tab.setVisibility(View.GONE); // Music view is deprecated; keep its legacy code dormant.
            place(hud, tab, x, y, TAB_W, 36);
        }

        plate = new FrameLayout(this);
        plateBg = new GradientDrawable();
        plateBg.setColor(plateColor);
        plate.setBackground(plateBg);
        plateKanji = text("映画", Kido.mincho, 104, 0xFF0A0505, 0);
        place(plate, plateKanji, 26, 6, 470, -1);
        plateEn = text(str(R.string.cat_film), Kido.condBold, 38, 0xFF0A0505, 0.1f);
        plateEn.setAutoSizeTextTypeUniformWithConfiguration(
                Kido.px(20), Kido.px(38), Kido.px(1), android.util.TypedValue.COMPLEX_UNIT_PX);
        place(plate, plateEn, 30, 136, 470, -1);
        place(plate, new Stripes(this, 0x8C000000), 490, 0, 150, 196);
        plateHalo = new GlowView(this, Kido.px(60), false, false, Kido.px(180));
        plateHalo.setColor(Kido.withAlpha(plateColor, 0.85f));
        place(hud, plateHalo, 1000, -130, 1000, 556);
        unclip(plateHalo);
        place(hud, plate, 1180, 50, 640, 196);

        FrameLayout sub = new FrameLayout(this);
        subBg = box(0xE6040404, plateColor, 2);
        sub.setBackground(subBg);
        subLeft = text("", Kido.condBold, 30, Kido.CREAM, 0.1f);
        subLeft.setSingleLine(true);
        place(sub, subLeft, 22, 12, 596, -1);
        subRight = text(str(R.string.ready), Kido.mono, 22, Kido.DIM, 0);
        subRight.setGravity(Gravity.END);
        place(sub, subRight, 460, 18, 158, -1);
        place(hud, sub, 1180, 262, 640, 64);

        LinearLayout mark = row();
        mark.setGravity(Gravity.BOTTOM);
        mark.addView(text("起動", Kido.mincho, 24, Kido.DIM, 0));
        mark.addView(gap(10));
        mark.addView(text("KIDŌ", Kido.condBold, 22, Kido.DIM, 0.16f));
        mark.addView(gap(10));
        mark.addView(text("v" + versionName(), Kido.mono, 20, Kido.DIM, 0.08f));
        footerMark = mark;
        place(hud, mark, 100, 1046, -1, -1);
        ticker = text("", Kido.mono, 18, Kido.DIM, 0.06f);
        ticker.setSingleLine(true);
        place(hud, ticker, 430, 1050, 860, -1);
        footerZone = text("SEC-01 // " + str(ZONE_TABS[0]), Kido.mono, 20, Kido.DIM, 0.08f);
        footerZone.setGravity(Gravity.END);
        place(hud, footerZone, 1300, 1050, 520, -1);
        showTabs(0);
        showNowPlaying();
        if (calendarView != null) updateCalendarPlate(calendarView.getDisplayedMonth());
    }

    /**
     * The NOW PLAYING panel: 音楽 tag, title, artist and app, a seven-segment elapsed time, a play or pause mark
     * and a level meter, all in the playing app's color. It never takes focus by itself: Up from the main panels
     * moves onto it (see npKey), and holding OK on the playing app or the remote's own play/pause key work too.
     */
    private void buildNowPlaying(FrameLayout hud) {
        npPanel = new FrameLayout(this);
        npPanel.setFocusable(true);
        npBg = box(0xE6040404, Kido.LINE, 2);
        npPanel.setBackground(npBg);
        npAccent = new View(this);
        place(npPanel, npAccent, 0, 0, 6, 150);
        LinearLayout head = row();
        head.setGravity(Gravity.CENTER_VERTICAL);
        npTag = text("音楽", Kido.mincho, 20, 0xFF120800, 0);
        npTagBg = new GradientDrawable();
        npTag.setBackground(npTagBg);
        npTag.setPadding(Kido.px(6), Kido.px(2), Kido.px(6), Kido.px(3));
        head.addView(npTag);
        head.addView(gap(8));
        npHead = text(str(R.string.now_playing), Kido.condBold, 18, Kido.INK, 0.12f);
        head.addView(npHead);
        place(npPanel, head, 18, 12, -1, -1);
        npState = text("", Kido.mincho, 18, Kido.DIM, 0);
        npState.setGravity(Gravity.END);
        place(npPanel, npState, NP_W - 100, 14, 84, -1);
        npTitle = text("", Kido.condBold, 30, Kido.CREAM, 0.04f);
        marquee(npTitle);
        place(npPanel, npTitle, 18, 46, NP_W - 34, -1);
        npArtist = text("", Kido.mono, 18, Kido.DIM, 0);
        marquee(npArtist);
        place(npPanel, npArtist, 18, 84, NP_W - 34, -1);
        // Elapsed / total time, then the play or pause mark and the meter in what's left of the row.
        npTime = new SegClockView(this, true);
        place(npPanel, npTime, 10, 106, 240, 40);
        npGlyph = new PlayGlyph(this);
        place(npPanel, npGlyph, 258, 116, 20, 20);
        npMeter = new PillsView(this, 9);
        place(npPanel, npMeter, 290, 114, NP_W - 306, 24);
        npPanel.setOnFocusChangeListener((v, has) -> {
            paintNowPlaying();
            // The tile glow comes back on its own when focus returns to a tile.
            if (has) for (GlowView g : zoneGlow) if (g != null) g.animate().alpha(0f).setDuration(200).start();
            if (has && SystemClock.uptimeMillis() - lastKeyAt < 400) beeps.tick();
        });
        npPanel.setVisibility(View.GONE);
        place(hud, npPanel, TAB_X, 46, NP_W, 150);
    }

    /**
     * A line that scrolls slowly, like a car stereo, when it's too long to fit: a pause at the start, a steady
     * scroll, then round again. Lines that fit stay still. With animations turned off on the TV it's cut short.
     */
    private static void marquee(TextView t) {
        t.setSingleLine(true);
        if (ValueAnimator.areAnimatorsEnabled()) {
            t.setEllipsize(TextUtils.TruncateAt.MARQUEE);
            t.setMarqueeRepeatLimit(-1);
            t.setSelected(true);
        } else {
            t.setEllipsize(TextUtils.TruncateAt.END);
        }
    }

    /** Sets a line's text only when it changes, so a scrolling line isn't sent back to the start every second. */
    private static void setLine(TextView t, String s) {
        if (!s.contentEquals(t.getText())) t.setText(s);
    }

    /** Colors the panel: the app's color at rest, and KIDŌ's orange focus fill with dark text when focused. */
    private void paintNowPlaying() {
        boolean f = npPanel.isFocused();
        int dark = Kido.DARK_TEXT;
        npBg.setColor(f ? Kido.ORANGE : 0xE6040404);
        npBg.setStroke(Kido.px(f ? 3 : 2), f ? Kido.FOCUS_RIM : Kido.withAlpha(npColor, 0.55f));
        npAccent.setBackgroundColor(f ? dark : npColor);
        npTagBg.setColor(f ? dark : npColor);
        npTag.setTextColor(f ? Kido.ORANGE : 0xFF120800);
        npHead.setTextColor(f ? dark : Kido.INK);
        npState.setTextColor(f ? dark : Kido.DIM);
        npTitle.setTextColor(f ? dark : Kido.CREAM);
        npArtist.setTextColor(f ? dark : Kido.DIM);
        npTime.setColor(f ? dark : npColor);
        npGlyph.set(nowPlaying.playing(), f ? dark : npColor);
        // While focused, the artist line says what the keys do.
        setLine(npArtist, f ? str(R.string.np_hint) : npArtistLine);
    }

    /**
     * Keys while the panel has focus: OK plays or pauses, Left and Right skip tracks when the app allows it,
     * Down or Back go back to where focus came from.
     */
    private boolean npKey(KeyEvent e) {
        int k = e.getKeyCode();
        boolean press = e.getAction() == KeyEvent.ACTION_DOWN && e.getRepeatCount() == 0;
        switch (k) {
            case KeyEvent.KEYCODE_DPAD_CENTER:
            case KeyEvent.KEYCODE_ENTER:
                if (press) {
                    nowPlaying.playPause();
                    beeps.tick();
                }
                return true;
            case KeyEvent.KEYCODE_DPAD_LEFT:
            case KeyEvent.KEYCODE_DPAD_RIGHT:
                if (press && nowPlaying.skip(k == KeyEvent.KEYCODE_DPAD_RIGHT)) beeps.tick();
                return true;
            case KeyEvent.KEYCODE_DPAD_DOWN:
                if (press) leaveNowPlaying();
                return true;
            case KeyEvent.KEYCODE_BACK:
                if (e.getAction() == KeyEvent.ACTION_UP) leaveNowPlaying();
                return true;
            case KeyEvent.KEYCODE_DPAD_UP:
                return true;
            default:
                return false;
        }
    }

    /** Hands focus back to the panel it came from (or the first main panel). */
    private void leaveNowPlaying() {
        View back = npReturn != null && npReturn.isAttachedToWindow() ? npReturn : favViews.isEmpty() ? null : favViews.get(0);
        npReturn = null;
        if (back != null) back.requestFocus();
    }
    /** Shows what's playing, or the data block again when nothing is (or NOW PLAYING is off). */
    private void showNowPlaying() {        if (npPanel == null) return;        boolean show = prefs.getBoolean("nowplaying", false) && nowPlaying.active();
        // Music stopped while the panel had focus: hand focus back before it hides, so it doesn't land at random.
        if (!show && npPanel.hasFocus()) leaveNowPlaying();
        npPanel.setVisibility(show ? View.VISIBLE : View.GONE);
        dataLabels.setVisibility(show ? View.INVISIBLE : View.VISIBLE);
        dataValues.setVisibility(show ? View.INVISIBLE : View.VISIBLE);
        handler.removeCallbacks(meterTick);
        if (!show) {
            npLast = null;
            return;
        }
        String pkg = nowPlaying.packageName();
        App app = appsByPkg.get(pkg);
        int color = app != null ? app.look.glow : Kido.Cat.MUSIC.color;
        String appName = app != null ? app.displayName() : appLabel(pkg);
        String title = nowPlaying.title().toUpperCase(Locale.ROOT);
        String artist = nowPlaying.artist();
        setLine(npTitle, title);
        npArtistLine = (artist != null && !artist.isEmpty() ? artist + " // " : "") + appName.toUpperCase(Locale.ROOT);
        npColor = color;
        boolean playing = nowPlaying.playing();
        npState.setText(playing ? "再生中" : "一時停止");
        paintNowPlaying();
        long t = nowPlaying.elapsedSeconds();
        npTime.setVisibility(t >= 0 ? View.VISIBLE : View.INVISIBLE);
        if (t >= 0) npTime.showElapsed(t, nowPlaying.totalSeconds());
        if (playing) handler.post(meterTick);
        else npMeter.setLevel(0f);
        if (!title.equals(npLast)) {
            npLast = title;
            log(str(R.string.log_playing, title));
        }
    }

    /** The level meter is decoration: it moves while something plays, like a deck's meter would. */
    private final Runnable meterTick = new Runnable() {
        private final Random random = new Random();

        @Override
        public void run() {
            npMeter.setLevel(0.35f + random.nextFloat() * 0.6f);
            handler.postDelayed(this, 160);
        }
    };

    private String appLabel(String pkg) {
        try {
            PackageManager pm = getPackageManager();
            return String.valueOf(pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)));
        } catch (PackageManager.NameNotFoundException e) {
            return pkg;
        }
    }

    // ---------------------------------------------------------------- focus

    static final class Item {
        final int zone, row;
        final App app;
        final String[] status;

        Item(int zone, App app, int row) {
            this(zone, app, row, null);
        }

        Item(int zone, App app, int row, String[] status) {
            this.zone = zone;
            this.app = app;
            this.row = row;
            this.status = status;
        }
    }

    private void focused(View v) {
        lastFocused = v;
        Item item = (Item) v.getTag();
        if (item.zone == 2) updateSystemInfo(item);
        if (item.zone == 1 && appVisualsDirty) applyPreparedAppLooks();
        hiveMoved = item.zone == 1 && item.app != null && scrollHive(item.row, true);
        if (item.zone != 3) glowBehind(v);
        boolean byKey = SystemClock.uptimeMillis() - lastKeyAt < 400;
        boolean newZone = item.zone != zone;
        if (newZone) {
            if (byKey) beeps.section();
            moveTo(item.zone);
        } else if (byKey) {
            beeps.tick();
        }
        if (newZone || !holding) landedAt = SystemClock.uptimeMillis();
        // While an arrow is held, the status block waits until focus comes to rest, so it doesn't
        // flash through every app's color on the way past.
        handler.removeCallbacks(settle);
        if (item.zone == 3) {
            pendingStatus = null;
        } else if (holding) {
            pendingStatus = v;
            handler.postDelayed(settle, SETTLE_MS);
        } else {
            showStatus(v);
        }
    }

    private final Runnable settle = () -> {
        if (pendingStatus != null) showStatus(pendingStatus);
        pendingStatus = null;
    };

    private void showStatus(View v) {
        Item item = (Item) v.getTag();
        if (item.app != null) log(str(R.string.log_focus, "CH." + item.app.ch + " "
                + item.app.displayName().toUpperCase(Locale.ROOT)));
        else if (item.status != null) log(str(R.string.log_focus, item.status[2]));
        if (item.app != null) {
            App a = item.app;
            String shownName = a.displayName();
            setStatus(a.look.kanji, a.look.category, shownName.toUpperCase(Locale.ROOT) + " // CH." + a.ch, str(R.string.ready), a.look.glow);
            if (item.zone == 0) {
                readCh.setText(a.ch);
                readUpdated.setText(updatedOn(a.pkg));
                readName.setText(str(R.string.launch_name, a.displayName().toUpperCase(Locale.ROOT)));
            } else {
                scrollLinkList(a);
                for (TextView r : linkRows) {
                    boolean on = r.getTag() == a;
                    r.setTextColor(on ? Kido.INK : Kido.DIM);
                    App linked = (App) r.getTag();
                    r.setText((on ? "▶ " : "  ") + "CH." + linked.ch + " " + linked.displayName().toUpperCase(Locale.ROOT));
                }
                detailHead.setText(str(R.string.link_ok, a.ch));
            }
        } else if (item.status != null) {
            int color = item.status[0].equals("入力") ? 0xFFB46CFF : item.status[0].equals("通信") ? Kido.GREEN : Kido.AMBER;
            setStatus(item.status[0], item.status[1], item.status[2], item.status[3], color);
        }
    }

    /** Keeps the System readout tied to the card that currently owns focus. */
    private void updateSystemInfo(Item item) {
        if (toast == null || item == null || item.zone != 2 || item.status == null) return;
        String[] status = item.status;
        SpannableStringBuilder message = new SpannableStringBuilder();
        boolean isInput = status.length > 4 && status[4] != null;
        if (isInput) {
            int port = inputPortNo.containsKey(status[4]) ? inputPortNo.get(status[4]) : 0;
            String device = cecSeen.get(status[4]);
            boolean linked = !status[3].equals(str(R.string.empty));
            appendSystemPart(message, "PORT ", Kido.DIM);
            appendSystemPart(message, String.format(Locale.ROOT, "%02d", port), Kido.CREAM);
            appendSystemPart(message, "   SLOT ", Kido.DIM);
            appendSystemPart(message, linked ? "ACTIVE" : "EMPTY", linked ? Kido.GREEN : Kido.AMBER);
            appendSystemPart(message, "   TYPE ", Kido.DIM);
            appendSystemPart(message, String.format(Locale.ROOT, "HDMI %02d", port), Kido.CREAM);
            appendSystemPart(message, "   STATUS ", Kido.DIM);
            appendSystemPart(message, device != null && !device.trim().isEmpty()
                    ? "DEVICE LINKED" : linked ? "SIGNAL DETECTED" : "NO DEVICE DETECTED",
                    linked ? Kido.GREEN : Kido.AMBER);
            String arcType = inputArcType.get(status[4]);
            if (arcType != null) {
                appendSystemPart(message, "   AUDIO RETURN ", Kido.DIM);
                appendSystemPart(message, arcType, Kido.GREEN);
            }
            if (device != null && !device.trim().isEmpty()) {
                appendSystemPart(message, "   DEVICE ", Kido.DIM);
                appendSystemPart(message, device.trim().toUpperCase(Locale.ROOT), Kido.CREAM);
            }
        } else if (status[1].equals(str(R.string.wireless))) {
            appendSystemPart(message, "SYSTEM ", Kido.DIM);
            appendSystemPart(message, "WIRELESS", Kido.CREAM);
            appendSystemPart(message, "   ACCESS ", Kido.DIM);
            appendSystemPart(message, "LOCATION-FREE", Kido.GREEN);
            appendSystemPart(message, "   STATUS ", Kido.DIM);
            appendSystemPart(message, wifiConnected ? "RADIO ACTIVE" : "RADIO OFFLINE",
                    wifiConnected ? Kido.GREEN : Kido.AMBER);
        } else {
            appendSystemPart(message, "SYSTEM ", Kido.DIM);
            appendSystemPart(message, "CONFIGURATION", Kido.CREAM);
            appendSystemPart(message, "   MODULE ", Kido.DIM);
            appendSystemPart(message, "SETTINGS", Kido.GREEN);
            appendSystemPart(message, "   STATUS ", Kido.DIM);
            appendSystemPart(message, "READY", Kido.CREAM);
        }
        toast.setText(message);
        String action = isInput ? "SWITCH INPUT"
                : status[1].equals(str(R.string.wireless)) ? "OPEN WI-FI" : "OPEN SETTINGS";
        systemOkDescription.setText(action);
    }

    private void appendSystemPart(SpannableStringBuilder target, String value, int color) {
        int start = target.length();
        target.append(value);
        target.setSpan(new ForegroundColorSpan(color), start, target.length(),
                android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
    }

    /** Moves the zone's glow behind the focused tile: orange for apps, green for inputs and settings. */
    private void glowBehind(View v) {
        Item item = (Item) v.getTag();
        for (int i = 0; i < 3; i++) {
            if (i == item.zone) continue;
            GlowView other = zoneGlow[i];
            if (other == null) continue;
            if (i == 0) other.setAlpha(0f);
            else other.animate().alpha(0f).setDuration(200).start();
        }
        if (item.zone == 1) return;
        GlowView g = zoneGlow[item.zone];
        FrameLayout.LayoutParams vp = (FrameLayout.LayoutParams) v.getLayoutParams();
        FrameLayout.LayoutParams gp = (FrameLayout.LayoutParams) g.getLayoutParams();
        int pad = Kido.px(34);
        int lift = Kido.px(12);
        if (gp.width != vp.width + pad * 2 || gp.height != vp.height + pad * 2) {
            gp.width = vp.width + pad * 2;
            gp.height = vp.height + pad * 2;
            g.setLayoutParams(gp);
        }
        g.setColor(Kido.withAlpha(item.zone == 2 ? Kido.GREEN : Kido.ORANGE, 0.7f));
        float gx = vp.leftMargin - pad;
        float gy = vp.topMargin - pad - lift;
        if (moving != null) g.setColor(Kido.withAlpha(Kido.WARN, 0.85f));
        if (item.zone == 0) {
            // Main keeps its focus glow aligned immediately.
            g.animate().cancel();
            g.setTranslationX(gx);
            g.setTranslationY(gy);
            if (g.getAlpha() <= 0.05f) {
                g.animate().alpha(1f).setDuration(220).start();
            } else {
                g.setAlpha(1f);
            }
            return;
        }
        if (item.zone == 2) {
            // System keeps the glow, but snaps it to the focused card without a follow animation.
            g.animate().cancel();
            g.setTranslationX(gx);
            g.setTranslationY(gy);
            g.setAlpha(1f);
            return;
        }
        if (g.getAlpha() > 0.05f) {
            // The glow slides straight from the last tile to the new one, diagonals included, moving X and Y
            // together (and with the honeycomb when it scrolls). While moving an app its alpha pulses instead.
            android.view.ViewPropertyAnimator a = g.animate().translationX(gx).translationY(gy)
                    .setDuration(hiveMoved ? 340 : 240).setInterpolator(fluid);
            if (moving == null) a.alpha(1f);
            a.start();
            return;
        }
        g.animate().cancel();
        g.setTranslationX(gx);
        g.setTranslationY(gy);
        g.animate().alpha(1f).setDuration(220).start();
    }

    /**
     * Slides the honeycomb so the focused row is fully on screen: two rows show at a time, the rows above
     * fade out under the section title and the ones below wait off screen, with a hint that there are more.
     */
    private boolean scrollHive(int row, boolean animate) {
        if (hexViews.isEmpty()) return false;
        int lastRow = ((Item) hexViews.get(hexViews.size() - 1).getTag()).row;
        int top = Math.max(0, Math.min(row - 1, lastRow - 1));
        boolean moved = top != hiveTop;
        hiveTop = top;
        float shift = -Kido.px(top * HEX_PITCH);
        for (HexView h : hexViews) {
            int r = ((Item) h.getTag()).row;
            float alpha = r >= top && r <= top + 1 ? 1f : 0f;
            if (animate) {
                h.animate().translationX(0).translationY(shift).alpha(alpha).setDuration(340)
                        .setInterpolator(fluid).withLayer().start();
            } else {
                h.setTranslationX(0);
                h.setTranslationY(shift);
                h.setAlpha(alpha);
            }
        }
        if (hiveMore != null) {
            boolean above = top > 0, below = top + 1 < lastRow;
            hiveMore.setText(above || below ? (above ? "▲ " : "") + (below ? "▼ " : "") + str(R.string.more_channels) : "");
        }
        return moved;
    }

    /** Keeps the focused channel inside the link status list, with a line of context above and below. */
    private void scrollLinkList(App a) {
        if (linkList == null || linkBox == null || linkRows.isEmpty()) return;
        int rowH = linkRows.get(0).getHeight();
        int boxH = linkBox.getHeight();
        if (rowH <= 0 || boxH <= 0) return;
        int visible = Math.max(1, boxH / rowH);
        int n = linkRows.size();
        int i = 0;
        while (i < n && linkRows.get(i).getTag() != a) i++;
        if (i >= n || n <= visible) {
            linkTop = 0;
        } else {
            if (i < linkTop + 1) linkTop = i - 1;
            if (i > linkTop + visible - 2) linkTop = i - visible + 2;
            linkTop = Math.max(0, Math.min(linkTop, n - visible));
        }
        linkList.animate().translationY(-linkTop * rowH).setDuration(260).setInterpolator(fluid).start();
    }

    private void moveTo(int z) {
        moveTo(z, null);
    }

    private void moveTo(int z, Runnable onPanEnd) {
        int previousZone = zone;
        if (previousZone != z) {
            if (z == 0) {
                roomHistory.clear();
                historyBackTarget = -1;
            } else if (historyBackTarget == z) {
                historyBackTarget = -1;
            } else if (!roomHistory.isEmpty() && roomHistory.peekLast() == z) {
                roomHistory.removeLast();
            } else {
                roomHistory.addLast(previousZone);
            }
        }
        zone = z;
        if (z == 7) {
            handler.removeCallbacks(arrive);
            board.animate().translationX(-Kido.px(RADIO_X)).translationY(-Kido.px(RADIO_Y))
                    .setDuration(620).setInterpolator(fluid).withEndAction(() -> {
                        intro(7);
                        if (onPanEnd != null) onPanEnd.run();
                    }).start();
            showTabs(7);
            footerZone.setText("SEC-08 // RADIO NETWORK");
            log("SEC-08 // RADIO NETWORK");
            return;
        }
        if (z == 6) {
            handler.removeCallbacks(arrive);
            board.animate().translationX(-Kido.px(METRO_X)).translationY(-Kido.px(METRO_Y))
                    .setDuration(620).setInterpolator(fluid).withEndAction(() -> {
                        if (metroView != null) metroView.intro();
                        if (onPanEnd != null) onPanEnd.run();
                    }).start();
            showTabs(6);
            footerZone.setText("SEC-03 // METRO EXPLORER");
            updateMetroStatus();
            log("SEC-03 // METRO EXPLORER");
            return;
        }
        if (z == 5) {
            if (timelineView != null) timelineView.resetToToday();
            handler.removeCallbacks(arrive);
            board.animate().translationX(-Kido.px(TIMELINE_X)).translationY(-Kido.px(TIMELINE_Y))
                    .setDuration(620).setInterpolator(fluid).withEndAction(() -> {
                        intro(5);
                        if (onPanEnd != null) onPanEnd.run();
                    }).start();
            showTabs(5);
            footerZone.setText("SEC-07 // TIMELINE");
            updateTimelineStatus();
            log(str(R.string.log_sector, 7, "TIMELINE"));
            return;
        }
        if (z == 4) {
            handler.removeCallbacks(arrive);
            board.animate().translationX(-Kido.px(CALENDAR_X)).translationY(-Kido.px(CALENDAR_Y))
                    .setDuration(620).setInterpolator(fluid).withEndAction(onPanEnd).start();
            showTabs(4);
            footerZone.setText("SEC-06 // EVENT ARCHIVE");
            log(str(R.string.log_sector, 6, "EVENT ARCHIVE"));
            handler.postDelayed(arrive, 420);
            return;
        }
        if (z == 3) {
            // Music is the fourth room, but owns its own view, intro and focus glow.
            handler.removeCallbacks(arrive);
            board.animate().translationX(-Kido.px(ZONES[z][0])).translationY(-Kido.px(ZONES[z][1]))
                    .setDuration(620).setInterpolator(fluid).withEndAction(() -> {
                        if (musicActive && musicView != null) {
                            musicView.intro();
                        }
                        if (onPanEnd != null) onPanEnd.run();
                    }).start();
            return;
        }
        board.animate().translationX(-Kido.px(ZONES[z][0])).translationY(-Kido.px(ZONES[z][1]))
                .setDuration(620).setInterpolator(fluid).withEndAction(onPanEnd).start();
        showTabs(z);
        footerZone.setText("SEC-0" + (z + 1) + " // " + str(ZONE_TABS[z]));
        log(str(R.string.log_sector, z + 1, str(ZONE_TITLES[z])));
        // Draw the section in as the pan settles; a newer move cancels it.
        handler.removeCallbacks(arrive);
        handler.postDelayed(arrive, 420);
    }

    private final Runnable arrive = () -> intro(zone);

    /** Draws a section in: the frame traces itself, the accent bar extends and the header count runs up. */
    private void intro(int z) {
        // Main is intentionally rendered in its final state; no intro or counter animation.
        if (z == 0) return;
        if (z == 6) {
            if (metroView != null) metroView.intro();
            return;
        }
        if (z == 7) {
            if (radioFrame != null) radioFrame.trace(620);
            if (radioAccent != null) {
                radioAccent.animate().cancel();
                radioAccent.clearAnimation();
                radioAccent.setScaleX(1f);
                radioAccent.setAlpha(1f);
            }
            return;
        }
        if (z == 5) {
            if (timelineView != null) timelineView.intro(this::scheduleCalendarViewPreparation);
            return;
        }
        if (z == 4) {
            if (calendarView != null) calendarView.intro();
            return;
        }
        if (z == 3) {
            if (musicView != null) musicView.intro();
            return;
        }
        if (zoneFrames[z] == null) return;
        zoneFrames[z].trace(620);
        // Apps and System keep their counters and accent bars static.
        if (z == 1 || z == 2) return;
        View a = zoneAccents[z];
        a.setScaleX(0f);
        a.animate().scaleX(1f).setDuration(560).setInterpolator(snap).start();
        TextView tag = zoneTags[z];
        if (tag == null) return;
        String format = zoneTagFormat[z];
        ValueAnimator count = ValueAnimator.ofInt(0, zoneTagCount[z]);
        count.setDuration(520);
        count.addUpdateListener(v -> tag.setText(String.format(Locale.ROOT, format, (int) v.getAnimatedValue())));
        count.start();
    }

    /** A section header count, e.g. CHANNELS // 07 ONLINE, which runs up from zero when the section draws in. */
    private TextView counter(int z, String format, int count) {
        TextView t = text(String.format(Locale.ROOT, format, count), Kido.mono, 22, Kido.DIM, 0.08f);
        zoneTags[z] = t;
        zoneTagFormat[z] = format;
        zoneTagCount[z] = count;
        return t;
    }

    private void showTabs(int z) {
        for (int i = 0; i < 8; i++) {
            int activeTab = z == 4 ? 5 : z == 5 ? 0 : z == 6 ? 6 : z == 7 ? 7 : z + 2;
            boolean on = audioTabActive ? i == 1 : i == activeTab;
            tabBg[i].setColor(on ? Kido.withAlpha(Kido.RED, 0.18f) : Kido.withAlpha(Kido.GREEN, 0.1f));
            tabBg[i].setStroke(Kido.px(2), on ? Kido.RED : Kido.withAlpha(Kido.GREEN, 0.45f));
            tabText[i].setTextColor(on ? Kido.RED : Kido.withAlpha(Kido.LIME, 0.85f));
        }
    }

    private void showAudioTab(boolean active) {
        audioTabActive = active;
        showTabs(zone);
    }

    /** Long names are shortened with "…" before the " // CH.xx" part, so the status line stays on one line. */
    private String fitStatus(String s) {
        int max = Kido.px(s.startsWith("CYCLE //") ? 590 : 428);
        android.text.TextPaint p = subLeft.getPaint();
        if (p.measureText(s) <= max) return s;
        int cut = s.lastIndexOf(" // ");
        String tail = cut > 0 ? s.substring(cut) : "";
        String head = cut > 0 ? s.substring(0, cut) : s;
        while (head.length() > 1 && p.measureText(head.trim() + "…" + tail) > max) head = head.substring(0, head.length() - 1);
        return head.trim() + "…" + tail;
    }

    private void updateCalendarPlate(java.time.YearMonth month) {
        updateCalendarPlate(month, true);
    }

    private void updateCalendarPlate(java.time.YearMonth month, boolean animate) {
        int index = month.getMonthValue() - 1;
        String metadata = String.format(Locale.ROOT, "CYCLE // %02d  PERIOD // %02d",
                month.getMonthValue(), month.lengthOfMonth());
        String epoch = String.format(Locale.ROOT, "EPOCH // %04d", month.getYear());
        setStatus(CALENDAR_MONTH_KANJI[index], month.getMonth().name(), metadata, epoch,
                CALENDAR_MONTH_COLORS[index], animate);
    }

    private void updateTimelineStatus() {
        if (timelineView == null) return;
        TimelineView.Event event = timelineView.getSelectedEvent();
        int color = TimelineView.categoryColor(event.category);
        setStatus("事象", "EVENT STREAM", event.category.toUpperCase(Locale.ROOT),
                "SELECTED", color);
    }

    private void animateStatusText(TextView view, String value) {
        if (value.equals(view.getText().toString())) return;
        view.animate().cancel();
        view.setText(value);
        view.setAlpha(0f);
        view.setTranslationX(-Kido.px(14));
        view.animate().alpha(1f).translationX(0).setDuration(300).setInterpolator(fluid).start();
    }

    private void setStatus(String kanji, String en, String left, String right, int color) {
        setStatus(kanji, en, left, right, color, true);
    }

    private void setStatus(String kanji, String en, String left, String right, int color, boolean animate) {
        if (!kanji.equals(plateKanji.getText().toString()) || !en.equals(plateEn.getText().toString())) {
            plateKanji.animate().cancel();
            plateKanji.setText(kanji);
            plateEn.setText(en);
            if (animate) {
                plateKanji.setAlpha(0f);
                plateKanji.setTranslationX(-Kido.px(14));
                plateKanji.animate().alpha(1f).translationX(0).setDuration(300).setInterpolator(fluid).start();
            } else {
                plateKanji.setAlpha(1f);
                plateKanji.setTranslationX(0f);
            }
        }
        if (animate) {
            animateStatusText(subLeft, fitStatus(left));
            animateStatusText(subRight, right);
        } else {
            subLeft.animate().cancel();
            subRight.animate().cancel();
            subLeft.setText(fitStatus(left));
            subRight.setText(right);
            subLeft.setAlpha(1f);
            subRight.setAlpha(1f);
            subLeft.setTranslationX(0f);
            subRight.setTranslationX(0f);
        }
        subLeft.setTextColor(Kido.CREAM);
        subRight.setTextColor(Kido.DIM);
        if (color == plateColor) return;
        if (!animate) {
            plateBg.setColor(color);
            plateHalo.setColor(Kido.withAlpha(color, 0.85f));
            subBg.setStroke(Kido.px(2), color);
        } else {
            ValueAnimator anim = ValueAnimator.ofObject(new ArgbEvaluator(), plateColor, color);
            anim.setDuration(450);
            anim.addUpdateListener(a -> {
                int c = (int) a.getAnimatedValue();
                plateBg.setColor(c);
                plateHalo.setColor(Kido.withAlpha(c, 0.85f));
                subBg.setStroke(Kido.px(2), c);
            });
            anim.start();
        }
        plateColor = color;
    }

    // ---------------------------------------------------------------- actions

    private void launch(App app) {
        launch.removeAllViews();
        int glowColor = app.look.glow;
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        TextView bits = text(randomBits(160), Kido.mono, 18, Kido.withAlpha(glowColor, 0.6f), 0);
        bits.setSingleLine(true);
        col.addView(bits);
        col.addView(glowRule(glowColor));
        LinearLayout body = row();
        body.setGravity(Gravity.CENTER_VERTICAL);
        body.setPadding(0, Kido.px(30), 0, Kido.px(26));        // Title-card type: heavy white Mincho, squeezed narrow and set big.
        LinearLayout left = new LinearLayout(this);        left.setOrientation(LinearLayout.VERTICAL);
        LinearLayout top = row();
        top.setGravity(Gravity.BOTTOM);
        TextView stamp = text("起動", Kido.mincho, 230, 0xFFFFFFFF, 0);
        stamp.setTextScaleX(0.78f);
        stamp.setShadowLayer(Kido.px(26), 0, 0, Kido.withAlpha(glowColor, 0.7f));
        top.addView(stamp);
        top.addView(gap(30));
        LinearLayout side = new LinearLayout(this);
        side.setOrientation(LinearLayout.VERTICAL);
        side.setPadding(0, 0, 0, Kido.px(30));
        TextView circuit = text("第" + app.ch + "回線", Kido.mincho, 64, 0xFFFFFFFF, 0);
        circuit.setTextScaleX(0.8f);
        side.addView(circuit);
        side.addView(text(str(R.string.launch_sequence, app.look.category), Kido.condBold, 30, glowColor, 0.16f));
        top.addView(side);
        left.addView(top);
        TextView name = text(app.displayName().toUpperCase(Locale.ROOT), Kido.mincho, 130, 0xFFFFFFFF, 0);
        name.setTextScaleX(0.82f);
        name.setSingleLine(true);
        fitWords(name, Kido.px(960));
        left.addView(name);
        body.addView(left, new LinearLayout.LayoutParams(0, -2, 1f));

        LinearLayout ladder = new LinearLayout(this);
        ladder.setOrientation(LinearLayout.VERTICAL);
        List<View> slots = new ArrayList<>();
        List<TextView> states = new ArrayList<>();
        String[] phases = getResources().getStringArray(R.array.launch_phases);
        for (String p : phases) {
            LinearLayout r = row();
            r.setGravity(Gravity.CENTER_VERTICAL);
            r.addView(text(p, Kido.condBold, 22, glowColor, 0.12f), new LinearLayout.LayoutParams(Kido.px(130), -2));
            View slot = new View(this);
            GradientDrawable sd = new GradientDrawable();
            sd.setCornerRadius(Kido.px(11));
            sd.setColor(0xFF3A0006);
            slot.setBackground(sd);
            r.addView(slot, new LinearLayout.LayoutParams(0, Kido.px(22), 1f));
            TextView st = text(str(R.string.phase_wait), Kido.mono, 20, Kido.withAlpha(glowColor, 0.4f), 0);
            r.addView(st, new LinearLayout.LayoutParams(Kido.px(80), -2));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
            lp.bottomMargin = Kido.px(9);
            ladder.addView(r, lp);
            slots.add(slot);
            states.add(st);
        }
        body.addView(ladder, new LinearLayout.LayoutParams(Kido.px(520), -2));
        col.addView(body);
        col.addView(glowRule(glowColor));

        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(Kido.px(1520), -2, Gravity.CENTER);
        launch.addView(col, lp);
        unclip(stamp);
        launch.setVisibility(View.VISIBLE);
        launch.setAlpha(0f);
        launch.animate().alpha(1f).setDuration(150).start();
        beeps.launch();
        log(str(R.string.log_launch, app.ch, app.displayName().toUpperCase(Locale.ROOT)));

        for (int i = 0; i < phases.length; i++) {
            final int k = i;
            handler.postDelayed(() -> {
                ((GradientDrawable) slots.get(k).getBackground()).setColor(Kido.GREEN);
                states.get(k).setText("  OK");
                states.get(k).setTextColor(Kido.GREEN);
            }, 90L + i * 70L);
        }
        handler.postDelayed(() -> openApp(app), 90L + phases.length * 70L + 120L);
    }

    private void openInput(String inputId, String label) {
        flashToast("切替", str(R.string.switching_to, label) + " ...");
        Uri uri = TvContract.buildChannelUriForPassthroughInput(inputId);
        open(new Intent(Intent.ACTION_VIEW).setDataAndType(uri, "vnd.android.cursor.item/channel"));
    }

    private void openSystem(String action, String kanji, String message) {
        flashToast(kanji, message + " ...");
        open(new Intent(action));
    }

    private void flashToast(String kanji, String message) {
        toast.setText(kanji + "   " + message);
    }
		
	private void openApp(App app) {
		Intent intent = new Intent(app.launch).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
		try {
			startActivity(intent);
			prefs.edit().putLong("last_opened:" + app.pkg,
				System.currentTimeMillis()).apply();

			if ("recent".equals(prefs.getString("main_order", "manual"))
					&& shownPins().contains(app.pkg)) {
				mainOrderChanged = true;
			}
		} catch (ActivityNotFoundException e) {
			launch.setVisibility(View.GONE);
			Toast.makeText(this, R.string.cant_open, Toast.LENGTH_SHORT).show();
		}
	}

    private void open(Intent i) {
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            startActivity(i);
        } catch (ActivityNotFoundException e) {
            launch.setVisibility(View.GONE);
            Toast.makeText(this, R.string.cant_open, Toast.LENGTH_SHORT).show();
        }
    }

    // ---------------------------------------------------------------- lifecycle and keys

    private final Runnable goIdle = () -> {
        idle = true;
        setStatus("待機", str(R.string.standby), str(R.string.standby_detail), str(R.string.idle), Kido.AMBER);
        log(str(R.string.standby_detail));
    };

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        handler.removeCallbacks(goIdle);
        handler.postDelayed(goIdle, IDLE_MS);
        boolean down = event.getAction() == KeyEvent.ACTION_DOWN, up = event.getAction() == KeyEvent.ACTION_UP;
        if (down) {
            lastKeyAt = SystemClock.uptimeMillis();
            if (event.getKeyCode() == KeyEvent.KEYCODE_DPAD_RIGHT && event.getRepeatCount() == 0) {
                rightPressOrigin = getCurrentFocus();
            }
        }
        if (musicActive) {
            int key = event.getKeyCode();
            View current = getCurrentFocus();
            if (key == KeyEvent.KEYCODE_DPAD_UP && current != null
                    && musicView != null && musicView.isTopRowFocused(current)) {
                if (down && event.getRepeatCount() == 0) closeMusicView();
                return true;
            }
            if (key == KeyEvent.KEYCODE_BACK) {
                if (up) closeMusicView();
                return true;
            }
            if (isArrow(key)) {
                if (up) {
                    holding = false;
                } else if (down && event.getRepeatCount() > 0) {
                    holding = true;
                    long now = SystemClock.uptimeMillis();
                    if (now - lastMoveAt < MUSIC_HOLD_STEP_MS) return true;
                    lastMoveAt = now;
                } else if (down) {
                    holding = false;
                    lastMoveAt = SystemClock.uptimeMillis();
                }
            }
            return super.dispatchKeyEvent(event);
        }
        View current = getCurrentFocus();
        int direction = focusDirection(event.getKeyCode());
        if (down && event.getRepeatCount() == 0 && calendarView != null
                && roomForView(current) == 4
                && calendarView.isMonthPanelFocused()
                && (event.getKeyCode() == KeyEvent.KEYCODE_DPAD_UP
                || event.getKeyCode() == KeyEvent.KEYCODE_DPAD_DOWN)) {
            if (event.getKeyCode() == KeyEvent.KEYCODE_DPAD_UP) calendarView.previousMonth();
            else calendarView.nextMonth();
            return true;
        }
        if (zone == 6 && metroView != null && current == metroView) {
            int key = event.getKeyCode();
            if (key == KeyEvent.KEYCODE_DPAD_LEFT || key == KeyEvent.KEYCODE_DPAD_RIGHT) {
                if (down && (event.getRepeatCount() == 0 || SystemClock.uptimeMillis() - lastMoveAt >= HOLD_STEP_MS)) {
                    lastMoveAt = SystemClock.uptimeMillis();
                    if (key == KeyEvent.KEYCODE_DPAD_LEFT) metroView.movePrevious();
                    else metroView.moveNext();
                    updateMetroStatus();
                }
                return true;
            }
            if (key == KeyEvent.KEYCODE_DPAD_UP || key == KeyEvent.KEYCODE_DPAD_DOWN) {
                if (down && event.getRepeatCount() == 0) {
                    metroView.switchLine(key == KeyEvent.KEYCODE_DPAD_DOWN);
                    updateMetroStatus();
                    beeps.tick();
                }
                return true;
            }
            if (key == KeyEvent.KEYCODE_CHANNEL_UP) {
                if (down && event.getRepeatCount() == 0) metroView.zoomIn();
                return true;
            }
            if (key == KeyEvent.KEYCODE_CHANNEL_DOWN) {
                if (down && event.getRepeatCount() == 0) metroView.zoomOut();
                return true;
            }
            if (key == KeyEvent.KEYCODE_DPAD_CENTER || key == KeyEvent.KEYCODE_ENTER) {
                if (down && event.getRepeatCount() == 0) {
                    metroOkLongPressHandled = false;
                } else if (down && event.getRepeatCount() > 0 && !metroOkLongPressHandled) {
                    metroOkLongPressHandled = true;
                    metroView.toggleRouteFocusMode();
                    beeps.tick();
                } else if (up) {
                    if (!metroOkLongPressHandled && !metroView.isRouteFocusMode()) {
                        metroView.toggleDetails();
                        beeps.tick();
                    }
                    metroOkLongPressHandled = false;
                }
                return true;
            }
            if (isArrow(key)) return true;
        }
        if (zone == 5 && timelineView != null && current == timelineView) {
            int key = event.getKeyCode();
            if (key == KeyEvent.KEYCODE_DPAD_LEFT || key == KeyEvent.KEYCODE_DPAD_RIGHT) {
                long now = SystemClock.uptimeMillis();
                if (down && (event.getRepeatCount() == 0 || now - lastMoveAt >= HOLD_STEP_MS)) {
                    lastMoveAt = now;
                    if (key == KeyEvent.KEYCODE_DPAD_LEFT) timelineView.previousEvent();
                    else timelineView.nextEvent();
                    updateTimelineStatus();
                }
                return true;
            }
            if (key == KeyEvent.KEYCODE_DPAD_DOWN) return true;
            if (key == KeyEvent.KEYCODE_DPAD_CENTER || key == KeyEvent.KEYCODE_ENTER) {
                if (down && event.getRepeatCount() == 0) {
                    timelineView.resetToToday();
                    updateTimelineStatus();
                    beeps.tick();
                }
                return true;
            }
            if (isArrow(key)) return true;
        }

        if (zone == 7 && radioView != null) {
            int key = event.getKeyCode();

        }
        if (zone == 4 && calendarView != null && calendarView.hasSectionFocus()) {
            int key = event.getKeyCode();
            int section = calendarView.getFocusedSection();
            if (section == 0 && (key == KeyEvent.KEYCODE_DPAD_UP || key == KeyEvent.KEYCODE_DPAD_DOWN)) {
                if (down && event.getRepeatCount() == 0) {
                    if (key == KeyEvent.KEYCODE_DPAD_DOWN && !calendarView.isWeekdayPanelFocused()) {
                        calendarView.focusWeekdayPanel();
                    } else if (key == KeyEvent.KEYCODE_DPAD_UP && calendarView.isWeekdayPanelFocused()) {
                        calendarView.focusDatePanel();
                    }
                }
                return true;
            }
            if (section == 1 && (key == KeyEvent.KEYCODE_DPAD_UP || key == KeyEvent.KEYCODE_DPAD_DOWN)) {
                if (down && event.getRepeatCount() == 0) {
                    if (key == KeyEvent.KEYCODE_DPAD_UP) calendarView.previousMonth();
                    else calendarView.nextMonth();
                }
                return true;
            }
            if (key == KeyEvent.KEYCODE_DPAD_CENTER || key == KeyEvent.KEYCODE_ENTER) {
                if (down && event.getRepeatCount() == 0) {
                    if (section == 0 && !calendarView.isWeekdayPanelFocused()
							&& calendarView.nextEvent()) {
						beeps.tick();
					} else if (section == 0 && calendarView.isWeekdayPanelFocused()) {
						calendarView.nextDayInfo();
						beeps.tick();
					} else if (section == 1) {
                        calendarView.resetMonth();
                        updateCalendarPlate(calendarView.getDisplayedMonth());
                        beeps.tick();
                    }
                }
                return true;
            }
            if (isArrow(key)) return true;
        }
        if (menu != null && event.getKeyCode() == KeyEvent.KEYCODE_BACK) {
            if (up) closeMenu();
            return true;
        }
        if (moving != null && menu == null) {
            int k = event.getKeyCode();
            if (isArrow(k)) {
                long now = SystemClock.uptimeMillis();
                if (down && (event.getRepeatCount() == 0 || now - lastMoveAt >= HOLD_STEP_MS * 2)) {
                    lastMoveAt = now;
                    if (swapAt >= 0) swapStep(k);
                    else moveStep(k);
                }
                return true;
            }
            if (k == KeyEvent.KEYCODE_DPAD_CENTER || k == KeyEvent.KEYCODE_ENTER || k == KeyEvent.KEYCODE_BACK) {
                if (up) finishMove(k != KeyEvent.KEYCODE_BACK);
                return true;
            }
        }
        if (idle && down) {
            idle = false;
            if (lastFocused != null && getCurrentFocus() != npPanel) focused(lastFocused);
        }
        if (alert.getVisibility() == View.VISIBLE) {
            int k = event.getKeyCode();
            boolean ok = k == KeyEvent.KEYCODE_DPAD_CENTER || k == KeyEvent.KEYCODE_ENTER;
            if (ok || k == KeyEvent.KEYCODE_BACK) {
                if (up) {
                    String id = alertInput;
                    hideAlert.run();
                    if (ok) openInput(id, inputLabels.get(id));
                }
                return true;
            }
        }
        if (launch.getVisibility() == View.VISIBLE) return true;    // ignore keys during the launch sequence
        View cur = getCurrentFocus();
        if (cur == npPanel && npKey(event)) return true;
        if (isArrow(event.getKeyCode())) {
            if (up) {
                holding = false;
                handler.removeCallbacks(settle);
                settle.run();
            } else if (down && event.getRepeatCount() > 0) {
                holding = true;
                if (!holdStepAllowed(event.getKeyCode())) return true;
                lastMoveAt = SystemClock.uptimeMillis();
            } else if (down) {
                holding = false;
                lastMoveAt = SystemClock.uptimeMillis();
            }
        }
        return super.dispatchKeyEvent(event);
    }

    private static boolean isArrow(int key) {
        return key == KeyEvent.KEYCODE_DPAD_LEFT || key == KeyEvent.KEYCODE_DPAD_RIGHT
                || key == KeyEvent.KEYCODE_DPAD_UP || key == KeyEvent.KEYCODE_DPAD_DOWN;
    }

    /**
     * Held arrows step about eight times a second, and stop briefly at the edge of a section so the pan
     * can catch up before carrying on into the next one. A fresh press is never held back.
     */
    private boolean holdStepAllowed(int key) {
        long now = SystemClock.uptimeMillis();
        if (now - lastMoveAt < HOLD_STEP_MS) return false;
        View cur = getCurrentFocus();
        if (cur == null || !(cur.getTag() instanceof Item)) return true;
        int dir = key == KeyEvent.KEYCODE_DPAD_LEFT ? View.FOCUS_LEFT : key == KeyEvent.KEYCODE_DPAD_RIGHT ? View.FOCUS_RIGHT
                : key == KeyEvent.KEYCODE_DPAD_UP ? View.FOCUS_UP : View.FOCUS_DOWN;
        View next = cur.focusSearch(dir);
        boolean crossing = next != null && next.getTag() instanceof Item && ((Item) next.getTag()).zone != ((Item) cur.getTag()).zone;
        if (crossing && now - Math.max(landedAt, lastMoveAt) < EDGE_PAUSE_MS) return false;
        return true;
    }

    @Override
    public void onBackPressed() {
        if (musicActive) {
            closeMusicView();
            return;
        }
        if (zone == 0) return;
        Room currentRoom = roomById(zone);
        Room mainRoom = roomById(0);
        if (currentRoom != null && adjacentRoom(currentRoom, View.FOCUS_LEFT) == mainRoom
                || currentRoom != null && adjacentRoom(currentRoom, View.FOCUS_RIGHT) == mainRoom
                || currentRoom != null && adjacentRoom(currentRoom, View.FOCUS_UP) == mainRoom
                || currentRoom != null && adjacentRoom(currentRoom, View.FOCUS_DOWN) == mainRoom) {
            historyBackTarget = 0;
            navigateToRoom(0);
            return;
        }
        if (roomHistory.isEmpty()) return;
        int target = roomHistory.removeLast();
        historyBackTarget = target;
        navigateToRoom(target);
    }

    private void openMusicView() {
        musicReturn = getCurrentFocus();
        musicStatusReturn = lastFocused;
        if (musicReady) {
            activateMusicRoom();
            return;
        }
        musicOpenPending = true;
        musicPreparationRequested = true;
        String permission = Build.VERSION.SDK_INT >= 33
                ? Manifest.permission.READ_MEDIA_AUDIO : Manifest.permission.READ_EXTERNAL_STORAGE;
        if (checkSelfPermission(permission) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{permission}, REQUEST_MUSIC_PERMISSION);
            return;
        }
        loadMusicLibrary();
    }

    /** Ask Android's media scanner to index audio files newly added to Downloads. */
    private void scanDownloadsForAudio() {
        File downloads = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS);
        File[] files = downloads.listFiles();
        if (files == null || files.length == 0) return;

        List<String> paths = new ArrayList<>();
        for (File file : files) {
            if (!file.isFile()) continue;
            String name = file.getName().toLowerCase(Locale.ROOT);
            if (name.endsWith(".mp3") || name.endsWith(".flac") || name.endsWith(".m4a")
                    || name.endsWith(".aac") || name.endsWith(".ogg") || name.endsWith(".opus")
                    || name.endsWith(".wav") || name.endsWith(".wma") || name.endsWith(".amr")) {
                paths.add(file.getAbsolutePath());
            }
        }
        if (paths.isEmpty()) return;

        CountDownLatch scanned = new CountDownLatch(paths.size());
        MediaScannerConnection.scanFile(this, paths.toArray(new String[0]), null,
                (path, uri) -> scanned.countDown());
        try {
            scanned.await(10, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    /** Start once in the background; Main and System remain responsive during indexing. */
    private void startMusicLibraryScan() {
        if (musicLoading || musicTracks != null) return;
        String permission = Build.VERSION.SDK_INT >= 33
                ? Manifest.permission.READ_MEDIA_AUDIO : Manifest.permission.READ_EXTERNAL_STORAGE;
        if (checkSelfPermission(permission) != PackageManager.PERMISSION_GRANTED) return;

        musicLoading = true;
        new Thread(() -> {
            scanDownloadsForAudio();
            List<MusicLibrary.Track> tracks = MusicLibrary.load(this);
            runOnUiThread(() -> {
                musicLoading = false;
                if (isFinishing() || root == null) return;
                musicTracks = tracks != null ? tracks : new ArrayList<>();
                if (musicPreparationRequested) createMusicView();
            });
        }, "Kido-MusicScan").start();
    }

    private void loadMusicLibrary() {
        if (musicReady) {
            activateMusicRoom();
            return;
        }
        if (musicTracks != null) {
            createMusicView();
            return;
        }
        startMusicLibraryScan();
    }

    private void createMusicView() {
        if (!musicPreparationRequested || musicPreparing || musicView != null || musicTracks == null) {
            return;
        }
        List<MusicLibrary.Track> tracks = musicTracks;
        log(tracks.isEmpty() ? "NO LOCAL TRACKS FOUND"
                : tracks.size() + " LOCAL TRACKS FOUND");
        musicView = new MusicView(this, tracks.size(), track -> {
            if (musicPlayer == null) musicPlayer = new MusicPlayer(this,
                    completedUri -> playNextMusicTrack(tracks, completedUri));
            if (!musicPlayer.toggle(track.uri, track.title, track.artist, track.duration)) {
                Toast.makeText(this, "Unable to play: " + track.title, Toast.LENGTH_SHORT).show();
            }
        }, this::updateMusicFocus, this::focused);
        FrameLayout.LayoutParams room = new FrameLayout.LayoutParams(
                Kido.px(1920), Kido.px(1080));
        room.leftMargin = Kido.px(ZONES[3][0]);
        room.topMargin = Kido.px(ZONES[3][1]);
        board.addView(musicView, room);
        musicPreparing = true;
        musicBuildIndex = 0;
        int generation = ++musicBuildGeneration;
        buildMusicViewBatch(generation);
    }

    private void buildMusicViewBatch(int generation) {
        if (generation != musicBuildGeneration) return;
        if (musicView == null || musicTracks == null || isFinishing()) {
            musicPreparing = false;
            return;
        }
        int end = Math.min(musicBuildIndex + MUSIC_BUILD_BATCH_SIZE, musicTracks.size());
        musicView.addTrackBatch(musicTracks, musicBuildIndex, end);
        musicBuildIndex = end;
        if (musicBuildIndex < musicTracks.size()) {
            musicView.postOnAnimation(() -> buildMusicViewBatch(generation));
            return;
        }
        musicView.finishTrackBuild();
        musicPreparing = false;
        musicReady = true;
        musicView.setVisibility(View.VISIBLE);
        if (musicOpenPending) activateMusicRoom();
    }

    private void activateMusicRoom() {
        if (musicView == null || !musicReady || musicActive) {
            return;
        }
        musicOpenPending = false;
        musicActive = true;
        showAudioTab(true);
        showMusicFooterOnly();
        launch.setVisibility(View.GONE);
        if (alert != null) alert.setVisibility(View.GONE);
        board.animate().cancel();
        // Request focus first; the shared focused() callback starts the room pan.
        musicView.requestEntryFocus(musicPlayer != null ? musicPlayer.currentUri() : null);
    }

    private void showMusicFooterOnly() {
        previousFooterZone = footerZone.getText().toString();
        footerZone.setText("SEC-05 // AUDIO ARCHIVE");
        musicHudVisibility = new int[hud.getChildCount()];
        for (int i = 0; i < hud.getChildCount(); i++) {
            musicHudVisibility[i] = hud.getChildAt(i).getVisibility();
        }
        hud.setVisibility(View.VISIBLE);
    }

    private void playNextMusicTrack(List<MusicLibrary.Track> tracks, Uri completedUri) {
        for (int i = 0; i < tracks.size(); i++) {
            if (!tracks.get(i).uri.equals(completedUri)) continue;
            int nextIndex = i + 1;
            if (nextIndex >= tracks.size()) return;

            MusicLibrary.Track next = tracks.get(nextIndex);
            if (!musicPlayer.play(next.uri, next.title, next.artist, next.duration)) {
                Toast.makeText(this, "Unable to play: " + next.title, Toast.LENGTH_SHORT).show();
            }
            return;
        }
    }

    private void updateMusicFocus(MusicLibrary.Track track) {
        log(str(R.string.log_focus, track.title.toUpperCase(Locale.ROOT)));
        long seconds = Math.max(0, track.duration / 1000);
        String duration = String.format(Locale.ROOT, "%02d:%02d", seconds / 60, seconds % 60);
        String artist = track.artist == null || track.artist.trim().isEmpty()
                || track.artist.equals("<unknown>") ? "UNKNOWN ARTIST"
                : track.artist.toUpperCase(Locale.ROOT);
        String format = MusicView.fullFormat(track.format);
        String kanji = MusicView.formatKanji(track.format);
        setStatus(kanji, format, artist + " // " + duration,
                "NOW SELECTED", MusicView.colorForDuration(track.duration));
    }
    private void restoreMusicHud() {
        renderTicker();
        if (musicHudVisibility != null && hud != null) {
            for (int i = 0; i < Math.min(musicHudVisibility.length, hud.getChildCount()); i++) {
                hud.getChildAt(i).setVisibility(musicHudVisibility[i]);
            }
            musicHudVisibility = null;
        }
        if (previousFooterZone != null && footerZone != null) {
            footerZone.setText(previousFooterZone);
            previousFooterZone = null;
        }
        // The media session may have changed while Audio was open; never restore stale HUD visibility.
        showNowPlaying();
    }

    private void closeMusicView() {
        if (!musicActive || musicView == null) return;
        View target = musicReturn != null ? musicReturn
                : sysViews.isEmpty() ? null : sysViews.get(0);
        // Restore focus first; the shared focused() callback starts the pan to System.
        if (target != null) target.requestFocus();
        musicActive = false;
        restoreMusicHud();
        showAudioTab(false);
        musicStatusReturn = null;
        musicReturn = null;
        hud.setVisibility(View.VISIBLE);
        if (rebuildPending) {
            String focusPkg = rebuildFocusPkg;
            rebuildPending = false;
            rebuildFocusPkg = null;
            build();
            View focusTarget = null;
            if (focusPkg != null) {
                for (View v : favViews) {
                    Item item = (Item) v.getTag();
                    if (item.app != null && item.app.pkg.equals(focusPkg)) focusTarget = v;
                }
                for (HexView h : hexViews) {
                    Item item = (Item) h.getTag();
                    if (item.app != null && item.app.pkg.equals(focusPkg)) focusTarget = h;
                }
            }
            if (focusTarget == null && !favViews.isEmpty()) focusTarget = favViews.get(0);
            if (focusTarget != null) focusTarget.requestFocus();
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode != REQUEST_MUSIC_PERMISSION) return;
        if (grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
            loadMusicLibrary();
        } else {
            musicOpenPending = false;
            musicPreparationRequested = false;
            Toast.makeText(this, "Audio permission is needed to browse local music.", Toast.LENGTH_LONG).show();
            if (musicReturn != null) musicReturn.requestFocus();
            musicReturn = null;
        }
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        // Pressing Home while already home: back to the first panel.
        if (!favViews.isEmpty()) favViews.get(0).requestFocus();
    }

    @Override
    protected void onResume() {
        super.onResume();
        resumed = true;

        boolean themeChanged = false;

        if (prefs.getBoolean("auto_theme", false)) {
	        int themeIndex = Kido.getAutoThemeIndex();

	        if (themeIndex != Kido.theme) {
		        Kido.loadTheme(this);
		        build();
		        themeChanged = true;
	        }
        }
        
        handler.removeCallbacksAndMessages(null);
        handler.postDelayed(goIdle, IDLE_MS);
        handler.post(dataTick);
        launch.setVisibility(View.GONE);
        hideAlert.run();
        if (prefs.getBoolean("nowplaying", false)) nowPlaying.start();
		if (musicActive) {
            appsChanged = false;
            mainOrderChanged = false;
            // Keep the Music room active until the user exits it.
        } else if (appsChanged || mainOrderChanged) {
			appsChanged = false;
			mainOrderChanged = false;
			Item last = lastFocused != null ? (Item) lastFocused.getTag() : null;
			rebuild(last != null && last.app != null ? last.app.pkg : null);
		} else if (themeChanged) {
	        if (musicView == null && !favViews.isEmpty()) favViews.get(0).requestFocus();
        } else if (lastFocused != null) {
            lastFocused.requestFocus();
        }
    }

    @Override
    protected void onPause() {
        resumed = false;
        handler.removeCallbacks(goIdle);
        handler.removeCallbacks(dataTick);
        handler.removeCallbacks(meterTick);
        nowPlaying.stop();
        super.onPause();
    }

    // ---------------------------------------------------------------- pinned apps and options

    /** The apps pinned to the main panels. First run starts from Kido.FAVORITES, topped up to five. */
    private List<String> pins(List<App> apps) {
        String saved = prefs.getString("pins", null);
        if (saved != null) return saved.isEmpty() ? new ArrayList<>() : new ArrayList<>(Arrays.asList(saved.split(",")));
        List<String> out = new ArrayList<>();
        for (String pkg : Kido.FAVORITES) {
            for (App a : apps) if (a.pkg.equals(pkg)) out.add(pkg);
        }
        for (App a : apps) if (out.size() < 5 && !out.contains(a.pkg)) out.add(a.pkg);
        savePins(out);
        return out;
    }

    private List<String> savedOrder() {
        String saved = prefs.getString("order", "");
        return saved.isEmpty() ? new ArrayList<>() : new ArrayList<>(Arrays.asList(saved.split(",")));
    }

    private void saveOrder() {
        List<String> out = new ArrayList<>();
        for (HexView h : hexViews) out.add(((Item) h.getTag()).app.pkg);
        prefs.edit().putString("order", TextUtils.join(",", out)).apply();
    }

    private void savePins(List<String> pins) {
        prefs.edit().putString("pins", TextUtils.join(",", pins)).apply();
    }

    private List<String> shownPins() {
        List<String> out = new ArrayList<>();
        for (View v : favViews) out.add(((Item) v.getTag()).app.pkg);
        return out;
    }

    private final List<TextView> hints = new ArrayList<>();

    private TextView hint() {
        TextView t = text(str(R.string.hold_ok_options), Kido.mono, 20, Kido.DIM, 0.08f);
        hints.add(t);
        t.setSingleLine(true);
        t.setGravity(Gravity.CENTER_HORIZONTAL);
        return t;
    }

    /** Hold OK on an app: move it, pin or unpin it, or open its system info page. Back closes. */
    private void openMenu(View origin, App app, boolean pinned) {
        List<String> pins = shownPins();
        int at = pins.indexOf(app.pkg);
        List<String[]> rows = new ArrayList<>();
        if (nowPlaying.active() && app.pkg.equals(nowPlaying.packageName())) {
            rows.add(new String[]{"再生", str(nowPlaying.playing() ? R.string.menu_pause : R.string.menu_play), "playpause"});
        }
        rows.add(new String[]{"隠蔽", str(R.string.menu_hide), "hide"});
        rows.add(new String[]{"改名", str(R.string.menu_rename), "rename"});
        if (pinned ? pins.size() > 1 : hexViews.size() > 1) rows.add(new String[]{"移動", str(R.string.menu_move), "move"});
        if (pinned) {
            rows.add(new String[]{"解除", str(R.string.menu_unpin), "unpin"});
        } else if (pins.size() < 5) {
            rows.add(new String[]{"固定", str(R.string.menu_pin), "pin"});
        } else {
            App last = ((Item) favViews.get(favViews.size() - 1).getTag()).app;
            rows.add(new String[]{"固定", str(R.string.menu_pin_replaces, last.look.name.toUpperCase(Locale.ROOT)), "pin"});
        }
        rows.add(new String[]{"情報", str(R.string.menu_info), "info"});
        showMenu(origin, "CH." + app.ch + " // " + app.displayName().toUpperCase(Locale.ROOT), rows,
                action -> menuAction(action, app, at));
        log(str(R.string.log_options, app.ch, app.displayName().toUpperCase(Locale.ROOT)));
    }

    /** Hold OK on Settings: sound on or off, and the color theme. */
    private void settingsMenu(View origin) {
        List<String[]> rows = new ArrayList<>();
        rows.add(new String[]{"音響", str(beeps.isOn() ? R.string.menu_sound_on : R.string.menu_sound_off), "sound"});
        rows.add(new String[]{"入力", str(inputKeyOn() ? R.string.menu_input_on : R.string.menu_input_off), "inputkey"});
        rows.add(new String[]{"帰還", str(homeInterceptOn()
                ? (inputServiceEnabled() ? R.string.menu_home_intercept_on : R.string.menu_home_intercept_needs_service)
                : R.string.menu_home_intercept_off), "homeintercept"});
        rows.add(new String[]{"音楽", str(prefs.getBoolean("nowplaying", false) ? R.string.menu_np_on : R.string.menu_np_off), "nowplaying"});
        rows.add(new String[]{"標記", str(prefs.getBoolean("logos", true) ? R.string.menu_logos_on : R.string.menu_logos_off), "logos"});

		rows.add(new String[]{"整列",
			str("recent".equals(prefs.getString("main_order", "manual"))
				? R.string.menu_main_order_recent
				: R.string.menu_main_order_manual),
			"mainorder"});
	
        boolean autoTheme = prefs.getBoolean("auto_theme", false);
        rows.add(new String[]{"自動", str(prefs.getBoolean("auto_theme", false) ? R.string.menu_auto_on : R.string.menu_auto_off), "autotheme"});
        
        String[] themes = getResources().getStringArray(R.array.theme_names);
        for (int i = 0; i < Kido.THEME_KANJI.length; i++) {
            if (!autoTheme) {
                rows.add(new String[]{Kido.THEME_KANJI[i], str(R.string.menu_theme, themes[i]) + (i == Kido.theme ? "  ◀" : ""), "theme" + i});
            }
            
        }

        if (!userHiddenApps().isEmpty()) {
	        rows.add(new String[]{"復帰", str(R.string.menu_restore), "restore"});
        }

        showMenu(origin, "KIDŌ v" + versionName() + " // GLIDIAN.DEV", rows, action -> {
            if (action.equals("sound")) {
                closeMenu();
                toggleSound();
                return;
            }
            if (action.equals("inputkey")) {
                closeMenu();
                toggleInputKey();
                return;
            }
            if (action.equals("homeintercept")) {
                closeMenu();
                toggleHomeIntercept();
                return;
            }
            if (action.equals("nowplaying")) {
                closeMenu();
                toggleNowPlaying();
                return;
            }
            if (action.equals("logos")) {
                // Logos on the main panels, or the original text-only panels. The panels rebuild either way.
                boolean on = !prefs.getBoolean("logos", true);
                prefs.edit().putBoolean("logos", on).apply();
                log(str(on ? R.string.log_logos_on : R.string.log_logos_off));
                closeMenu();
                build();
                if (!sysViews.isEmpty()) sysViews.get(sysViews.size() - 1).requestFocus();
                return;
            }
            if (action.equals("restore")) {
            	prefs.edit().remove("hidden_apps").apply();
            	log("RESTORED ALL HIDDEN APPS");
            	closeMenu();
            	build();
            	if (!sysViews.isEmpty()) sysViews.get(sysViews.size() - 1).requestFocus();
            	return;
            }	
			if (action.equals("mainorder")) {
				String next = "recent".equals(prefs.getString("main_order", "manual"))
					? "manual" : "recent";
				prefs.edit().putString("main_order", next).apply();
				closeMenu();
				build();
				if (!sysViews.isEmpty()) sysViews.get(sysViews.size() - 1).requestFocus();
				return;
			}
            if (action.equals("autotheme")) {
            	boolean on = !prefs.getBoolean("auto_theme", false);
            	int themeIndex = on ? Kido.getAutoThemeIndex() : Kido.theme;

            	prefs.edit()
            		.putBoolean("auto_theme", on)
            		.putInt("theme", themeIndex)
            		.apply();

            	if (on) Kido.applyTheme(themeIndex);

            	closeMenu();
            	build();
            	if (!sysViews.isEmpty()) sysViews.get(sysViews.size() - 1).requestFocus();
            	return;
            }

            int t = Integer.parseInt(action.substring(5));
            prefs.edit().putBoolean("auto_theme", false).putInt("theme", t).apply();
            Kido.applyTheme(t);
            log(str(R.string.log_theme, themes[t]));
            build();
            if (!sysViews.isEmpty()) sysViews.get(sysViews.size() - 1).requestFocus();
        });
    }

    /** A small menu over the screen. Each row is {kanji, label, action}; focus stays inside until Back. */
    private void showMenu(View origin, String subtitle, List<String[]> rows, Consumer<String> pick) {
        menuOrigin = origin;
        menu = new FrameLayout(this);
        menu.setBackgroundColor(0xD9000000);
        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setBackground(box(0xFF050403, Kido.AMBER, 2));
        panel.setPadding(Kido.px(34), Kido.px(26), Kido.px(34), Kido.px(30));
        LinearLayout head = row();
        head.setGravity(Gravity.BOTTOM);
        head.addView(text("操作", Kido.mincho, 58, Kido.AMBER, 0));
        head.addView(gap(16));
        head.addView(text(str(R.string.options), Kido.condBold, 34, Kido.INK, 0.16f));
        panel.addView(head);
        TextView sub = text(subtitle, Kido.mono, 24, Kido.DIM, 0.06f);
        sub.setPadding(0, Kido.px(6), 0, Kido.px(18));
        panel.addView(sub);
        List<View> options = new ArrayList<>();
        for (String[] r : rows) {
            LinearLayout o = row();
            o.setGravity(Gravity.CENTER_VERTICAL);
            o.setFocusable(true);
            o.setClickable(true);
            o.setPadding(Kido.px(20), 0, Kido.px(20), 0);
            GradientDrawable bg = box(Kido.PANEL, Kido.LINE, 2);
            o.setBackground(bg);
            TextView k = text(r[0], Kido.mincho, 32, Kido.AMBER, 0);
            TextView en = text(r[1], Kido.condBold, 30, Kido.CREAM, 0.12f);
            o.addView(k);
            o.addView(gap(18));
            o.addView(en);
            o.setOnFocusChangeListener((v, has) -> {
                bg.setColor(has ? Kido.ORANGE : Kido.PANEL);
                bg.setStroke(Kido.px(2), has ? Kido.FOCUS_RIM : Kido.LINE);
                k.setTextColor(has ? Kido.DARK_TEXT : Kido.AMBER);
                en.setTextColor(has ? Kido.DARK_TEXT : Kido.CREAM);
                if (has && SystemClock.uptimeMillis() - lastKeyAt < 400) beeps.tick();
            });
            o.setOnClickListener(v -> pick.accept(r[2]));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, Kido.px(70));
            lp.topMargin = Kido.px(12);
            panel.addView(o, lp);
            o.setId(View.generateViewId());
            options.add(o);
        }
        // Keep focus inside the menu.
        for (int i = 0; i < options.size(); i++) {
            View o = options.get(i);
            o.setNextFocusLeftId(o.getId());
            o.setNextFocusRightId(o.getId());
            o.setNextFocusUpId(options.get(Math.max(0, i - 1)).getId());
            o.setNextFocusDownId(options.get(Math.min(options.size() - 1, i + 1)).getId());
        }
        menu.addView(panel, new FrameLayout.LayoutParams(Kido.px(720), -2, Gravity.CENTER));
        root.addView(menu, root.indexOfChild(scan), match());
        menu.bringToFront();
        menu.setAlpha(0f);
        menu.animate().alpha(1f).setDuration(150).start();
        options.get(0).requestFocus();
    }

    private void closeMenu() {
        if (menu == null) return;
        root.removeView(menu);
        menu = null;
        if (menuOrigin != null) menuOrigin.requestFocus();
    }

    private void menuAction(String action, App app, int at) {
        List<String> pins = shownPins();
        switch (action) {
            case "rename":
                closeMenu();
                renameApp(app);
                return;
            case "move":
                closeMenu();
                startMove(app);
                return;
            case "playpause":
                closeMenu();
                nowPlaying.playPause();
                return;
            case "left":
                Collections.swap(pins, at, at - 1);
                break;
            case "right":
                Collections.swap(pins, at, at + 1);
                break;
            case "unpin":
                pins.remove(app.pkg);
                break;
            case "pin":
                if (pins.size() >= 5) pins.remove(pins.size() - 1);
                pins.add(app.pkg);
                break;
            case "hide": {
            	Item item = (Item) menuOrigin.getTag();
            	int index = item.zone == 1
            			? hexViews.indexOf(menuOrigin)
            			: favViews.indexOf(menuOrigin);
            	int currentZone = item.zone;

            	closeMenu();
            	setAppHidden(app.pkg, true);
            	log("HIDDEN // " + app.look.name.toUpperCase(Locale.ROOT));
            	rebuildAt(currentZone, Math.max(0, index));
            	return;
            }
            default:
                closeMenu();
                open(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + app.pkg)));
                return;
        }
        savePins(pins);
        log(str(action.equals("unpin") ? R.string.log_unpinned : action.equals("pin") ? R.string.log_pinned : R.string.log_moved,
                app.look.name.toUpperCase(Locale.ROOT)));
        rebuild(app.pkg);
    }

    /** Edits an app's Apps-view label; the package name and Android launcher label remain unchanged. */
    private void renameApp(App app) {
        EditText input = new EditText(this);
        input.setSingleLine(true);
        input.setTextSize(24);
        input.setTextColor(Kido.CREAM);
        input.setHintTextColor(Kido.DIM);        input.setHint(str(R.string.rename_hint));
        input.setPadding(Kido.px(18), Kido.px(14), Kido.px(18), Kido.px(14));        input.setSelectAllOnFocus(true);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        input.setImeOptions(EditorInfo.IME_ACTION_DONE | EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        input.setText(app.displayName());
        input.setSelection(input.length());

        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle(R.string.rename_app)
                .setView(input)
                .setPositiveButton(R.string.save, (d, which) -> {
                    String name = input.getText().toString().trim();
                    app.customName = name.isEmpty() ? null : name;
                    SharedPreferences.Editor edit = prefs.edit();
                    String key = "app_name:" + app.pkg;
                    if (app.customName == null) edit.remove(key);
                    else edit.putString(key, app.customName);
                    edit.apply();

                    for (HexView hex : hexViews) {
                        Item item = (Item) hex.getTag();
                        if (item.app != null && item.app.pkg.equals(app.pkg)) {
                            hex.setDisplayName(app.displayName());
                        }
                    }
                    for (TextView line : linkRows) {
                        App linked = (App) line.getTag();
                        if (linked != null) {
                            boolean focused = getCurrentFocus() != null && getCurrentFocus().getTag() instanceof Item
                                    && ((Item) getCurrentFocus().getTag()).app == linked;
                            line.setText((focused ? "▶ " : "  ") + "CH." + linked.ch + " "
                                    + linked.displayName().toUpperCase(Locale.ROOT));
                        }
                    }
                    View current = getCurrentFocus();
                    if (current != null && current.getTag() instanceof Item) {
                        Item item = (Item) current.getTag();
                        if (item.zone == 1 && item.app == app) showStatus(current);
                    }
                    log("RENAMED // " + app.displayName().toUpperCase(Locale.ROOT));
                })
                .setNegativeButton(R.string.cancel, null)
                .create();
        input.setOnEditorActionListener((v, actionId, event) -> {
            boolean enter = event != null && event.getKeyCode() == KeyEvent.KEYCODE_ENTER
                    && event.getAction() == KeyEvent.ACTION_UP;
            if (actionId == EditorInfo.IME_ACTION_DONE || enter) {
                dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
                return true;
            }
            return false;
        });
        dialog.setOnShowListener(d -> {
            input.requestFocus();
            if (dialog.getWindow() != null) {
                dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE);
            }
            input.post(() -> {
                InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
                if (imm != null) imm.showSoftInput(input, InputMethodManager.SHOW_IMPLICIT);
            });
        });
        dialog.show();
    }

    /** Rebuilds the whole screen (after pins or installed apps change) and puts focus back on an app if it can. */
    private void rebuild(String focusPkg) {
        if (musicActive) {
            rebuildPending = true;
            rebuildFocusPkg = focusPkg;
            return;
        }
        build();
        if (focusPkg == null) return;
        View target = null;
        for (View v : favViews) if (((Item) v.getTag()).app.pkg.equals(focusPkg)) target = v;
        for (HexView h : hexViews) if (((Item) h.getTag()).app.pkg.equals(focusPkg)) target = h;
        if (target == null) return;
        Item it = (Item) target.getTag();
        if (it.zone != zone) {
            // Stay on the section the app is in, without panning over from the main panels.
            zone = it.zone;
            board.animate().cancel();
            board.setTranslationX(-Kido.px(ZONES[zone][0]));
            board.setTranslationY(-Kido.px(ZONES[zone][1]));
            showTabs(zone);
            footerZone.setText("SEC-0" + (zone + 1) + " // " + str(ZONE_TABS[zone]));
        }
        if (it.zone == 1) scrollHive(it.row, false);
        target.requestFocus();
    }

    private void rebuildAt(int targetZone, int index) {
        if (musicActive) {
            rebuildPending = true;
            Item current = lastFocused != null ? (Item) lastFocused.getTag() : null;
            rebuildFocusPkg = current != null && current.app != null ? current.app.pkg : null;
            return;
        }
    	build();

    	View target = null;
    	List<? extends View> views = targetZone == 0 ? favViews
    			: targetZone == 1 ? hexViews : sysViews;

    	if (!views.isEmpty()) {
    		target = views.get(Math.min(index, views.size() - 1));
    	}

    	// If the section is empty, fall back to another available section.
    	if (target == null && !favViews.isEmpty()) target = favViews.get(0);
    	if (target == null && !hexViews.isEmpty()) target = hexViews.get(0);
    	if (target == null && !sysViews.isEmpty()) target = sysViews.get(sysViews.size() - 1);
    	if (target == null) return;

    	Item item = (Item) target.getTag();
    	zone = item.zone;

    	board.animate().cancel();
    	board.setTranslationX(-Kido.px(ZONES[zone][0]));
    	board.setTranslationY(-Kido.px(ZONES[zone][1]));
    	showTabs(zone);
    	footerZone.setText("SEC-0" + (zone + 1) + " // " + str(ZONE_TABS[zone]));

    	if (zone == 1) scrollHive(item.row, false);
    	target.requestFocus();
    }

    // ---------------------------------------------------------------- moving an app

    private View moving;            // the tile being moved with the arrows, or null
    private ValueAnimator movePulse;

    /** MOVER: the tile lights up red and the arrows carry it to a new place; OK drops it, Back cancels. */
    private void startMove(App app) {
        View v = null;
        for (View f : favViews) if (((Item) f.getTag()).app == app) v = f;
        for (HexView h : hexViews) if (((Item) h.getTag()).app == app) v = h;
        if (v == null) return;
        moving = v;
        v.requestFocus();
        swapAt = -1;
        glowBehind(v);
        pulse(zoneGlow[((Item) v.getTag()).zone]);
        for (TextView h : hints) h.setText(str(R.string.move_hint));
        setStatus("移動", str(R.string.moving), str(R.string.move_pick, app.look.name.toUpperCase(Locale.ROOT)),
                str(R.string.move_drop), Kido.WARN);
        beeps.section();
        log(str(R.string.log_move, app.look.name.toUpperCase(Locale.ROOT)));
    }

    /** One step of a move: the tile takes the next place and the others slide over to make room. */
    private void moveStep(int key) {
        Item it = (Item) moving.getTag();
        boolean hive = it.zone == 1;
        List<View> seq = new ArrayList<>(hive ? hexViews : favViews);
        int i = seq.indexOf(moving), n = seq.size(), j = i;
        // Up from the first row, or Left past the first hex (the way back to MAIN when browsing), carries the app
        // up to the main panels.
        boolean up = key == KeyEvent.KEYCODE_DPAD_UP && it.row == 0, left = key == KeyEvent.KEYCODE_DPAD_LEFT && i == 0;
        if (hive && (up || left) && !favViews.isEmpty()) {
            startSwap(left);
            return;
        }
        if (key == KeyEvent.KEYCODE_DPAD_LEFT) j = i - 1;
        else if (key == KeyEvent.KEYCODE_DPAD_RIGHT) j = i + 1;
        else if (hive) {
            float[] here = hexSlot(i);
            int row = (int) here[2] + (key == KeyEvent.KEYCODE_DPAD_DOWN ? 1 : -1);
            float best = Float.MAX_VALUE;
            for (int k = 0; k < n; k++) {
                float[] s = hexSlot(k);
                if ((int) s[2] != row) continue;
                float d = Math.abs(s[0] - here[0]);
                if (d < best) {
                    best = d;
                    j = k;
                }
            }
        }
        if (j < 0 || j >= n || j == i) return;
        seq.remove(i);
        seq.add(j, moving);
        int movedRow = 0;
        for (int k = 0; k < n; k++) {
            View v = seq.get(k);
            float x = hive ? hexSlot(k)[0] : 122 + k * 340, y = hive ? hexSlot(k)[1] : 452;
            FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) v.getLayoutParams();
            int nx = Kido.px(x), ny = Kido.px(y);
            if (lp.leftMargin != nx || lp.topMargin != ny) {
                // Jump to the new place in the layout, then slide there from where it was on screen.
                float ox = v.getX(), oy = v.getY();
                lp.leftMargin = nx;
                lp.topMargin = ny;
                v.setLayoutParams(lp);
                v.setTranslationX(ox - nx);
                v.setTranslationY(oy - ny);
            }
            if (hive) {
                int row = (int) hexSlot(k)[2];
                v.setTag(new Item(1, ((Item) v.getTag()).app, row));
                if (v == moving) movedRow = row;
            }
        }
        if (hive) {
            hexViews.clear();
            for (View v : seq) hexViews.add((HexView) v);
            scrollHive(movedRow, true);
            hiveMoved = true;
        } else {
            favViews.clear();
            favViews.addAll(seq);
            for (View v : favViews) {
                v.animate().translationX(0).translationY(v == moving ? -Kido.px(12) : 0)
                        .setDuration(240).setInterpolator(fluid).start();
            }
        }
        glowBehind(moving);
        beeps.tick();
    }

    private int swapAt = -1;        // while moving an app up into the main panels: the panel it would replace

    /**
     * Up from the first row while moving: KIDŌ shows the main panels and lets you pick which one to swap. Up starts
     * on the panel above the app; Left comes in from the right, on the last panel, and more Left walks along.
     */
    private void startSwap(boolean fromRight) {
        App app = ((Item) moving.getTag()).app;
        int x = Math.round(moving.getX() / Math.max(1f, Kido.scale));
        swapAt = fromRight ? favViews.size() - 1 : Math.max(0, Math.min(favViews.size() - 1, Math.round((x - 122) / 340f)));
        moveTo(0);
        showSwap(app);
    }

    private void showSwap(App app) {
        View target = favViews.get(swapAt);
        App out = ((Item) target.getTag()).app;
        for (View f : favViews) {
            f.animate().translationY(f == target ? -Kido.px(12) : 0).setDuration(200).setInterpolator(fluid).start();
        }
        GlowView g = zoneGlow[0];
        hiveMoved = false;
        glowBehind(target);
        pulse(g);
        setStatus("移動", str(R.string.swap), str(R.string.swap_for, app.look.name.toUpperCase(Locale.ROOT),
                out.look.name.toUpperCase(Locale.ROOT)), str(R.string.swap_ok), Kido.WARN);
        beeps.tick();
    }

    private void swapStep(int key) {
        App app = ((Item) moving.getTag()).app;
        if (key == KeyEvent.KEYCODE_DPAD_DOWN) {
            // Back down into the honeycomb, still moving.
            for (View f : favViews) f.animate().translationY(0).setDuration(200).start();
            swapAt = -1;
            moveTo(1);
            glowBehind(moving);
            pulse(zoneGlow[1]);
            setStatus("移動", str(R.string.moving), str(R.string.move_pick, app.look.name.toUpperCase(Locale.ROOT)),
                    str(R.string.move_drop), Kido.WARN);
            return;
        }
        int next = swapAt + (key == KeyEvent.KEYCODE_DPAD_LEFT ? -1 : key == KeyEvent.KEYCODE_DPAD_RIGHT ? 1 : 0);
        if (next < 0 || next >= favViews.size() || next == swapAt) return;
        swapAt = next;
        showSwap(app);
    }

    /** The moved app takes the chosen main panel; the app that was there goes to the moved app's place. */
    private void commitSwap() {
        App in = ((Item) moving.getTag()).app;
        App out = ((Item) favViews.get(swapAt).getTag()).app;
        List<String> pins = shownPins();
        pins.set(swapAt, in.pkg);
        savePins(pins);
        List<String> order = new ArrayList<>();
        for (HexView h : hexViews) {
            String pkg = ((Item) h.getTag()).app.pkg;
            order.add(pkg.equals(in.pkg) ? out.pkg : pkg);
        }
        prefs.edit().putString("order", TextUtils.join(",", order)).apply();
        if (movePulse != null) movePulse.cancel();
        movePulse = null;
        moving = null;
        swapAt = -1;
        log(str(R.string.log_swap, in.look.name.toUpperCase(Locale.ROOT), out.look.name.toUpperCase(Locale.ROOT)));
        rebuild(in.pkg);
    }

    private void pulse(GlowView g) {
        if (movePulse != null) movePulse.cancel();
        movePulse = null;
        for (GlowView other : zoneGlow) if (other != null && other != g) other.setAlpha(0f);
        if (g == null) return;
        movePulse = ValueAnimator.ofFloat(1f, 0.35f);
        movePulse.setDuration(650);
        movePulse.setRepeatMode(ValueAnimator.REVERSE);
        movePulse.setRepeatCount(ValueAnimator.INFINITE);
        movePulse.addUpdateListener(a -> g.setAlpha((float) a.getAnimatedValue()));
        movePulse.start();
    }

    /** OK keeps the new order (and renumbers the channels); Back puts everything back as it was. */
    private void finishMove(boolean keep) {
        if (moving == null) return;
        if (swapAt >= 0) {
            if (keep) {
                commitSwap();
                return;
            }
            swapAt = -1;
        }
        Item it = (Item) moving.getTag();
        if (keep) {
            if (it.zone == 0) savePins(shownPins());
            else saveOrder();
        }
        if (movePulse != null) movePulse.cancel();
        movePulse = null;
        moving = null;
        log(str(keep ? R.string.log_moved : R.string.log_unchanged, it.app.look.name.toUpperCase(Locale.ROOT)));
        rebuild(it.app.pkg);
    }

    /** The place of the k-th hex in reading order: x, y and row, in alternating rows of five and four. */
    private static float[] hexSlot(int k) {
        int row = 0, start = 0;
        while (true) {
            int per = row % 2 == 0 ? 5 : 4;
            if (k < start + per) {
                int c = k - start;
                return new float[]{150 + c * 246 + (row % 2 == 1 ? 123 : 0), 452 + row * 214, row};
            }
            start += per;
            row++;
        }
    }


    /** Apps installed, removed or updated: rebuild now if KIDŌ is on screen, otherwise when it comes back. */
    private final BroadcastReceiver packageWatch = new BroadcastReceiver() {
        @Override
        public void onReceive(Context c, Intent i) {
            if (resumed && menu == null && launch.getVisibility() != View.VISIBLE) rebuild(null);
            else appsChanged = true;
        }
    };

    // ---------------------------------------------------------------- readouts and log

    /** Refreshes the data block under the clock once a second, and keeps the log ticking over when idle. */
    private final Runnable dataTick = new Runnable() {
        @Override
        public void run() {
            int linked = 0;
            String on = str(R.string.linked);
            for (TextView t : inputMeta.values()) if (on.contentEquals(t.getText())) linked++;
            long up = SystemClock.elapsedRealtime() / 1000;
            updateWifi();
            String date = dateLine();
            if (!date.contentEquals(dateText.getText())) dateText.setText(date);
            dataValues.setText(String.format(Locale.ROOT, "%04d  OK\n%d MB\n%02d:%02d:%02d\n%d // %d ",
                    sysCheck, freeMb(), up / 3600, up / 60 % 60, up % 60, inputCount, linked) + str(R.string.linked_short));
            if (npPanel.getVisibility() == View.VISIBLE) {
                long t = nowPlaying.elapsedSeconds();
                if (t >= 0) npTime.showElapsed(t, nowPlaying.totalSeconds());
            }
            renderTicker();
            if (SystemClock.uptimeMillis() - lastLogAt > 6000) {
                log(str(R.string.sys_check_log, ++sysCheck, new Random().nextInt(0x10000)));
            }
            handler.postDelayed(this, 1000);
        }
    };

    /** Adds a line to the footer log. The newest entry is bright; the two before it trail off to the right. */
    private void log(String line) {
        lastLogAt = SystemClock.uptimeMillis();
        logLines.add(0, line);
        while (logLines.size() > 3) logLines.remove(3);
        renderTicker();
    }

    /** The footer: a live clock (it ticks every second, like the big one) and the latest log lines after it. */
    private void renderTicker() {
        if (ticker == null) return;
        SpannableStringBuilder sb = new SpannableStringBuilder();
        String now = new SimpleDateFormat("HH:mm:ss", Locale.US).format(new Date());
        sb.append(now);
        sb.setSpan(new ForegroundColorSpan(Kido.AMBER), 0, sb.length(), 0);
        for (int i = 0; i < logLines.size(); i++) {
            sb.append(i == 0 ? "  " : "   //   ");
            int start = sb.length();
            sb.append(logLines.get(i));
            if (i == 0) sb.setSpan(new ForegroundColorSpan(Kido.INK), start, sb.length(), 0);
        }
        ticker.setText(sb);
    }

    /** Real Wi-Fi strength for the signal bars and link readouts. A wired connection shows full bars. */
    private void updateWifi() {
        long startedAt = startupWifiLogged ? 0 : SystemClock.elapsedRealtime();
        ConnectivityManager cm = (ConnectivityManager) getSystemService(CONNECTIVITY_SERVICE);
        NetworkCapabilities caps = cm.getNetworkCapabilities(cm.getActiveNetwork());
        WifiManager wm = (WifiManager) getApplicationContext().getSystemService(WIFI_SERVICE);
        // Checked by transport: Android hides the Wi-Fi network id from apps without location access.
        boolean onWifi = caps != null && caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI);
        wifiConnected = onWifi;
        WifiInfo info = onWifi && wm != null ? wm.getConnectionInfo() : null;
        String quality;
        if (info != null && info.getRssi() > -127) {
            wifiLevel = WifiManager.calculateSignalLevel(info.getRssi(), 21) / 20f;
            wifiRate = info.getLinkSpeed() + " MBPS // " + info.getRssi() + " DBM";
            quality = str(wifiLevel > 0.7f ? R.string.wifi_strong : wifiLevel > 0.45f ? R.string.wifi_good
                    : wifiLevel > 0.25f ? R.string.wifi_fair : R.string.wifi_weak);
        } else if (caps != null) {
            wifiLevel = 1f;
            wifiRate = str(R.string.wired_ok);
            quality = str(R.string.wired);
        } else {
            wifiLevel = 0f;
            wifiRate = str(R.string.no_link);
            quality = str(R.string.offline);
        }
        readLink.setText(quality);
        readLink.setTextColor(wifiLevel > 0.45f ? Kido.GREEN : wifiLevel > 0.25f ? Kido.AMBER : Kido.WARN);
        readPills.setLevel(wifiLevel);
        detailPills.setLevel(wifiLevel);
        detailRate.setText(wifiRate);
        if (!startupWifiLogged) {
            startupWifiLogged = true;
            traceStartupDuration("first Wi-Fi status check", startedAt);
        }
    }

    /** When an app was last updated, e.g. 12 OCT, with the year added if it isn't this year. */
    private String updatedOn(String pkg) {
        long startedAt = startupUpdatedLogged ? 0 : SystemClock.elapsedRealtime();
        try {
            long t = getPackageManager().getPackageInfo(pkg, 0).lastUpdateTime;
            boolean thisYear = new SimpleDateFormat("yyyy", Locale.US).format(new Date(t))
                    .equals(new SimpleDateFormat("yyyy", Locale.US).format(new Date()));
            return dateText(thisYear ? "dd MMM" : "dd MMM yy", t);
        } catch (PackageManager.NameNotFoundException e) {
            return "--";
        } finally {
            if (!startupUpdatedLogged) {
                startupUpdatedLogged = true;
                traceStartupDuration("first app last-updated lookup [" + pkg + "]", startedAt);
            }
        }
    }

    private long freeMb() {
        ActivityManager.MemoryInfo info = new ActivityManager.MemoryInfo();
        ((ActivityManager) getSystemService(ACTIVITY_SERVICE)).getMemoryInfo(info);
        return info.availMem / (1024 * 1024);
    }

    // ---------------------------------------------------------------- the Input button helper

    /** True if an entry in the enabled accessibility services (full or short form) is KIDŌ's own helper. */
    private boolean isInputService(String entry) {
        return new ComponentName(this, InputKeyService.class).equals(ComponentName.unflattenFromString(entry));
    }

    private boolean inputServiceEnabled() {
        String list = Settings.Secure.getString(getContentResolver(), Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
        if (list != null) for (String s : list.split(":")) if (isInputService(s)) return true;
        return false;
    }

    private boolean inputKeyOn() {
        // Preserve the previous release's setting for users who already enabled the Input helper.
        if (!prefs.contains("inputkey")) {
            boolean legacyEnabled = !prefs.contains("intercept_home") && inputServiceEnabled();
            prefs.edit().putBoolean("inputkey", legacyEnabled).apply();
            return legacyEnabled;
        }
        return prefs.getBoolean("inputkey", false);
    }

    private boolean homeInterceptOn() {
        return prefs.getBoolean("intercept_home", false);
    }

    /** Android requires the user to enable accessibility services in system settings. */
    private void openInputServiceSettings() {
        try {
            startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (ActivityNotFoundException e) {
            flashToast("入力", str(R.string.input_open_accessibility_settings_failed));
        }
    }

    /** The Input button helper and Home interception share one lightweight key-filter service. */
    private void toggleInputKey() {
        boolean on = !inputKeyOn();
        prefs.edit().putBoolean("inputkey", on).apply();
        log(str(on ? R.string.log_input_on : R.string.log_input_off));
        if (on && !inputServiceEnabled()) {            flashToast("入力", str(R.string.input_enable_service));
            openInputServiceSettings();        } else {
            flashToast("入力", str(on ? R.string.input_on_toast : R.string.input_off_toast));
        }
    }

    /** Intercepts the remote's Home key and brings KIDŌ forward instead of the system launcher. */
    private void toggleHomeIntercept() {
        boolean on = !homeInterceptOn();
        prefs.edit().putBoolean("intercept_home", on).apply();
        log(str(on ? R.string.log_home_intercept_on : R.string.log_home_intercept_off));
        if (on && !inputServiceEnabled()) {
            flashToast("ホーム", str(R.string.home_intercept_enable_service));
            openInputServiceSettings();
        } else {
            flashToast("ホーム", str(on ? R.string.home_intercept_on_toast : R.string.home_intercept_off_toast));
        }
    }

    /**
     * NOW PLAYING on or off. It needs notification access, which Android only lets the user give: KIDŌ opens
     * the TV's notification access screen if it has one, and shows the adb command either way (many TVs hide
     * that screen). Turning it off stops reading at once; taking the access back is the adb command it shows.
     */
    private void toggleNowPlaying() {
        boolean on = !prefs.getBoolean("nowplaying", false);
        prefs.edit().putBoolean("nowplaying", on).apply();
        String component = NowPlaying.listener(this).flattenToShortString();
        log(str(on ? R.string.log_np_on : R.string.log_np_off));
        if (!on) {
            nowPlaying.stop();
            flashToast("音楽", str(R.string.np_off_toast, component));
            return;
        }
        if (nowPlaying.start()) {
            flashToast("音楽", str(R.string.np_on_toast));
            return;
        }
        flashToast("音楽", str(R.string.np_needs_access, component));
        try {
            startActivity(new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (ActivityNotFoundException e) {
            // No such screen on this TV: the adb command in the strip is the way.
        }
    }

    private void toggleSound() {
        boolean on = !beeps.isOn();
        beeps.setOn(on);
        prefs.edit().putBoolean("sound", on).apply();
        beeps.tick();
        flashToast("音響", str(on ? R.string.sound_on_toast : R.string.sound_off_toast));
        log(str(on ? R.string.log_sound_on : R.string.log_sound_off));
    }

    // ---------------------------------------------------------------- input alert

    private final TvInputManager.TvInputCallback inputWatch = new TvInputManager.TvInputCallback() {
        @Override
        public void onInputStateChanged(String inputId, int state) {
            TextView meta = inputMeta.get(inputId);
            if (meta == null) {
                refreshSoon();      // a CEC device on a port changed: its name may have changed too
                return;
            }
            boolean linked = state == TvInputManager.INPUT_STATE_CONNECTED;
            refreshDevices();
            if (linked && resumed) showAlert(inputId);
        }

        @Override
        public void onInputAdded(String inputId) {
            // A console that turns on announces itself over HDMI-CEC as a new input under its port.
            TvInputManager tim = (TvInputManager) getSystemService(TV_INPUT_SERVICE);
            TvInputInfo info = tim != null ? tim.getTvInputInfo(inputId) : null;
            String port = info != null ? info.getParentId() : null;
            boolean isNew = port != null && inputMeta.containsKey(port) && cecSeen.get(port) == null;
            refreshDevices();
            if (isNew && cecSeen.get(port) != null && resumed) showAlert(port);
        }

        @Override
        public void onInputRemoved(String inputId) {
            refreshSoon();
        }

        @Override
        public void onInputUpdated(String inputId) {
            refreshSoon();
        }

        @Override
        public void onTvInputInfoUpdated(TvInputInfo info) {
            refreshSoon();
        }
    };

    private final Runnable refreshDevicesRun = this::refreshDevices;

    /** CEC devices often announce themselves in a burst; wait for it to settle before relabeling. */
    private void refreshSoon() {
        handler.removeCallbacks(refreshDevicesRun);
        handler.postDelayed(refreshDevicesRun, 400);
    }

    /** Refreshes HDMI connection status while keeping each port's fixed label. */
    private void refreshDevices() {
        TvInputManager tim = (TvInputManager) getSystemService(TV_INPUT_SERVICE);
        if (tim == null) return;
        for (Map.Entry<String, TextView> e : inputNameViews.entrySet()) {
            String id = e.getKey();
            String port = inputPortLabel.get(id);
            String shown = port;
            if (!shown.contentEquals(e.getValue().getText())) {
                e.getValue().setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, Kido.px(30));
                e.getValue().setText(shown);
                fitLine(e.getValue(), inputNameWidth > 0 ? inputNameWidth : Kido.px(146));
            }
            String left = str(R.string.port_n, inputPortNo.get(id));
            TextView ml = inputPortViews.get(id);
            if (ml != null) ml.setText(left);
            String cec = cecDeviceOn(tim, id);
            cecSeen.put(id, cec);
            boolean linked = tim.getInputState(id) == TvInputManager.INPUT_STATE_CONNECTED || cec != null;
            String state = str(linked ? R.string.linked : R.string.empty);
            TextView meta = inputMeta.get(id);
            if (meta != null && !state.contentEquals(meta.getText())) meta.setText(state);
            String[] st = inputStatus.get(id);
            if (st != null) {
                st[2] = shown + " // " + left;
                st[3] = state;
            }
            inputLabels.put(id, shown);
        }
        if (lastFocused != null && lastFocused.getTag() instanceof Item) {
            Item focusedItem = (Item) lastFocused.getTag();
            if (focusedItem.zone == 2) updateSystemInfo(focusedItem);
        }
        if (alertInput != null && alert != null && alert.getVisibility() == View.VISIBLE) {
            alertDetail.setText(str(R.string.signal_locked, inputLabels.get(alertInput)));
        }
    }

    /** The name an HDMI-CEC device on this port announces, or null when the TV lists none under it. */
    private String cecDeviceOn(TvInputManager tim, String portId) {
        if (tim == null || portId == null) return null;
        long startedAt = SystemClock.elapsedRealtime();
        List<TvInputInfo> infos = tim.getTvInputList();
        long queryMs = SystemClock.elapsedRealtime() - startedAt;
        startedAt = SystemClock.elapsedRealtime();
        String result = null;
        for (TvInputInfo info : infos) {
            if (!portId.equals(info.getParentId())) continue;
            result = nameOf(info, true);
            if (result != null) break;
        }
        long scanMs = SystemClock.elapsedRealtime() - startedAt;
        if (SystemClock.elapsedRealtime() - startupStartedAt < 10000) {
            android.util.Log.d("KidoStartup", "system CEC scan [" + portId + "] input list " + queryMs
                    + "ms, scan/label " + scanMs + "ms, inputs " + infos.size()
                    + ", result " + (result != null ? result : "none"));
        }
        return result;
    }

    /** Extracts the physical HDMI port number from the TV's existing input label. */
    private int hdmiPortNumber(String label, int fallback) {
        if (label == null) return fallback;
        String upper = label.toUpperCase(Locale.ROOT);
        int hdmi = upper.indexOf("HDMI");
        if (hdmi < 0) return fallback;
        int i = hdmi + 4;
        while (i < upper.length() && !Character.isDigit(upper.charAt(i))) i++;
        if (i == upper.length()) return fallback;
        int end = i;
        while (end < upper.length() && Character.isDigit(upper.charAt(end))) end++;
        try {
            return Integer.parseInt(upper.substring(i, end));
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    private String nameOf(TvInputInfo info, boolean orLabel) {
        CharSequence custom = info.loadCustomLabel(this);
        if (custom != null && custom.toString().trim().length() > 0) return custom.toString().trim().toUpperCase(Locale.ROOT);
        if (!orLabel) return null;
        CharSequence label = info.loadLabel(this);
        return label != null && label.toString().trim().length() > 0 ? label.toString().trim().toUpperCase(Locale.ROOT) : null;
    }

    /** The panel that drops in when something is plugged into an HDMI port. OK switches to it. */
    private void buildAlert() {
        alert = new FrameLayout(this);
        alert.setBackground(box(0xFF050403, Kido.WARN, 3));
        alert.setVisibility(View.GONE);
        FrameLayout pulse = new FrameLayout(this);
        place(pulse, new Stripes(this, Kido.WARN), 0, 0, 1240, 26);
        place(pulse, new Stripes(this, Kido.WARN), 0, 254, 1240, 26);
        TextView k = text("入力検知", Kido.mincho, 110, Kido.WARN, 0);
        k.setTextScaleX(0.8f);
        k.setShadowLayer(Kido.px(24), 0, 0, Kido.withAlpha(Kido.WARN, 0.8f));
        place(pulse, k, 40, 74, -1, -1);
        place(pulse, text(str(R.string.input_detected), Kido.condBold, 52, Kido.WARN, 0.14f), 470, 62, -1, -1);
        alert.addView(pulse, match());
        alertDetail = text("", Kido.mono, 28, Kido.CREAM, 0.04f);
        place(alert, alertDetail, 474, 134, 740, -1);
        place(alert, text(str(R.string.alert_keys), Kido.mono, 22, Kido.DIM, 0.06f), 474, 192, -1, -1);
        place(root, alert, 340, 400, 1240, 280);
        unclip(k);
        // A slow pulse, well under three flashes a second.
        alertPulse = ValueAnimator.ofFloat(1f, 0.45f);
        alertPulse.setDuration(700);
        alertPulse.setRepeatMode(ValueAnimator.REVERSE);
        alertPulse.setRepeatCount(ValueAnimator.INFINITE);
        alertPulse.addUpdateListener(a -> pulse.setAlpha((float) a.getAnimatedValue()));
    }

    private void showAlert(String inputId) {
        alertInput = inputId;
        String label = inputLabels.get(inputId);
        alertDetail.setText(str(R.string.signal_locked, label));
        alert.animate().cancel();
        alert.setVisibility(View.VISIBLE);
        alert.setAlpha(0f);
        alert.setTranslationY(-Kido.px(40));
        alert.animate().alpha(1f).translationY(0).setDuration(300).setInterpolator(new DecelerateInterpolator(2f)).start();
        alertPulse.start();
        beeps.alert();
        log(str(R.string.log_alert, label));
        handler.removeCallbacks(hideAlert);
        handler.postDelayed(hideAlert, 8000);
    }

    private final Runnable hideAlert = () -> {
        handler.removeCallbacks(this.hideAlert);
        if (alert.getVisibility() != View.VISIBLE) return;
        alert.animate().cancel();
        alert.animate().alpha(0f).setDuration(250).withEndAction(() -> {
            alert.setVisibility(View.GONE);
            alertPulse.cancel();
        }).start();
    };

    // ---------------------------------------------------------------- small helpers

    /** A string from resources, filled in with Locale.ROOT so numbers always come out as plain digits. */
    private String str(int id, Object... args) {
        String s = getString(id);
        return args.length == 0 ? s : String.format(Locale.ROOT, s, args);
    }

    private TextView text(String s, Typeface tf, float size, int color, float spacing) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTypeface(tf);
        t.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, Kido.px(size));
        t.setTextColor(color);
        t.setIncludeFontPadding(false);
        if (spacing != 0) t.setLetterSpacing(spacing);
        return t;
    }

    /** Shrinks a single-line label until it fits the width, for long device names on narrow input boxes. */
    private static void fitLine(TextView t, int width) {
        if (width <= 0) return;
        float size = t.getTextSize();
        Paint p = new Paint(t.getPaint());
        p.setTextSize(size);
        float w = p.measureText(t.getText().toString());
        if (w > width) t.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, size * width / w * 0.98f);
    }

    /** Shrinks the text until its longest word fits on one line, so names never break mid-word. */
    private static void fitWords(TextView t, int width) {
        Paint p = new Paint(t.getPaint());
        float size = t.getTextSize();
        for (String word : t.getText().toString().split(" ")) {
            p.setTextSize(size);
            float w = p.measureText(word);
            if (w > width) size = size * width / w;
        }
        t.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, size);
    }

    /** Lets a glowing view draw its shadow past its own edges by turning off clipping in every parent above it. */
    private static void unclip(View v) {
        for (android.view.ViewParent p = v.getParent(); p instanceof ViewGroup; p = p.getParent()) {
            ((ViewGroup) p).setClipChildren(false);
        }
    }

    private String dateLine() {
        return dateText("EEE dd MMM yyyy", System.currentTimeMillis()) + "  //  " + str(R.string.system_nominal);
    }

    /** A date in the interface's language, in capitals and without abbreviation dots (MIÉ 21 OCT, not mié. 21 oct.). */
    private String dateText(String pattern, long time) {
        Locale l = Kido.dateLocale(this);
        return new SimpleDateFormat(pattern, l).format(new Date(time)).replace(".", "").toUpperCase(l);
    }

    private String versionName() {
        try {
            return getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
        } catch (Exception e) {
            return "";
        }
    }

    private LinearLayout row() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.HORIZONTAL);
        return l;
    }

    private View gap(float w) {
        View v = new View(this);
        v.setLayoutParams(new LinearLayout.LayoutParams(Kido.px(w), 1));
        return v;
    }

    /** A 6px rule in the app's color with a soft glow; negative margins keep the spacing of a plain rule. */
    private View glowRule(int color) {
        GlowView g = new GlowView(this, Kido.px(14), false);
        g.setColor(color);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, Kido.px(34));
        lp.topMargin = -Kido.px(14);
        lp.bottomMargin = -Kido.px(14);
        g.setLayoutParams(lp);
        return g;
    }

    private static GradientDrawable box(int fill, int stroke, float strokeWidth) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(fill);
        if (stroke != 0) d.setStroke(Kido.px(strokeWidth), stroke);
        return d;
    }

    private static FrameLayout.LayoutParams match() {
        return new FrameLayout.LayoutParams(-1, -1);
    }

    /** Places a child on the 1920x1080 grid; a negative width or height means wrap content. */
    private static void place(ViewGroup parent, View v, float x, float y, float w, float h) {
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                w < 0 ? -2 : Kido.px(w), h < 0 ? -2 : Kido.px(h));
        lp.leftMargin = Kido.px(x);
        lp.topMargin = Kido.px(y);
        parent.addView(v, lp);
    }

    private static String randomBits(int n) {
        StringBuilder b = new StringBuilder();
        Random r = new Random();
        for (int i = 0; i < n; i++) b.append(r.nextBoolean() ? '1' : '0');
        return b.toString();
    }

    /** A small play or pause mark, drawn rather than typed so it doesn't depend on a font having the symbol. */
    static final class PlayGlyph extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path path = new Path();
        private boolean playing;

        PlayGlyph(Context c) {
            super(c);
        }

        void set(boolean playing, int color) {
            this.playing = playing;
            paint.setColor(color);
            invalidate();
        }

        @Override
        protected void onDraw(Canvas c) {
            float w = getWidth(), h = getHeight();
            if (playing) {
                path.reset();
                path.moveTo(0, 0);
                path.lineTo(w, h / 2);
                path.lineTo(0, h);
                path.close();
                c.drawPath(path, paint);
            } else {
                c.drawRect(0, 0, w * 0.36f, h, paint);
                c.drawRect(w * 0.64f, 0, w, h, paint);
            }
        }
    }

    /** Diagonal hazard stripes. */
    static final class Stripes extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path path = new Path();

        Stripes(Context c, int color) {
            super(c);
            paint.setColor(color);
        }

        @Override
        protected void onDraw(Canvas c) {
            float h = getHeight(), step = Kido.px(44), band = Kido.px(22);
            path.reset();
            for (float x = -h; x < getWidth() + h; x += step) {
                path.moveTo(x, h);
                path.lineTo(x + h, 0);
                path.lineTo(x + h + band, 0);
                path.lineTo(x + band, h);
                path.close();
            }
            c.drawPath(path, paint);
        }
    }
        // Up from the main panels reaches the NOW PLAYING panel when it shows; otherwise Up there does nothing.
        if (event.getKeyCode() == KeyEvent.KEYCODE_DPAD_UP && npPanel.getVisibility() == View.VISIBLE
                && cur != null && favViews.contains(cur)) {
            if (down && event.getRepeatCount() == 0) {
                npReturn = cur;
                npPanel.requestFocus();
            }
            return true;
        }
        if (handleRoomEdge(event, current)) return true;
Evaluator;
import android.animation.ValueAnimator;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.ActivityManager;
import android.Manifest;
import android.content.ActivityNotFoundException;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.content.pm.ResolveInfo;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.media.MediaScannerConnection;
import android.media.tv.TvContract;
import android.media.tv.TvInputInfo;
import android.media.tv.TvInputManager;
import android.net.ConnectivityManager;
import android.net.NetworkCapabilities;
import android.net.Uri;
import android.net.wifi.WifiInfo;
import android.net.wifi.WifiManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.text.InputType;
import android.text.SpannableStringBuilder;
import android.text.TextUtils;
import android.text.style.ForegroundColorSpan;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.view.animation.AccelerateInterpolator;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.PathInterpolator;
import android.widget.FrameLayout;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

import java.util.HashSet;
import java.util.Set;

/**
 * KIDŌ home screen. The main board holds the main panels, app honeycomb, system controls and Calendar;
 * the Audio Archive and Metro Explorer occupy the rooms left of and below System, respectively. Moving between sections pans the board and the
 * new section draws itself in. A fixed HUD holds the clock, section tabs and focus status.
 */
public class KidoActivity extends Activity {
    private static final int[][] ZONES = {{0, 0}, {1920, 0}, {0, 1180}, {-1920, 1180}};
    // Each section has a big kanji beside its title and a short one on its tab; the words are in strings.xml.
    private static final String[] ZONE_KANJI = {"主要", "アプリ", "制御系統"};
    private static final int METRO_X = 3840, METRO_Y = 1180;
    private static final int TIMELINE_X = 1920, TIMELINE_Y = 2260;
    private static final int CALENDAR_X = 1920, CALENDAR_Y = 1180;
    private static final int RADIO_X = -1920, RADIO_Y = 0;
    private static final int[] ZONE_TITLES = {R.string.zone_main, R.string.zone_apps, R.string.zone_system};
    private static final int[] ZONE_TABS = {R.string.zone_main_tab, R.string.zone_apps_tab, R.string.zone_system_tab};
    // The section tabs under the clock: left edge, step from one tab to the next, and tab width. The data block and
    // the NOW PLAYING panel above them span exactly the same width.
    private static final int TAB_X = 700, TAB_STEP = 92, TAB_W = 86;
    private static final int NP_W = TAB_STEP * 4 + TAB_W;
    private static final long IDLE_MS = 45_000;
    private static final String[] CALENDAR_MONTH_KANJI = {
            "一月", "二月", "三月", "四月", "五月", "六月",
            "七月", "八月", "九月", "十月", "十一月", "十二月"
    };
    private static final int[] CALENDAR_MONTH_COLORS = {
            0xFF35B8FF, 0xFFFF5CA8, 0xFF22C55E, 0xFFA78BFA,
            0xFFA3E635, 0xFF22D3EE, 0xFFFB923C, 0xFFF43F5E,
            0xFF8B5CF6, 0xFFF59E0B, 0xFF60A5FA, 0xFFD946EF
    };

    private final Handler handler = new Handler(Looper.getMainLooper());
    private long startupStartedAt;
    private boolean startupWifiLogged;
    private boolean wifiConnected;
    private boolean startupUpdatedLogged;
    private final PathInterpolator snap = new PathInterpolator(0.77f, 0f, 0.18f, 1f);
    // Starts fast and settles softly: the motion answers the remote at once, so the TV feels quick.
    private final PathInterpolator fluid = new PathInterpolator(0.2f, 0f, 0f, 1f);

    private FrameLayout root, board, launch, menu, hud, systemZone;
    private boolean deferInitialSystemBuild = true;
    private boolean systemBuildPending;
    private MusicView musicView;
    private CalendarView calendarView;
    private TimelineView timelineView;
    private MetroView metroView;
    private RadioView radioView;
    private View calendarAnchor, timelineAnchor, metroAnchor, radioAnchor;
    private List<MusicLibrary.Track> musicTracks;
    private boolean musicActive, musicLoading, musicOpenPending;
    private boolean musicPreparationRequested, musicPreparing, musicReady;
    private boolean timelinePreparationRequested;
    private boolean calendarPreparationRequested;
    private boolean calendarDataPreloadRequested;
    private int calendarDataPreloadGeneration;
    private int musicBuildIndex, musicBuildGeneration;
    private static final int MUSIC_BUILD_BATCH_SIZE = 10;
    private boolean rebuildPending;
    private String rebuildFocusPkg;
    private View musicReturn;
    private View musicStatusReturn;
    private MusicPlayer musicPlayer;
    private static final int REQUEST_MUSIC_PERMISSION = 7101;
    private FrameLayout plate;
    private TextView plateKanji, plateEn, subLeft, subRight, footerZone, toast;
    private View footerMark;
    private int[] musicHudVisibility;
    private String previousFooterZone;
    private GradientDrawable plateBg, subBg;
    private final TextView[] tabText = new TextView[8];
    private final GlowView[] zoneGlow = new GlowView[3];
    private GlowView plateHalo;
    private final GradientDrawable[] tabBg = new GradientDrawable[8];
    private boolean audioTabActive;
    private TextView dateText;
    private View menuOrigin;
    private boolean appsChanged;
    private boolean mainOrderChanged;
    private boolean holding;
    private boolean metroOkLongPressHandled;
    private long lastMoveAt, landedAt;
    private View pendingStatus;
    private static final long HOLD_STEP_MS = 125, MUSIC_HOLD_STEP_MS = 500, EDGE_PAUSE_MS = 550, SETTLE_MS = 180;
    private TextView readLink, readUpdated;
    private float wifiLevel = 1f;
    private String wifiRate = "";
    private final TraceView[] zoneFrames = new TraceView[3];
    private TraceView radioFrame;
    private View radioAccent;
    private final View[] zoneAccents = new View[3];
    private final TextView[] zoneTags = new TextView[3];
    private final String[] zoneTagFormat = new String[3];
    private final int[] zoneTagCount = new int[3];

    private TextView readCh, readName;
    private TextView systemOkDescription;
    private PillsView readPills, detailPills;
    private TextView detailHead, detailRate;
    private final List<TextView> linkRows = new ArrayList<>();
    private LinearLayout linkList;
    private android.widget.ScrollView linkBox;
    private int linkTop;

    private final List<View> favViews = new ArrayList<>();
    private final List<HexView> hexViews = new ArrayList<>();
    // The honeycomb shows two rows at a time and slides up as focus goes down, so no hex is cut off.
    private static final int HEX_PITCH = 214;
    private int hiveTop;
    private boolean hiveMoved;      // the last focus change slid the honeycomb, so the glow travels with it
    private TextView hiveMore;
    private final List<View> sysViews = new ArrayList<>();
    private final List<App> netApps = new ArrayList<>();

    private FrameLayout alert;
    private View scan;
    private TextView alertDetail, ticker, dataLabels, dataValues;
    // NOW PLAYING: an opt-in panel that takes the data block's place while something plays.
    NowPlaying nowPlaying;
    private FrameLayout npPanel;
    private View npAccent;
    private GradientDrawable npBg, npTagBg;
    private TextView npTag, npHead, npTitle, npArtist, npState;
    private String npArtistLine = "";
    private int npColor;
    private View npReturn;      // where focus goes back to when it leaves the panel
    private SegClockView npTime;
    private PlayGlyph npGlyph;
    private PillsView npMeter;
    private String npLast;
    private final Map<String, App> appsByPkg = new HashMap<>();
    private final List<App> deferredApps = new ArrayList<>();
    private volatile int appVisualGeneration;
    private Thread appVisualThread;
    private boolean appVisualsDirty;
    private final Map<String, TextView> inputMeta = new HashMap<>();
    private final Map<String, String> inputLabels = new HashMap<>();
    // HDMI ports by input id: the port's own label ("HDMI 1"), its number, and the views that show the device on it.
    private final Map<String, String> inputPortLabel = new HashMap<>();
    private final Map<String, Integer> inputPortNo = new HashMap<>();
    private final Map<String, String> inputArcType = new HashMap<>();
    private final Map<String, TextView> inputNameViews = new HashMap<>();
    private final Map<String, TextView> inputPortViews = new HashMap<>();
    private final Map<String, String[]> inputStatus = new HashMap<>();
    private int inputNameWidth;     // room for a device name left of the big port number
    private final Map<String, String> cecSeen = new HashMap<>();   // port id -> CEC device last seen on it
    private TvInputManager tvInputs;
    private String alertInput;
    private Beeps beeps;
    SharedPreferences prefs;
    private long lastKeyAt, lastLogAt;
    private View rightPressOrigin;
    private boolean radioLeftStartedOnFirstSlot;
    private long radioLandedAt;
    private int inputCount, channelCount, sysCheck = 41;
    private boolean resumed;
    private ValueAnimator alertPulse;
    private final List<String> logLines = new ArrayList<>();

    private int zone = 0;
    private final ArrayDeque<Integer> roomHistory = new ArrayDeque<>();
    private int historyBackTarget = -1;
    private int plateColor = Kido.RED;
    private boolean calendarPlateInitialized;
    private View lastFocused;
    private boolean idle;

    static final class App {
        final String pkg;
        final String label;
        final ResolveInfo resolveInfo;
        volatile Kido.Look look;
        final Intent launch;
        String ch;
        String customName;

        String displayName() {
            return customName == null || customName.trim().isEmpty() ? label : customName;
        }

        App(String pkg, String label, ResolveInfo resolveInfo, Kido.Look look, Intent launch) {
            this.pkg = pkg;
            this.label = label;
            this.resolveInfo = resolveInfo;
            this.look = look;
            this.launch = launch;
        }
    }

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        startupStartedAt = SystemClock.elapsedRealtime();
        traceStartup("onCreate");
        Kido.scale = getResources().getDisplayMetrics().widthPixels / 1920f;
        traceStartup("display metrics");
        Kido.loadFonts(this);
        traceStartup("fonts loaded");
        root = new FrameLayout(this);
        root.setClipChildren(false);
        root.setBackgroundColor(Kido.VOID);
        setContentView(root);
        traceStartup("content view attached");
        root.getViewTreeObserver().addOnPreDrawListener(new android.view.ViewTreeObserver.OnPreDrawListener() {
            @Override
            public boolean onPreDraw() {
                root.getViewTreeObserver().removeOnPreDrawListener(this);
                traceStartup("first pre-draw");
                scheduleDeferredSystemBuild();
                return true;
            }
        });
        prefs = getSharedPreferences("kido", MODE_PRIVATE);
        //Kido.applyTheme(prefs.getInt("theme", 0));
        Kido.loadTheme(this);
        traceStartup("theme loaded");
        beeps = new Beeps(prefs.getBoolean("sound", true));
        traceStartup("beeps initialized");
        nowPlaying = new NowPlaying(this, handler, this::showNowPlaying);
        traceStartup("now playing initialized");
        build();
        traceStartup("build returned");
        tvInputs = (TvInputManager) getSystemService(TV_INPUT_SERVICE);
        if (tvInputs != null) tvInputs.registerCallback(inputWatch, handler);
        IntentFilter pf = new IntentFilter();
        pf.addAction(Intent.ACTION_PACKAGE_ADDED);
        pf.addAction(Intent.ACTION_PACKAGE_REMOVED);
        pf.addAction(Intent.ACTION_PACKAGE_CHANGED);
        pf.addDataScheme("package");
        registerReceiver(packageWatch, pf);
        traceStartup("system callbacks registered");
        traceStartup("onCreate complete");
    }

    @Override
    protected void onDestroy() {
        cancelAppVisualPreparation();
        musicBuildGeneration++;
        if (tvInputs != null) tvInputs.unregisterCallback(inputWatch);
        unregisterReceiver(packageWatch);
        beeps.release();
        if (musicPlayer != null) musicPlayer.release();
        super.onDestroy();
    }

    // ---------------------------------------------------------------- building

    /** Builds System after the first frame has had three display frames to render. */
    private void scheduleDeferredSystemBuild() {
        if (!systemBuildPending) return;
        root.postOnAnimation(() -> root.postOnAnimation(() -> root.postOnAnimation(() -> {
            if (!systemBuildPending || systemZone == null || isFinishing() || isDestroyed()) return;
            systemBuildPending = false;
            buildSystem(systemZone);
            linkEdges();
            traceStartup("system view built (deferred)");
        })));
    }

    private void traceStartup(String stage) {
        android.util.Log.d("KidoStartup", stage + " at +" + (SystemClock.elapsedRealtime() - startupStartedAt) + "ms");
    }

    private void traceStartupDuration(String stage, long startedAt) {
        android.util.Log.d("KidoStartup", stage + " took " + (SystemClock.elapsedRealtime() - startedAt) + "ms (at +"
                + (SystemClock.elapsedRealtime() - startupStartedAt) + "ms)");
    }

    private void build() {
        traceStartup("build start");
        if (musicActive) {
            rebuildPending = true;
            return;
        }
        cancelAppVisualPreparation();
        deferredApps.clear();
        appVisualsDirty = false;
        root.removeAllViews();
        musicView = null;
        calendarView = null;
        calendarPlateInitialized = false;
        timelineView = null;
        metroView = null;
        radioView = null;
        radioFrame = null;
        radioAccent = null;
        radioAnchor = null;
        calendarAnchor = null;
        timelineAnchor = null;
        metroAnchor = null;
        musicActive = false;
        musicPreparationRequested = false;
        musicPreparing = false;
        musicReady = false;
        timelinePreparationRequested = false;
        calendarPreparationRequested = false;
        calendarDataPreloadRequested = false;
        calendarDataPreloadGeneration++;
        musicOpenPending = false;
        musicBuildIndex = 0;
        musicBuildGeneration++;
        musicReturn = null;
        favViews.clear();
        hexViews.clear();
        hints.clear();
        sysViews.clear();
        netApps.clear();
        linkRows.clear();
        inputMeta.clear();
        inputLabels.clear();
        inputPortLabel.clear();
        inputPortNo.clear();
        inputArcType.clear();
        inputNameViews.clear();
        inputPortViews.clear();
        inputStatus.clear();
        zone = 0;
        roomHistory.clear();
        historyBackTarget = -1;
        menu = null;

        board = new FrameLayout(this);
        board.setClipChildren(false);
        root.addView(board, new FrameLayout.LayoutParams(Kido.px(8460), Kido.px(3340)));

        // The Metro room sits one screen left of the board origin, so extend the tiled backdrop
        // across that negative-X area as one continuous layer.
        View boardBackdrop = new View(this);
        boardBackdrop.setBackground(Backdrop.hexGrid(getResources(), Kido.withAlpha(Kido.AMBER, 0.07f)));
        FrameLayout.LayoutParams backdropRoom = new FrameLayout.LayoutParams(Kido.px(10380), Kido.px(3340));
        backdropRoom.leftMargin = Kido.px(-1920);
        board.addView(boardBackdrop, 0, backdropRoom);
        List<App> apps = loadApps();
        channelCount = apps.size();
        traceStartup("apps discovered: " + channelCount);
        appsByPkg.clear();
        for (App a : apps) appsByPkg.put(a.pkg, a);
        List<App> favs = new ArrayList<>(), rest = new ArrayList<>();
        for (String pkg : pins(apps)) {
            for (App a : apps) if (a.pkg.equals(pkg)) favs.add(a);
        }
		if ("recent".equals(prefs.getString("main_order", "manual"))) {
			Collections.sort(favs, (a, b) -> Long.compare(
				prefs.getLong("last_opened:" + b.pkg, 0L),
				prefs.getLong("last_opened:" + a.pkg, 0L)));
		}         
        PackageManager appPm = getPackageManager();
        long favoritesStartedAt = SystemClock.elapsedRealtime();
        for (App a : favs) {
            long favoriteStartedAt = SystemClock.elapsedRealtime();
            a.look = Kido.lookForFavorite(this, appPm, a.resolveInfo, a.pkg, a.label);
            traceStartupDuration("favorite lookFor [" + a.label + "]", favoriteStartedAt);
        }
        traceStartupDuration("all favorite lookups (" + favs.size() + ")", favoritesStartedAt);
        for (App a : apps) if (!favs.contains(a)) rest.add(a);
        // The honeycomb keeps the order set with MOVER; apps it has never seen go last, alphabetically.
        List<String> order = savedOrder();
        Collections.sort(rest, (a, b) -> {
            int ia = order.indexOf(a.pkg), ib = order.indexOf(b.pkg);
            if (ia < 0 && ib < 0) return 0;
            if (ia < 0) return 1;
            if (ib < 0) return -1;
            return ia - ib;
        });
        deferredApps.addAll(rest);
        int n = 1;
        for (App a : favs) a.ch = String.format(Locale.ROOT, "%02d", n++);
        for (App a : rest) a.ch = String.format(Locale.ROOT, "%02d", n++);

        long mainZoneStartedAt = SystemClock.elapsedRealtime();
        FrameLayout mainZone = zone(0);
        traceStartupDuration("main zone shell", mainZoneStartedAt);
        long mainBuildStartedAt = SystemClock.elapsedRealtime();
        buildMain(mainZone, favs);
        traceStartupDuration("main content/cards/readout", mainBuildStartedAt);
        traceStartup("main view built");
        buildNetwork(zone(1), rest);
        traceStartup("apps view built");
        boolean deferSystem = deferInitialSystemBuild;
        deferInitialSystemBuild = false;
        systemBuildPending = deferSystem;
        systemZone = zone(2);
        if (!deferSystem) {
            buildSystem(systemZone);
            traceStartup("system view built");
        } else {
            traceStartup("system view build deferred");
        }
        createLazyZoneAnchors();
        traceStartup("metro, calendar and timeline views deferred");
        linkEdges();
        traceStartup("navigation links built");

        buildHud();
        traceStartup("HUD built");
        launch = new FrameLayout(this);
        launch.setBackgroundColor(0xFF050403);
        launch.setVisibility(View.GONE);
        root.addView(launch, match());
        buildAlert();
        traceStartup("alert built");
        scan = new View(this);
        scan.setBackground(Backdrop.scanlines(getResources(), 0x30000000));
        root.addView(scan, match());

        if (!favViews.isEmpty()) favViews.get(0).requestFocus();
        traceStartup("build complete; Main view is static");
        scheduleAppVisualPreparation();
    }

    private Set<String> userHiddenApps() {
    	return new HashSet<>(prefs.getStringSet("hidden_apps", Collections.emptySet()));
    }
    
    private void setAppHidden(String pkg, boolean hidden) {
    	Set<String> apps = userHiddenApps();
    	if (hidden) {
    		apps.add(pkg);
    	} else {
    		apps.remove(pkg);
    	}
    	prefs.edit().putStringSet("hidden_apps", apps).apply();
    }


    private List<App> loadApps() {
        PackageManager pm = getPackageManager();
        Intent probe = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LEANBACK_LAUNCHER);
        List<App> out = new ArrayList<>();
        List<String> hidden = Arrays.asList(Kido.HIDDEN);
        Set<String> userHidden = userHiddenApps();
        Set<String> seenPackages = new HashSet<>();

        long queryStartedAt = SystemClock.elapsedRealtime();
        List<ResolveInfo> launchable = pm.queryIntentActivities(probe, 0);
        traceStartupDuration("app discovery query (" + launchable.size() + " results)", queryStartedAt);

        long launchIntentsStartedAt = SystemClock.elapsedRealtime();
        int launchIntentCount = 0;
        long appMetadataStartedAt = 0L;
        for (ResolveInfo ri : launchable) {
            String pkg = ri.activityInfo.packageName;
            if (pkg.equals(getPackageName()) || hidden.contains(pkg) || userHidden.contains(pkg)
                    || seenPackages.contains(pkg)) continue;
            Intent i = pm.getLeanbackLaunchIntentForPackage(pkg);
            if (i == null) continue;
            seenPackages.add(pkg);
            launchIntentCount++;

            if (appMetadataStartedAt == 0L) appMetadataStartedAt = SystemClock.elapsedRealtime();
            String label = String.valueOf(ri.loadLabel(pm));
            Kido.Look basic = new Kido.Look(label, Kido.Cat.APP.kanji,
                    getString(Kido.Cat.APP.label), Kido.Cat.APP.color, 0);
            App app = new App(pkg, label, ri, basic, i);
            app.customName = prefs.getString("app_name:" + pkg, null);
            out.add(app);
        }
        traceStartupDuration("app launch-intent lookups (" + launchIntentCount + ")", launchIntentsStartedAt);        if (appMetadataStartedAt != 0L) {
            traceStartupDuration("app labels, metadata and saved names (" + out.size() + ")", appMetadataStartedAt);
        }

        long sortStartedAt = SystemClock.elapsedRealtime();
        Collections.sort(out, (a, b) -> a.label.compareToIgnoreCase(b.label));
        traceStartupDuration("app list sort (" + out.size() + ")", sortStartedAt);
        return out;
    }

    /**
     * Wait until the rebuilt main board reaches pre-draw, then give it four actual display frames
     * before starting non-essential app artwork preparation.
     */
    private void scheduleAppVisualPreparation() {
        if (deferredApps.isEmpty()) return;
        final int generation = appVisualGeneration;
        root.getViewTreeObserver().addOnPreDrawListener(new android.view.ViewTreeObserver.OnPreDrawListener() {
            @Override
            public boolean onPreDraw() {
                android.view.ViewTreeObserver observer = root.getViewTreeObserver();
                if (observer.isAlive()) observer.removeOnPreDrawListener(this);
                if (generation != appVisualGeneration || isFinishing() || isDestroyed()) return true;
                final android.view.Choreographer choreographer = android.view.Choreographer.getInstance();
                choreographer.postFrameCallback(new android.view.Choreographer.FrameCallback() {
                    private int frames;

                    @Override
                    public void doFrame(long frameTimeNanos) {
                        if (generation != appVisualGeneration || isFinishing() || isDestroyed()) return;
                        if (++frames >= 5) startAppVisualPreparation(generation);
                        else choreographer.postFrameCallback(this);
                    }
                });
                return true;
            }
        });
    }

    private void cancelAppVisualPreparation() {
        appVisualGeneration++;
        if (appVisualThread != null) {
            appVisualThread.interrupt();
            appVisualThread = null;
        }
    }

    /** App category and emblem metadata are prepared off the UI thread; Apps-view indicators use category pastels. */
    private void startAppVisualPreparation(final int generation) {
        if (generation != appVisualGeneration || deferredApps.isEmpty()) return;
        final List<App> targets = new ArrayList<>(deferredApps);
        appVisualThread = new Thread(() -> {
            android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND);
            for (App app : targets) {
                if (Thread.currentThread().isInterrupted() || generation != appVisualGeneration) return;
                Kido.Look prepared = Kido.lookForApp(this, app.resolveInfo, app.pkg, app.label);
                if (Thread.currentThread().isInterrupted() || generation != appVisualGeneration) return;
                app.look = prepared;
                handler.post(() -> {
                    if (generation != appVisualGeneration) return;
                    appVisualsDirty = true;
                    if (zone == 1) applyPreparedAppLooks();
                });
                Thread.yield();
            }
        }, "Kido-AppVisuals");
        appVisualThread.start();
    }

    /** Apply completed metadata only while the Apps sector is active, keeping main navigation untouched. */
    private void applyPreparedAppLooks() {
        if (!appVisualsDirty) return;
        for (int i = 0; i < netApps.size() && i < hexViews.size(); i++) {
            App app = netApps.get(i);
            HexView hex = hexViews.get(i);
            if (hex.look == app.look) continue;
            hex.setLook(app.look);
            if (i < linkRows.size()) {
                linkRows.get(i).setText("  CH." + app.ch + " " + app.displayName().toUpperCase(Locale.ROOT));
            }
        }
        appVisualsDirty = false;
        View current = getCurrentFocus();
        if (current != null && current.getTag() instanceof Item) {
            Item item = (Item) current.getTag();
            if (item.zone == 1 && item.app != null) {
                App app = item.app;
                setStatus(app.look.kanji, app.look.category,
                        app.displayName().toUpperCase(Locale.ROOT) + " // CH." + app.ch,
                        str(R.string.ready), app.look.glow);
                scrollLinkList(app);
                detailHead.setText(str(R.string.link_ok, app.ch));
            }
        }
    }

    private FrameLayout zone(int index) {
        FrameLayout z = new FrameLayout(this);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(Kido.px(1920), Kido.px(1080));
        lp.leftMargin = Kido.px(ZONES[index][0]);
        lp.topMargin = Kido.px(ZONES[index][1]);
        board.addView(z, lp);
        int sector = index + 1 + (index >= 2 ? 1 : 0);
        addSectionChrome(z, ZONES[index][1], ZONE_KANJI[index], str(ZONE_TITLES[index]), sector, index);
        return z;
    }

    /** Shared section frame, accent, ruler and heading used by the standard zones and Radio. */
    private void addSectionChrome(FrameLayout target, int boardY, String kanji,
            String titleText, int sector, int zoneIndex) {
        TraceView frame = new TraceView(this);
        place(target, frame, 30, 432, 1840, 608);
        View accent = new View(this);
        accent.setBackground(new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
                new int[]{Kido.withAlpha(Kido.LIME, 0.55f), Kido.withAlpha(Kido.AMBER, 0.5f), Kido.withAlpha(Kido.RED, 0.55f)}));
        accent.setPivotX(0);
        place(target, accent, 30, 344, 1500, 8);
        place(target, new RulerView(this, boardY + 440), 36, 446, 64, 580);

        if (zoneIndex >= 0) {
            zoneFrames[zoneIndex] = frame;
            zoneAccents[zoneIndex] = accent;
            if (zoneIndex != 1) {
                GlowView g = new GlowView(this, Kido.px(44), false);
                g.setAlpha(0f);
                place(target, g, 0, 0, 10, 10);
                zoneGlow[zoneIndex] = g;
            }
        } else {
            radioFrame = frame;
            radioAccent = accent;
        }

        LinearLayout title = row();
        title.addView(text(kanji, Kido.mincho, 46, Kido.AMBER, 0));
        title.addView(gap(18));
        title.addView(text(titleText, Kido.condBold, 30, Kido.INK, 0.14f));
        title.addView(gap(14));
        title.addView(text(String.format(Locale.ROOT, "SEC-%02d", sector), Kido.mono, 22, Kido.DIM, 0));
        place(target, title, 120, 360, -1, -1);
    }

    private void buildMain(FrameLayout z, List<App> favs) {
        long startedAt = SystemClock.elapsedRealtime();
        TextView tag = counter(0, str(R.string.favorites_count), favs.size());
        traceStartupDuration("main counter", startedAt);
        tag.setGravity(Gravity.END);
        place(z, tag, 1100, 376, 700, -1);

        long cardsStartedAt = SystemClock.elapsedRealtime();
        for (int i = 0; i < favs.size(); i++) {
            View card = card(favs.get(i));
            place(z, card, 122 + i * 340, 452, 316, 372);
            favViews.add(card);
        }
        traceStartupDuration("main favourite cards (" + favs.size() + ")", cardsStartedAt);

        long readoutStartedAt = SystemClock.elapsedRealtime();
        LinearLayout read = row();
        read.setBackground(box(Kido.PANEL, Kido.LINE, 2));
        read.setPadding(Kido.px(28), 0, Kido.px(28), 0);
        read.setGravity(Gravity.CENTER_VERTICAL);
        read.addView(text("CH ", Kido.mono, 25, Kido.DIM, 0));
        readCh = text("01", Kido.mono, 25, Kido.INK, 0);
        read.addView(readCh);
        read.addView(gap(46));
        read.addView(text("WI-FI ", Kido.mono, 25, Kido.DIM, 0));
        readPills = new PillsView(this, 20);
        read.addView(readPills, new LinearLayout.LayoutParams(Kido.px(300), Kido.px(26)));
        read.addView(gap(46));
        read.addView(text(str(R.string.read_updated) + " ", Kido.mono, 25, Kido.DIM, 0));
        readUpdated = text("", Kido.mono, 25, Kido.INK, 0);
        read.addView(readUpdated);
        read.addView(gap(46));
        read.addView(text(str(R.string.read_link) + " ", Kido.mono, 25, Kido.DIM, 0));
        readLink = text("", Kido.mono, 25, Kido.GREEN, 0);
        read.addView(readLink);
        read.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1f));
        read.addView(text("OK ", Kido.mono, 25, Kido.DIM, 0));
        readName = text("", Kido.mono, 25, Kido.INK, 0);
        read.addView(readName);
        place(z, read, 122, 880, 1676, 74);

        place(z, text("▼ 設定 SYSTEM", Kido.condBold, 26, Kido.DIM, 0.14f), 122, 966, -1, -1);
        place(z, hint(), 560, 970, 800, -1);
        TextView right = text("▶ " + "アプリ " + str(R.string.zone_apps_tab), Kido.condBold, 26, Kido.DIM, 0.14f);
        right.setGravity(Gravity.END);
        place(z, right, 1300, 966, 500, -1);
        traceStartupDuration("main readout and navigation hints", readoutStartedAt);
    }

    private View card(App app) {
        long cardStartedAt = SystemClock.elapsedRealtime();
        FrameLayout c = new FrameLayout(this);
        c.setFocusable(true);
        c.setClickable(true);
        GradientDrawable bg = box(Kido.PANEL, Kido.LINE, 2);
        c.setBackground(bg);
        TextView code = text("CH." + app.ch, Kido.mono, 26, Kido.DIM, 0);
        place(c, code, 24, 20, -1, -1);
        LinearLayout cat = row();
        cat.setGravity(Gravity.BOTTOM);
        TextView kanji = text(app.look.kanji, Kido.mincho, 30, Kido.INK, 0);
        TextView en = text(app.look.category, Kido.condBold, 20, Kido.INK, 0.14f);
        cat.addView(kanji);
        cat.addView(gap(8));
        cat.addView(en);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(-2, -2, Gravity.END | Gravity.TOP);
        lp.topMargin = Kido.px(18);
        lp.rightMargin = Kido.px(24);
        c.addView(cat, lp);
        // Long category names (REPRODUCTOR, HERRAMIENTAS) shrink a little so they never run into the channel code.
        float room = Kido.px(316 - 24 - 24 - 12 - 8) - code.getPaint().measureText(code.getText().toString())
                - kanji.getPaint().measureText(app.look.kanji);
        fitLine(en, (int) room);
        TextView name = text(app.displayName().toUpperCase(Locale.ROOT), Kido.mincho, 50, Kido.CREAM, 0);
        final ImageView emblem = app.look.emblem != 0 ? new ImageView(this) : null;
        if (emblem != null) {
            // A themed emblem fills the middle of the card in the theme's color, with the name on one line under it.
            emblem.setImageResource(app.look.emblem);
            emblem.setScaleType(ImageView.ScaleType.FIT_CENTER);
            emblem.setImageTintList(ColorStateList.valueOf(Kido.AMBER));
            place(c, emblem, 24, 66, 268, 136);
            name.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, Kido.px(40));
            name.setSingleLine(true);
            fitLine(name, Kido.px(268));
            place(c, name, 24, 214, 268, -1);
        } else {
            fitWords(name, Kido.px(268));
            name.setGravity(Gravity.BOTTOM);
            name.setMaxLines(2);
            name.setLineSpacing(0, 0.92f);
            place(c, name, 24, 110, 268, 180);
        }
        GlowView stripe = new GlowView(this, Kido.px(14), false);
        stripe.setColor(app.look.glow);
        place(c, stripe, 10, 286, 296, 38);
        TextView ready = text(str(R.string.ready), Kido.mono, 22, Kido.DIM, 0);
        place(c, ready, 24, 326, -1, -1);
        TextView ads = text(str(R.string.ads), Kido.mono, 22, Kido.DIM, 0);
        ads.setGravity(Gravity.END);
        place(c, ads, 160, 326, 132, -1);

        c.setTag(new Item(0, app, -1));
        c.setOnClickListener(v -> launch(app));
        c.setOnLongClickListener(v -> {
            openMenu(v, app, true);
            return true;
        });
        c.setOnFocusChangeListener((v, has) -> {
            bg.setColor(has ? Kido.ORANGE : Kido.PANEL);
            bg.setStroke(Kido.px(has ? 3 : 2), has ? Kido.FOCUS_RIM : Kido.LINE);
            int t = has ? Kido.DARK_TEXT : 0;
            code.setTextColor(has ? 0xFF1A0D00 : Kido.DIM);
            kanji.setTextColor(has ? t : Kido.INK);
            en.setTextColor(has ? t : Kido.INK);
            name.setTextColor(has ? t : Kido.CREAM);
            if (emblem != null) emblem.setImageTintList(ColorStateList.valueOf(has ? t : Kido.AMBER));
            stripe.setColor(has ? 0xFF120800 : app.look.glow);
            stripe.setGlowing(!has);
            ready.setTextColor(has ? 0xFF1A0D00 : Kido.DIM);
            ads.setTextColor(has ? 0xFF1A0D00 : Kido.DIM);
            v.animate().translationY(has ? -Kido.px(12) : 0).setDuration(300).setInterpolator(snap).start();
            if (has) focused(v);
        });
        traceStartupDuration("main card [" + app.label + "]", cardStartedAt);
        return c;
    }

    private void buildNetwork(FrameLayout z, List<App> rest) {
        TextView tag = counter(1, str(R.string.channels_count), rest.size());
        tag.setGravity(Gravity.END);
        place(z, tag, 1100, 376, 700, -1);

        int i = 0, rowIndex = 0;
        while (i < rest.size()) {
            int perRow = rowIndex % 2 == 0 ? 5 : 4;
            for (int c = 0; c < perRow && i < rest.size(); c++, i++) {
                App app = rest.get(i);
                HexView hex = new HexView(this, app.look, "CH." + app.ch);
                hex.setDisplayName(app.displayName());
                hex.setTag(new Item(1, app, rowIndex));
                hex.setOnClickListener(v -> launch(app));
                hex.setOnLongClickListener(v -> {
                    openMenu(v, app, false);
                    return true;
                });
                hex.setOnFocusChangeListener((v, has) -> { if (has) focused(v); });
                float x = 150 + c * 246 + (rowIndex % 2 == 1 ? 123 : 0);
                float y = 452 + rowIndex * 214;
                place(z, hex, x, y, 232, 266);
                hexViews.add(hex);
                netApps.add(app);
            }
            rowIndex++;
        }

        hiveMore = text("", Kido.condBold, 26, Kido.DIM, 0.14f);
        hiveMore.setGravity(Gravity.END);
        place(z, hiveMore, 900, 966, 500, -1);
        scrollHive(0, false);

        // Link status panel: every channel in the honeycomb, plus a detail block for the focused one.
        FrameLayout panel = new FrameLayout(this);
        panel.setBackground(box(Kido.PANEL, Kido.LINE, 2));
        LinearLayout head = row();
        head.setGravity(Gravity.BOTTOM);
        head.addView(text("回線", Kido.mincho, 28, Kido.AMBER, 0));
        head.addView(gap(10));
        head.addView(text(str(R.string.link_status), Kido.condBold, 26, Kido.AMBER, 0.14f));
        place(panel, head, 26, 22, -1, -1);
        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        for (App app : netApps) {
            TextView r = text("  CH." + app.ch + " " + app.displayName().toUpperCase(Locale.ROOT), Kido.mono, 22, Kido.DIM, 0);
            r.setSingleLine(true);
            r.setEllipsize(TextUtils.TruncateAt.END);
            r.setTag(app);
            list.addView(r);
            linkRows.add(r);
        }
        // The list scrolls inside a fixed window so the focused channel is never the clipped last line.
        // A ScrollView only to measure the list at full height and clip it; it never takes focus or scrolls itself.
        linkBox = new android.widget.ScrollView(this);
        linkBox.setFocusable(false);
        linkBox.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);
        linkBox.setVerticalScrollBarEnabled(false);
        linkBox.setOverScrollMode(View.OVER_SCROLL_NEVER);
        linkBox.addView(list, new FrameLayout.LayoutParams(-1, -2));
        linkList = list;
        linkTop = 0;
        place(panel, linkBox, 26, 70, 318, 290);
        View sep = new View(this);
        sep.setBackgroundColor(Kido.LINE);
        place(panel, sep, 0, 370, 370, 2);
        TextView rx = text("受信", Kido.mincho, 44, Kido.AMBER, 0);
        place(panel, rx, 22, 398, -1, -1);
        detailHead = text("", Kido.mono, 19, Kido.DIM, 0);
        place(panel, detailHead, 130, 392, 220, -1);
        detailPills = new PillsView(this, 20);
        place(panel, detailPills, 130, 424, 210, 18);
        detailRate = text("", Kido.mono, 19, Kido.DIM, 0);
        place(panel, detailRate, 130, 452, 220, -1);
        place(z, panel, 1430, 452, 370, 500);

        place(z, text("◀ 主要 " + str(R.string.zone_main_tab), Kido.condBold, 26, Kido.DIM, 0.14f), 122, 966, -1, -1);
        // Centered under the honeycomb rather than the screen, so it stays clear of the "more channels" note.
        place(z, hint(), 365, 970, 800, -1);
    }

    private void buildSystem(FrameLayout z) {
        final long systemStartedAt = SystemClock.elapsedRealtime();
        android.util.Log.d("KidoStartup", "system profiling started");
        List<String[]> entries = new ArrayList<>();      // {label, number, meta-left, meta-right, inputId}
        long stageStartedAt = SystemClock.elapsedRealtime();
        TvInputManager tim = (TvInputManager) getSystemService(TV_INPUT_SERVICE);
        traceStartupDuration("system TV input manager lookup", stageStartedAt);
        if (tim != null) {
            stageStartedAt = SystemClock.elapsedRealtime();
            List<TvInputInfo> inputs = new ArrayList<>();
            List<String> hdmiIds = new ArrayList<>();
            List<TvInputInfo> firstInputList = tim.getTvInputList();
            traceStartupDuration("system TV input list query #1 (" + firstInputList.size() + ")", stageStartedAt);
            stageStartedAt = SystemClock.elapsedRealtime();
            for (TvInputInfo info : firstInputList) {
                if (info.isPassthroughInput() && info.getType() == TvInputInfo.TYPE_HDMI) hdmiIds.add(info.getId());
            }
            traceStartupDuration("system HDMI port ID collection (" + hdmiIds.size() + ")", stageStartedAt);
            // An HDMI-CEC device (a console, a player) is its own input whose parent is the HDMI port it is
            // plugged into. Only the ports become boxes; the devices name them.
            stageStartedAt = SystemClock.elapsedRealtime();
            for (TvInputInfo info : firstInputList) {
                if (!info.isPassthroughInput() || info.getType() != TvInputInfo.TYPE_HDMI) continue;
                String parent = info.getParentId();
                if (parent == null || !hdmiIds.contains(parent)) inputs.add(info);
            }
            traceStartupDuration("system HDMI input filtering (" + inputs.size() + ")", stageStartedAt);
            // Use the physical port number embedded in the TV-provided label, not list order.
            Collections.sort(inputs, (a, b) -> Integer.compare(
                    hdmiPortNumber(nameOf(a, true), Integer.MAX_VALUE),
                    hdmiPortNumber(nameOf(b, true), Integer.MAX_VALUE)));
            int port = 1;
            for (TvInputInfo info : inputs) {
                long inputStartedAt = SystemClock.elapsedRealtime();
                String tvPortLabel = nameOf(info, true);
                int physicalPort = hdmiPortNumber(tvPortLabel, port);
                String label = "HDMI " + physicalPort;
                String arcType = tvPortLabel != null && tvPortLabel.contains("EARC") ? "eARC"
                        : tvPortLabel != null && tvPortLabel.contains("ARC") ? "ARC" : null;
                stageStartedAt = SystemClock.elapsedRealtime();
                String cec = cecDeviceOn(tim, info.getId());
                long cecLookupMs = SystemClock.elapsedRealtime() - stageStartedAt;
                boolean linked = tim.getInputState(info.getId()) == TvInputManager.INPUT_STATE_CONNECTED
                        || cec != null;
                inputPortLabel.put(info.getId(), label);
                inputPortNo.put(info.getId(), physicalPort);
                if (arcType != null) inputArcType.put(info.getId(), arcType);
                cecSeen.put(info.getId(), cec);
                entries.add(new String[]{label, String.valueOf(physicalPort), str(R.string.port_n, physicalPort),
                        str(linked ? R.string.linked : R.string.empty), info.getId()});
                android.util.Log.d("KidoStartup", "system HDMI [" + label + "] CEC lookup " + cecLookupMs
                        + "ms, total " + (SystemClock.elapsedRealtime() - inputStartedAt) + "ms");
                port++;
            }
            traceStartup("system HDMI entries prepared: " + inputs.size());
        } else {
            android.util.Log.d("KidoStartup", "system TV input manager unavailable");
        }
        inputCount = entries.size();
        entries.add(new String[]{"WI-FI", "", str(R.string.wifi_home), str(R.string.wifi_network), null});
        entries.add(new String[]{str(R.string.settings), "", str(R.string.settings_system), str(R.string.settings_config), null});
        traceStartup("system entries prepared: " + entries.size() + " cards, " + inputCount + " HDMI");

        stageStartedAt = SystemClock.elapsedRealtime();
        TextView tag = counter(2, str(R.string.inputs_count), inputCount);
        tag.setGravity(Gravity.END);
        place(z, tag, 1100, 376, 700, -1);
        traceStartupDuration("system input counter", stageStartedAt);

        int n = entries.size();
        float w = Math.min(316, (1676 - 24f * (n - 1)) / n);
        stageStartedAt = SystemClock.elapsedRealtime();
        for (int i = 0; i < n; i++) {
            long cardStartedAt = SystemClock.elapsedRealtime();
            String[] e = entries.get(i);
            boolean isInput = i < inputCount;
            String jp = isInput ? "入力" : i == inputCount ? "無線" : "設定";
            String kanji = isInput ? "入力" : i == inputCount ? "通信" : "設定";
            String en = isInput ? str(R.string.input) : i == inputCount ? str(R.string.wireless) : str(R.string.settings);
            FrameLayout box = new FrameLayout(this);
            box.setFocusable(true);
            box.setClickable(true);
            GradientDrawable bg = box(Kido.PANEL, Kido.LINE, 2);
            box.setBackground(bg);
            TextView k = text(jp, Kido.mincho, 54, Kido.AMBER, 0);
            place(box, k, 24, 18, -1, -1);
            TextView label = text(e[0], Kido.condBold, 30, Kido.CREAM, 0.12f);
            label.setSingleLine(true);
            inputNameWidth = Kido.px(w - 170);
            fitLine(label, isInput ? inputNameWidth : Kido.px(w - 40));
            place(box, label, 24, 90, (int) w - 40, -1);
            TextView num = text(e[1], Kido.condBold, 150, Kido.GREEN, 0);
            num.setShadowLayer(Kido.px(18), 0, 0, Kido.withAlpha(Kido.GREEN, 0.55f));
            num.setGravity(Gravity.END);
            place(box, num, (int) w - 140, 0, 116, -1);
            SysIconView icon = new SysIconView(this,
                    isInput ? SysIconView.PORT : i == inputCount ? SysIconView.WIFI : SysIconView.GEAR);
            place(box, icon, 24, 158, (int) w - 48, 114);
            TextView ml = text(e[2], Kido.mono, 21, Kido.DIM, 0);
            place(box, ml, 24, 288, -1, -1);
            TextView mr = text(e[3], Kido.mono, 21, Kido.DIM, 0);
            mr.setGravity(Gravity.END);
            place(box, mr, (int) w / 2, 288, (int) w / 2 - 24, -1);

            final String inputId = e[4];
            final int idx = i;
            String[] status = {kanji, en, e[0] + " // " + e[2], e[3], inputId};
            if (inputId != null) {
                inputMeta.put(inputId, mr);
                inputLabels.put(inputId, e[0]);
                inputNameViews.put(inputId, label);
                inputPortViews.put(inputId, ml);
                inputStatus.put(inputId, status);
            }
            if (i == inputCount + 1) box.setOnLongClickListener(v -> {
                settingsMenu(v);
                return true;
            });
            box.setTag(new Item(2, null, -1, status));
            box.setOnClickListener(v -> {
                if (inputId != null) openInput(inputId, e[0]);
                else if (idx == inputCount) openSystem(Settings.ACTION_WIFI_SETTINGS, "無線", str(R.string.opening_wifi));
                else openSystem(Settings.ACTION_SETTINGS, "設定", str(R.string.opening_settings));
            });
            box.setOnFocusChangeListener((v, has) -> {
                bg.setColor(has ? Kido.GREEN : Kido.PANEL);
                bg.setStroke(Kido.px(has ? 3 : 2), has ? Kido.FOCUS_RIM : Kido.LINE);
                int t = 0xFF021A0A;
                k.setTextColor(has ? t : Kido.AMBER);
                label.setTextColor(has ? t : Kido.CREAM);
                num.setTextColor(has ? t : Kido.GREEN);
                num.setShadowLayer(has ? 0 : Kido.px(18), 0, 0, Kido.withAlpha(Kido.GREEN, 0.55f));
                icon.setColor(has ? t : Kido.AMBER);
                ml.setTextColor(has ? t : Kido.DIM);
                mr.setTextColor(has ? t : Kido.DIM);
                v.animate().translationY(has ? -Kido.px(12) : 0).setDuration(300).setInterpolator(snap)
                        .withEndAction(() -> {
                            if (has && idx == n - 1 && v.hasFocus()) scheduleTimelineViewPreparation();
                        }).start();
                if (has) focused(v);
            });
            place(z, box, 122 + i * (w + 24), 452, w, 330);
            sysViews.add(box);
            android.util.Log.d("KidoStartup", "system card [" + e[0] + "] construction took "
                    + (SystemClock.elapsedRealtime() - cardStartedAt) + "ms");
        }
        traceStartupDuration("system cards construction (" + n + ")", stageStartedAt);

        stageStartedAt = SystemClock.elapsedRealtime();
        LinearLayout strip = row();
        strip.setGravity(Gravity.CENTER_VERTICAL);
        strip.setBackground(box(Kido.PANEL, Kido.LINE, 2));
        strip.setPadding(Kido.px(28), 0, Kido.px(28), 0);
        toast = text("待機中   " + str(R.string.system_hint), Kido.mono, 25, Kido.INK, 0);
        toast.setSingleLine(true);
        toast.setEllipsize(TextUtils.TruncateAt.END);
        strip.addView(toast, new LinearLayout.LayoutParams(0, -2, 1f));
        strip.addView(text("OK ", Kido.mono, 25, Kido.DIM, 0));
        systemOkDescription = text("", Kido.mono, 25, Kido.INK, 0);
        systemOkDescription.setSingleLine(true);
        systemOkDescription.setGravity(Gravity.END);
        strip.addView(systemOkDescription);
        place(z, strip, 122, 830, 1676, 74);
        place(z, text("▲ 主要 " + str(R.string.zone_main_tab), Kido.condBold, 26, Kido.DIM, 0.14f), 122, 966, -1, -1);
        TextView audioHint = text("▼ 放送  RADIO       ▶ 事象  EVENTS", Kido.condBold, 26, Kido.DIM, 0.14f);        audioHint.setGravity(Gravity.END);
        place(z, audioHint, 122, 966, 1676, 34);
        traceStartupDuration("system footer and navigation hints", stageStartedAt);
        traceStartupDuration("system view total", systemStartedAt);
        scheduleCalendarDataPreload();
    }

    private void updateMetroStatus() {
        if (metroView == null) return;
        MetroView.Station station = metroView.getSelectedStation();
        String line = metroView.getLineName();
        int color = metroView.getLineColor();
        setStatus(metroView.getLineKanji(), line, station != null ? station.name.toUpperCase(Locale.ROOT) : "METRO DATA UNAVAILABLE",
                station != null ? String.format(Locale.ROOT, "%02d / %02d", station.number, metroView.getSelectedCount()) : "OFFLINE", color);
    }

    /** Adds invisible focus targets so directional navigation works before these rooms are built. */
    private void createLazyZoneAnchors() {
        metroAnchor = lazyZoneAnchor(METRO_X, METRO_Y, this::ensureMetroView);
        calendarAnchor = lazyZoneAnchor(CALENDAR_X, CALENDAR_Y, this::ensureCalendarView);
        radioAnchor = lazyZoneAnchor(RADIO_X, RADIO_Y, this::ensureRadioView);
        timelineAnchor = lazyZoneAnchor(TIMELINE_X, TIMELINE_Y, this::ensureTimelineView);
    }

    private View lazyZoneAnchor(int x, int y, Runnable buildOnFocus) {
        View anchor = new View(this);
        anchor.setId(View.generateViewId());
        anchor.setFocusable(true);
        anchor.setFocusableInTouchMode(true);
        FrameLayout.LayoutParams room = new FrameLayout.LayoutParams(Kido.px(1920), Kido.px(1080));
        room.leftMargin = Kido.px(x);
        room.topMargin = Kido.px(y);
        board.addView(anchor, room);
        anchor.setOnFocusChangeListener((view, hasFocus) -> {
            if (hasFocus) buildOnFocus.run();
        });
        return anchor;
    }

    private void ensureMetroView() {
        if (metroView == null) buildMetroView();
        metroView.requestFocus();
    }

    private void ensureCalendarView() {
        if (calendarView == null) buildCalendar();
        calendarView.requestInitialFocus();
    }

    private void ensureTimelineView() {
        if (timelineView == null) buildTimeline();
        timelineView.requestFocus();
    }

    private void ensureRadioView() {
        if (radioView == null) buildRadioView();
        radioView.requestInitialFocus();
    }

    private void scheduleTimelineViewPreparation() {
        if (timelinePreparationRequested) return;
        timelinePreparationRequested = true;
        root.postOnAnimation(() -> {
            if (!timelinePreparationRequested || isFinishing() || isDestroyed() || board == null) return;
            long startedAt = SystemClock.elapsedRealtime();
            if (timelineView == null) buildTimeline();
            traceStartupDuration("timeline view preloaded after System Settings focus", startedAt);
        });
    }

    private void scheduleCalendarDataPreload() {
        if (calendarDataPreloadRequested) return;
        calendarDataPreloadRequested = true;
        final int generation = ++calendarDataPreloadGeneration;
        root.postDelayed(() -> {
            if (generation != calendarDataPreloadGeneration || isFinishing() || isDestroyed() || board == null) return;
            long startedAt = SystemClock.elapsedRealtime();
            CalendarView.preloadTodayEvents(this);
            traceStartupDuration("calendar day data preloaded after System render", startedAt);
        }, 48);
    }

    private void scheduleCalendarViewPreparation() {
        if (calendarPreparationRequested) return;
        calendarPreparationRequested = true;
        root.postOnAnimation(() -> {
            if (!calendarPreparationRequested || isFinishing() || isDestroyed() || board == null) return;
            long startedAt = SystemClock.elapsedRealtime();
            if (calendarView == null) buildCalendar();
            traceStartupDuration("calendar view preloaded after Timeline intro", startedAt);
        });
    }

    private void buildMetroView() {
        int anchorId = metroAnchor != null ? metroAnchor.getId() : View.generateViewId();
        if (metroAnchor != null) board.removeView(metroAnchor);
        metroAnchor = null;
        metroView = new MetroView(this);
        metroView.setId(anchorId);
        FrameLayout.LayoutParams room = new FrameLayout.LayoutParams(Kido.px(1920), Kido.px(1080));
        room.leftMargin = Kido.px(METRO_X);
        room.topMargin = Kido.px(METRO_Y);
        board.addView(metroView, room);
        metroView.setOnFocusChangeListener((view, hasFocus) -> {
            if (!hasFocus) return;
            boolean byKey = SystemClock.uptimeMillis() - lastKeyAt < 400;
            if (zone != 6) {
                if (byKey) beeps.section();
                moveTo(6);
            }
        });
        linkEdges();
        traceStartup("metro view built on first visit");
    }

    private void buildCalendar() {
        long creationStartedAt = SystemClock.elapsedRealtime();
        android.util.Log.d("KidoCalendar", "Calendar view creation START at +"
                + (creationStartedAt - startupStartedAt) + "ms");

        int anchorId = calendarAnchor != null ? calendarAnchor.getId() : View.generateViewId();
        if (calendarAnchor != null) board.removeView(calendarAnchor);
        calendarAnchor = null;
        calendarView = new CalendarView(this);
        calendarView.setId(anchorId);
        FrameLayout.LayoutParams room = new FrameLayout.LayoutParams(Kido.px(1920), Kido.px(1080));
        room.leftMargin = Kido.px(CALENDAR_X);
        room.topMargin = Kido.px(CALENDAR_Y);
        board.addView(calendarView, room);
        calendarView.setOnMonthChangedListener(this::updateCalendarPlate);
        calendarView.setOnSectionFocusListener(() -> {
            long callbackStartedAt = SystemClock.elapsedRealtimeNanos();
            boolean initial = !calendarPlateInitialized;
            long hudStartedAt = SystemClock.elapsedRealtimeNanos();
            updateCalendarPlate(calendarView.getDisplayedMonth(), calendarPlateInitialized);
            long hudDuration = SystemClock.elapsedRealtimeNanos() - hudStartedAt;
            calendarPlateInitialized = true;
            boolean byKey = SystemClock.uptimeMillis() - lastKeyAt < 400;
            long navigationDuration = 0;
            if (zone != 4) {
                if (byKey) beeps.section();
                long navigationStartedAt = SystemClock.elapsedRealtimeNanos();
                moveTo(4);
                navigationDuration = SystemClock.elapsedRealtimeNanos() - navigationStartedAt;
            }
            if (initial) {
                android.util.Log.d("KidoCalendar", "[FOCUS] activity callback HUD="
                        + (hudDuration / 1_000_000f) + "ms navigation="
                        + (navigationDuration / 1_000_000f) + "ms total="
                        + ((SystemClock.elapsedRealtimeNanos() - callbackStartedAt) / 1_000_000f) + "ms");
            }
        });
        linkEdges();
        traceStartup("calendar view built on first visit");
        long creationFinishedAt = SystemClock.elapsedRealtime();
        android.util.Log.d("KidoCalendar", "Calendar view creation END at +"
                + (creationFinishedAt - startupStartedAt) + "ms; duration="
                + (creationFinishedAt - creationStartedAt) + "ms");
    }

    private void buildRadioView() {
        int anchorId = radioAnchor != null ? radioAnchor.getId() : View.generateViewId();
        if (radioAnchor != null) board.removeView(radioAnchor);
        radioAnchor = null;
        radioView = new RadioView(this);
        radioView.setId(anchorId);
        addSectionChrome(radioView, RADIO_Y, "放送", "FREQUENCY MODULATOR", 8, -1);
        FrameLayout.LayoutParams room = new FrameLayout.LayoutParams(Kido.px(1920), Kido.px(1080));
        room.leftMargin = Kido.px(RADIO_X);
        room.topMargin = Kido.px(RADIO_Y);
        board.addView(radioView, room);
        radioView.setStatusListener(this::setStatus);
        radioView.setOnSectionFocusListener(() -> {
            radioLandedAt = SystemClock.uptimeMillis();
            boolean byKey = SystemClock.uptimeMillis() - lastKeyAt < 400;
            if (zone != 7) {
                if (byKey) beeps.section();
                moveTo(7);
            }
        });
        linkEdges();
        traceStartup("radio view built on first visit");
    }

    private void buildTimeline() {
        int anchorId = timelineAnchor != null ? timelineAnchor.getId() : View.generateViewId();
        if (timelineAnchor != null) board.removeView(timelineAnchor);
        timelineAnchor = null;
        timelineView = new TimelineView(this);
        timelineView.setId(anchorId);
        FrameLayout.LayoutParams room = new FrameLayout.LayoutParams(Kido.px(1920), Kido.px(1080));
        room.leftMargin = Kido.px(TIMELINE_X);
        room.topMargin = Kido.px(TIMELINE_Y);
        board.addView(timelineView, room);
        timelineView.setOnFocusChangeListener((view, hasFocus) -> {
            if (!hasFocus) return;
            boolean byKey = SystemClock.uptimeMillis() - lastKeyAt < 400;
            if (zone != 5) {
                if (byKey) beeps.section();
                moveTo(5);
            }
        });
        linkEdges();
        traceStartup("timeline view built on first visit");
    }

    /** Explicit moves at section edges, so the remote always lands where the arrows on screen point. */
    /**
     * Connects focusable controls only within their own room. Room-to-room movement is
     * resolved centrally from the room map by navigateAdjacentRoom().
     */
    private void linkEdges() {
        for (View v : favViews) v.setId(View.generateViewId());
        for (View v : hexViews) v.setId(View.generateViewId());
        for (View v : sysViews) v.setId(View.generateViewId());

        for (int i = 0; i < favViews.size(); i++) {
            View card = favViews.get(i);
            card.setNextFocusUpId(card.getId());
            if (i == 0) card.setNextFocusLeftId(card.getId());
            if (i == favViews.size() - 1) card.setNextFocusRightId(card.getId());
            card.setNextFocusDownId(card.getId());
        }

        for (int i = 0; i < hexViews.size(); i++) {
            HexView hex = hexViews.get(i);
            int row = ((Item) hex.getTag()).row;
            boolean rowStart = i == 0 || ((Item) hexViews.get(i - 1).getTag()).row != row;
            boolean rowEnd = i == hexViews.size() - 1
                    || ((Item) hexViews.get(i + 1).getTag()).row != row;
            if (rowStart) hex.setNextFocusLeftId(i == 0 ? hex.getId() : hexViews.get(i - 1).getId());
            if (rowEnd) hex.setNextFocusRightId(i == hexViews.size() - 1
                    ? hex.getId() : hexViews.get(i + 1).getId());
            if (row == 0) hex.setNextFocusUpId(hex.getId());
            if (i == hexViews.size() - 1
                    || ((Item) hexViews.get(i + 1).getTag()).row != row) {
                hex.setNextFocusDownId(hex.getId());
            }
        }

        // System controls retain Android's native focus search within the room.

        if (radioView != null) {
            for (int i = 0; i < 5; i++) {
                View slot = radioView.getSlot(i);
                if (slot == null) continue;
                slot.setNextFocusLeftId(i == 0 ? slot.getId() : radioView.getSlot(i - 1).getId());
                slot.setNextFocusRightId(i == 4 ? slot.getId() : radioView.getSlot(i + 1).getId());
                slot.setNextFocusUpId(slot.getId());
                slot.setNextFocusDownId(slot.getId());
            }
        }
    }

    private static final class Room {
        final int id, x, y;
        Room(int id, int x, int y) { this.id = id; this.x = x; this.y = y; }
    }

    private static final Room[] ROOM_MAP = {
            new Room(7, RADIO_X, RADIO_Y),
            new Room(0, 0, 0),
            new Room(1, 1920, 0),
            new Room(2, 0, 1180),
            new Room(4, CALENDAR_X, CALENDAR_Y),
            new Room(6, METRO_X, METRO_Y),
            new Room(5, TIMELINE_X, TIMELINE_Y)
    };

    private Room roomById(int id) {
        for (Room room : ROOM_MAP) if (room.id == id) return room;
        return null;
    }

    /** Returns the nearest occupied room in one direction, using only the room map. */
    private Room adjacentRoom(Room source, int direction) {
        if (source == null) return null;
        Room target = null;
        int nearest = Integer.MAX_VALUE;
        for (Room room : ROOM_MAP) {
            int dx = room.x - source.x, dy = room.y - source.y;
            boolean horizontal = direction == View.FOCUS_LEFT || direction == View.FOCUS_RIGHT;
            boolean aligned = horizontal ? dy == 0 : dx == 0;
            boolean ahead = direction == View.FOCUS_LEFT ? dx < 0
                    : direction == View.FOCUS_RIGHT ? dx > 0
                    : direction == View.FOCUS_UP ? dy < 0 : dy > 0;
            int distance = Math.abs(dx) + Math.abs(dy);
            if (room.id != source.id && aligned && ahead && distance < nearest) {
                nearest = distance;
                target = room;
            }
        }
        return target;
    }

    private boolean navigateAdjacentRoom(int from, int direction) {
        Room target = adjacentRoom(roomById(from), direction);
        if (target == null) return false;
        navigateToRoom(target.id);
        return true;
    }

    /**
     * Finds the first hop on the shortest route to Main.
     * Direction order breaks equal-length ties; Calendar therefore returns left to System
     * before considering the equally short route up through Apps.
     */
    private void navigateToRoom(int target) {
        switch (target) {
            case 0:
                if (!favViews.isEmpty()) favViews.get(0).requestFocus();
                break;
            case 1:
                if (!hexViews.isEmpty()) hexViews.get(0).requestFocus();
                break;
            case 2:
                if (!sysViews.isEmpty()) sysViews.get(0).requestFocus();
                break;
            case 4: ensureCalendarView(); break;
            case 5: ensureTimelineView(); break;
            case 6: ensureMetroView(); break;
            case 7: ensureRadioView(); break;
        }
    }

    private int focusDirection(int keyCode) {
        if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT) return View.FOCUS_LEFT;
        if (keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) return View.FOCUS_RIGHT;
        if (keyCode == KeyEvent.KEYCODE_DPAD_UP) return View.FOCUS_UP;
        if (keyCode == KeyEvent.KEYCODE_DPAD_DOWN) return View.FOCUS_DOWN;
        return 0;
    }

    private int roomForView(View view) {
        if (view == null) return -1;
        if (view.getTag() instanceof Item) return ((Item) view.getTag()).zone;

        View[] roomViews = {calendarView, timelineView, metroView, radioView};
        int[] roomIds = {4, 5, 6, 7};
        for (int i = 0; i < roomViews.length; i++) {
            View room = roomViews[i];
            for (View child = view; child != null; ) {
                if (child == room) return roomIds[i];
                android.view.ViewParent parent = child.getParent();
                child = parent instanceof View ? (View) parent : null;
            }
        }
        return -1;
    }

    private boolean handleRoomEdge(KeyEvent event, View current) {
        int direction = focusDirection(event.getKeyCode());
        if (direction == 0 || event.getAction() != KeyEvent.ACTION_DOWN
                || event.getRepeatCount() != 0 || current == null) return false;

        int currentRoom = roomForView(current);
        if (currentRoom < 0) return false;

        // Resolve focus inside the room first, then explicitly apply it.
        // This keeps Android's geometric/native focus rules without relying on
        // dispatchKeyEvent() to perform a second implicit focus search.
        View roomRoot = null;
        if (currentRoom == 4) roomRoot = calendarView;
        else if (currentRoom == 5) roomRoot = timelineView;
        else if (currentRoom == 6) roomRoot = metroView;
        else if (currentRoom == 7) roomRoot = radioView;

        if (roomRoot instanceof ViewGroup) {
            View next = ((ViewGroup) roomRoot).focusSearch(current, direction);
            if (next != null && next != current && roomForView(next) == currentRoom) {
                if (next.requestFocus()) return true;
            }
        } else {
            View next = current.focusSearch(direction);
            if (next != null && next != current && roomForView(next) == currentRoom) return false;
        }

        // An edge belongs to the room map even when the neighbouring grid cell is empty.
        // Consume the key when no room exists there; never let Android jump diagonally.
        navigateAdjacentRoom(currentRoom, direction);
        return true;
    }
    private void buildHud() {
        hud = new FrameLayout(this);
        root.addView(hud, match());
        View mask = new View(this);
        mask.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{Kido.VOID, Kido.VOID, Kido.VOID, 0x00040404}));
        place(hud, mask, 0, 0, 1920, 340);

        LinearLayout lab = row();
        lab.setGravity(Gravity.BOTTOM);
        TextView jp = text("現在時刻", Kido.mincho, 30, 0xFF120800, 0);
        jp.setBackgroundColor(Kido.INK);
        jp.setPadding(Kido.px(10), Kido.px(2), Kido.px(10), Kido.px(4));
        lab.addView(jp);
        lab.addView(gap(16));
        lab.addView(text(str(R.string.local_time), Kido.condBold, 26, Kido.INK, 0.12f));
        place(hud, lab, 100, 54, -1, -1);
        place(hud, new SegClockView(this), 86, 98, 680, 164);
        dateText = text(dateLine(), Kido.mono, 26, Kido.DIM, 0.06f);
        place(hud, dateText, 100, 268, -1, -1);

        dataLabels = text(str(R.string.data_labels), Kido.mono, 17, Kido.DIM, 0.06f);
        dataLabels.setLineSpacing(Kido.px(6), 1f);
        // The data block and the NOW PLAYING panel share one spot, as wide as the row of section tabs below it.
        // Its left edge keeps clear of the clock even at 12:59 PM, the clock's widest.
        place(hud, dataLabels, TAB_X + 18, 76, -1, -1);
        dataValues = text("", Kido.mono, 17, Kido.INK, 0.06f);
        dataValues.setLineSpacing(Kido.px(6), 1f);
        place(hud, dataValues, TAB_X + 148, 76, 220, -1);
        buildNowPlaying(hud);

        // Five-column, three-row map: RADIO / MAIN / APPS, SYS / CALENDAR / METRO, TIMELINE.
        int[] tabRows = {2, 0, 0, 0, 1, 1, 1, 0};
        int[] tabColumns = {3, 2, 2, 3, 2, 3, 4, 1};
        for (int i = 0; i < 8; i++) {
            int x = TAB_X + tabColumns[i] * TAB_STEP;
            int y = 204 + tabRows[i] * 44;
            FrameLayout tab = new FrameLayout(this);
            tabBg[i] = box(Kido.withAlpha(Kido.GREEN, 0.1f), Kido.withAlpha(Kido.GREEN, 0.45f), 2);
            tab.setBackground(tabBg[i]);
            String tabLabel = i == 0 ? "SEQN" : i == 1 ? "AUDIO" : i == 5 ? "EVENT" : i == 6 ? "METRO" : i == 7 ? "RADIO" : str(ZONE_TABS[i - 2]);
            tabText[i] = text(tabLabel, Kido.condBold, 18, Kido.withAlpha(Kido.LIME, 0.85f), 0.1f);
            tabText[i].setGravity(Gravity.CENTER);
            tabText[i].setSingleLine(true);
            place(tab, tabText[i], 0, 0, TAB_W, 36);
            if (i == 1) tab.setVisibility(View.GONE); // Music view is deprecated; keep its legacy code dormant.
            place(hud, tab, x, y, TAB_W, 36);
        }

        plate = new FrameLayout(this);
        plateBg = new GradientDrawable();
        plateBg.setColor(plateColor);
        plate.setBackground(plateBg);
        plateKanji = text("映画", Kido.mincho, 104, 0xFF0A0505, 0);
        place(plate, plateKanji, 26, 6, 470, -1);
        plateEn = text(str(R.string.cat_film), Kido.condBold, 38, 0xFF0A0505, 0.1f);
        plateEn.setAutoSizeTextTypeUniformWithConfiguration(
                Kido.px(20), Kido.px(38), Kido.px(1), android.util.TypedValue.COMPLEX_UNIT_PX);
        place(plate, plateEn, 30, 136, 470, -1);
        place(plate, new Stripes(this, 0x8C000000), 490, 0, 150, 196);
        plateHalo = new GlowView(this, Kido.px(60), false, false, Kido.px(180));
        plateHalo.setColor(Kido.withAlpha(plateColor, 0.85f));
        place(hud, plateHalo, 1000, -130, 1000, 556);
        unclip(plateHalo);
        place(hud, plate, 1180, 50, 640, 196);

        FrameLayout sub = new FrameLayout(this);
        subBg = box(0xE6040404, plateColor, 2);
        sub.setBackground(subBg);
        subLeft = text("", Kido.condBold, 30, Kido.CREAM, 0.1f);
        subLeft.setSingleLine(true);
        place(sub, subLeft, 22, 12, 596, -1);
        subRight = text(str(R.string.ready), Kido.mono, 22, Kido.DIM, 0);
        subRight.setGravity(Gravity.END);
        place(sub, subRight, 460, 18, 158, -1);
        place(hud, sub, 1180, 262, 640, 64);

        LinearLayout mark = row();
        mark.setGravity(Gravity.BOTTOM);
        mark.addView(text("起動", Kido.mincho, 24, Kido.DIM, 0));
        mark.addView(gap(10));
        mark.addView(text("KIDŌ", Kido.condBold, 22, Kido.DIM, 0.16f));
        mark.addView(gap(10));
        mark.addView(text("v" + versionName(), Kido.mono, 20, Kido.DIM, 0.08f));
        footerMark = mark;
        place(hud, mark, 100, 1046, -1, -1);
        ticker = text("", Kido.mono, 18, Kido.DIM, 0.06f);
        ticker.setSingleLine(true);
        place(hud, ticker, 430, 1050, 860, -1);
        footerZone = text("SEC-01 // " + str(ZONE_TABS[0]), Kido.mono, 20, Kido.DIM, 0.08f);
        footerZone.setGravity(Gravity.END);
        place(hud, footerZone, 1300, 1050, 520, -1);
        showTabs(0);
        showNowPlaying();
        if (calendarView != null) updateCalendarPlate(calendarView.getDisplayedMonth());
    }

    /**
     * The NOW PLAYING panel: 音楽 tag, title, artist and app, a seven-segment elapsed time, a play or pause mark
     * and a level meter, all in the playing app's color. It never takes focus by itself: Up from the main panels
     * moves onto it (see npKey), and holding OK on the playing app or the remote's own play/pause key work too.
     */
    private void buildNowPlaying(FrameLayout hud) {
        npPanel = new FrameLayout(this);
        npPanel.setFocusable(true);
        npBg = box(0xE6040404, Kido.LINE, 2);
        npPanel.setBackground(npBg);
        npAccent = new View(this);
        place(npPanel, npAccent, 0, 0, 6, 150);
        LinearLayout head = row();
        head.setGravity(Gravity.CENTER_VERTICAL);
        npTag = text("音楽", Kido.mincho, 20, 0xFF120800, 0);
        npTagBg = new GradientDrawable();
        npTag.setBackground(npTagBg);
        npTag.setPadding(Kido.px(6), Kido.px(2), Kido.px(6), Kido.px(3));
        head.addView(npTag);
        head.addView(gap(8));
        npHead = text(str(R.string.now_playing), Kido.condBold, 18, Kido.INK, 0.12f);
        head.addView(npHead);
        place(npPanel, head, 18, 12, -1, -1);
        npState = text("", Kido.mincho, 18, Kido.DIM, 0);
        npState.setGravity(Gravity.END);
        place(npPanel, npState, NP_W - 100, 14, 84, -1);
        npTitle = text("", Kido.condBold, 30, Kido.CREAM, 0.04f);
        marquee(npTitle);
        place(npPanel, npTitle, 18, 46, NP_W - 34, -1);
        npArtist = text("", Kido.mono, 18, Kido.DIM, 0);
        marquee(npArtist);
        place(npPanel, npArtist, 18, 84, NP_W - 34, -1);
        // Elapsed / total time, then the play or pause mark and the meter in what's left of the row.
        npTime = new SegClockView(this, true);
        place(npPanel, npTime, 10, 106, 240, 40);
        npGlyph = new PlayGlyph(this);
        place(npPanel, npGlyph, 258, 116, 20, 20);
        npMeter = new PillsView(this, 9);
        place(npPanel, npMeter, 290, 114, NP_W - 306, 24);
        npPanel.setOnFocusChangeListener((v, has) -> {
            paintNowPlaying();
            // The tile glow comes back on its own when focus returns to a tile.
            if (has) for (GlowView g : zoneGlow) if (g != null) g.animate().alpha(0f).setDuration(200).start();
            if (has && SystemClock.uptimeMillis() - lastKeyAt < 400) beeps.tick();
        });
        npPanel.setVisibility(View.GONE);
        place(hud, npPanel, TAB_X, 46, NP_W, 150);
    }

    /**
     * A line that scrolls slowly, like a car stereo, when it's too long to fit: a pause at the start, a steady
     * scroll, then round again. Lines that fit stay still. With animations turned off on the TV it's cut short.
     */
    private static void marquee(TextView t) {
        t.setSingleLine(true);
        if (ValueAnimator.areAnimatorsEnabled()) {
            t.setEllipsize(TextUtils.TruncateAt.MARQUEE);
            t.setMarqueeRepeatLimit(-1);
            t.setSelected(true);
        } else {
            t.setEllipsize(TextUtils.TruncateAt.END);
        }
    }

    /** Sets a line's text only when it changes, so a scrolling line isn't sent back to the start every second. */
    private static void setLine(TextView t, String s) {
        if (!s.contentEquals(t.getText())) t.setText(s);
    }

    /** Colors the panel: the app's color at rest, and KIDŌ's orange focus fill with dark text when focused. */
    private void paintNowPlaying() {
        boolean f = npPanel.isFocused();
        int dark = Kido.DARK_TEXT;
        npBg.setColor(f ? Kido.ORANGE : 0xE6040404);
        npBg.setStroke(Kido.px(f ? 3 : 2), f ? Kido.FOCUS_RIM : Kido.withAlpha(npColor, 0.55f));
        npAccent.setBackgroundColor(f ? dark : npColor);
        npTagBg.setColor(f ? dark : npColor);
        npTag.setTextColor(f ? Kido.ORANGE : 0xFF120800);
        npHead.setTextColor(f ? dark : Kido.INK);
        npState.setTextColor(f ? dark : Kido.DIM);
        npTitle.setTextColor(f ? dark : Kido.CREAM);
        npArtist.setTextColor(f ? dark : Kido.DIM);
        npTime.setColor(f ? dark : npColor);
        npGlyph.set(nowPlaying.playing(), f ? dark : npColor);
        // While focused, the artist line says what the keys do.
        setLine(npArtist, f ? str(R.string.np_hint) : npArtistLine);
    }

    /**
     * Keys while the panel has focus: OK plays or pauses, Left and Right skip tracks when the app allows it,
     * Down or Back go back to where focus came from.
     */
    private boolean npKey(KeyEvent e) {
        int k = e.getKeyCode();
        boolean press = e.getAction() == KeyEvent.ACTION_DOWN && e.getRepeatCount() == 0;
        switch (k) {
            case KeyEvent.KEYCODE_DPAD_CENTER:
            case KeyEvent.KEYCODE_ENTER:
                if (press) {
                    nowPlaying.playPause();
                    beeps.tick();
                }
                return true;
            case KeyEvent.KEYCODE_DPAD_LEFT:
            case KeyEvent.KEYCODE_DPAD_RIGHT:
                if (press && nowPlaying.skip(k == KeyEvent.KEYCODE_DPAD_RIGHT)) beeps.tick();
                return true;
            case KeyEvent.KEYCODE_DPAD_DOWN:
                if (press) leaveNowPlaying();
                return true;
            case KeyEvent.KEYCODE_BACK:
                if (e.getAction() == KeyEvent.ACTION_UP) leaveNowPlaying();
                return true;
            case KeyEvent.KEYCODE_DPAD_UP:
                return true;
            default:
                return false;
        }
    }

    /** Hands focus back to the panel it came from (or the first main panel). */
    private void leaveNowPlaying() {
        View back = npReturn != null && npReturn.isAttachedToWindow() ? npReturn : favViews.isEmpty() ? null : favViews.get(0);
        npReturn = null;
        if (back != null) back.requestFocus();
    }
    /** Shows what's playing, or the data block again when nothing is (or NOW PLAYING is off). */
    private void showNowPlaying() {        if (npPanel == null) return;        boolean show = prefs.getBoolean("nowplaying", false) && nowPlaying.active();
        // Music stopped while the panel had focus: hand focus back before it hides, so it doesn't land at random.
        if (!show && npPanel.hasFocus()) leaveNowPlaying();
        npPanel.setVisibility(show ? View.VISIBLE : View.GONE);
        dataLabels.setVisibility(show ? View.INVISIBLE : View.VISIBLE);
        dataValues.setVisibility(show ? View.INVISIBLE : View.VISIBLE);
        handler.removeCallbacks(meterTick);
        if (!show) {
            npLast = null;
            return;
        }
        String pkg = nowPlaying.packageName();
        App app = appsByPkg.get(pkg);
        int color = app != null ? app.look.glow : Kido.Cat.MUSIC.color;
        String appName = app != null ? app.displayName() : appLabel(pkg);
        String title = nowPlaying.title().toUpperCase(Locale.ROOT);
        String artist = nowPlaying.artist();
        setLine(npTitle, title);
        npArtistLine = (artist != null && !artist.isEmpty() ? artist + " // " : "") + appName.toUpperCase(Locale.ROOT);
        npColor = color;
        boolean playing = nowPlaying.playing();
        npState.setText(playing ? "再生中" : "一時停止");
        paintNowPlaying();
        long t = nowPlaying.elapsedSeconds();
        npTime.setVisibility(t >= 0 ? View.VISIBLE : View.INVISIBLE);
        if (t >= 0) npTime.showElapsed(t, nowPlaying.totalSeconds());
        if (playing) handler.post(meterTick);
        else npMeter.setLevel(0f);
        if (!title.equals(npLast)) {
            npLast = title;
            log(str(R.string.log_playing, title));
        }
    }

    /** The level meter is decoration: it moves while something plays, like a deck's meter would. */
    private final Runnable meterTick = new Runnable() {
        private final Random random = new Random();

        @Override
        public void run() {
            npMeter.setLevel(0.35f + random.nextFloat() * 0.6f);
            handler.postDelayed(this, 160);
        }
    };

    private String appLabel(String pkg) {
        try {
            PackageManager pm = getPackageManager();
            return String.valueOf(pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)));
        } catch (PackageManager.NameNotFoundException e) {
            return pkg;
        }
    }

    // ---------------------------------------------------------------- focus

    static final class Item {
        final int zone, row;
        final App app;
        final String[] status;

        Item(int zone, App app, int row) {
            this(zone, app, row, null);
        }

        Item(int zone, App app, int row, String[] status) {
            this.zone = zone;
            this.app = app;
            this.row = row;
            this.status = status;
        }
    }

    private void focused(View v) {
        lastFocused = v;
        Item item = (Item) v.getTag();
        if (item.zone == 2) updateSystemInfo(item);
        if (item.zone == 1 && appVisualsDirty) applyPreparedAppLooks();
        hiveMoved = item.zone == 1 && item.app != null && scrollHive(item.row, true);
        if (item.zone != 3) glowBehind(v);
        boolean byKey = SystemClock.uptimeMillis() - lastKeyAt < 400;
        boolean newZone = item.zone != zone;
        if (newZone) {
            if (byKey) beeps.section();
            moveTo(item.zone);
        } else if (byKey) {
            beeps.tick();
        }
        if (newZone || !holding) landedAt = SystemClock.uptimeMillis();
        // While an arrow is held, the status block waits until focus comes to rest, so it doesn't
        // flash through every app's color on the way past.
        handler.removeCallbacks(settle);
        if (item.zone == 3) {
            pendingStatus = null;
        } else if (holding) {
            pendingStatus = v;
            handler.postDelayed(settle, SETTLE_MS);
        } else {
            showStatus(v);
        }
    }

    private final Runnable settle = () -> {
        if (pendingStatus != null) showStatus(pendingStatus);
        pendingStatus = null;
    };

    private void showStatus(View v) {
        Item item = (Item) v.getTag();
        if (item.app != null) log(str(R.string.log_focus, "CH." + item.app.ch + " "
                + item.app.displayName().toUpperCase(Locale.ROOT)));
        else if (item.status != null) log(str(R.string.log_focus, item.status[2]));
        if (item.app != null) {
            App a = item.app;
            String shownName = a.displayName();
            setStatus(a.look.kanji, a.look.category, shownName.toUpperCase(Locale.ROOT) + " // CH." + a.ch, str(R.string.ready), a.look.glow);
            if (item.zone == 0) {
                readCh.setText(a.ch);
                readUpdated.setText(updatedOn(a.pkg));
                readName.setText(str(R.string.launch_name, a.displayName().toUpperCase(Locale.ROOT)));
            } else {
                scrollLinkList(a);
                for (TextView r : linkRows) {
                    boolean on = r.getTag() == a;
                    r.setTextColor(on ? Kido.INK : Kido.DIM);
                    App linked = (App) r.getTag();
                    r.setText((on ? "▶ " : "  ") + "CH." + linked.ch + " " + linked.displayName().toUpperCase(Locale.ROOT));
                }
                detailHead.setText(str(R.string.link_ok, a.ch));
            }
        } else if (item.status != null) {
            int color = item.status[0].equals("入力") ? 0xFFB46CFF : item.status[0].equals("通信") ? Kido.GREEN : Kido.AMBER;
            setStatus(item.status[0], item.status[1], item.status[2], item.status[3], color);
        }
    }

    /** Keeps the System readout tied to the card that currently owns focus. */
    private void updateSystemInfo(Item item) {
        if (toast == null || item == null || item.zone != 2 || item.status == null) return;
        String[] status = item.status;
        SpannableStringBuilder message = new SpannableStringBuilder();
        boolean isInput = status.length > 4 && status[4] != null;
        if (isInput) {
            int port = inputPortNo.containsKey(status[4]) ? inputPortNo.get(status[4]) : 0;
            String device = cecSeen.get(status[4]);
            boolean linked = !status[3].equals(str(R.string.empty));
            appendSystemPart(message, "PORT ", Kido.DIM);
            appendSystemPart(message, String.format(Locale.ROOT, "%02d", port), Kido.CREAM);
            appendSystemPart(message, "   SLOT ", Kido.DIM);
            appendSystemPart(message, linked ? "ACTIVE" : "EMPTY", linked ? Kido.GREEN : Kido.AMBER);
            appendSystemPart(message, "   TYPE ", Kido.DIM);
            appendSystemPart(message, String.format(Locale.ROOT, "HDMI %02d", port), Kido.CREAM);
            appendSystemPart(message, "   STATUS ", Kido.DIM);
            appendSystemPart(message, device != null && !device.trim().isEmpty()
                    ? "DEVICE LINKED" : linked ? "SIGNAL DETECTED" : "NO DEVICE DETECTED",
                    linked ? Kido.GREEN : Kido.AMBER);
            String arcType = inputArcType.get(status[4]);
            if (arcType != null) {
                appendSystemPart(message, "   AUDIO RETURN ", Kido.DIM);
                appendSystemPart(message, arcType, Kido.GREEN);
            }
            if (device != null && !device.trim().isEmpty()) {
                appendSystemPart(message, "   DEVICE ", Kido.DIM);
                appendSystemPart(message, device.trim().toUpperCase(Locale.ROOT), Kido.CREAM);
            }
        } else if (status[1].equals(str(R.string.wireless))) {
            appendSystemPart(message, "SYSTEM ", Kido.DIM);
            appendSystemPart(message, "WIRELESS", Kido.CREAM);
            appendSystemPart(message, "   ACCESS ", Kido.DIM);
            appendSystemPart(message, "LOCATION-FREE", Kido.GREEN);
            appendSystemPart(message, "   STATUS ", Kido.DIM);
            appendSystemPart(message, wifiConnected ? "RADIO ACTIVE" : "RADIO OFFLINE",
                    wifiConnected ? Kido.GREEN : Kido.AMBER);
        } else {
            appendSystemPart(message, "SYSTEM ", Kido.DIM);
            appendSystemPart(message, "CONFIGURATION", Kido.CREAM);
            appendSystemPart(message, "   MODULE ", Kido.DIM);
            appendSystemPart(message, "SETTINGS", Kido.GREEN);
            appendSystemPart(message, "   STATUS ", Kido.DIM);
            appendSystemPart(message, "READY", Kido.CREAM);
        }
        toast.setText(message);
        String action = isInput ? "SWITCH INPUT"
                : status[1].equals(str(R.string.wireless)) ? "OPEN WI-FI" : "OPEN SETTINGS";
        systemOkDescription.setText(action);
    }

    private void appendSystemPart(SpannableStringBuilder target, String value, int color) {
        int start = target.length();
        target.append(value);
        target.setSpan(new ForegroundColorSpan(color), start, target.length(),
                android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
    }

    /** Moves the zone's glow behind the focused tile: orange for apps, green for inputs and settings. */
    private void glowBehind(View v) {
        Item item = (Item) v.getTag();
        for (int i = 0; i < 3; i++) {
            if (i == item.zone) continue;
            GlowView other = zoneGlow[i];
            if (other == null) continue;
            if (i == 0) other.setAlpha(0f);
            else other.animate().alpha(0f).setDuration(200).start();
        }
        if (item.zone == 1) return;
        GlowView g = zoneGlow[item.zone];
        FrameLayout.LayoutParams vp = (FrameLayout.LayoutParams) v.getLayoutParams();
        FrameLayout.LayoutParams gp = (FrameLayout.LayoutParams) g.getLayoutParams();
        int pad = Kido.px(34);
        int lift = Kido.px(12);
        if (gp.width != vp.width + pad * 2 || gp.height != vp.height + pad * 2) {
            gp.width = vp.width + pad * 2;
            gp.height = vp.height + pad * 2;
            g.setLayoutParams(gp);
        }
        g.setColor(Kido.withAlpha(item.zone == 2 ? Kido.GREEN : Kido.ORANGE, 0.7f));
        float gx = vp.leftMargin - pad;
        float gy = vp.topMargin - pad - lift;
        if (moving != null) g.setColor(Kido.withAlpha(Kido.WARN, 0.85f));
        if (item.zone == 0) {
            // Main keeps its focus glow aligned immediately.
            g.animate().cancel();
            g.setTranslationX(gx);
            g.setTranslationY(gy);
            if (g.getAlpha() <= 0.05f) {
                g.animate().alpha(1f).setDuration(220).start();
            } else {
                g.setAlpha(1f);
            }
            return;
        }
        if (item.zone == 2) {
            // System keeps the glow, but snaps it to the focused card without a follow animation.
            g.animate().cancel();
            g.setTranslationX(gx);
            g.setTranslationY(gy);
            g.setAlpha(1f);
            return;
        }
        if (g.getAlpha() > 0.05f) {
            // The glow slides straight from the last tile to the new one, diagonals included, moving X and Y
            // together (and with the honeycomb when it scrolls). While moving an app its alpha pulses instead.
            android.view.ViewPropertyAnimator a = g.animate().translationX(gx).translationY(gy)
                    .setDuration(hiveMoved ? 340 : 240).setInterpolator(fluid);
            if (moving == null) a.alpha(1f);
            a.start();
            return;
        }
        g.animate().cancel();
        g.setTranslationX(gx);
        g.setTranslationY(gy);
        g.animate().alpha(1f).setDuration(220).start();
    }

    /**
     * Slides the honeycomb so the focused row is fully on screen: two rows show at a time, the rows above
     * fade out under the section title and the ones below wait off screen, with a hint that there are more.
     */
    private boolean scrollHive(int row, boolean animate) {
        if (hexViews.isEmpty()) return false;
        int lastRow = ((Item) hexViews.get(hexViews.size() - 1).getTag()).row;
        int top = Math.max(0, Math.min(row - 1, lastRow - 1));
        boolean moved = top != hiveTop;
        hiveTop = top;
        float shift = -Kido.px(top * HEX_PITCH);
        for (HexView h : hexViews) {
            int r = ((Item) h.getTag()).row;
            float alpha = r >= top && r <= top + 1 ? 1f : 0f;
            if (animate) {
                h.animate().translationX(0).translationY(shift).alpha(alpha).setDuration(340)
                        .setInterpolator(fluid).withLayer().start();
            } else {
                h.setTranslationX(0);
                h.setTranslationY(shift);
                h.setAlpha(alpha);
            }
        }
        if (hiveMore != null) {
            boolean above = top > 0, below = top + 1 < lastRow;
            hiveMore.setText(above || below ? (above ? "▲ " : "") + (below ? "▼ " : "") + str(R.string.more_channels) : "");
        }
        return moved;
    }

    /** Keeps the focused channel inside the link status list, with a line of context above and below. */
    private void scrollLinkList(App a) {
        if (linkList == null || linkBox == null || linkRows.isEmpty()) return;
        int rowH = linkRows.get(0).getHeight();
        int boxH = linkBox.getHeight();
        if (rowH <= 0 || boxH <= 0) return;
        int visible = Math.max(1, boxH / rowH);
        int n = linkRows.size();
        int i = 0;
        while (i < n && linkRows.get(i).getTag() != a) i++;
        if (i >= n || n <= visible) {
            linkTop = 0;
        } else {
            if (i < linkTop + 1) linkTop = i - 1;
            if (i > linkTop + visible - 2) linkTop = i - visible + 2;
            linkTop = Math.max(0, Math.min(linkTop, n - visible));
        }
        linkList.animate().translationY(-linkTop * rowH).setDuration(260).setInterpolator(fluid).start();
    }

    private void moveTo(int z) {
        moveTo(z, null);
    }

    private void moveTo(int z, Runnable onPanEnd) {
        int previousZone = zone;
        if (previousZone != z) {
            if (z == 0) {
                roomHistory.clear();
                historyBackTarget = -1;
            } else if (historyBackTarget == z) {
                historyBackTarget = -1;
            } else if (!roomHistory.isEmpty() && roomHistory.peekLast() == z) {
                roomHistory.removeLast();
            } else {
                roomHistory.addLast(previousZone);
            }
        }
        zone = z;
        if (z == 7) {
            handler.removeCallbacks(arrive);
            board.animate().translationX(-Kido.px(RADIO_X)).translationY(-Kido.px(RADIO_Y))
                    .setDuration(620).setInterpolator(fluid).withEndAction(() -> {
                        intro(7);
                        if (onPanEnd != null) onPanEnd.run();
                    }).start();
            showTabs(7);
            footerZone.setText("SEC-08 // RADIO NETWORK");
            log("SEC-08 // RADIO NETWORK");
            return;
        }
        if (z == 6) {
            handler.removeCallbacks(arrive);
            board.animate().translationX(-Kido.px(METRO_X)).translationY(-Kido.px(METRO_Y))
                    .setDuration(620).setInterpolator(fluid).withEndAction(() -> {
                        if (metroView != null) metroView.intro();
                        if (onPanEnd != null) onPanEnd.run();
                    }).start();
            showTabs(6);
            footerZone.setText("SEC-03 // METRO EXPLORER");
            updateMetroStatus();
            log("SEC-03 // METRO EXPLORER");
            return;
        }
        if (z == 5) {
            if (timelineView != null) timelineView.resetToToday();
            handler.removeCallbacks(arrive);
            board.animate().translationX(-Kido.px(TIMELINE_X)).translationY(-Kido.px(TIMELINE_Y))
                    .setDuration(620).setInterpolator(fluid).withEndAction(() -> {
                        intro(5);
                        if (onPanEnd != null) onPanEnd.run();
                    }).start();
            showTabs(5);
            footerZone.setText("SEC-07 // TIMELINE");
            updateTimelineStatus();
            log(str(R.string.log_sector, 7, "TIMELINE"));
            return;
        }
        if (z == 4) {
            handler.removeCallbacks(arrive);
            board.animate().translationX(-Kido.px(CALENDAR_X)).translationY(-Kido.px(CALENDAR_Y))
                    .setDuration(620).setInterpolator(fluid).withEndAction(onPanEnd).start();
            showTabs(4);
            footerZone.setText("SEC-06 // EVENT ARCHIVE");
            log(str(R.string.log_sector, 6, "EVENT ARCHIVE"));
            handler.postDelayed(arrive, 420);
            return;
        }
        if (z == 3) {
            // Music is the fourth room, but owns its own view, intro and focus glow.
            handler.removeCallbacks(arrive);
            board.animate().translationX(-Kido.px(ZONES[z][0])).translationY(-Kido.px(ZONES[z][1]))
                    .setDuration(620).setInterpolator(fluid).withEndAction(() -> {
                        if (musicActive && musicView != null) {
                            musicView.intro();
                        }
                        if (onPanEnd != null) onPanEnd.run();
                    }).start();
            return;
        }
        board.animate().translationX(-Kido.px(ZONES[z][0])).translationY(-Kido.px(ZONES[z][1]))
                .setDuration(620).setInterpolator(fluid).withEndAction(onPanEnd).start();
        showTabs(z);
        footerZone.setText("SEC-0" + (z + 1) + " // " + str(ZONE_TABS[z]));
        log(str(R.string.log_sector, z + 1, str(ZONE_TITLES[z])));
        // Draw the section in as the pan settles; a newer move cancels it.
        handler.removeCallbacks(arrive);
        handler.postDelayed(arrive, 420);
    }

    private final Runnable arrive = () -> intro(zone);

    /** Draws a section in: the frame traces itself, the accent bar extends and the header count runs up. */
    private void intro(int z) {
        // Main is intentionally rendered in its final state; no intro or counter animation.
        if (z == 0) return;
        if (z == 6) {
            if (metroView != null) metroView.intro();
            return;
        }
        if (z == 7) {
            if (radioFrame != null) radioFrame.trace(620);
            if (radioAccent != null) {
                radioAccent.animate().cancel();
                radioAccent.clearAnimation();
                radioAccent.setScaleX(1f);
                radioAccent.setAlpha(1f);
            }
            return;
        }
        if (z == 5) {
            if (timelineView != null) timelineView.intro(this::scheduleCalendarViewPreparation);
            return;
        }
        if (z == 4) {
            if (calendarView != null) calendarView.intro();
            return;
        }
        if (z == 3) {
            if (musicView != null) musicView.intro();
            return;
        }
        if (zoneFrames[z] == null) return;
        zoneFrames[z].trace(620);
        // Apps and System keep their counters and accent bars static.
        if (z == 1 || z == 2) return;
        View a = zoneAccents[z];
        a.setScaleX(0f);
        a.animate().scaleX(1f).setDuration(560).setInterpolator(snap).start();
        TextView tag = zoneTags[z];
        if (tag == null) return;
        String format = zoneTagFormat[z];
        ValueAnimator count = ValueAnimator.ofInt(0, zoneTagCount[z]);
        count.setDuration(520);
        count.addUpdateListener(v -> tag.setText(String.format(Locale.ROOT, format, (int) v.getAnimatedValue())));
        count.start();
    }

    /** A section header count, e.g. CHANNELS // 07 ONLINE, which runs up from zero when the section draws in. */
    private TextView counter(int z, String format, int count) {
        TextView t = text(String.format(Locale.ROOT, format, count), Kido.mono, 22, Kido.DIM, 0.08f);
        zoneTags[z] = t;
        zoneTagFormat[z] = format;
        zoneTagCount[z] = count;
        return t;
    }

    private void showTabs(int z) {
        for (int i = 0; i < 8; i++) {
            int activeTab = z == 4 ? 5 : z == 5 ? 0 : z == 6 ? 6 : z == 7 ? 7 : z + 2;
            boolean on = audioTabActive ? i == 1 : i == activeTab;
            tabBg[i].setColor(on ? Kido.withAlpha(Kido.RED, 0.18f) : Kido.withAlpha(Kido.GREEN, 0.1f));
            tabBg[i].setStroke(Kido.px(2), on ? Kido.RED : Kido.withAlpha(Kido.GREEN, 0.45f));
            tabText[i].setTextColor(on ? Kido.RED : Kido.withAlpha(Kido.LIME, 0.85f));
        }
    }

    private void showAudioTab(boolean active) {
        audioTabActive = active;
        showTabs(zone);
    }

    /** Long names are shortened with "…" before the " // CH.xx" part, so the status line stays on one line. */
    private String fitStatus(String s) {
        int max = Kido.px(s.startsWith("CYCLE //") ? 590 : 428);
        android.text.TextPaint p = subLeft.getPaint();
        if (p.measureText(s) <= max) return s;
        int cut = s.lastIndexOf(" // ");
        String tail = cut > 0 ? s.substring(cut) : "";
        String head = cut > 0 ? s.substring(0, cut) : s;
        while (head.length() > 1 && p.measureText(head.trim() + "…" + tail) > max) head = head.substring(0, head.length() - 1);
        return head.trim() + "…" + tail;
    }

    private void updateCalendarPlate(java.time.YearMonth month) {
        updateCalendarPlate(month, true);
    }

    private void updateCalendarPlate(java.time.YearMonth month, boolean animate) {
        int index = month.getMonthValue() - 1;
        String metadata = String.format(Locale.ROOT, "CYCLE // %02d  PERIOD // %02d",
                month.getMonthValue(), month.lengthOfMonth());
        String epoch = String.format(Locale.ROOT, "EPOCH // %04d", month.getYear());
        setStatus(CALENDAR_MONTH_KANJI[index], month.getMonth().name(), metadata, epoch,
                CALENDAR_MONTH_COLORS[index], animate);
    }

    private void updateTimelineStatus() {
        if (timelineView == null) return;
        TimelineView.Event event = timelineView.getSelectedEvent();
        int color = TimelineView.categoryColor(event.category);
        setStatus("事象", "EVENT STREAM", event.category.toUpperCase(Locale.ROOT),
                "SELECTED", color);
    }

    private void animateStatusText(TextView view, String value) {
        if (value.equals(view.getText().toString())) return;
        view.animate().cancel();
        view.setText(value);
        view.setAlpha(0f);
        view.setTranslationX(-Kido.px(14));
        view.animate().alpha(1f).translationX(0).setDuration(300).setInterpolator(fluid).start();
    }

    private void setStatus(String kanji, String en, String left, String right, int color) {
        setStatus(kanji, en, left, right, color, true);
    }

    private void setStatus(String kanji, String en, String left, String right, int color, boolean animate) {
        if (!kanji.equals(plateKanji.getText().toString()) || !en.equals(plateEn.getText().toString())) {
            plateKanji.animate().cancel();
            plateKanji.setText(kanji);
            plateEn.setText(en);
            if (animate) {
                plateKanji.setAlpha(0f);
                plateKanji.setTranslationX(-Kido.px(14));
                plateKanji.animate().alpha(1f).translationX(0).setDuration(300).setInterpolator(fluid).start();
            } else {
                plateKanji.setAlpha(1f);
                plateKanji.setTranslationX(0f);
            }
        }
        if (animate) {
            animateStatusText(subLeft, fitStatus(left));
            animateStatusText(subRight, right);
        } else {
            subLeft.animate().cancel();
            subRight.animate().cancel();
            subLeft.setText(fitStatus(left));
            subRight.setText(right);
            subLeft.setAlpha(1f);
            subRight.setAlpha(1f);
            subLeft.setTranslationX(0f);
            subRight.setTranslationX(0f);
        }
        subLeft.setTextColor(Kido.CREAM);
        subRight.setTextColor(Kido.DIM);
        if (color == plateColor) return;
        if (!animate) {
            plateBg.setColor(color);
            plateHalo.setColor(Kido.withAlpha(color, 0.85f));
            subBg.setStroke(Kido.px(2), color);
        } else {
            ValueAnimator anim = ValueAnimator.ofObject(new ArgbEvaluator(), plateColor, color);
            anim.setDuration(450);
            anim.addUpdateListener(a -> {
                int c = (int) a.getAnimatedValue();
                plateBg.setColor(c);
                plateHalo.setColor(Kido.withAlpha(c, 0.85f));
                subBg.setStroke(Kido.px(2), c);
            });
            anim.start();
        }
        plateColor = color;
    }

    // ---------------------------------------------------------------- actions

    private void launch(App app) {
        launch.removeAllViews();
        int glowColor = app.look.glow;
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        TextView bits = text(randomBits(160), Kido.mono, 18, Kido.withAlpha(glowColor, 0.6f), 0);
        bits.setSingleLine(true);
        col.addView(bits);
        col.addView(glowRule(glowColor));
        LinearLayout body = row();
        body.setGravity(Gravity.CENTER_VERTICAL);
        body.setPadding(0, Kido.px(30), 0, Kido.px(26));        // Title-card type: heavy white Mincho, squeezed narrow and set big.
        LinearLayout left = new LinearLayout(this);        left.setOrientation(LinearLayout.VERTICAL);
        LinearLayout top = row();
        top.setGravity(Gravity.BOTTOM);
        TextView stamp = text("起動", Kido.mincho, 230, 0xFFFFFFFF, 0);
        stamp.setTextScaleX(0.78f);
        stamp.setShadowLayer(Kido.px(26), 0, 0, Kido.withAlpha(glowColor, 0.7f));
        top.addView(stamp);
        top.addView(gap(30));
        LinearLayout side = new LinearLayout(this);
        side.setOrientation(LinearLayout.VERTICAL);
        side.setPadding(0, 0, 0, Kido.px(30));
        TextView circuit = text("第" + app.ch + "回線", Kido.mincho, 64, 0xFFFFFFFF, 0);
        circuit.setTextScaleX(0.8f);
        side.addView(circuit);
        side.addView(text(str(R.string.launch_sequence, app.look.category), Kido.condBold, 30, glowColor, 0.16f));
        top.addView(side);
        left.addView(top);
        TextView name = text(app.displayName().toUpperCase(Locale.ROOT), Kido.mincho, 130, 0xFFFFFFFF, 0);
        name.setTextScaleX(0.82f);
        name.setSingleLine(true);
        fitWords(name, Kido.px(960));
        left.addView(name);
        body.addView(left, new LinearLayout.LayoutParams(0, -2, 1f));

        LinearLayout ladder = new LinearLayout(this);
        ladder.setOrientation(LinearLayout.VERTICAL);
        List<View> slots = new ArrayList<>();
        List<TextView> states = new ArrayList<>();
        String[] phases = getResources().getStringArray(R.array.launch_phases);
        for (String p : phases) {
            LinearLayout r = row();
            r.setGravity(Gravity.CENTER_VERTICAL);
            r.addView(text(p, Kido.condBold, 22, glowColor, 0.12f), new LinearLayout.LayoutParams(Kido.px(130), -2));
            View slot = new View(this);
            GradientDrawable sd = new GradientDrawable();
            sd.setCornerRadius(Kido.px(11));
            sd.setColor(0xFF3A0006);
            slot.setBackground(sd);
            r.addView(slot, new LinearLayout.LayoutParams(0, Kido.px(22), 1f));
            TextView st = text(str(R.string.phase_wait), Kido.mono, 20, Kido.withAlpha(glowColor, 0.4f), 0);
            r.addView(st, new LinearLayout.LayoutParams(Kido.px(80), -2));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
            lp.bottomMargin = Kido.px(9);
            ladder.addView(r, lp);
            slots.add(slot);
            states.add(st);
        }
        body.addView(ladder, new LinearLayout.LayoutParams(Kido.px(520), -2));
        col.addView(body);
        col.addView(glowRule(glowColor));

        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(Kido.px(1520), -2, Gravity.CENTER);
        launch.addView(col, lp);
        unclip(stamp);
        launch.setVisibility(View.VISIBLE);
        launch.setAlpha(0f);
        launch.animate().alpha(1f).setDuration(150).start();
        beeps.launch();
        log(str(R.string.log_launch, app.ch, app.displayName().toUpperCase(Locale.ROOT)));

        for (int i = 0; i < phases.length; i++) {
            final int k = i;
            handler.postDelayed(() -> {
                ((GradientDrawable) slots.get(k).getBackground()).setColor(Kido.GREEN);
                states.get(k).setText("  OK");
                states.get(k).setTextColor(Kido.GREEN);
            }, 90L + i * 70L);
        }
        handler.postDelayed(() -> openApp(app), 90L + phases.length * 70L + 120L);
    }

    private void openInput(String inputId, String label) {
        flashToast("切替", str(R.string.switching_to, label) + " ...");
        Uri uri = TvContract.buildChannelUriForPassthroughInput(inputId);
        open(new Intent(Intent.ACTION_VIEW).setDataAndType(uri, "vnd.android.cursor.item/channel"));
    }

    private void openSystem(String action, String kanji, String message) {
        flashToast(kanji, message + " ...");
        open(new Intent(action));
    }

    private void flashToast(String kanji, String message) {
        toast.setText(kanji + "   " + message);
    }
		
	private void openApp(App app) {
		Intent intent = new Intent(app.launch).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
		try {
			startActivity(intent);
			prefs.edit().putLong("last_opened:" + app.pkg,
				System.currentTimeMillis()).apply();

			if ("recent".equals(prefs.getString("main_order", "manual"))
					&& shownPins().contains(app.pkg)) {
				mainOrderChanged = true;
			}
		} catch (ActivityNotFoundException e) {
			launch.setVisibility(View.GONE);
			Toast.makeText(this, R.string.cant_open, Toast.LENGTH_SHORT).show();
		}
	}

    private void open(Intent i) {
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            startActivity(i);
        } catch (ActivityNotFoundException e) {
            launch.setVisibility(View.GONE);
            Toast.makeText(this, R.string.cant_open, Toast.LENGTH_SHORT).show();
        }
    }

    // ---------------------------------------------------------------- lifecycle and keys

    private final Runnable goIdle = () -> {
        idle = true;
        setStatus("待機", str(R.string.standby), str(R.string.standby_detail), str(R.string.idle), Kido.AMBER);
        log(str(R.string.standby_detail));
    };

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        handler.removeCallbacks(goIdle);
        handler.postDelayed(goIdle, IDLE_MS);
        boolean down = event.getAction() == KeyEvent.ACTION_DOWN, up = event.getAction() == KeyEvent.ACTION_UP;
        if (down) {
            lastKeyAt = SystemClock.uptimeMillis();
            if (event.getKeyCode() == KeyEvent.KEYCODE_DPAD_RIGHT && event.getRepeatCount() == 0) {
                rightPressOrigin = getCurrentFocus();
            }
        }
        if (musicActive) {
            int key = event.getKeyCode();
            View current = getCurrentFocus();
            if (key == KeyEvent.KEYCODE_DPAD_UP && current != null
                    && musicView != null && musicView.isTopRowFocused(current)) {
                if (down && event.getRepeatCount() == 0) closeMusicView();
                return true;
            }
            if (key == KeyEvent.KEYCODE_BACK) {
                if (up) closeMusicView();
                return true;
            }
            if (isArrow(key)) {
                if (up) {
                    holding = false;
                } else if (down && event.getRepeatCount() > 0) {
                    holding = true;
                    long now = SystemClock.uptimeMillis();
                    if (now - lastMoveAt < MUSIC_HOLD_STEP_MS) return true;
                    lastMoveAt = now;
                } else if (down) {
                    holding = false;
                    lastMoveAt = SystemClock.uptimeMillis();
                }
            }
            return super.dispatchKeyEvent(event);
        }
        View current = getCurrentFocus();
        int direction = focusDirection(event.getKeyCode());
        if (down && event.getRepeatCount() == 0 && calendarView != null
                && roomForView(current) == 4
                && calendarView.isMonthPanelFocused()
                && (event.getKeyCode() == KeyEvent.KEYCODE_DPAD_UP
                || event.getKeyCode() == KeyEvent.KEYCODE_DPAD_DOWN)) {
            if (event.getKeyCode() == KeyEvent.KEYCODE_DPAD_UP) calendarView.previousMonth();
            else calendarView.nextMonth();
            return true;
        }
        if (zone == 6 && metroView != null && current == metroView) {
            int key = event.getKeyCode();
            if (key == KeyEvent.KEYCODE_DPAD_LEFT || key == KeyEvent.KEYCODE_DPAD_RIGHT) {
                if (down && (event.getRepeatCount() == 0 || SystemClock.uptimeMillis() - lastMoveAt >= HOLD_STEP_MS)) {
                    lastMoveAt = SystemClock.uptimeMillis();
                    if (key == KeyEvent.KEYCODE_DPAD_LEFT) metroView.movePrevious();
                    else metroView.moveNext();
                    updateMetroStatus();
                }
                return true;
            }
            if (key == KeyEvent.KEYCODE_DPAD_UP || key == KeyEvent.KEYCODE_DPAD_DOWN) {
                if (down && event.getRepeatCount() == 0) {
                    metroView.switchLine(key == KeyEvent.KEYCODE_DPAD_DOWN);
                    updateMetroStatus();
                    beeps.tick();
                }
                return true;
            }
            if (key == KeyEvent.KEYCODE_CHANNEL_UP) {
                if (down && event.getRepeatCount() == 0) metroView.zoomIn();
                return true;
            }
            if (key == KeyEvent.KEYCODE_CHANNEL_DOWN) {
                if (down && event.getRepeatCount() == 0) metroView.zoomOut();
                return true;
            }
            if (key == KeyEvent.KEYCODE_DPAD_CENTER || key == KeyEvent.KEYCODE_ENTER) {
                if (down && event.getRepeatCount() == 0) {
                    metroOkLongPressHandled = false;
                } else if (down && event.getRepeatCount() > 0 && !metroOkLongPressHandled) {
                    metroOkLongPressHandled = true;
                    metroView.toggleRouteFocusMode();
                    beeps.tick();
                } else if (up) {
                    if (!metroOkLongPressHandled && !metroView.isRouteFocusMode()) {
                        metroView.toggleDetails();
                        beeps.tick();
                    }
                    metroOkLongPressHandled = false;
                }
                return true;
            }
            if (isArrow(key)) return true;
        }
        if (zone == 5 && timelineView != null && current == timelineView) {
            int key = event.getKeyCode();
            if (key == KeyEvent.KEYCODE_DPAD_LEFT || key == KeyEvent.KEYCODE_DPAD_RIGHT) {
                long now = SystemClock.uptimeMillis();
                if (down && (event.getRepeatCount() == 0 || now - lastMoveAt >= HOLD_STEP_MS)) {
                    lastMoveAt = now;
                    if (key == KeyEvent.KEYCODE_DPAD_LEFT) timelineView.previousEvent();
                    else timelineView.nextEvent();
                    updateTimelineStatus();
                }
                return true;
            }
            if (key == KeyEvent.KEYCODE_DPAD_DOWN) return true;
            if (key == KeyEvent.KEYCODE_DPAD_CENTER || key == KeyEvent.KEYCODE_ENTER) {
                if (down && event.getRepeatCount() == 0) {
                    timelineView.resetToToday();
                    updateTimelineStatus();
                    beeps.tick();
                }
                return true;
            }
            if (isArrow(key)) return true;
        }

        if (zone == 7 && radioView != null) {
            int key = event.getKeyCode();

        }
        if (zone == 4 && calendarView != null && calendarView.hasSectionFocus()) {
            int key = event.getKeyCode();
            int section = calendarView.getFocusedSection();
            if (section == 0 && (key == KeyEvent.KEYCODE_DPAD_UP || key == KeyEvent.KEYCODE_DPAD_DOWN)) {
                if (down && event.getRepeatCount() == 0) {
                    if (key == KeyEvent.KEYCODE_DPAD_DOWN && !calendarView.isWeekdayPanelFocused()) {
                        calendarView.focusWeekdayPanel();
                    } else if (key == KeyEvent.KEYCODE_DPAD_UP && calendarView.isWeekdayPanelFocused()) {
                        calendarView.focusDatePanel();
                    }
                }
                return true;
            }
            if (section == 1 && (key == KeyEvent.KEYCODE_DPAD_UP || key == KeyEvent.KEYCODE_DPAD_DOWN)) {
                if (down && event.getRepeatCount() == 0) {
                    if (key == KeyEvent.KEYCODE_DPAD_UP) calendarView.previousMonth();
                    else calendarView.nextMonth();
                }
                return true;
            }
            if (key == KeyEvent.KEYCODE_DPAD_CENTER || key == KeyEvent.KEYCODE_ENTER) {
                if (down && event.getRepeatCount() == 0) {
                    if (section == 0 && !calendarView.isWeekdayPanelFocused()
							&& calendarView.nextEvent()) {
						beeps.tick();
					} else if (section == 0 && calendarView.isWeekdayPanelFocused()) {
						calendarView.nextDayInfo();
						beeps.tick();
					} else if (section == 1) {
                        calendarView.resetMonth();
                        updateCalendarPlate(calendarView.getDisplayedMonth());
                        beeps.tick();
                    }
                }
                return true;
            }
            if (isArrow(key)) return true;
        }
        if (menu != null && event.getKeyCode() == KeyEvent.KEYCODE_BACK) {
            if (up) closeMenu();
            return true;
        }
        if (moving != null && menu == null) {
            int k = event.getKeyCode();
            if (isArrow(k)) {
                long now = SystemClock.uptimeMillis();
                if (down && (event.getRepeatCount() == 0 || now - lastMoveAt >= HOLD_STEP_MS * 2)) {
                    lastMoveAt = now;
                    if (swapAt >= 0) swapStep(k);
                    else moveStep(k);
                }
                return true;
            }
            if (k == KeyEvent.KEYCODE_DPAD_CENTER || k == KeyEvent.KEYCODE_ENTER || k == KeyEvent.KEYCODE_BACK) {
                if (up) finishMove(k != KeyEvent.KEYCODE_BACK);
                return true;
            }
        }
        if (idle && down) {
            idle = false;
            if (lastFocused != null && getCurrentFocus() != npPanel) focused(lastFocused);
        }
        if (alert.getVisibility() == View.VISIBLE) {
            int k = event.getKeyCode();
            boolean ok = k == KeyEvent.KEYCODE_DPAD_CENTER || k == KeyEvent.KEYCODE_ENTER;
            if (ok || k == KeyEvent.KEYCODE_BACK) {
                if (up) {
                    String id = alertInput;
                    hideAlert.run();
                    if (ok) openInput(id, inputLabels.get(id));
                }
                return true;
            }
        }
        if (launch.getVisibility() == View.VISIBLE) return true;    // ignore keys during the launch sequence
        View cur = getCurrentFocus();
        if (cur == npPanel && npKey(event)) return true;
        if (isArrow(event.getKeyCode())) {
            if (up) {
                holding = false;
                handler.removeCallbacks(settle);
                settle.run();
            } else if (down && event.getRepeatCount() > 0) {
                holding = true;
                if (!holdStepAllowed(event.getKeyCode())) return true;
                lastMoveAt = SystemClock.uptimeMillis();
            } else if (down) {
                holding = false;
                lastMoveAt = SystemClock.uptimeMillis();
            }
        }
        return super.dispatchKeyEvent(event);
    }

    private static boolean isArrow(int key) {
        return key == KeyEvent.KEYCODE_DPAD_LEFT || key == KeyEvent.KEYCODE_DPAD_RIGHT
                || key == KeyEvent.KEYCODE_DPAD_UP || key == KeyEvent.KEYCODE_DPAD_DOWN;
    }

    /**
     * Held arrows step about eight times a second, and stop briefly at the edge of a section so the pan
     * can catch up before carrying on into the next one. A fresh press is never held back.
     */
    private boolean holdStepAllowed(int key) {
        long now = SystemClock.uptimeMillis();
        if (now - lastMoveAt < HOLD_STEP_MS) return false;
        View cur = getCurrentFocus();
        if (cur == null || !(cur.getTag() instanceof Item)) return true;
        int dir = key == KeyEvent.KEYCODE_DPAD_LEFT ? View.FOCUS_LEFT : key == KeyEvent.KEYCODE_DPAD_RIGHT ? View.FOCUS_RIGHT
                : key == KeyEvent.KEYCODE_DPAD_UP ? View.FOCUS_UP : View.FOCUS_DOWN;
        View next = cur.focusSearch(dir);
        boolean crossing = next != null && next.getTag() instanceof Item && ((Item) next.getTag()).zone != ((Item) cur.getTag()).zone;
        if (crossing && now - Math.max(landedAt, lastMoveAt) < EDGE_PAUSE_MS) return false;
        return true;
    }

    @Override
    public void onBackPressed() {
        if (musicActive) {
            closeMusicView();
            return;
        }
        if (zone == 0) return;
        Room currentRoom = roomById(zone);
        Room mainRoom = roomById(0);
        if (currentRoom != null && adjacentRoom(currentRoom, View.FOCUS_LEFT) == mainRoom
                || currentRoom != null && adjacentRoom(currentRoom, View.FOCUS_RIGHT) == mainRoom
                || currentRoom != null && adjacentRoom(currentRoom, View.FOCUS_UP) == mainRoom
                || currentRoom != null && adjacentRoom(currentRoom, View.FOCUS_DOWN) == mainRoom) {
            historyBackTarget = 0;
            navigateToRoom(0);
            return;
        }
        if (roomHistory.isEmpty()) return;
        int target = roomHistory.removeLast();
        historyBackTarget = target;
        navigateToRoom(target);
    }

    private void openMusicView() {
        musicReturn = getCurrentFocus();
        musicStatusReturn = lastFocused;
        if (musicReady) {
            activateMusicRoom();
            return;
        }
        musicOpenPending = true;
        musicPreparationRequested = true;
        String permission = Build.VERSION.SDK_INT >= 33
                ? Manifest.permission.READ_MEDIA_AUDIO : Manifest.permission.READ_EXTERNAL_STORAGE;
        if (checkSelfPermission(permission) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{permission}, REQUEST_MUSIC_PERMISSION);
            return;
        }
        loadMusicLibrary();
    }

    /** Ask Android's media scanner to index audio files newly added to Downloads. */
    private void scanDownloadsForAudio() {
        File downloads = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS);
        File[] files = downloads.listFiles();
        if (files == null || files.length == 0) return;

        List<String> paths = new ArrayList<>();
        for (File file : files) {
            if (!file.isFile()) continue;
            String name = file.getName().toLowerCase(Locale.ROOT);
            if (name.endsWith(".mp3") || name.endsWith(".flac") || name.endsWith(".m4a")
                    || name.endsWith(".aac") || name.endsWith(".ogg") || name.endsWith(".opus")
                    || name.endsWith(".wav") || name.endsWith(".wma") || name.endsWith(".amr")) {
                paths.add(file.getAbsolutePath());
            }
        }
        if (paths.isEmpty()) return;

        CountDownLatch scanned = new CountDownLatch(paths.size());
        MediaScannerConnection.scanFile(this, paths.toArray(new String[0]), null,
                (path, uri) -> scanned.countDown());
        try {
            scanned.await(10, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    /** Start once in the background; Main and System remain responsive during indexing. */
    private void startMusicLibraryScan() {
        if (musicLoading || musicTracks != null) return;
        String permission = Build.VERSION.SDK_INT >= 33
                ? Manifest.permission.READ_MEDIA_AUDIO : Manifest.permission.READ_EXTERNAL_STORAGE;
        if (checkSelfPermission(permission) != PackageManager.PERMISSION_GRANTED) return;

        musicLoading = true;
        new Thread(() -> {
            scanDownloadsForAudio();
            List<MusicLibrary.Track> tracks = MusicLibrary.load(this);
            runOnUiThread(() -> {
                musicLoading = false;
                if (isFinishing() || root == null) return;
                musicTracks = tracks != null ? tracks : new ArrayList<>();
                if (musicPreparationRequested) createMusicView();
            });
        }, "Kido-MusicScan").start();
    }

    private void loadMusicLibrary() {
        if (musicReady) {
            activateMusicRoom();
            return;
        }
        if (musicTracks != null) {
            createMusicView();
            return;
        }
        startMusicLibraryScan();
    }

    private void createMusicView() {
        if (!musicPreparationRequested || musicPreparing || musicView != null || musicTracks == null) {
            return;
        }
        List<MusicLibrary.Track> tracks = musicTracks;
        log(tracks.isEmpty() ? "NO LOCAL TRACKS FOUND"
                : tracks.size() + " LOCAL TRACKS FOUND");
        musicView = new MusicView(this, tracks.size(), track -> {
            if (musicPlayer == null) musicPlayer = new MusicPlayer(this,
                    completedUri -> playNextMusicTrack(tracks, completedUri));
            if (!musicPlayer.toggle(track.uri, track.title, track.artist, track.duration)) {
                Toast.makeText(this, "Unable to play: " + track.title, Toast.LENGTH_SHORT).show();
            }
        }, this::updateMusicFocus, this::focused);
        FrameLayout.LayoutParams room = new FrameLayout.LayoutParams(
                Kido.px(1920), Kido.px(1080));
        room.leftMargin = Kido.px(ZONES[3][0]);
        room.topMargin = Kido.px(ZONES[3][1]);
        board.addView(musicView, room);
        musicPreparing = true;
        musicBuildIndex = 0;
        int generation = ++musicBuildGeneration;
        buildMusicViewBatch(generation);
    }

    private void buildMusicViewBatch(int generation) {
        if (generation != musicBuildGeneration) return;
        if (musicView == null || musicTracks == null || isFinishing()) {
            musicPreparing = false;
            return;
        }
        int end = Math.min(musicBuildIndex + MUSIC_BUILD_BATCH_SIZE, musicTracks.size());
        musicView.addTrackBatch(musicTracks, musicBuildIndex, end);
        musicBuildIndex = end;
        if (musicBuildIndex < musicTracks.size()) {
            musicView.postOnAnimation(() -> buildMusicViewBatch(generation));
            return;
        }
        musicView.finishTrackBuild();
        musicPreparing = false;
        musicReady = true;
        musicView.setVisibility(View.VISIBLE);
        if (musicOpenPending) activateMusicRoom();
    }

    private void activateMusicRoom() {
        if (musicView == null || !musicReady || musicActive) {
            return;
        }
        musicOpenPending = false;
        musicActive = true;
        showAudioTab(true);
        showMusicFooterOnly();
        launch.setVisibility(View.GONE);
        if (alert != null) alert.setVisibility(View.GONE);
        board.animate().cancel();
        // Request focus first; the shared focused() callback starts the room pan.
        musicView.requestEntryFocus(musicPlayer != null ? musicPlayer.currentUri() : null);
    }

    private void showMusicFooterOnly() {
        previousFooterZone = footerZone.getText().toString();
        footerZone.setText("SEC-05 // AUDIO ARCHIVE");
        musicHudVisibility = new int[hud.getChildCount()];
        for (int i = 0; i < hud.getChildCount(); i++) {
            musicHudVisibility[i] = hud.getChildAt(i).getVisibility();
        }
        hud.setVisibility(View.VISIBLE);
    }

    private void playNextMusicTrack(List<MusicLibrary.Track> tracks, Uri completedUri) {
        for (int i = 0; i < tracks.size(); i++) {
            if (!tracks.get(i).uri.equals(completedUri)) continue;
            int nextIndex = i + 1;
            if (nextIndex >= tracks.size()) return;

            MusicLibrary.Track next = tracks.get(nextIndex);
            if (!musicPlayer.play(next.uri, next.title, next.artist, next.duration)) {
                Toast.makeText(this, "Unable to play: " + next.title, Toast.LENGTH_SHORT).show();
            }
            return;
        }
    }

    private void updateMusicFocus(MusicLibrary.Track track) {
        log(str(R.string.log_focus, track.title.toUpperCase(Locale.ROOT)));
        long seconds = Math.max(0, track.duration / 1000);
        String duration = String.format(Locale.ROOT, "%02d:%02d", seconds / 60, seconds % 60);
        String artist = track.artist == null || track.artist.trim().isEmpty()
                || track.artist.equals("<unknown>") ? "UNKNOWN ARTIST"
                : track.artist.toUpperCase(Locale.ROOT);
        String format = MusicView.fullFormat(track.format);
        String kanji = MusicView.formatKanji(track.format);
        setStatus(kanji, format, artist + " // " + duration,
                "NOW SELECTED", MusicView.colorForDuration(track.duration));
    }
    private void restoreMusicHud() {
        renderTicker();
        if (musicHudVisibility != null && hud != null) {
            for (int i = 0; i < Math.min(musicHudVisibility.length, hud.getChildCount()); i++) {
                hud.getChildAt(i).setVisibility(musicHudVisibility[i]);
            }
            musicHudVisibility = null;
        }
        if (previousFooterZone != null && footerZone != null) {
            footerZone.setText(previousFooterZone);
            previousFooterZone = null;
        }
        // The media session may have changed while Audio was open; never restore stale HUD visibility.
        showNowPlaying();
    }

    private void closeMusicView() {
        if (!musicActive || musicView == null) return;
        View target = musicReturn != null ? musicReturn
                : sysViews.isEmpty() ? null : sysViews.get(0);
        // Restore focus first; the shared focused() callback starts the pan to System.
        if (target != null) target.requestFocus();
        musicActive = false;
        restoreMusicHud();
        showAudioTab(false);
        musicStatusReturn = null;
        musicReturn = null;
        hud.setVisibility(View.VISIBLE);
        if (rebuildPending) {
            String focusPkg = rebuildFocusPkg;
            rebuildPending = false;
            rebuildFocusPkg = null;
            build();
            View focusTarget = null;
            if (focusPkg != null) {
                for (View v : favViews) {
                    Item item = (Item) v.getTag();
                    if (item.app != null && item.app.pkg.equals(focusPkg)) focusTarget = v;
                }
                for (HexView h : hexViews) {
                    Item item = (Item) h.getTag();
                    if (item.app != null && item.app.pkg.equals(focusPkg)) focusTarget = h;
                }
            }
            if (focusTarget == null && !favViews.isEmpty()) focusTarget = favViews.get(0);
            if (focusTarget != null) focusTarget.requestFocus();
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode != REQUEST_MUSIC_PERMISSION) return;
        if (grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
            loadMusicLibrary();
        } else {
            musicOpenPending = false;
            musicPreparationRequested = false;
            Toast.makeText(this, "Audio permission is needed to browse local music.", Toast.LENGTH_LONG).show();
            if (musicReturn != null) musicReturn.requestFocus();
            musicReturn = null;
        }
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        // Pressing Home while already home: back to the first panel.
        if (!favViews.isEmpty()) favViews.get(0).requestFocus();
    }

    @Override
    protected void onResume() {
        super.onResume();
        resumed = true;

        boolean themeChanged = false;

        if (prefs.getBoolean("auto_theme", false)) {
	        int themeIndex = Kido.getAutoThemeIndex();

	        if (themeIndex != Kido.theme) {
		        Kido.loadTheme(this);
		        build();
		        themeChanged = true;
	        }
        }
        
        handler.removeCallbacksAndMessages(null);
        handler.postDelayed(goIdle, IDLE_MS);
        handler.post(dataTick);
        launch.setVisibility(View.GONE);
        hideAlert.run();
        if (prefs.getBoolean("nowplaying", false)) nowPlaying.start();
		if (musicActive) {
            appsChanged = false;
            mainOrderChanged = false;
            // Keep the Music room active until the user exits it.
        } else if (appsChanged || mainOrderChanged) {
			appsChanged = false;
			mainOrderChanged = false;
			Item last = lastFocused != null ? (Item) lastFocused.getTag() : null;
			rebuild(last != null && last.app != null ? last.app.pkg : null);
		} else if (themeChanged) {
	        if (musicView == null && !favViews.isEmpty()) favViews.get(0).requestFocus();
        } else if (lastFocused != null) {
            lastFocused.requestFocus();
        }
    }

    @Override
    protected void onPause() {
        resumed = false;
        handler.removeCallbacks(goIdle);
        handler.removeCallbacks(dataTick);
        handler.removeCallbacks(meterTick);
        nowPlaying.stop();
        super.onPause();
    }

    // ---------------------------------------------------------------- pinned apps and options

    /** The apps pinned to the main panels. First run starts from Kido.FAVORITES, topped up to five. */
    private List<String> pins(List<App> apps) {
        String saved = prefs.getString("pins", null);
        if (saved != null) return saved.isEmpty() ? new ArrayList<>() : new ArrayList<>(Arrays.asList(saved.split(",")));
        List<String> out = new ArrayList<>();
        for (String pkg : Kido.FAVORITES) {
            for (App a : apps) if (a.pkg.equals(pkg)) out.add(pkg);
        }
        for (App a : apps) if (out.size() < 5 && !out.contains(a.pkg)) out.add(a.pkg);
        savePins(out);
        return out;
    }

    private List<String> savedOrder() {
        String saved = prefs.getString("order", "");
        return saved.isEmpty() ? new ArrayList<>() : new ArrayList<>(Arrays.asList(saved.split(",")));
    }

    private void saveOrder() {
        List<String> out = new ArrayList<>();
        for (HexView h : hexViews) out.add(((Item) h.getTag()).app.pkg);
        prefs.edit().putString("order", TextUtils.join(",", out)).apply();
    }

    private void savePins(List<String> pins) {
        prefs.edit().putString("pins", TextUtils.join(",", pins)).apply();
    }

    private List<String> shownPins() {
        List<String> out = new ArrayList<>();
        for (View v : favViews) out.add(((Item) v.getTag()).app.pkg);
        return out;
    }

    private final List<TextView> hints = new ArrayList<>();

    private TextView hint() {
        TextView t = text(str(R.string.hold_ok_options), Kido.mono, 20, Kido.DIM, 0.08f);
        hints.add(t);
        t.setSingleLine(true);
        t.setGravity(Gravity.CENTER_HORIZONTAL);
        return t;
    }

    /** Hold OK on an app: move it, pin or unpin it, or open its system info page. Back closes. */
    private void openMenu(View origin, App app, boolean pinned) {
        List<String> pins = shownPins();
        int at = pins.indexOf(app.pkg);
        List<String[]> rows = new ArrayList<>();
        if (nowPlaying.active() && app.pkg.equals(nowPlaying.packageName())) {
            rows.add(new String[]{"再生", str(nowPlaying.playing() ? R.string.menu_pause : R.string.menu_play), "playpause"});
        }
        rows.add(new String[]{"隠蔽", str(R.string.menu_hide), "hide"});
        rows.add(new String[]{"改名", str(R.string.menu_rename), "rename"});
        if (pinned ? pins.size() > 1 : hexViews.size() > 1) rows.add(new String[]{"移動", str(R.string.menu_move), "move"});
        if (pinned) {
            rows.add(new String[]{"解除", str(R.string.menu_unpin), "unpin"});
        } else if (pins.size() < 5) {
            rows.add(new String[]{"固定", str(R.string.menu_pin), "pin"});
        } else {
            App last = ((Item) favViews.get(favViews.size() - 1).getTag()).app;
            rows.add(new String[]{"固定", str(R.string.menu_pin_replaces, last.look.name.toUpperCase(Locale.ROOT)), "pin"});
        }
        rows.add(new String[]{"情報", str(R.string.menu_info), "info"});
        showMenu(origin, "CH." + app.ch + " // " + app.displayName().toUpperCase(Locale.ROOT), rows,
                action -> menuAction(action, app, at));
        log(str(R.string.log_options, app.ch, app.displayName().toUpperCase(Locale.ROOT)));
    }

    /** Hold OK on Settings: sound on or off, and the color theme. */
    private void settingsMenu(View origin) {
        List<String[]> rows = new ArrayList<>();
        rows.add(new String[]{"音響", str(beeps.isOn() ? R.string.menu_sound_on : R.string.menu_sound_off), "sound"});
        rows.add(new String[]{"入力", str(inputKeyOn() ? R.string.menu_input_on : R.string.menu_input_off), "inputkey"});
        rows.add(new String[]{"帰還", str(homeInterceptOn()
                ? (inputServiceEnabled() ? R.string.menu_home_intercept_on : R.string.menu_home_intercept_needs_service)
                : R.string.menu_home_intercept_off), "homeintercept"});
        rows.add(new String[]{"音楽", str(prefs.getBoolean("nowplaying", false) ? R.string.menu_np_on : R.string.menu_np_off), "nowplaying"});
        rows.add(new String[]{"標記", str(prefs.getBoolean("logos", true) ? R.string.menu_logos_on : R.string.menu_logos_off), "logos"});

		rows.add(new String[]{"整列",
			str("recent".equals(prefs.getString("main_order", "manual"))
				? R.string.menu_main_order_recent
				: R.string.menu_main_order_manual),
			"mainorder"});
	
        boolean autoTheme = prefs.getBoolean("auto_theme", false);
        rows.add(new String[]{"自動", str(prefs.getBoolean("auto_theme", false) ? R.string.menu_auto_on : R.string.menu_auto_off), "autotheme"});
        
        String[] themes = getResources().getStringArray(R.array.theme_names);
        for (int i = 0; i < Kido.THEME_KANJI.length; i++) {
            if (!autoTheme) {
                rows.add(new String[]{Kido.THEME_KANJI[i], str(R.string.menu_theme, themes[i]) + (i == Kido.theme ? "  ◀" : ""), "theme" + i});
            }
            
        }

        if (!userHiddenApps().isEmpty()) {
	        rows.add(new String[]{"復帰", str(R.string.menu_restore), "restore"});
        }

        showMenu(origin, "KIDŌ v" + versionName() + " // GLIDIAN.DEV", rows, action -> {
            if (action.equals("sound")) {
                closeMenu();
                toggleSound();
                return;
            }
            if (action.equals("inputkey")) {
                closeMenu();
                toggleInputKey();
                return;
            }
            if (action.equals("homeintercept")) {
                closeMenu();
                toggleHomeIntercept();
                return;
            }
            if (action.equals("nowplaying")) {
                closeMenu();
                toggleNowPlaying();
                return;
            }
            if (action.equals("logos")) {
                // Logos on the main panels, or the original text-only panels. The panels rebuild either way.
                boolean on = !prefs.getBoolean("logos", true);
                prefs.edit().putBoolean("logos", on).apply();
                log(str(on ? R.string.log_logos_on : R.string.log_logos_off));
                closeMenu();
                build();
                if (!sysViews.isEmpty()) sysViews.get(sysViews.size() - 1).requestFocus();
                return;
            }
            if (action.equals("restore")) {
            	prefs.edit().remove("hidden_apps").apply();
            	log("RESTORED ALL HIDDEN APPS");
            	closeMenu();
            	build();
            	if (!sysViews.isEmpty()) sysViews.get(sysViews.size() - 1).requestFocus();
            	return;
            }	
			if (action.equals("mainorder")) {
				String next = "recent".equals(prefs.getString("main_order", "manual"))
					? "manual" : "recent";
				prefs.edit().putString("main_order", next).apply();
				closeMenu();
				build();
				if (!sysViews.isEmpty()) sysViews.get(sysViews.size() - 1).requestFocus();
				return;
			}
            if (action.equals("autotheme")) {
            	boolean on = !prefs.getBoolean("auto_theme", false);
            	int themeIndex = on ? Kido.getAutoThemeIndex() : Kido.theme;

            	prefs.edit()
            		.putBoolean("auto_theme", on)
            		.putInt("theme", themeIndex)
            		.apply();

            	if (on) Kido.applyTheme(themeIndex);

            	closeMenu();
            	build();
            	if (!sysViews.isEmpty()) sysViews.get(sysViews.size() - 1).requestFocus();
            	return;
            }

            int t = Integer.parseInt(action.substring(5));
            prefs.edit().putBoolean("auto_theme", false).putInt("theme", t).apply();
            Kido.applyTheme(t);
            log(str(R.string.log_theme, themes[t]));
            build();
            if (!sysViews.isEmpty()) sysViews.get(sysViews.size() - 1).requestFocus();
        });
    }

    /** A small menu over the screen. Each row is {kanji, label, action}; focus stays inside until Back. */
    private void showMenu(View origin, String subtitle, List<String[]> rows, Consumer<String> pick) {
        menuOrigin = origin;
        menu = new FrameLayout(this);
        menu.setBackgroundColor(0xD9000000);
        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setBackground(box(0xFF050403, Kido.AMBER, 2));
        panel.setPadding(Kido.px(34), Kido.px(26), Kido.px(34), Kido.px(30));
        LinearLayout head = row();
        head.setGravity(Gravity.BOTTOM);
        head.addView(text("操作", Kido.mincho, 58, Kido.AMBER, 0));
        head.addView(gap(16));
        head.addView(text(str(R.string.options), Kido.condBold, 34, Kido.INK, 0.16f));
        panel.addView(head);
        TextView sub = text(subtitle, Kido.mono, 24, Kido.DIM, 0.06f);
        sub.setPadding(0, Kido.px(6), 0, Kido.px(18));
        panel.addView(sub);
        List<View> options = new ArrayList<>();
        for (String[] r : rows) {
            LinearLayout o = row();
            o.setGravity(Gravity.CENTER_VERTICAL);
            o.setFocusable(true);
            o.setClickable(true);
            o.setPadding(Kido.px(20), 0, Kido.px(20), 0);
            GradientDrawable bg = box(Kido.PANEL, Kido.LINE, 2);
            o.setBackground(bg);
            TextView k = text(r[0], Kido.mincho, 32, Kido.AMBER, 0);
            TextView en = text(r[1], Kido.condBold, 30, Kido.CREAM, 0.12f);
            o.addView(k);
            o.addView(gap(18));
            o.addView(en);
            o.setOnFocusChangeListener((v, has) -> {
                bg.setColor(has ? Kido.ORANGE : Kido.PANEL);
                bg.setStroke(Kido.px(2), has ? Kido.FOCUS_RIM : Kido.LINE);
                k.setTextColor(has ? Kido.DARK_TEXT : Kido.AMBER);
                en.setTextColor(has ? Kido.DARK_TEXT : Kido.CREAM);
                if (has && SystemClock.uptimeMillis() - lastKeyAt < 400) beeps.tick();
            });
            o.setOnClickListener(v -> pick.accept(r[2]));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, Kido.px(70));
            lp.topMargin = Kido.px(12);
            panel.addView(o, lp);
            o.setId(View.generateViewId());
            options.add(o);
        }
        // Keep focus inside the menu.
        for (int i = 0; i < options.size(); i++) {
            View o = options.get(i);
            o.setNextFocusLeftId(o.getId());
            o.setNextFocusRightId(o.getId());
            o.setNextFocusUpId(options.get(Math.max(0, i - 1)).getId());
            o.setNextFocusDownId(options.get(Math.min(options.size() - 1, i + 1)).getId());
        }
        menu.addView(panel, new FrameLayout.LayoutParams(Kido.px(720), -2, Gravity.CENTER));
        root.addView(menu, root.indexOfChild(scan), match());
        menu.bringToFront();
        menu.setAlpha(0f);
        menu.animate().alpha(1f).setDuration(150).start();
        options.get(0).requestFocus();
    }

    private void closeMenu() {
        if (menu == null) return;
        root.removeView(menu);
        menu = null;
        if (menuOrigin != null) menuOrigin.requestFocus();
    }

    private void menuAction(String action, App app, int at) {
        List<String> pins = shownPins();
        switch (action) {
            case "rename":
                closeMenu();
                renameApp(app);
                return;
            case "move":
                closeMenu();
                startMove(app);
                return;
            case "playpause":
                closeMenu();
                nowPlaying.playPause();
                return;
            case "left":
                Collections.swap(pins, at, at - 1);
                break;
            case "right":
                Collections.swap(pins, at, at + 1);
                break;
            case "unpin":
                pins.remove(app.pkg);
                break;
            case "pin":
                if (pins.size() >= 5) pins.remove(pins.size() - 1);
                pins.add(app.pkg);
                break;
            case "hide": {
            	Item item = (Item) menuOrigin.getTag();
            	int index = item.zone == 1
            			? hexViews.indexOf(menuOrigin)
            			: favViews.indexOf(menuOrigin);
            	int currentZone = item.zone;

            	closeMenu();
            	setAppHidden(app.pkg, true);
            	log("HIDDEN // " + app.look.name.toUpperCase(Locale.ROOT));
            	rebuildAt(currentZone, Math.max(0, index));
            	return;
            }
            default:
                closeMenu();
                open(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + app.pkg)));
                return;
        }
        savePins(pins);
        log(str(action.equals("unpin") ? R.string.log_unpinned : action.equals("pin") ? R.string.log_pinned : R.string.log_moved,
                app.look.name.toUpperCase(Locale.ROOT)));
        rebuild(app.pkg);
    }

    /** Edits an app's Apps-view label; the package name and Android launcher label remain unchanged. */
    private void renameApp(App app) {
        EditText input = new EditText(this);
        input.setSingleLine(true);
        input.setTextSize(24);
        input.setTextColor(Kido.CREAM);
        input.setHintTextColor(Kido.DIM);        input.setHint(str(R.string.rename_hint));
        input.setPadding(Kido.px(18), Kido.px(14), Kido.px(18), Kido.px(14));        input.setSelectAllOnFocus(true);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        input.setImeOptions(EditorInfo.IME_ACTION_DONE | EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        input.setText(app.displayName());
        input.setSelection(input.length());

        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle(R.string.rename_app)
                .setView(input)
                .setPositiveButton(R.string.save, (d, which) -> {
                    String name = input.getText().toString().trim();
                    app.customName = name.isEmpty() ? null : name;
                    SharedPreferences.Editor edit = prefs.edit();
                    String key = "app_name:" + app.pkg;
                    if (app.customName == null) edit.remove(key);
                    else edit.putString(key, app.customName);
                    edit.apply();

                    for (HexView hex : hexViews) {
                        Item item = (Item) hex.getTag();
                        if (item.app != null && item.app.pkg.equals(app.pkg)) {
                            hex.setDisplayName(app.displayName());
                        }
                    }
                    for (TextView line : linkRows) {
                        App linked = (App) line.getTag();
                        if (linked != null) {
                            boolean focused = getCurrentFocus() != null && getCurrentFocus().getTag() instanceof Item
                                    && ((Item) getCurrentFocus().getTag()).app == linked;
                            line.setText((focused ? "▶ " : "  ") + "CH." + linked.ch + " "
                                    + linked.displayName().toUpperCase(Locale.ROOT));
                        }
                    }
                    View current = getCurrentFocus();
                    if (current != null && current.getTag() instanceof Item) {
                        Item item = (Item) current.getTag();
                        if (item.zone == 1 && item.app == app) showStatus(current);
                    }
                    log("RENAMED // " + app.displayName().toUpperCase(Locale.ROOT));
                })
                .setNegativeButton(R.string.cancel, null)
                .create();
        input.setOnEditorActionListener((v, actionId, event) -> {
            boolean enter = event != null && event.getKeyCode() == KeyEvent.KEYCODE_ENTER
                    && event.getAction() == KeyEvent.ACTION_UP;
            if (actionId == EditorInfo.IME_ACTION_DONE || enter) {
                dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
                return true;
            }
            return false;
        });
        dialog.setOnShowListener(d -> {
            input.requestFocus();
            if (dialog.getWindow() != null) {
                dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE);
            }
            input.post(() -> {
                InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
                if (imm != null) imm.showSoftInput(input, InputMethodManager.SHOW_IMPLICIT);
            });
        });
        dialog.show();
    }

    /** Rebuilds the whole screen (after pins or installed apps change) and puts focus back on an app if it can. */
    private void rebuild(String focusPkg) {
        if (musicActive) {
            rebuildPending = true;
            rebuildFocusPkg = focusPkg;
            return;
        }
        build();
        if (focusPkg == null) return;
        View target = null;
        for (View v : favViews) if (((Item) v.getTag()).app.pkg.equals(focusPkg)) target = v;
        for (HexView h : hexViews) if (((Item) h.getTag()).app.pkg.equals(focusPkg)) target = h;
        if (target == null) return;
        Item it = (Item) target.getTag();
        if (it.zone != zone) {
            // Stay on the section the app is in, without panning over from the main panels.
            zone = it.zone;
            board.animate().cancel();
            board.setTranslationX(-Kido.px(ZONES[zone][0]));
            board.setTranslationY(-Kido.px(ZONES[zone][1]));
            showTabs(zone);
            footerZone.setText("SEC-0" + (zone + 1) + " // " + str(ZONE_TABS[zone]));
        }
        if (it.zone == 1) scrollHive(it.row, false);
        target.requestFocus();
    }

    private void rebuildAt(int targetZone, int index) {
        if (musicActive) {
            rebuildPending = true;
            Item current = lastFocused != null ? (Item) lastFocused.getTag() : null;
            rebuildFocusPkg = current != null && current.app != null ? current.app.pkg : null;
            return;
        }
    	build();

    	View target = null;
    	List<? extends View> views = targetZone == 0 ? favViews
    			: targetZone == 1 ? hexViews : sysViews;

    	if (!views.isEmpty()) {
    		target = views.get(Math.min(index, views.size() - 1));
    	}

    	// If the section is empty, fall back to another available section.
    	if (target == null && !favViews.isEmpty()) target = favViews.get(0);
    	if (target == null && !hexViews.isEmpty()) target = hexViews.get(0);
    	if (target == null && !sysViews.isEmpty()) target = sysViews.get(sysViews.size() - 1);
    	if (target == null) return;

    	Item item = (Item) target.getTag();
    	zone = item.zone;

    	board.animate().cancel();
    	board.setTranslationX(-Kido.px(ZONES[zone][0]));
    	board.setTranslationY(-Kido.px(ZONES[zone][1]));
    	showTabs(zone);
    	footerZone.setText("SEC-0" + (zone + 1) + " // " + str(ZONE_TABS[zone]));

    	if (zone == 1) scrollHive(item.row, false);
    	target.requestFocus();
    }

    // ---------------------------------------------------------------- moving an app

    private View moving;            // the tile being moved with the arrows, or null
    private ValueAnimator movePulse;

    /** MOVER: the tile lights up red and the arrows carry it to a new place; OK drops it, Back cancels. */
    private void startMove(App app) {
        View v = null;
        for (View f : favViews) if (((Item) f.getTag()).app == app) v = f;
        for (HexView h : hexViews) if (((Item) h.getTag()).app == app) v = h;
        if (v == null) return;
        moving = v;
        v.requestFocus();
        swapAt = -1;
        glowBehind(v);
        pulse(zoneGlow[((Item) v.getTag()).zone]);
        for (TextView h : hints) h.setText(str(R.string.move_hint));
        setStatus("移動", str(R.string.moving), str(R.string.move_pick, app.look.name.toUpperCase(Locale.ROOT)),
                str(R.string.move_drop), Kido.WARN);
        beeps.section();
        log(str(R.string.log_move, app.look.name.toUpperCase(Locale.ROOT)));
    }

    /** One step of a move: the tile takes the next place and the others slide over to make room. */
    private void moveStep(int key) {
        Item it = (Item) moving.getTag();
        boolean hive = it.zone == 1;
        List<View> seq = new ArrayList<>(hive ? hexViews : favViews);
        int i = seq.indexOf(moving), n = seq.size(), j = i;
        // Up from the first row, or Left past the first hex (the way back to MAIN when browsing), carries the app
        // up to the main panels.
        boolean up = key == KeyEvent.KEYCODE_DPAD_UP && it.row == 0, left = key == KeyEvent.KEYCODE_DPAD_LEFT && i == 0;
        if (hive && (up || left) && !favViews.isEmpty()) {
            startSwap(left);
            return;
        }
        if (key == KeyEvent.KEYCODE_DPAD_LEFT) j = i - 1;
        else if (key == KeyEvent.KEYCODE_DPAD_RIGHT) j = i + 1;
        else if (hive) {
            float[] here = hexSlot(i);
            int row = (int) here[2] + (key == KeyEvent.KEYCODE_DPAD_DOWN ? 1 : -1);
            float best = Float.MAX_VALUE;
            for (int k = 0; k < n; k++) {
                float[] s = hexSlot(k);
                if ((int) s[2] != row) continue;
                float d = Math.abs(s[0] - here[0]);
                if (d < best) {
                    best = d;
                    j = k;
                }
            }
        }
        if (j < 0 || j >= n || j == i) return;
        seq.remove(i);
        seq.add(j, moving);
        int movedRow = 0;
        for (int k = 0; k < n; k++) {
            View v = seq.get(k);
            float x = hive ? hexSlot(k)[0] : 122 + k * 340, y = hive ? hexSlot(k)[1] : 452;
            FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) v.getLayoutParams();
            int nx = Kido.px(x), ny = Kido.px(y);
            if (lp.leftMargin != nx || lp.topMargin != ny) {
                // Jump to the new place in the layout, then slide there from where it was on screen.
                float ox = v.getX(), oy = v.getY();
                lp.leftMargin = nx;
                lp.topMargin = ny;
                v.setLayoutParams(lp);
                v.setTranslationX(ox - nx);
                v.setTranslationY(oy - ny);
            }
            if (hive) {
                int row = (int) hexSlot(k)[2];
                v.setTag(new Item(1, ((Item) v.getTag()).app, row));
                if (v == moving) movedRow = row;
            }
        }
        if (hive) {
            hexViews.clear();
            for (View v : seq) hexViews.add((HexView) v);
            scrollHive(movedRow, true);
            hiveMoved = true;
        } else {
            favViews.clear();
            favViews.addAll(seq);
            for (View v : favViews) {
                v.animate().translationX(0).translationY(v == moving ? -Kido.px(12) : 0)
                        .setDuration(240).setInterpolator(fluid).start();
            }
        }
        glowBehind(moving);
        beeps.tick();
    }

    private int swapAt = -1;        // while moving an app up into the main panels: the panel it would replace

    /**
     * Up from the first row while moving: KIDŌ shows the main panels and lets you pick which one to swap. Up starts
     * on the panel above the app; Left comes in from the right, on the last panel, and more Left walks along.
     */
    private void startSwap(boolean fromRight) {
        App app = ((Item) moving.getTag()).app;
        int x = Math.round(moving.getX() / Math.max(1f, Kido.scale));
        swapAt = fromRight ? favViews.size() - 1 : Math.max(0, Math.min(favViews.size() - 1, Math.round((x - 122) / 340f)));
        moveTo(0);
        showSwap(app);
    }

    private void showSwap(App app) {
        View target = favViews.get(swapAt);
        App out = ((Item) target.getTag()).app;
        for (View f : favViews) {
            f.animate().translationY(f == target ? -Kido.px(12) : 0).setDuration(200).setInterpolator(fluid).start();
        }
        GlowView g = zoneGlow[0];
        hiveMoved = false;
        glowBehind(target);
        pulse(g);
        setStatus("移動", str(R.string.swap), str(R.string.swap_for, app.look.name.toUpperCase(Locale.ROOT),
                out.look.name.toUpperCase(Locale.ROOT)), str(R.string.swap_ok), Kido.WARN);
        beeps.tick();
    }

    private void swapStep(int key) {
        App app = ((Item) moving.getTag()).app;
        if (key == KeyEvent.KEYCODE_DPAD_DOWN) {
            // Back down into the honeycomb, still moving.
            for (View f : favViews) f.animate().translationY(0).setDuration(200).start();
            swapAt = -1;
            moveTo(1);
            glowBehind(moving);
            pulse(zoneGlow[1]);
            setStatus("移動", str(R.string.moving), str(R.string.move_pick, app.look.name.toUpperCase(Locale.ROOT)),
                    str(R.string.move_drop), Kido.WARN);
            return;
        }
        int next = swapAt + (key == KeyEvent.KEYCODE_DPAD_LEFT ? -1 : key == KeyEvent.KEYCODE_DPAD_RIGHT ? 1 : 0);
        if (next < 0 || next >= favViews.size() || next == swapAt) return;
        swapAt = next;
        showSwap(app);
    }

    /** The moved app takes the chosen main panel; the app that was there goes to the moved app's place. */
    private void commitSwap() {
        App in = ((Item) moving.getTag()).app;
        App out = ((Item) favViews.get(swapAt).getTag()).app;
        List<String> pins = shownPins();
        pins.set(swapAt, in.pkg);
        savePins(pins);
        List<String> order = new ArrayList<>();
        for (HexView h : hexViews) {
            String pkg = ((Item) h.getTag()).app.pkg;
            order.add(pkg.equals(in.pkg) ? out.pkg : pkg);
        }
        prefs.edit().putString("order", TextUtils.join(",", order)).apply();
        if (movePulse != null) movePulse.cancel();
        movePulse = null;
        moving = null;
        swapAt = -1;
        log(str(R.string.log_swap, in.look.name.toUpperCase(Locale.ROOT), out.look.name.toUpperCase(Locale.ROOT)));
        rebuild(in.pkg);
    }

    private void pulse(GlowView g) {
        if (movePulse != null) movePulse.cancel();
        movePulse = null;
        for (GlowView other : zoneGlow) if (other != null && other != g) other.setAlpha(0f);
        if (g == null) return;
        movePulse = ValueAnimator.ofFloat(1f, 0.35f);
        movePulse.setDuration(650);
        movePulse.setRepeatMode(ValueAnimator.REVERSE);
        movePulse.setRepeatCount(ValueAnimator.INFINITE);
        movePulse.addUpdateListener(a -> g.setAlpha((float) a.getAnimatedValue()));
        movePulse.start();
    }

    /** OK keeps the new order (and renumbers the channels); Back puts everything back as it was. */
    private void finishMove(boolean keep) {
        if (moving == null) return;
        if (swapAt >= 0) {
            if (keep) {
                commitSwap();
                return;
            }
            swapAt = -1;
        }
        Item it = (Item) moving.getTag();
        if (keep) {
            if (it.zone == 0) savePins(shownPins());
            else saveOrder();
        }
        if (movePulse != null) movePulse.cancel();
        movePulse = null;
        moving = null;
        log(str(keep ? R.string.log_moved : R.string.log_unchanged, it.app.look.name.toUpperCase(Locale.ROOT)));
        rebuild(it.app.pkg);
    }

    /** The place of the k-th hex in reading order: x, y and row, in alternating rows of five and four. */
    private static float[] hexSlot(int k) {
        int row = 0, start = 0;
        while (true) {
            int per = row % 2 == 0 ? 5 : 4;
            if (k < start + per) {
                int c = k - start;
                return new float[]{150 + c * 246 + (row % 2 == 1 ? 123 : 0), 452 + row * 214, row};
            }
            start += per;
            row++;
        }
    }


    /** Apps installed, removed or updated: rebuild now if KIDŌ is on screen, otherwise when it comes back. */
    private final BroadcastReceiver packageWatch = new BroadcastReceiver() {
        @Override
        public void onReceive(Context c, Intent i) {
            if (resumed && menu == null && launch.getVisibility() != View.VISIBLE) rebuild(null);
            else appsChanged = true;
        }
    };

    // ---------------------------------------------------------------- readouts and log

    /** Refreshes the data block under the clock once a second, and keeps the log ticking over when idle. */
    private final Runnable dataTick = new Runnable() {
        @Override
        public void run() {
            int linked = 0;
            String on = str(R.string.linked);
            for (TextView t : inputMeta.values()) if (on.contentEquals(t.getText())) linked++;
            long up = SystemClock.elapsedRealtime() / 1000;
            updateWifi();
            String date = dateLine();
            if (!date.contentEquals(dateText.getText())) dateText.setText(date);
            dataValues.setText(String.format(Locale.ROOT, "%04d  OK\n%d MB\n%02d:%02d:%02d\n%d // %d ",
                    sysCheck, freeMb(), up / 3600, up / 60 % 60, up % 60, inputCount, linked) + str(R.string.linked_short));
            if (npPanel.getVisibility() == View.VISIBLE) {
                long t = nowPlaying.elapsedSeconds();
                if (t >= 0) npTime.showElapsed(t, nowPlaying.totalSeconds());
            }
            renderTicker();
            if (SystemClock.uptimeMillis() - lastLogAt > 6000) {
                log(str(R.string.sys_check_log, ++sysCheck, new Random().nextInt(0x10000)));
            }
            handler.postDelayed(this, 1000);
        }
    };

    /** Adds a line to the footer log. The newest entry is bright; the two before it trail off to the right. */
    private void log(String line) {
        lastLogAt = SystemClock.uptimeMillis();
        logLines.add(0, line);
        while (logLines.size() > 3) logLines.remove(3);
        renderTicker();
    }

    /** The footer: a live clock (it ticks every second, like the big one) and the latest log lines after it. */
    private void renderTicker() {
        if (ticker == null) return;
        SpannableStringBuilder sb = new SpannableStringBuilder();
        String now = new SimpleDateFormat("HH:mm:ss", Locale.US).format(new Date());
        sb.append(now);
        sb.setSpan(new ForegroundColorSpan(Kido.AMBER), 0, sb.length(), 0);
        for (int i = 0; i < logLines.size(); i++) {
            sb.append(i == 0 ? "  " : "   //   ");
            int start = sb.length();
            sb.append(logLines.get(i));
            if (i == 0) sb.setSpan(new ForegroundColorSpan(Kido.INK), start, sb.length(), 0);
        }
        ticker.setText(sb);
    }

    /** Real Wi-Fi strength for the signal bars and link readouts. A wired connection shows full bars. */
    private void updateWifi() {
        long startedAt = startupWifiLogged ? 0 : SystemClock.elapsedRealtime();
        ConnectivityManager cm = (ConnectivityManager) getSystemService(CONNECTIVITY_SERVICE);
        NetworkCapabilities caps = cm.getNetworkCapabilities(cm.getActiveNetwork());
        WifiManager wm = (WifiManager) getApplicationContext().getSystemService(WIFI_SERVICE);
        // Checked by transport: Android hides the Wi-Fi network id from apps without location access.
        boolean onWifi = caps != null && caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI);
        wifiConnected = onWifi;
        WifiInfo info = onWifi && wm != null ? wm.getConnectionInfo() : null;
        String quality;
        if (info != null && info.getRssi() > -127) {
            wifiLevel = WifiManager.calculateSignalLevel(info.getRssi(), 21) / 20f;
            wifiRate = info.getLinkSpeed() + " MBPS // " + info.getRssi() + " DBM";
            quality = str(wifiLevel > 0.7f ? R.string.wifi_strong : wifiLevel > 0.45f ? R.string.wifi_good
                    : wifiLevel > 0.25f ? R.string.wifi_fair : R.string.wifi_weak);
        } else if (caps != null) {
            wifiLevel = 1f;
            wifiRate = str(R.string.wired_ok);
            quality = str(R.string.wired);
        } else {
            wifiLevel = 0f;
            wifiRate = str(R.string.no_link);
            quality = str(R.string.offline);
        }
        readLink.setText(quality);
        readLink.setTextColor(wifiLevel > 0.45f ? Kido.GREEN : wifiLevel > 0.25f ? Kido.AMBER : Kido.WARN);
        readPills.setLevel(wifiLevel);
        detailPills.setLevel(wifiLevel);
        detailRate.setText(wifiRate);
        if (!startupWifiLogged) {
            startupWifiLogged = true;
            traceStartupDuration("first Wi-Fi status check", startedAt);
        }
    }

    /** When an app was last updated, e.g. 12 OCT, with the year added if it isn't this year. */
    private String updatedOn(String pkg) {
        long startedAt = startupUpdatedLogged ? 0 : SystemClock.elapsedRealtime();
        try {
            long t = getPackageManager().getPackageInfo(pkg, 0).lastUpdateTime;
            boolean thisYear = new SimpleDateFormat("yyyy", Locale.US).format(new Date(t))
                    .equals(new SimpleDateFormat("yyyy", Locale.US).format(new Date()));
            return dateText(thisYear ? "dd MMM" : "dd MMM yy", t);
        } catch (PackageManager.NameNotFoundException e) {
            return "--";
        } finally {
            if (!startupUpdatedLogged) {
                startupUpdatedLogged = true;
                traceStartupDuration("first app last-updated lookup [" + pkg + "]", startedAt);
            }
        }
    }

    private long freeMb() {
        ActivityManager.MemoryInfo info = new ActivityManager.MemoryInfo();
        ((ActivityManager) getSystemService(ACTIVITY_SERVICE)).getMemoryInfo(info);
        return info.availMem / (1024 * 1024);
    }

    // ---------------------------------------------------------------- the Input button helper

    /** True if an entry in the enabled accessibility services (full or short form) is KIDŌ's own helper. */
    private boolean isInputService(String entry) {
        return new ComponentName(this, InputKeyService.class).equals(ComponentName.unflattenFromString(entry));
    }

    private boolean inputServiceEnabled() {
        String list = Settings.Secure.getString(getContentResolver(), Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
        if (list != null) for (String s : list.split(":")) if (isInputService(s)) return true;
        return false;
    }

    private boolean inputKeyOn() {
        // Preserve the previous release's setting for users who already enabled the Input helper.
        if (!prefs.contains("inputkey")) {
            boolean legacyEnabled = !prefs.contains("intercept_home") && inputServiceEnabled();
            prefs.edit().putBoolean("inputkey", legacyEnabled).apply();
            return legacyEnabled;
        }
        return prefs.getBoolean("inputkey", false);
    }

    private boolean homeInterceptOn() {
        return prefs.getBoolean("intercept_home", false);
    }

    /** Android requires the user to enable accessibility services in system settings. */
    private void openInputServiceSettings() {
        try {
            startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (ActivityNotFoundException e) {
            flashToast("入力", str(R.string.input_open_accessibility_settings_failed));
        }
    }

    /** The Input button helper and Home interception share one lightweight key-filter service. */
    private void toggleInputKey() {
        boolean on = !inputKeyOn();
        prefs.edit().putBoolean("inputkey", on).apply();
        log(str(on ? R.string.log_input_on : R.string.log_input_off));
        if (on && !inputServiceEnabled()) {            flashToast("入力", str(R.string.input_enable_service));
            openInputServiceSettings();        } else {
            flashToast("入力", str(on ? R.string.input_on_toast : R.string.input_off_toast));
        }
    }

    /** Intercepts the remote's Home key and brings KIDŌ forward instead of the system launcher. */
    private void toggleHomeIntercept() {
        boolean on = !homeInterceptOn();
        prefs.edit().putBoolean("intercept_home", on).apply();
        log(str(on ? R.string.log_home_intercept_on : R.string.log_home_intercept_off));
        if (on && !inputServiceEnabled()) {
            flashToast("ホーム", str(R.string.home_intercept_enable_service));
            openInputServiceSettings();
        } else {
            flashToast("ホーム", str(on ? R.string.home_intercept_on_toast : R.string.home_intercept_off_toast));
        }
    }

    /**
     * NOW PLAYING on or off. It needs notification access, which Android only lets the user give: KIDŌ opens
     * the TV's notification access screen if it has one, and shows the adb command either way (many TVs hide
     * that screen). Turning it off stops reading at once; taking the access back is the adb command it shows.
     */
    private void toggleNowPlaying() {
        boolean on = !prefs.getBoolean("nowplaying", false);
        prefs.edit().putBoolean("nowplaying", on).apply();
        String component = NowPlaying.listener(this).flattenToShortString();
        log(str(on ? R.string.log_np_on : R.string.log_np_off));
        if (!on) {
            nowPlaying.stop();
            flashToast("音楽", str(R.string.np_off_toast, component));
            return;
        }
        if (nowPlaying.start()) {
            flashToast("音楽", str(R.string.np_on_toast));
            return;
        }
        flashToast("音楽", str(R.string.np_needs_access, component));
        try {
            startActivity(new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (ActivityNotFoundException e) {
            // No such screen on this TV: the adb command in the strip is the way.
        }
    }

    private void toggleSound() {
        boolean on = !beeps.isOn();
        beeps.setOn(on);
        prefs.edit().putBoolean("sound", on).apply();
        beeps.tick();
        flashToast("音響", str(on ? R.string.sound_on_toast : R.string.sound_off_toast));
        log(str(on ? R.string.log_sound_on : R.string.log_sound_off));
    }

    // ---------------------------------------------------------------- input alert

    private final TvInputManager.TvInputCallback inputWatch = new TvInputManager.TvInputCallback() {
        @Override
        public void onInputStateChanged(String inputId, int state) {
            TextView meta = inputMeta.get(inputId);
            if (meta == null) {
                refreshSoon();      // a CEC device on a port changed: its name may have changed too
                return;
            }
            boolean linked = state == TvInputManager.INPUT_STATE_CONNECTED;
            refreshDevices();
            if (linked && resumed) showAlert(inputId);
        }

        @Override
        public void onInputAdded(String inputId) {
            // A console that turns on announces itself over HDMI-CEC as a new input under its port.
            TvInputManager tim = (TvInputManager) getSystemService(TV_INPUT_SERVICE);
            TvInputInfo info = tim != null ? tim.getTvInputInfo(inputId) : null;
            String port = info != null ? info.getParentId() : null;
            boolean isNew = port != null && inputMeta.containsKey(port) && cecSeen.get(port) == null;
            refreshDevices();
            if (isNew && cecSeen.get(port) != null && resumed) showAlert(port);
        }

        @Override
        public void onInputRemoved(String inputId) {
            refreshSoon();
        }

        @Override
        public void onInputUpdated(String inputId) {
            refreshSoon();
        }

        @Override
        public void onTvInputInfoUpdated(TvInputInfo info) {
            refreshSoon();
        }
    };

    private final Runnable refreshDevicesRun = this::refreshDevices;

    /** CEC devices often announce themselves in a burst; wait for it to settle before relabeling. */
    private void refreshSoon() {
        handler.removeCallbacks(refreshDevicesRun);
        handler.postDelayed(refreshDevicesRun, 400);
    }

    /** Refreshes HDMI connection status while keeping each port's fixed label. */
    private void refreshDevices() {
        TvInputManager tim = (TvInputManager) getSystemService(TV_INPUT_SERVICE);
        if (tim == null) return;
        for (Map.Entry<String, TextView> e : inputNameViews.entrySet()) {
            String id = e.getKey();
            String port = inputPortLabel.get(id);
            String shown = port;
            if (!shown.contentEquals(e.getValue().getText())) {
                e.getValue().setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, Kido.px(30));
                e.getValue().setText(shown);
                fitLine(e.getValue(), inputNameWidth > 0 ? inputNameWidth : Kido.px(146));
            }
            String left = str(R.string.port_n, inputPortNo.get(id));
            TextView ml = inputPortViews.get(id);
            if (ml != null) ml.setText(left);
            String cec = cecDeviceOn(tim, id);
            cecSeen.put(id, cec);
            boolean linked = tim.getInputState(id) == TvInputManager.INPUT_STATE_CONNECTED || cec != null;
            String state = str(linked ? R.string.linked : R.string.empty);
            TextView meta = inputMeta.get(id);
            if (meta != null && !state.contentEquals(meta.getText())) meta.setText(state);
            String[] st = inputStatus.get(id);
            if (st != null) {
                st[2] = shown + " // " + left;
                st[3] = state;
            }
            inputLabels.put(id, shown);
        }
        if (lastFocused != null && lastFocused.getTag() instanceof Item) {
            Item focusedItem = (Item) lastFocused.getTag();
            if (focusedItem.zone == 2) updateSystemInfo(focusedItem);
        }
        if (alertInput != null && alert != null && alert.getVisibility() == View.VISIBLE) {
            alertDetail.setText(str(R.string.signal_locked, inputLabels.get(alertInput)));
        }
    }

    /** The name an HDMI-CEC device on this port announces, or null when the TV lists none under it. */
    private String cecDeviceOn(TvInputManager tim, String portId) {
        if (tim == null || portId == null) return null;
        long startedAt = SystemClock.elapsedRealtime();
        List<TvInputInfo> infos = tim.getTvInputList();
        long queryMs = SystemClock.elapsedRealtime() - startedAt;
        startedAt = SystemClock.elapsedRealtime();
        String result = null;
        for (TvInputInfo info : infos) {
            if (!portId.equals(info.getParentId())) continue;
            result = nameOf(info, true);
            if (result != null) break;
        }
        long scanMs = SystemClock.elapsedRealtime() - startedAt;
        if (SystemClock.elapsedRealtime() - startupStartedAt < 10000) {
            android.util.Log.d("KidoStartup", "system CEC scan [" + portId + "] input list " + queryMs
                    + "ms, scan/label " + scanMs + "ms, inputs " + infos.size()
                    + ", result " + (result != null ? result : "none"));
        }
        return result;
    }

    /** Extracts the physical HDMI port number from the TV's existing input label. */
    private int hdmiPortNumber(String label, int fallback) {
        if (label == null) return fallback;
        String upper = label.toUpperCase(Locale.ROOT);
        int hdmi = upper.indexOf("HDMI");
        if (hdmi < 0) return fallback;
        int i = hdmi + 4;
        while (i < upper.length() && !Character.isDigit(upper.charAt(i))) i++;
        if (i == upper.length()) return fallback;
        int end = i;
        while (end < upper.length() && Character.isDigit(upper.charAt(end))) end++;
        try {
            return Integer.parseInt(upper.substring(i, end));
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    private String nameOf(TvInputInfo info, boolean orLabel) {
        CharSequence custom = info.loadCustomLabel(this);
        if (custom != null && custom.toString().trim().length() > 0) return custom.toString().trim().toUpperCase(Locale.ROOT);
        if (!orLabel) return null;
        CharSequence label = info.loadLabel(this);
        return label != null && label.toString().trim().length() > 0 ? label.toString().trim().toUpperCase(Locale.ROOT) : null;
    }

    /** The panel that drops in when something is plugged into an HDMI port. OK switches to it. */
    private void buildAlert() {
        alert = new FrameLayout(this);
        alert.setBackground(box(0xFF050403, Kido.WARN, 3));
        alert.setVisibility(View.GONE);
        FrameLayout pulse = new FrameLayout(this);
        place(pulse, new Stripes(this, Kido.WARN), 0, 0, 1240, 26);
        place(pulse, new Stripes(this, Kido.WARN), 0, 254, 1240, 26);
        TextView k = text("入力検知", Kido.mincho, 110, Kido.WARN, 0);
        k.setTextScaleX(0.8f);
        k.setShadowLayer(Kido.px(24), 0, 0, Kido.withAlpha(Kido.WARN, 0.8f));
        place(pulse, k, 40, 74, -1, -1);
        place(pulse, text(str(R.string.input_detected), Kido.condBold, 52, Kido.WARN, 0.14f), 470, 62, -1, -1);
        alert.addView(pulse, match());
        alertDetail = text("", Kido.mono, 28, Kido.CREAM, 0.04f);
        place(alert, alertDetail, 474, 134, 740, -1);
        place(alert, text(str(R.string.alert_keys), Kido.mono, 22, Kido.DIM, 0.06f), 474, 192, -1, -1);
        place(root, alert, 340, 400, 1240, 280);
        unclip(k);
        // A slow pulse, well under three flashes a second.
        alertPulse = ValueAnimator.ofFloat(1f, 0.45f);
        alertPulse.setDuration(700);
        alertPulse.setRepeatMode(ValueAnimator.REVERSE);
        alertPulse.setRepeatCount(ValueAnimator.INFINITE);
        alertPulse.addUpdateListener(a -> pulse.setAlpha((float) a.getAnimatedValue()));
    }

    private void showAlert(String inputId) {
        alertInput = inputId;
        String label = inputLabels.get(inputId);
        alertDetail.setText(str(R.string.signal_locked, label));
        alert.animate().cancel();
        alert.setVisibility(View.VISIBLE);
        alert.setAlpha(0f);
        alert.setTranslationY(-Kido.px(40));
        alert.animate().alpha(1f).translationY(0).setDuration(300).setInterpolator(new DecelerateInterpolator(2f)).start();
        alertPulse.start();
        beeps.alert();
        log(str(R.string.log_alert, label));
        handler.removeCallbacks(hideAlert);
        handler.postDelayed(hideAlert, 8000);
    }

    private final Runnable hideAlert = () -> {
        handler.removeCallbacks(this.hideAlert);
        if (alert.getVisibility() != View.VISIBLE) return;
        alert.animate().cancel();
        alert.animate().alpha(0f).setDuration(250).withEndAction(() -> {
            alert.setVisibility(View.GONE);
            alertPulse.cancel();
        }).start();
    };

    // ---------------------------------------------------------------- small helpers

    /** A string from resources, filled in with Locale.ROOT so numbers always come out as plain digits. */
    private String str(int id, Object... args) {
        String s = getString(id);
        return args.length == 0 ? s : String.format(Locale.ROOT, s, args);
    }

    private TextView text(String s, Typeface tf, float size, int color, float spacing) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTypeface(tf);
        t.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, Kido.px(size));
        t.setTextColor(color);
        t.setIncludeFontPadding(false);
        if (spacing != 0) t.setLetterSpacing(spacing);
        return t;
    }

    /** Shrinks a single-line label until it fits the width, for long device names on narrow input boxes. */
    private static void fitLine(TextView t, int width) {
        if (width <= 0) return;
        float size = t.getTextSize();
        Paint p = new Paint(t.getPaint());
        p.setTextSize(size);
        float w = p.measureText(t.getText().toString());
        if (w > width) t.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, size * width / w * 0.98f);
    }

    /** Shrinks the text until its longest word fits on one line, so names never break mid-word. */
    private static void fitWords(TextView t, int width) {
        Paint p = new Paint(t.getPaint());
        float size = t.getTextSize();
        for (String word : t.getText().toString().split(" ")) {
            p.setTextSize(size);
            float w = p.measureText(word);
            if (w > width) size = size * width / w;
        }
        t.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, size);
    }

    /** Lets a glowing view draw its shadow past its own edges by turning off clipping in every parent above it. */
    private static void unclip(View v) {
        for (android.view.ViewParent p = v.getParent(); p instanceof ViewGroup; p = p.getParent()) {
            ((ViewGroup) p).setClipChildren(false);
        }
    }

    private String dateLine() {
        return dateText("EEE dd MMM yyyy", System.currentTimeMillis()) + "  //  " + str(R.string.system_nominal);
    }

    /** A date in the interface's language, in capitals and without abbreviation dots (MIÉ 21 OCT, not mié. 21 oct.). */
    private String dateText(String pattern, long time) {
        Locale l = Kido.dateLocale(this);
        return new SimpleDateFormat(pattern, l).format(new Date(time)).replace(".", "").toUpperCase(l);
    }

    private String versionName() {
        try {
            return getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
        } catch (Exception e) {
            return "";
        }
    }

    private LinearLayout row() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.HORIZONTAL);
        return l;
    }

    private View gap(float w) {
        View v = new View(this);
        v.setLayoutParams(new LinearLayout.LayoutParams(Kido.px(w), 1));
        return v;
    }

    /** A 6px rule in the app's color with a soft glow; negative margins keep the spacing of a plain rule. */
    private View glowRule(int color) {
        GlowView g = new GlowView(this, Kido.px(14), false);
        g.setColor(color);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, Kido.px(34));
        lp.topMargin = -Kido.px(14);
        lp.bottomMargin = -Kido.px(14);
        g.setLayoutParams(lp);
        return g;
    }

    private static GradientDrawable box(int fill, int stroke, float strokeWidth) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(fill);
        if (stroke != 0) d.setStroke(Kido.px(strokeWidth), stroke);
        return d;
    }

    private static FrameLayout.LayoutParams match() {
        return new FrameLayout.LayoutParams(-1, -1);
    }

    /** Places a child on the 1920x1080 grid; a negative width or height means wrap content. */
    private static void place(ViewGroup parent, View v, float x, float y, float w, float h) {
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                w < 0 ? -2 : Kido.px(w), h < 0 ? -2 : Kido.px(h));
        lp.leftMargin = Kido.px(x);
        lp.topMargin = Kido.px(y);
        parent.addView(v, lp);
    }

    private static String randomBits(int n) {
        StringBuilder b = new StringBuilder();
        Random r = new Random();
        for (int i = 0; i < n; i++) b.append(r.nextBoolean() ? '1' : '0');
        return b.toString();
    }

    /** A small play or pause mark, drawn rather than typed so it doesn't depend on a font having the symbol. */
    static final class PlayGlyph extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path path = new Path();
        private boolean playing;

        PlayGlyph(Context c) {
            super(c);
        }

        void set(boolean playing, int color) {
            this.playing = playing;
            paint.setColor(color);
            invalidate();
        }

        @Override
        protected void onDraw(Canvas c) {
            float w = getWidth(), h = getHeight();
            if (playing) {
                path.reset();
                path.moveTo(0, 0);
                path.lineTo(w, h / 2);
                path.lineTo(0, h);
                path.close();
                c.drawPath(path, paint);
            } else {
                c.drawRect(0, 0, w * 0.36f, h, paint);
                c.drawRect(w * 0.64f, 0, w, h, paint);
            }
        }
    }

    /** Diagonal hazard stripes. */
    static final class Stripes extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path path = new Path();

        Stripes(Context c, int color) {
            super(c);
            paint.setColor(color);
        }

        @Override
        protected void onDraw(Canvas c) {
            float h = getHeight(), step = Kido.px(44), band = Kido.px(22);
            path.reset();
            for (float x = -h; x < getWidth() + h; x += step) {
                path.moveTo(x, h);
                path.lineTo(x + h, 0);
                path.lineTo(x + h + band, 0);
                path.lineTo(x + band, h);
                path.close();
            }
            c.drawPath(path, paint);
        }
    }
}