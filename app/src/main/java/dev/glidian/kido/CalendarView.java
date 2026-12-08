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

/** MAGI-style date archive with a fixed live-date header and TV-first calendar grid. */
final class CalendarView extends FrameLayout {
	private static final int SELECTED_BLUE = 0xFF35B8FF;
	private static final int GRID_X = 122;
	private static final int GRID_Y = 438;
	private static final int GRID_W = 1080;
	private static final int GRID_H = 484;
	private static final int EVENTS_X = 1226;
	private static final int EVENTS_W = 572;

	private int eventTagColor = Kido.RED;
	private final TraceView frame;
	private final View accent;
	private FrameLayout monthPanel;
	private TextView monthTitle;
	private TextView monthMeta;
	private TextView todayTag;
	private TextView liveDate;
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
				new int[]{Kido.withAlpha(Kido.LIME, 0.7f), Kido.withAlpha(Kido.AMBER, 0.75f),
						Kido.withAlpha(Kido.RED, 0.65f)}));
		accent.setPivotX(0);
		accent.setScaleX(1f);
		place(accent, 30, 344, 1500, 8);

		buildHeader(context);
		buildMonth(context);
		buildEvents(context);
		buildFooter(context);
		place(new RulerView(context, 440), 36, 446, 64, 580);
	}

	private void buildHeader(Context context) {
		place(label("MAGI SYSTEM  /  06", Kido.mono, 17, Kido.RED, 0.18f),
				122, 354, 360, 16);
		place(label("暦", Kido.mincho, 42, Kido.AMBER), 122, 374, 58, 48);
		place(label("DATE ARCHIVE", Kido.condBold, 36, Kido.INK, 0.18f),
				194, 386, 560, 48);
		place(label("CHRONOLOGY CONTROL // LOCAL DATABASE", Kido.mono, 15, Kido.DIM, 0.08f),
				198, 432, 650, 24);

		View headerRule = new View(context);
		headerRule.setBackgroundColor(Kido.LINE);
		place(headerRule, 122, 426, 1676, 2);

		FrameLayout dateModule = new FrameLayout(context);
		dateModule.setBackground(outline(Kido.withAlpha(Kido.LIME, 0.035f), Kido.withAlpha(Kido.LIME, 0.65f)));
		place(dateModule, 1290, 354, 508, 62);
		place(dateModule, label("LIVE DATE  //  SYSTEM CLOCK", Kido.mono, 13, Kido.LIME, 0.12f),
				14, 7, 480, 18);
		liveDate = label("", Kido.condBold, 22, Kido.CREAM, 0.08f);
		place(dateModule, liveDate, 14, 29, 480, 24);
		updateLiveDate();
	}

	private void updateLiveDate() {
		if (liveDate == null) return;
		liveDate.setText(LocalDate.now().format(DateTimeFormatter.ofPattern(
				"EEEE  //  dd MMMM yyyy", Locale.ENGLISH)).toUpperCase(Locale.ROOT));
	}

	private void buildMonth(Context context) {
		monthPanel = panel();
		place(monthPanel, GRID_X, GRID_Y, GRID_W, GRID_H);

		place(monthPanel, label("01", Kido.mono, 15, Kido.RED, 0.16f), 20, 18, 40, 24);
		monthTitle = label("", Kido.condBold, 38, Kido.INK, 0.16f);
		place(monthPanel, monthTitle, 70, 14, 650, 48);

		monthMeta = label("", Kido.mono, 15, Kido.DIM, 0.10f);
		place(monthPanel, monthMeta, 72, 62, 600, 24);

		todayTag = label("TODAY", Kido.mono, 15, Kido.LIME, 0.14f);
		todayTag.setGravity(Gravity.CENTER);
		todayTag.setBackground(outline(Kido.withAlpha(Kido.LIME, 0.08f), Kido.LIME));
		place(monthPanel, todayTag, 934, 22, 112, 34);

		View rule = new View(context);
		rule.setBackgroundColor(Kido.withAlpha(Kido.LINE, 0.9f));
		place(monthPanel, rule, 22, 102, GRID_W - 44, 2);

		String[] weekdays = {"SUN", "MON", "TUE", "WED", "THU", "FRI", "SAT"};
		for (int i = 0; i < weekdays.length; i++) {
			TextView day = label(weekdays[i], Kido.mono, 15, Kido.DIM, 0.12f);
			day.setGravity(Gravity.CENTER);
			place(monthPanel, day, 22 + i * 148, 120, 132, 24);
		}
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
					Kido.condBold, 26, Kido.CREAM, 0.03f);
			cell.setGravity(Gravity.CENTER);
			cell.setTag(date);
			place(monthPanel, cell, 22 + column * 148, 156 + row * 50, 132, 42);
		}
		updateDateStyles();
		updateMonthHeader();
	}

	private void updateMonthHeader() {
		monthTitle.setText(displayedMonth.format(
				DateTimeFormatter.ofPattern("MMMM yyyy", Locale.ENGLISH)).toUpperCase(Locale.ROOT));
		monthMeta.setText("SECTOR 01  /  " + displayedMonth.lengthOfMonth()
				+ " DAYS  /  42-DAY SCAN");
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

			int fill = Kido.withAlpha(Kido.PANEL, inMonth ? 0.38f : 0.12f);
			int stroke = Kido.withAlpha(Kido.LINE, inMonth ? 0.75f : 0.25f);
			int text = inMonth ? Kido.CREAM : Kido.DIM;
			if (selected) {
				fill = Kido.withAlpha(SELECTED_BLUE, 0.10f);
				stroke = SELECTED_BLUE;
				text = SELECTED_BLUE;
			}
			if (isToday) {
				fill = Kido.withAlpha(Kido.LIME, 0.10f);
				stroke = Kido.LIME;
				text = Kido.LIME;
			}
			if (focused) {
				fill = Kido.ORANGE;
				stroke = Kido.FOCUS_RIM;
				text = Kido.DARK_TEXT;
			}
			if (focused && isToday) {
				fill = Kido.LIME;
				stroke = Kido.AMBER;
				text = Kido.VOID;
			}
			cell.setTextColor(text);
			cell.setAlpha(inMonth || focused || isToday || selected ? 1f : 0.38f);
			cell.setBackground(outline(fill, stroke));
		}
	}

	private void buildEvents(Context context) {
		FrameLayout eventPanel = panel();
		place(eventPanel, EVENTS_X, GRID_Y, EVENTS_W, GRID_H);

		place(eventPanel, label("02", Kido.mono, 15, Kido.RED, 0.16f), 22, 18, 40, 24);
		place(eventPanel, label("EVENT LOG", Kido.condBold, 30, Kido.INK, 0.16f),
				70, 14, EVENTS_W - 92, 44);
		eventDateLabel = label("", Kido.mono, 15, Kido.AMBER, 0.08f);
		place(eventPanel, eventDateLabel, 24, 68, EVENTS_W - 48, 24);

		View divider = new View(context);
		divider.setBackgroundColor(Kido.withAlpha(Kido.RED, 0.75f));
		place(eventPanel, divider, 24, 108, EVENTS_W - 48, 2);

		place(eventPanel, label("ARCHIVED EVENTS  //  INDEXED BY DATE",
				Kido.mono, 12, Kido.DIM, 0.06f), 24, 120, EVENTS_W - 48, 20);

		eventRows = new LinearLayout(context);
		eventRows.setOrientation(LinearLayout.VERTICAL);
		eventScroll = new ScrollView(context);
		eventScroll.setVerticalScrollBarEnabled(false);
		eventScroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
		eventScroll.setFocusable(false);
		eventScroll.setDescendantFocusability(FOCUS_BLOCK_DESCENDANTS);
		eventScroll.addView(eventRows);
		place(eventPanel, eventScroll, 18, 150, EVENTS_W - 36, 316);
		updateEvents(selectedDate);
	}

	private void updateEvents(LocalDate date) {
		if (eventRows == null) return;
		eventRows.removeAllViews();
		eventDateLabel.setText(date.format(DateTimeFormatter.ofPattern(
				"DATE TARGET  //  dd MMM yyyy", Locale.ENGLISH)).toUpperCase(Locale.ROOT));

		JSONArray events = readEvents(getContext(), date);
		if (events == null || events.length() == 0) {
			TextView empty = label("NO DATA FOUND\nFOR THIS DATE.",
					Kido.mono, 20, Kido.DIM, 0.08f);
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
			row.setPadding(Kido.px(12), Kido.px(7), Kido.px(10), Kido.px(7));

			LinearLayout meta = new LinearLayout(getContext());
			meta.setOrientation(LinearLayout.HORIZONTAL);
			meta.setGravity(Gravity.CENTER_VERTICAL);

			TextView year = label(String.format(Locale.ROOT, "%04d", event.optInt("year")),
					Kido.condBold, 27, Kido.AMBER, 0.06f);
			meta.addView(year, new LinearLayout.LayoutParams(Kido.px(104), -2));

			TextView tag = label(event.optString("tag", "FACT").toUpperCase(Locale.ROOT),
					Kido.mono, 12, eventTagColor, 0.08f);
			tag.setGravity(Gravity.CENTER);
			tag.setBackground(outline(Kido.withAlpha(Kido.PANEL, 0.35f), eventTagColor));
			meta.addView(tag, new LinearLayout.LayoutParams(Kido.px(112), Kido.px(26)));
			row.addView(meta);

			TextView description = label(event.optString("title", "Historical event"),
					Kido.mono, 16, Kido.CREAM, 0.01f);
			description.setMaxLines(2);
			description.setLineSpacing(Kido.px(2), 1f);
			LinearLayout.LayoutParams descriptionParams = new LinearLayout.LayoutParams(-1, -2);
			descriptionParams.topMargin = Kido.px(5);
			row.addView(description, descriptionParams);

			eventRows.addView(row, new LinearLayout.LayoutParams(-1, Kido.px(98)));
			if (i < events.length() - 1) {
				View line = new View(getContext());
				line.setBackgroundColor(Kido.withAlpha(Kido.LINE, 0.65f));
				eventRows.addView(line, new LinearLayout.LayoutParams(-1, Kido.px(1)));
			}
		}
		eventScroll.scrollTo(0, 0);
	}

	private void buildFooter(Context context) {
		View leftRule = new View(context);
		leftRule.setBackgroundColor(Kido.withAlpha(Kido.RED, 0.65f));
		place(leftRule, 122, 942, 54, 2);

		place(label("DIRECTIONAL INPUT  //  DATE NAVIGATION",
				Kido.mono, 13, Kido.DIM, 0.08f), 188, 930, 620, 24);
		place(label("◀ PREVIOUS DAY     ▶ NEXT DAY     ▲ / ▼ WEEK",
				Kido.mono, 13, Kido.DIM, 0.06f), 122, 964, 760, 22);
		place(label("OK  SELECT     /     HOLD OK  RESET TO TODAY     /     BACK  EXIT",
				Kido.mono, 13, Kido.DIM, 0.06f), 900, 964, 898, 22);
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
		updateLiveDate();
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
		view.setBackground(outline(Kido.withAlpha(Kido.PANEL, 0.94f), Kido.LINE));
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
