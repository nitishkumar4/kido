package dev.glidian.kido;

import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/** TV-first calendar with large date tiles and a dedicated historical-event panel. */
final class CalendarView extends FrameLayout {
	private static final int SELECTED_BLUE = 0xFF35B8FF;
	private static final int GRID_X = 122;
	private static final int GRID_Y = 452;
	private static final int GRID_W = 1080;
	private static final int GRID_H = 500;
	private static final int EVENTS_X = 1226;
	private static final int EVENTS_W = 572;

	private int eventTagColor = Kido.RED;
	private final TraceView frame;
	private final View accent;
	private FrameLayout monthPanel;
	private TextView monthTitle;
	private TextView monthMeta;
	private TextView todayTag;
	private TextView focusReadout;
	private TextView selectedReadout;
	private TextView eventDateLabel;
	private LinearLayout eventRows;
	private ScrollView eventScroll;
	private YearMonth displayedMonth = YearMonth.now();
	private LocalDate focusedDate = LocalDate.now();
	private LocalDate selectedDate = LocalDate.now();
	private JSONObject eventDatabase;
	private OnMonthChangedListener monthChangedListener;

	interface OnMonthChangedListener {
		void onMonthChanged(YearMonth month);
	}

	CalendarView(Context context) {
		super(context);
		setFocusable(true);
		setFocusableInTouchMode(true);
		setDescendantFocusability(FOCUS_BLOCK_DESCENDANTS);

		frame = new TraceView(context);
		place(frame, 30, 432, 1840, 608);

		accent = new View(context);
		accent.setBackground(new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
				new int[]{Kido.withAlpha(Kido.LIME, 0.55f), Kido.withAlpha(Kido.AMBER, 0.5f),
						Kido.withAlpha(Kido.RED, 0.55f)}));
		accent.setPivotX(0);
		accent.setScaleX(1f);
		place(accent, 30, 344, 1500, 8);

		LinearLayout title = new LinearLayout(context);
		title.setOrientation(LinearLayout.HORIZONTAL);
		title.setGravity(Gravity.BOTTOM);
		title.addView(label("事象", Kido.mincho, 46, Kido.AMBER));
		title.addView(gap(18));
		title.addView(label("EVENT ARCHIVE", Kido.condBold, 30, Kido.INK, 0.14f));
		title.addView(gap(18));
		title.addView(label("SEC-06  //  DATE INDEX", Kido.mono, 20, Kido.DIM, 0.06f));
		place(title, 120, 360, -1, 58);

		buildMonth(context);
		buildEvents(context);
		buildStatusBar(context);
		buildHints();
		place(new RulerView(context, 440), 36, 446, 64, 580);
	}

	private void buildHints() {
		TextView system = label("◀  系統  SYSTEM", Kido.condBold, 26, Kido.DIM, 0.14f);
		place(system, 122, 966, 400, 34);

		TextView controls = label("D-PAD // MOVE       OK // SELECT       HOLD OK // TODAY       BACK // EXIT",
				Kido.mono, 18, Kido.DIM, 0.04f);
		controls.setGravity(Gravity.CENTER);
		place(controls, 500, 966, 1000, 34);

		TextView sequence = label("▶  時線  SEQUENCE", Kido.condBold, 26, Kido.DIM, 0.14f);
		sequence.setGravity(Gravity.END);
		place(sequence, 122, 966, 1676, 34);
	}

	private void buildMonth(Context context) {
		monthPanel = panel();
		place(monthPanel, GRID_X, GRID_Y, GRID_W, GRID_H);

		monthTitle = label("", Kido.condBold, 38, Kido.INK, 0.12f);
		place(monthPanel, monthTitle, 26, 20, 620, 48);

		monthMeta = label("DATE INDEX  //  42-DAY GRID", Kido.mono, 16, Kido.DIM, 0.06f);
		place(monthPanel, monthMeta, 28, 72, 600, 24);

		todayTag = label("TODAY", Kido.mono, 18, Kido.LIME, 0.1f);
		todayTag.setGravity(Gravity.CENTER);
		todayTag.setBackground(outline(Kido.withAlpha(Kido.LIME, 0.10f), Kido.LIME));
		place(monthPanel, todayTag, 916, 22, 132, 38);

		String[] weekdays = {"SUN", "MON", "TUE", "WED", "THU", "FRI", "SAT"};
		int cellWidth = 140;
		for (int i = 0; i < weekdays.length; i++) {
			TextView day = label(weekdays[i], Kido.mono, 17, Kido.DIM, 0.08f);
			day.setGravity(Gravity.CENTER);
			place(monthPanel, day, 24 + i * 148, 108, cellWidth, 24);
		}

		TextView hint = label("GREEN  TODAY       AMBER  FOCUS       BLUE  SELECTED",
				Kido.mono, 14, Kido.DIM, 0.04f);
		place(monthPanel, hint, 26, 468, 1020, 20);

		renderMonthGrid();
	}

	private void renderMonthGrid() {
		if (monthPanel == null) return;
		for (int i = monthPanel.getChildCount() - 1; i >= 0; i--) {
			View child = monthPanel.getChildAt(i);
			if (child.getTag() instanceof LocalDate) monthPanel.removeViewAt(i);
		}

		LocalDate first = displayedMonth.atDay(1);
		LocalDate gridStart = first.minusDays(first.getDayOfWeek().getValue() % 7);
		for (int slot = 0; slot < 42; slot++) {
			LocalDate date = gridStart.plusDays(slot);
			int column = slot % 7;
			int row = slot / 7;
			TextView cell = label(String.format(Locale.ROOT, "%02d", date.getDayOfMonth()),
					Kido.condBold, 29, Kido.CREAM, 0.02f);
			cell.setGravity(Gravity.CENTER);
			cell.setTag(date);
			if (!YearMonth.from(date).equals(displayedMonth)) cell.setAlpha(0.36f);
			place(monthPanel, cell, 24 + column * 148, 140 + row * 54, 140, 48);
		}
		updateDateStyles();
		updateMonthHeader();
	}

	private void updateMonthHeader() {
		monthTitle.setText(displayedMonth.format(
				DateTimeFormatter.ofPattern("MMMM yyyy", Locale.ENGLISH)).toUpperCase(Locale.ROOT));
		monthMeta.setText("DATE INDEX  //  " + displayedMonth.lengthOfMonth() + " DAYS");
		todayTag.setVisibility(YearMonth.from(LocalDate.now()).equals(displayedMonth)
				? View.VISIBLE : View.INVISIBLE);
	}

	private void updateDateStyles() {
		if (monthPanel == null) return;
		LocalDate today = LocalDate.now();
		for (int i = 0; i < monthPanel.getChildCount(); i++) {
			View child = monthPanel.getChildAt(i);
			if (!(child instanceof TextView) || !(child.getTag() instanceof LocalDate)) continue;
			TextView cell = (TextView) child;
			LocalDate date = (LocalDate) child.getTag();
			boolean inMonth = YearMonth.from(date).equals(displayedMonth);
			boolean isToday = date.equals(today);
			boolean focused = date.equals(focusedDate);
			boolean selected = date.equals(selectedDate);

			int fill = Kido.withAlpha(Kido.PANEL, inMonth ? 0.82f : 0.28f);
			int stroke = Kido.withAlpha(Kido.LINE, inMonth ? 0.85f : 0.35f);
			int textColor = inMonth ? Kido.CREAM : Kido.DIM;
			if (selected) {
				fill = Kido.withAlpha(SELECTED_BLUE, 0.14f);
				stroke = SELECTED_BLUE;
			}
			if (isToday) {
				fill = Kido.LIME;
				stroke = focused ? Kido.AMBER : Kido.LIME;
				textColor = Kido.VOID;
			}
			if (focused && !isToday) {
				fill = Kido.ORANGE;
				stroke = Kido.FOCUS_RIM;
				textColor = Kido.DARK_TEXT;
			}

			cell.setTextColor(textColor);
			cell.setAlpha(inMonth || focused || isToday ? 1f : 0.42f);
			cell.setBackground(outline(fill, stroke));
			if (focused || isToday) {
				cell.setShadowLayer(Kido.px(focused ? 13 : 9), 0, 0,
						Kido.withAlpha(focused ? (isToday ? Kido.AMBER : Kido.ORANGE) : Kido.LIME, 0.62f));
			} else {
				cell.setShadowLayer(0, 0, 0, 0);
			}
		}
		updateStatusBar();
	}

	private void buildEvents(Context context) {
		FrameLayout eventPanel = panel();
		place(eventPanel, EVENTS_X, GRID_Y, EVENTS_W, GRID_H);

		place(eventPanel, label("本日", Kido.mincho, 32, Kido.AMBER), 24, 20, 80, 42);
		place(eventPanel, label("WHAT HAPPENED", Kido.condBold, 25, Kido.INK, 0.10f),
				112, 25, 420, 34);
		eventDateLabel = label("", Kido.mono, 18, Kido.DIM, 0.05f);
		place(eventPanel, eventDateLabel, 26, 78, 510, 28);

		View divider = new View(context);
		divider.setBackgroundColor(Kido.LINE);
		place(eventPanel, divider, 24, 120, EVENTS_W - 48, 2);

		eventRows = new LinearLayout(context);
		eventRows.setOrientation(LinearLayout.VERTICAL);
		eventScroll = new ScrollView(context);
		eventScroll.setVerticalScrollBarEnabled(false);
		eventScroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
		eventScroll.setFocusable(false);
		eventScroll.setDescendantFocusability(FOCUS_BLOCK_DESCENDANTS);
		eventScroll.addView(eventRows);
		place(eventPanel, eventScroll, 20, 138, EVENTS_W - 40, 340);
		updateEvents(selectedDate);
	}

	private void updateEvents(LocalDate date) {
		if (eventRows == null) return;
		eventRows.removeAllViews();
		eventDateLabel.setText(date.format(DateTimeFormatter.ofPattern("EEE // dd MMM yyyy",
				Locale.ENGLISH)).toUpperCase(Locale.ROOT));

		JSONArray events = readEvents(getContext(), date);
		if (events == null || events.length() == 0) {
			TextView empty = label("NO ARCHIVE ENTRIES\nFOR THIS DATE.", Kido.mono, 22, Kido.DIM, 0.05f);
			empty.setGravity(Gravity.CENTER_VERTICAL);
			empty.setLineSpacing(Kido.px(8), 1f);
			eventRows.addView(empty, new LinearLayout.LayoutParams(-1, Kido.px(150)));
			eventScroll.scrollTo(0, 0);
			return;
		}

		for (int i = 0; i < events.length(); i++) {
			JSONObject event = events.optJSONObject(i);
			if (event == null) continue;
			LinearLayout row = new LinearLayout(getContext());
			row.setOrientation(LinearLayout.VERTICAL);
			row.setGravity(Gravity.CENTER_VERTICAL);
			row.setPadding(Kido.px(14), Kido.px(10), Kido.px(12), Kido.px(10));

			LinearLayout meta = new LinearLayout(getContext());
			meta.setOrientation(LinearLayout.HORIZONTAL);
			meta.setGravity(Gravity.CENTER_VERTICAL);

			TextView year = label(String.valueOf(event.optInt("year")), Kido.condBold, 30,
					Kido.AMBER, 0.04f);
			meta.addView(year, new LinearLayout.LayoutParams(Kido.px(104), -2));

			TextView tag = label(event.optString("tag", "FACT"), Kido.mono, 14,
					eventTagColor, 0.04f);
			tag.setGravity(Gravity.CENTER);
			tag.setBackground(outline(Kido.withAlpha(Kido.PANEL, 0.45f), eventTagColor));
			LinearLayout.LayoutParams tagParams = new LinearLayout.LayoutParams(Kido.px(104), Kido.px(30));
			meta.addView(tag, tagParams);
			row.addView(meta);

			TextView description = label(event.optString("title", "Historical event"),
					Kido.mono, 19, Kido.CREAM, 0.01f);
			description.setMaxLines(2);
			description.setLineSpacing(Kido.px(3), 1f);
			LinearLayout.LayoutParams descriptionParams = new LinearLayout.LayoutParams(-1, -2);
			descriptionParams.topMargin = Kido.px(8);
			row.addView(description, descriptionParams);

			eventRows.addView(row, new LinearLayout.LayoutParams(-1, Kido.px(112)));
			if (i < events.length() - 1) {
				View line = new View(getContext());
				line.setBackgroundColor(Kido.withAlpha(Kido.LINE, 0.7f));
				eventRows.addView(line, new LinearLayout.LayoutParams(-1, Kido.px(1)));
			}
		}
		eventScroll.scrollTo(0, 0);
	}

	private void buildStatusBar(Context context) {
		LinearLayout status = new LinearLayout(context);
		status.setOrientation(LinearLayout.HORIZONTAL);
		status.setGravity(Gravity.CENTER_VERTICAL);
		status.setPadding(Kido.px(26), 0, Kido.px(26), 0);
		status.setBackground(outline(Kido.PANEL, Kido.LINE));

		focusReadout = label("", Kido.mono, 20, Kido.AMBER, 0.04f);
		status.addView(focusReadout, new LinearLayout.LayoutParams(0, -2, 1f));
		selectedReadout = label("", Kido.mono, 20, Kido.INK, 0.04f);
		selectedReadout.setGravity(Gravity.END);
		status.addView(selectedReadout);
		place(status, 122, 830, 1676, 74);
		updateStatusBar();
	}

	private void updateStatusBar() {
		if (focusReadout == null || selectedReadout == null) return;
		focusReadout.setText("FOCUS  //  " + focusedDate.format(
				DateTimeFormatter.ofPattern("dd MMM yyyy", Locale.ENGLISH)).toUpperCase(Locale.ROOT));
		selectedReadout.setText("SELECTED  //  " + selectedDate.format(
				DateTimeFormatter.ofPattern("dd MMM yyyy", Locale.ENGLISH)).toUpperCase(Locale.ROOT));
	}

	private void updateMonthHeaderSafe() {
		if (monthTitle != null) updateMonthHeader();
	}

	void setOnMonthChangedListener(OnMonthChangedListener listener) {
		monthChangedListener = listener;
	}

	YearMonth getDisplayedMonth() {
		return displayedMonth;
	}

	void moveFocus(int keyCode) {
		LocalDate next = focusedDate;
		switch (keyCode) {
			case KeyEvent.KEYCODE_DPAD_LEFT: next = next.minusDays(1); break;
			case KeyEvent.KEYCODE_DPAD_RIGHT: next = next.plusDays(1); break;
			case KeyEvent.KEYCODE_DPAD_UP: next = next.minusWeeks(1); break;
			case KeyEvent.KEYCODE_DPAD_DOWN: next = next.plusWeeks(1); break;
			default: return;
		}
		focusedDate = next;
		YearMonth nextMonth = YearMonth.from(next);
		if (!displayedMonth.equals(nextMonth)) {
			displayedMonth = nextMonth;
			renderMonthGrid();
			if (monthChangedListener != null) monthChangedListener.onMonthChanged(displayedMonth);
		} else {
			updateDateStyles();
		}
	}

	void selectFocusedDate() {
		selectedDate = focusedDate;
		updateEvents(selectedDate);
		updateDateStyles();
	}

	void resetToToday() {
		LocalDate today = LocalDate.now();
		focusedDate = today;
		selectedDate = today;
		displayedMonth = YearMonth.from(today);
		renderMonthGrid();
		updateEvents(selectedDate);
		if (monthChangedListener != null) monthChangedListener.onMonthChanged(displayedMonth);
	}

	void setEventTagColor(int color) {
		eventTagColor = color;
	}

	private JSONArray readEvents(Context context, LocalDate date) {
		if (eventDatabase == null) {
			try (InputStream input = context.getAssets().open("calendar_events.json");
					BufferedReader reader = new BufferedReader(new InputStreamReader(input, "UTF-8"))) {
				StringBuilder json = new StringBuilder();
				String line;
				while ((line = reader.readLine()) != null) json.append(line);
				eventDatabase = new JSONObject(json.toString());
			} catch (Exception ignored) {
				eventDatabase = new JSONObject();
			}
		}
		String key = date.format(DateTimeFormatter.ofPattern("MM-dd", Locale.ROOT));
		return eventDatabase.optJSONArray(key);
	}

	void intro() {
		intro(null);
	}

	void intro(Runnable onComplete) {
		frame.trace(620, onComplete);
	}

	private FrameLayout panel() {
		FrameLayout view = new FrameLayout(getContext());
		view.setBackground(outline(Kido.PANEL, Kido.LINE));
		return view;
	}

	private GradientDrawable outline(int color, int stroke) {
		GradientDrawable drawable = new GradientDrawable();
		drawable.setColor(color);
		drawable.setStroke(Kido.px(2), stroke);
		return drawable;
	}

	private TextView label(String value, android.graphics.Typeface face, int size, int color) {
		return label(value, face, size, color, 0f);
	}

	private TextView label(String value, android.graphics.Typeface face, int size, int color, float spacing) {
		TextView view = new TextView(getContext());
		view.setText(value);
		view.setTypeface(face);
		view.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, Kido.px(size));
		view.setTextColor(color);
		view.setIncludeFontPadding(false);
		if (spacing != 0f) view.setLetterSpacing(spacing);
		return view;
	}

	private View gap(int width) {
		View view = new View(getContext());
		view.setLayoutParams(new LinearLayout.LayoutParams(Kido.px(width), 1));
		return view;
	}

	private void place(ViewGroup parent, View view, int x, int y, int width, int height) {
		FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(
				width < 0 ? width : Kido.px(width), height < 0 ? height : Kido.px(height));
		params.leftMargin = Kido.px(x);
		params.topMargin = Kido.px(y);
		parent.addView(view, params);
	}

	private void place(View view, int x, int y, int width, int height) {
		place(this, view, x, y, width, height);
	}
}
