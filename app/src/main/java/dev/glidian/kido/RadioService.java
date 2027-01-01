package dev.glidian.kido;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.media.MediaMetadata;
import android.media.session.MediaSession;
import android.view.KeyEvent;
import android.media.session.PlaybackState;
import android.content.Intent;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.util.Log;

/** Owns radio playback independently of the Radio screen and the local Music player. */
public class RadioService extends Service {
    public static final String ACTION_PLAY = "dev.glidian.kido.radio.PLAY";
    public static final String ACTION_PAUSE = "dev.glidian.kido.radio.PAUSE";
    public static final String ACTION_STOP = "dev.glidian.kido.radio.STOP";
    public static final String ACTION_QUERY = "dev.glidian.kido.radio.QUERY";
    public static final String ACTION_STATE = "dev.glidian.kido.radio.STATE";
    public static final String ACTION_VISUALIZER_ACTIVE = "dev.glidian.kido.radio.VISUALIZER_ACTIVE";
    public static final String ACTION_VISUALIZER_DATA = "dev.glidian.kido.radio.VISUALIZER_DATA";
    public static final String EXTRA_SPECTRUM = "spectrum_levels";
    public static final String EXTRA_NAME = "station_name";
    public static final String EXTRA_URL = "station_url";
    public static final String EXTRA_TITLE = "song_title";
    public static final String EXTRA_TRACK_TITLE = "track_title";
    public static final String EXTRA_ARTIST = "artist_name";

    private static final String CHANNEL = "kido_radio";
    private static final String TAG = "KidoRadio";
    private static final int NOTIFICATION_ID = 41;
    private static final long PREPARE_TIMEOUT_MS = 30000L;
    private static final long PAUSE_TIMEOUT_MS = 5 * 60 * 1000L;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private RadioStreamPlayer player;
    private MediaSession mediaSession;
    private IcyMetadataReader metadataReader;
    private String songTitle = "";
    private String trackTitle = "";
    private String artistName = "";
    private String stationName = "";
    private String stationUrl = "";
    private String state = "STOPPED";
    private boolean prepared;
    private boolean playRequested;
    private boolean visualizerActive;
    private Runnable prepareTimeout;
    private Runnable pauseTimeout;
    private boolean mediaButtonLongPressTriggered;
    private final Runnable mediaButtonLongPress = () -> {
        boolean enabled = getSharedPreferences("kido", MODE_PRIVATE)
                .getBoolean("sony_screen_off_enabled", SonyTvControl.getPsk(this) != null);
        if (!enabled) return;
        mediaButtonLongPressTriggered = true;
        requestSonyScreenOff();
    };

    @Override public void onCreate() {
        super.onCreate();
        mediaSession = new MediaSession(this, "KidoRadio");
        mediaSession.setFlags(MediaSession.FLAG_HANDLES_MEDIA_BUTTONS
                | MediaSession.FLAG_HANDLES_TRANSPORT_CONTROLS);
        mediaSession.setCallback(new MediaSession.Callback() {
            @Override public boolean onMediaButtonEvent(Intent mediaButtonIntent) {
                KeyEvent event = mediaButtonIntent == null ? null
                        : (KeyEvent) mediaButtonIntent.getParcelableExtra(Intent.EXTRA_KEY_EVENT);
                if (event == null || event.getKeyCode() != KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE) {
                    return super.onMediaButtonEvent(mediaButtonIntent);
                }

                if (event.getAction() == KeyEvent.ACTION_DOWN) {
                    if (event.getRepeatCount() == 0) {
                        mediaButtonLongPressTriggered = false;
                        handler.removeCallbacks(mediaButtonLongPress);
                        handler.postDelayed(mediaButtonLongPress, 250L);
                    }
                    return true;
                }

                if (event.getAction() == KeyEvent.ACTION_UP) {
                    handler.removeCallbacks(mediaButtonLongPress);
                    if (mediaButtonLongPressTriggered) {
                        mediaButtonLongPressTriggered = false;
                    } else if (player != null) {
                        if (playRequested) pause();
                        else play(stationName, stationUrl);
                    }
                    return true;
                }
                return true;
            }

            @Override public void onPlay() {
                if (!stationUrl.isEmpty()) play(stationName, stationUrl);
            }

            @Override public void onPause() {
                pause();
            }

            @Override public void onStop() {
                stopPlayback();
            }
        });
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
        } else if (ACTION_VISUALIZER_ACTIVE.equals(action)) {
            visualizerActive = intent.getBooleanExtra("active", false);
            if (player != null) player.setSpectrumEnabled(visualizerActive);
            if (visualizerActive) broadcastVisualizerMetadata();
            else if (player == null) stopSelf(startId);
        }
        return START_NOT_STICKY;
    }

    private void play(String name, String url) {
        if (name == null || url == null || url.trim().isEmpty()) return;

        if (player != null && url.equals(stationUrl)) {
            cancelPauseTimeout();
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
        trackTitle = "";
        artistName = "";
        stationName = name;
        stationUrl = url;
        state = "BUFFERING";
        playRequested = true;
        Log.i(TAG, "Starting platform-native stream: " + stationName + " (" + stationUrl + ")");
        startForeground(NOTIFICATION_ID, notification());

        final RadioStreamPlayer[] playerRef = new RadioStreamPlayer[1];
        RadioStreamPlayer newPlayer = new RadioStreamPlayer(url, new RadioStreamPlayer.Listener() {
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

            @Override public void onSpectrum(int[] levels) {
                handler.post(() -> {
                    if (player != playerRef[0] || !playRequested || !visualizerActive) return;
                    Intent update = new Intent(ACTION_VISUALIZER_DATA).setPackage(getPackageName());
                    update.putExtra(EXTRA_SPECTRUM, levels);
                    update.putExtra(EXTRA_NAME, stationName);
                    update.putExtra(EXTRA_TRACK_TITLE, trackTitle);
                    update.putExtra(EXTRA_ARTIST, artistName);
                    update.putExtra("state", state);
                    sendBroadcast(update);
                });
            }

            @Override public void onError(String message, Throwable error) {
                handler.post(() -> {
                    if (player != playerRef[0]) return;
                    Log.e(TAG, "Platform-native playback error: " + message, error);
                    state = "ERROR";
                    releasePlayer();
                    publish();
                    stopForeground(false);
                });
            }
        });
        playerRef[0] = newPlayer;
        player = newPlayer;
        newPlayer.setSpectrumEnabled(visualizerActive);
        publish();
        metadataReader = new IcyMetadataReader(url, title -> handler.post(() -> {
            if (player != playerRef[0] || title.equals(songTitle)) return;
            songTitle = title;
            parseTrackMetadata(title);
            publish();
        }));
        metadataReader.start();
        armPrepareTimeout(newPlayer);
        newPlayer.start();
    }

    private void requestSonyScreenOff() {
        String psk = SonyTvControl.getPsk(this);
        if (psk == null) {
            Intent setup = new Intent(this, KidoActivity.class)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP)
                    .putExtra("show_sony_setup", true);
            startActivity(setup);
            return;
        }

        SonyTvControl.turnScreenOff(this, psk, (success, previousMode, error) -> {
            if (success) {
                getSharedPreferences("kido", MODE_PRIVATE).edit()
                        .putString("sony_previous_power_saving_mode", previousMode)
                        .putBoolean("sony_screen_off", true)
                        .apply();
            } else {
                Log.e(TAG, "Sony picture-off failed: " + error);
                Intent setup = new Intent(this, KidoActivity.class)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP)
                        .putExtra("show_sony_setup", true)
                        .putExtra("sony_setup_error", error);
                startActivity(setup);
            }
        });
    }

    private void pause() {
        if (player == null) return;
        playRequested = false;
        player.pause();
        state = "PAUSED";
        publish();
        armPauseTimeout();
    }

    private void armPauseTimeout() {
        cancelPauseTimeout();
        pauseTimeout = () -> {
            if (player == null || playRequested || !"PAUSED".equals(state)) return;
            Log.i(TAG, "Radio pause expired after " + (PAUSE_TIMEOUT_MS / 60000) + " minutes");
            stopPlayback();
        };
        handler.postDelayed(pauseTimeout, PAUSE_TIMEOUT_MS);
    }

    private void cancelPauseTimeout() {
        if (pauseTimeout != null) {
            handler.removeCallbacks(pauseTimeout);
            pauseTimeout = null;
        }
    }

    private void armPrepareTimeout(RadioStreamPlayer target) {
        cancelPrepareTimeout();
        prepareTimeout = () -> {
            if (player != target || prepared) return;
            Log.e(TAG, "Stream preparation timed out after "
                    + (PREPARE_TIMEOUT_MS / 1000) + "s: " + stationUrl);
            state = "ERROR";
            releasePlayer();
            publish();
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
        cancelPauseTimeout();
        releasePlayer();
        state = "STOPPED";
        stationName = "";
        stationUrl = "";
        songTitle = "";
        trackTitle = "";
        artistName = "";
        publish();
        stopForeground(true);
        stopSelf();
    }

    private void releasePlayer() {
        cancelPrepareTimeout();
        cancelPauseTimeout();
        RadioStreamPlayer oldPlayer = player;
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
        update.putExtra(EXTRA_TRACK_TITLE, trackTitle);
        update.putExtra(EXTRA_ARTIST, artistName);
        update.putExtra("state", state);
        sendBroadcast(update);
        broadcastVisualizerMetadata();
        updateMediaSession();
        if (player != null) {
            try {
                getSystemService(NotificationManager.class).notify(NOTIFICATION_ID, notification());
            } catch (RuntimeException ignored) {}
        }
    }

    private void broadcastVisualizerMetadata() {
        Intent update = new Intent(ACTION_VISUALIZER_DATA).setPackage(getPackageName());
        update.putExtra(EXTRA_NAME, stationName);
        update.putExtra(EXTRA_TRACK_TITLE, trackTitle);
        update.putExtra(EXTRA_ARTIST, artistName);
        update.putExtra("state", state);
        sendBroadcast(update);
    }

    private void updateMediaSession() {
        if (mediaSession == null) return;

        String displayTitle = trackTitle.isEmpty() ? stationName : trackTitle;
        MediaMetadata metadata = new MediaMetadata.Builder()
                .putString(MediaMetadata.METADATA_KEY_TITLE, displayTitle)
                .putString(MediaMetadata.METADATA_KEY_ARTIST,
                        stationName.isEmpty() ? "Unknown" : stationName)
                .build();
        mediaSession.setMetadata(metadata);

        long actions = PlaybackState.ACTION_PLAY | PlaybackState.ACTION_PAUSE
                | PlaybackState.ACTION_PLAY_PAUSE | PlaybackState.ACTION_STOP;
        int playbackStatus;
        if ("PLAYING".equals(state)) {
            playbackStatus = PlaybackState.STATE_PLAYING;
        } else if ("PAUSED".equals(state)) {
            playbackStatus = PlaybackState.STATE_PAUSED;
        } else if ("BUFFERING".equals(state)) {
            playbackStatus = PlaybackState.STATE_BUFFERING;
        } else {
            playbackStatus = PlaybackState.STATE_STOPPED;
        }

        PlaybackState playbackState = new PlaybackState.Builder()
                .setActions(actions)
                .setState(playbackStatus, PlaybackState.PLAYBACK_POSITION_UNKNOWN, 1f)
                .build();
        mediaSession.setPlaybackState(playbackState);
        mediaSession.setActive(player != null);
    }

    private void parseTrackMetadata(String rawTitle) {
        artistName = "";
        trackTitle = rawTitle.trim();

        int separator = rawTitle.indexOf(" - ");
        int separatorLength = 3;
        if (separator < 0) separator = rawTitle.indexOf(" – ");
        if (separator < 0) separator = rawTitle.indexOf(" — ");
        if (separator < 0) {
            separator = rawTitle.indexOf('-');
            separatorLength = 1;
        }
        if (separator > 0) {
            artistName = rawTitle.substring(0, separator).trim();
            trackTitle = rawTitle.substring(separator + separatorLength).trim();
        }

        // Some stations append an internal catalog code to the song title, e.g. "Nightfall [2MQF]".
        trackTitle = trackTitle.replaceFirst("\\s+\\[[^\\]]+\\]\\s*$", "").trim();
    }

    @Override public void onDestroy() {
        handler.removeCallbacks(mediaButtonLongPress);
        releasePlayer();
        if (mediaSession != null) {
            mediaSession.setActive(false);
            mediaSession.release();
            mediaSession = null;
        }
        super.onDestroy();
    }

    @Override public IBinder onBind(Intent intent) { return null; }
}
