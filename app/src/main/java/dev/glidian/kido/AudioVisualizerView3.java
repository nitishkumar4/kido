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
	private final List<String> artworkFiles = new ArrayList<>();
	private String artwork = "";
	private String songTitle = "";
	private boolean active;
	private boolean receiverRegistered;

	private final BroadcastReceiver receiver = new BroadcastReceiver() {
		@Override public void onReceive(Context context, Intent intent) {
			String incomingTitle = value(intent.getStringExtra(RadioService.EXTRA_TRACK_TITLE));
			if (!incomingTitle.isEmpty() && !incomingTitle.equals(songTitle)) {
				songTitle = incomingTitle;
				showNextArtwork();
			}
		}
	};

	AudioVisualizerView3(Context context) {
		super(context);
		setFocusable(true);
		setFocusableInTouchMode(true);
		setBackgroundColor(Kido.VOID);
		textPaint.setTypeface(android.graphics.Typeface.MONOSPACE);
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
		// AV3 uses the artwork's original monochrome appearance.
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

	private static String value(String text) {
		return text == null ? "" : text.trim();
	}

	@Override protected void onDraw(Canvas canvas) {
		super.onDraw(canvas);
		if (!active || artwork.isEmpty()) return;

		String[] lines = artwork.split("\\n", -1);
		float availableWidth = getWidth() * 0.98f;
		float availableHeight = getHeight() * 0.98f;
		float fontSize = Kido.px(18);

		textPaint.setTextSize(fontSize);
		float widestLine = 0f;
		for (String line : lines) widestLine = Math.max(widestLine, textPaint.measureText(line));
		Paint.FontMetrics metrics = textPaint.getFontMetrics();
		float lineHeight = metrics.descent - metrics.ascent;
		if (widestLine <= 0f || lineHeight <= 0f) return;

		// Scale up as well as down so a 16:9 artwork fills the TV instead of staying small.
		float widthScale = availableWidth / widestLine;
		float heightScale = availableHeight / (lineHeight * lines.length);
		fontSize *= Math.min(widthScale, heightScale);

		textPaint.setTextSize(fontSize);
		metrics = textPaint.getFontMetrics();
		lineHeight = metrics.descent - metrics.ascent;
		float totalHeight = lineHeight * lines.length;
		float baseline = (getHeight() - totalHeight) * 0.5f - metrics.ascent;
		textPaint.setColor(Kido.CREAM);
		for (String line : lines) {
			float lineWidth = textPaint.measureText(line);
			canvas.drawText(line, (getWidth() - lineWidth) * 0.5f, baseline, textPaint);
			baseline += lineHeight;
		}
	}
}
