package dev.glidian.kido;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.os.Build;
import android.text.TextUtils;
import android.text.TextPaint;
import android.view.View;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Locale;

/** Dreamlike moth sigil visualizer driven by Kido Radio frequency bands. */
final class AudioVisualizerView3 extends View {
	private static final int BANDS = 32;
	private static final int WING_BANDS = BANDS / 2;
	private static final int SOUL_BLUE = android.graphics.Color.rgb(151, 207, 231);
	private final float[] levels = new float[BANDS];
	private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
	private final TextPaint textPaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
	private final Path path = new Path();
	private final RectF oval = new RectF();
	private String songTitle = "";
	private String artistName = "";
	private String stationName = "";
	private int spectrumColor = SOUL_BLUE;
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
		spectrumColor = enabled ? colorForTrack(songTitle) : SOUL_BLUE;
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
		if (title.isEmpty()) return SOUL_BLUE;
		try {
			byte[] digest = MessageDigest.getInstance("SHA-256")
					.digest(title.getBytes(java.nio.charset.StandardCharsets.UTF_8));
			String hex = String.format(Locale.ROOT, "%02x%02x%02x",
					digest[0] & 0xFF, digest[1] & 0xFF, digest[2] & 0xFF);
			int rgb = android.graphics.Color.parseColor("#" + hex);
			float[] hsv = new float[3];
			android.graphics.Color.colorToHSV(rgb, hsv);
			hsv[1] = Math.max(0.48f, Math.min(0.78f, hsv[1]));
			hsv[2] = Math.max(0.78f, Math.min(0.94f, hsv[2]));
			return android.graphics.Color.HSVToColor(0xE6, hsv);
		} catch (NoSuchAlgorithmException ignored) {
			return SOUL_BLUE;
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

	private void strokePath(Canvas canvas, Path shape, int color, float alpha, float width) {
		paint.setStyle(Paint.Style.STROKE);
		paint.setStrokeCap(Paint.Cap.ROUND);
		paint.setStrokeJoin(Paint.Join.ROUND);
		paint.setStrokeWidth(Kido.px(width));
		paint.setColor(Kido.withAlpha(color, alpha));
		canvas.drawPath(shape, paint);
	}

	private void drawWing(Canvas canvas, float cx, float cy, float side, int color) {
		float span = Kido.px(300);
		float rootY = cy - Kido.px(8);
		float tipX = cx + side * span;
		float tipY = cy - Kido.px(150);

		path.reset();
		path.moveTo(cx + side * Kido.px(18), rootY);
		path.cubicTo(cx + side * Kido.px(80), cy - Kido.px(170),
				cx + side * Kido.px(205), cy - Kido.px(260), tipX, tipY);
		path.cubicTo(cx + side * Kido.px(285), cy - Kido.px(20),
				cx + side * Kido.px(205), cy + Kido.px(100),
				cx + side * Kido.px(35), cy + Kido.px(36));
		path.close();

		paint.setStyle(Paint.Style.FILL);
		paint.setColor(Kido.withAlpha(color, 0.055f));
		canvas.drawPath(path, paint);
		strokePath(canvas, path, Kido.CREAM, 0.72f, 2.1f);

		// Frequency bands pull the inner wing ribs outward; both wings mirror the same live spectrum.
		for (int i = 0; i < WING_BANDS; i++) {
			float t = (i + 1f) / (WING_BANDS + 1f);
			float level = levels[i];
			float x = cx + side * (Kido.px(32) + span * (0.12f + t * 0.78f));
			float upper = cy - Kido.px(22 + 118 * (float) Math.sin(t * Math.PI * 0.78f));
			float lower = cy + Kido.px(18 + 44 * (float) Math.sin(t * Math.PI));
			float spread = Kido.px(12 + level * 42);
			path.reset();
			path.moveTo(cx + side * Kido.px(22), cy + Kido.px(8));
			path.cubicTo(cx + side * Kido.px(85), upper - spread,
					x - side * Kido.px(40), upper - spread * 0.45f, x, upper);
			strokePath(canvas, path, color, 0.24f + level * 0.68f, 1.2f);

			path.reset();
			path.moveTo(cx + side * Kido.px(24), cy + Kido.px(12));
			path.cubicTo(cx + side * Kido.px(100), lower + spread * 0.25f,
					x - side * Kido.px(35), lower + spread, x, lower);
			strokePath(canvas, path, color, 0.16f + level * 0.48f, 1f);
		}

		// Fine trailing marks give the silhouette a fragile, hand-inked edge.
		for (int i = 0; i < 5; i++) {
			float t = i / 4f;
			float x = cx + side * Kido.px(72 + t * 190);
			float y = cy + Kido.px(38 + t * 24);
			line(canvas, cx + side * Kido.px(28), cy + Kido.px(22),
					x, y, Kido.CREAM, 0.12f, 1f);
		}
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

		int color = dynamicColors ? spectrumColor : SOUL_BLUE;
		float cx = width * 0.5f;
		float cy = height * 0.46f;

		// Quiet cave-like framing, kept deliberately faint behind the sigil.
		line(canvas, width * 0.08f, height * 0.78f, width * 0.92f,
				height * 0.78f, Kido.CREAM, 0.10f, 1f);
		for (int i = 0; i < 9; i++) {
			float x = width * (0.08f + i * 0.105f);
			float drop = Kido.px(14 + (i % 3) * 8);
			line(canvas, x, height * 0.12f, x + Kido.px(10),
					height * 0.12f + drop, Kido.CREAM, 0.10f, 1f);
		}

		drawWing(canvas, cx, cy, -1f, color);
		drawWing(canvas, cx, cy, 1f, color);

		// The small Soul vessel brightens with the overall signal energy.
		float energy = 0f;
		for (int i = 0; i < BANDS; i++) energy += levels[i];
		energy /= BANDS;
		float orbRadius = Kido.px(13 + energy * 13);
		paint.setStyle(Paint.Style.FILL);
		paint.setColor(Kido.withAlpha(color, 0.10f + energy * 0.24f));
		canvas.drawCircle(cx, cy + Kido.px(4), orbRadius * 2.7f, paint);
		paint.setColor(Kido.CREAM);
		canvas.drawCircle(cx, cy + Kido.px(4), orbRadius * 0.58f, paint);
		paint.setStyle(Paint.Style.STROKE);
		paint.setStrokeWidth(Kido.px(1.5f));
		paint.setColor(Kido.withAlpha(color, 0.88f));
		canvas.drawCircle(cx, cy + Kido.px(4), orbRadius, paint);
		canvas.drawCircle(cx, cy + Kido.px(4), orbRadius * 1.55f, paint);

		// Fixed mote positions; their brightness follows nearby frequency bands, never random motion.
		for (int i = 0; i < 16; i++) {
			float t = i / 15f;
			float x = width * (0.18f + t * 0.64f);
			float y = height * (0.25f + (i % 4) * 0.105f);
			float level = levels[(i * 7) % BANDS];
			float radius = Kido.px(1.5f + level * 2.8f);
			paint.setStyle(Paint.Style.FILL);
			paint.setColor(Kido.withAlpha(color, 0.16f + level * 0.72f));
			canvas.drawCircle(x, y, radius, paint);
		}

		String title = songTitle.isEmpty() ? "DREAMING" : songTitle.toUpperCase(Locale.ROOT);
		String artist = artistName.isEmpty() ? "KIDO RADIO" : artistName.toUpperCase(Locale.ROOT);
		String station = stationName.isEmpty() ? "" : stationName.toUpperCase(Locale.ROOT);
		float textY = height * 0.83f;
		drawText(canvas, title, cx, textY, 25, Kido.CREAM, Kido.condBold,
				width * 0.58f);
		drawText(canvas, artist + (station.isEmpty() ? "" : "  //  " + station),
				cx, textY + Kido.px(31), 15, Kido.DIM, Kido.mincho, width * 0.58f);
	}
}
