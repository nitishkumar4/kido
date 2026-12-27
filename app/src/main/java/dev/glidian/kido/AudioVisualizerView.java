package dev.glidian.kido;

import android.content.Context;
import android.content.BroadcastReceiver;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Build;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.text.TextUtils;
import android.text.TextPaint;
import android.view.View;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Locale;

/** Audio-reactive mechanical iris driven by Kido Radio's 32 frequency bands. */
final class AudioVisualizerView extends View {
	private static final int[] LEVELS = {
		5, 8, 12, 9, 15, 19, 14, 11,
		18, 24, 20, 16, 12, 18, 25, 22,
		17, 13, 19, 27, 23, 16, 12, 20,
		28, 24, 18, 13, 21, 29, 25, 18
	};
	private static final int CORE_SECTORS = 8;
	private static final int TICK_COUNT = 64;

	private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
	private final TextPaint metadataPaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
	private final int[] liveLevels = LEVELS.clone();
	private final Path bladePath = new Path();
	private String songTitle = "";
	private int spectrumColor = Kido.AMBER;
	private boolean dynamicColors;
	private boolean paused;
	private String artistName = "";
	private String stationName = "";
	private boolean receiverRegistered;

	private final BroadcastReceiver spectrumReceiver = new BroadcastReceiver() {
		@Override public void onReceive(Context context, Intent intent) {
			String state = value(intent.getStringExtra("state"));
			if (!state.isEmpty()) paused = "PAUSED".equals(state);

			int[] incoming = intent.getIntArrayExtra(RadioService.EXTRA_SPECTRUM);
			if (incoming != null && incoming.length == liveLevels.length) {
				System.arraycopy(incoming, 0, liveLevels, 0, liveLevels.length);
			}
			String incomingTitle = value(intent.getStringExtra(RadioService.EXTRA_TRACK_TITLE));
			if (!incomingTitle.equals(songTitle)) {
				songTitle = incomingTitle;
				if (dynamicColors) spectrumColor = colorForTrack(songTitle);
			}
			artistName = value(intent.getStringExtra(RadioService.EXTRA_ARTIST));
			stationName = value(intent.getStringExtra(RadioService.EXTRA_NAME));
			invalidate();
		}
	};

	AudioVisualizerView(Context context) {
		super(context);
		setFocusable(true);
		setFocusableInTouchMode(true);
		setBackgroundColor(Kido.VOID);
		dynamicColors = getContext().getSharedPreferences("kido", Context.MODE_PRIVATE)
				.getBoolean("visualizer_dynamic_colors", false);
		metadataPaint.setTextAlign(Paint.Align.CENTER);
	}

	@Override
	protected void onAttachedToWindow() {
		super.onAttachedToWindow();
		IntentFilter filter = new IntentFilter(RadioService.ACTION_VISUALIZER_DATA);
		if (Build.VERSION.SDK_INT >= 33) {
			getContext().registerReceiver(spectrumReceiver, filter, Context.RECEIVER_NOT_EXPORTED);
		} else {
			getContext().registerReceiver(spectrumReceiver, filter);
		}
		receiverRegistered = true;
	}

	@Override
	protected void onDetachedFromWindow() {
		setSpectrumActive(false);
		if (receiverRegistered) {
			getContext().unregisterReceiver(spectrumReceiver);
			receiverRegistered = false;
		}
		super.onDetachedFromWindow();
	}

	void setDynamicColors(boolean enabled) {
		dynamicColors = enabled;
		spectrumColor = enabled ? colorForTrack(songTitle) : Kido.AMBER;
		invalidate();
	}

	void setSpectrumActive(boolean active) {
		getContext().startService(new Intent(getContext(), RadioService.class)
				.setAction(RadioService.ACTION_VISUALIZER_ACTIVE).putExtra("active", active));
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

	private float sectorEnergy(int sector) {
		int first = sector * (liveLevels.length / CORE_SECTORS);
		int total = 0;
		for (int i = first; i < first + liveLevels.length / CORE_SECTORS; i++) {
			total += Math.max(0, Math.min(30, liveLevels[i]));
		}
		return total / (float) ((liveLevels.length / CORE_SECTORS) * 30);
	}

	private void drawReactor(Canvas canvas) {
		float width = getWidth();
		float height = getHeight();
		if (width <= 0 || height <= 0) return;

		float cx = width * 0.5f;
		float cy = height * 0.59f;
		float radius = Math.min(width * 0.29f, height * 0.34f);
		float energy = 0f;
		for (int i = 0; i < CORE_SECTORS; i++) energy += sectorEnergy(i);
		energy /= CORE_SECTORS;

		int color = dynamicColors ? spectrumColor : Kido.AMBER;
		float opacity = paused ? 0.28f : 1f;

		paint.setStyle(Paint.Style.STROKE);
		paint.setStrokeCap(Paint.Cap.SQUARE);
		paint.setStrokeWidth(Kido.px(1.5f));
		paint.setColor(Kido.withAlpha(color, 0.22f * opacity));
		canvas.drawCircle(cx, cy, radius + Kido.px(35), paint);
		canvas.drawCircle(cx, cy, radius + Kido.px(23), paint);
		paint.setStrokeWidth(Kido.px(2));
		paint.setColor(Kido.withAlpha(color, 0.72f * opacity));
		canvas.drawCircle(cx, cy, radius + Kido.px(9), paint);

		// Calibrated perimeter marks; their length follows nearby audio energy.
		float tickInner = radius + Kido.px(15);
		for (int i = 0; i < TICK_COUNT; i++) {
			double angle = Math.toRadians(-90 + i * (360.0 / TICK_COUNT));
			float localEnergy = sectorEnergy(i * CORE_SECTORS / TICK_COUNT);
			float length = Kido.px(i % 4 == 0 ? 12 : 5) + Kido.px(7) * localEnergy;
			float x1 = cx + (float) Math.cos(angle) * tickInner;
			float y1 = cy + (float) Math.sin(angle) * tickInner;
			float x2 = cx + (float) Math.cos(angle) * (tickInner + length);
			float y2 = cy + (float) Math.sin(angle) * (tickInner + length);
			paint.setStrokeWidth(Kido.px(i % 4 == 0 ? 2 : 1));
			paint.setColor(Kido.withAlpha(color, (i % 4 == 0 ? 0.78f : 0.32f) * opacity));
			canvas.drawLine(x1, y1, x2, y2, paint);
		}

		// Eight overlapping iris blades open and close with their audio-band group.
		for (int i = 0; i < CORE_SECTORS; i++) {
			float level = sectorEnergy(i);
			float inner = radius * (0.34f + level * 0.22f);
			double start = Math.toRadians(-90 + i * 45 + 4);
			double end = Math.toRadians(-90 + (i + 1) * 45 - 4);
			double innerStart = start + Math.toRadians(10);
			double innerEnd = end - Math.toRadians(10);

			float ox1 = cx + (float) Math.cos(start) * radius;
			float oy1 = cy + (float) Math.sin(start) * radius;
			float ox2 = cx + (float) Math.cos(end) * radius;
			float oy2 = cy + (float) Math.sin(end) * radius;
			float ix1 = cx + (float) Math.cos(innerStart) * inner;
			float iy1 = cy + (float) Math.sin(innerStart) * inner;
			float ix2 = cx + (float) Math.cos(innerEnd) * inner;
			float iy2 = cy + (float) Math.sin(innerEnd) * inner;

			bladePath.reset();
			bladePath.moveTo(ox1, oy1);
			bladePath.lineTo(ox2, oy2);
			bladePath.lineTo(ix2, iy2);
			bladePath.lineTo(ix1, iy1);
			bladePath.close();

			paint.setStyle(Paint.Style.FILL);
			paint.setColor(Kido.withAlpha(color, (0.035f + level * 0.09f) * opacity));
			canvas.drawPath(bladePath, paint);
			paint.setStyle(Paint.Style.STROKE);
			paint.setStrokeWidth(Kido.px(2));
			paint.setColor(Kido.withAlpha(color, (0.38f + level * 0.48f) * opacity));
			canvas.drawPath(bladePath, paint);

			// Short inner-edge highlight makes each blade read as a machined part.
			paint.setStrokeWidth(Kido.px(3));
			paint.setColor(Kido.withAlpha(Kido.CREAM, (0.12f + level * 0.36f) * opacity));
			canvas.drawLine(ix1, iy1, ix2, iy2, paint);
		}

		// Central aperture and its restrained concentric hardware.
		float aperture = radius * (0.27f + energy * 0.12f);
		paint.setStyle(Paint.Style.FILL);
		paint.setColor(Kido.VOID);
		canvas.drawCircle(cx, cy, aperture + Kido.px(5), paint);
		paint.setStyle(Paint.Style.STROKE);
		paint.setStrokeWidth(Kido.px(2));
		paint.setColor(Kido.withAlpha(color, 0.9f * opacity));
		canvas.drawCircle(cx, cy, aperture, paint);
		paint.setStrokeWidth(Kido.px(1));
		paint.setColor(Kido.withAlpha(Kido.CREAM, 0.28f * opacity));
		canvas.drawCircle(cx, cy, aperture * 0.72f, paint);
		paint.setStyle(Paint.Style.FILL);
		paint.setColor(Kido.withAlpha(color, (0.08f + energy * 0.16f) * opacity));
		canvas.drawCircle(cx, cy, aperture * 0.62f, paint);
		paint.setColor(Kido.withAlpha(Kido.CREAM, 0.7f * opacity));
		canvas.drawCircle(cx, cy, Kido.px(3), paint);

		// Four fixed registration notches anchor the otherwise circular assembly.
		paint.setStyle(Paint.Style.STROKE);
		paint.setStrokeWidth(Kido.px(2));
		paint.setColor(Kido.withAlpha(color, 0.75f * opacity));
		for (int i = 0; i < 4; i++) {
			double angle = Math.toRadians(-45 + i * 90);
			float x1 = cx + (float) Math.cos(angle) * (radius + Kido.px(25));
			float y1 = cy + (float) Math.sin(angle) * (radius + Kido.px(25));
			float x2 = cx + (float) Math.cos(angle) * (radius + Kido.px(38));
			float y2 = cy + (float) Math.sin(angle) * (radius + Kido.px(38));
			canvas.drawLine(x1, y1, x2, y2, paint);
		}
	}

	private void drawMetadata(Canvas canvas) {
		float left = Kido.px(80);
		float top = Kido.px(76);

		metadataPaint.setStyle(Paint.Style.FILL);
		metadataPaint.setTextAlign(Paint.Align.LEFT);
		metadataPaint.setTypeface(Kido.mono);
		metadataPaint.setTextSize(Kido.px(23));
		metadataPaint.setColor(Kido.GREEN);
		canvas.drawText("NOW PLAYING", left + Kido.px(20), top + Kido.px(18), metadataPaint);

		paint.setStyle(Paint.Style.FILL);
		paint.setColor(Kido.GREEN);
		canvas.drawRect(left, top + Kido.px(1), left + Kido.px(5), top + Kido.px(24), paint);

		metadataPaint.setTypeface(Kido.condBold);
		metadataPaint.setTextSize(Kido.px(48));
		metadataPaint.setColor(Kido.CREAM);
		String title = songTitle.isEmpty() ? "AWAITING TRACK METADATA"
			: songTitle.toUpperCase(Locale.ROOT);
		String titleDisplay = TextUtils.ellipsize(title, metadataPaint,
				getWidth() - left - Kido.px(80), TextUtils.TruncateAt.END).toString();
		canvas.drawText(titleDisplay, left, top + Kido.px(86), metadataPaint);

		metadataPaint.setTypeface(Kido.mono);
		metadataPaint.setTextSize(Kido.px(26));
		metadataPaint.setColor(Kido.DIM);
		String artist = artistName.isEmpty() ? "ARTIST UNAVAILABLE"
			: artistName.toUpperCase(Locale.ROOT);
		String artistDisplay = TextUtils.ellipsize(artist, metadataPaint,
				getWidth() - left - Kido.px(160), TextUtils.TruncateAt.END).toString();
		canvas.drawText(artistDisplay, left, top + Kido.px(132), metadataPaint);
	}

	@Override
	protected void onDraw(Canvas canvas) {
		super.onDraw(canvas);
		drawReactor(canvas);
		drawMetadata(canvas);
	}
}
