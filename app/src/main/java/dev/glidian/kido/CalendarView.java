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

/** Galactic command-terminal calendar with TV-first date navigation. */
final class CalendarView extends FrameLayout {
	private static final int SELECTED_BLUE = 0xFF65D7E8;
	private static final int COMMAND_AMBER = 0xFFFFB84D;
	private static final int COMMAND_CYAN = 0xFF65D7E8;
	private static final int COMMAND_GREEN = 0xFF9ABF9A;
	private static final int GRID_X = 88;
	private static final int GRID_Y = 438;
	private static final int GRID_W = 1110;
	private static final int GRID_H = 486;
	private static final int EVENTS_X = 1222;
	private static final int EVENTS_W = 610;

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
		place(frame, 30, 330, 1840, 710);

		accent = new View(context);
		accent.setBackground(new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
				new int[]{COMMAND_CYAN, COMMAND_AMBER, COMMAND_CYAN}));
		accent.setPivotX(0);
		accent.setScaleX(1f);
		place(accent, 88, 426, 1744, 3);

		buildHeader(context);
		buildMonth(context);
		buildEvents(context);
		buildFooter(context);
		place(new RulerView(context, 440), 42, 450, 48, 570);
	}

	private void buildHeader(Context context) {
		place(label("GALACTIC NAVIGATION NETWORK  //  CHRONOLOGY DIVISION",
				Kido.mono, 14, COMMAND_CYAN, 0.16f), 88, 344, 900, 22);
		place(label("DATE COMMAND", Kido.condBold, 46, 0xFFE8EDF0, 0.12f),
				88, 368, 760, 56);
		place(label("ASTRO-CHRONOLOGY DATABASE  /  LOCAL ARCHIVE TERMINAL",
				Kido.mono, 14, 0xFF82939C, 0.08f), 92, 414, 760, 20);

		FrameLayout dateModule = new FrameLayout(context);
		dateModule.setBackground(terminalPanel(COMMAND_AMBER, 0.07f));
		place(dateModule, 1260, 350, 572, 70);
		place(dateModule, label("GALACTIC STANDARD DATE  //  LIVE",
				Kido.mono, 13, COMMAND_AMBER, 0.14f), 18, 9, 530, 18);
		liveDate = label("", Kido.condBold, 23, 0xFFE8EDF0, 0.08f);
		place(dateModule, liveDate, 18, 34, 530, 26);
		updateLiveDate();

		place(label("SYS: ONLINE", Kido.mono, 12, COMMAND_GREEN, 0.10f),
				1000, 370, 190, 20);
		place(label("LOCAL DATA // 100%", Kido.mono, 12, COMMAND_CYAN, 0.08f),
				1000, 394, 220, 20);
	}
	private void updateLiveDate() {
		if (liveDate == null) return;
		liveDate.setText(LocalDate.now().format(DateTimeFormatter.ofPattern(
				"EEEE  //  dd MMMM yyyy", Locale.ENGLISH)).toUpperCase(Locale.ROOT));
	}

	private void buildMonth(Context context) {
		monthPanel = panel();
		place(monthPanel, GRID_X, GRID_Y, GRID_W, GRID_H);

		place(monthPanel, label("01  /  NAVIGATION GRID", Kido.mono, 13, COMMAND_CYAN, 0.12f),
				22, 16, 420, 20);
		monthTitle = label("", Kido.condBold, 34, 0xFFE8EDF0, 0.10f);
		place(monthPanel, monthTitle, 22, 42, 650, 44);
		monthMeta = label("", Kido.mono, 12, 0xFF82939C, 0.10f);
		place(monthPanel, monthMeta, 690, 57, 340, 20);

		todayTag = label("CURRENT CYCLE", Kido.mono, 12, COMMAND_GREEN, 0.10f);
		todayTag.setGravity(Gravity.CENTER);
		todayTag.setBackground(terminalPanel(COMMAND_GREEN, 0.08f));
		place(monthPanel, todayTag, 840, 22, 240, 30);

		View rule = new View(context);
		rule.setBackgroundColor(0xFF35464F);
		place(monthPanel, rule, 22, 94, GRID_W - 44, 1);

		String[] weekdays = {"SUN", "MON", "TUE", "WED", "THU", "FRI", "SAT"};
		for (int i = 0; i < weekdays.length; i++) {
			TextView day = label(weekdays[i], Kido.mono, 13,
					i == 0 || i == 6 ? COMMAND_AMBER : COMMAND_CYAN, 0.14f);
			day.setGravity(Gravity.CENTER);
			place(monthPanel, day, 22 + i * 151, 108, 137, 22);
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
					Kido.condBold, 25, 0xFFD8E0E4, 0.02f);
			cell.setGravity(Gravity.CENTER);
			cell.setTag(date);
			place(monthPanel, cell, 22 + column * 151, 140 + row * 51, 137, 43);
		}
		updateDateStyles();
		updateMonthHeader();
	}
	private void updateMonthHeader() {
		monthTitle.setText(displayedMonth.format(
				DateTimeFormatter.ofPattern("MMMM yyyy", Locale.ENGLISH)).toUpperCase(Locale.ROOT));
		monthMeta.setText(String.format(Locale.ROOT, "%02d DAYS  //  SECTOR 01",
				displayedMonth.lengthOfMonth()));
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

			int fill = inMonth ? 0xFF111C22 : 0xFF0C1419;
			int stroke = inMonth ? 0xFF35464F : 0xFF202D34;
			int text = inMonth ? 0xFFD8E0E4 : 0xFF64737A;
			if (selected) {
				fill = 0xFF102832;
				stroke = SELECTED_BLUE;
				text = COMMAND_CYAN;
			}
			if (isToday) {
				fill = 0xFF17251F;
				stroke = COMMAND_GREEN;
				text = COMMAND_GREEN;
			}
			if (focused) {
				fill = COMMAND_AMBER;
				stroke = 0xFFFFE0A3;
				text = 0xFF171B1D;
			}
			if (focused && isToday) {
				fill = COMMAND_GREEN;
				stroke = COMMAND_AMBER;
				text = 0xFF111A17;
			}
			cell.setTextColor(text);
			cell.setAlpha(inMonth || focused || isToday || selected ? 1f : 0.42f);
			cell.setBackground(outline(fill, stroke));
		}
	}
	private void buildEvents(Context context) {
		FrameLayout eventPanel = panel();
		place(eventPanel, EVENTS_X, GRID_Y, EVENTS_W, GRID_H);

		place(eventPanel, label("02  /  ARCHIVE FEED", Kido.mono, 13, COMMAND_CYAN, 0.12f),
				22, 16, EVENTS_W - 44, 20);
		place(eventPanel, label("HISTORICAL INTELLIGENCE", Kido.condBold, 26,
				0xFFE8EDF0, 0.08f), 22, 43, EVENTS_W - 44, 38);
		eventDateLabel = label("", Kido.mono, 13, COMMAND_AMBER, 0.08f);
		place(eventPanel, eventDateLabel, 22, 88, EVENTS_W - 44, 22);

		View divider = new View(context);
		divider.setBackgroundColor(0xFF8B6738);
		place(eventPanel, divider, 22, 122, EVENTS_W - 44, 2);

		place(eventPanel, label("ARCHIVE RECORDS  //  CHRONOLOGICAL ORDER",
				Kido.mono, 11, 0xFF82939C, 0.06f), 22, 136, EVENTS_W - 44, 18);

		eventRows = new LinearLayout(context);
		eventRows.setOrientation(LinearLayout.VERTICAL);
		eventScroll = new ScrollView(context);
		eventScroll.setVerticalScrollBarEnabled(false);
		eventScroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
		eventScroll.setFocusable(false);
		eventScroll.setDescendantFocusability(FOCUS_BLOCK_DESCENDANTS);
		eventScroll.addView(eventRows);
		place(eventPanel, eventScroll, 14, 164, EVENTS_W - 28, 300);
		updateEvents(selectedDate);
	}
	private void updateEvents(LocalDate date) {
		if (eventRows == null) return;
		eventRows.removeAllViews();
		eventDateLabel.setText(date.format(DateTimeFormatter.ofPattern(
				"'DATE TARGET  //  'dd MMM yyyy", Locale.ENGLISH)).toUpperCase(Locale.ROOT));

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
					Kido.condBold, 27, COMMAND_AMBER, 0.06f);
			meta.addView(year, new LinearLayout.LayoutParams(Kido.px(104), -2));

			TextView tag = label(event.optString("tag", "FACT").toUpperCase(Locale.ROOT),
					Kido.mono, 12, eventTagColor == Kido.RED ? COMMAND_CYAN : eventTagColor, 0.08f);
			tag.setGravity(Gravity.CENTER);
			tag.setBackground(outline(Kido.withAlpha(Kido.PANEL, 0.35f), eventTagColor));
			meta.addView(tag, new LinearLayout.LayoutParams(Kido.px(112), Kido.px(26)));
			row.addView(meta);

			TextView description = label(event.optString("title", "Historical event"),
					Kido.mono, 16, 0xFFD8E0E4, 0.01f);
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
		View rule = new View(context);
		rule.setBackgroundColor(0xFF35464F);
		place(rule, 88, 948, 1744, 1);

		place(label("NAV SYSTEM  //  DIRECTIONAL KEYS",
				Kido.mono, 12, COMMAND_CYAN, 0.10f), 88, 962, 430, 20);
		place(label("◀  PREVIOUS     ▶  NEXT     ▲ / ▼  WEEK",
				Kido.mono, 12, 0xFF82939C, 0.05f), 520, 962, 540, 20);
		place(label("OK  SELECT     /     HOLD OK  TODAY     /     BACK  EXIT",
				Kido.mono, 12, COMMAND_AMBER, 0.05f), 1090, 962, 742, 20);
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
		view.setBackground(terminalPanel(0xFF52636B, 0.96f));
		return view;
	}

	private GradientDrawable terminalPanel(int stroke, float fillAlpha) {
		GradientDrawable drawable = new GradientDrawable();
		drawable.setColor(Kido.withAlpha(0xFF0B1318, fillAlpha));
		drawable.setStroke(Kido.px(2), stroke);
		return drawable;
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
