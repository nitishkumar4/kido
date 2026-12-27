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

/** Audio-reactive mechanical iris driven by Kido Radio's 32 frequency bands. */
final class AudioVisualizerView extends View {
	private static final int[] LEVELS = {
		5, 8, 12, 9, 15, 19, 14, 11,
		18, 24, 20, 16, 12, 18, 25, 22,
		17, 13, 19, 27, 23, 16, 12, 20,
		28, 24, 18, 13, 21, 29, 25, 18
	};
	private static final int RIPPLE_COUNT = 14;
	private static final long RIPPLE_DURATION_MS = 1900L;
	private static final long FRAME_DELAY_MS = 33L;

	private static final class Ripple {
		float x;
		float y;
		float maxRadius;
		float strength;
		long startedAt;
		boolean active;
	}

	private final Ripple[] ripples = new Ripple[RIPPLE_COUNT];
	private float spawnCredit;
	private int randomState = 0x4B1D0;
	private long lastRippleFrame;

	private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
	private final TextPaint metadataPaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
	private final int[] liveLevels = LEVELS.clone();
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
				if (!paused) updateRipples();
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
		for (int i = 0; i < ripples.length; i++) ripples[i] = new Ripple();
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

	private float audioEnergy() {
		int total = 0;
		for (int level : liveLevels) total += Math.max(0, Math.min(30, level));
		return total / (float) (liveLevels.length * 30);
	}

	private int nextRandom() {
		int value = randomState;
		value ^= value << 13;
		value ^= value >>> 17;
		value ^= value << 5;
		randomState = value;
		return value & 0x7fffffff;
	}

	private void updateRipples() {
		float energy = audioEnergy();
		// One opportunity per audio update; stronger signal builds spawn credit faster.
		spawnCredit += energy * 0.62f;
		if (spawnCredit >= 1f) {
			spawnCredit -= 1f;
			spawnRipple(energy);
		}
	}

	private void spawnRipple(float energy) {
		Ripple target = null;
		long oldest = Long.MAX_VALUE;
		for (Ripple ripple : ripples) {
			if (!ripple.active) {
				target = ripple;
				break;
			}
			if (ripple.startedAt < oldest) {
				oldest = ripple.startedAt;
				target = ripple;
			}
		}
		if (target == null) return;

		// Keep the metadata corner clear while spreading drops across the display.
		float x = 0.14f + (nextRandom() % 7201) / 10000f;
		float y = 0.27f + (nextRandom() % 5701) / 10000f;
		target.x = x;
		target.y = y;
		target.maxRadius = Kido.px(90 + (nextRandom() % 120)) * (0.75f + energy * 0.5f);
		target.strength = 0.35f + energy * 0.65f;
		target.startedAt = SystemClock.uptimeMillis();
		target.active = true;
	}

	private void drawRipples(Canvas canvas) {
		long now = SystemClock.uptimeMillis();
		float width = getWidth();
		float height = getHeight();
		if (width <= 0 || height <= 0) return;

		int color = dynamicColors ? spectrumColor : Kido.AMBER;
		boolean hasActiveRipples = false;
		paint.setStyle(Paint.Style.STROKE);
		paint.setStrokeCap(Paint.Cap.ROUND);

		for (Ripple ripple : ripples) {
			if (!ripple.active) continue;
			float progress = (now - ripple.startedAt) / (float) RIPPLE_DURATION_MS;
			if (progress >= 1f) {
				ripple.active = false;
				continue;
			}
			hasActiveRipples = true;
			float fade = 1f - progress;
			float cx = ripple.x * width;
			float cy = ripple.y * height;
			float radius = ripple.maxRadius * progress;

			// A pair of fine expanding wavefronts gives each drop a soft, watery read.
			paint.setStrokeWidth(Kido.px(1.6f));
			paint.setColor(Kido.withAlpha(color, 0.58f * fade * ripple.strength));
			canvas.drawCircle(cx, cy, radius, paint);

			float secondProgress = Math.max(0f, progress - 0.24f);
			if (secondProgress > 0f) {
				paint.setStrokeWidth(Kido.px(1.1f));
				paint.setColor(Kido.withAlpha(color, 0.30f * fade * ripple.strength));
				canvas.drawCircle(cx, cy, ripple.maxRadius * secondProgress, paint);
			}

			if (!paused && progress < 0.18f) {
				paint.setStyle(Paint.Style.FILL);
				paint.setColor(Kido.withAlpha(Kido.CREAM,
						0.34f * (1f - progress / 0.18f) * ripple.strength));
				canvas.drawCircle(cx, cy, Kido.px(2.2f), paint);
				paint.setStyle(Paint.Style.STROKE);
			}
		}

		if (hasActiveRipples) {
			long elapsed = now - lastRippleFrame;
			if (elapsed >= FRAME_DELAY_MS) {
				lastRippleFrame = now;
				postInvalidateDelayed(FRAME_DELAY_MS);
			}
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
		drawRipples(canvas);
		drawMetadata(canvas);
	}
}
