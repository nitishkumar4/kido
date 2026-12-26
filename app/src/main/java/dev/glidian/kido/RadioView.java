package dev.glidian.kido;

import android.animation.ValueAnimator;
import android.app.AlertDialog;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Handler;
import android.text.InputType;
import android.text.TextUtils;
import android.text.TextPaint;
import android.util.Log;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Random;

/** Five fixed radio station slots, rendered as a normal Kido board page. */
public final class RadioView extends FrameLayout {
	private static final int PANEL = Kido.PANEL;
	private static final int CREAM = Kido.CREAM;
	private static final int MAX_ARTIST_LENGTH = 50;

	interface StatusListener {
		void onStatus(String kanji, String english, String left, String right, int color);
	}

	private static final class Station {
		final String name;
		final String url;

		Station(String name, String url) {
			this.name = name == null ? "" : name;
			this.url = url == null ? "" : url;
		}

		boolean isEmpty() {
			return url.isEmpty();
		}
	}

	private final List<Station> stations = new ArrayList<>(5);
	private final RadioPanelView[] slots = new RadioPanelView[5];
	private final TextView infoName;
	private final TextView infoState;
	private final TextView infoDetail;
	private final Handler meterHandler = new Handler();
	private final Random meterRandom = new Random();
	private final PillsView leftMeter;
	private final PillsView rightMeter;
	private StatusListener statusListener;
	private Runnable sectionFocusListener;
	private int selected = 0;
	private String playingName = "";
	private String playingUrl = "";
	private String playbackState = "STOPPED";
	private String trackTitle = "";
	private String artistName = "";
	private boolean receiverRegistered;

	private final BroadcastReceiver stateReceiver = new BroadcastReceiver() {
		@Override
		public void onReceive(Context context, Intent intent) {
			String nextState = value(intent.getStringExtra("state"));
			if (nextState.isEmpty()) nextState = "STOPPED";
			boolean becamePlaying = !"PLAYING".equals(playbackState)
					&& "PLAYING".equals(nextState);
			playingName = value(intent.getStringExtra(RadioService.EXTRA_NAME));
			playingUrl = value(intent.getStringExtra(RadioService.EXTRA_URL));
			playbackState = nextState;
			trackTitle = value(intent.getStringExtra(RadioService.EXTRA_TRACK_TITLE));
			artistName = value(intent.getStringExtra(RadioService.EXTRA_ARTIST));
			refreshInfo();
			if (becamePlaying) {
				post(() -> {
					if (getContext() instanceof KidoActivity) {
						KidoActivity activity = (KidoActivity) getContext();
						if (activity.prefs.getBoolean("nowplaying", false)) activity.nowPlaying.start();
					}
				});
			}
		}
	};

	public RadioView(Context context) {
		super(context);
		long creationStartedNs = System.nanoTime();
		long checkpointNs = creationStartedNs;
		setFocusable(false);
		setClipChildren(false);
		setClipToPadding(false);
		loadStations();
		long nowNs = System.nanoTime();
		Log.d("KidoRadio", "loadStations: " + ((nowNs - checkpointNs) / 1_000_000.0) + " ms");
		checkpointNs = nowNs;

		int left = 122;
		int top = 452;
		int width = 316;
		int gap = 24;
		for (int i = 0; i < 5; i++) {
			final int index = i;
			RadioPanelView slot = new RadioPanelView(context, i + 1);
			slot.setFocusable(true);
			slot.setClickable(true);
			slot.setOnClickListener(v -> activateSlot(index));
			slot.setOnKeyListener((v, key, event) -> {
				if (key == KeyEvent.KEYCODE_MENU && event.getAction() == KeyEvent.ACTION_DOWN
						&& event.getRepeatCount() == 0) {
					editStation(index);
					return true;
				}
				return false;
			});
			slot.setOnLongClickListener(v -> {
				editStation(index);
				return true;
			});
			slot.setOnFocusChangeListener((v, focused) -> {
				slot.setFocused(focused);
				v.animate().translationY(focused ? -Kido.px(12) : 0)
						.setDuration(300).setInterpolator(new android.view.animation.PathInterpolator(
								0.77f, 0f, 0.18f, 1f)).start();
				if (focused) {
					selected = index;
					refreshInfo();
					if (sectionFocusListener != null) sectionFocusListener.run();
				}
			});
			FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(
					Kido.px(width), Kido.px(330));
			params.leftMargin = Kido.px(left + i * (width + gap));
			params.topMargin = Kido.px(top);
			addView(slot, params);
			slots[i] = slot;
			updateSlot(i);
		}
		nowNs = System.nanoTime();
		Log.d("KidoRadio", "station panels (5): " + ((nowNs - checkpointNs) / 1_000_000.0) + " ms");
		checkpointNs = nowNs;

		LinearLayout strip = new LinearLayout(context);
		strip.setOrientation(LinearLayout.HORIZONTAL);
		strip.setGravity(Gravity.CENTER_VERTICAL);
		strip.setBackground(panel(false));
		strip.setPadding(Kido.px(28), 0, Kido.px(28), 0);
		infoName = text("", Kido.mono, 25, Kido.INK);
		infoName.setSingleLine(true);
		infoName.setEllipsize(TextUtils.TruncateAt.END);
		strip.addView(infoName, new LinearLayout.LayoutParams(0, -2, 1f));
		infoState = text("OK ", Kido.mono, 25, Kido.DIM);
		strip.addView(infoState);
		infoDetail = text("SWITCH CHANNEL", Kido.mono, 25, Kido.INK);
		infoDetail.setSingleLine(true);
		infoDetail.setGravity(Gravity.END);
		infoDetail.setEllipsize(TextUtils.TruncateAt.MARQUEE);
		infoDetail.setMarqueeRepeatLimit(-1);
		infoDetail.setSelected(true);
		strip.addView(infoDetail);

		FrameLayout.LayoutParams infoParams = new FrameLayout.LayoutParams(
				Kido.px(1676), Kido.px(74));
		infoParams.leftMargin = Kido.px(122);
		infoParams.topMargin = Kido.px(830);
		addView(strip, infoParams);

		TextView mainHint = text("▶  主要  MAIN", Kido.condBold, 26, Kido.DIM);
		mainHint.setLetterSpacing(0.14f);
		mainHint.setGravity(Gravity.END);
		place(this, mainHint, 1300, 952, 500, -1);

		leftMeter = new PillsView(context, 10, true);
		leftMeter.setScaleX(-1f);
		place(this, leftMeter, 500, 960, 440, 24);

		rightMeter = new PillsView(context, 10, true);
		place(this, rightMeter, 960, 960, 440, 24);
		nowNs = System.nanoTime();
		Log.d("KidoRadio", "info strip + hints + meters: " + ((nowNs - checkpointNs) / 1_000_000.0) + " ms");
		checkpointNs = nowNs;

		setOnKeyListener((v, key, event) -> false);
		IntentFilter filter = new IntentFilter(RadioService.ACTION_STATE);
		if (Build.VERSION.SDK_INT >= 33) {
			context.registerReceiver(stateReceiver, filter, Context.RECEIVER_NOT_EXPORTED);
		} else {
			context.registerReceiver(stateReceiver, filter);
		}
		receiverRegistered = true;
		Intent query = new Intent(context, RadioService.class)
				.setAction(RadioService.ACTION_QUERY);
		context.startService(query);
		refreshInfo();
		nowNs = System.nanoTime();
		Log.d("KidoRadio", "receiver + query + refresh: " + ((nowNs - checkpointNs) / 1_000_000.0) + " ms");
		Log.d("KidoRadio", "RadioView created in "
				+ ((nowNs - creationStartedNs) / 1_000_000.0) + " ms");
	}

	void setStatusListener(StatusListener listener) {
		statusListener = listener;
		refreshInfo();
	}

	void setOnSectionFocusListener(Runnable listener) {
		sectionFocusListener = listener;
	}

	View getFirstSlot() {
		return slots[0];
	}

	View getSlot(int index) {
		return index >= 0 && index < slots.length ? slots[index] : null;
	}

	void requestInitialFocus() {
		if (slots[selected] != null) slots[selected].requestFocus();
	}

	void focusFirst() {
		slots[0].requestFocus();
	}

	private void loadStations() {
		android.content.SharedPreferences prefs = getContext()
				.getSharedPreferences("kido_radio", Context.MODE_PRIVATE);
		for (int i = 0; i < 5; i++) {
			stations.add(new Station(prefs.getString("name_" + i, ""),
					prefs.getString("url_" + i, "")));
		}
	}

	private boolean isPlayingStation(int index) {
		Station station = stations.get(index);
		return !station.isEmpty() && playingUrl.equals(station.url)
				&& playbackState.equals("PLAYING");
	}

	private void updateSlot(int index) {
		Station station = stations.get(index);
		boolean buffering = !station.isEmpty() && playingUrl.equals(station.url)
				&& playbackState.equals("BUFFERING");
		boolean playing = !station.isEmpty() && playingUrl.equals(station.url)
				&& playbackState.equals("PLAYING");
		slots[index].setStation(station.name, station.isEmpty(), playing, buffering);
	}

	private void activateSlot(int index) {
		selected = index;
		Station station = stations.get(index);
		if (station.isEmpty()) {
			editStation(index);
			return;
		}
		if (playingUrl.equals(station.url)) {
			Intent command = new Intent(getContext(), RadioService.class)
					.setAction(playbackState.equals("PLAYING")
							? RadioService.ACTION_PAUSE : RadioService.ACTION_PLAY)
					.putExtra(RadioService.EXTRA_NAME, station.name)
					.putExtra(RadioService.EXTRA_URL, station.url);
			startPlaybackCommand(command);
		} else {
			Intent command = new Intent(getContext(), RadioService.class)
					.setAction(RadioService.ACTION_PLAY)
					.putExtra(RadioService.EXTRA_NAME, station.name)
					.putExtra(RadioService.EXTRA_URL, station.url);
			startPlaybackCommand(command);
		}
		refreshInfo();
	}

	private void startPlaybackCommand(Intent command) {
		if (Build.VERSION.SDK_INT >= 26) getContext().startForegroundService(command);
		else getContext().startService(command);
	}

	private void editStation(int index) {
		LinearLayout fields = new LinearLayout(getContext());
		fields.setOrientation(LinearLayout.VERTICAL);
		fields.setPadding(Kido.px(20), Kido.px(12), Kido.px(20), Kido.px(4));
		EditText name = new EditText(getContext());
		name.setSingleLine(true);
		name.setHint("Station name");
		name.setText(stations.get(index).name);
		EditText url = new EditText(getContext());
		url.setSingleLine(true);
		url.setHint("https://.../stream");
		url.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
		url.setText(stations.get(index).url);
		fields.addView(name);
		fields.addView(url);

		AlertDialog.Builder builder = new AlertDialog.Builder(getContext())
				.setTitle("ADD RADIO STATION")
				.setView(fields)
				.setPositiveButton("SAVE", (dialog, which) -> {
					String stationName = name.getText().toString().trim();
					String stationUrl = url.getText().toString().trim();
					if (stationName.isEmpty() || !(stationUrl.startsWith("http://")
							|| stationUrl.startsWith("https://"))) {
						new AlertDialog.Builder(getContext())
								.setMessage("Enter a station name and a valid HTTP/HTTPS stream URL.")
								.setPositiveButton("OK", null).show();
						return;
					}
					stations.set(index, new Station(stationName, stationUrl));
					getContext().getSharedPreferences("kido_radio", Context.MODE_PRIVATE).edit()
							.putString("name_" + index, stationName)
							.putString("url_" + index, stationUrl).apply();
					selected = index;
					updateSlot(index);
					refreshInfo();
					slots[index].requestFocus();
				})
				.setNegativeButton("CANCEL", null);
		if (!stations.get(index).isEmpty()) {
			builder.setNeutralButton("REMOVE", (dialog, which) -> {
				String oldUrl = stations.get(index).url;
				stations.set(index, new Station("", ""));
				getContext().getSharedPreferences("kido_radio", Context.MODE_PRIVATE).edit()
						.remove("name_" + index).remove("url_" + index).apply();
				if (playingUrl.equals(oldUrl)) {
					getContext().startService(new Intent(getContext(), RadioService.class)
							.setAction(RadioService.ACTION_STOP));
				}
				updateSlot(index);
				refreshInfo();
				slots[index].requestFocus();
			});
		}
		builder.show();
	}

	private final Runnable meterTick = new Runnable() {
		@Override
		public void run() {
			if (!"PLAYING".equals(playbackState) || !isAttachedToWindow()) {
				leftMeter.setLevel(0f);
				rightMeter.setLevel(0f);
				return;
			}
			float level = 0.25f + meterRandom.nextFloat() * 0.75f;
			leftMeter.setLevel(level);
			rightMeter.setLevel(level);
			meterHandler.postDelayed(this, 160);
		}
	};

	private void refreshInfo() {
		if (infoName == null) return;
		Station station = stations.get(Math.max(0, Math.min(selected, 4)));
		String artist = artistName;
		String title = trackTitle;
		android.text.SpannableStringBuilder message = new android.text.SpannableStringBuilder();
		appendInfoPart(message, "FM ", Kido.DIM);
		int playingStation = -1;
		if (!playingUrl.isEmpty()) {
			for (int i = 0; i < stations.size(); i++) {
				if (playingUrl.equals(stations.get(i).url)) {
					playingStation = i + 1;
					break;
				}
			}
		}
		appendInfoPart(message, playingStation < 0 ? "--"
				: String.format(Locale.ROOT, "%02d", playingStation), Kido.CREAM);
		appendInfoPart(message, "   TRACK ", Kido.DIM);
		appendInfoPart(message, (title.isEmpty() ? "SIGNAL NULL" : title)
				.toUpperCase(Locale.ROOT), Kido.GREEN);
		appendInfoPart(message, "   ARTIST ", Kido.DIM);
		String artistText = (artist.isEmpty() ? "SOURCE UNRESOLVED" : artist)
				.toUpperCase(Locale.ROOT);
		if (artistText.length() > MAX_ARTIST_LENGTH) {
			artistText = artistText.substring(0, MAX_ARTIST_LENGTH).trim() + "..";
		}
		appendInfoPart(message, artistText, Kido.CREAM);
		infoName.setText(message);
		infoState.setText("OK ");
		infoDetail.setText("SWITCH CHANNEL");
		for (int i = 0; i < 5; i++) updateSlot(i);
		meterHandler.removeCallbacks(meterTick);
		if ("PLAYING".equals(playbackState)) meterHandler.post(meterTick);
		else {
			leftMeter.setLevel(0f);
			rightMeter.setLevel(0f);
		}
		if (statusListener != null) {
			String left = station.isEmpty() ? "NO CHANNEL CONFIGURED"
					: "FM " + String.format(Locale.ROOT, "%02d", selected + 1);
			String right = playbackState.toUpperCase(Locale.ROOT);
			statusListener.onStatus("放送", "RADIO NETWORK", left, right, Kido.GREEN);
		}
	}

	private void appendInfoPart(android.text.SpannableStringBuilder target, String value, int color) {
		int start = target.length();
		target.append(value);
		target.setSpan(new android.text.style.ForegroundColorSpan(color), start, target.length(),
				android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
	}

	private static String value(String text) {
		return text == null ? "" : text;
	}

	/** A complete station tile rendered in one Canvas pass. */
	private static final class RadioPanelView extends View {
		private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
		private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
		private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
		private final TextPaint measureText = new TextPaint(Paint.ANTI_ALIAS_FLAG);
		private final Paint iconFill = new Paint(Paint.ANTI_ALIAS_FLAG);
		private final Path path = new Path();
		private final int number;
		private String stationName = "";
		private boolean empty = true;
		private boolean playing;
		private boolean buffering;
		private boolean focused;
		private float bufferAngle;
		private int lastBufferFrame = -1;
		private ValueAnimator bufferAnimator;

		RadioPanelView(Context context, int number) {
			super(context);
			this.number = number;
			stroke.setStyle(Paint.Style.STROKE);
			stroke.setStrokeJoin(Paint.Join.ROUND);
			stroke.setStrokeCap(Paint.Cap.ROUND);
			text.setTypeface(Kido.condBold);
			text.setTextAlign(Paint.Align.LEFT);
			iconFill.setStyle(Paint.Style.FILL);
		}

		void setStation(String name, boolean empty, boolean playing, boolean buffering) {
			this.stationName = empty ? "" : name.toUpperCase(Locale.ROOT);
			this.empty = empty;
			this.playing = playing;
			if (this.buffering != buffering) {
				this.buffering = buffering;
				if (buffering && isShown()) startBufferAnimation();
				else stopBufferAnimation();
			}
			invalidate();
		}

		void setFocused(boolean focused) {
			this.focused = focused;
			invalidate();
		}

		private int foreground() {
			return focused ? 0xFF021A0A : Kido.CREAM;
		}

		private void drawText(Canvas canvas, String value, Typeface face, float size,
				int color, float x, float top, Paint.Align align, boolean glow) {
			text.setTypeface(face);
			text.setTextSize(Kido.px(size));
			text.setTextAlign(align);
			text.setColor(color);
			text.clearShadowLayer();
			if (glow) text.setShadowLayer(Kido.px(3), 0f, 0f, Kido.GREEN);
			Paint.FontMetrics metrics = text.getFontMetrics();
			float baseline = Kido.px(top) - metrics.ascent;
			if (align == Paint.Align.CENTER) {
				baseline = Kido.px(top) + (Kido.px(88) - (metrics.descent - metrics.ascent)) / 2f
						- metrics.ascent;
			}
			canvas.drawText(value, Kido.px(x), baseline, text);
			text.clearShadowLayer();
		}

		@Override
		protected void onDraw(Canvas canvas) {
			super.onDraw(canvas);
			float w = getWidth();
			float h = getHeight();
			float panelWidth = Kido.px(316);
			float panelHeight = Kido.px(330);
			fill.setStyle(Paint.Style.FILL);
			fill.setColor(focused ? Kido.GREEN : PANEL);
			canvas.drawRect(0, 0, w, h, fill);
			stroke.setColor(focused ? Kido.FOCUS_RIM : Kido.LINE);
			stroke.setStrokeWidth(Kido.px(focused ? 3 : 2));
			canvas.drawRect(stroke.getStrokeWidth() / 2f, stroke.getStrokeWidth() / 2f,
					w - stroke.getStrokeWidth() / 2f, h - stroke.getStrokeWidth() / 2f, stroke);

			int numberColor = focused ? Kido.DARK_TEXT : Kido.GREEN;
			drawText(canvas, String.format(Locale.ROOT, "%02d", number), Kido.condBold,
					66, numberColor, 22, 18, Paint.Align.LEFT, !focused);

			int foreground = foreground();
			if (buffering) {
				drawBufferGlyph(canvas, panelWidth - Kido.px(56), Kido.px(52), foreground);
			} else {
				String mark = empty ? "+" : playing ? "Ⅱ" : "▶";
				drawText(canvas, mark, Kido.mincho, 64,
						focused ? 0xFF021A0A : Kido.AMBER,
						panelWidth - Kido.px(56), Kido.px(8), Paint.Align.CENTER, false);
			}
			measureText.setTypeface(Kido.condBold);
			measureText.setTextSize(Kido.px(30));
			String displayName = empty ? "EMPTY SLOT" : TextUtils.ellipsize(
					stationName, measureText, Kido.px(268), TextUtils.TruncateAt.END).toString();
			drawText(canvas, displayName, Kido.condBold,
					30, foreground, 24, 90, Paint.Align.LEFT, false);
			drawRadioGlyph(canvas, Kido.px(24), Kido.px(158),
					Kido.px(268), Kido.px(114),
					focused ? 0xFF021A0A : playing ? Kido.RED : Kido.AMBER);
			drawText(canvas, empty ? "UNASSIGNED" : "FM " +
					String.format(Locale.ROOT, "%02d", number), Kido.mono,
					21, focused ? 0xFF021A0A : Kido.DIM, 24, 288, Paint.Align.LEFT, false);
			drawText(canvas, empty ? "SETUP" : "STREAM", Kido.mono,
					21, focused ? 0xFF021A0A : Kido.DIM,
					292, 288, Paint.Align.RIGHT, false);
		}

		private void drawRadioGlyph(Canvas canvas, float x, float y, float width, float height, int color) {
			float scale = Math.min(width / 200f, height / 110f);
			canvas.save();
			canvas.translate(x + (width - 200 * scale) / 2f,
					y + (height - 110 * scale) / 2f);
			canvas.scale(scale, scale);
			stroke.setColor(color);
			stroke.setStrokeWidth(4);
			stroke.setStyle(Paint.Style.STROKE);
			path.reset();
			path.moveTo(48, 34);
			path.lineTo(152, 34);
			path.lineTo(164, 48);
			path.lineTo(164, 96);
			path.lineTo(36, 96);
			path.lineTo(36, 48);
			path.close();
			canvas.drawPath(path, stroke);
			path.reset();
			path.moveTo(72, 32);
			path.lineTo(104, 8);
			path.lineTo(148, 8);
			canvas.drawPath(path, stroke);
			canvas.drawCircle(76, 65, 19, stroke);
			iconFill.setColor(color);
			canvas.drawCircle(76, 65, 5, iconFill);
			canvas.drawRoundRect(112, 53, 150, 59, 2, 2, iconFill);
			canvas.drawRoundRect(112, 67, 150, 73, 2, 2, iconFill);
			canvas.drawCircle(148, 84, 3, iconFill);
			canvas.restore();
		}

		private void drawBufferGlyph(Canvas canvas, float cx, float cy, int color) {
			stroke.setColor(color);
			stroke.setStrokeWidth(Kido.px(3));
			stroke.setStyle(Paint.Style.STROKE);
			float drift = Kido.px(5);
			double radians = Math.toRadians(bufferAngle);
			float x = cx + (float) Math.cos(radians) * drift;
			float y = cy + (float) Math.sin(radians) * drift;
			float lens = Kido.px(13);
			canvas.drawCircle(x - Kido.px(2), y - Kido.px(3), lens, stroke);
			canvas.drawLine(x + lens * 0.68f, y + lens * 0.68f,
					x + Kido.px(22), y + Kido.px(22), stroke);
		}

		private void startBufferAnimation() {
			if (bufferAnimator != null && bufferAnimator.isRunning()) return;
			bufferAnimator = ValueAnimator.ofFloat(0f, 360f);
			bufferAnimator.setDuration(900);
			bufferAnimator.setRepeatCount(ValueAnimator.INFINITE);
			bufferAnimator.setInterpolator(new android.view.animation.LinearInterpolator());
			bufferAnimator.addUpdateListener(value -> {
				int frame = Math.min(10, (int) (value.getAnimatedFraction() * 11));
				if (frame == lastBufferFrame) return;
				lastBufferFrame = frame;
				bufferAngle = frame * (360f / 11f);
				invalidate();
			});
			bufferAnimator.start();
		}

		private void stopBufferAnimation() {
			if (bufferAnimator != null) {
				bufferAnimator.cancel();
				bufferAnimator = null;
			}
			bufferAngle = 0f;
			lastBufferFrame = -1;
			invalidate();
		}

		@Override
		protected void onVisibilityChanged(View changedView, int visibility) {
			super.onVisibilityChanged(changedView, visibility);
			if (visibility == VISIBLE && buffering && isShown()) startBufferAnimation();
			else stopBufferAnimation();
		}

		@Override
		protected void onAttachedToWindow() {
			super.onAttachedToWindow();
			if (buffering) startBufferAnimation();
		}

		@Override
		protected void onDetachedFromWindow() {
			stopBufferAnimation();
			super.onDetachedFromWindow();
		}
	}

	private GradientDrawable panel(boolean focused) {
		GradientDrawable drawable = new GradientDrawable();
		drawable.setColor(focused ? Kido.GREEN : PANEL);
		drawable.setCornerRadius(0);
		drawable.setStroke(Kido.px(focused ? 3 : 2),
				focused ? Kido.FOCUS_RIM : Kido.LINE);
		return drawable;
	}

	private TextView text(String value, Typeface face, int size, int color) {
		TextView view = new TextView(getContext());
		view.setText(value);
		view.setTypeface(face);
		view.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, Kido.px(size));
		view.setTextColor(color);
		view.setIncludeFontPadding(false);
		return view;
	}

	private void place(FrameLayout parent, View view, int x, int y, int width, int height) {
		FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(
				width < 0 ? width : Kido.px(width),
				height < 0 ? height : Kido.px(height));
		params.leftMargin = Kido.px(x);
		params.topMargin = Kido.px(y);
		parent.addView(view, params);
	}

	@Override
	protected void onAttachedToWindow() {
		super.onAttachedToWindow();
		if ("PLAYING".equals(playbackState)) meterHandler.post(meterTick);
	}

	@Override
	protected void onDetachedFromWindow() {
		meterHandler.removeCallbacks(meterTick);
		if (receiverRegistered) {
			try {
				getContext().unregisterReceiver(stateReceiver);
			} catch (IllegalArgumentException ignored) {
			}
			receiverRegistered = false;
		}
		super.onDetachedFromWindow();
	}
}
