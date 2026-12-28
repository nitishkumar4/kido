package dev.glidian.kido;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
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
	private final List<Bitmap> artworkBitmaps = new ArrayList<>();
	private Bitmap currentArtworkBitmap;
	private String songTitle = "";
	private int artworkColor = Kido.AMBER;
	private boolean dynamicColors;
	private boolean active;
	private boolean receiverRegistered;

	private final BroadcastReceiver receiver = new BroadcastReceiver() {
		@Override public void onReceive(Context context, Intent intent) {
			String incomingTitle = value(intent.getStringExtra(RadioService.EXTRA_TRACK_TITLE));
			if (!incomingTitle.isEmpty() && !incomingTitle.equals(songTitle)) {
				boolean firstTrack = songTitle.isEmpty();
				songTitle = incomingTitle;
				if (dynamicColors) artworkColor = Kido.visualizerColorForTrack(songTitle);
				if (!firstTrack) showNextArtwork();
			}
			if (active) invalidate();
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
					artworkBitmaps.add(null);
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
		Bitmap bitmap = artworkBitmaps.get(index);
		if (bitmap == null) {
			bitmap = createArtworkBitmap(artworks.get(index));
			artworkBitmaps.set(index, bitmap);
		}
		currentArtworkBitmap = bitmap;
		invalidate();
	}

	private static String value(String text) {
		return text == null ? "" : text.trim();
	}

	private void drawBackground(Canvas canvas) {
		float spacing = Kido.px(28);
		float majorSpacing = spacing * 5f;
		gridPaint.setStyle(Paint.Style.STROKE);
		gridPaint.setStrokeWidth(Kido.px(0.7f));
		gridPaint.setColor(Kido.withAlpha(artworkColor, 0.09f));
		for (float x = 0; x <= getWidth(); x += spacing) {
			canvas.drawLine(x, 0, x, getHeight(), gridPaint);
		}
		for (float y = 0; y <= getHeight(); y += spacing) {
			canvas.drawLine(0, y, getWidth(), y, gridPaint);
		}

		gridPaint.setStrokeWidth(Kido.px(1.1f));
		gridPaint.setColor(Kido.withAlpha(artworkColor, 0.17f));
		for (float x = 0; x <= getWidth(); x += majorSpacing) {
			canvas.drawLine(x, 0, x, getHeight(), gridPaint);
		}
		for (float y = 0; y <= getHeight(); y += majorSpacing) {
			canvas.drawLine(0, y, getWidth(), y, gridPaint);
		}
		gridPaint.setStyle(Paint.Style.FILL);
	}

	private Bitmap createArtworkBitmap(String artwork) {
		if (artwork.isEmpty()) return null;

		String[] lines = artwork.split("\\n", -1);
		textPaint.setTextSize(Kido.px(18));
		float widestLine = 0f;
		for (String line : lines) {
			widestLine = Math.max(widestLine, textPaint.measureText(line));
		}
		Paint.FontMetrics metrics = textPaint.getFontMetrics();
		float lineHeight = metrics.descent - metrics.ascent;
		if (widestLine <= 0f || lineHeight <= 0f) return null;

		int bitmapWidth = Math.max(1, (int) Math.ceil(widestLine));
		int bitmapHeight = Math.max(1, (int) Math.ceil(lineHeight * lines.length));
		Bitmap bitmap = Bitmap.createBitmap(bitmapWidth, bitmapHeight, Bitmap.Config.ARGB_8888);
		Canvas bitmapCanvas = new Canvas(bitmap);
		textPaint.setColor(Kido.CREAM);
		float baseline = -metrics.ascent;
		for (String line : lines) {
			float lineWidth = textPaint.measureText(line);
			bitmapCanvas.drawText(line, (widestLine - lineWidth) * 0.5f, baseline, textPaint);
			baseline += lineHeight;
		}
		return bitmap;
	}

	@Override protected void onDraw(Canvas canvas) {
		super.onDraw(canvas);
		if (!active) return;
		drawBackground(canvas);
		if (currentArtworkBitmap == null || currentArtworkBitmap.isRecycled()) return;

		float insetX = getWidth() * 0.01f;
		float insetY = getHeight() * 0.01f;
		float availableWidth = getWidth() - insetX * 2f;
		float availableHeight = getHeight() - insetY * 2f;
		float scale = Math.min(
				availableWidth / currentArtworkBitmap.getWidth(),
				availableHeight / currentArtworkBitmap.getHeight());
		float drawWidth = currentArtworkBitmap.getWidth() * scale;
		float drawHeight = currentArtworkBitmap.getHeight() * scale;
		float left = (getWidth() - drawWidth) * 0.5f;
		float top = (getHeight() - drawHeight) * 0.5f;
		canvas.drawBitmap(currentArtworkBitmap, null,
				new RectF(left, top, left + drawWidth, top + drawHeight), null);
	}
}