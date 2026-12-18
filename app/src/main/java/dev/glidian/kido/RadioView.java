package dev.glidian.kido;

import android.app.AlertDialog;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Typeface;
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

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Five fixed radio station slots, rendered as a normal Kido board page. */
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

	private final List<Station> stations = new ArrayList<>(5);
	private final FrameLayout[] slots = new FrameLayout[5];
	private final TextView[] slotNames = new TextView[5];
	private final TextView[] slotMarks = new TextView[5];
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
			refreshInfo();
		}
	};

	public RadioView(Context context) {
		super(context);
		setFocusable(false);
		setClipChildren(false);
		setClipToPadding(false);
		loadStations();

		int left = 122;
		int top = 452;
		int width = 316;
		int gap = 24;
		for (int i = 0; i < 5; i++) {
			final int index = i;
			FrameLayout slot = new FrameLayout(context);
			slot.setId(View.generateViewId());
			slot.setFocusable(true);
			slot.setClickable(true);
			GradientDrawable background = panel(false);
			slot.setBackground(background);

			TextView number = text(String.format(Locale.ROOT, "%02d", i + 1),
					Kido.condBold, 66, GREEN);
			place(slot, number, 22, 20, 100, 76);

			TextView mark = text("", Kido.mincho, 76, Kido.AMBER);
			mark.setGravity(Gravity.CENTER);
			place(slot, mark, width - 112, 14, 86, 92);
			slotMarks[i] = mark;

			TextView name = text("", Kido.condBold, 27, CREAM);
			name.setSingleLine(true);
			name.setEllipsize(TextUtils.TruncateAt.END);
			place(slot, name, 22, 142, width - 44, 44);
			slotNames[i] = name;

			TextView url = text("", Kido.mono, 15, DIM);
			url.setSingleLine(true);
			url.setEllipsize(TextUtils.TruncateAt.MIDDLE);
			place(slot, url, 22, 198, width - 44, 30);

			TextView action = text("", Kido.mono, 17, GREEN);
			place(slot, action, 22, 258, width - 44, 30);

			slot.setTag(new TextView[]{number, url, action});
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
				background.setColor(focused ? Kido.GREEN : PANEL);
				background.setStroke(Kido.px(focused ? 3 : 2),
						focused ? Kido.FOCUS_RIM : Kido.LINE);
				int foreground = focused ? 0xFF021A0A : CREAM;
				number.setTextColor(focused ? 0xFF021A0A : GREEN);
				mark.setTextColor(focused ? 0xFF021A0A : Kido.AMBER);
				name.setTextColor(foreground);
				url.setTextColor(focused ? 0xFF31513A : DIM);
				action.setTextColor(focused ? 0xFF021A0A : GREEN);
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

		LinearLayout strip = new LinearLayout(context);
		strip.setOrientation(LinearLayout.HORIZONTAL);
		strip.setGravity(Gravity.CENTER_VERTICAL);
		strip.setBackground(panel(false));
		strip.setPadding(Kido.px(28), 0, Kido.px(28), 0);
		infoName = text("", Kido.mono, 25, Kido.INK);
		infoName.setSingleLine(true);
		infoName.setEllipsize(TextUtils.TruncateAt.MARQUEE);
		infoName.setMarqueeRepeatLimit(-1);
		infoName.setSelected(true);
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

		TextView previousHint = text("◀ 事象  CALENDAR", Kido.condBold, 26, Kido.DIM);
		previousHint.setShadowLayer(Kido.px(3), 0, 0, Kido.withAlpha(Kido.DIM, 0.14f));
		place(this, previousHint, 122, 966, -1, 34);
		TextView controlHint = text("OK  PLAY / PAUSE       MENU  EDIT STATION",
				Kido.mono, 20, Kido.DIM);
		controlHint.setGravity(Gravity.CENTER_HORIZONTAL);
		controlHint.setShadowLayer(Kido.px(3), 0, 0, Kido.withAlpha(Kido.DIM, 0.08f));
		place(this, controlHint, 560, 970, 800, 34);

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

	private void loadStations() {
		android.content.SharedPreferences prefs = getContext()
				.getSharedPreferences("kido_radio", Context.MODE_PRIVATE);
		for (int i = 0; i < 5; i++) {
			stations.add(new Station(prefs.getString("name_" + i, ""),
					prefs.getString("url_" + i, "")));
		}
	}

	private void updateSlot(int index) {
		Station station = stations.get(index);
		TextView[] labels = (TextView[]) slots[index].getTag();
		slotNames[index].setText(station.isEmpty() ? "EMPTY SLOT"
				: station.name.toUpperCase(Locale.ROOT));
		slotMarks[index].setText(station.isEmpty() ? "+" :
				(playingUrl.equals(station.url) && playbackState.equals("PLAYING") ? "Ⅱ" : "▶"));
		labels[1].setText(station.isEmpty() ? "NO STREAM CONFIGURED" : station.url);
		labels[2].setText(station.isEmpty() ? "OK  //  ADD STATION" : "OK  //  PLAY / PAUSE");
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
		Station station = stations.get(Math.max(0, Math.min(selected, 4)));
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
		appendInfoPart(message, "   TITLE ", Kido.DIM);
		appendInfoPart(message, title.isEmpty() ? "AWAITING TRACK INFO" : title, Kido.GREEN);
		appendInfoPart(message, "   ARTIST ", Kido.DIM);
		appendInfoPart(message, artist.isEmpty() ? "—" : artist, Kido.CREAM);
		infoName.setText(message);
		infoState.setText("OK ");
		infoDetail.setText("SWITCH CHANNEL");
		for (int i = 0; i < 5; i++) updateSlot(i);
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
