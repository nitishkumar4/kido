package dev.glidian.kido;

import android.app.AlertDialog;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Typeface;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.text.InputType;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Random;

/** Eight radio station slots surrounding a central now-playing panel. */
public final class RadioView extends FrameLayout {
	private static final int PANEL = Kido.PANEL;
	private static final int CREAM = Kido.CREAM;
	private static final int DIM = Kido.DIM;
	private static final int GREEN = Kido.GREEN;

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

	private final List<Station> stations = new ArrayList<>(8);
	private final FrameLayout[] slots = new FrameLayout[8];
	private final TextView[] slotMarks = new TextView[8];
	private final TextView[] slotNames = new TextView[8];
	private final TextView centerArt;
	private final TextView centerName;
	private final VerticalPillsView leftMeter;
	private final VerticalPillsView rightMeter;
	private boolean meterRunning;
	private final Random meterRandom = new Random();
	private final Runnable meterTick = new Runnable() {
		@Override
		public void run() {
			if (!meterRunning) return;
			float level = 0.35f + meterRandom.nextFloat() * 0.6f;
			leftMeter.setLevel(level);
			rightMeter.setLevel(level);
			postDelayed(this, 160);
		}
	};
	private final TextView infoName;
	private final TextView infoState;
	private final TextView infoDetail;
	private StatusListener statusListener;
	private Runnable sectionFocusListener;
	private int selected = 0;
	private String playingName = "";
	private String playingUrl = "";
	private String playbackState = "STOPPED";
	private String songTitle = "";
	private boolean receiverRegistered;

	private final BroadcastReceiver stateReceiver = new BroadcastReceiver() {
		@Override
		public void onReceive(Context context, Intent intent) {
			playingName = value(intent.getStringExtra(RadioPlaybackService.EXTRA_NAME));
			playingUrl = value(intent.getStringExtra(RadioPlaybackService.EXTRA_URL));
			playbackState = value(intent.getStringExtra("state"));
			songTitle = value(intent.getStringExtra(RadioPlaybackService.EXTRA_TITLE));
			if (playbackState.isEmpty()) playbackState = "STOPPED";
			setMeterRunning(playbackState.equals("PLAYING"));
			refreshInfo();
		}
	};

	public RadioView(Context context) {
		super(context);
		setFocusable(false);
		setClipChildren(false);
		setClipToPadding(false);
		loadStations();

		final int panelWidth = 320;
		final int panelHeight = 90;
		final int panelGap = 14;
		final int top = 452;
		final int leftX = 122;
		final int centerX = 472;
		final int rightX = 1478;

		for (int i = 0; i < 8; i++) {
			final int index = i;
			FrameLayout slot = new FrameLayout(context);
			slot.setId(View.generateViewId());
			slot.setFocusable(true);
			slot.setClickable(true);
			GradientDrawable background = panel(false);
			slot.setBackground(background);

			View accent = new View(context);
			accent.setBackgroundColor(Kido.withAlpha(Kido.GREEN, 0.65f));
			place(slot, accent, 0, 0, 4, panelHeight);

			TextView number = text(String.format(Locale.ROOT, "%02d", i + 1),
					Kido.mono, 19, Kido.DIM);
			place(slot, number, 20, 10, 70, 24);

			TextView name = text("", Kido.condBold, 29, Kido.CREAM);
			name.setSingleLine(true);
			name.setEllipsize(TextUtils.TruncateAt.END);
			place(slot, name, 20, 39, 238, 34);
			slotNames[i] = name;

			TextView mark = text("+", Kido.mincho, 46, Kido.AMBER);
			mark.setGravity(Gravity.CENTER);
			place(slot, mark, 264, 12, 42, 64);
			slotMarks[i] = mark;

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
				background.setColor(focused ? Kido.LIME : PANEL);
				background.setStroke(Kido.px(focused ? 3 : 1),
						focused ? Kido.FOCUS_RIM : Kido.LINE);
				accent.setBackgroundColor(focused ? Kido.DARK_TEXT
						: Kido.withAlpha(Kido.GREEN, 0.65f));
				number.setTextColor(focused ? Kido.DARK_TEXT : Kido.DIM);
				name.setTextColor(focused ? Kido.DARK_TEXT : Kido.CREAM);
				mark.setTextColor(focused ? Kido.DARK_TEXT : Kido.AMBER);
				if (focused) {
					selected = index;
					refreshInfo();
					if (sectionFocusListener != null) sectionFocusListener.run();
				}
			});

			int x = i < 4 ? leftX : rightX;
			int row = i % 4;
			FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(
					Kido.px(panelWidth), Kido.px(panelHeight));
			params.leftMargin = Kido.px(x);
			params.topMargin = Kido.px(top + row * (panelHeight + panelGap));
			addView(slot, params);
			slots[i] = slot;
			updateSlot(i);
		}

		FrameLayout center = new FrameLayout(context);
		center.setBackground(panel(false));
		FrameLayout.LayoutParams centerParams = new FrameLayout.LayoutParams(
				Kido.px(976), Kido.px(402));
		centerParams.leftMargin = Kido.px(centerX);
		centerParams.topMargin = Kido.px(top);
		addView(center, centerParams);

		TextView centerHead = text("AUDIO CONTROL  /  FREQUENCY MATRIX",
				Kido.mono, 19, Kido.LIME);
		place(center, centerHead, 28, 16, 600, 26);
		TextView centerStatus = text("FM RECEIVER     08 CHANNELS",
				Kido.mono, 18, Kido.DIM);
		centerStatus.setGravity(Gravity.END);
		place(center, centerStatus, 620, 16, 326, 26);
		View divider = new View(context);
		divider.setBackgroundColor(Kido.LINE);
		place(center, divider, 28, 48, 920, 1);

		centerArt = text(loadAlbumArt(context), Kido.mono, 7, Kido.LIME);
		centerArt.setGravity(Gravity.CENTER);
		centerArt.setIncludeFontPadding(false);
		centerArt.setLineSpacing(0, 0.78f);
		centerArt.setTextScaleX(0.82f);
		centerArt.setMaxLines(36);
		place(center, centerArt, 96, 56, 784, 236);

		leftMeter = new VerticalPillsView(context);
		place(center, leftMeter, 48, 62, 20, 220);
		rightMeter = new VerticalPillsView(context);
		place(center, rightMeter, 908, 62, 20, 220);

		View lowerDivider = new View(context);
		lowerDivider.setBackgroundColor(Kido.LINE);
		place(center, lowerDivider, 28, 306, 920, 1);
		centerName = text("SELECT FREQUENCY", Kido.condBold, 32, CREAM);
		centerName.setGravity(Gravity.CENTER);
		centerName.setSingleLine(true);
		centerName.setEllipsize(TextUtils.TruncateAt.END);
		place(center, centerName, 70, 328, 836, 42);

		LinearLayout strip = new LinearLayout(context);
		strip.setOrientation(LinearLayout.HORIZONTAL);
		strip.setGravity(Gravity.CENTER_VERTICAL);
		strip.setBackground(panel(false));
		strip.setPadding(Kido.px(28), 0, Kido.px(28), 0);
		infoName = text("", Kido.mono, 22, Kido.INK);
		infoName.setSingleLine(true);
		infoName.setEllipsize(TextUtils.TruncateAt.MARQUEE);
		infoName.setMarqueeRepeatLimit(-1);
		infoName.setSelected(true);
		strip.addView(infoName, new LinearLayout.LayoutParams(0, -2, 1f));
		infoState = text("OK ", Kido.mono, 22, Kido.DIM);
		strip.addView(infoState);
		infoDetail = text("SWITCH CHANNEL", Kido.mono, 22, Kido.INK);
		infoDetail.setSingleLine(true);
		infoDetail.setGravity(Gravity.END);
		infoDetail.setEllipsize(TextUtils.TruncateAt.MARQUEE);
		infoDetail.setMarqueeRepeatLimit(-1);
		infoDetail.setSelected(true);
		strip.addView(infoDetail);

		FrameLayout.LayoutParams infoParams = new FrameLayout.LayoutParams(
				Kido.px(1676), Kido.px(70));
		infoParams.leftMargin = Kido.px(122);
		infoParams.topMargin = Kido.px(878);
		addView(strip, infoParams);

		setOnKeyListener((v, key, event) -> false);
		IntentFilter filter = new IntentFilter(RadioPlaybackService.ACTION_STATE);
		if (Build.VERSION.SDK_INT >= 33) {
			context.registerReceiver(stateReceiver, filter, Context.RECEIVER_NOT_EXPORTED);
		} else {
			context.registerReceiver(stateReceiver, filter);
		}
		receiverRegistered = true;
		Intent query = new Intent(context, RadioPlaybackService.class)
				.setAction(RadioPlaybackService.ACTION_QUERY);
		context.startService(query);
		setMeterRunning(playbackState.equals("PLAYING"));
		refreshInfo();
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

	private String loadAlbumArt(Context context) {
		StringBuilder artwork = new StringBuilder();
		try (InputStream input = context.getAssets().open("radio_skull.txt");
				BufferedReader reader = new BufferedReader(
						new InputStreamReader(input, StandardCharsets.UTF_8))) {
			String line;
			while ((line = reader.readLine()) != null) {
				if (artwork.length() > 0) artwork.append('\n');
				artwork.append(line);
			}
		} catch (IOException ignored) {
			return "";
		}
		return artwork.toString();
	}


	private void setMeterRunning(boolean active) {
		if (meterRunning == active) return;
		meterRunning = active;
		removeCallbacks(meterTick);
		if (active) {
			post(meterTick);
		} else {
			leftMeter.setLevel(0f);
			rightMeter.setLevel(0f);
		}
	}

	/** Six-segment vertical version of the HUD's rounded-pill music meter. */
	private static final class VerticalPillsView extends View {
		private static final int[] RAMP = {
				0xFF3BD16F, 0xFF9BE04A, 0xFFFFB21E, 0xFFFF8A00, 0xFFE8231E
		};
		private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
		private final RectF pill = new RectF();
		private float level;

		VerticalPillsView(Context context) {
			super(context);
			setWillNotDraw(false);
		}

		void setLevel(float level) {
			this.level = level;
			invalidate();
		}

		@Override
		protected void onDraw(android.graphics.Canvas canvas) {
			super.onDraw(canvas);
			float pad = getWidth() * 0.18f;
			float gap = getHeight() * 0.012f;
			float width = getWidth() - pad * 2f;
			float height = (getHeight() - gap * 5f) / 6f;
			float radius = Math.min(width, height) * 0.5f;
			for (int i = 0; i < 6; i++) {
				boolean lit = (float) i / 6f < level;
				int color = RAMP[Math.min(RAMP.length - 1, i * RAMP.length / 6)];
				paint.setColor(lit ? color : Kido.withAlpha(Kido.AMBER, 0.1f));
				if (lit) paint.setShadowLayer(width * 0.7f, 0, 0, color);
				else paint.clearShadowLayer();
				float top = i * (height + gap);
				pill.set(pad, top, pad + width, top + height);
				canvas.drawRoundRect(pill, radius, radius, paint);
			}
			paint.clearShadowLayer();
		}
	}

	private void loadStations() {
		android.content.SharedPreferences prefs = getContext()
				.getSharedPreferences("kido_radio", Context.MODE_PRIVATE);
		for (int i = 0; i < 8; i++) {
			stations.add(new Station(prefs.getString("name_" + i, ""),
					prefs.getString("url_" + i, "")));
		}
	}

	private void updateSlot(int index) {
		Station station = stations.get(index);
		slotNames[index].setText(station.name.toUpperCase(Locale.ROOT));
		slotMarks[index].setText(station.isEmpty() ? "+" :
				(playingUrl.equals(station.url) && playbackState.equals("PLAYING") ? "Ⅱ" : "▶"));
		if (index == selected && centerName != null) {
			centerName.setText(station.isEmpty() ? "SELECT FREQUENCY"
					: station.name.toUpperCase(Locale.ROOT));
		}
	}

	private void activateSlot(int index) {
		selected = index;
		Station station = stations.get(index);
		if (station.isEmpty()) {
			editStation(index);
			return;
		}
		if (playingUrl.equals(station.url)) {
			Intent command = new Intent(getContext(), RadioPlaybackService.class)
					.setAction(playbackState.equals("PLAYING")
							? RadioPlaybackService.ACTION_PAUSE : RadioPlaybackService.ACTION_PLAY)
					.putExtra(RadioPlaybackService.EXTRA_NAME, station.name)
					.putExtra(RadioPlaybackService.EXTRA_URL, station.url);
			startPlaybackCommand(command);
		} else {
			Intent command = new Intent(getContext(), RadioPlaybackService.class)
					.setAction(RadioPlaybackService.ACTION_PLAY)
					.putExtra(RadioPlaybackService.EXTRA_NAME, station.name)
					.putExtra(RadioPlaybackService.EXTRA_URL, station.url);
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
					getContext().startService(new Intent(getContext(), RadioPlaybackService.class)
							.setAction(RadioPlaybackService.ACTION_STOP));
				}
				updateSlot(index);
				refreshInfo();
				slots[index].requestFocus();
			});
		}
		builder.show();
	}

	private void refreshInfo() {
		if (infoName == null) return;
		Station station = stations.get(Math.max(0, Math.min(selected, 7)));
		String artist = "";
		String title = songTitle;
		int separator = songTitle.indexOf(" - ");
		int separatorLength = 3;
		if (separator < 0) separator = songTitle.indexOf(" – ");
		if (separator < 0) separator = songTitle.indexOf(" — ");
		if (separator < 0) {
			separator = songTitle.indexOf('-');
			separatorLength = 1;
		}
		if (separator > 0) {
			artist = songTitle.substring(0, separator).trim();
			title = songTitle.substring(separator + separatorLength).trim();
		}
		android.text.SpannableStringBuilder message = new android.text.SpannableStringBuilder();
		appendInfoPart(message, "FM ", Kido.DIM);
		appendInfoPart(message, String.format(Locale.ROOT, "%02d", selected + 1), Kido.CREAM);
		appendInfoPart(message, "   TRACK ", Kido.DIM);
		appendInfoPart(message, (title.isEmpty() ? "SIGNAL NULL" : title)
				.toUpperCase(Locale.ROOT), Kido.GREEN);
		appendInfoPart(message, "   ARTIST ", Kido.DIM);
		appendInfoPart(message, (artist.isEmpty() ? "SOURCE UNRESOLVED" : artist)
				.toUpperCase(Locale.ROOT), Kido.CREAM);
		infoName.setText(message);
		if (centerName != null) {
			centerName.setText(station.isEmpty() ? "SELECT FREQUENCY"
					: station.name.toUpperCase(Locale.ROOT));
		}
		infoState.setText("OK ");
		infoDetail.setText("SWITCH CHANNEL");
		for (int i = 0; i < 8; i++) updateSlot(i);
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
	protected void onDetachedFromWindow() {
		setMeterRunning(false);
		removeCallbacks(meterTick);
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
