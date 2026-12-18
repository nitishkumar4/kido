package dev.glidian.kido;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.util.Log;

/** Owns radio playback independently of the Radio screen and the local Music player. */
public class RadioPlaybackService extends Service {
    public static final String ACTION_PLAY = "dev.glidian.kido.radio.PLAY";
    public static final String ACTION_PAUSE = "dev.glidian.kido.radio.PAUSE";
    public static final String ACTION_STOP = "dev.glidian.kido.radio.STOP";
    public static final String ACTION_QUERY = "dev.glidian.kido.radio.QUERY";
    public static final String ACTION_STATE = "dev.glidian.kido.radio.STATE";
    public static final String EXTRA_NAME = "station_name";
    public static final String EXTRA_URL = "station_url";
    public static final String EXTRA_TITLE = "song_title";

    private static final String CHANNEL = "kido_radio";
    private static final String TAG = "KidoRadio";
    private static final int NOTIFICATION_ID = 41;
    private static final long PREPARE_TIMEOUT_MS = 30000L;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private NativeRadioPlayer player;
    private IcyMetadataReader metadataReader;
    private String songTitle = "";
    private String stationName = "";
    private String stationUrl = "";
    private String state = "STOPPED";
    private boolean prepared;
    private boolean playRequested;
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
            if (!playRequested) {
                playRequested = true;
                player.resume();
                state = prepared ? "PLAYING" : "BUFFERING";
                publish();
            }
            return;
        }

        releasePlayer();
        songTitle = "";
        stationName = name;
        stationUrl = url;
        state = "BUFFERING";
        playRequested = true;
        Log.i(TAG, "Starting platform-native stream: " + stationName + " (" + stationUrl + ")");
        startForeground(NOTIFICATION_ID, notification());
        publish();

        final NativeRadioPlayer[] playerRef = new NativeRadioPlayer[1];
        NativeRadioPlayer newPlayer = new NativeRadioPlayer(url, new NativeRadioPlayer.Listener() {
            @Override public void onReady() {
                handler.post(() -> {
                    if (player != playerRef[0]) return;
                    prepared = true;
                    cancelPrepareTimeout();
                    state = playRequested ? "PLAYING" : "PAUSED";
                    Log.i(TAG, "Platform-native stream ready");
                    publish();
                });
            }

            @Override public void onError(String message, Throwable error) {
                handler.post(() -> {
                    if (player != playerRef[0]) return;
                    Log.e(TAG, "Platform-native playback error: " + message, error);
                    state = "ERROR";
                    publish();
                    releasePlayer();
                    stopForeground(false);
                });
            }
        });
        playerRef[0] = newPlayer;
        player = newPlayer;
        metadataReader = new IcyMetadataReader(url, title -> handler.post(() -> {
            if (player != playerRef[0] || title.equals(songTitle)) return;
            songTitle = title;
            publish();
        }));
        metadataReader.start();
        armPrepareTimeout(newPlayer);
        newPlayer.start();
    }

    private void pause() {
        if (player == null) return;
        playRequested = false;
        player.pause();
        state = "PAUSED";
        publish();
    }

    private void armPrepareTimeout(NativeRadioPlayer target) {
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
        songTitle = "";
        publish();
        stopForeground(true);
        stopSelf();
    }

    private void releasePlayer() {
        cancelPrepareTimeout();
        NativeRadioPlayer oldPlayer = player;
        player = null;
        IcyMetadataReader oldMetadataReader = metadataReader;
        metadataReader = null;
        if (oldMetadataReader != null) oldMetadataReader.stop();
        prepared = false;
        playRequested = false;
        if (oldPlayer != null) oldPlayer.stop();
    }

    private Notification notification() {
        Intent open = new Intent(this, KidoActivity.class);
        PendingIntent content = PendingIntent.getActivity(this, 1, open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        return new Notification.Builder(this, CHANNEL)
                .setSmallIcon(android.R.drawable.ic_media_play)
                .setContentTitle("KIDŌ RADIO")
                .setContentText(songTitle.isEmpty() ? stationName : songTitle)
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
        update.putExtra(EXTRA_TITLE, songTitle);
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
