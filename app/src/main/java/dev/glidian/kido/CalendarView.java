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

/** Editorial three-column calendar designed for directional TV navigation. */
final class CalendarView extends FrameLayout {
	private static final int SELECTED_BLUE = 0xFF35B8FF;
	private static final int HERO_X = 122;
	private static final int HERO_W = 300;
	private static final int MONTH_X = 446;
	private static final int MONTH_W = 740;
	private static final int EVENTS_X = 1210;
	private static final int EVENTS_W = 588;
	private static final int CONTENT_Y = 430;
	private static final int CONTENT_H = 490;

	private int eventTagColor = Kido.RED;
	private final TraceView frame;
	private final View accent;
	private FrameLayout monthPanel;
	private TextView monthTitle;
	private TextView monthMeta;
	private TextView todayTag;
	private TextView heroDay;
	private TextView heroWeekday;
	private TextView heroMonth;
	private TextView heroSelected;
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
		title.addView(label("暦", Kido.mincho, 48, Kido.AMBER));
		title.addView(gap(22));
		title.addView(label("CALENDAR", Kido.condBold, 34, Kido.INK, 0.16f));
		title.addView(gap(24));
		title.addView(label("PERSONAL DATE INDEX", Kido.mono, 18, Kido.DIM, 0.10f));
		place(title, 122, 358, -1, 58);

		buildDateHero(context);
		buildMonth(context);
		buildEvents(context);
		place(new RulerView(context, 440), 36, 446, 64, 580);
	}

	private void buildDateHero(Context context) {
		FrameLayout hero = panel();
		place(hero, HERO_X, CONTENT_Y, HERO_W, CONTENT_H);

		place(hero, label("FOCUSED DATE", Kido.mono, 17, Kido.DIM, 0.12f),
				22, 24, HERO_W - 44, 26);

		heroDay = label("", Kido.condBold, 126, Kido.CREAM, 0.01f);
		place(hero, heroDay, 18, 88, HERO_W - 36, 150);

		heroWeekday = label("", Kido.condBold, 29, Kido.AMBER, 0.08f);
		place(hero, heroWeekday, 24, 252, HERO_W - 48, 42);

		heroMonth = label("", Kido.mono, 19, Kido.INK, 0.08f);
		place(hero, heroMonth, 24, 300, HERO_W - 48, 34);

		View divider = new View(context);
		divider.setBackgroundColor(Kido.LINE);
		place(hero, divider, 24, 366, HERO_W - 48, 2);

		place(hero, label("ARCHIVE SELECTION", Kido.mono, 15, Kido.DIM, 0.08f),
				24, 388, HERO_W - 48, 22);
		heroSelected = label("", Kido.condBold, 20, SELECTED_BLUE, 0.04f);
		place(hero, heroSelected, 24, 418, HERO_W - 48, 30);
		updateDateHero();
	}

	private void buildMonth(Context context) {
		monthPanel = panel();
		place(monthPanel, MONTH_X, CONTENT_Y, MONTH_W, CONTENT_H);

		monthTitle = label("", Kido.condBold, 34, Kido.INK, 0.12f);
		place(monthPanel, monthTitle, 22, 20, 500, 46);

		monthMeta = label("", Kido.mono, 15, Kido.DIM, 0.08f);
		place(monthPanel, monthMeta, 24, 70, 500, 22);

		todayTag = label("TODAY", Kido.mono, 16, Kido.LIME, 0.1f);
		todayTag.setGravity(Gravity.CENTER);
		todayTag.setBackground(outline(Kido.withAlpha(Kido.LIME, 0.10f), Kido.LIME));
		place(monthPanel, todayTag, 620, 24, 92, 34);

		String[] weekdays = {"SUN", "MON", "TUE", "WED", "THU", "FRI", "SAT"};
		for (int i = 0; i < weekdays.length; i++) {
			TextView day = label(weekdays[i], Kido.mono, 14, Kido.DIM, 0.08f);
			day.setGravity(Gravity.CENTER);
			place(monthPanel, day, 16 + i * 102, 112, 88, 22);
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
			TextView cell = label(String.valueOf(date.getDayOfMonth()),
					Kido.condBold, 25, Kido.CREAM, 0.01f);
			cell.setGravity(Gravity.CENTER);
			cell.setTag(date);
			place(monthPanel, cell, 16 + column * 102, 146 + row * 54, 88, 46);
		}
		updateDateStyles();
		updateMonthHeader();
	}

	private void updateMonthHeader() {
		monthTitle.setText(displayedMonth.format(
				DateTimeFormatter.ofPattern("MMMM yyyy", Locale.ENGLISH)).toUpperCase(Locale.ROOT));
		monthMeta.setText("42-DAY VIEW   /   " + displayedMonth.lengthOfMonth() + " DAYS");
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

			cell.setBackground(null);
			cell.setTextColor(inMonth ? Kido.CREAM : Kido.DIM);
			cell.setAlpha(inMonth ? 1f : 0.32f);
			if (selected) {
				cell.setBackground(outline(Kido.withAlpha(SELECTED_BLUE, 0.10f), SELECTED_BLUE));
				cell.setTextColor(SELECTED_BLUE);
				cell.setAlpha(1f);
			}
			if (isToday) {
				cell.setBackground(outline(Kido.withAlpha(Kido.LIME, 0.10f), Kido.LIME));
				cell.setTextColor(Kido.LIME);
				cell.setAlpha(1f);
			}
			if (focused) {
				cell.setBackground(outline(Kido.ORANGE, Kido.FOCUS_RIM));
				cell.setTextColor(Kido.DARK_TEXT);
				cell.setAlpha(1f);
			}
			if (focused && isToday) {
				cell.setBackground(outline(Kido.LIME, Kido.AMBER));
				cell.setTextColor(Kido.VOID);
			}
		}
		updateDateHero();
	}

	private void updateDateHero() {
		if (heroDay == null) return;
		heroDay.setText(String.format(Locale.ROOT, "%02d", focusedDate.getDayOfMonth()));
		heroWeekday.setText(focusedDate.format(
				DateTimeFormatter.ofPattern("EEEE", Locale.ENGLISH)).toUpperCase(Locale.ROOT));
		heroMonth.setText(focusedDate.format(
				DateTimeFormatter.ofPattern("MMMM yyyy", Locale.ENGLISH)).toUpperCase(Locale.ROOT));
		heroSelected.setText(selectedDate.format(
				DateTimeFormatter.ofPattern("dd MMM yyyy", Locale.ENGLISH)).toUpperCase(Locale.ROOT));
	}

	private void buildEvents(Context context) {
		FrameLayout eventPanel = panel();
		place(eventPanel, EVENTS_X, CONTENT_Y, EVENTS_W, CONTENT_H);

		place(eventPanel, label("HISTORY", Kido.condBold, 29, Kido.INK, 0.12f),
				24, 22, EVENTS_W - 48, 40);
		eventDateLabel = label("", Kido.mono, 16, Kido.AMBER, 0.06f);
		place(eventPanel, eventDateLabel, 26, 72, EVENTS_W - 52, 26);

		View divider = new View(context);
		divider.setBackgroundColor(Kido.LINE);
		place(eventPanel, divider, 24, 116, EVENTS_W - 48, 2);

		eventRows = new LinearLayout(context);
		eventRows.setOrientation(LinearLayout.VERTICAL);
		eventScroll = new ScrollView(context);
		eventScroll.setVerticalScrollBarEnabled(false);
		eventScroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
		eventScroll.setFocusable(false);
		eventScroll.setDescendantFocusability(FOCUS_BLOCK_DESCENDANTS);
		eventScroll.addView(eventRows);
		place(eventPanel, eventScroll, 20, 132, EVENTS_W - 40, 338);
		updateEvents(selectedDate);
	}

	private void updateEvents(LocalDate date) {
		if (eventRows == null) return;
		eventRows.removeAllViews();
		eventDateLabel.setText(date.format(DateTimeFormatter.ofPattern("EEE  /  dd MMM yyyy",
				Locale.ENGLISH)).toUpperCase(Locale.ROOT));

		JSONArray events = readEvents(getContext(), date);
		if (events == null || events.length() == 0) {
			TextView empty = label("NOTHING RECORDED FOR THIS DATE.",
					Kido.mono, 20, Kido.DIM, 0.05f);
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
			row.setPadding(Kido.px(12), Kido.px(8), Kido.px(12), Kido.px(8));

			LinearLayout meta = new LinearLayout(getContext());
			meta.setOrientation(LinearLayout.HORIZONTAL);
			meta.setGravity(Gravity.CENTER_VERTICAL);

			TextView year = label(String.valueOf(event.optInt("year")),
					Kido.condBold, 27, Kido.AMBER, 0.03f);
			meta.addView(year, new LinearLayout.LayoutParams(Kido.px(100), -2));

			TextView tag = label(event.optString("tag", "FACT"),
					Kido.mono, 13, eventTagColor, 0.04f);
			tag.setGravity(Gravity.CENTER);
			tag.setBackground(outline(Kido.withAlpha(Kido.PANEL, 0.45f), eventTagColor));
			meta.addView(tag, new LinearLayout.LayoutParams(Kido.px(100), Kido.px(28)));
			row.addView(meta);

			TextView description = label(event.optString("title", "Historical event"),
					Kido.mono, 17, Kido.CREAM, 0.01f);
			description.setMaxLines(2);
			description.setLineSpacing(Kido.px(2), 1f);
			LinearLayout.LayoutParams descriptionParams = new LinearLayout.LayoutParams(-1, -2);
			descriptionParams.topMargin = Kido.px(6);
			row.addView(description, descriptionParams);

			eventRows.addView(row, new LinearLayout.LayoutParams(-1, Kido.px(106)));
			if (i < events.length() - 1) {
				View line = new View(getContext());
				line.setBackgroundColor(Kido.withAlpha(Kido.LINE, 0.7f));
				eventRows.addView(line, new LinearLayout.LayoutParams(-1, Kido.px(1)));
			}
		}
		eventScroll.scrollTo(0, 0);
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
