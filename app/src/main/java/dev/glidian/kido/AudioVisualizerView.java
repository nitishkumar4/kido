package dev.glidian.kido;

import android.content.Context;
import android.content.BroadcastReceiver;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Build;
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
	// Normalized, static circuit traces. Kept deliberately sparse and dim so the
	// background adds atmosphere without competing with metadata or the spectrum.
	private static final float[] BACKGROUND_LINES = {
		// Upper-left frame
		0.035f, 0.08f, 0.18f, 0.08f, 0.18f, 0.08f, 0.21f, 0.11f,
		0.035f, 0.08f, 0.035f, 0.25f, 0.035f, 0.25f, 0.065f, 0.28f,
		0.065f, 0.28f, 0.14f, 0.28f,
		// Upper-right frame
		0.965f, 0.08f, 0.82f, 0.08f, 0.82f, 0.08f, 0.79f, 0.11f,
		0.965f, 0.08f, 0.965f, 0.25f, 0.965f, 0.25f, 0.935f, 0.28f,
		0.935f, 0.28f, 0.86f, 0.28f,
		// Side traces
		0.035f, 0.40f, 0.035f, 0.58f, 0.035f, 0.58f, 0.075f, 0.62f,
		0.075f, 0.62f, 0.13f, 0.62f,
		0.965f, 0.40f, 0.965f, 0.58f, 0.965f, 0.58f, 0.925f, 0.62f,
		0.925f, 0.62f, 0.87f, 0.62f,
		// Lower corner traces, kept above the spectrum bars
		0.035f, 0.76f, 0.035f, 0.88f, 0.035f, 0.88f, 0.075f, 0.92f,
		0.075f, 0.92f, 0.20f, 0.92f,
		0.965f, 0.76f, 0.965f, 0.88f, 0.965f, 0.88f, 0.925f, 0.92f,
		0.925f, 0.92f, 0.80f, 0.92f,
		// Fine HUD rules
		0.28f, 0.08f, 0.43f, 0.08f, 0.57f, 0.08f, 0.72f, 0.08f,
		0.28f, 0.94f, 0.43f, 0.94f, 0.57f, 0.94f, 0.72f, 0.94f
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
	private final BroadcastReceiver spectrumReceiver = new BroadcastReceiver() {
		@Override public void onReceive(Context context, Intent intent) {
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

	private void drawBackground(Canvas canvas) {
		float width = getWidth();
		float height = getHeight();
		paint.setStyle(Paint.Style.STROKE);
		paint.setStrokeWidth(Kido.px(1));
		paint.setColor(0x2535E879);
		for (int i = 0; i < BACKGROUND_LINES.length; i += 4) {
			canvas.drawLine(BACKGROUND_LINES[i] * width, BACKGROUND_LINES[i + 1] * height,
					BACKGROUND_LINES[i + 2] * width, BACKGROUND_LINES[i + 3] * height, paint);
		}
	}

	private void drawMetadata(Canvas canvas) {
		float center = getWidth() / 2f;
		float maxWidth = getWidth() - Kido.px(160);

		metadataPaint.setTypeface(Kido.mono);
		metadataPaint.setTextSize(Kido.px(22));
		metadataPaint.setColor(Kido.DIM);
		drawMetadataLine(canvas, stationName.isEmpty() ? "NO RADIO SOURCE" : stationName.toUpperCase(),
				center, Kido.px(230), maxWidth);

		metadataPaint.setTypeface(Kido.condBold);
		metadataPaint.setTextSize(Kido.px(54));
		metadataPaint.setColor(Kido.CREAM);
		drawMetadataLine(canvas, songTitle.isEmpty() ? "AWAITING TRACK METADATA" : songTitle.toUpperCase(java.util.Locale.ROOT),
				center, Kido.px(330), maxWidth);

		metadataPaint.setTypeface(Kido.mono);
		metadataPaint.setTextSize(Kido.px(28));
		metadataPaint.setColor(Kido.GREEN);
		drawMetadataLine(canvas, artistName.isEmpty() ? "ARTIST UNAVAILABLE" : artistName.toUpperCase(java.util.Locale.ROOT),
				center, Kido.px(390), maxWidth);
	}

	private void drawMetadataLine(Canvas canvas, String value, float x, float baseline, float maxWidth) {
		String display = TextUtils.ellipsize(value, metadataPaint, maxWidth,
				TextUtils.TruncateAt.END).toString();
		canvas.drawText(display, x, baseline, metadataPaint);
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
		drawBackground(canvas);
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
