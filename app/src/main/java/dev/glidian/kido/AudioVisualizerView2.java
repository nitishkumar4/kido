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
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.text.TextUtils;
import android.text.TextPaint;
import android.view.View;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Locale;
import java.util.Random;

/** Ambient audio-reactive glow visualizer with a centered track title. */
final class AudioVisualizerView2 extends View {
	private static final int[] LEVELS = {
		5, 8, 12, 9, 15, 19, 14, 11,
		18, 24, 20, 16, 12, 18, 25, 22,
		17, 13, 19, 27, 23, 16, 12, 20,
		28, 24, 18, 13, 21, 29, 25, 18
	};
	private static final int GLOW_COUNT = 16;
	private static final long FRAME_DELAY_MS = 80L;
	private final float[] glowX = new float[GLOW_COUNT];
	private final float[] glowY = new float[GLOW_COUNT];
	private final RadialGradient[] glowShaders = new RadialGradient[GLOW_COUNT];
	private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
	private final TextPaint titlePaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
	private final int[] liveLevels = LEVELS.clone();
	private String songTitle = "";
	private int spectrumColor = Kido.AMBER;
	private int shaderColor;
	private boolean dynamicColors;
	private boolean paused;
	private boolean playing;
	private boolean receiverRegistered;
	private boolean active;

	private final BroadcastReceiver spectrumReceiver = new BroadcastReceiver() {
		@Override public void onReceive(Context context, Intent intent) {
			String state = value(intent.getStringExtra("state"));
			if (!state.isEmpty()) {
				playing = "PLAYING".equals(state);
				paused = "PAUSED".equals(state);
			}
			int[] incoming = intent.getIntArrayExtra(RadioService.EXTRA_SPECTRUM);
			if (incoming != null && incoming.length == liveLevels.length) {
				System.arraycopy(incoming, 0, liveLevels, 0, liveLevels.length);
			}
			String incomingTitle = value(intent.getStringExtra(RadioService.EXTRA_TRACK_TITLE));
			if (!incomingTitle.equals(songTitle)) {
				songTitle = incomingTitle;
				if (dynamicColors) {
					spectrumColor = colorForTrack(songTitle);
					shaderColor = 0;
				}
			}
			if (active) invalidate();
		}
	};

	AudioVisualizerView2(Context context) {
		super(context);
		setFocusable(true);
		setFocusableInTouchMode(true);
		setBackgroundColor(Kido.VOID);
		dynamicColors = getContext().getSharedPreferences("kido", Context.MODE_PRIVATE)
				.getBoolean("visualizer_dynamic_colors", false);
		titlePaint.setTextAlign(Paint.Align.CENTER);
		Random positions = new Random(0x4B49444FL);
		for (int i = 0; i < GLOW_COUNT; i++) {
			glowX[i] = 0.04f + positions.nextFloat() * 0.92f;
			glowY[i] = 0.06f + positions.nextFloat() * 0.88f;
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
		shaderColor = 0;
		invalidate();
	}

	void setSpectrumActive(boolean active) {
		setRenderingActive(active);
		setSpectrumServiceActive(active);
	}

	void setRenderingActive(boolean active) {
		this.active = active;
		invalidate();
	}

	void setSpectrumServiceActive(boolean active) {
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

	@Override
	protected void onSizeChanged(int width, int height, int oldWidth, int oldHeight) {
		super.onSizeChanged(width, height, oldWidth, oldHeight);
		shaderColor = 0;
	}

	private void prepareGlowShaders(float width, float height, int color) {
		if (shaderColor == color && glowShaders[0] != null) return;
		float radius = Math.min(width, height) * 0.42f;
		for (int i = 0; i < GLOW_COUNT; i++) {
			float cx = glowX[i] * width;
			float cy = glowY[i] * height;
			glowShaders[i] = new RadialGradient(cx, cy, radius,
					new int[] { Kido.withAlpha(color, 0x58), Kido.withAlpha(color, 0) },
					new float[] { 0f, 1f }, Shader.TileMode.CLAMP);
		}
		shaderColor = color;
	}

	private void drawGlowField(Canvas canvas) {
		float width = getWidth();
		float height = getHeight();
		if (width <= 0 || height <= 0) return;

		int color = dynamicColors ? spectrumColor : Kido.AMBER;
		prepareGlowShaders(width, height, color);
		long now = SystemClock.uptimeMillis();
		float opacity = paused ? 0.35f : 1f;
		float radius = Math.min(width, height) * 0.42f;
		paint.setStyle(Paint.Style.FILL);

		for (int i = 0; i < GLOW_COUNT; i++) {
			int level = 0;
			for (int band = 0; band < 2; band++) {
				level += Math.max(0, Math.min(30, liveLevels[i * 2 + band]));
			}
			float intensity = level / 60f;
			float breath = (float) Math.sin(now / 2400.0 + i * 0.83) * 0.035f;
			float scale = 0.76f + intensity * 0.20f + breath;
			float cx = glowX[i] * width;
			float cy = glowY[i] * height;

			paint.setShader(glowShaders[i]);
			paint.setAlpha((int) ((55f + intensity * 85f) * opacity));
			canvas.save();
			canvas.scale(scale, scale, cx, cy);
			canvas.drawCircle(cx, cy, radius, paint);
			canvas.restore();
		}
		paint.setShader(null);
		if (playing && !paused) postInvalidateDelayed(FRAME_DELAY_MS);
	}

	private void drawTrackTitle(Canvas canvas) {
		String title = songTitle.isEmpty() ? "AWAITING TRACK METADATA"
				: songTitle.toUpperCase(Locale.ROOT);
		titlePaint.setStyle(Paint.Style.FILL);
		titlePaint.setTypeface(Kido.condBold);
		titlePaint.setTextAlign(Paint.Align.LEFT);
		titlePaint.setTextSize(Kido.px(112));
		titlePaint.setColor(Kido.withAlpha(Kido.CREAM, 0.30f));
		float width = getWidth();
		float textWidth = titlePaint.measureText(title);
		Paint.FontMetrics metrics = titlePaint.getFontMetrics();
		float baseline = getHeight() / 2f - (metrics.ascent + metrics.descent) / 2f;

		if (textWidth <= width * 0.92f) {
			canvas.drawText(title, (width - textWidth) / 2f, baseline, titlePaint);
			return;
		}

		// Long titles drift slowly across the full-width layer, looping without a visible jump.
		float gap = Kido.px(180);
		float cycle = textWidth + gap;
		float speed = Kido.px(28);
		float offset = (SystemClock.uptimeMillis() / 1000f * speed) % cycle;
		canvas.save();
		canvas.clipRect(0, 0, width, getHeight());
		float x = width - offset;
		canvas.drawText(title, x, baseline, titlePaint);
		canvas.drawText(title, x + cycle, baseline, titlePaint);
		canvas.restore();
	}

	@Override
	protected void onDraw(Canvas canvas) {
		super.onDraw(canvas);
		if (!active) return;
		drawGlowField(canvas);
		drawTrackTitle(canvas);
	}
}
