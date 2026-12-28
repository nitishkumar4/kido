package dev.glidian.kido;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.os.Build;
import android.text.TextPaint;
import android.view.View;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

/** Full-screen ASCII artwork display that changes artwork with the current track. */
final class AudioVisualizerView3 extends View {
	private final TextPaint textPaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
	private final List<String> artworkFiles = new ArrayList<>();
	private String artwork = "";
	private String songTitle = "";
	private final int[] liveLevels = new int[32];
	private boolean hasSpectrumData;
	private int artworkColor = Kido.AMBER;
	private boolean dynamicColors;
	private boolean active;
	private boolean receiverRegistered;

	private final BroadcastReceiver receiver = new BroadcastReceiver() {
		@Override public void onReceive(Context context, Intent intent) {
			String incomingTitle = value(intent.getStringExtra(RadioService.EXTRA_TRACK_TITLE));
			int[] levels = intent.getIntArrayExtra(RadioService.EXTRA_SPECTRUM);
			if (levels != null && levels.length == liveLevels.length) {
				System.arraycopy(levels, 0, liveLevels, 0, liveLevels.length);
				hasSpectrumData = true;
			}
			if (!incomingTitle.isEmpty() && !incomingTitle.equals(songTitle)) {
				songTitle = incomingTitle;
				if (dynamicColors) artworkColor = Kido.visualizerColorForTrack(songTitle);
				showNextArtwork();
			} else if (active && levels != null) {
				invalidate();
			}
		}
	};

	AudioVisualizerView3(Context context) {
		super(context);
		setFocusable(true);
		setFocusableInTouchMode(true);
		setBackgroundColor(Kido.VOID);
		dynamicColors = getContext().getSharedPreferences("kido", Context.MODE_PRIVATE)
				.getBoolean("visualizer_dynamic_colors", false);
		if (dynamicColors) artworkColor = Kido.visualizerColorForTrack(songTitle);
		textPaint.setTypeface(android.graphics.Typeface.MONOSPACE);
		textPaint.setTextAlign(Paint.Align.LEFT);
		textPaint.setSubpixelText(false);
		loadArtworkFiles();
		if (!artworkFiles.isEmpty()) loadArtwork(0);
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
		artworkColor = enabled ? Kido.visualizerColorForTrack(songTitle) : Kido.AMBER;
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

	private void loadArtworkFiles() {
		try {
			String[] files = getContext().getAssets().list("ascii-art");
			if (files == null) return;
			for (String file : files) {
				if (file.matches("\\d+\\.txt")) artworkFiles.add(file);
			}
			Collections.sort(artworkFiles, Comparator.comparingInt(file ->
					Integer.parseInt(file.substring(0, file.length() - 4))));
		} catch (IOException ignored) {
			artworkFiles.clear();
		}
	}

	private void showNextArtwork() {
		if (artworkFiles.isEmpty()) return;
		int current = artworkFiles.indexOf(currentArtworkFile);
		loadArtwork((current + 1) % artworkFiles.size());
	}

	private String currentArtworkFile = "";

	private void loadArtwork(int index) {
		currentArtworkFile = artworkFiles.get(index);
		try (InputStream input = getContext().getAssets()
				.open("ascii-art/" + currentArtworkFile);
				BufferedReader reader = new BufferedReader(
						new InputStreamReader(input, StandardCharsets.UTF_8))) {
			StringBuilder content = new StringBuilder();
			String line;
			boolean firstLine = true;
			while ((line = reader.readLine()) != null) {
				if (!firstLine) content.append('\n');
				content.append(line);
				firstLine = false;
			}
			artwork = content.toString();
		} catch (IOException ignored) {
			artwork = "";
		}
		invalidate();
	}

	private void drawBackground(Canvas canvas) {
		float spacing = Kido.px(28);
		float majorSpacing = spacing * 5f;
		Paint backgroundPaint = textPaint;
		backgroundPaint.setStyle(Paint.Style.STROKE);
		backgroundPaint.setStrokeWidth(Kido.px(0.7f));
		backgroundPaint.setColor(Kido.withAlpha(artworkColor, 0.09f));
		for (float x = 0; x <= getWidth(); x += spacing) {
			canvas.drawLine(x, 0, x, getHeight(), backgroundPaint);
		}
		for (float y = 0; y <= getHeight(); y += spacing) {
			canvas.drawLine(0, y, getWidth(), y, backgroundPaint);
		}

		backgroundPaint.setStrokeWidth(Kido.px(1.1f));
		backgroundPaint.setColor(Kido.withAlpha(artworkColor, 0.17f));
		for (float x = 0; x <= getWidth(); x += majorSpacing) {
			canvas.drawLine(x, 0, x, getHeight(), backgroundPaint);
		}
		for (float y = 0; y <= getHeight(); y += majorSpacing) {
			canvas.drawLine(0, y, getWidth(), y, backgroundPaint);
		}

		backgroundPaint.setColor(Kido.withAlpha(artworkColor, 0.48f));
		backgroundPaint.setStrokeWidth(Kido.px(1.5f));
		float arm = Kido.px(5);
		for (float x = 0; x <= getWidth(); x += majorSpacing) {
			for (float y = 0; y <= getHeight(); y += majorSpacing) {
				canvas.drawLine(x - arm, y, x + arm, y, backgroundPaint);
				canvas.drawLine(x, y - arm, x, y + arm, backgroundPaint);
			}
		}
		backgroundPaint.setStyle(Paint.Style.FILL);
	}

	private static String value(String text) {
		return text == null ? "" : text.trim();
	}

	@Override protected void onDraw(Canvas canvas) {
		super.onDraw(canvas);
		if (!active) return;
		drawBackground(canvas);
		if (artwork.isEmpty()) return;

		String[] lines = artwork.split("\\n", -1);
		textPaint.setTextSize(Kido.px(18));
		float widestLine = 0f;
		for (String line : lines) widestLine = Math.max(widestLine, textPaint.measureText(line));
		Paint.FontMetrics metrics = textPaint.getFontMetrics();
		float lineHeight = metrics.descent - metrics.ascent;
		if (widestLine <= 0f || lineHeight <= 0f) return;

		float totalHeight = lineHeight * lines.length;
		float widthScale = getWidth() * 0.98f / widestLine;
		float heightScale = getHeight() * 0.98f / totalHeight;

		// Stretch each axis independently so the ASCII grid fills the 16:9 screen.
		canvas.save();
		canvas.translate(getWidth() * 0.5f, getHeight() * 0.5f);
		canvas.scale(widthScale, heightScale);
		float baseline = -totalHeight * 0.5f - metrics.ascent;
		float rowPosition = 0f;
		for (String line : lines) {
			drawReactiveLine(canvas, line, -textPaint.measureText(line) * 0.5f,
					baseline, rowPosition / Math.max(1, lines.length - 1));
			baseline += lineHeight;
			rowPosition++;
		}
		canvas.restore();
	}

	private void drawReactiveLine(Canvas canvas, String line, float startX,
			float baseline, float rowPosition) {
		if (line.isEmpty()) return;
		if (!hasSpectrumData) {
			textPaint.setColor(Kido.CREAM);
			canvas.drawText(line, startX, baseline, textPaint);
			return;
		}

		int zone = rowPosition >= 0.70f ? 0 : rowPosition >= 0.30f ? 1 : 2;
		float characterWidth = textPaint.measureText("M");
		int runStart = -1;
		int runBucket = -1;
		for (int i = 0; i <= line.length(); i++) {
			int bucket = -1;
			if (i < line.length() && line.charAt(i) != ' ') {
				float horizontalPosition = (i + 0.5f) / line.length();
				int band;
				if (zone == 0) {
					band = 0;
				} else if (zone == 1) {
					band = 6 + Math.min(12, (int) (horizontalPosition * 13f));
				} else {
					band = 19 + Math.min(12, (int) (horizontalPosition * 13f));
				}
				int level = zone == 0 ? bassLevel() : liveLevels[band];
				float intensity = Math.max(0f, Math.min(30f, level)) / 30f;
				bucket = 2 + Math.round(intensity * 6f);
			}

			if (bucket != runBucket) {
				if (runStart >= 0) {
					drawCharacterRun(canvas, line, runStart, i, startX, baseline,
							runBucket, characterWidth);
				}
				runStart = bucket >= 0 ? i : -1;
				runBucket = bucket;
			}
		}
	}

	private int bassLevel() {
		int total = 0;
		for (int i = 0; i < 6; i++) total += liveLevels[i];
		return total / 6;
	}

	private void drawCharacterRun(Canvas canvas, String line, int start, int end,
			float startX, float baseline, int bucket, float characterWidth) {
		float brightness = bucket / 8f;
		textPaint.setColor(Kido.withAlpha(Kido.CREAM, 0.25f + brightness * 0.75f));
		canvas.drawText(line.substring(start, end),
				startX + start * characterWidth, baseline, textPaint);
	}
}
