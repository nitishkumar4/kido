package dev.glidian.kido;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.os.Build;
import android.text.TextUtils;
import android.text.TextPaint;
import android.view.View;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Locale;

/** Rainmeter-inspired radial spectrum driven by Kido Radio frequency bands. */
final class AudioVisualizerView3 extends View {
	private static final int BANDS = 32;
	private static final int SPOKES = 64;
	private final float[] levels = new float[BANDS];
	private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
	private final TextPaint textPaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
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

	private void drawRing(Canvas canvas, float cx, float cy, float radius,
			int color, float alpha, float strokeWidth) {
		paint.setStyle(Paint.Style.STROKE);
		paint.setStrokeWidth(Kido.px(strokeWidth));
		paint.setColor(Kido.withAlpha(color, alpha));
		canvas.drawCircle(cx, cy, radius, paint);
	}

	@Override protected void onDraw(Canvas canvas) {
		super.onDraw(canvas);
		if (!active) return;

		float width = getWidth();
		float height = getHeight();
		if (width <= 0 || height <= 0) return;

		int color = dynamicColors ? spectrumColor : Kido.AMBER;
		float cx = width * 0.5f;
		float cy = height * 0.47f;
		float innerRadius = Kido.px(205);
		float maxLength = Kido.px(138);
		float outerRadius = innerRadius + maxLength;

		// Fine circular guides give the spectrum the feel of a Rainmeter instrument skin.
		drawRing(canvas, cx, cy, innerRadius - Kido.px(12), color, 0.20f, 1.5f);
		drawRing(canvas, cx, cy, innerRadius, color, 0.48f, 2f);
		drawRing(canvas, cx, cy, outerRadius + Kido.px(18), color, 0.18f, 1f);

		// Sixty-four radial spokes reuse the 32 live bands on both halves of the circle.
		paint.setStyle(Paint.Style.STROKE);
		paint.setStrokeCap(Paint.Cap.ROUND);
		paint.setStrokeWidth(Kido.px(5));
		for (int i = 0; i < SPOKES; i++) {
			int band = i % BANDS;
			float level = levels[band];
			double angle = (Math.PI * 2.0 * i / SPOKES) - Math.PI / 2.0;
			float dx = (float) Math.cos(angle);
			float dy = (float) Math.sin(angle);
			float startRadius = innerRadius + Kido.px(7);
			float endRadius = startRadius + Kido.px(10) + level * maxLength;
			paint.setColor(Kido.withAlpha(color, 0.22f + level * 0.78f));
			canvas.drawLine(cx + dx * startRadius, cy + dy * startRadius,
					cx + dx * endRadius, cy + dy * endRadius, paint);
		}
		paint.setStrokeCap(Paint.Cap.BUTT);

		// Small outer index marks keep the circle legible without competing with the bars.
		paint.setStyle(Paint.Style.STROKE);
		paint.setStrokeWidth(Kido.px(2));
		for (int i = 0; i < SPOKES; i += 4) {
			double angle = (Math.PI * 2.0 * i / SPOKES) - Math.PI / 2.0;
			float dx = (float) Math.cos(angle);
			float dy = (float) Math.sin(angle);
			float r1 = outerRadius + Kido.px(27);
			float r2 = r1 + Kido.px(i % 8 == 0 ? 9 : 4);
			paint.setColor(Kido.withAlpha(color, i % 8 == 0 ? 0.68f : 0.32f));
			canvas.drawLine(cx + dx * r1, cy + dy * r1,
					cx + dx * r2, cy + dy * r2, paint);
		}

		// The centre stays quiet so track information remains readable on a TV.
		paint.setStyle(Paint.Style.FILL);
		paint.setColor(Kido.VOID);
		canvas.drawCircle(cx, cy, innerRadius - Kido.px(20), paint);
		drawRing(canvas, cx, cy, innerRadius - Kido.px(20), color, 0.24f, 1f);

		float centreWidth = Kido.px(300);
		String station = stationName.isEmpty() ? "KIDO RADIO" : stationName.toUpperCase(Locale.ROOT);
		String title = songTitle.isEmpty() ? "AWAITING TRACK" : songTitle.toUpperCase(Locale.ROOT);
		String artist = artistName.isEmpty() ? "ARTIST UNAVAILABLE" : artistName.toUpperCase(Locale.ROOT);
		drawText(canvas, station, cx, cy - Kido.px(58), 20,
				Kido.withAlpha(color, 0.85f), Kido.mono, centreWidth);
		drawText(canvas, title, cx, cy + Kido.px(2), 34,
				Kido.CREAM, Kido.condBold, centreWidth);
		drawText(canvas, artist, cx, cy + Kido.px(43), 19,
				Kido.DIM, Kido.mono, centreWidth);
	}
}
