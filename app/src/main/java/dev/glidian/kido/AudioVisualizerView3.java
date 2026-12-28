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
	private int artworkColor = Kido.AMBER;
	private final int[] bassLevels = new int[8];
	private boolean hasSpectrumData;
	private boolean dynamicColors;
	private boolean active;
	private boolean receiverRegistered;

	private final BroadcastReceiver receiver = new BroadcastReceiver() {
		@Override public void onReceive(Context context, Intent intent) {
			int[] levels = intent.getIntArrayExtra(RadioService.EXTRA_SPECTRUM);
			if (levels != null && levels.length >= bassLevels.length) {
				System.arraycopy(levels, 0, bassLevels, 0, bassLevels.length);
				hasSpectrumData = true;
			}
			String incomingTitle = value(intent.getStringExtra(RadioService.EXTRA_TRACK_TITLE));
			if (!incomingTitle.isEmpty() && !incomingTitle.equals(songTitle)) {
				songTitle = incomingTitle;
				if (dynamicColors) artworkColor = Kido.visualizerColorForTrack(songTitle);
				showNextArtwork();
			}
			if (active) invalidate();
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
		int column = 0;
		for (float x = 0; x <= getWidth(); x += majorSpacing, column++) {
			int row = 0;
			for (float y = 0; y <= getHeight(); y += majorSpacing, row++) {
				float intensity = hasSpectrumData
						? bassLevels[(column * 3 + row * 5) & 7] / 30f : 0.45f;
				float alpha = hasSpectrumData ? 0.12f + intensity * 0.82f : 0.48f;
				float markerArm = arm * (hasSpectrumData ? 0.7f + intensity * 0.7f : 1f);
				backgroundPaint.setStrokeWidth(Kido.px(1.2f + intensity * 0.6f));
				backgroundPaint.setColor(Kido.withAlpha(artworkColor, alpha));
				canvas.drawLine(x - markerArm, y, x + markerArm, y, backgroundPaint);
				canvas.drawLine(x, y - markerArm, x, y + markerArm, backgroundPaint);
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
		textPaint.setColor(Kido.CREAM);
		float baseline = -totalHeight * 0.5f - metrics.ascent;
		for (String line : lines) {
			float lineWidth = textPaint.measureText(line);
			canvas.drawText(line, -lineWidth * 0.5f, baseline, textPaint);
			baseline += lineHeight;
		}
		canvas.restore();
	}

}