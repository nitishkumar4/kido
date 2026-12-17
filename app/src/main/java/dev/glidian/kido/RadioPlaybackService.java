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

import androidx.media3.common.MediaItem;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import androidx.media3.exoplayer.ExoPlayer;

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
    private ExoPlayer player;
    private String stationName = "";
    private String stationUrl = "";
    private String state = "STOPPED";
    private boolean hasReachedReady;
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
        }
        return START_NOT_STICKY;
    }

    private void play(String name, String url) {
        if (name == null || url == null || url.trim().isEmpty()) return;

        if (player != null && url.equals(stationUrl) && !state.equals("ERROR")) {
            if (player.getPlaybackState() == Player.STATE_BUFFERING) {
                Log.d(TAG, "Ignoring duplicate play request while stream is buffering");
                return;
            }
            if (player.getPlaybackState() == Player.STATE_READY) {
                if (!player.getPlayWhenReady()) player.play();
                return;
            }
            if (player.isPlaying()) return;
        }

        releasePlayer();
        stationName = name;
        stationUrl = url;
        state = "BUFFERING";
        hasReachedReady = false;
        Log.i(TAG, "Starting ExoPlayer stream: " + stationName + " (" + stationUrl + ")");
        startForeground(NOTIFICATION_ID, notification());
        publish();

        try {
            ExoPlayer newPlayer = new ExoPlayer.Builder(this).build();
            player = newPlayer;
            newPlayer.addListener(new Player.Listener() {
                @Override public void onPlaybackStateChanged(int playbackState) {
                    if (player != newPlayer) return;
                    if (playbackState == Player.STATE_BUFFERING) {
                        state = "BUFFERING";
                        if (!hasReachedReady) armPrepareTimeout();
                    } else if (playbackState == Player.STATE_READY) {
                        hasReachedReady = true;
                        cancelPrepareTimeout();
                        state = player.isPlaying() ? "PLAYING"
                                : player.getPlayWhenReady() ? "BUFFERING" : "PAUSED";
                        Log.i(TAG, "Stream ready; playWhenReady=" + player.getPlayWhenReady());
                    } else if (playbackState == Player.STATE_ENDED) {
                        state = "ERROR";
                        Log.e(TAG, "Live stream ended unexpectedly");
                    }
                    publish();
                }

                @Override public void onIsPlayingChanged(boolean isPlaying) {
                    if (player != newPlayer) return;
                    if (isPlaying) state = "PLAYING";
                    else if (player.getPlaybackState() == Player.STATE_READY
                            && !player.getPlayWhenReady()) state = "PAUSED";
                    publish();
                }

                @Override public void onPlayerError(PlaybackException error) {
                    if (player != newPlayer) return;
                    cancelPrepareTimeout();
                    state = "ERROR";
                    Log.e(TAG, "ExoPlayer error: code=" + error.errorCode
                            + ", name=" + error.getErrorCodeName()
                            + ", station=" + stationName + ", url=" + stationUrl, error);
                    publish();
                    releasePlayer();
                    stopForeground(false);
                }
            });

            newPlayer.setMediaItem(MediaItem.fromUri(url));
            newPlayer.setPlayWhenReady(true);
            newPlayer.prepare();
            armPrepareTimeout();
        } catch (RuntimeException e) {
            cancelPrepareTimeout();
            Log.e(TAG, "Unable to start ExoPlayer stream: " + stationUrl, e);
            state = "ERROR";
            publish();
            releasePlayer();
            stopForeground(false);
        }
    }

    private void armPrepareTimeout() {
        cancelPrepareTimeout();
        prepareTimeout = () -> {
            if (!hasReachedReady && player != null
                    && player.getPlaybackState() == Player.STATE_BUFFERING) {
                Log.e(TAG, "Stream preparation timed out after "
                        + (PREPARE_TIMEOUT_MS / 1000) + "s: " + stationUrl);
                state = "ERROR";
                publish();
                releasePlayer();
                stopForeground(false);
            }
        };
        handler.postDelayed(prepareTimeout, PREPARE_TIMEOUT_MS);
    }

    private void cancelPrepareTimeout() {
        if (prepareTimeout != null) {
            handler.removeCallbacks(prepareTimeout);
            prepareTimeout = null;
        }
    }

    private void pause() {
        if (player == null || player.getPlaybackState() != Player.STATE_READY) return;
        player.pause();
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
        if (player != null) {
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
