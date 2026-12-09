package dev.glidian.kido;

import android.content.Context;
import android.os.SystemClock;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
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
	private JSONArray todayEvents;
	private boolean todayEventsLoaded;
	private YearMonth displayedMonth = YearMonth.now();
	private OnMonthChangedListener monthChangedListener;

	interface OnMonthChangedListener {
		void onMonthChanged(YearMonth month);
	}

	CalendarView(Context context) {
		super(context);
		long constructorStartedAt = SystemClock.elapsedRealtime();
		long stageStartedAt = constructorStartedAt;
		setFocusable(true);
		setFocusableInTouchMode(true);
		setDescendantFocusability(FOCUS_BLOCK_DESCENDANTS);

		frame = new TraceView(context);
		place(frame, 30, 432, 1840, 608);
		logStage("frame", stageStartedAt);
		stageStartedAt = SystemClock.elapsedRealtime();

		accent = new View(context);
		accent.setBackground(new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
				new int[]{Kido.withAlpha(Kido.LIME, 0.55f), Kido.withAlpha(Kido.AMBER, 0.5f),
						Kido.withAlpha(Kido.RED, 0.55f)}));
		accent.setPivotX(0);
		accent.setScaleX(1f);
		place(accent, 30, 344, 1500, 8);
		logStage("accent", stageStartedAt);
		stageStartedAt = SystemClock.elapsedRealtime();

		LinearLayout title = new LinearLayout(context);
		title.setOrientation(LinearLayout.HORIZONTAL);
		title.setGravity(Gravity.BOTTOM);
		title.addView(label("事象", Kido.mincho, 46, Kido.AMBER));
		title.addView(gap(18));
		title.addView(label("EVENT ARCHIVE", Kido.condBold, 30, Kido.INK, 0.14f));
		title.addView(gap(14));
		title.addView(label("SEC-06", Kido.mono, 22, Kido.DIM));
		place(title, 120, 360, -1, 58);
		logStage("title", stageStartedAt);

		stageStartedAt = SystemClock.elapsedRealtime();
		renderMonth();
		logStage("renderMonth", stageStartedAt);

		stageStartedAt = SystemClock.elapsedRealtime();
		buildEvents(context);
		logStage("buildEvents", stageStartedAt);

		stageStartedAt = SystemClock.elapsedRealtime();
		buildHints();
		logStage("buildHints", stageStartedAt);

		stageStartedAt = SystemClock.elapsedRealtime();
		place(new RulerView(context, 440), 36, 446, 64, 580);
		logStage("ruler", stageStartedAt);
		logStage("CONSTRUCTOR TOTAL", constructorStartedAt);
	}

	private void buildHints() {
		TextView system = label("◀  系統  SYSTEM", Kido.condBold, 26, Kido.DIM, 0.14f);
		place(system, 122, 966, 400, 34);

		TextView monthControls = label("UP // PREVIOUS       DOWN // NEXT       OK // CURRENT",
				Kido.mono, 20, Kido.DIM, 0.08f);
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

	void previousMonth() {
		displayedMonth = displayedMonth.minusMonths(1);
		renderMonth();
	}

	void nextMonth() {
		displayedMonth = displayedMonth.plusMonths(1);
		renderMonth();
	}

	void resetMonth() {
		YearMonth current = YearMonth.now();
		if (!displayedMonth.equals(current)) {
			displayedMonth = current;
			renderMonth();
		}
	}

	private void buildMonth(Context context) {
		long buildStartedAt = SystemClock.elapsedRealtime();
		long stageStartedAt = buildStartedAt;
		YearMonth month = displayedMonth;
		LocalDate today = LocalDate.now();

		monthPanel = panel();
		place(monthPanel, 110, 452, 770, 500);
		place(monthPanel, label(month.format(DateTimeFormatter.ofPattern("MMMM yyyy", Locale.ENGLISH))
				.toUpperCase(Locale.ROOT), Kido.condBold, 30, Kido.INK, 0.12f),
				28, 22, 460, 42);
		logStage("month panel/header", stageStartedAt);
		stageStartedAt = SystemClock.elapsedRealtime();

		TextView todayTag = label("TODAY", Kido.mono, 18, Kido.LIME, 0.1f);
		todayTag.setGravity(Gravity.CENTER);
		todayTag.setVisibility(month.equals(YearMonth.from(today)) ? View.VISIBLE : View.INVISIBLE);
		todayTag.setBackground(outline(Kido.withAlpha(Kido.LIME, 0.10f), Kido.LIME));
		place(monthPanel, todayTag, 630, 22, 104, 34);

		String[] weekdays = {"SUN", "MON", "TUE", "WED", "THU", "FRI", "SAT"};
		int cellWidth = 100;
		for (int i = 0; i < weekdays.length; i++) {
			boolean isWeekend = i == 0 || i == 6;
			TextView day = label(weekdays[i], Kido.mono, 17,
					isWeekend ? Kido.withAlpha(Kido.AMBER, 0.78f) : Kido.DIM, 0.06f);
			day.setGravity(Gravity.CENTER);
			place(monthPanel, day, 28 + i * cellWidth, 86, cellWidth, 28);
		}
		logStage("weekday headers (7)", stageStartedAt);
		stageStartedAt = SystemClock.elapsedRealtime();

		int offset = month.atDay(1).getDayOfWeek().getValue() % 7;
		LocalDate firstVisibleDate = month.atDay(1).minusDays(offset);
		for (int slot = 0; slot < 42; slot++) {
			LocalDate date = firstVisibleDate.plusDays(slot);
			int column = slot % 7;
			int row = slot / 7;
			boolean isCurrentMonth = YearMonth.from(date).equals(month);
			boolean isToday = isCurrentMonth && date.equals(today);
			boolean isWeekend = column == 0 || column == 6;
			int textColor = isToday ? Kido.VOID
					: isCurrentMonth ? Kido.CREAM : Kido.withAlpha(Kido.DIM, 0.22f);
			TextView cell = label(String.format(Locale.ROOT, "%02d", date.getDayOfMonth()),
					Kido.mono, 24, textColor, 0.02f);
			cell.setGravity(Gravity.CENTER);
			if (isToday) {
				cell.setBackground(outline(Kido.LIME, Kido.LIME));
				cell.setShadowLayer(Kido.px(12), 0, 0, Kido.withAlpha(Kido.LIME, 0.6f));
			} else if (isWeekend && isCurrentMonth) {
				cell.setBackground(outline(Kido.withAlpha(Kido.AMBER, 0.07f),
						Kido.withAlpha(Kido.AMBER, 0.35f)));
			} else {
				float fillAlpha = isCurrentMonth ? 0.35f : 0.04f;
				float lineAlpha = isCurrentMonth ? 0.65f : 0.08f;
				cell.setBackground(outline(Kido.withAlpha(Kido.PANEL, fillAlpha),
						Kido.withAlpha(Kido.LINE, lineAlpha)));
			}
			place(monthPanel, cell, 28 + column * cellWidth, 124 + row * 54, 88, 46);
		}

		logStage("date cells (42)", stageStartedAt);
		stageStartedAt = SystemClock.elapsedRealtime();
		TextView note = label("MONTH CYCLE  //  READ ONLY", Kido.mono, 16, Kido.DIM, 0.06f);
		place(monthPanel, note, 28, 462, -1, 24);
		logStage("month footer", stageStartedAt);
		logStage("buildMonth TOTAL", buildStartedAt);
	}

	void setEventTagColor(int color) {
		eventTagColor = color;
	}

	private void buildEvents(Context context) {
		long buildStartedAt = SystemClock.elapsedRealtime();
		long stageStartedAt = buildStartedAt;
		LocalDate today = LocalDate.now();
		FrameLayout panel = panel();
		place(panel, 910, 452, 900, 500);

		place(panel, label("本日", Kido.mincho, 30, Kido.AMBER), 24, 14, 80, 42);
		place(panel, label("WHAT HAPPENED ON THIS DAY", Kido.condBold, 26, Kido.INK, 0.12f),
				104, 22, 640, 34);
		String date = today.format(DateTimeFormatter.ofPattern("EEEE // dd MMMM yyyy", Locale.ENGLISH))
				.toUpperCase(Locale.ROOT);
		place(panel, label(date, Kido.mono, 17, Kido.DIM, 0.05f), 26, 66, 820, 26);
		View divider = new View(context);
		divider.setBackgroundColor(Kido.LINE);
		place(panel, divider, 24, 102, 850, 2);

		LinearLayout rows = new LinearLayout(context);
		rows.setOrientation(LinearLayout.VERTICAL);
		ScrollView scroll = new ScrollView(context);
		scroll.setVerticalScrollBarEnabled(false);
		scroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
		scroll.addView(rows);
		place(panel, scroll, 20, 116, 860, 360);

		logStage("events panel/scroller", stageStartedAt);
		stageStartedAt = SystemClock.elapsedRealtime();
		if (!todayEventsLoaded) {
			todayEvents = readEvents(context, today);
			todayEventsLoaded = true;
		}
		JSONArray events = todayEvents;
		logStage("today events lookup (cached)", stageStartedAt);
		stageStartedAt = SystemClock.elapsedRealtime();
		if (events == null || events.length() == 0) {
			TextView empty = label("NO LOCAL EVENTS FOR THIS DATE.", Kido.mono, 20, Kido.DIM, 0.06f);
			empty.setGravity(Gravity.CENTER_VERTICAL);
			rows.addView(empty, new LinearLayout.LayoutParams(-1, Kido.px(90)));
			logStage("event rows (empty)", stageStartedAt);
			logStage("buildEvents TOTAL", buildStartedAt);
			return;
		}

		for (int i = 0; i < events.length(); i++) {
			JSONObject event = events.optJSONObject(i);
			if (event == null) continue;
			LinearLayout row = new LinearLayout(context);
			row.setOrientation(LinearLayout.HORIZONTAL);
			row.setGravity(Gravity.CENTER_VERTICAL);
			row.setPadding(Kido.px(8), Kido.px(6), Kido.px(12), Kido.px(6));

			TextView year = label(String.valueOf(event.optInt("year")), Kido.condBold, 34,
					Kido.AMBER, 0.04f);
			year.setGravity(Gravity.CENTER);
			LinearLayout.LayoutParams yearParams = new LinearLayout.LayoutParams(Kido.px(96), -1);
			row.addView(year, yearParams);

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
			rows.addView(row, new LinearLayout.LayoutParams(-1, Kido.px(88)));

			if (i < events.length() - 1) {
				View line = new View(context);
				line.setBackgroundColor(Kido.withAlpha(Kido.LINE, 0.7f));
				rows.addView(line, new LinearLayout.LayoutParams(-1, Kido.px(1)));
			}
		}
		logStage("event rows (" + events.length() + ")", stageStartedAt);
		logStage("buildEvents TOTAL", buildStartedAt);
	}

	private JSONArray readEvents(Context context, LocalDate date) {
		String assetPath = "calendar/" + date.getMonthValue() + ".json";
		StringBuilder json = new StringBuilder();
		long readStartedAt = SystemClock.elapsedRealtime();
		try (InputStream input = context.getAssets().open(assetPath);
				BufferedReader reader = new BufferedReader(new InputStreamReader(input, "UTF-8"))) {
			String line;
			while ((line = reader.readLine()) != null) json.append(line);
		} catch (Exception ignored) {
			logStage("events asset read (" + assetPath + ")", readStartedAt);
			return null;
		}
		logStage("events asset read (" + assetPath + ")", readStartedAt);

		long parseStartedAt = SystemClock.elapsedRealtime();
		try {
			JSONObject month = new JSONObject(json.toString());
			String dayKey = date.format(DateTimeFormatter.ofPattern("dd", Locale.ROOT));
			JSONArray events = month.optJSONArray(dayKey);
			logStage("events JSON parse + day lookup", parseStartedAt);
			return events;
		} catch (Exception ignored) {
			logStage("events JSON parse + day lookup", parseStartedAt);
			return null;
		}
	}

	void intro() {
		intro(null);
	}

	void intro(Runnable onComplete) {
		frame.trace(620, onComplete);
	}

	private void logStage(String stage, long startedAt) {
		android.util.Log.d("KidoCalendar", stage + " duration="
				+ (SystemClock.elapsedRealtime() - startedAt) + "ms");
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
