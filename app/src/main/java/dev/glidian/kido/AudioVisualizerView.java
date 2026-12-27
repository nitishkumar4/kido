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

/** Soft, audio-reactive ambient glow field for Kido Radio. */
final class AudioVisualizerView extends View {
	private static final int[] LEVELS = {
		5, 8, 12, 9, 15, 19, 14, 11,
		18, 24, 20, 16, 12, 18, 25, 22,
		17, 13, 19, 27, 23, 16, 12, 20,
		28, 24, 18, 13, 21, 29, 25, 18
	};
	private static final int GLOW_COUNT = 8;
	private static final long FRAME_DELAY_MS = 80L;
	private final float[] glowX = new float[GLOW_COUNT];
	private final float[] glowY = new float[GLOW_COUNT];
	private final RadialGradient[] glowShaders = new RadialGradient[GLOW_COUNT];
	private int shaderColor;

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
				if (dynamicColors) {
					spectrumColor = colorForTrack(songTitle);
					shaderColor = 0;
				}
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
		// Fixed, softly scattered glow centres; positions never change during playback.
		Random positions = new Random(0x4B49444FL);
		for (int i = 0; i < GLOW_COUNT; i++) {
			glowX[i] = 0.12f + positions.nextFloat() * 0.76f;
			glowY[i] = 0.28f + positions.nextFloat() * 0.64f;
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

	private void drawCircleField(Canvas canvas) {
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
			for (int band = 0; band < 4; band++) {
				level += Math.max(0, Math.min(30, liveLevels[i * 4 + band]));
			}
			float intensity = level / 120f;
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

		// A slow, low-cost breathing animation runs only during playback.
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
