package dev.glidian.kido;

import android.content.Context;
import android.content.BroadcastReceiver;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Build;
import android.os.SystemClock;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.text.TextUtils;
import android.text.TextPaint;
import android.view.View;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Locale;

/** Full-screen mirrored 64-bar spectrum driven by 32 Kido Radio frequency bands. */
final class AudioVisualizerView extends View {
	private static final int[] LEVELS = {
		5, 8, 12, 9, 15, 19, 14, 11,
		18, 24, 20, 16, 12, 18, 25, 22,
		17, 13, 19, 27, 23, 16, 12, 20,
		28, 24, 18, 13, 21, 29, 25, 18
	};

	private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
	private final TextPaint metadataPaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
	private final int[] liveLevels = LEVELS.clone();
	private String songTitle = "";
	private int spectrumColor = Kido.AMBER;
	private boolean dynamicColors;
	private String artistName = "";
	private String stationName = "";
	private boolean receiverRegistered;
	private String lastPlaybackState = "";
	private long backgroundPulseStart;
	private int backgroundPulseType;
	private static final long BACKGROUND_PULSE_DURATION_MS = 1200L;
	private final BroadcastReceiver spectrumReceiver = new BroadcastReceiver() {
		@Override public void onReceive(Context context, Intent intent) {
			String incomingState = value(intent.getStringExtra("state"));
			if (!incomingState.isEmpty()) {
				boolean wasPaused = "PAUSED".equals(lastPlaybackState);
				boolean isPaused = "PAUSED".equals(incomingState);
				if (wasPaused != isPaused) startBackgroundPulse(isPaused ? 2 : 3);
				lastPlaybackState = incomingState;
			}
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

	private void startBackgroundPulse(int type) {
		backgroundPulseType = type;
		backgroundPulseStart = SystemClock.uptimeMillis();
		postInvalidateOnAnimation();
	}

	// Each stroke is a straight circuit trace in a compact 3x3 letter grid.
	private static final float[][] PAUSED_STROKES = {
		// P
		{0, 0, 0, 3}, {0, 0, 2, 0}, {2, 0, 2, 1.5f}, {2, 1.5f, 0, 1.5f},
		// A
		{0, 3, 1, 0}, {1, 0, 2, 3}, {0.5f, 1.5f, 1.5f, 1.5f},
		// U
		{0, 0, 0, 3}, {0, 3, 2, 3}, {2, 3, 2, 0},
		// S
		{2, 0, 0, 0}, {0, 0, 0, 1.5f}, {0, 1.5f, 2, 1.5f},
		{2, 1.5f, 2, 3}, {2, 3, 0, 3},
		// E
		{0, 0, 0, 3}, {0, 0, 2, 0}, {0, 1.5f, 1.7f, 1.5f}, {0, 3, 2, 3},
		// D
		{0, 0, 0, 3}, {0, 0, 1.5f, 0}, {1.5f, 0, 2, 0.5f},
		{2, 0.5f, 2, 2.5f}, {2, 2.5f, 1.5f, 3}, {1.5f, 3, 0, 3}
	};

	private void drawPausedWord(Canvas canvas, float progress) {
		float unit = Kido.px(28);
		float letterStep = unit * 3f;
		float wordWidth = letterStep * 6f - unit;
		float left = (getWidth() - wordWidth) / 2f;
		float top = (getHeight() - unit * 3f) / 2f;
		float completed = Math.min(1f, Math.max(0f, progress)) * PAUSED_STROKES.length;
		int fullStrokes = (int) completed;
		float partial = completed - fullStrokes;

		paint.setStyle(Paint.Style.STROKE);
		paint.setStrokeCap(Paint.Cap.SQUARE);
		paint.setStrokeWidth(Kido.px(2.5f));
		paint.setColor(Kido.withAlpha(Kido.AMBER, 0.95f));
		for (int i = 0; i < fullStrokes; i++) {
			drawPausedStroke(canvas, PAUSED_STROKES[i], left, top, letterStep, unit, 1f);
		}
		if (fullStrokes < PAUSED_STROKES.length) {
			float[] stroke = PAUSED_STROKES[fullStrokes];
			drawPausedStroke(canvas, stroke, left, top, letterStep, unit, partial);
			float x = left + (fullStrokes / 4) * letterStep + (stroke[0] + (stroke[2] - stroke[0]) * partial) * unit;
			float y = top + (stroke[1] + (stroke[3] - stroke[1]) * partial) * unit;
			paint.setStyle(Paint.Style.FILL);
			paint.setColor(Kido.CREAM);
			canvas.drawCircle(x, y, Kido.px(3), paint);
		}
	}

	private void drawPausedStroke(Canvas canvas, float[] stroke, float left, float top,
			float letterStep, float unit, float progress) {
		float x1 = left + stroke[0] * unit;
		float y1 = top + stroke[1] * unit;
		float x2 = left + (stroke[2] * unit) * 1f;
		float y2 = top + stroke[3] * unit;
		// Stroke index is grouped four traces per letter except where a glyph has extra segments.
		int letter = 0;
		int remaining = PAUSED_STROKES.length;
		for (int i = 0; i < PAUSED_STROKES.length; i++) {
			if (PAUSED_STROKES[i] == stroke) {
				remaining = i;
				break;
			}
		}
		letter = remaining < 4 ? 0 : remaining < 7 ? 1 : remaining < 10 ? 2
				: remaining < 15 ? 3 : remaining < 19 ? 4 : 5;
		x1 += letter * letterStep;
		x2 += letter * letterStep;
		paint.setStyle(Paint.Style.STROKE);
		canvas.drawLine(x1, y1, x1 + (x2 - x1) * progress, y1 + (y2 - y1) * progress, paint);
	}

	private void drawBackground(Canvas canvas, float progress, int pulseType) {
		float width = getWidth();
		float height = getHeight();
		float spacing = Kido.px(80);
		float majorSpacing = spacing * 2f;
		paint.setStyle(Paint.Style.STROKE);
		paint.setStrokeWidth(Kido.px(1));
		paint.setColor(0x1835E879);
		for (float x = 0; x <= width; x += spacing) {
			canvas.drawLine(x, 0, x, height, paint);
		}
		for (float y = 0; y <= height; y += spacing) {
			canvas.drawLine(0, y, width, y, paint);
		}

		// Quiet theme-colored nodes keep the grid readable when no signal is moving.
		paint.setStrokeWidth(Kido.px(1.5f));
		paint.setStrokeCap(Paint.Cap.SQUARE);
		float arm = Kido.px(5);
		for (float x = 0; x <= width; x += majorSpacing) {
			for (float y = 0; y <= height; y += majorSpacing) {
				paint.setColor(Kido.withAlpha(Kido.AMBER, 0.62f));
				canvas.drawLine(x - arm, y, x + arm, y, paint);
				canvas.drawLine(x, y - arm, x, y + arm, paint);
			}
		}

		if (pulseType == 2) {
			drawPausedWord(canvas, progress);
			return;
		}
		if (pulseType == 0 || width <= 0 || height <= 0) return;

		// Three short signal runs travel between neighboring intersections.
		// Drawing is limited to this transition; the idle screen has no animation loop.
		float alpha = pulseType == 2 ? 0.62f : 1f;
		int columns = Math.max(1, (int) (width / majorSpacing));
		int rows = Math.max(1, (int) (height / majorSpacing));
		drawSignal(canvas, progress, majorSpacing,
				Math.min(columns - 1, Math.max(0, columns / 8)), Math.min(rows, Math.max(0, rows / 3)),
				true, 1, alpha);
		drawSignal(canvas, progress, majorSpacing,
				Math.min(columns, Math.max(0, columns / 2)), Math.min(rows - 1, Math.max(0, rows * 2 / 3)),
				false, -1, alpha);
		drawSignal(canvas, progress, majorSpacing,
				Math.min(columns - 1, Math.max(0, columns * 2 / 3)), Math.min(rows, Math.max(0, rows / 2)),
				true, -1, alpha);
	}

	private void drawSignal(Canvas canvas, float progress, float spacing, int cellX, int cellY,
			boolean horizontal, int direction, float alpha) {
		float startX = cellX * spacing;
		float startY = cellY * spacing;
		float endX = startX + (horizontal ? spacing * direction : 0f);
		float endY = startY + (horizontal ? 0f : spacing * direction);
		float x = startX + (endX - startX) * progress;
		float y = startY + (endY - startY) * progress;

		paint.setStyle(Paint.Style.STROKE);
		paint.setStrokeCap(Paint.Cap.ROUND);
		paint.setStrokeWidth(Kido.px(2.5f));
		paint.setColor(Kido.withAlpha(Kido.AMBER, alpha));
		canvas.drawLine(startX, startY, x, y, paint);

		paint.setStyle(Paint.Style.FILL);
		paint.setColor(Kido.withAlpha(Kido.CREAM, alpha));
		canvas.drawCircle(x, y, Kido.px(3), paint);

		// Briefly brighten the destination node as the signal reaches it.
		if (progress > 0.82f) {
			float arrival = (progress - 0.82f) / 0.18f;
			paint.setColor(Kido.withAlpha(Kido.AMBER, alpha * arrival));
			canvas.drawCircle(endX, endY, Kido.px(4), paint);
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
				: songTitle.toUpperCase(java.util.Locale.ROOT);
		String titleDisplay = TextUtils.ellipsize(title, metadataPaint,
				getWidth() - left - Kido.px(80), TextUtils.TruncateAt.END).toString();
		canvas.drawText(titleDisplay, left, top + Kido.px(86), metadataPaint);

		metadataPaint.setTypeface(Kido.mono);
		metadataPaint.setTextSize(Kido.px(26));
		metadataPaint.setColor(Kido.DIM);
		String artist = artistName.isEmpty() ? "ARTIST UNAVAILABLE"
				: artistName.toUpperCase(java.util.Locale.ROOT);
		String artistDisplay = TextUtils.ellipsize(artist, metadataPaint,
				getWidth() - left - Kido.px(160), TextUtils.TruncateAt.END).toString();
		canvas.drawText(artistDisplay, left, top + Kido.px(132), metadataPaint);
	}
	private void drawBar(Canvas canvas, float x, int level, float baseline,
			float barWidth, float segmentHeight) {
		float segmentStep = Kido.px(10);
		float gap = Kido.px(3);
		paint.setColor(dynamicColors ? spectrumColor : Kido.AMBER);
		for (int i = 0; i < level; i++) {
			float top = baseline - (i + 1) * segmentStep + gap;
			canvas.drawRect(x, top, x + barWidth, top + segmentHeight, paint);
		}
	}

	@Override
	protected void onDraw(Canvas canvas) {
		super.onDraw(canvas);
		long elapsed = backgroundPulseStart == 0L ? BACKGROUND_PULSE_DURATION_MS
				: SystemClock.uptimeMillis() - backgroundPulseStart;
		boolean pulsing = elapsed < BACKGROUND_PULSE_DURATION_MS;
		float pulseProgress = pulsing ? elapsed / (float) BACKGROUND_PULSE_DURATION_MS : 1f;
		drawBackground(canvas, pulseProgress, backgroundPulseType);
		if (pulsing) postInvalidateOnAnimation();
		else if (backgroundPulseType == 3) backgroundPulseType = 0;
		paint.setStyle(Paint.Style.FILL);
		drawMetadata(canvas);

		final int count = LEVELS.length;
		final float center = getWidth() / 2f;
		final float pitch = getWidth() / (count * 2f);
		final float centerGap = Kido.px(15);
		final float halfGap = centerGap / 2f;
		final float barWidth = pitch - centerGap;
		final float baseline = getHeight();
		final float segmentHeight = Kido.px(7);
		for (int i = 0; i < count; i++) {
			int level = liveLevels[i];
			float offset = halfGap + i * pitch;
			drawBar(canvas, center - offset - barWidth, level, baseline, barWidth, segmentHeight);
			drawBar(canvas, center + offset, level, baseline, barWidth, segmentHeight);
		}

	}
}
