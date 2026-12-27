package dev.glidian.kido;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.os.Build;
import android.view.View;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Locale;
import java.util.Random;

/** Beat-reactive pixel pattern driven by Kido Radio frequency bands. */
final class AudioVisualizerView3 extends View {
	private static final int COLUMNS = 36;
	private static final int ROWS = 20;
	private final int[] levels = new int[32];
	private final boolean[] cells = new boolean[COLUMNS * ROWS];
	private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
	private final Random random = new Random();
	private String songTitle = "";
	private int spectrumColor = Kido.AMBER;
	private boolean dynamicColors;
	private boolean active;
	private boolean playing;
	private boolean receiverRegistered;
	private float bassEnvelope;
	private float previousBass;

	private final BroadcastReceiver receiver = new BroadcastReceiver() {
		@Override public void onReceive(Context context, Intent intent) {
			String state = intent.getStringExtra("state");
			if (state != null) playing = "PLAYING".equals(state);
			String incomingTitle = value(intent.getStringExtra(RadioService.EXTRA_TRACK_TITLE));
			if (!incomingTitle.equals(songTitle)) {
				songTitle = incomingTitle;
				if (dynamicColors) spectrumColor = colorForTrack(songTitle);
			}
			int[] incoming = intent.getIntArrayExtra(RadioService.EXTRA_SPECTRUM);
			if (incoming != null && incoming.length == levels.length) {
				System.arraycopy(incoming, 0, levels, 0, levels.length);
				float bass = 0f;
				for (int i = 0; i < 6; i++) bass += levels[i] / 30f;
				bass /= 6f;
				bassEnvelope += (bass - bassEnvelope) * (bass > bassEnvelope ? 0.58f : 0.16f);
				float beat = Math.max(0f, bass - previousBass);
				previousBass = bass;
				if (beat > 0.10f) updatePattern(Math.min(1f, beat * 3.2f + bassEnvelope * 0.25f));
			}
			if (active) invalidate();
		}
	};

	AudioVisualizerView3(Context context) {
		super(context);
		setFocusable(true);
		setFocusableInTouchMode(true);
		setBackgroundColor(Color.TRANSPARENT);
		dynamicColors = getContext().getSharedPreferences("kido", Context.MODE_PRIVATE)
				.getBoolean("visualizer_dynamic_colors", false);
		for (int i = 0; i < cells.length; i++) cells[i] = random.nextFloat() < 0.22f;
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

	@Override
	protected void onDetachedFromWindow() {
		setSpectrumActive(false);
		if (receiverRegistered) {
			getContext().unregisterReceiver(receiver);
			receiverRegistered = false;
		}
		super.onDetachedFromWindow();
	}

	void setDynamicColors(boolean enabled) {
		dynamicColors = enabled;
		spectrumColor = enabled ? colorForTrack(songTitle) : Kido.AMBER;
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

	private void updatePattern(float intensity) {
		int changes = Math.max(8, Math.round(cells.length * (0.025f + intensity * 0.075f)));
		for (int i = 0; i < changes; i++) {
			int index = random.nextInt(cells.length);
			cells[index] = !cells[index];
		}
	}

	private static String value(String text) {
		return text == null ? "" : text.trim();
	}

	private static int colorForTrack(String title) {
		if (title.isEmpty()) return Kido.AMBER;
		try {
			byte[] digest = MessageDigest.getInstance("SHA-256")
					.digest(title.getBytes(java.nio.charset.StandardCharsets.UTF_8));
			String hex = String.format(Locale.ROOT, "%02x%02x%02x",
					digest[0] & 0xFF, digest[1] & 0xFF, digest[2] & 0xFF);
			int rgb = Color.parseColor("#" + hex);
			float[] hsv = new float[3];
			Color.colorToHSV(rgb, hsv);
			hsv[1] = Math.max(0.72f, Math.min(0.95f, hsv[1]));
			hsv[2] = Math.max(0.82f, Math.min(0.95f, hsv[2]));
			return Color.HSVToColor(0xE6, hsv);
		} catch (NoSuchAlgorithmException ignored) {
			return Kido.AMBER;
		}
	}

	@Override protected void onDraw(Canvas canvas) {
		super.onDraw(canvas);
		if (!active) return;
		float width = getWidth();
		float height = getHeight();
		if (width <= 0 || height <= 0) return;

		float pitch = Math.min(width / COLUMNS, height / ROWS);
		float size = pitch * 0.78f;
		float left = (width - pitch * COLUMNS) * 0.5f;
		float top = (height - pitch * ROWS) * 0.5f;
		paint.setStyle(Paint.Style.FILL);
		paint.setColor(dynamicColors ? spectrumColor : Kido.AMBER);
		for (int row = 0; row < ROWS; row++) {
			for (int column = 0; column < COLUMNS; column++) {
				if (!cells[row * COLUMNS + column]) continue;
				float x = left + column * pitch;
				float y = top + row * pitch;
				canvas.drawRect(x, y, x + size, y + size, paint);
			}
		}
	}
}
