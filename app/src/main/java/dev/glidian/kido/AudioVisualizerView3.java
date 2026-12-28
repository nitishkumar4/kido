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
import java.util.HashMap;
import java.util.Map;
import java.util.Locale;

/** Full-screen ASCII artwork display that changes artwork with the current track. */
final class AudioVisualizerView3 extends View {
	private final TextPaint textPaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
	private final TextPaint titlePaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
	private final List<String> artworkFiles = new ArrayList<>();
	private final Map<String, List<int[]>> artworkTitleRegions = new HashMap<>();
	private List<int[]> titleRegions = Collections.emptyList();
	private String artwork = "";
	private String songTitle = "";
	private int artworkColor = Kido.AMBER;
	private boolean dynamicColors;
	private boolean active;
	private boolean receiverRegistered;

	private final BroadcastReceiver receiver = new BroadcastReceiver() {
		@Override public void onReceive(Context context, Intent intent) {
			String incomingTitle = value(intent.getStringExtra(RadioService.EXTRA_TRACK_TITLE));
			if (!incomingTitle.isEmpty() && !incomingTitle.equals(songTitle)) {
				songTitle = incomingTitle;
				if (dynamicColors) artworkColor = Kido.visualizerColorForTrack(songTitle);
				showNextArtwork();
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
		titlePaint.setTypeface(Kido.condBold);
		titlePaint.setTextAlign(Paint.Align.LEFT);
		textPaint.setTextAlign(Paint.Align.LEFT);
		textPaint.setSubpixelText(false);
		loadArtworkFiles();
		if (!artworkFiles.isEmpty()) loadArtwork(0);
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
			titleRegions = artworkTitleRegions.get(currentArtworkFile);
			if (titleRegions == null) {
				titleRegions = findTitleRegions(artwork);
				artworkTitleRegions.put(currentArtworkFile, titleRegions);
			}
		} catch (IOException ignored) {
			artwork = "";
			titleRegions = Collections.emptyList();
		}
		invalidate();
	}

	private static List<int[]> findTitleRegions(String artwork) {
		List<int[]> regions = new ArrayList<>();
		String[] lines = artwork.split("\\n", -1);
		int start = -1;
		for (int i = 0; i < lines.length; i++) {
			if (lines[i].trim().isEmpty()) {
				if (start < 0) start = i;
			} else if (start >= 0) {
				regions.add(new int[]{start, i});
				start = -1;
			}
		}
		if (start >= 0) regions.add(new int[]{start, lines.length});
		return regions;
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

	private void drawSongTitle(Canvas canvas, float totalHeight, float lineHeight,
			float heightScale) {
		if (songTitle.isEmpty() || titleRegions.isEmpty()) return;

		String title = songTitle.toUpperCase(Locale.ROOT);
		float maxWidth = getWidth() * 0.9f;
		int[] bestRegion = null;
		float bestHeight = 0f;
		for (int[] region : titleRegions) {
			float availableHeight = (region[1] - region[0]) * lineHeight * heightScale;
			if (availableHeight > bestHeight) {
				bestRegion = region;
				bestHeight = availableHeight;
			}
		}
		if (bestRegion == null) return;

		float centerY = getHeight() * 0.5f
				+ (-totalHeight * 0.5f
				+ (bestRegion[0] + bestRegion[1]) * 0.5f * lineHeight) * heightScale;
		for (float size = Kido.px(56); size >= Kido.px(24); size -= Kido.px(2)) {
			titlePaint.setTextSize(size);
			float titleWidth = titlePaint.measureText(title);
			Paint.FontMetrics titleMetrics = titlePaint.getFontMetrics();
			float titleHeight = titleMetrics.descent - titleMetrics.ascent;
			if (titleWidth > maxWidth || titleHeight > bestHeight) continue;

			titlePaint.setColor(artworkColor);
			canvas.drawText(title, (getWidth() - titleWidth) * 0.5f,
					centerY - (titleMetrics.ascent + titleMetrics.descent) * 0.5f, titlePaint);
			return;
		}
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
		textPaint.setColor(Kido.CREAM);
		float baseline = -totalHeight * 0.5f - metrics.ascent;
		for (String line : lines) {
			float lineWidth = textPaint.measureText(line);
			canvas.drawText(line, -lineWidth * 0.5f, baseline, textPaint);
			baseline += lineHeight;
		}
		canvas.restore();
		drawSongTitle(canvas, totalHeight, lineHeight, heightScale);
	}
}
