package dev.glidian.kido;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Canvas;
import android.graphics.Paint;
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
	private final Paint gridPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
	private final List<String> artworks = new ArrayList<>();
	private String artwork = "";
	private String songTitle = "";
	private int artworkColor = Kido.AMBER;
	private boolean dynamicColors;
	private boolean active;
	private boolean rendered;
	private boolean receiverRegistered;
	private float chromaticIntensity;

	private final BroadcastReceiver receiver = new BroadcastReceiver() {
		@Override public void onReceive(Context context, Intent intent) {
			int[] levels = intent.getIntArrayExtra(RadioService.EXTRA_SPECTRUM);
			if (levels != null && levels.length > 0) {
				float peak = 0f;
				float average = 0f;
				for (int level : levels) {
					float normalized = Math.max(0, Math.min(30, level)) / 30f;
					peak = Math.max(peak, normalized);
					average += normalized;
				}
				average /= levels.length;
				float amplitude = Math.min(1f, Math.max(peak, average * 2.5f));
				chromaticIntensity = chromaticIntensity * 0.55f + amplitude * 0.45f;
				if (active) invalidate();
			}

			String incomingTitle = value(intent.getStringExtra(RadioService.EXTRA_TRACK_TITLE));
			if (!incomingTitle.isEmpty() && !incomingTitle.equals(songTitle)) {
				boolean firstTrack = songTitle.isEmpty();
				songTitle = incomingTitle;
				if (dynamicColors) artworkColor = Kido.visualizerColorForTrack(songTitle);
				if (!firstTrack) showNextArtwork();
				else rendered = false;
			}
			if (active && !rendered) invalidate();
		}
	};

	AudioVisualizerView3(Context context) {
		super(context);
		setFocusable(true);
		setFocusableInTouchMode(true);
		dynamicColors = getContext().getSharedPreferences("kido", Context.MODE_PRIVATE)
				.getBoolean("visualizer_dynamic_colors", false);
		if (dynamicColors) artworkColor = Kido.visualizerColorForTrack(songTitle);
		textPaint.setTypeface(android.graphics.Typeface.MONOSPACE);
		textPaint.setTextAlign(Paint.Align.LEFT);
		textPaint.setSubpixelText(false);
		loadArtworkFiles();
		if (!artworks.isEmpty()) showArtwork(0);
	}

	@Override protected void onAttachedToWindow() {
		super.onAttachedToWindow();
		IntentFilter filter = new IntentFilter(RadioService.ACTION_VISUALIZER_DATA);
		if (android.os.Build.VERSION.SDK_INT >= 33) {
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
		rendered = false;
		invalidate();
	}


	private Runnable afterRendered;

	boolean isRendered() {
		return rendered;
	}

	void runWhenRendered(Runnable action) {
		if (rendered) {
			action.run();
			return;
		}
		afterRendered = action;
		invalidate();
	}

	void setSpectrumActive(boolean enabled) {
		setRenderingActive(enabled);
		setSpectrumServiceActive(enabled);
	}

	void setRenderingActive(boolean enabled) {
		active = enabled;
		if (enabled) rendered = false;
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
			List<String> numberedFiles = new ArrayList<>();
			for (String file : files) {
				if (file.matches("\\d+\\.txt")) numberedFiles.add(file);
			}
			Collections.sort(numberedFiles, Comparator.comparingInt(file ->
					Integer.parseInt(file.substring(0, file.length() - 4))));

			for (String file : numberedFiles) {
				try (InputStream input = getContext().getAssets().open("ascii-art/" + file);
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
					artworks.add(content.toString());
				} catch (IOException ignored) {
					// Skip an artwork that cannot be read.
				}
			}
		} catch (IOException ignored) {
			artworks.clear();
		}
	}

	private int currentArtworkIndex;

	private void showNextArtwork() {
		if (artworks.isEmpty()) return;
		showArtwork((currentArtworkIndex + 1) % artworks.size());
	}

	private void showArtwork(int index) {
		currentArtworkIndex = index;
		artwork = artworks.get(index);
		rendered = false;
		invalidate();
	}

	private static String value(String text) {
		return text == null ? "" : text.trim();
	}

	private void drawBackground(Canvas canvas) {
		float spacing = Kido.px(28);
		float majorSpacing = spacing * 5f;
		gridPaint.setStyle(Paint.Style.STROKE);
		gridPaint.setStrokeWidth(Kido.px(0.9f));
		gridPaint.setColor(Kido.withAlpha(artworkColor, 0.15f));
		for (float x = 0; x <= getWidth(); x += spacing) {
			canvas.drawLine(x, 0, x, getHeight(), gridPaint);
		}
		for (float y = 0; y <= getHeight(); y += spacing) {
			canvas.drawLine(0, y, getWidth(), y, gridPaint);
		}

		gridPaint.setStrokeWidth(Kido.px(1.4f));
		gridPaint.setColor(Kido.withAlpha(artworkColor, 0.28f));
		for (float x = 0; x <= getWidth(); x += majorSpacing) {
			canvas.drawLine(x, 0, x, getHeight(), gridPaint);
		}
		for (float y = 0; y <= getHeight(); y += majorSpacing) {
			canvas.drawLine(0, y, getWidth(), y, gridPaint);
		}
		gridPaint.setStyle(Paint.Style.FILL);
	}

	@Override protected void onDraw(Canvas canvas) {
		super.onDraw(canvas);
		if (!active) return;
		drawBackground(canvas);
		if (artwork.isEmpty()) {
			markRendered();
			return;
		}

		String[] lines = artwork.split("\\n", -1);
		textPaint.setTextSize(Kido.px(18));
		float widestLine = 0f;
		for (String line : lines) {
			widestLine = Math.max(widestLine, textPaint.measureText(line));
		}
		Paint.FontMetrics metrics = textPaint.getFontMetrics();
		float lineHeight = metrics.descent - metrics.ascent;
		if (widestLine <= 0f || lineHeight <= 0f) {
			markRendered();
			return;
		}

		float scale = getWidth() / widestLine;
		float artworkHeight = lineHeight * lines.length * scale;
		float top = (getHeight() - artworkHeight) * 0.5f;

		canvas.save();
		canvas.translate(0f, top);
		canvas.scale(scale, scale);
		float offset = Kido.px(8f) * chromaticIntensity;
		float channelAlpha = 0.2f + chromaticIntensity * 0.65f;
		if (offset > Kido.px(0.5f)) {
			textPaint.setColor(Kido.withAlpha(0xFFFF334F, channelAlpha));
			drawArtworkLines(canvas, lines, widestLine, lineHeight, -offset);
			textPaint.setColor(Kido.withAlpha(0xFF00DFFF, channelAlpha));
			drawArtworkLines(canvas, lines, widestLine, lineHeight, offset);
		}
		textPaint.setColor(Kido.CREAM);
		drawArtworkLines(canvas, lines, widestLine, lineHeight, 0f);
		canvas.restore();

		markRendered();
	}

	private void drawArtworkLines(Canvas canvas, String[] lines, float widestLine,
			float lineHeight, float horizontalOffset) {
		float baseline = -textPaint.getFontMetrics().ascent;
		for (String line : lines) {
			float lineWidth = textPaint.measureText(line);
			canvas.drawText(line, (widestLine - lineWidth) * 0.5f + horizontalOffset,
					baseline, textPaint);
			baseline += lineHeight;
		}
	}

	private void markRendered() {
		rendered = true;
		if (afterRendered != null) {
			Runnable action = afterRendered;
			afterRendered = null;
			postOnAnimation(action);
		}
	}
}