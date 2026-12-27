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

/** NERV-style synchronization monitor driven by Radio frequency bands. */
final class AudioVisualizerView3 extends View {
	private static final int BANDS = 32;
	private static final int SEGMENTS = 12;
	private static final int CHANNELS = 3;
	private static final int[] CHANNEL_START = { 0, 6, 18 };
	private static final int[] CHANNEL_END = { 6, 18, 32 };
	private static final String[] CHANNEL_NAMES = { "LOW FREQUENCY", "MID FREQUENCY", "HIGH FREQUENCY" };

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
	private float bassEnvelope;
	private float syncRate;

	private final BroadcastReceiver receiver = new BroadcastReceiver() {
		@Override public void onReceive(Context context, Intent intent) {
			String incomingTitle = value(intent.getStringExtra(RadioService.EXTRA_TRACK_TITLE));
			String incomingArtist = value(intent.getStringExtra(RadioService.EXTRA_ARTIST));
			String incomingStation = value(intent.getStringExtra(RadioService.EXTRA_NAME));
			if (!incomingTitle.equals(songTitle)) {
				songTitle = incomingTitle;
				if (dynamicColors) spectrumColor = colorForTrack(songTitle);
			}
			artistName = incomingArtist;
			stationName = incomingStation;

			int[] incoming = intent.getIntArrayExtra(RadioService.EXTRA_SPECTRUM);
			if (incoming != null && incoming.length == BANDS) {
				float bass = 0f;
				float total = 0f;
				for (int i = 0; i < BANDS; i++) {
					float target = Math.max(0f, Math.min(1f, incoming[i] / 30f));
					levels[i] += (target - levels[i]) * (target > levels[i] ? 0.68f : 0.22f);
					total += target;
					if (i < 6) bass += target;
				}
				bass /= 6f;
				bassEnvelope += (bass - bassEnvelope) * (bass > bassEnvelope ? 0.72f : 0.16f);
				syncRate += (total / BANDS * 100f - syncRate) * 0.28f;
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

	private void text(Canvas canvas, String value, float x, float baseline,
			float size, int color, android.graphics.Typeface typeface) {
		textPaint.setTypeface(typeface);
		textPaint.setTextSize(Kido.px(size));
		textPaint.setColor(color);
		canvas.drawText(value, x, baseline, textPaint);
	}

	private void rule(Canvas canvas, float x1, float y1, float x2, float y2, int color, float width) {
		paint.setStyle(Paint.Style.STROKE);
		paint.setStrokeWidth(Kido.px(width));
		paint.setColor(color);
		canvas.drawLine(x1, y1, x2, y2, paint);
	}

	private void drawChannel(Canvas canvas, int channel, float centerX, float top,
			float width, float height, int color) {
		int start = CHANNEL_START[channel];
		int end = CHANNEL_END[channel];
		float average = 0f;
		for (int i = start; i < end; i++) average += levels[i];
		average /= end - start;

		float gap = Kido.px(5);
		float segmentHeight = (height - gap * (SEGMENTS - 1)) / SEGMENTS;
		float segmentWidth = width / (end - start);
		for (int i = 0; i < SEGMENTS; i++) {
			float threshold = (i + 1f) / SEGMENTS;
			float activity = 0f;
			for (int band = start; band < end; band++) {
				activity += levels[band] > threshold ? 1f : 0f;
			}
			activity /= end - start;
			for (int band = start; band < end; band++) {
				float level = levels[band];
				float x = centerX - width / 2f + (band - start) * segmentWidth;
				float y = top + height - segmentHeight - i * (segmentHeight + gap);
				boolean lit = level >= threshold;
				paint.setStyle(Paint.Style.FILL);
				paint.setColor(lit ? Kido.withAlpha(color, 0.45f + level * 0.55f)
						: Kido.withAlpha(color, 0.075f));
				canvas.drawRect(x, y, x + segmentWidth - Kido.px(4),
						y + segmentHeight, paint);
			}
		}

		float markerY = top + height - average * height;
		paint.setStyle(Paint.Style.FILL);
		paint.setColor(color);
		canvas.drawRect(centerX - width / 2f, markerY, centerX + width / 2f,
				markerY + Kido.px(3), paint);
	}

	private void drawMetadata(Canvas canvas, float width, float height, int color) {
		float left = Kido.px(92);
		float top = height - Kido.px(210);
		float available = width - left * 2f;

		rule(canvas, left, top, width - left, top, Kido.withAlpha(color, 0.55f), 2f);
		text(canvas, "NOW PLAYING  //  " + (stationName.isEmpty() ? "RADIO LINK" : stationName.toUpperCase(Locale.ROOT)),
				left, top + Kido.px(34), 23, color, Kido.mono);

		String title = songTitle.isEmpty() ? "AWAITING TRACK METADATA" : songTitle.toUpperCase(Locale.ROOT);
		textPaint.setTypeface(Kido.condBold);
		textPaint.setTextSize(Kido.px(47));
		String displayTitle = TextUtils.ellipsize(title, textPaint, available, TextUtils.TruncateAt.END).toString();
		text(canvas, displayTitle, left, top + Kido.px(94), 47, Kido.CREAM, Kido.condBold);

		String artist = artistName.isEmpty() ? "ARTIST UNAVAILABLE" : artistName.toUpperCase(Locale.ROOT);
		textPaint.setTypeface(Kido.mono);
		textPaint.setTextSize(Kido.px(25));
		String displayArtist = TextUtils.ellipsize(artist, textPaint, available, TextUtils.TruncateAt.END).toString();
		text(canvas, "ARTIST  //  " + displayArtist, left, top + Kido.px(137), 25, Kido.DIM, Kido.mono);
	}

	@Override protected void onDraw(Canvas canvas) {
		super.onDraw(canvas);
		if (!active) return;
		float width = getWidth();
		float height = getHeight();
		if (width <= 0 || height <= 0) return;

		int color = dynamicColors ? spectrumColor : Kido.AMBER;
		float left = Kido.px(150);
		float right = width - left;
		float top = Kido.px(190);
		float chartBottom = height - Kido.px(285);
		float chartHeight = chartBottom - top;
		float channelGap = Kido.px(70);
		float channelWidth = (right - left - channelGap * 2f) / CHANNELS;
		float channelHeight = chartHeight - Kido.px(72);

		// NERV diagnostic header and angular instrument frame.
		text(canvas, "NERV // SYNCHRONIZATION MONITOR", left, Kido.px(100), 28, color, Kido.mono);
		text(canvas, "AUDIO ANALYSIS SYSTEM  /  LIVE", left, Kido.px(139), 19,
				Kido.withAlpha(color, 0.62f), Kido.mono);
		text(canvas, String.format(Locale.ROOT, "%02d%%", Math.max(0, Math.min(99, Math.round(syncRate)))),
				right - Kido.px(104), Kido.px(113), 42, Kido.CREAM, Kido.condBold);
		text(canvas, "SYNC RATE", right - Kido.px(104), Kido.px(141), 17, color, Kido.mono);

		rule(canvas, left, Kido.px(158), right, Kido.px(158), Kido.withAlpha(color, 0.55f), 2f);
		float bracket = Kido.px(18);
		rule(canvas, left, top, left + bracket, top, color, 3f);
		rule(canvas, left, top, left, chartBottom, color, 3f);
		rule(canvas, right - bracket, top, right, top, color, 3f);
		rule(canvas, right, top, right, chartBottom, color, 3f);

		for (int channel = 0; channel < CHANNELS; channel++) {
			float x = left + channel * (channelWidth + channelGap);
			float center = x + channelWidth / 2f;
			text(canvas, "0" + (channel + 1), x, top + Kido.px(28), 22, color, Kido.mono);
			text(canvas, CHANNEL_NAMES[channel], x + Kido.px(42), top + Kido.px(28),
					18, Kido.CREAM, Kido.mono);
			drawChannel(canvas, channel, center, top + Kido.px(52),
					channelWidth, channelHeight, color);
			text(canvas, String.format(Locale.ROOT, "%02d", Math.round(
					averageLevel(channel) * 100f)), x, chartBottom - Kido.px(8),
					19, Kido.withAlpha(color, 0.8f), Kido.mono);
			if (channel < CHANNELS - 1) {
				float dividerX = x + channelWidth + channelGap / 2f;
				rule(canvas, dividerX, top + Kido.px(8), dividerX, chartBottom,
						Kido.withAlpha(color, 0.20f), 1f);
			}
		}

		float pulseHeight = Kido.px(8) + bassEnvelope * Kido.px(30);
		paint.setStyle(Paint.Style.FILL);
		paint.setColor(Kido.withAlpha(color, 0.20f + bassEnvelope * 0.75f));
		canvas.drawRect(left, chartBottom + Kido.px(22), left + (right - left) * bassEnvelope,
				chartBottom + Kido.px(22) + pulseHeight, paint);

		drawMetadata(canvas, width, height, color);
	}

	private float averageLevel(int channel) {
		float total = 0f;
		for (int i = CHANNEL_START[channel]; i < CHANNEL_END[channel]; i++) total += levels[i];
		return total / (CHANNEL_END[channel] - CHANNEL_START[channel]);
	}
}
