package dev.glidian.kido;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.drawable.GradientDrawable;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.View;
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

/** Three focused calendar instruments: today's date, month grid and historical events. */
final class CalendarView extends FrameLayout {
	private final TraceView frame;
	private final View accent;
	private FrameLayout todayPanel, monthPanel, eventsPanel;
	private TextView monthHeading;
	private CalendarGridView calendarGrid;
	private JSONArray todayEvents;
	private int eventTagColor = Kido.RED;
	private final java.util.ArrayList<TextView> eventTypeLabels = new java.util.ArrayList<>();
	private boolean todayEventsLoaded;
	private YearMonth displayedMonth = YearMonth.now();
	private OnMonthChangedListener monthChangedListener;
	private OnSectionFocusListener sectionFocusListener;
	private int focusedSection = 0;

	interface OnMonthChangedListener { void onMonthChanged(YearMonth month); }
	interface OnSectionFocusListener { void onSectionFocused(); }

	CalendarView(Context context) {
		super(context);
		long started = SystemClock.elapsedRealtime();
		setFocusable(false);
		setDescendantFocusability(FOCUS_AFTER_DESCENDANTS);

		frame = new TraceView(context);
		place(frame, 30, 432, 1840, 608);
		accent = new View(context);
		accent.setBackground(new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
				new int[]{Kido.withAlpha(Kido.LIME, 0.55f), Kido.withAlpha(Kido.AMBER, 0.5f),
						Kido.withAlpha(Kido.RED, 0.55f)}));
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

		buildTodayPanel(context);
		buildMonth(context);
		buildEvents(context);
		buildFooter(context);
		requestInitialFocus();
		android.util.Log.d("KidoCalendar", "Calendar UI construction duration="
				+ (SystemClock.elapsedRealtime() - started) + "ms");
	}

	void setEventTagColor(int color) {
		eventTagColor = color;
		for (TextView label : eventTypeLabels) label.setTextColor(color);
	}

	void setOnMonthChangedListener(OnMonthChangedListener listener) {
		monthChangedListener = listener;
	}

	void setOnSectionFocusListener(OnSectionFocusListener listener) {
		sectionFocusListener = listener;
	}

	void requestInitialFocus() {
		if (todayPanel != null) todayPanel.requestFocus();
	}

	boolean hasSectionFocus() {
		return todayPanel != null && (todayPanel.hasFocus() || monthPanel.hasFocus() || eventsPanel.hasFocus());
	}

	void focusPreviousSection() {
		if (focusedSection > 0) focusSection(focusedSection - 1);
	}

	void focusNextSection() {
		if (focusedSection < 2) focusSection(focusedSection + 1);
	}

	int getFocusedSection() {
		return focusedSection;
	}

	private void focusSection(int section) {
		View target = section == 0 ? todayPanel : section == 1 ? monthPanel : eventsPanel;
		target.requestFocus();
	}

	YearMonth getDisplayedMonth() { return displayedMonth; }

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

	private void buildTodayPanel(Context context) {
		long sectionStartedAt = SystemClock.elapsedRealtime();
		todayPanel = sectionPanel(context, 110, 452, 320, 500, 0);
		LocalDate today = LocalDate.now();
		TextView eyebrow = label("TODAY // LOCAL DATE", Kido.mono, 16, Kido.DIM, 0.08f);
		place(todayPanel, eyebrow, 22, 28, 276, 24);
		TextView day = label(today.format(DateTimeFormatter.ofPattern("dd", Locale.ENGLISH)),
				Kido.condBold, 116, Kido.CREAM, 0f);
		place(todayPanel, day, 18, 86, 280, 138);
		TextView weekday = label(today.format(DateTimeFormatter.ofPattern("EEEE", Locale.ENGLISH))
				.toUpperCase(Locale.ROOT), Kido.condBold, 28, Kido.AMBER, 0.08f);
		place(todayPanel, weekday, 24, 260, 272, 40);
		TextView month = label(today.format(DateTimeFormatter.ofPattern("MMMM", Locale.ENGLISH))
				.toUpperCase(Locale.ROOT), Kido.condBold, 36, Kido.CREAM, 0.06f);
		place(todayPanel, month, 24, 314, 272, 46);
		TextView year = label(String.valueOf(today.getYear()), Kido.mono, 20, Kido.DIM, 0.12f);
		place(todayPanel, year, 26, 374, 260, 28);
		logStage("today section construction", sectionStartedAt);
	}

	private void buildMonth(Context context) {
		long sectionStartedAt = SystemClock.elapsedRealtime();
		monthPanel = sectionPanel(context, 450, 452, 560, 500, 1);
		monthHeading = label("", Kido.condBold, 27, Kido.CREAM, 0.08f);
		place(monthPanel, monthHeading, 24, 24, 510, 38);

		String[] weekdays = {"SUN", "MON", "TUE", "WED", "THU", "FRI", "SAT"};
		int cellWidth = 72;
		for (int i = 0; i < weekdays.length; i++) {
			TextView heading = label(weekdays[i], Kido.mono, 14,
					(i == 0 || i == 6) ? Kido.withAlpha(Kido.AMBER, 0.8f) : Kido.DIM, 0.02f);
			heading.setGravity(Gravity.CENTER);
			place(monthPanel, heading, 22 + i * cellWidth, 88, cellWidth, 24);
		}
		calendarGrid = new CalendarGridView(context);
		place(monthPanel, calendarGrid, 22, 126, 504, 312);
		renderMonth();
		logStage("month section construction", sectionStartedAt);
	}

	private void renderMonth() {
		if (monthPanel == null) return;
		monthHeading.setText(displayedMonth.format(DateTimeFormatter.ofPattern("MMMM yyyy", Locale.ENGLISH))
				.toUpperCase(Locale.ROOT));
		if (calendarGrid != null) calendarGrid.invalidate();
		if (monthChangedListener != null) monthChangedListener.onMonthChanged(displayedMonth);
	}

	private void buildEvents(Context context) {
		long sectionStartedAt = SystemClock.elapsedRealtime();
		eventsPanel = sectionPanel(context, 1030, 452, 780, 500, 2);
		place(eventsPanel, label("WHAT HAPPENED ON THIS DAY", Kido.condBold, 24, Kido.CREAM, 0.1f),
				24, 20, 720, 34);
		LocalDate today = LocalDate.now();
		place(eventsPanel, label(today.format(DateTimeFormatter.ofPattern("dd MMMM", Locale.ENGLISH))
				.toUpperCase(Locale.ROOT), Kido.mono, 17, Kido.DIM, 0.08f), 26, 62, 720, 24);
		ScrollView scroll = new ScrollView(context);
		scroll.setVerticalScrollBarEnabled(false);
		scroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
		LinearLayout rows = new LinearLayout(context);
		rows.setOrientation(LinearLayout.VERTICAL);
		scroll.addView(rows);
		place(eventsPanel, scroll, 18, 104, 744, 320);

		if (!todayEventsLoaded) {
			todayEvents = readEvents(context, today);
			todayEventsLoaded = true;
		}
		if (todayEvents == null || todayEvents.length() == 0) {
			place(eventsPanel, label("NO HISTORICAL RECORD AVAILABLE.", Kido.mono, 18, Kido.DIM),
					24, 150, 700, 34);
		} else {
			JSONObject event = todayEvents.optJSONObject(0);
			if (event != null) {
				LinearLayout row = new LinearLayout(context);
				row.setGravity(Gravity.CENTER_VERTICAL);
				row.setOrientation(LinearLayout.HORIZONTAL);
				row.setPadding(Kido.px(8), Kido.px(6), Kido.px(8), Kido.px(6));

				TextView year = label(String.valueOf(event.optInt("year")), Kido.condBold, 34,
						Kido.AMBER, 0f);
				year.setGravity(Gravity.CENTER);
				row.addView(year, new LinearLayout.LayoutParams(Kido.px(104), -1));

				LinearLayout info = new LinearLayout(context);
				info.setOrientation(LinearLayout.VERTICAL);
				info.setGravity(Gravity.CENTER_VERTICAL);
				TextView type = label(event.optString("tag", "FACT").toUpperCase(Locale.ROOT),
						Kido.mono, 13, eventTagColor, 0.08f);
				eventTypeLabels.add(type);
				TextView message = label(event.optString("title", "Historical event"),
						Kido.mono, 17, Kido.CREAM, 0.01f);
				message.setMaxLines(2);
				message.setEllipsize(android.text.TextUtils.TruncateAt.END);
				info.addView(type, new LinearLayout.LayoutParams(-1, Kido.px(24)));
				info.addView(message, new LinearLayout.LayoutParams(-1, Kido.px(48)));
				row.addView(info, new LinearLayout.LayoutParams(0, -1, 1f));
				rows.addView(row, new LinearLayout.LayoutParams(-1, Kido.px(78)));
				View line = new View(context);
				line.setBackgroundColor(Kido.withAlpha(Kido.LINE, 0.65f));
				rows.addView(line, new LinearLayout.LayoutParams(-1, Kido.px(1)));
			}
		}
		TextView actions = label("ACTIONS  //  COMING SOON", Kido.mono, 14, Kido.DIM, 0.08f);
		place(eventsPanel, actions, 24, 446, 720, 22);
		logStage("events section construction (includes data read/parse)", sectionStartedAt);
	}

	private FrameLayout sectionPanel(Context context, int x, int y, int width, int height, int section) {
		FrameLayout panel = new FrameLayout(context);
		panel.setFocusable(true);
		panel.setFocusableInTouchMode(true);
		panel.setDescendantFocusability(FOCUS_BLOCK_DESCENDANTS);
		panel.setBackground(outline(Kido.PANEL, Kido.LINE));
		place(this, panel, x, y, width, height);
		panel.setOnFocusChangeListener((view, hasFocus) -> {
			if (hasFocus) {
				focusedSection = section;
				panel.setBackground(outline(Kido.ORANGE, Kido.FOCUS_RIM));
				setPanelTextColor(panel, Kido.DARK_TEXT, section);
				if (sectionFocusListener != null) sectionFocusListener.onSectionFocused();
			} else {
				panel.setBackground(outline(Kido.PANEL, Kido.LINE));
				setPanelTextColor(panel, Kido.CREAM, section);
			}
		});
		return panel;
	}

	private void setPanelTextColor(FrameLayout panel, int color, int section) {
		if (section == 1 && calendarGrid != null) calendarGrid.setFocused(color == Kido.DARK_TEXT);
		for (int i = 0; i < panel.getChildCount(); i++) {
			View child = panel.getChildAt(i);
			if (child instanceof TextView) {
				TextView text = (TextView) child;
				if (section == 0) {
					if (text.getTextSize() >= Kido.px(100)) text.setTextColor(color);
					else if (text.getTextSize() >= Kido.px(30)) text.setTextColor(color);
					else text.setTextColor(Kido.withAlpha(Kido.DARK_TEXT, 0.8f));
				} else {
					text.setTextColor(color);
				}
			} else if (child instanceof ScrollView) {
				ViewGroup rows = (ViewGroup) ((ScrollView) child).getChildAt(0);
				for (int r = 0; r < rows.getChildCount(); r++) {
					View row = rows.getChildAt(r);
					if (row instanceof ViewGroup) {
						ViewGroup group = (ViewGroup) row;
						for (int j = 0; j < group.getChildCount(); j++) {
							View item = group.getChildAt(j);
							if (item instanceof TextView) ((TextView) item).setTextColor(color);
							else if (item instanceof ViewGroup) {
								ViewGroup nested = (ViewGroup) item;
								for (int k = 0; k < nested.getChildCount(); k++) {
									View nestedItem = nested.getChildAt(k);
									if (nestedItem instanceof TextView) ((TextView) nestedItem).setTextColor(color);
								}
							}
						}
					}
				}
			}
		}
	}


	private final class CalendarGridView extends View {
		private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
		private final float cellWidth = Kido.px(72);
		private final float cellHeight = Kido.px(52);
		private boolean focused;

		CalendarGridView(Context context) {
			super(context);
			paint.setTypeface(Kido.mono);
			paint.setTextSize(Kido.px(23));
			paint.setTextAlign(Paint.Align.CENTER);
		}

		void setFocused(boolean value) {
			if (focused != value) {
				focused = value;
				invalidate();
			}
		}

		@Override
		protected void onDraw(Canvas canvas) {
			super.onDraw(canvas);
			LocalDate today = LocalDate.now();
			int offset = displayedMonth.atDay(1).getDayOfWeek().getValue() % 7;
			int days = displayedMonth.lengthOfMonth();
			for (int day = 1; day <= days; day++) {
				int slot = offset + day - 1;
				boolean isToday = displayedMonth.equals(YearMonth.from(today)) && day == today.getDayOfMonth();
				paint.setColor(focused ? Kido.DARK_TEXT : isToday ? Kido.LIME : Kido.CREAM);
				float x = (slot % 7 + 0.5f) * cellWidth;
				float y = (slot / 7 + 0.5f) * cellHeight - (paint.ascent() + paint.descent()) / 2f;
				canvas.drawText(String.valueOf(day), x, y, paint);
			}
		}
	}

	private void buildFooter(Context context) {
		place(this, label("◀  系統  SYSTEM", Kido.condBold, 26, Kido.DIM, 0.14f),
				122, 966, 400, 34);
		TextView controls = label("UP // PREVIOUS MONTH       DOWN // NEXT MONTH       OK // CURRENT",
				Kido.mono, 17, Kido.DIM, 0.05f);
		controls.setGravity(Gravity.CENTER);
		place(this, controls, 500, 966, 1000, 34);
		TextView sequence = label("▶  時線  SEQUENCE", Kido.condBold, 26, Kido.DIM, 0.14f);
		sequence.setGravity(Gravity.END);
		place(this, sequence, 122, 966, 1676, 34);
		place(this, new RulerView(context, 440), 36, 446, 64, 580);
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

	private void logStage(String stage, long startedAt) {
		android.util.Log.d("KidoCalendar", stage + " duration="
				+ (SystemClock.elapsedRealtime() - startedAt) + "ms");
	}

	void intro() { intro(null); }
	void intro(Runnable onComplete) { frame.trace(620, onComplete); }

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

	private GradientDrawable outline(int color, int stroke) {
		GradientDrawable drawable = new GradientDrawable();
		drawable.setColor(color);
		drawable.setStroke(Kido.px(2), stroke);
		return drawable;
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
