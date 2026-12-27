package dev.glidian.kido;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.os.Build;
import android.view.View;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Locale;

/** Minimal audio-reactive oscilloscope trace driven by Kido Radio frequency bands. */
final class AudioVisualizerView3 extends View {
	private static final int POINTS = 160;
	private static final long FRAME_DELAY_MS = 80L;
	private final int[] levels = new int[32];
	private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
	private final Path path = new Path();
	private String songTitle = "";
	private int spectrumColor = Kido.AMBER;
	private boolean dynamicColors;
	private boolean active;
	private boolean playing;
	private boolean paused;
	private boolean receiverRegistered;
	private long phase;
	private float bassEnvelope;
	private float midEnvelope;
	private float beatPulse;
	private float previousBass;

	private final BroadcastReceiver receiver = new BroadcastReceiver() {
		@Override public void onReceive(Context context, Intent intent) {
			String state = intent.getStringExtra("state");
			if (state != null) {
				playing = "PLAYING".equals(state);
				paused = "PAUSED".equals(state);
			}
			String incomingTitle = value(intent.getStringExtra(RadioService.EXTRA_TRACK_TITLE));
			if (!incomingTitle.equals(songTitle)) {
				songTitle = incomingTitle;
				if (dynamicColors) spectrumColor = colorForTrack(songTitle);
			}
			int[] incoming = intent.getIntArrayExtra(RadioService.EXTRA_SPECTRUM);
			if (incoming != null && incoming.length == levels.length) {
				System.arraycopy(incoming, 0, levels, 0, levels.length);
				float bass = 0f;
				for (int i = 0; i < 6; i++) bass += levels[i] / 30f;
				bass /= 6f;
				float mids = 0f;
				for (int i = 6; i < 19; i++) mids += levels[i] / 30f;
				mids /= 13f;
				bassEnvelope += (bass - bassEnvelope) * (bass > bassEnvelope ? 0.58f : 0.16f);
				midEnvelope += (mids - midEnvelope) * (mids > midEnvelope ? 0.38f : 0.12f);
				beatPulse = Math.max(beatPulse, Math.min(1f, Math.max(0f, bass - previousBass) * 3.2f));
				previousBass = bass;
			}
			if (active) invalidate();
		}
	};

	AudioVisualizerView3(Context context) {
		super(context);
		setFocusable(true);
		setFocusableInTouchMode(true);
		setBackgroundColor(Color.TRANSPARENT);
		dynamicColors = getContext().getSharedPreferences("kido", Context.MODE_PRIVATE)
				.getBoolean("visualizer_dynamic_colors", false);
	}

	@Override protected void onAttachedToWindow() {
		super.onAttachedToWindow();
		IntentFilter filter = new IntentFilter(RadioService.ACTION_VISUALIZER_DATA);
		if (Build.VERSION.SDK_INT >= 33) {
			getContext().registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED);
		} else {
			getContext().registerReceiver(receiver, filter);
		}
		receiverRegistered = true;
	}

	@Override
	protected void onDetachedFromWindow() {
		setSpectrumActive(false);
		if (receiverRegistered) {
			getContext().unregisterReceiver(receiver);
			receiverRegistered = false;
		}
		super.onDetachedFromWindow();
	}

	void setDynamicColors(boolean enabled) {
		dynamicColors = enabled;
		spectrumColor = enabled ? colorForTrack(songTitle) : Kido.AMBER;
		invalidate();
	}

	void setSpectrumActive(boolean enabled) {
		setRenderingActive(enabled);
		setSpectrumServiceActive(enabled);
	}

	void setRenderingActive(boolean enabled) {
		active = enabled;
		invalidate();
	}

	void setSpectrumServiceActive(boolean enabled) {
		getContext().startService(new Intent(getContext(), RadioService.class)
				.setAction(RadioService.ACTION_VISUALIZER_ACTIVE).putExtra("active", enabled));
	}

	private static String value(String text) {
		return text == null ? "" : text.trim();
	}

	private static int colorForTrack(String title) {
		if (title.isEmpty()) return Kido.AMBER;
		try {
			byte[] digest = MessageDigest.getInstance("SHA-256")
					.digest(title.getBytes(java.nio.charset.StandardCharsets.UTF_8));
			String hex = String.format(Locale.ROOT, "%02x%02x%02x",
					digest[0] & 0xFF, digest[1] & 0xFF, digest[2] & 0xFF);
			int rgb = Color.parseColor("#" + hex);
			float[] hsv = new float[3];
			Color.colorToHSV(rgb, hsv);
			hsv[1] = Math.max(0.72f, Math.min(0.95f, hsv[1]));
			hsv[2] = Math.max(0.82f, Math.min(0.95f, hsv[2]));
			return Color.HSVToColor(0xE6, hsv);
		} catch (NoSuchAlgorithmException ignored) {
			return Kido.AMBER;
		}
	}

	private void drawTrace(Canvas canvas, float width, float height) {
		float centerY = height * 0.5f;
		float amplitude = height * (0.035f + bassEnvelope * 0.31f
				+ midEnvelope * 0.055f + beatPulse * 0.19f);
		float pointStep = width / (POINTS - 1f);
		float time = phase * 0.105f;
		float bass = 0.16f + bassEnvelope * 0.84f;
		float mids = 0.10f + midEnvelope * 0.90f;
		path.reset();
		for (int i = 0; i < POINTS; i++) {
			float xNorm = i / (POINTS - 1f);
			float x = i * pointStep;
			float carrier = (float) Math.sin(xNorm * Math.PI * (5.0f + bass * 5.0f) + time);
			float harmonic = (float) Math.sin(xNorm * Math.PI * (11.0f + mids * 7.0f) - time * 1.65f);
			float texture = (float) Math.sin(xNorm * Math.PI * 23f + time * 0.72f);
			float shape = carrier * 0.72f + harmonic * (0.16f + mids * 0.18f)
					+ texture * (0.025f + beatPulse * 0.055f);
			float y = centerY - shape * amplitude;
			if (i == 0) path.moveTo(x, y);
			else path.lineTo(x, y);
		}
		int color = dynamicColors ? spectrumColor : Kido.AMBER;
		paint.setStyle(Paint.Style.STROKE);
		paint.setStrokeCap(Paint.Cap.ROUND);
		paint.setStrokeJoin(Paint.Join.ROUND);
		paint.setColor(Kido.withAlpha(color, 0.10f));
		paint.setStrokeWidth(Kido.px(18));
		canvas.drawPath(path, paint);
		paint.setColor(Kido.withAlpha(color, 0.28f));
		paint.setStrokeWidth(Kido.px(7));
		canvas.drawPath(path, paint);
		paint.setColor(color);
		paint.setStrokeWidth(Kido.px(2.8f));
		canvas.drawPath(path, paint);
		if (playing && !paused) {
			phase++;
			beatPulse *= 0.82f;
			postInvalidateDelayed(FRAME_DELAY_MS);
		} else {
			beatPulse = 0f;
		}
	}

	@Override protected void onDraw(Canvas canvas) {
		super.onDraw(canvas);
		if (!active) return;
		float width = getWidth();
		float height = getHeight();
		if (width <= 0 || height <= 0) return;
		drawTrace(canvas, width, height);
	}
}
