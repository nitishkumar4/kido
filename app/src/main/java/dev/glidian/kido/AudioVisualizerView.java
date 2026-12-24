package dev.glidian.kido;

import android.content.Context;
import android.content.BroadcastReceiver;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Build;
import android.os.SystemClock;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.text.TextUtils;
import android.text.TextPaint;
import android.view.View;

/** Full-screen mirrored 64-bar spectrum driven by 32 Kido Radio frequency bands. */
final class AudioVisualizerView extends View {
	private static final int[] LEVELS = {
		5, 8, 12, 9, 15, 19, 14, 11,
		18, 24, 20, 16, 12, 18, 25, 22,
		17, 13, 19, 27, 23, 16, 12, 20,
		28, 24, 18, 13, 21, 29, 25, 18
	};
	private static final int[] COLORS = {
		0xFF35E879, 0xFFB6F05A, 0xFFFFB347, 0xFFFF5B4D
	};

	private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
	private final TextPaint metadataPaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
	private final int[] liveLevels = LEVELS.clone();
	private String songTitle = "";
	private String artistName = "";
	private String stationName = "";
	private boolean receiverRegistered;
	private String lastPlaybackState = "";
	private long backgroundPulseStart;
	private int backgroundPulseType;
	private static final long BACKGROUND_PULSE_DURATION_MS = 500L;
	private final BroadcastReceiver spectrumReceiver = new BroadcastReceiver() {
		@Override public void onReceive(Context context, Intent intent) {
			String incomingState = value(intent.getStringExtra("state"));
			if (!incomingState.isEmpty() && !lastPlaybackState.isEmpty()
					&& !incomingState.equals(lastPlaybackState)) {
				if ("PAUSED".equals(incomingState) && "PLAYING".equals(lastPlaybackState)) startBackgroundPulse(2);
				else if ("PLAYING".equals(incomingState) && "PAUSED".equals(lastPlaybackState)) startBackgroundPulse(3);
			}
			if (!incomingState.isEmpty()) lastPlaybackState = incomingState;
			int[] incoming = intent.getIntArrayExtra(RadioService.EXTRA_SPECTRUM);
			if (incoming != null && incoming.length == liveLevels.length) {
				System.arraycopy(incoming, 0, liveLevels, 0, liveLevels.length);
			}
			songTitle = value(intent.getStringExtra(RadioService.EXTRA_TRACK_TITLE));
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

	void setSpectrumActive(boolean active) {
		getContext().startService(new Intent(getContext(), RadioService.class)
				.setAction(RadioService.ACTION_VISUALIZER_ACTIVE).putExtra("active", active));
	}

	private static String value(String text) {
		return text == null ? "" : text.trim();
	}

	private void startBackgroundPulse(int type) {
		backgroundPulseType = type;
		backgroundPulseStart = SystemClock.uptimeMillis();
		postInvalidateOnAnimation();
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

		// Theme-colored plus marks at the intersections of each 2x2 cell group.
		paint.setStyle(Paint.Style.STROKE);
		paint.setStrokeWidth(Kido.px(1.5f));
		paint.setStrokeCap(Paint.Cap.SQUARE);
		float arm = Kido.px(5);
		float envelope = (float) Math.sin(progress * Math.PI);
		float pauseDim = pulseType == 2 ? 1f - envelope * 0.45f : 1f;
		for (float x = 0; x <= width; x += majorSpacing) {
			for (float y = 0; y <= height; y += majorSpacing) {
				float pulse = 0f;
				if (pulseType == 3) {
					pulse = envelope * 0.65f;
				}
				float alpha = Math.min(1f, (0.72f + pulse * 0.9f) * pauseDim);
				paint.setColor(Kido.withAlpha(Kido.AMBER, alpha));
				canvas.drawLine(x - arm, y, x + arm, y, paint);
				canvas.drawLine(x, y - arm, x, y + arm, paint);
			}
		}
	}

	private void drawMetadata(Canvas canvas) {
		float left = Kido.px(80);
		float right = getWidth() - Kido.px(80);
		float top = Kido.px(76);

		// Compact transmission header: label and source share one quiet top row.
		metadataPaint.setStyle(Paint.Style.FILL);
		metadataPaint.setTextAlign(Paint.Align.LEFT);
		metadataPaint.setTypeface(Kido.mono);
		metadataPaint.setTextSize(Kido.px(17));
		metadataPaint.setColor(Kido.GREEN);
		canvas.drawText("NOW PLAYING", left + Kido.px(18), top + Kido.px(14), metadataPaint);

		paint.setStyle(Paint.Style.FILL);
		paint.setColor(Kido.GREEN);
		canvas.drawRect(left, top + Kido.px(1), left + Kido.px(4), top + Kido.px(18), paint);

		String station = stationName.isEmpty() ? "NO RADIO SOURCE"
				: stationName.toUpperCase(java.util.Locale.ROOT);
		metadataPaint.setTextAlign(Paint.Align.RIGHT);
		metadataPaint.setTextSize(Kido.px(17));
		metadataPaint.setColor(Kido.DIM);
		String stationDisplay = TextUtils.ellipsize(station, metadataPaint,
				Kido.px(420), TextUtils.TruncateAt.START).toString();
		canvas.drawText(stationDisplay, right, top + Kido.px(14), metadataPaint);

		// Track title is the visual anchor; artist sits directly beneath it.
		metadataPaint.setTextAlign(Paint.Align.LEFT);
		metadataPaint.setTypeface(Kido.condBold);
		metadataPaint.setTextSize(Kido.px(40));
		metadataPaint.setColor(Kido.CREAM);
		String title = songTitle.isEmpty() ? "AWAITING TRACK METADATA"
				: songTitle.toUpperCase(java.util.Locale.ROOT);
		String titleDisplay = TextUtils.ellipsize(title, metadataPaint,
				right - left, TextUtils.TruncateAt.END).toString();
		canvas.drawText(titleDisplay, left, top + Kido.px(68), metadataPaint);

		metadataPaint.setTypeface(Kido.mono);
		metadataPaint.setTextSize(Kido.px(21));
		metadataPaint.setColor(Kido.DIM);
		String artist = artistName.isEmpty() ? "ARTIST UNAVAILABLE"
				: artistName.toUpperCase(java.util.Locale.ROOT);
		String artistDisplay = TextUtils.ellipsize(artist, metadataPaint,
				right - left, TextUtils.TruncateAt.END).toString();
		canvas.drawText(artistDisplay, left, top + Kido.px(104), metadataPaint);

		paint.setStyle(Paint.Style.STROKE);
		paint.setStrokeWidth(Kido.px(1));
		paint.setColor(0x3335E879);
		canvas.drawLine(left, top + Kido.px(124), right, top + Kido.px(124), paint);
		paint.setStyle(Paint.Style.FILL);
	}
	private void drawBar(Canvas canvas, float x, int level, float baseline,
			float barWidth, float segmentHeight) {
		float segmentStep = Kido.px(10);
		float gap = Kido.px(3);
		for (int i = 0; i < level; i++) {
			int colorIndex = Math.min(COLORS.length - 1, i * COLORS.length / 30);
			float top = baseline - (i + 1) * segmentStep + gap;
			paint.setColor(COLORS[colorIndex]);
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
		drawBackground(canvas, pulseProgress, pulsing ? backgroundPulseType : 0);
		if (pulsing) postInvalidateOnAnimation();
		else backgroundPulseType = 0;
		paint.setStyle(Paint.Style.FILL);
		drawMetadata(canvas);

		final int count = LEVELS.length;
		final float center = getWidth() / 2f;
		final float pitch = getWidth() / (count * 2f);
		final float barWidth = pitch * 0.58f;
		final float baseline = getHeight() - Kido.px(20);
		final float segmentHeight = Kido.px(7);
		final float centerGap = Kido.px(5);
		for (int i = 0; i < count; i++) {
			int level = liveLevels[i];
			float innerOffset = i == 0 ? centerGap / 2f : 0f;
			drawBar(canvas, center - (i * pitch) - barWidth - innerOffset, level, baseline, barWidth, segmentHeight);
			drawBar(canvas, center + (i * pitch) + innerOffset, level, baseline, barWidth, segmentHeight);
		}

	}
}
