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
import android.os.IBinder;
import android.util.Log;

import java.io.IOException;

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
    private MediaPlayer player;
    private boolean prepared;
    private String stationName = "";
    private String stationUrl = "";
    private String state = "STOPPED";

    @Override public void onCreate() {
        super.onCreate();
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationChannel channel = new NotificationChannel(CHANNEL, "KIDŌ Radio", NotificationManager.IMPORTANCE_LOW);
            channel.setDescription("Radio playback controls");
            getSystemService(NotificationManager.class).createNotificationChannel(channel);
        }
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent == null) return START_NOT_STICKY;
        String action = intent.getAction();
        if (ACTION_PLAY.equals(action)) play(intent.getStringExtra(EXTRA_NAME), intent.getStringExtra(EXTRA_URL));
        else if (ACTION_PAUSE.equals(action)) pause();
        else if (ACTION_STOP.equals(action)) stopPlayback();
        else if (ACTION_QUERY.equals(action)) publish();
        return START_STICKY;
    }

    private void play(String name, String url) {
        if (name == null || url == null || url.trim().isEmpty()) return;
        if (player != null && url.equals(stationUrl)) {
            // isPlaying() is false while prepareAsync() is still running.
            // Calling start() in that state causes MediaPlayer error -38.
            if (!prepared) {
                Log.d(TAG, "Ignoring duplicate play request while stream is preparing");
                return;
            }
            if (state.equals("PAUSED")) {
                try {
                    player.start();
                    state = "PLAYING";
                    publish();
                } catch (IllegalStateException e) {
                    Log.e(TAG, "Unable to resume prepared stream", e);
                }
            }
            return;
        }
        releasePlayer();
        stationName = name;
        stationUrl = url;
        state = "BUFFERING";
        publish();
        Log.i(TAG, "Starting stream: " + stationName + " (" + stationUrl + ")");
        try {
            startForeground(41, notification());
            player = new MediaPlayer();
            player.setAudioAttributes(new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build());
            player.setOnPreparedListener(mp -> {
                if (player != mp) return;
                prepared = true;
                Log.i(TAG, "Stream prepared");
                mp.start();
                state = "PLAYING";
                publish();
            });
            player.setOnInfoListener((mp, what, extra) -> {
                Log.d(TAG, "Player info: what=" + what + ", extra=" + extra);
                if (player != mp) return true;
                if (what == MediaPlayer.MEDIA_INFO_BUFFERING_START) state = "BUFFERING";
                else if (what == MediaPlayer.MEDIA_INFO_BUFFERING_END && prepared) state = "PLAYING";
                publish();
                return true;
            });
            player.setOnErrorListener((mp, what, extra) -> {
                if (player != mp) return true;
                Log.e(TAG, "Playback error: what=" + what + ", extra=" + extra
                        + ", station=" + stationName + ", url=" + stationUrl);
                state = "ERROR";
                publish();
                releasePlayer();
                stopForeground(false);
                return true;
            });
            player.setDataSource(url);
            Log.d(TAG, "Data source configured; preparing asynchronously");
            player.prepareAsync();
        } catch (IOException | RuntimeException e) {
            Log.e(TAG, "Unable to prepare stream: " + stationName + " (" + stationUrl + ")", e);
            state = "ERROR";
            publish();
            releasePlayer();
            stopForeground(false);
        }
    }

    private void pause() {
        if (player == null || !prepared) return;
        try {
            if (player.isPlaying()) player.pause();
            state = "PAUSED";
            publish();
        } catch (IllegalStateException e) {
            Log.e(TAG, "Unable to pause stream", e);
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
        prepared = false;
        if (player != null) {
            try { player.reset(); } catch (RuntimeException ignored) {}
            player.release();
            player = null;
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
        if (player != null && state.equals("PLAYING")) {
            try { startForeground(41, notification()); } catch (RuntimeException ignored) {}
        }
    }

    @Override public void onDestroy() {
        releasePlayer();
        super.onDestroy();
    }

    @Override public IBinder onBind(Intent intent) { return null; }
}
