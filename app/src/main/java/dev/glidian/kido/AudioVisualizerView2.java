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
import android.text.Layout;
import android.text.StaticLayout;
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
	private final Paint titleBoxPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
	private final TextPaint titlePaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
	private final TextPaint artistPaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
	private final TextPaint stationPaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
	private final int[] liveLevels = LEVELS.clone();
	private String songTitle = "";
	private String artistName = "";
	private String stationName = "";
	private int spectrumColor = Kido.AMBER;
	private int shaderColor;
	private int complementaryShaderColor;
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
					spectrumColor = Kido.visualizerColorForTrack(songTitle);
					shaderColor = 0;
				}
			}
			artistName = value(intent.getStringExtra(RadioService.EXTRA_ARTIST));
			stationName = value(intent.getStringExtra(RadioService.EXTRA_NAME));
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
		artistPaint.setTextAlign(Paint.Align.CENTER);
		stationPaint.setTextAlign(Paint.Align.CENTER);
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

		@Override
	protected void onSizeChanged(int width, int height, int oldWidth, int oldHeight) {
		super.onSizeChanged(width, height, oldWidth, oldHeight);
		shaderColor = 0;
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
		int complementary = complementaryColor(color);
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
		if (playing && !paused) postInvalidateDelayed(FRAME_DELAY_MS);
	}

	private void drawBroadcastHud(Canvas canvas) {
		float width = getWidth();
		float height = getHeight();
		float margin = Kido.px(72);
		float top = Kido.px(62);
		float bottom = height - Kido.px(62);
		int accent = dynamicColors ? spectrumColor : Kido.AMBER;

		paint.setShader(null);
		paint.setStyle(Paint.Style.STROKE);
		paint.setStrokeWidth(Kido.px(1));
		paint.setColor(Kido.withAlpha(accent, 0.32f));
		canvas.drawLine(margin, top + Kido.px(26), width - margin, top + Kido.px(26), paint);
		canvas.drawLine(margin, bottom - Kido.px(26), width - margin, bottom - Kido.px(26), paint);

		float corner = Kido.px(24);
		float inset = Kido.px(10);
		float[][] points = {
			{margin, top, 1, 1}, {width - margin, top, -1, 1},
			{margin, bottom, 1, -1}, {width - margin, bottom, -1, -1}
		};
		for (float[] point : points) {
			float x = point[0], y = point[1], dx = point[2], dy = point[3];
			canvas.drawLine(x, y, x + dx * corner, y, paint);
			canvas.drawLine(x, y, x, y + dy * corner, paint);
		}
		paint.setStyle(Paint.Style.FILL);
		paint.setTypeface(Kido.mono);
		paint.setTextAlign(Paint.Align.LEFT);
		paint.setTextSize(Kido.px(17));
		paint.setColor(Kido.withAlpha(Kido.CREAM, 0.68f));
		canvas.drawText("K I D O   /   F R E Q U E N C Y   M O D U L A T O R",
				margin + inset, top, paint);
		paint.setTextAlign(Paint.Align.RIGHT);
		paint.setColor(Kido.withAlpha(accent, 0.86f));
		canvas.drawText(playing && !paused ? "●  TRANSMISSION LIVE" : "○  STANDBY",
				width - margin - inset, top, paint);

		int total = 0;
		for (int level : liveLevels) total += Math.max(0, Math.min(30, level));
		int signal = Math.min(100, Math.round(total * 100f / (liveLevels.length * 30f)));
		paint.setTextAlign(Paint.Align.LEFT);
		paint.setColor(Kido.withAlpha(Kido.CREAM, 0.52f));
		canvas.drawText("AMBIENT FIELD  /  " + String.format(Locale.ROOT, "%02d", signal) + "%",
				margin + inset, bottom, paint);
		paint.setTextAlign(Paint.Align.RIGHT);
		canvas.drawText("AV 02     •     KIDO SYSTEMS", width - margin - inset, bottom, paint);
		paint.setTextAlign(Paint.Align.LEFT);
		paint.setStyle(Paint.Style.FILL);
	}

	private void drawTrackTitle(Canvas canvas) {
		float centerX = getWidth() * 0.5f;
		float centerY = getHeight() * 0.5f;
		float contentWidth = getWidth() * 0.76f;

		String title = songTitle.isEmpty() ? "AWAITING TRACK METADATA"
				: songTitle.toUpperCase(Locale.ROOT);
		titlePaint.setStyle(Paint.Style.FILL);
		titlePaint.setTypeface(Kido.condBold);
		titlePaint.setTextAlign(Paint.Align.CENTER);
		titlePaint.setTextSize(Kido.px(76));
		titlePaint.setColor(Kido.withAlpha(
				dynamicColors ? spectrumColor : Kido.CREAM, 0.25f));
		String displayTitle = TextUtils.ellipsize(title, titlePaint,
				contentWidth, TextUtils.TruncateAt.END).toString();

		artistPaint.setStyle(Paint.Style.FILL);
		artistPaint.setTypeface(Kido.mono);
		artistPaint.setTextAlign(Paint.Align.CENTER);
		artistPaint.setTextSize(Kido.px(25));
		artistPaint.setColor(Kido.withAlpha(Kido.CREAM, 0.58f));
		String artist = artistName.isEmpty() ? "" : artistName.toUpperCase(Locale.ROOT);
		String displayArtist = TextUtils.ellipsize(artist, artistPaint,
				contentWidth, TextUtils.TruncateAt.END).toString();

		stationPaint.setStyle(Paint.Style.FILL);
		stationPaint.setTypeface(Kido.mono);
		stationPaint.setTextAlign(Paint.Align.CENTER);
		stationPaint.setTextSize(Kido.px(18));
		stationPaint.setColor(Kido.withAlpha(Kido.AMBER, 0.72f));
		String station = stationName.isEmpty() ? "KIDO RADIO"
				: stationName.toUpperCase(Locale.ROOT);
		String displayStation = TextUtils.ellipsize(station, stationPaint,
				contentWidth, TextUtils.TruncateAt.END).toString();

		Paint.FontMetrics titleMetrics = titlePaint.getFontMetrics();
		Paint.FontMetrics artistMetrics = artistPaint.getFontMetrics();
		Paint.FontMetrics stationMetrics = stationPaint.getFontMetrics();
		float titleHeight = titleMetrics.descent - titleMetrics.ascent;
		float artistHeight = artist.isEmpty() ? 0f
				: artistMetrics.descent - artistMetrics.ascent;
		float stationHeight = stationMetrics.descent - stationMetrics.ascent;
		float titleGap = artist.isEmpty() ? 0f : Kido.px(18);
		float stationGap = Kido.px(30);
		float totalHeight = stationHeight + stationGap + titleHeight + titleGap + artistHeight;
		float top = centerY - totalHeight * 0.5f;

		float stationBaseline = top - stationMetrics.ascent;
		canvas.drawText(displayStation, centerX, stationBaseline, stationPaint);

		float titleTop = top + stationHeight + stationGap;
		float titleBaseline = titleTop - titleMetrics.ascent;
		canvas.drawText(displayTitle, centerX, titleBaseline, titlePaint);

		if (!artist.isEmpty()) {
			float artistTop = titleTop + titleHeight + titleGap;
			float artistBaseline = artistTop - artistMetrics.ascent;
			canvas.drawText(displayArtist, centerX, artistBaseline, artistPaint);
		}
	}

	@Override
	protected void onDraw(Canvas canvas) {
		super.onDraw(canvas);
		if (!active) return;
		drawGlowField(canvas);
		drawBroadcastHud(canvas);
		drawTrackTitle(canvas);
	}
}
