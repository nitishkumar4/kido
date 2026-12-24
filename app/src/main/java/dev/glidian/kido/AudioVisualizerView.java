package dev.glidian.kido;

import android.content.Context;
import android.content.BroadcastReceiver;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Build;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.View;

/** Full-screen 64-band spectrum driven only by Kido Radio decoded PCM. */
final class AudioVisualizerView extends View {
	private static final int[] LEVELS = {
		5, 8, 12, 9, 15, 19, 14, 11, 18, 24, 20, 16,
		12, 18, 25, 22, 17, 13, 19, 27, 23, 16, 12, 20,
		28, 24, 18, 13, 21, 29, 25, 18, 14, 22, 30, 24,
		17, 12, 19, 27, 23, 16, 11, 18, 25, 21, 15, 10,
		16, 22, 18, 13, 9, 15, 20, 16, 11, 7, 12, 17,
		13, 9, 6, 10
	};
	private static final int[] COLORS = {
		0xFF35E879, 0xFFB6F05A, 0xFFFFB347, 0xFFFF5B4D
	};

	private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
	private final int[] liveLevels = LEVELS.clone();
	private boolean receiverRegistered;
	private final BroadcastReceiver spectrumReceiver = new BroadcastReceiver() {
		@Override public void onReceive(Context context, Intent intent) {
			int[] incoming = intent.getIntArrayExtra(RadioService.EXTRA_SPECTRUM);
			if (incoming == null || incoming.length != liveLevels.length) return;
			System.arraycopy(incoming, 0, liveLevels, 0, liveLevels.length);
			invalidate();
		}
	};
	private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);

	AudioVisualizerView(Context context) {
		super(context);
		setFocusable(true);
		setFocusableInTouchMode(true);
		setBackgroundColor(Kido.VOID);
		text.setTypeface(Kido.mono);
		text.setTextSize(Kido.px(22));
		text.setColor(Kido.DIM);
	}

	@Override
	protected void onAttachedToWindow() {
		super.onAttachedToWindow();
		IntentFilter filter = new IntentFilter(RadioService.ACTION_VISUALIZER_DATA);
		if (Build.VERSION.SDK_INT >= 33) {
			getContext().registerReceiver(spectrumReceiver, filter, Context.RECEIVER_NOT_EXPORTED);
		} else {
			getContext().registerReceiver(spectrumReceiver, filter);
		}
		receiverRegistered = true;
	}

	@Override
	protected void onDetachedFromWindow() {
		setSpectrumActive(false);
		if (receiverRegistered) {
			getContext().unregisterReceiver(spectrumReceiver);
			receiverRegistered = false;
		}
		super.onDetachedFromWindow();
	}

	void setSpectrumActive(boolean active) {
		getContext().startService(new Intent(getContext(), RadioService.class)
				.setAction(RadioService.ACTION_VISUALIZER_ACTIVE).putExtra("active", active));
	}

	@Override
	protected void onDraw(Canvas canvas) {
		super.onDraw(canvas);
		paint.setStyle(Paint.Style.STROKE);
		paint.setStrokeWidth(Kido.px(1));
		paint.setColor(0x2635E879);
		for (int x = 84; x <= 1836; x += 84) {
			canvas.drawLine(Kido.px(x), Kido.px(112), Kido.px(x), Kido.px(900), paint);
		}
		for (int y = 140; y <= 900; y += 76) {
			canvas.drawLine(Kido.px(84), Kido.px(y), Kido.px(1836), Kido.px(y), paint);
		}

		paint.setStyle(Paint.Style.FILL);

		final int count = LEVELS.length;
		final float left = Kido.px(100);
		final float step = Kido.px(26.4f);
		final float barWidth = Kido.px(15);
		final float baseline = Kido.px(900);
		final float segmentHeight = Kido.px(7);
		for (int i = 0; i < count; i++) {
			float x = left + i * step;
			int level = liveLevels[i];
			for (int segment = 0; segment < level; segment++) {
				int colorIndex = segment < 8 ? 0 : segment < 15 ? 1 : segment < 22 ? 2 : 3;
				paint.setColor(COLORS[colorIndex]);
				paint.setAlpha(segment < 8 ? 205 : segment < 15 ? 190 : segment < 22 ? 170 : 150);
				float top = baseline - Kido.px(segment * 10 + 8);
				canvas.drawRect(x, top, x + barWidth, top + segmentHeight, paint);
			}
			paint.setColor(COLORS[0]);
			paint.setAlpha(22);
			float reflectionHeight = Kido.px(Math.min(level, 9) * 3.2f);
			canvas.drawRect(x, baseline + Kido.px(8), x + barWidth,
					baseline + Kido.px(8) + reflectionHeight, paint);
		}

		paint.setColor(0xAA35E879);
		paint.setStrokeWidth(Kido.px(2));
		canvas.drawLine(Kido.px(120), baseline, Kido.px(1800), baseline, paint);
	}
}
