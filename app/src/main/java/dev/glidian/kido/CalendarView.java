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

/** Read-only current-month calendar and locally bundled historical events. */
final class CalendarView extends FrameLayout {
	private int eventTagColor = Kido.RED;
	private final TraceView frame;
	private final View accent;
	private FrameLayout monthPanel;
	private FrameLayout eventPanel;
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
		title.addView(gap(14));
		title.addView(label("SEC-06", Kido.mono, 22, Kido.DIM));
		place(title, 120, 360, -1, 58);

		renderMonth();
		buildEvents(context);
		buildHints();
		place(new RulerView(context, 440), 36, 446, 64, 580);
	}

	private void buildHints() {
		TextView system = label("◀  系統  SYSTEM", Kido.condBold, 26, Kido.DIM, 0.14f);
		place(system, 122, 966, 400, 34);

		TextView monthControls = label("D-PAD // DATE       OK // SELECT       HOLD OK // TODAY       BACK // EXIT",
				Kido.mono, 18, Kido.DIM, 0.05f);
		monthControls.setGravity(Gravity.CENTER);
		place(monthControls, 500, 966, 1000, 34);
		
		TextView sequence = label("▶  時線  SEQUENCE", Kido.condBold, 26, Kido.DIM, 0.14f);
		sequence.setGravity(Gravity.END);
		place(sequence, 122, 966, 1676, 34);
	}

	private void renderMonth() {
		if (monthPanel != null) removeView(monthPanel);
		buildMonth(getContext());
		if (monthChangedListener != null) monthChangedListener.onMonthChanged(displayedMonth);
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
			renderMonth();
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
		renderMonth();
		updateEvents(selectedDate);
	}

	private void buildMonth(Context context) {
		YearMonth month = displayedMonth;
		LocalDate today = LocalDate.now();

		monthPanel = panel();
		place(monthPanel, 110, 452, 770, 500);
		place(monthPanel, label(month.format(DateTimeFormatter.ofPattern("MMMM yyyy", Locale.ENGLISH))
				.toUpperCase(Locale.ROOT), Kido.condBold, 30, Kido.INK, 0.12f),
				28, 22, 460, 42);

		TextView todayTag = label("TODAY", Kido.mono, 18, Kido.LIME, 0.1f);
		todayTag.setGravity(Gravity.CENTER);
		todayTag.setVisibility(month.equals(YearMonth.from(today)) ? View.VISIBLE : View.INVISIBLE);
		todayTag.setBackground(outline(Kido.withAlpha(Kido.LIME, 0.10f), Kido.LIME));
		place(monthPanel, todayTag, 630, 22, 104, 34);

		String[] weekdays = {"SUN", "MON", "TUE", "WED", "THU", "FRI", "SAT"};
		int cellWidth = 100;
		for (int i = 0; i < weekdays.length; i++) {
			TextView day = label(weekdays[i], Kido.mono, 17, Kido.DIM, 0.06f);
			day.setGravity(Gravity.CENTER);
			place(monthPanel, day, 28 + i * cellWidth, 86, cellWidth, 28);
		}

		int offset = month.atDay(1).getDayOfWeek().getValue() % 7;
		for (int day = 1; day <= month.lengthOfMonth(); day++) {
			int slot = offset + day - 1;
			int column = slot % 7;
			int row = slot / 7;
			LocalDate date = month.atDay(day);
			TextView cell = label(String.format(Locale.ROOT, "%02d", day),
					Kido.mono, 24, Kido.CREAM, 0.02f);
			cell.setGravity(Gravity.CENTER);
			cell.setTag(date);
			place(monthPanel, cell, 28 + column * cellWidth, 124 + row * 54, 88, 46);
		}

		TextView note = label("LEFT/RIGHT // DAY       UP/DOWN // WEEK", Kido.mono, 14, Kido.DIM, 0.04f);
		place(monthPanel, note, 28, 462, -1, 24);
		updateDateStyles();
	}

	private void updateDateStyles() {
		if (monthPanel == null) return;
		LocalDate today = LocalDate.now();
		for (int i = 0; i < monthPanel.getChildCount(); i++) {
			View child = monthPanel.getChildAt(i);
			if (!(child instanceof TextView) || !(child.getTag() instanceof LocalDate)) continue;
			TextView cell = (TextView) child;
			LocalDate date = (LocalDate) child.getTag();
			boolean isToday = date.equals(today);
			boolean focused = date.equals(focusedDate);
			boolean selected = date.equals(selectedDate);
			int fill = isToday ? Kido.LIME : focused ? Kido.withAlpha(Kido.AMBER, 0.24f)
					: selected ? Kido.withAlpha(Kido.CYAN, 0.16f) : Kido.withAlpha(Kido.PANEL, 0.35f);
			int stroke = focused ? Kido.AMBER : isToday ? Kido.LIME
					: selected ? Kido.CYAN : Kido.withAlpha(Kido.LINE, 0.65f);
			cell.setTextColor(isToday ? Kido.VOID : Kido.CREAM);
			cell.setBackground(outline(fill, stroke));
			if (focused || isToday) cell.setShadowLayer(Kido.px(focused ? 12 : 9), 0, 0,
					Kido.withAlpha(stroke, focused ? 0.65f : 0.5f));
			else cell.setShadowLayer(0, 0, 0, 0);
		}
	}

	void setEventTagColor(int color) {
		eventTagColor = color;
	}

	private void buildEvents(Context context) {
		eventPanel = panel();
		place(eventPanel, 910, 452, 900, 500);

		place(eventPanel, label("本日", Kido.mincho, 30, Kido.AMBER), 24, 14, 80, 42);
		place(eventPanel, label("WHAT HAPPENED ON THIS DAY", Kido.condBold, 26, Kido.INK, 0.12f),
				104, 22, 640, 34);
		eventDateLabel = label("", Kido.mono, 17, Kido.DIM, 0.05f);
		place(eventPanel, eventDateLabel, 26, 66, 820, 26);
		View divider = new View(context);
		divider.setBackgroundColor(Kido.LINE);
		place(eventPanel, divider, 24, 102, 850, 2);

		eventRows = new LinearLayout(context);
		eventRows.setOrientation(LinearLayout.VERTICAL);
		eventScroll = new ScrollView(context);
		eventScroll.setVerticalScrollBarEnabled(false);
		eventScroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
		eventScroll.addView(eventRows);
		place(eventPanel, eventScroll, 20, 116, 860, 360);
		updateEvents(selectedDate);
	}

	private void updateEvents(LocalDate date) {
		if (eventRows == null) return;
		eventRows.removeAllViews();
		eventDateLabel.setText(date.format(DateTimeFormatter.ofPattern("EEEE // dd MMMM yyyy", Locale.ENGLISH))
				.toUpperCase(Locale.ROOT));
		JSONArray events = readEvents(getContext(), date);
		if (events == null || events.length() == 0) {
			TextView empty = label("NO LOCAL EVENTS FOR THIS DATE.", Kido.mono, 20, Kido.DIM, 0.06f);
			empty.setGravity(Gravity.CENTER_VERTICAL);
			eventRows.addView(empty, new LinearLayout.LayoutParams(-1, Kido.px(90)));
			eventScroll.scrollTo(0, 0);
			return;
		}

		for (int i = 0; i < events.length(); i++) {
			JSONObject event = events.optJSONObject(i);
			if (event == null) continue;
			LinearLayout row = new LinearLayout(getContext());
			row.setOrientation(LinearLayout.HORIZONTAL);
			row.setGravity(Gravity.CENTER_VERTICAL);
			row.setPadding(Kido.px(8), Kido.px(6), Kido.px(12), Kido.px(6));

			TextView year = label(String.valueOf(event.optInt("year")), Kido.condBold, 34,
					Kido.AMBER, 0.04f);
			year.setGravity(Gravity.CENTER);
			row.addView(year, new LinearLayout.LayoutParams(Kido.px(96), -1));

			TextView tag = label(event.optString("tag", "FACT"), Kido.mono, 15, eventTagColor, 0.04f);
			tag.setGravity(Gravity.CENTER);
			tag.setBackground(outline(Kido.withAlpha(Kido.PANEL, 0.35f), eventTagColor));
			LinearLayout.LayoutParams tagParams = new LinearLayout.LayoutParams(Kido.px(92), Kido.px(32));
			tagParams.rightMargin = Kido.px(14);
			row.addView(tag, tagParams);

			TextView description = label(event.optString("title", "Historical event"),
					Kido.mono, 20, Kido.CREAM, 0.02f);
			description.setGravity(Gravity.CENTER_VERTICAL);
			row.addView(description, new LinearLayout.LayoutParams(0, -1, 1f));
			eventRows.addView(row, new LinearLayout.LayoutParams(-1, Kido.px(88)));

			if (i < events.length() - 1) {
				View line = new View(getContext());
				line.setBackgroundColor(Kido.withAlpha(Kido.LINE, 0.7f));
				eventRows.addView(line, new LinearLayout.LayoutParams(-1, Kido.px(1)));
			}
		}
		eventScroll.scrollTo(0, 0);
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
