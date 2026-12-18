package dev.glidian.kido;

import android.animation.ValueAnimator;
import android.app.AlertDialog;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Typeface;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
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
	private static final int MAX_ARTIST_LENGTH = 24;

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
	private final BufferingGlyphView[] bufferingMarks = new BufferingGlyphView[5];
	private final TextView[] slotBottomLeft = new TextView[5];
	private final TextView[] slotBottomRight = new TextView[5];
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
			place(slot, number, 22, 18, 100, 76);

			TextView mark = text("", Kido.mincho, 64, Kido.AMBER);
			mark.setGravity(Gravity.CENTER);
			place(slot, mark, width - 96, 8, 80, 88);
			slotMarks[i] = mark;

			BufferingGlyphView bufferingMark = new BufferingGlyphView(context);
			bufferingMark.setVisibility(View.GONE);
			place(slot, bufferingMark, width - 96, 8, 80, 88);
			bufferingMarks[i] = bufferingMark;

			TextView name = text("", Kido.condBold, 30, CREAM);
			name.setSingleLine(true);
			name.setEllipsize(TextUtils.TruncateAt.END);
			place(slot, name, 24, 90, width - 48, 42);
			slotNames[i] = name;

			RadioGlyphView radioIcon = new RadioGlyphView(context);
			place(slot, radioIcon, 24, 158, width - 48, 114);

			TextView bottomLeft = text("", Kido.mono, 21, DIM);
			place(slot, bottomLeft, 24, 288, width / 2 - 36, 24);
			slotBottomLeft[i] = bottomLeft;

			TextView bottomRight = text("", Kido.mono, 21, DIM);
			bottomRight.setGravity(Gravity.END);
			place(slot, bottomRight, width / 2, 288, width / 2 - 24, 24);
			slotBottomRight[i] = bottomRight;

			slot.setTag(number);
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
				bufferingMark.setColor(focused ? 0xFF021A0A : Kido.AMBER);
				name.setTextColor(foreground);
				radioIcon.setColor(focused ? 0xFF021A0A : Kido.AMBER);
				bottomLeft.setTextColor(focused ? 0xFF021A0A : DIM);
				bottomRight.setTextColor(focused ? 0xFF021A0A : DIM);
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

		LinearLayout calendarInfo = new LinearLayout(context);
		calendarInfo.setOrientation(LinearLayout.HORIZONTAL);
		calendarInfo.setGravity(Gravity.CENTER_VERTICAL);
		CalendarGlyphView calendarGlyph = new CalendarGlyphView(context);
		calendarInfo.addView(calendarGlyph, new LinearLayout.LayoutParams(
				Kido.px(30), Kido.px(30)));
		TextView calendarKanji = text("暦", Kido.mincho, 30, Kido.AMBER);
		calendarKanji.setGravity(Gravity.CENTER);
		LinearLayout.LayoutParams kanjiParams = new LinearLayout.LayoutParams(
				Kido.px(38), Kido.px(36));
		kanjiParams.leftMargin = Kido.px(10);
		calendarInfo.addView(calendarKanji, kanjiParams);
		LinearLayout calendarLabels = new LinearLayout(context);
		calendarLabels.setOrientation(LinearLayout.VERTICAL);
		calendarLabels.setGravity(Gravity.CENTER_VERTICAL);
		TextView calendarTitle = text("CALENDAR", Kido.condBold, 20, Kido.INK);
		TextView calendarDate = text(java.time.LocalDate.now().format(
				java.time.format.DateTimeFormatter.ofPattern("EEE  dd MMM", Locale.ROOT))
				.toUpperCase(Locale.ROOT), Kido.mono, 16, Kido.DIM);
		calendarLabels.addView(calendarTitle);
		calendarLabels.addView(calendarDate);
		LinearLayout.LayoutParams labelsParams = new LinearLayout.LayoutParams(
				-2, Kido.px(38));
		labelsParams.leftMargin = Kido.px(8);
		calendarInfo.addView(calendarLabels, labelsParams);
		FrameLayout.LayoutParams calendarParams = new FrameLayout.LayoutParams(
				Kido.px(430), Kido.px(40));
		calendarParams.leftMargin = Kido.px(150);
		calendarParams.topMargin = Kido.px(928);
		addView(calendarInfo, calendarParams);

		LinearLayout hints = new LinearLayout(context);
		hints.setOrientation(LinearLayout.HORIZONTAL);
		hints.setGravity(Gravity.CENTER);
		TextView selectHint = text("OK  TUNE", Kido.mono, 21, Kido.DIM);
		TextView editHint = text("MENU  EDIT STATION", Kido.mono, 21, Kido.DIM);
		TextView backHint = text("BACK  RETURN", Kido.mono, 21, Kido.DIM);
		LinearLayout.LayoutParams hintItemParams = new LinearLayout.LayoutParams(-2, -2);
		hints.addView(selectHint, hintItemParams);
		LinearLayout.LayoutParams editParams = new LinearLayout.LayoutParams(-2, -2);
		editParams.leftMargin = Kido.px(64);
		hints.addView(editHint, editParams);
		LinearLayout.LayoutParams backParams = new LinearLayout.LayoutParams(-2, -2);
		backParams.leftMargin = Kido.px(64);
		hints.addView(backHint, backParams);

		FrameLayout.LayoutParams hintParams = new FrameLayout.LayoutParams(
				Kido.px(1676), Kido.px(40));
		hintParams.leftMargin = Kido.px(122);
		hintParams.topMargin = Kido.px(928);
		FrameLayout hintLayer = new FrameLayout(context);
		hintLayer.addView(hints, new FrameLayout.LayoutParams(
				-2, -1, Gravity.CENTER));
		addView(hintLayer, hintParams);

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
		slotNames[index].setText(station.isEmpty() ? "EMPTY SLOT"
				: station.name.toUpperCase(Locale.ROOT));
		boolean buffering = !station.isEmpty() && playingUrl.equals(station.url)
				&& playbackState.equals("BUFFERING");
		slotMarks[index].setVisibility(buffering ? View.GONE : View.VISIBLE);
		bufferingMarks[index].setVisibility(buffering ? View.VISIBLE : View.GONE);
		slotMarks[index].setText(station.isEmpty() ? "+" :
				(playingUrl.equals(station.url) && playbackState.equals("PLAYING") ? "Ⅱ" : "▶"));
		slotBottomLeft[index].setText(station.isEmpty() ? "UNASSIGNED" : "FM " +
				String.format(Locale.ROOT, "%02d", index + 1));
		slotBottomRight[index].setText(station.isEmpty() ? "SETUP" : "STREAM");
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
		appendInfoPart(message, "   TRACK ", Kido.DIM);
		appendInfoPart(message, (title.isEmpty() ? "SIGNAL NULL" : title)
				.toUpperCase(Locale.ROOT), Kido.GREEN);
		appendInfoPart(message, "   ARTIST ", Kido.DIM);
		String artistText = (artist.isEmpty() ? "SOURCE UNRESOLVED" : artist)
				.toUpperCase(Locale.ROOT);
		if (artistText.length() > MAX_ARTIST_LENGTH) {
			artistText = artistText.substring(0, MAX_ARTIST_LENGTH - 3).trim() + "...";
		}
		appendInfoPart(message, artistText, Kido.CREAM);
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

	/** Compact calendar mark used by the shared page footer. */
	private static final class CalendarGlyphView extends View {
		private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

		CalendarGlyphView(Context context) {
			super(context);
			paint.setColor(Kido.DIM);
			paint.setStyle(Paint.Style.STROKE);
			paint.setStrokeWidth(Kido.px(1.8f));
			paint.setStrokeJoin(Paint.Join.ROUND);
		}

		@Override
		protected void onDraw(Canvas canvas) {
			super.onDraw(canvas);
			float sx = getWidth() / 30f;
			float sy = getHeight() / 30f;
			canvas.save();
			canvas.scale(sx, sy);
			canvas.drawRect(3, 6, 27, 27, paint);
			canvas.drawLine(3, 11, 27, 11, paint);
			canvas.drawLine(9, 3, 9, 9, paint);
			canvas.drawLine(21, 3, 21, 9, paint);
			paint.setStyle(Paint.Style.FILL);
			canvas.drawRect(8, 15, 11, 18, paint);
			canvas.drawRect(14, 15, 17, 18, paint);
			canvas.drawRect(20, 15, 23, 18, paint);
			canvas.restore();
		}
	}

	/** Large search glyph with a subtle circular drift while this station buffers. */
	private static final class BufferingGlyphView extends View {
		private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
		private int color = Kido.AMBER;
		private float angle;
		private int lastFrame = -1;
		private ValueAnimator animator;

		BufferingGlyphView(Context context) {
			super(context);
			paint.setStyle(Paint.Style.STROKE);
			paint.setStrokeWidth(Kido.px(3));
			paint.setStrokeCap(Paint.Cap.ROUND);
		}

		void setColor(int value) {
			color = value;
			invalidate();
		}

		@Override
		protected void onVisibilityChanged(View changedView, int visibility) {
			super.onVisibilityChanged(changedView, visibility);
			if (visibility == VISIBLE && isShown()) {
				startAnimation();
			} else {
				stopAnimation();
			}
		}

		private void startAnimation() {
			if (animator != null && animator.isRunning()) return;
			animator = ValueAnimator.ofFloat(0f, 360f);
			animator.setDuration(900);
			animator.setRepeatCount(ValueAnimator.INFINITE);
			animator.setInterpolator(new android.view.animation.LinearInterpolator());
			animator.addUpdateListener(value -> {
				int frame = Math.min(10, (int) (value.getAnimatedFraction() * 11));
				if (frame == lastFrame) return;
				lastFrame = frame;
				angle = frame * (360f / 11f);
				invalidate();
			});
			animator.start();
		}

		private void stopAnimation() {
			if (animator != null) {
				animator.cancel();
				animator = null;
			}
			angle = 0f;
			lastFrame = -1;
			invalidate();
		}

		@Override
		protected void onDraw(Canvas canvas) {
			super.onDraw(canvas);
			float cx = getWidth() / 2f;
			float cy = getHeight() / 2f;
			float drift = Kido.px(5);
			double radians = Math.toRadians(angle);
			float x = cx + (float) Math.cos(radians) * drift;
			float y = cy + (float) Math.sin(radians) * drift;

			paint.setColor(color);
			paint.setAlpha(255);
			float lens = Kido.px(13);
			canvas.drawCircle(x - Kido.px(2), y - Kido.px(3), lens, paint);
			canvas.drawLine(x + lens * 0.68f, y + lens * 0.68f,
					x + Kido.px(22), y + Kido.px(22), paint);
		}

		@Override
		protected void onDetachedFromWindow() {
			stopAnimation();
			super.onDetachedFromWindow();
		}
	}

	/** Minimal line-art radio, drawn on the same 200x110 grid as the System panel icons. */
	private static final class RadioGlyphView extends View {
		private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
		private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
		private final Path path = new Path();

		RadioGlyphView(Context context) {
			super(context);
			stroke.setStyle(Paint.Style.STROKE);
			stroke.setStrokeWidth(4);
			stroke.setStrokeJoin(Paint.Join.ROUND);
			setColor(Kido.AMBER);
		}

		void setColor(int color) {
			stroke.setColor(color);
			fill.setColor(color);
			invalidate();
		}

		@Override
		protected void onDraw(Canvas canvas) {
			float scale = Math.min(getWidth() / 200f, getHeight() / 110f);
			canvas.save();
			canvas.translate((getWidth() - 200 * scale) / 2f,
					(getHeight() - 110 * scale) / 2f);
			canvas.scale(scale, scale);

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
			canvas.drawCircle(76, 65, 5, fill);
			canvas.drawRoundRect(112, 53, 150, 59, 2, 2, fill);
			canvas.drawRoundRect(112, 67, 150, 73, 2, 2, fill);
			canvas.drawCircle(148, 84, 3, fill);
			canvas.restore();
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
