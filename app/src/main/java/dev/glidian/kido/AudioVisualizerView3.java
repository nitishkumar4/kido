package dev.glidian.kido;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.LayerDrawable;
import android.text.TextPaint;
import android.view.View;
import android.os.SystemClock;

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
	private long titleScrollStartTime;
	private long titleScrollPausedAt;
	private boolean playbackPaused;
	private boolean titleAnimationActive;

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
			String playbackState = intent.getStringExtra("state");
			if (playbackState != null) {
				boolean nowPaused = "PAUSED".equals(playbackState);
				if (nowPaused && !playbackPaused) {
					titleScrollPausedAt = SystemClock.uptimeMillis();
				} else if (!nowPaused && playbackPaused && titleScrollPausedAt > 0L) {
					titleScrollStartTime += SystemClock.uptimeMillis() - titleScrollPausedAt;
					titleScrollPausedAt = 0L;
				}
				playbackPaused = nowPaused;
			}
			boolean metadataChanged = !incomingTitle.equals(songTitle) || !incomingArtist.equals(artistName);
			artistName = incomingArtist;
			if (!incomingTitle.isEmpty() && !incomingTitle.equals(songTitle)) {
				boolean firstTrack = songTitle.isEmpty();
				songTitle = incomingTitle;
				if (!firstTrack) showNextArtwork();
				else rendered = false;
			}
			if (metadataChanged) {
				titleScrollStartTime = SystemClock.uptimeMillis();
				rendered = false;
			}
			if (active && !rendered) invalidate();
		}
	};

	AudioVisualizerView3(Context context) {
		super(context);
		setFocusable(true);
		setFocusableInTouchMode(true);
		setBackground(new LayerDrawable(new Drawable[]{
				new ColorDrawable(Kido.VOID),
				Backdrop.hexGrid(getResources(), Kido.withAlpha(Kido.AMBER, 0.07f))
		}));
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
		if (!enabled) titleAnimationActive = false;
		if (enabled) rendered = false;
		invalidate();
	}

	void startTitleAnimation() {
		if (!active || playbackPaused || titleAnimationActive) return;
		titleAnimationActive = true;
		titleScrollStartTime = SystemClock.uptimeMillis();
		invalidate();
	}

	void stopTitleAnimation() {
		titleAnimationActive = false;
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
		boolean originalFakeBold = textPaint.isFakeBoldText();
		textPaint.setFakeBoldText(false);
		textPaint.setTypeface(Kido.condBold);
		textPaint.setTextSize(Kido.px(112));
		String displayTitle = songTitle.toUpperCase(java.util.Locale.ROOT);
		String displayArtist = artistName.toUpperCase(java.util.Locale.ROOT);
		String separator = displayArtist.isEmpty() ? "" : " ";
		float titleWidth = textPaint.measureText(displayTitle);
		float separatorWidth = textPaint.measureText(separator);
		float artistWidth = textPaint.measureText(displayArtist);
		float textWidth = titleWidth + separatorWidth + artistWidth;
		if (textWidth <= 0f) {
			textPaint.setTypeface(originalTypeface);
			textPaint.setFakeBoldText(originalFakeBold);
			return;
		}

		Paint.FontMetrics metrics = textPaint.getFontMetrics();
		float baseline = -metrics.ascent;
		float availableLength = (titlePosition == 'L' || titlePosition == 'R')
				? getHeight() : getWidth();
		float gap = Kido.px(32);
		float cycleWidth = textWidth + gap;
		float speed = Kido.px(80);
		float elapsed = titleAnimationActive
				? SystemClock.uptimeMillis() - titleScrollStartTime : 0L;
		float offset = (elapsed * speed / 1000f) % cycleWidth;
		int artistColor = dynamicColors ? Kido.visualizerColorForTrack(songTitle) : Kido.AMBER;

		canvas.save();
		switch (titlePosition) {
			case 'L':
				canvas.translate(0f, getHeight());
				canvas.rotate(-90f);
				break;
			case 'R':
				canvas.translate(getWidth(), 0f);
				canvas.rotate(90f);
				break;
			case 'D':
				baseline = getHeight() - metrics.descent;
				break;
			case 'U':
			default:
				break;
		}
		canvas.clipRect(0f, 0f, availableLength, getHeight());
		for (float x = -cycleWidth - offset; x < availableLength + cycleWidth; x += cycleWidth) {
			drawTitleAndArtist(canvas, x, baseline, displayTitle, displayArtist,
					titleWidth, separatorWidth, artistColor);
		}
		canvas.restore();
		textPaint.setTypeface(originalTypeface);
			textPaint.setFakeBoldText(originalFakeBold);

		if (active && titleAnimationActive && !playbackPaused) postInvalidateDelayed(33);
	}

	private void drawTitleAndArtist(Canvas canvas, float x, float baseline,
			String displayTitle, String displayArtist, float titleWidth,
			float separatorWidth, int artistColor) {
		textPaint.setColor(Kido.withAlpha(Kido.CREAM, 0.80f));
		canvas.drawText(displayTitle, x, baseline, textPaint);
		if (!displayArtist.isEmpty()) {
			textPaint.setColor(Kido.withAlpha(artistColor, 0.80f));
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