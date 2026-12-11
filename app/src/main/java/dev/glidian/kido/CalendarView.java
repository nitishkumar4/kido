package dev.glidian.kido;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.drawable.GradientDrawable;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/** Three focused calendar instruments: today's date, month grid and historical events. */
final class CalendarView extends FrameLayout {
	private static final Map<Integer, JSONObject> MONTH_EVENT_CACHE = new HashMap<>();
	private static final String[] WEEKDAY_NAMES = {
			"MONDAY", "TUESDAY", "WEDNESDAY", "THURSDAY", "FRIDAY", "SATURDAY", "SUNDAY"
	};
	private static final String[] MONTH_NAMES = {
			"JANUARY", "FEBRUARY", "MARCH", "APRIL", "MAY", "JUNE",
			"JULY", "AUGUST", "SEPTEMBER", "OCTOBER", "NOVEMBER", "DECEMBER"
	};
	private static final String[] MONTH_KANJI = {
			"一月", "二月", "三月", "四月", "五月", "六月",
			"七月", "八月", "九月", "十月", "十一月", "十二月"
	};
	private final TraceView frame;
	private final View accent;
	private FrameLayout todayPanel, weekdayPanel, monthPanel, monthNamePanel, eventsHeaderPanel, eventsInfoPanel;
	private TodayPanelView weekdayCanvas;
	private TodayPanelView todayCanvas;
	private TextView monthHeading;
	private CalendarGridView calendarGrid;
	private JSONArray todayEvents;
	private EventPanelView eventsHeaderCanvas, eventsInfoCanvas;
	private TextView eventsInfoTag;
	private int eventIndex;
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
		android.util.Log.d("KidoCalendar", "Calendar UI construction duration="
				+ (SystemClock.elapsedRealtime() - started) + "ms");
	}

	boolean nextEvent() {
		if (todayEvents == null || todayEvents.length() < 2) return false;
		eventIndex = (eventIndex + 1) % todayEvents.length();
		if (eventsHeaderCanvas != null) eventsHeaderCanvas.setEvent(todayEvents.optJSONObject(eventIndex));
		if (eventsInfoCanvas != null) eventsInfoCanvas.setEvent(todayEvents.optJSONObject(eventIndex));
		updateEventTag();
		return true;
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
		return todayPanel != null && (todayPanel.hasFocus() || weekdayPanel.hasFocus() || monthPanel.hasFocus() || eventsHeaderPanel.hasFocus() || eventsInfoPanel.hasFocus());
	}

	boolean isWeekdayPanelFocused() {
		return weekdayPanel != null && weekdayPanel.hasFocus();
	}

	void focusWeekdayPanel() {
		if (weekdayPanel != null) weekdayPanel.requestFocus();
	}

	void focusDatePanel() {
		if (todayPanel != null) todayPanel.requestFocus();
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
		View target = section == 0 ? todayPanel : section == 1 ? monthPanel : eventsHeaderPanel;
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
		long stageStartedAt = SystemClock.elapsedRealtime();
		todayPanel = sectionPanel(context, 110, 452, 320, 245, 0);
		weekdayPanel = sectionPanel(context, 110, 707, 320, 245, 0);
		logStage("today panel containers setup", stageStartedAt);

		stageStartedAt = SystemClock.elapsedRealtime();
		todayCanvas = new TodayPanelView(context, false);
		weekdayCanvas = new TodayPanelView(context, true);
		logStage("today canvas initialization", stageStartedAt);

		stageStartedAt = SystemClock.elapsedRealtime();
		place(todayPanel, todayCanvas, 0, 0, 320, 245);
		place(weekdayPanel, weekdayCanvas, 0, 0, 320, 245);
		logStage("today canvas attachment", stageStartedAt);
		logStage("today section construction", sectionStartedAt);
	}

	private void buildMonth(Context context) {
		long sectionStartedAt = SystemClock.elapsedRealtime();
		monthPanel = sectionPanel(context, 450, 452, 560, 405, 1);
		monthNamePanel = new FrameLayout(context);
		monthNamePanel.setFocusable(false);
		monthNamePanel.setBackground(outline(Kido.PANEL, Kido.LINE));
		place(this, monthNamePanel, 450, 869, 560, 83);

		TextView previousArrow = label("▲", Kido.mono, 30, Kido.AMBER);
		previousArrow.setGravity(Gravity.CENTER);
		place(monthNamePanel, previousArrow, 18, 0, 64, 83);

		monthHeading = label("", Kido.condBold, 32, Kido.CREAM, 0.08f);
		monthHeading.setGravity(Gravity.CENTER);
		place(monthNamePanel, monthHeading, 82, 0, 396, 83);

		TextView nextArrow = label("▼", Kido.mono, 30, Kido.AMBER);
		nextArrow.setGravity(Gravity.CENTER);
		place(monthNamePanel, nextArrow, 478, 0, 64, 83);

		calendarGrid = new CalendarGridView(context);
		place(monthPanel, calendarGrid, 28, 37, 504, 330);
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
		eventsHeaderPanel = sectionPanel(context, 1030, 452, 780, 245, 2);
		eventsInfoPanel = sectionPanel(context, 1030, 707, 780, 190, 2);

		if (!todayEventsLoaded) {
			todayEvents = readEvents(context, LocalDate.now());
			todayEventsLoaded = true;
		}
		eventIndex = 0;
		eventsHeaderCanvas = new EventPanelView(context, true);
		eventsInfoCanvas = new EventPanelView(context, false);
		place(eventsHeaderPanel, eventsHeaderCanvas, 0, 0, 780, 245);
		place(eventsInfoPanel, eventsInfoCanvas, 0, 0, 780, 190);
		place(this, new MagiFormationView(context), 1030, 902, 780, 44);
		eventsInfoTag = label("", Kido.condBold, 34, Kido.AMBER);
		eventsInfoTag.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
		place(this, eventsInfoTag, 1030, 902, 780, 44);
		updateEventTag();
		logStage("events section construction (includes cached data lookup)", sectionStartedAt);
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
		if (section == 0) {
			if (todayCanvas != null) todayCanvas.setFocused(panel == todayPanel && color == Kido.DARK_TEXT);
			if (weekdayCanvas != null) weekdayCanvas.setFocused(panel == weekdayPanel && color == Kido.DARK_TEXT);
		}
		if (section == 1 && calendarGrid != null) calendarGrid.setFocused(color == Kido.DARK_TEXT);
		if (section == 2) {
			if (eventsHeaderCanvas != null) eventsHeaderCanvas.setFocused(panel == eventsHeaderPanel && color == Kido.DARK_TEXT);
			if (eventsInfoCanvas != null) eventsInfoCanvas.setFocused(panel == eventsInfoPanel && color == Kido.DARK_TEXT);
		}
		for (int i = 0; i < panel.getChildCount(); i++) {
			View child = panel.getChildAt(i);
			if (child instanceof TextView) {
				TextView text = (TextView) child;
				if (section == 0 && text.getTextSize() < Kido.px(30)) {
					text.setTextColor(Kido.withAlpha(Kido.DARK_TEXT, 0.8f));
				} else {
					text.setTextColor(color);
				}
			}
		}
	}


	private final class MagiFormationView extends View {
		private final Paint framePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
		private final Paint scanPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
		private final Paint glowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
		private final Runnable animationTick = new Runnable() {
			@Override
			public void run() {
				invalidate();
				postDelayed(this, 100);
			}
		};
		private long animationStart;

		MagiFormationView(Context context) {
			super(context);
			setFocusable(false);
			framePaint.setStyle(Paint.Style.STROKE);
			framePaint.setStrokeWidth(Kido.px(1.5f));
			scanPaint.setStyle(Paint.Style.FILL);
			glowPaint.setStyle(Paint.Style.FILL);
		}

		@Override
		protected void onAttachedToWindow() {
			super.onAttachedToWindow();
			animationStart = SystemClock.uptimeMillis();
			removeCallbacks(animationTick);
			post(animationTick);
		}

		@Override
		protected void onDetachedFromWindow() {
			removeCallbacks(animationTick);
			super.onDetachedFromWindow();
		}

		@Override
		protected void onDraw(Canvas canvas) {
			super.onDraw(canvas);
			float h = getHeight();
			float mid = h / 2f;
			float left = Kido.px(8);
			float tagWidth = eventsInfoTag != null && eventsInfoTag.getText().length() > 0
					? eventsInfoTag.getPaint().measureText(eventsInfoTag.getText().toString()) : 0f;
			float right = getWidth() - tagWidth - Kido.px(28);
			if (right <= left + Kido.px(80)) return;
			float elapsed = (SystemClock.uptimeMillis() - animationStart) / 1000f;
			float width = right - left;

			// Cyberpunk HUD rails: broken neon frame, corner cuts and a travelling scan beam.
			framePaint.setColor(Kido.withAlpha(Kido.LIME, 0.55f));
			float cut = Kido.px(12);
			float top = Kido.px(4);
			float bottom = h - Kido.px(4);
			canvas.drawLine(left, top, left + cut, top, framePaint);
			canvas.drawLine(left, top, left, mid - Kido.px(5), framePaint);
			canvas.drawLine(left, mid + Kido.px(5), left, bottom, framePaint);
			canvas.drawLine(left, bottom, left + cut, bottom, framePaint);
			canvas.drawLine(right - cut, top, right, top, framePaint);
			canvas.drawLine(right, top, right, mid - Kido.px(5), framePaint);
			canvas.drawLine(right, mid + Kido.px(5), right, bottom, framePaint);
			canvas.drawLine(right - cut, bottom, right, bottom, framePaint);

			// Broken baseline with small data ticks keeps the display technical, not ornamental.
			float railLeft = left + Kido.px(22);
			float railRight = right - Kido.px(22);
			framePaint.setColor(Kido.withAlpha(Kido.AMBER, 0.42f));
			canvas.drawLine(railLeft, mid, railRight, mid, framePaint);
			for (int i = 0; i < 3; i++) {
				float x = railLeft + width * (0.18f + i * 0.23f);
				canvas.drawLine(x, mid - Kido.px(5), x, mid + Kido.px(5), framePaint);
			}

			// A sharp scan column sweeps across the rail; its head flashes amber.
			float scanTravel = (elapsed * 0.34f) % 1f;
			float scanX = railLeft + scanTravel * (railRight - railLeft);
			float beamWidth = Kido.px(18);
			glowPaint.setColor(Kido.withAlpha(Kido.LIME, 0.13f));
			canvas.drawRect(scanX - beamWidth, top + Kido.px(2),
					scanX + beamWidth, bottom - Kido.px(2), glowPaint);
			scanPaint.setColor(Kido.LIME);
			canvas.drawRect(scanX - Kido.px(1), top + Kido.px(3),
					scanX + Kido.px(1), bottom - Kido.px(3), scanPaint);
			scanPaint.setColor(Kido.AMBER);
			canvas.drawRect(scanX - Kido.px(3), mid - Kido.px(3),
					scanX + Kido.px(3), mid + Kido.px(3), scanPaint);

			// Brief offset glitch bars pulse at fixed HUD coordinates.
			float glitch = (float) Math.sin(elapsed * 5.1f);
			if (glitch > 0.72f) {
				float gx = railLeft + (float) Math.abs(Math.sin(elapsed * 1.7f)) * (railRight - railLeft - Kido.px(34));
				scanPaint.setColor(Kido.withAlpha(Kido.AMBER, 0.9f));
				canvas.drawRect(gx, mid - Kido.px(9), gx + Kido.px(22), mid - Kido.px(7), scanPaint);
				scanPaint.setColor(Kido.withAlpha(Kido.LIME, 0.85f));
				canvas.drawRect(gx + Kido.px(8), mid + Kido.px(7), gx + Kido.px(34), mid + Kido.px(9), scanPaint);
			}
		}
	}

	private final class EventPanelView extends View {
		private final Paint headingPaint = createPaint(Kido.mono, 18, Kido.DIM);
		private final Paint yearPaint = createPaint(Kido.condBold, 245, Kido.AMBER);
		private final Paint tagPaint = createPaint(Kido.condBold, 34, Kido.AMBER);
		private final Paint messagePaint = createPaint(Kido.mono, 27, Kido.CREAM);
		private final String heading = "WHAT HAPPENED ON THIS DAY";
		private final boolean headerPanel;
		private String yearText = "";
		private String tagText = "";
		private String[] messageLines = new String[0];
		private int revealedCharacters;
		private int totalCharacters;
		private Runnable typingTask;
		private boolean focused;

		EventPanelView(Context context, boolean headerPanel) {
			super(context);
			this.headerPanel = headerPanel;
			setFocusable(false);
			setEvent(todayEvents != null ? todayEvents.optJSONObject(0) : null);
		}

		void setFocused(boolean value) {
			if (focused != value) {
				focused = value;
				invalidate();
			}
		}

		void setEvent(JSONObject event) {
			if (typingTask != null) removeCallbacks(typingTask);
			if (event == null) {
				yearText = "";
				tagText = "";
				messageLines = new String[]{"NO HISTORICAL RECORD AVAILABLE."};
			} else {
				yearText = String.valueOf(event.optInt("year"));
				tagText = event.optString("tag", "FACT").toUpperCase(Locale.ROOT);
				messageLines = wrapMessage(event.optString("title", "Historical event"));
			}
			totalCharacters = 0;
			for (String line : messageLines) totalCharacters += line.length();
			revealedCharacters = headerPanel ? totalCharacters : 0;
			invalidate();
			if (!headerPanel) startTyping();
		}

		private void startTyping() {
			typingTask = new Runnable() {
				@Override
				public void run() {
					if (revealedCharacters >= totalCharacters) return;
					revealedCharacters++;
					invalidate();
					postDelayed(this, 24);
				}
			};
			if (totalCharacters > 0) post(typingTask);
		}

		@Override
		protected void onDetachedFromWindow() {
			if (typingTask != null) removeCallbacks(typingTask);
			super.onDetachedFromWindow();
		}

		private String[] wrapMessage(String message) {
			java.util.ArrayList<String> lines = new java.util.ArrayList<>();
			StringBuilder line = new StringBuilder();
			float maxWidth = Kido.px(680);
			for (String word : message.split("\\s+")) {
				String candidate = line.length() == 0 ? word : line + " " + word;
				if (line.length() > 0 && messagePaint.measureText(candidate) > maxWidth) {
					lines.add(line.toString());
					line.setLength(0);
				}
				if (line.length() > 0) line.append(' ');
				line.append(word);
				if (lines.size() == 3) break;
			}
			if (line.length() > 0 && lines.size() < 3) lines.add(line.toString());
			return lines.toArray(new String[0]);
		}

		@Override
		protected void onDraw(Canvas canvas) {
			super.onDraw(canvas);
			if (headerPanel) {
				int headingColor = headingPaint.getColor();
				int yearColor = yearPaint.getColor();
				int tagColor = tagPaint.getColor();
				if (focused) {
					headingPaint.setColor(Kido.DARK_TEXT);
					yearPaint.setColor(Kido.DARK_TEXT);
					tagPaint.setColor(Kido.DARK_TEXT);
				}
				canvas.drawText(heading, Kido.px(24), Kido.px(54), headingPaint);
				if (!yearText.isEmpty()) {
					float yearCenter = getHeight() / 2f;
					float yearBaseline = yearCenter - (yearPaint.ascent() + yearPaint.descent()) / 2f;
					yearPaint.setTextAlign(Paint.Align.RIGHT);
					canvas.drawText(yearText, getWidth() - Kido.px(28), yearBaseline, yearPaint);
					yearPaint.setTextAlign(Paint.Align.LEFT);
					
				}
				headingPaint.setColor(headingColor);
				yearPaint.setColor(yearColor);
				tagPaint.setColor(tagColor);
				return;
			}

			int messageColor = messagePaint.getColor();
			messagePaint.setColor(focused ? Kido.DARK_TEXT : Kido.LIME);
			float baseline = Kido.px(54);
			float lineHeight = Kido.px(40);
			int remaining = revealedCharacters;
			if (messageLines.length > 0) {
				canvas.drawText("▶", Kido.px(28), baseline, messagePaint);
				int visible = Math.min(messageLines[0].length(), remaining);
				if (visible > 0) {
					canvas.drawText(messageLines[0], 0, visible, Kido.px(64), baseline, messagePaint);
				}
				remaining -= visible;
				baseline += lineHeight;
				for (int i = 1; i < messageLines.length; i++) {
					visible = Math.min(messageLines[i].length(), remaining);
					if (visible > 0) {
						canvas.drawText(messageLines[i], 0, visible, Kido.px(28), baseline, messagePaint);
					}
					remaining -= visible;
					baseline += lineHeight;
				}
			}
			Paint hintPaint = createPaint(Kido.mono, 16, focused ? Kido.DARK_TEXT : Kido.DIM);
			hintPaint.setTextAlign(Paint.Align.RIGHT);
			canvas.drawText("PRESS OK", getWidth() - Kido.px(24), getHeight() - Kido.px(20), hintPaint);
			messagePaint.setColor(messageColor);
		}

		private Paint createPaint(android.graphics.Typeface typeface, int size, int color) {
			Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
			paint.setTypeface(typeface);
			paint.setTextSize(Kido.px(size));
			paint.setColor(color);
			return paint;
		}
	}

	private final class TodayPanelView extends View {
		private final Paint dayPaint;
		private final Paint weekdayPaint;
		private final String dayText;
		private final String weekdayText;
		private final boolean weekdayOnly;
		private boolean focused;

		TodayPanelView(Context context, boolean weekdayOnly) {
			super(context);
			this.weekdayOnly = weekdayOnly;
			LocalDate today = LocalDate.now();
			dayText = String.valueOf(today.getDayOfMonth());
			weekdayText = WEEKDAY_NAMES[today.getDayOfWeek().getValue() - 1].substring(0, 3);

			setFocusable(false);
			dayPaint = createPaint(Kido.condBold, 208, Kido.GREEN);
			dayPaint.setShadowLayer(Kido.px(18), 0, 0, Kido.withAlpha(Kido.GREEN, 0.55f));
			weekdayPaint = createPaint(Kido.condBold, 120, Kido.AMBER);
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
			float centerX = getWidth() / 2f;
			float centerY = getHeight() / 2f;
			if (weekdayOnly) {
				drawCentered(canvas, weekdayText, weekdayPaint, centerX, centerY);
			} else {
				drawCentered(canvas, dayText, dayPaint, centerX, centerY);
			}
		}

		private void drawCentered(Canvas canvas, String text, Paint paint, float centerX, float centerY) {
			int originalColor = paint.getColor();
			if (focused) {
				paint.setColor(Kido.DARK_TEXT);
				if (paint == dayPaint) paint.clearShadowLayer();
			}
			paint.setTextAlign(Paint.Align.CENTER);
			float baseline = centerY - (paint.ascent() + paint.descent()) / 2f;
			canvas.drawText(text, centerX, baseline, paint);
			paint.setColor(originalColor);
			if (focused && paint == dayPaint) {
				paint.setShadowLayer(Kido.px(18), 0, 0, Kido.withAlpha(Kido.GREEN, 0.55f));
			}
		}

		private Paint createPaint(android.graphics.Typeface typeface, int size, int color) {
			Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
			paint.setTypeface(typeface);
			paint.setTextSize(Kido.px(size));
			paint.setColor(color);
			return paint;
		}
	}
	private final class CalendarGridView extends View {
		private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
		private final String[] weekdays = {"SUN", "MON", "TUE", "WED", "THU", "FRI", "SAT"};
		private final float cellWidth = Kido.px(72);
		private final float cellHeight = Kido.px(50);
		private final float headerHeight = Kido.px(30);
		private boolean focused;

		CalendarGridView(Context context) {
			super(context);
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
			int rows = (offset + days + 6) / 7;
			float contentHeight = headerHeight + rows * cellHeight;
			float top = Math.max(0, (getHeight() - contentHeight) / 2f);

			// Weekday labels carry the visual emphasis; the dates stay clean and light.
			paint.setTypeface(Kido.condBold);
			paint.setTextSize(Kido.px(15));
			for (int i = 0; i < weekdays.length; i++) {
				boolean weekend = i == 0 || i == 6;
				paint.setColor(focused ? Kido.DARK_TEXT
						: weekend ? Kido.AMBER : Kido.DIM);
				float x = (i + 0.5f) * cellWidth;
				float baseline = top + headerHeight / 2f
						- (paint.ascent() + paint.descent()) / 2f;
				canvas.drawText(weekdays[i], x, baseline, paint);
			}

			paint.setTypeface(Kido.mono);
			paint.setTextSize(Kido.px(23));
			for (int day = 1; day <= days; day++) {
				int slot = offset + day - 1;
				int column = slot % 7;
				int row = slot / 7;
				boolean weekend = column == 0 || column == 6;
				boolean isToday = displayedMonth.equals(YearMonth.from(today))
						&& day == today.getDayOfMonth();
				paint.setColor(focused ? Kido.DARK_TEXT
						: isToday ? Kido.LIME : weekend ? Kido.AMBER : Kido.CREAM);
				float x = (column + 0.5f) * cellWidth;
				float baseline = top + headerHeight + (row + 0.5f) * cellHeight
						- (paint.ascent() + paint.descent()) / 2f;
				canvas.drawText(String.valueOf(day), x, baseline, paint);
			}
		}
	}

	private void buildFooter(Context context) {
		place(this, label("◀  系統  SYSTEM", Kido.condBold, 26, Kido.DIM, 0.14f),
				122, 966, 400, 34);
		TextView controls = label("UP // PREVIOUS MONTH       DOWN // NEXT MONTH       OK // RESET / NEXT EVENT",
				Kido.mono, 17, Kido.DIM, 0.05f);
		controls.setGravity(Gravity.CENTER);
		place(this, controls, 500, 966, 1000, 34);
		TextView sequence = label("▶  時線  SEQUENCE", Kido.condBold, 26, Kido.DIM, 0.14f);
		sequence.setGravity(Gravity.END);
		place(this, sequence, 122, 966, 1676, 34);
		place(this, new RulerView(context, 440), 36, 446, 64, 580);
	}

	private JSONArray readEvents(Context context, LocalDate date) {
		int monthNumber = date.getMonthValue();
		JSONObject month;
		synchronized (MONTH_EVENT_CACHE) {
			month = MONTH_EVENT_CACHE.get(monthNumber);
			if (month == null) {
				String assetPath = "calendar/" + monthNumber + ".json";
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
					month = new JSONObject(json.toString());
					MONTH_EVENT_CACHE.put(monthNumber, month);
				} catch (Exception ignored) {
					logStage("events JSON parse", parseStartedAt);
					return null;
				}
				logStage("events JSON parse", parseStartedAt);
			} else {
				android.util.Log.d("KidoCalendar", "events month cache hit month=" + monthNumber);
			}
		}

		String dayKey = date.format(DateTimeFormatter.ofPattern("dd", Locale.ROOT));
		JSONArray events = month.optJSONArray(dayKey);
		return events;
	}

	private void updateEventTag() {
		if (eventsInfoTag == null) return;
		JSONObject event = todayEvents != null ? todayEvents.optJSONObject(eventIndex) : null;
		eventsInfoTag.setText(event != null
				? event.optString("tag", "FACT").toUpperCase(Locale.ROOT) : "");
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
