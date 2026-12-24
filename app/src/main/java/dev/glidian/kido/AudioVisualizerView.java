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
		getContext().startService(new Intent(getContext(), RadioService.class)
				.setAction(RadioService.ACTION_VISUALIZER_ACTIVE).putExtra("active", true));
	}

	@Override
	protected void onDetachedFromWindow() {
		getContext().startService(new Intent(getContext(), RadioService.class)
				.setAction(RadioService.ACTION_VISUALIZER_ACTIVE).putExtra("active", false));
		if (receiverRegistered) {
			getContext().unregisterReceiver(spectrumReceiver);
			receiverRegistered = false;
		}
		super.onDetachedFromWindow();
	}

	@Override
	protected void onDraw(Canvas canvas) {
		super.onDraw(canvas);
		paint.setStyle(Paint.Style.STROKE);
		paint.setStrokeWidth(Kido.px(1));
		paint.setColor(0x2635E879);
		for (int x = 120; x <= 1800; x += 84) {
			canvas.drawLine(Kido.px(x), Kido.px(438), Kido.px(x), Kido.px(842), paint);
		}
		for (int y = 470; y <= 830; y += 72) {
			canvas.drawLine(Kido.px(112), Kido.px(y), Kido.px(1808), Kido.px(y), paint);
		}

		paint.setStyle(Paint.Style.FILL);
		paint.setColor(Kido.GREEN);
		canvas.drawRect(Kido.px(120), Kido.px(344), Kido.px(1800), Kido.px(348), paint);
		paint.setColor(0x5535E879);
		canvas.drawRect(Kido.px(120), Kido.px(344), Kido.px(620), Kido.px(348), paint);

		text.setTypeface(Kido.mincho);
		text.setTextSize(Kido.px(48));
		text.setColor(Kido.AMBER);
		canvas.drawText("音響", Kido.px(120), Kido.px(410), text);
		text.setTypeface(Kido.condBold);
		text.setTextSize(Kido.px(30));
		text.setColor(Kido.INK);
		canvas.drawText("AUDIO VISUALIZER", Kido.px(250), Kido.px(408), text);
		text.setTypeface(Kido.mono);
		text.setTextSize(Kido.px(20));
		text.setColor(Kido.DIM);
		canvas.drawText("RADIO INPUT  //  LIVE SPECTRUM", Kido.px(120), Kido.px(448), text);
		canvas.drawText("LOW", Kido.px(120), Kido.px(886), text);
		canvas.drawText("MID", Kido.px(920), Kido.px(886), text);
		canvas.drawText("HIGH", Kido.px(1710), Kido.px(886), text);

		final int count = LEVELS.length;
		final float left = Kido.px(132);
		final float step = Kido.px(26.4f);
		final float barWidth = Kido.px(15);
		final float baseline = Kido.px(820);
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
		paint.setColor(0x5535E879);
		paint.setStrokeWidth(Kido.px(1));
		canvas.drawLine(Kido.px(120), Kido.px(924), Kido.px(1800), Kido.px(924), paint);

		text.setTypeface(Kido.mono);
		text.setTextSize(Kido.px(20));
		text.setColor(Kido.DIM);
		canvas.drawText("KIDO  /  FREQUENCY DOMAIN", Kido.px(120), Kido.px(978), text);
		text.setTextAlign(Paint.Align.RIGHT);
		canvas.drawText("64 BANDS     SOURCE // KIDO RADIO", Kido.px(1800), Kido.px(978), text);
		text.setTextAlign(Paint.Align.LEFT);
	}
}
