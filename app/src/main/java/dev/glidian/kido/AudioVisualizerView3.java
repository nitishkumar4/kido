package dev.glidian.kido;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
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
	private final List<Artwork> artworks = new ArrayList<>();
	private String artwork = "";
	private char titlePosition = 'R';
	private String songTitle = "";
	private String artistName = "";
	private boolean dynamicColors;
	private boolean active;
	private boolean rendered;
	private boolean receiverRegistered;

	private static final class Artwork {
		final String content;
		final char titlePosition;

		Artwork(String content, char titlePosition) {
			this.content = content;
			this.titlePosition = titlePosition;
		}
	}

	private final BroadcastReceiver receiver = new BroadcastReceiver() {
		@Override public void onReceive(Context context, Intent intent) {
			String incomingTitle = value(intent.getStringExtra(RadioService.EXTRA_TRACK_TITLE));
			String incomingArtist = value(intent.getStringExtra(RadioService.EXTRA_ARTIST));
			boolean metadataChanged = !incomingTitle.equals(songTitle) || !incomingArtist.equals(artistName);
			artistName = incomingArtist;
			if (!incomingTitle.isEmpty() && !incomingTitle.equals(songTitle)) {
				boolean firstTrack = songTitle.isEmpty();
				songTitle = incomingTitle;
				if (!firstTrack) showNextArtwork();
				else rendered = false;
			}
			if (metadataChanged) rendered = false;
			if (active && !rendered) invalidate();
		}
	};

	AudioVisualizerView3(Context context) {
		super(context);
		setFocusable(true);
		setFocusableInTouchMode(true);
		dynamicColors = getContext().getSharedPreferences("kido", Context.MODE_PRIVATE)
				.getBoolean("visualizer_dynamic_colors", false);
		textPaint.setTypeface(Typeface.MONOSPACE);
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
				if (file.matches("\\d+[LDRU]\\.txt")) numberedFiles.add(file);
			}
			Collections.sort(numberedFiles, Comparator.comparingInt(file -> {
				int positionIndex = file.length() - 5;
				return Integer.parseInt(file.substring(0, positionIndex));
			}));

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
					int positionIndex = file.length() - 5;
					char position = file.charAt(positionIndex);
					artworks.add(new Artwork(content.toString(), position));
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
		Artwork selected = artworks.get(index);
		artwork = selected.content;
		titlePosition = selected.titlePosition;
		rendered = false;
		invalidate();
	}

	private static String value(String text) {
		return text == null ? "" : text.trim();
	}

	@Override protected void onDraw(Canvas canvas) {
		super.onDraw(canvas);
		if (!active) return;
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
		textPaint.setColor(Kido.CREAM);
		float baseline = -metrics.ascent;
		for (String line : lines) {
			float lineWidth = textPaint.measureText(line);
			canvas.drawText(line, (widestLine - lineWidth) * 0.5f, baseline, textPaint);
			baseline += lineHeight;
		}
		canvas.restore();

		drawSongTitle(canvas);
		markRendered();
	}

	private void drawSongTitle(Canvas canvas) {
		if (songTitle.isEmpty()) return;

		Typeface originalTypeface = textPaint.getTypeface();
		textPaint.setTypeface(Typeface.create(Typeface.MONOSPACE, Typeface.BOLD));
		textPaint.setTextSize(Kido.px(60));
		String displayTitle = songTitle.toUpperCase(java.util.Locale.ROOT);
		String displayArtist = artistName.toUpperCase(java.util.Locale.ROOT);
		String separator = displayArtist.isEmpty() ? "" : " ";
		float titleWidth = textPaint.measureText(displayTitle);
		float separatorWidth = textPaint.measureText(separator);
		float artistWidth = textPaint.measureText(displayArtist);
		float totalWidth = titleWidth + separatorWidth + artistWidth;
		float availableLength = (titlePosition == 'L' || titlePosition == 'R')
				? getHeight() : getWidth();
		if (totalWidth > availableLength && totalWidth > 0f) {
			textPaint.setTextSize(textPaint.getTextSize() * availableLength / totalWidth);
			 titleWidth = textPaint.measureText(displayTitle);
			separatorWidth = textPaint.measureText(separator);
		}

		Paint.FontMetrics metrics = textPaint.getFontMetrics();
		float baseline = -metrics.ascent;
		float artistColor = dynamicColors ? Kido.visualizerColorForTrack(songTitle) : Kido.AMBER;

		switch (titlePosition) {
			case 'L':
				canvas.save();
				canvas.translate(0f, getHeight());
				canvas.rotate(-90f);
				drawTitleAndArtist(canvas, 0f, baseline, displayTitle, displayArtist, titleWidth, separatorWidth, artistColor);
				canvas.restore();
				break;
			case 'D':
				drawTitleAndArtist(canvas, 0f, getHeight() - metrics.descent,
						displayTitle, displayArtist, titleWidth, separatorWidth, artistColor);
				break;
			case 'U':
				drawTitleAndArtist(canvas, 0f, baseline, displayTitle, displayArtist, titleWidth, separatorWidth, artistColor);
				break;
			case 'R':
			default:
				canvas.save();
				canvas.translate(getWidth(), 0f);
				canvas.rotate(90f);
				drawTitleAndArtist(canvas, 0f, baseline, displayTitle, displayArtist, titleWidth, separatorWidth, artistColor);
				canvas.restore();
				break;
		}
		textPaint.setTypeface(originalTypeface);
	}

	private void drawTitleAndArtist(Canvas canvas, float x, float baseline,
			String displayTitle, String displayArtist, float titleWidth,
			float separatorWidth, float artistColor) {
		textPaint.setColor(Kido.CREAM);
		canvas.drawText(displayTitle, x, baseline, textPaint);
		if (!displayArtist.isEmpty()) {
			textPaint.setColor((int) artistColor);
			canvas.drawText(displayArtist, x + titleWidth + separatorWidth, baseline, textPaint);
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