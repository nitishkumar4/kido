package dev.glidian.kido;

import android.content.Context;
import android.content.BroadcastReceiver;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Build;
import android.os.SystemClock;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.text.TextPaint;
import android.text.TextUtils;
import android.view.View;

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
	private final float[] borderPointX = new float[32];
	private final float[] borderPointY = new float[32];
	private final android.graphics.Path fluidBorder = new android.graphics.Path();
	private final Paint.FontMetrics titleMetrics = new Paint.FontMetrics();
	private final int[] liveLevels = LEVELS.clone();
	private String songTitle = "";
	private int spectrumColor = Kido.AMBER;
	private int shaderColor;
	private int complementaryShaderColor;
	private int cachedGlowColor;
	private int cachedComplementaryColor;
	private int cachedBorderColor;
	private String cachedDisplayTitle = "";
	private float cachedTitleWidth;
	private float cachedTitleHeight;
	private float cachedTitleBaselineOffset;
	private boolean titleLayoutDirty = true;
	private boolean dynamicColors;
	private boolean paused;
	private boolean playing;
	private boolean receiverRegistered;
	private boolean active;
	private boolean transitioning;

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
				cachedBorderColor = Kido.visualizerColorForTrack(songTitle);
				titleLayoutDirty = true;
				if (dynamicColors) {
					spectrumColor = cachedBorderColor;
					shaderColor = 0;
					cachedGlowColor = 0;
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
		cachedBorderColor = Kido.visualizerColorForTrack(songTitle);
		titlePaint.setTextAlign(Paint.Align.CENTER);
		titlePaint.setStyle(Paint.Style.FILL);
		titlePaint.setTypeface(Kido.condBold);
		titlePaint.setTextAlign(Paint.Align.CENTER);
		titlePaint.setTextSize(Kido.px(76));
		titlePaint.setColor(Kido.withAlpha(Kido.CREAM, 0.30f));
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
		spectrumColor = enabled ? Kido.visualizerColorForTrack(songTitle) : Kido.AMBER;
		cachedBorderColor = Kido.visualizerColorForTrack(songTitle);
		cachedGlowColor = 0;
		shaderColor = 0;
		invalidate();
	}

	void setSpectrumActive(boolean active) {
		setRenderingActive(active);
		setSpectrumServiceActive(active);
	}

	void setRenderingActive(boolean active) {
		this.active = active;
		setKeepScreenOn(active);
		invalidate();
	}

	void setTransitioning(boolean transitioning) {
		if (this.transitioning == transitioning) return;
		this.transitioning = transitioning;
		invalidate();
	}

	void setSpectrumServiceActive(boolean active) {
		getContext().startService(new Intent(getContext(), RadioService.class)
				.setAction(RadioService.ACTION_VISUALIZER_ACTIVE).putExtra("active", active));
	}

	private static String value(String text) {
		return text == null ? "" : text.trim();
	}

		@Override
	protected void onSizeChanged(int width, int height, int oldWidth, int oldHeight) {
		super.onSizeChanged(width, height, oldWidth, oldHeight);
		shaderColor = 0;
		titleLayoutDirty = true;
		if (width > 0 && height > 0) {
			int color = dynamicColors ? spectrumColor : Kido.AMBER;
			if (cachedGlowColor != color) {
				cachedGlowColor = color;
				cachedComplementaryColor = complementaryColor(color);
			}
			prepareGlowShaders(width, height, color, cachedComplementaryColor);
		}
	}

	private static int complementaryColor(int color) {
		float[] hsv = new float[3];
		android.graphics.Color.colorToHSV(color, hsv);
		hsv[0] = (hsv[0] + 180f) % 360f;
		return android.graphics.Color.HSVToColor(android.graphics.Color.alpha(color), hsv);
	}

	private void prepareGlowShaders(float width, float height, int color,
			int complementaryColor) {
		if (shaderColor == color && complementaryShaderColor == complementaryColor
				&& glowShaders[0] != null) return;
		float radius = Math.min(width, height) * 0.42f;
		for (int i = 0; i < GLOW_COUNT; i++) {
			float cx = glowX[i] * width;
			float cy = glowY[i] * height;
			int glowColor = (i & 1) == 0 ? color : complementaryColor;
			glowShaders[i] = new RadialGradient(cx, cy, radius,
					new int[] { Kido.withAlpha(glowColor, 0x58), Kido.withAlpha(glowColor, 0) },
					new float[] { 0f, 1f }, Shader.TileMode.CLAMP);
		}
		shaderColor = color;
		complementaryShaderColor = complementaryColor;
	}

	private void drawGlowField(Canvas canvas) {
		float width = getWidth();
		float height = getHeight();
		if (width <= 0 || height <= 0) return;

		int color = dynamicColors ? spectrumColor : Kido.AMBER;
		if (cachedGlowColor != color) {
			cachedGlowColor = color;
			cachedComplementaryColor = complementaryColor(color);
		}
		int complementary = cachedComplementaryColor;
		prepareGlowShaders(width, height, color, complementary);
		long now = SystemClock.uptimeMillis();
		float opacity = paused ? 0.35f : 1f;
		float radius = Math.min(width, height) * 0.48f;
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
		if (playing && !paused && !transitioning) postInvalidateDelayed(FRAME_DELAY_MS);
	}

	private void updateTitleLayout() {
		if (!titleLayoutDirty) return;
		String title = songTitle.isEmpty() ? "AWAITING TRACK METADATA"
				: songTitle.toUpperCase(Locale.ROOT);
		cachedDisplayTitle = TextUtils.ellipsize(title, titlePaint,
				getWidth() * 0.72f, TextUtils.TruncateAt.END).toString();
		titlePaint.getFontMetrics(titleMetrics);
		cachedTitleWidth = titlePaint.measureText(cachedDisplayTitle);
		cachedTitleHeight = titleMetrics.descent - titleMetrics.ascent;
		cachedTitleBaselineOffset = -(titleMetrics.ascent + titleMetrics.descent) * 0.5f;
		titleLayoutDirty = false;
	}

	private void drawTrackTitle(Canvas canvas) {
		updateTitleLayout();
		float centerX = getWidth() * 0.5f;
		float centerY = getHeight() * 0.5f;
		float horizontalPadding = Kido.px(38);
		float verticalPadding = Kido.px(24);
		float left = centerX - (cachedTitleWidth + horizontalPadding * 2f) * 0.5f;
		float top = centerY - (cachedTitleHeight + verticalPadding * 2f) * 0.5f;
		float right = centerX + (cachedTitleWidth + horizontalPadding * 2f) * 0.5f;
		float bottom = centerY + (cachedTitleHeight + verticalPadding * 2f) * 0.5f;

		paint.setShader(null);
		paint.setStyle(Paint.Style.STROKE);
		paint.setStrokeWidth(Kido.px(1.5f));
		paint.setStrokeJoin(Paint.Join.ROUND);
		paint.setStrokeCap(Paint.Cap.ROUND);
		paint.setColor(cachedBorderColor);

		fluidBorder.reset();
		float borderWidth = right - left;
		float borderHeight = bottom - top;
		long borderTime = SystemClock.uptimeMillis();
		for (int i = 0; i < 32; i++) {
			int edge = i / 8;
			float t = (i % 8) * 0.125f;
			float x;
			float y;
			float normalX = 0f;
			float normalY = 0f;
			if (edge == 0) {
				x = left + borderWidth * t;
				y = top;
				normalY = -1f;
			} else if (edge == 1) {
				x = right;
				y = top + borderHeight * t;
				normalX = 1f;
			} else if (edge == 2) {
				x = right - borderWidth * t;
				y = bottom;
				normalY = 1f;
			} else {
				x = left;
				y = bottom - borderHeight * t;
				normalX = -1f;
			}
			float energy = Math.max(0, Math.min(30, liveLevels[i])) / 30f;
			float ripple = (float) Math.sin(borderTime / 620.0 + i * 0.71) * 0.10f;
			float displacement = Kido.px(2f + energy * 13f + ripple * 3f);
			borderPointX[i] = x + normalX * displacement;
			borderPointY[i] = y + normalY * displacement;
		}
		float startX = (borderPointX[31] + borderPointX[0]) * 0.5f;
		float startY = (borderPointY[31] + borderPointY[0]) * 0.5f;
		fluidBorder.moveTo(startX, startY);
		for (int i = 0; i < 32; i++) {
			int next = (i + 1) % 32;
			float midX = (borderPointX[i] + borderPointX[next]) * 0.5f;
			float midY = (borderPointY[i] + borderPointY[next]) * 0.5f;
			fluidBorder.quadTo(borderPointX[i], borderPointY[i], midX, midY);
		}
		fluidBorder.close();
		canvas.drawPath(fluidBorder, paint);
		paint.setStyle(Paint.Style.FILL);

		canvas.drawText(cachedDisplayTitle, centerX, centerY + cachedTitleBaselineOffset, titlePaint);
	}

	@Override
	protected void onDraw(Canvas canvas) {
		super.onDraw(canvas);
		if (!active) return;
		drawGlowField(canvas);
		drawTrackTitle(canvas);
	}
}
