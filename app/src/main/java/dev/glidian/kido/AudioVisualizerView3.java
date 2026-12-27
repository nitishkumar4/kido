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
	private static final int POINTS = 96;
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
			}
			if (active) invalidate();
		}
	};

	AudioVisualizerView3(Context context) {
		super(context);
		setFocusable(true);
		setFocusableInTouchMode(true);
		setBackgroundColor(Kido.VOID);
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

	private void drawGrid(Canvas canvas, float width, float height) {
		paint.setStyle(Paint.Style.STROKE);
		paint.setStrokeWidth(Kido.px(1));
		paint.setColor(Kido.withAlpha(Kido.GREEN, 0.12f));
		float stepX = width / 12f;
		float stepY = height / 8f;
		for (int i = 1; i < 12; i++) canvas.drawLine(i * stepX, 0, i * stepX, height, paint);
		for (int i = 1; i < 8; i++) canvas.drawLine(0, i * stepY, width, i * stepY, paint);
		paint.setColor(Kido.withAlpha(Kido.AMBER, 0.24f));
		canvas.drawLine(0, height / 2f, width, height / 2f, paint);
	}

	private void drawTrace(Canvas canvas, float width, float height) {
		float centerY = height * 0.5f;
		float amplitude = height * 0.31f;
		float pointStep = width / (POINTS - 1f);
		float gain = paused ? 0.38f : 1f;
		float time = phase * 0.055f;
		path.reset();
		for (int i = 0; i < POINTS; i++) {
			float position = i * (levels.length - 1f) / (POINTS - 1f);
			int band = (int) position;
			float fraction = position - band;
			int next = Math.min(levels.length - 1, band + 1);
			float level = (levels[band] * (1f - fraction) + levels[next] * fraction) / 30f;
			float envelope = 0.18f + level * 0.82f;
			float carrier = (float) Math.sin(i * 0.24f + time);
			float detail = (float) Math.sin(i * 0.071f - time * 0.63f) * 0.16f;
			float y = centerY - (carrier + detail) * amplitude * envelope * gain;
			float x = i * pointStep;
			if (i == 0) path.moveTo(x, y);
			else path.lineTo(x, y);
		}
		paint.setStyle(Paint.Style.STROKE);
		paint.setStrokeCap(Paint.Cap.ROUND);
		paint.setStrokeJoin(Paint.Join.ROUND);
		paint.setStrokeWidth(Kido.px(3));
		paint.setColor(Kido.withAlpha(dynamicColors ? spectrumColor : Kido.AMBER, 0.22f));
		canvas.drawPath(path, paint);
		paint.setStrokeWidth(Kido.px(1.8f));
		paint.setColor(dynamicColors ? spectrumColor : Kido.AMBER);
		canvas.drawPath(path, paint);
		if (playing && !paused) {
			phase++;
			postInvalidateDelayed(FRAME_DELAY_MS);
		}
	}

	private void drawLabels(Canvas canvas, float width, float height) {
		paint.setStyle(Paint.Style.FILL);
		paint.setTypeface(Kido.mono);
		paint.setTextSize(Kido.px(22));
		paint.setColor(Kido.withAlpha(Kido.DIM, 0.8f));
		paint.setTextAlign(Paint.Align.LEFT);
		canvas.drawText("OSCILLOSCOPE // LIVE SIGNAL", Kido.px(82), Kido.px(88), paint);
		paint.setTextAlign(Paint.Align.RIGHT);
		canvas.drawText(playing && !paused ? "SIGNAL LOCKED" : paused ? "SIGNAL HOLD" : "SIGNAL STANDBY",
				width - Kido.px(82), Kido.px(88), paint);
		paint.setTextAlign(Paint.Align.LEFT);
		paint.setTextSize(Kido.px(18));
		canvas.drawText("32-BAND INPUT  /  96-POINT TRACE", Kido.px(82), height - Kido.px(54), paint);
	}

	@Override protected void onDraw(Canvas canvas) {
		super.onDraw(canvas);
		if (!active) return;
		float width = getWidth();
		float height = getHeight();
		if (width <= 0 || height <= 0) return;
		drawGrid(canvas, width, height);
		drawTrace(canvas, width, height);
		drawLabels(canvas, width, height);
	}
}
