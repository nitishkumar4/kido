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

/** Rainmeter-inspired wide radial spectrum driven by Kido Radio frequency bands. */
final class AudioVisualizerView3 extends View {
	private static final int BANDS = 32;
	private static final int SPOKES = 64;
	private final float[] levels = new float[BANDS];
	private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
	private final TextPaint textPaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
	private final RectF oval = new RectF();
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

	private void drawOval(Canvas canvas, float cx, float cy, float rx, float ry,
			int color, float alpha, float strokeWidth) {
		paint.setStyle(Paint.Style.STROKE);
		paint.setStrokeWidth(Kido.px(strokeWidth));
		paint.setColor(Kido.withAlpha(color, alpha));
		oval.set(cx - rx, cy - ry, cx + rx, cy + ry);
		canvas.drawOval(oval, paint);
	}

	@Override protected void onDraw(Canvas canvas) {
		super.onDraw(canvas);
		if (!active) return;

		float width = getWidth();
		float height = getHeight();
		if (width <= 0 || height <= 0) return;

		int color = dynamicColors ? spectrumColor : Kido.AMBER;
		float cx = width * 0.5f;
		float cy = height * 0.49f;

		// Elliptical geometry uses the available widescreen area instead of leaving empty side margins.
		float innerRadiusX = Math.min(width * 0.205f, Kido.px(390));
		float innerRadiusY = Math.min(height * 0.225f, Kido.px(245));
		float outerRadiusX = width * 0.455f;
		float outerRadiusY = Math.min(height * 0.455f, Kido.px(475));
		float maxLengthX = outerRadiusX - innerRadiusX;
		float maxLengthY = outerRadiusY - innerRadiusY;

		drawOval(canvas, cx, cy, innerRadiusX - Kido.px(12),
				innerRadiusY - Kido.px(10), color, 0.20f, 1.5f);
		drawOval(canvas, cx, cy, innerRadiusX, innerRadiusY, color, 0.48f, 2f);
		drawOval(canvas, cx, cy, outerRadiusX + Kido.px(14),
				outerRadiusY + Kido.px(12), color, 0.18f, 1f);

		// Sixty-four radial spokes reuse the 32 live bands on both halves of the ellipse.
		paint.setStyle(Paint.Style.STROKE);
		paint.setStrokeCap(Paint.Cap.ROUND);
		paint.setStrokeWidth(Kido.px(5));
		for (int i = 0; i < SPOKES; i++) {
			float level = levels[i % BANDS];
			double angle = (Math.PI * 2.0 * i / SPOKES) - Math.PI / 2.0;
			float dx = (float) Math.cos(angle);
			float dy = (float) Math.sin(angle);
			float startX = cx + dx * (innerRadiusX + Kido.px(7));
			float startY = cy + dy * (innerRadiusY + Kido.px(7));
			float endX = startX + dx * (Kido.px(10) + level * maxLengthX);
			float endY = startY + dy * (Kido.px(10) + level * maxLengthY);
			paint.setColor(Kido.withAlpha(color, 0.22f + level * 0.78f));
			canvas.drawLine(startX, startY, endX, endY, paint);
		}
		paint.setStrokeCap(Paint.Cap.BUTT);

		// Sparse outer index marks reinforce the instrument-like Rainmeter framing.
		paint.setStyle(Paint.Style.STROKE);
		paint.setStrokeWidth(Kido.px(2));
		for (int i = 0; i < SPOKES; i += 4) {
			double angle = (Math.PI * 2.0 * i / SPOKES) - Math.PI / 2.0;
			float dx = (float) Math.cos(angle);
			float dy = (float) Math.sin(angle);
			float x1 = cx + dx * (outerRadiusX + Kido.px(22));
			float y1 = cy + dy * (outerRadiusY + Kido.px(18));
			float x2 = cx + dx * (outerRadiusX + Kido.px(i % 8 == 0 ? 32 : 26));
			float y2 = cy + dy * (outerRadiusY + Kido.px(i % 8 == 0 ? 28 : 22));
			paint.setColor(Kido.withAlpha(color, i % 8 == 0 ? 0.68f : 0.32f));
			canvas.drawLine(x1, y1, x2, y2, paint);
		}

		// A wider quiet centre gives track metadata room to breathe.
		paint.setStyle(Paint.Style.FILL);
		paint.setColor(Kido.VOID);
		oval.set(cx - innerRadiusX + Kido.px(18), cy - innerRadiusY + Kido.px(14),
				cx + innerRadiusX - Kido.px(18), cy + innerRadiusY - Kido.px(14));
		canvas.drawOval(oval, paint);
		drawOval(canvas, cx, cy, innerRadiusX - Kido.px(20),
				innerRadiusY - Kido.px(16), color, 0.24f, 1f);

		float centreWidth = innerRadiusX * 1.62f;
		String station = stationName.isEmpty() ? "KIDO RADIO" : stationName.toUpperCase(Locale.ROOT);
		String title = songTitle.isEmpty() ? "AWAITING TRACK" : songTitle.toUpperCase(Locale.ROOT);
		String artist = artistName.isEmpty() ? "ARTIST UNAVAILABLE" : artistName.toUpperCase(Locale.ROOT);
		drawText(canvas, station, cx, cy - Kido.px(58), 20,
				Kido.withAlpha(color, 0.85f), Kido.mono, centreWidth);
		drawText(canvas, title, cx, cy + Kido.px(2), 34,
				Kido.CREAM, Kido.condBold, centreWidth);
		drawText(canvas, artist, cx, cy + Kido.px(48), 19,
				Kido.DIM, Kido.mono, centreWidth);
	}
}
