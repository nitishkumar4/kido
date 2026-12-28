package dev.glidian.kido;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.text.TextPaint;
import android.os.SystemClock;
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
	private static final long TYPEWRITER_DURATION_MS = 1800L;
	private long revealStartTime;
	private int revealedCharacters;
	private float bassZoom = 1f;
	private float targetBassZoom = 1f;

	private final BroadcastReceiver receiver = new BroadcastReceiver() {
		@Override public void onReceive(Context context, Intent intent) {
			int[] spectrum = intent.getIntArrayExtra(RadioService.EXTRA_SPECTRUM);
			if (spectrum != null && spectrum.length > 0) {
				int bassTotal = 0;
				int bassBands = Math.min(6, spectrum.length);
				for (int i = 0; i < bassBands; i++) bassTotal += spectrum[i];
				float bass = bassTotal / (float) (bassBands * 30);
				targetBassZoom = 1f + Math.min(1f, bass) * 0.45f;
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
		revealedCharacters = 0;
		revealStartTime = 0L;
		rendered = false;
		invalidate();
	}

	private static String value(String text) {
		return text == null ? "" : text.trim();
	}

	private void drawBackground(Canvas canvas) {
		bassZoom += (targetBassZoom - bassZoom) * 0.22f;
		float spacing = Kido.px(28) * bassZoom;
		gridPaint.setStyle(Paint.Style.STROKE);
		gridPaint.setStrokeWidth(Kido.px(0.9f));
		for (int i = 0; i * spacing <= getWidth(); i++) {
			float x = i * spacing;
			float alpha = i % 4 == 0 ? 0.32f : 0.15f;
			gridPaint.setColor(Kido.withAlpha(artworkColor, alpha));
			canvas.drawLine(x, 0, x, getHeight(), gridPaint);
		}
		for (int i = 0; i * spacing <= getHeight(); i++) {
			float y = i * spacing;
			float alpha = i % 4 == 0 ? 0.32f : 0.15f;
			gridPaint.setColor(Kido.withAlpha(artworkColor, alpha));
			canvas.drawLine(0, y, getWidth(), y, gridPaint);
		}

		gridPaint.setColor(Kido.withAlpha(artworkColor, 0.32f));
		gridPaint.setStrokeWidth(Kido.px(1.2f));
		float arm = Kido.px(2.5f);
		for (int x = 0; x * spacing <= getWidth(); x += 4) {
			for (int y = 0; y * spacing <= getHeight(); y += 4) {
				float cx = x * spacing;
				float cy = y * spacing;
				canvas.drawLine(cx - arm, cy, cx + arm, cy, gridPaint);
				canvas.drawLine(cx, cy - arm, cx, cy + arm, gridPaint);
			}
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

		if (revealedCharacters < artwork.length()) {
			if (revealStartTime == 0L) revealStartTime = SystemClock.uptimeMillis();
			long elapsed = SystemClock.uptimeMillis() - revealStartTime;
			revealedCharacters = Math.min(artwork.length(),
					(int) (artwork.length() * Math.min(1f, elapsed / (float) TYPEWRITER_DURATION_MS)));
		}

		canvas.save();
		canvas.translate(0f, top);
		canvas.scale(scale, scale);
		textPaint.setColor(Kido.CREAM);
		float baseline = -metrics.ascent;
		int remaining = revealedCharacters;
		for (String line : lines) {
			int visibleLength = Math.min(line.length(), remaining);
			if (visibleLength > 0) {
				String visibleLine = line.substring(0, visibleLength);
				float lineWidth = textPaint.measureText(line);
				canvas.drawText(visibleLine, (widestLine - lineWidth) * 0.5f, baseline, textPaint);
			}
			remaining -= visibleLength;
			if (remaining <= 0) break;
			remaining--;
			baseline += lineHeight;
		}
		canvas.restore();

		markRendered();
		if (revealedCharacters < artwork.length()) postInvalidateOnAnimation();
		if (Math.abs(targetBassZoom - bassZoom) > 0.005f) postInvalidateOnAnimation();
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