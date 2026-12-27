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

/** Audio-reactive field of 64 concentric-circle emitters driven by Kido Radio's spectrum. */
final class AudioVisualizerView extends View {
	private static final int[] LEVELS = {
		5, 8, 12, 9, 15, 19, 14, 11,
		18, 24, 20, 16, 12, 18, 25, 22,
		17, 13, 19, 27, 23, 16, 12, 20,
		28, 24, 18, 13, 21, 29, 25, 18
	};
	private static final int CIRCLE_COUNT = 64;
	private static final int GRID_SIZE = 8;
	private static final long FRAME_DELAY_MS = 40L;
	private static final long RIPPLE_CYCLE_MS = 1800L;
	private final float[] circleX = new float[CIRCLE_COUNT];
	private final float[] circleY = new float[CIRCLE_COUNT];

	private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
	private final TextPaint metadataPaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
	private final int[] liveLevels = LEVELS.clone();
	private String songTitle = "";
	private int spectrumColor = Kido.AMBER;
	private boolean dynamicColors;
	private boolean paused;
	private boolean playing;
	private String artistName = "";
	private String stationName = "";
	private boolean receiverRegistered;

	private final BroadcastReceiver spectrumReceiver = new BroadcastReceiver() {
		@Override public void onReceive(Context context, Intent intent) {
			String state = value(intent.getStringExtra("state"));
			if (!state.isEmpty()) {
				paused = "PAUSED".equals(state);
				playing = "PLAYING".equals(state);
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
		// Fixed staggered 8x8 field: 64 independent audio-reactive circle emitters.
		for (int i = 0; i < CIRCLE_COUNT; i++) {
			int column = i % GRID_SIZE;
			int row = i / GRID_SIZE;
			circleX[i] = (column + 0.5f + ((row & 1) == 0 ? -0.10f : 0.10f)) / GRID_SIZE;
			circleY[i] = 0.30f + row * 0.085f;
		}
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

	private void drawCircleField(Canvas canvas) {
		float width = getWidth();
		float height = getHeight();
		if (width <= 0 || height <= 0) return;

		int color = dynamicColors ? spectrumColor : Kido.AMBER;
		float opacity = paused ? 0.30f : 1f;
		long now = SystemClock.uptimeMillis();
		float cycle = (now % RIPPLE_CYCLE_MS) / (float) RIPPLE_CYCLE_MS;
		paint.setStyle(Paint.Style.STROKE);
		paint.setStrokeCap(Paint.Cap.ROUND);
		paint.setStrokeWidth(Kido.px(1.25f));

		for (int i = 0; i < CIRCLE_COUNT; i++) {
			// The decoder supplies 32 bands; each band drives two of the 64 circles.
			int level = Math.max(0, Math.min(30, liveLevels[i / 2]));
			if (level == 0) continue;

			// Spectrum height controls how many expanding wavefronts each point emits.
			int ringCount = 1 + (level * 7 / 30);
			float cx = circleX[i] * width;
			float cy = circleY[i] * height;
			float emitterSpacing = Math.min(width / GRID_SIZE, height * 0.085f);
			float maxRadius = emitterSpacing * (0.65f + level / 30f * 0.85f);
			float alpha = (0.20f + level / 30f * 0.58f) * opacity;
			float pointPhase = (cycle + (i * 0.618034f)) % 1f;

			for (int ring = 0; ring < ringCount; ring++) {
				// Each ring starts at the center, travels outward, then repeats.
				float progress = (pointPhase + ring / (float) ringCount) % 1f;
				float radius = Kido.px(1.5f) + progress * maxRadius;
				float fade = 1f - progress * 0.72f;
				paint.setColor(Kido.withAlpha(color, alpha * fade));
				canvas.drawCircle(cx, cy, radius, paint);
			}
		}

		// Animate only while radio playback is active; no permanent idle redraw loop.
		if (playing && !paused) postInvalidateDelayed(FRAME_DELAY_MS);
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
		drawCircleField(canvas);
		drawMetadata(canvas);
	}
}
