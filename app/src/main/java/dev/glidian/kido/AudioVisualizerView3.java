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

/** Evangelion-inspired tactical spectrum display driven directly by Radio frequency bands. */
final class AudioVisualizerView3 extends View {
	private static final int BANDS = 32;
	private final float[] levels = new float[BANDS];
	private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
	private final Path hexagon = new Path();
	private String songTitle = "";
	private int spectrumColor = Kido.AMBER;
	private boolean dynamicColors;
	private boolean active;
	private boolean playing;
	private boolean receiverRegistered;
	private float bassEnvelope;
	private float beatPulse;

	private final BroadcastReceiver receiver = new BroadcastReceiver() {
		@Override public void onReceive(Context context, Intent intent) {
			String state = intent.getStringExtra("state");
			if (state != null) playing = "PLAYING".equals(state);
			String incomingTitle = value(intent.getStringExtra(RadioService.EXTRA_TRACK_TITLE));
			if (!incomingTitle.equals(songTitle)) {
				songTitle = incomingTitle;
				if (dynamicColors) spectrumColor = colorForTrack(songTitle);
			}
			int[] incoming = intent.getIntArrayExtra(RadioService.EXTRA_SPECTRUM);
			if (incoming != null && incoming.length == BANDS) {
				float bass = 0f;
				for (int i = 0; i < BANDS; i++) {
					float target = Math.max(0f, Math.min(1f, incoming[i] / 30f));
					levels[i] += (target - levels[i]) * (target > levels[i] ? 0.62f : 0.24f);
					if (i < 6) bass += target;
				}
				bass /= 6f;
				float rise = Math.max(0f, bass - bassEnvelope);
				beatPulse = Math.max(beatPulse, Math.min(1f, rise * 2.8f));
				bassEnvelope += (bass - bassEnvelope) * (bass > bassEnvelope ? 0.55f : 0.18f);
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

	private void drawHex(Canvas canvas, float cx, float cy, float radius, int color, float stroke) {
		hexagon.reset();
		for (int i = 0; i < 6; i++) {
			double angle = Math.toRadians(-90 + i * 60);
			float x = cx + (float) Math.cos(angle) * radius;
			float y = cy + (float) Math.sin(angle) * radius;
			if (i == 0) hexagon.moveTo(x, y);
			else hexagon.lineTo(x, y);
		}
		hexagon.close();
		paint.setStyle(Paint.Style.STROKE);
		paint.setStrokeWidth(Kido.px(stroke));
		paint.setColor(color);
		canvas.drawPath(hexagon, paint);
	}

	@Override protected void onDraw(Canvas canvas) {
		super.onDraw(canvas);
		if (!active) return;
		float width = getWidth();
		float height = getHeight();
		if (width <= 0 || height <= 0) return;

		float cx = width * 0.5f;
		float cy = height * 0.5f;
		float unit = Math.min(width, height);
		float inner = unit * 0.17f;
		float outer = unit * 0.43f;
		int color = dynamicColors ? spectrumColor : Kido.AMBER;

		// Quiet geometric framing: the spectrum itself remains the dominant element.
		drawHex(canvas, cx, cy, outer + Kido.px(24), Kido.withAlpha(color, 0.20f), 1.5f);
		drawHex(canvas, cx, cy, inner - Kido.px(12), Kido.withAlpha(color, 0.34f), 2f);

		paint.setStyle(Paint.Style.STROKE);
		paint.setStrokeCap(Paint.Cap.SQUARE);
		for (int i = 0; i < BANDS; i++) {
			float value = levels[i];
			float start = inner;
			float end = inner + Kido.px(18) + value * (outer - inner - Kido.px(18));
			double angle = Math.toRadians(-90 + i * (360.0 / BANDS));
			float cos = (float) Math.cos(angle);
			float sin = (float) Math.sin(angle);
			paint.setColor(Kido.withAlpha(color, 0.30f + value * 0.70f));
			paint.setStrokeWidth(Kido.px(5f + value * 5f));
			canvas.drawLine(cx + cos * start, cy + sin * start,
					cx + cos * end, cy + sin * end, paint);
		}

		// The central reactor responds to low frequencies, not random animation.
		float coreRadius = unit * (0.075f + bassEnvelope * 0.025f + beatPulse * 0.035f);
		paint.setStyle(Paint.Style.FILL);
		paint.setColor(Kido.withAlpha(color, 0.10f + bassEnvelope * 0.18f + beatPulse * 0.28f));
		canvas.drawCircle(cx, cy, coreRadius, paint);
		drawHex(canvas, cx, cy, coreRadius * 1.55f, Kido.withAlpha(color, 0.90f), 3f);

		beatPulse *= 0.78f;
	}
}
