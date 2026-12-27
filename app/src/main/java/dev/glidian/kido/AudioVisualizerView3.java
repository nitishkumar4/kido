package dev.glidian.kido;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.os.Build;
import android.text.TextUtils;
import android.text.TextPaint;
import android.view.View;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Locale;

/** Arcade skyline visualizer driven by Kido Radio frequency bands. */
final class AudioVisualizerView3 extends View {
	private static final int BANDS = 32;
	private static final int SEGMENTS = 18;
	private final float[] levels = new float[BANDS];
	private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
	private final TextPaint textPaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
	private final RectF rect = new RectF();
	private String songTitle = "";
	private String artistName = "";
	private String stationName = "";
	private int spectrumColor = Kido.AMBER;
	private boolean dynamicColors;
	private boolean active;
	private boolean receiverRegistered;

	private final BroadcastReceiver receiver = new BroadcastReceiver() {
		@Override public void onReceive(Context context, Intent intent) {
			String incomingTitle = value(intent.getStringExtra(RadioService.EXTRA_TRACK_TITLE));
			if (!incomingTitle.equals(songTitle)) {
				songTitle = incomingTitle;
				if (dynamicColors) spectrumColor = colorForTrack(songTitle);
			}
			artistName = value(intent.getStringExtra(RadioService.EXTRA_ARTIST));
			stationName = value(intent.getStringExtra(RadioService.EXTRA_NAME));

			int[] incoming = intent.getIntArrayExtra(RadioService.EXTRA_SPECTRUM);
			if (incoming != null && incoming.length == BANDS) {
				for (int i = 0; i < BANDS; i++) {
					float target = Math.max(0f, Math.min(1f, incoming[i] / 30f));
					levels[i] += (target - levels[i]) * (target > levels[i] ? 0.68f : 0.22f);
				}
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
		textPaint.setTextAlign(Paint.Align.CENTER);
		textPaint.setSubpixelText(true);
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

	@Override protected void onDetachedFromWindow() {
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
			int rgb = android.graphics.Color.parseColor("#" + hex);
			float[] hsv = new float[3];
			android.graphics.Color.colorToHSV(rgb, hsv);
			hsv[1] = Math.max(0.72f, Math.min(0.95f, hsv[1]));
			hsv[2] = Math.max(0.82f, Math.min(0.95f, hsv[2]));
			return android.graphics.Color.HSVToColor(0xE6, hsv);
		} catch (NoSuchAlgorithmException ignored) {
			return Kido.AMBER;
		}
	}

	private void drawText(Canvas canvas, String value, float x, float baseline,
			float size, int color, android.graphics.Typeface typeface, float maxWidth) {
		textPaint.setTypeface(typeface);
		textPaint.setTextSize(Kido.px(size));
		textPaint.setColor(color);
		String fitted = TextUtils.ellipsize(value, textPaint, maxWidth,
				TextUtils.TruncateAt.END).toString();
		canvas.drawText(fitted, x, baseline, textPaint);
	}

	private void line(Canvas canvas, float x1, float y1, float x2, float y2,
			int color, float alpha, float stroke) {
		paint.setStyle(Paint.Style.STROKE);
		paint.setStrokeWidth(Kido.px(stroke));
		paint.setColor(Kido.withAlpha(color, alpha));
		canvas.drawLine(x1, y1, x2, y2, paint);
	}

	@Override protected void onDraw(Canvas canvas) {
		super.onDraw(canvas);
		if (!active) return;

		float width = getWidth();
		float height = getHeight();
		if (width <= 0 || height <= 0) return;

		int color = dynamicColors ? spectrumColor : Kido.AMBER;
		float left = width * 0.055f;
		float right = width * 0.945f;
		float horizon = height * 0.57f;
		float baseline = height * 0.83f;
		float usableWidth = right - left;
		float slotWidth = usableWidth / BANDS;
		float barWidth = Math.min(slotWidth * 0.62f, Kido.px(25));
		float segmentHeight = Kido.px(10);
		float segmentGap = Kido.px(5);
		float stackHeight = SEGMENTS * (segmentHeight + segmentGap);

		// Arcade stage framing and a restrained perspective floor.
		line(canvas, left, horizon, right, horizon, color, 0.52f, 2f);
		line(canvas, left, baseline + Kido.px(7), right, baseline + Kido.px(7),
				color, 0.36f, 1f);
		for (int i = 0; i <= 8; i++) {
			float x = left + usableWidth * i / 8f;
			line(canvas, x, horizon, width * 0.5f + (x - width * 0.5f) * 1.32f,
					height, color, 0.12f, 1f);
		}
		for (int i = 1; i <= 5; i++) {
			float t = i / 5f;
			float y = horizon + (height - horizon) * t * t;
			line(canvas, left, y, right, y, color, 0.10f + t * 0.08f, 1f);
		}

		// Thirty-two segmented towers form an arcade skyline; each tower is one live frequency band.
		for (int i = 0; i < BANDS; i++) {
			float level = levels[i];
			int lit = Math.min(SEGMENTS, Math.round(level * SEGMENTS));
			float centerX = left + slotWidth * (i + 0.5f);
			float x1 = centerX - barWidth * 0.5f;
			float x2 = centerX + barWidth * 0.5f;

			for (int segment = 0; segment < SEGMENTS; segment++) {
				float y2 = baseline - segment * (segmentHeight + segmentGap);
				float y1 = y2 - segmentHeight;
				rect.set(x1, y1, x2, y2);
				if (segment < lit) {
					paint.setStyle(Paint.Style.FILL);
					float intensity = 0.42f + 0.58f * (segment + 1f) / Math.max(1, lit);
					paint.setColor(Kido.withAlpha(color, intensity));
					canvas.drawRect(rect, paint);
					if (segment == lit - 1) {
						paint.setStyle(Paint.Style.STROKE);
						paint.setStrokeWidth(Kido.px(1.5f));
						paint.setColor(Kido.CREAM);
						canvas.drawRect(rect, paint);
					}
				} else if (segment == 0) {
					paint.setStyle(Paint.Style.STROKE);
					paint.setStrokeWidth(Kido.px(1f));
					paint.setColor(Kido.withAlpha(color, 0.20f));
					canvas.drawRect(rect, paint);
				}
			}
			// A narrow vertical spine makes each tower read like a game HUD meter.
			line(canvas, centerX, baseline + Kido.px(12), centerX,
					baseline + Kido.px(25), color, 0.55f, 2f);
		}

		// Compact mission-style readout sits above the skyline, away from the active meters.
		float panelTop = height * 0.19f;
		float panelBottom = height * 0.43f;
		float panelWidth = Math.min(width * 0.54f, Kido.px(900));
		float panelLeft = width * 0.5f - panelWidth * 0.5f;
		float panelRight = width * 0.5f + panelWidth * 0.5f;
		rect.set(panelLeft, panelTop, panelRight, panelBottom);
		paint.setStyle(Paint.Style.FILL);
		paint.setColor(Kido.withAlpha(Kido.VOID, 0.88f));
		canvas.drawRect(rect, paint);
		paint.setStyle(Paint.Style.STROKE);
		paint.setStrokeWidth(Kido.px(1.5f));
		paint.setColor(Kido.withAlpha(color, 0.56f));
		canvas.drawRect(rect, paint);
		float corner = Kido.px(18);
		line(canvas, panelLeft, panelTop, panelLeft + corner, panelTop, color, 0.95f, 3f);
		line(canvas, panelRight - corner, panelBottom, panelRight, panelBottom, color, 0.95f, 3f);

		String station = stationName.isEmpty() ? "KIDO RADIO" : stationName.toUpperCase(Locale.ROOT);
		String title = songTitle.isEmpty() ? "AWAITING TRACK" : songTitle.toUpperCase(Locale.ROOT);
		String artist = artistName.isEmpty() ? "ARTIST UNAVAILABLE" : artistName.toUpperCase(Locale.ROOT);
		drawText(canvas, "AUDIO SIGNAL // LIVE", width * 0.5f, panelTop + Kido.px(31),
				16, Kido.withAlpha(color, 0.90f), Kido.mono, panelWidth - Kido.px(36));
		drawText(canvas, title, width * 0.5f, panelTop + Kido.px(83),
				32, Kido.CREAM, Kido.condBold, panelWidth - Kido.px(44));
		drawText(canvas, station + "  /  " + artist, width * 0.5f,
				panelTop + Kido.px(119), 17, Kido.DIM, Kido.mono, panelWidth - Kido.px(44));
	}
}
