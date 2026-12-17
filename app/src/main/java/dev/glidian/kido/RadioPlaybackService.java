package dev.glidian.kido;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.media.AudioAttributes;
import android.media.MediaPlayer;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.net.Uri;
import android.util.Log;

import java.io.IOException;
import java.util.HashMap;
import java.util.Map;

/** Owns radio playback independently of the Radio screen and the local Music player. */
public class RadioPlaybackService extends Service {
    public static final String ACTION_PLAY = "dev.glidian.kido.radio.PLAY";
    public static final String ACTION_PAUSE = "dev.glidian.kido.radio.PAUSE";
    public static final String ACTION_STOP = "dev.glidian.kido.radio.STOP";
    public static final String ACTION_QUERY = "dev.glidian.kido.radio.QUERY";
    public static final String ACTION_STATE = "dev.glidian.kido.radio.STATE";
    public static final String EXTRA_NAME = "station_name";
    public static final String EXTRA_URL = "station_url";

    private static final String CHANNEL = "kido_radio";
    private static final String TAG = "KidoRadio";
    private static final int NOTIFICATION_ID = 41;
    private static final long PREPARE_TIMEOUT_MS = 30000L;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private MediaPlayer player;
    private String stationName = "";
    private String stationUrl = "";
    private String state = "STOPPED";
    private boolean prepared;
    private boolean playRequested;
    private boolean started;
    private Runnable prepareTimeout;

    @Override public void onCreate() {
        super.onCreate();
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationChannel channel = new NotificationChannel(
                    CHANNEL, "KIDŌ Radio", NotificationManager.IMPORTANCE_LOW);
            channel.setDescription("Radio playback controls");
            getSystemService(NotificationManager.class).createNotificationChannel(channel);
        }
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent == null) return START_NOT_STICKY;

        String action = intent.getAction();
        if (ACTION_PLAY.equals(action)) {
            play(intent.getStringExtra(EXTRA_NAME), intent.getStringExtra(EXTRA_URL));
        } else if (ACTION_PAUSE.equals(action)) {
            pause();
        } else if (ACTION_STOP.equals(action)) {
            stopPlayback();
        } else if (ACTION_QUERY.equals(action)) {
            publish();
            if (player == null) stopSelf(startId);
        }
        return START_NOT_STICKY;
    }

    private void play(String name, String url) {
        if (name == null || url == null || url.trim().isEmpty()) return;

        if (player != null && url.equals(stationUrl)) {
            if (!prepared) {
                playRequested = true;
                Log.d(TAG, "Ignoring duplicate play request while stream is preparing");
                return;
            }
            if (!playRequested || state.equals("PAUSED")) {
                playRequested = true;
                startIfReady(player);
            }
            return;
        }

        releasePlayer();
        stationName = name;
        stationUrl = url;
        state = "BUFFERING";
        playRequested = true;
        Log.i(TAG, "Starting native stream: " + stationName + " (" + stationUrl + ")");
        startForeground(NOTIFICATION_ID, notification());
        publish();

        try {
            MediaPlayer newPlayer = new MediaPlayer();
            player = newPlayer;
            newPlayer.setAudioAttributes(new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build());
            newPlayer.setOnPreparedListener(mp -> {
                if (player != mp) return;
                prepared = true;
                cancelPrepareTimeout();
                Log.i(TAG, "Native stream prepared");
                startIfReady(mp);
                if (!playRequested) {
                    state = "PAUSED";
                    publish();
                }
            });
            newPlayer.setOnInfoListener((mp, what, extra) -> {
                if (player != mp) return true;
                Log.d(TAG, "Player info: what=" + what + ", extra=" + extra);
                if (what == MediaPlayer.MEDIA_INFO_BUFFERING_START) {
                    state = playRequested ? "BUFFERING" : "PAUSED";
                } else if (what == MediaPlayer.MEDIA_INFO_BUFFERING_END) {
                    state = !playRequested ? "PAUSED"
                            : started && mp.isPlaying() ? "PLAYING" : "BUFFERING";
                }
                publish();
                return true;
            });
            newPlayer.setOnCompletionListener(mp -> {
                if (player != mp) return;
                Log.w(TAG, "Radio stream ended: " + stationName);
                state = "ERROR";
                publish();
                releasePlayer();
                stopForeground(false);
            });
            newPlayer.setOnErrorListener((mp, what, extra) -> {
                if (player != mp) return true;
                Log.e(TAG, "Native playback error: what=" + what + ", extra=" + extra
                        + ", station=" + stationName + ", url=" + stationUrl);
                state = "ERROR";
                publish();
                releasePlayer();
                stopForeground(false);
                return true;
            });

            Map<String, String> requestHeaders = new HashMap<>();
            requestHeaders.put("Icy-MetaData", "0");
            newPlayer.setDataSource(this, Uri.parse(url), requestHeaders);
            Log.d(TAG, "Data source configured (ICY metadata disabled); preparing asynchronously");
            armPrepareTimeout(newPlayer);
            newPlayer.prepareAsync();
        } catch (IOException | RuntimeException e) {
            Log.e(TAG, "Unable to prepare native stream: " + stationUrl, e);
            state = "ERROR";
            publish();
            releasePlayer();
            stopForeground(false);
        }
    }

    private void startIfReady(MediaPlayer target) {
        if (player != target || !prepared || !playRequested || started) return;
        try {
            target.start();
            started = true;
            state = "PLAYING";
            Log.i(TAG, "Native stream started");
            publish();
        } catch (IllegalStateException e) {
            Log.e(TAG, "Unable to start prepared stream", e);
            state = "ERROR";
            publish();
            releasePlayer();
            stopForeground(false);
        }
    }

    private void pause() {
        if (player == null) return;
        playRequested = false;
        if (prepared && started) {
            try {
                player.pause();
            } catch (IllegalStateException e) {
                Log.e(TAG, "Unable to pause stream", e);
            }
        }
        started = false;
        state = "PAUSED";
        publish();
    }

    private void armPrepareTimeout(MediaPlayer target) {
        cancelPrepareTimeout();
        prepareTimeout = () -> {
            if (player != target || prepared) return;
            Log.e(TAG, "Stream preparation timed out after "
                    + (PREPARE_TIMEOUT_MS / 1000) + "s: " + stationUrl);
            state = "ERROR";
            publish();
            releasePlayer();
            stopForeground(false);
        };
        handler.postDelayed(prepareTimeout, PREPARE_TIMEOUT_MS);
    }

    private void cancelPrepareTimeout() {
        if (prepareTimeout != null) {
            handler.removeCallbacks(prepareTimeout);
            prepareTimeout = null;
        }
    }

    private void stopPlayback() {
        releasePlayer();
        state = "STOPPED";
        stationName = "";
        stationUrl = "";
        publish();
        stopForeground(true);
        stopSelf();
    }

    private void releasePlayer() {
        cancelPrepareTimeout();
        MediaPlayer oldPlayer = player;
        player = null;
        prepared = false;
        playRequested = false;
        started = false;
        if (oldPlayer != null) {
            try {
                oldPlayer.reset();
            } catch (RuntimeException ignored) {}
            oldPlayer.release();
        }
    }

    private Notification notification() {
        Intent open = new Intent(this, RadioActivity.class);
        PendingIntent content = PendingIntent.getActivity(this, 1, open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        return new Notification.Builder(this, CHANNEL)
                .setSmallIcon(android.R.drawable.ic_media_play)
                .setContentTitle("KIDŌ RADIO")
                .setContentText(stationName)
                .setContentIntent(content)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .build();
    }

    private void publish() {
        Intent update = new Intent(ACTION_STATE).setPackage(getPackageName());
        update.putExtra(EXTRA_NAME, stationName);
        update.putExtra(EXTRA_URL, stationUrl);
        update.putExtra("state", state);
        sendBroadcast(update);
        if (player != null) {
            try {
                getSystemService(NotificationManager.class).notify(NOTIFICATION_ID, notification());
            } catch (RuntimeException ignored) {}
        }
    }

    @Override public void onDestroy() {
        releasePlayer();
        super.onDestroy();
    }

    @Override public IBinder onBind(Intent intent) { return null; }
}
