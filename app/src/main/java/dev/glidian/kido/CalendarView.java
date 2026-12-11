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
	private static final Map<String, JSONArray> DAY_EVENT_CACHE = new HashMap<>();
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
	private MonthNameView monthNameCanvas;
	private CalendarGridView calendarGrid;
	private JSONArray todayEvents;
	private EventPanelView eventsHeaderCanvas, eventsInfoCanvas;
	private MagiFormationView radarView;
	private boolean animationsEnabled;
	private TextView eventsInfoTag;
	private int eventIndex;
	private boolean todayEventsLoaded;
	private YearMonth displayedMonth = YearMonth.now();
	private OnMonthChangedListener monthChangedListener;
	private OnSectionFocusListener sectionFocusListener;
	private int focusedSection = 0;
	private final long creationStartedAt = SystemClock.elapsedRealtime();
	private boolean firstPreDrawLogged;

	interface OnMonthChangedListener { void onMonthChanged(YearMonth month); }
	interface OnSectionFocusListener { void onSectionFocused(); }

	CalendarView(Context context) {
		super(context);
		long started = SystemClock.elapsedRealtime();
		android.util.Log.d("KidoCalendar", "Calendar view creation START");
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
		android.util.Log.d("KidoCalendar", "Calendar view creation END duration="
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
		todayPanel = sectionPanel(context, "today date", 110, 452, 320, 245, 0);
		weekdayPanel = sectionPanel(context, "weekday", 110, 707, 320, 245, 0);
		logStage("today panel containers setup", stageStartedAt);

		stageStartedAt = SystemClock.elapsedRealtime();
		long datePanelStartedAt = SystemClock.elapsedRealtime();
		todayCanvas = new TodayPanelView(context, false);
		long dateCanvasDuration = SystemClock.elapsedRealtime() - datePanelStartedAt;
		long dayPanelStartedAt = SystemClock.elapsedRealtime();
		weekdayCanvas = new TodayPanelView(context, true);
		long dayCanvasDuration = SystemClock.elapsedRealtime() - dayPanelStartedAt;
		logStage("today canvas initialization", stageStartedAt);

		stageStartedAt = SystemClock.elapsedRealtime();
		long dateAttachStartedAt = SystemClock.elapsedRealtime();
		place(todayPanel, todayCanvas, 0, 0, 320, 245);
		long dateAttachDuration = SystemClock.elapsedRealtime() - dateAttachStartedAt;
		long dayAttachStartedAt = SystemClock.elapsedRealtime();
		place(weekdayPanel, weekdayCanvas, 0, 0, 320, 245);
		long dayAttachDuration = SystemClock.elapsedRealtime() - dayAttachStartedAt;
		android.util.Log.d("KidoCalendar", "[PANEL] DATE_PANEL content="
				+ (dateCanvasDuration + dateAttachDuration) + "ms");
		android.util.Log.d("KidoCalendar", "[PANEL] DAY_PANEL content="
				+ (dayCanvasDuration + dayAttachDuration) + "ms");
		logStage("today canvas attachment", stageStartedAt);
		logStage("today section construction", sectionStartedAt);
	}

	private void buildMonth(Context context) {
		long sectionStartedAt = SystemClock.elapsedRealtime();
		monthPanel = sectionPanel(context, "month grid", 450, 452, 560, 405, 1);
		long panelStartedAt = SystemClock.elapsedRealtime();
		monthNamePanel = new FrameLayout(context);
		monthNamePanel.setFocusable(false);
		monthNamePanel.setBackground(outline(Kido.PANEL, Kido.LINE));
		place(this, monthNamePanel, 450, 869, 560, 83);
		logStage("month name panel creation and attachment", panelStartedAt);

		monthNameCanvas = new MonthNameView(context);
		place(monthNamePanel, monthNameCanvas, 0, 0, 560, 83);
		logPanel("MONTH_NAME_PANEL", panelStartedAt);

		long calendarPanelStartedAt = SystemClock.elapsedRealtime();
		long gridCreateStartedAt = SystemClock.elapsedRealtime();
		calendarGrid = new CalendarGridView(context);
		logGridStage("CONSTRUCTOR", gridCreateStartedAt);
		long gridAttachStartedAt = SystemClock.elapsedRealtime();
		place(monthPanel, calendarGrid, 28, 37, 504, 330);
		logGridStage("ATTACH", gridAttachStartedAt);
		renderMonth();
		logPanel("CALENDAR_PANEL", calendarPanelStartedAt);
		logStage("month section construction", sectionStartedAt);
	}

	private void renderMonth() {
		if (monthPanel == null) return;
		long formatStartedAt = SystemClock.elapsedRealtime();
		String heading = MONTH_NAMES[displayedMonth.getMonthValue() - 1]
				+ " " + displayedMonth.getYear();
		logGridStage("HEADING_FORMAT", formatStartedAt);
		long headingStartedAt = SystemClock.elapsedRealtime();
		if (monthNameCanvas != null) monthNameCanvas.setMonth(heading);
		logGridStage("HEADING_SET_TEXT", headingStartedAt);
		long invalidateStartedAt = SystemClock.elapsedRealtime();
		if (calendarGrid != null) calendarGrid.invalidate();
		logGridStage("INVALIDATE", invalidateStartedAt);
		long listenerStartedAt = SystemClock.elapsedRealtime();
		if (monthChangedListener != null) monthChangedListener.onMonthChanged(displayedMonth);
		logGridStage("MONTH_LISTENER", listenerStartedAt);
	}

	private void buildEvents(Context context) {
		long sectionStartedAt = SystemClock.elapsedRealtime();
		eventsHeaderPanel = sectionPanel(context, "events header", 1030, 452, 780, 245, 2);
		eventsInfoPanel = sectionPanel(context, "events information", 1030, 707, 780, 190, 2);

		if (!todayEventsLoaded) {
			todayEvents = readEvents(context, LocalDate.now());
			todayEventsLoaded = true;
		}
		eventIndex = 0;
		long yearPanelStartedAt = SystemClock.elapsedRealtime();
		eventsHeaderCanvas = new EventPanelView(context, true);
		place(eventsHeaderPanel, eventsHeaderCanvas, 0, 0, 780, 245);
		logPanel("YEAR_PANEL", yearPanelStartedAt);
		long infoPanelStartedAt = SystemClock.elapsedRealtime();
		eventsInfoCanvas = new EventPanelView(context, false);
		place(eventsInfoPanel, eventsInfoCanvas, 0, 0, 780, 190);
		logPanel("INFO_PANEL", infoPanelStartedAt);
		long tagPanelStartedAt = SystemClock.elapsedRealtime();
		radarView = new MagiFormationView(context);
		place(this, radarView, 1030, 902, 780, 44);
		eventsInfoTag = label("", Kido.condBold, 34, Kido.AMBER);
		eventsInfoTag.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
		place(this, eventsInfoTag, 1030, 902, 780, 44);
		updateEventTag();
		logPanel("TAG_SECTION", tagPanelStartedAt);
		logStage("events section construction (includes cached data lookup)", sectionStartedAt);
	}

	private FrameLayout sectionPanel(Context context, String panelName, int x, int y, int width, int height, int section) {
		long panelStartedAt = SystemClock.elapsedRealtime();
		FrameLayout panel = new FrameLayout(context);
		panel.setFocusable(true);
		panel.setFocusableInTouchMode(true);
		panel.setDescendantFocusability(FOCUS_BLOCK_DESCENDANTS);
		panel.setBackground(outline(Kido.PANEL, Kido.LINE));
		place(this, panel, x, y, width, height);
		logStage(panelName + " panel creation and attachment", panelStartedAt);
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
		private final Paint radarPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
		private final Paint sweepPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
		private final Paint blipPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
		private final float[] bearings = {42f, 148f, 258f};
		private final float[] distances = {0.62f, 0.78f, 0.43f};
		private final Runnable animationTick = new Runnable() {
			@Override
			public void run() {
				invalidate();
				postDelayed(this, 500);
			}
		};
		private long animationStart;

		MagiFormationView(Context context) {
			super(context);
			setFocusable(false);
			radarPaint.setStyle(Paint.Style.STROKE);
		}

		@Override
		protected void onAttachedToWindow() {
			super.onAttachedToWindow();
			if (animationsEnabled) startAnimation();
		}

		void startAnimation() {
			if (!isAttachedToWindow()) return;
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
			float tagWidth = eventsInfoTag != null && eventsInfoTag.getText().length() > 0
					? eventsInfoTag.getPaint().measureText(eventsInfoTag.getText().toString()) : 0f;
			float right = getWidth() - tagWidth - Kido.px(28);
			float left = Kido.px(8);
			if (right <= left + Kido.px(60)) return;

			float elapsed = (SystemClock.uptimeMillis() - animationStart) / 1000f;
			float centerX = left + Kido.px(22);
			float centerY = getHeight() / 2f;
			float radius = Math.min(Kido.px(17), getHeight() / 2f - Kido.px(4));
			float sweepAngle = (elapsed * 105f) % 360f;

			// Compact radar scope: two rings, cardinal guides and a rotating sweep.
			radarPaint.setStyle(Paint.Style.STROKE);
			radarPaint.setStrokeWidth(Kido.px(1));
			radarPaint.setColor(Kido.withAlpha(Kido.LIME, 0.48f));
			canvas.drawCircle(centerX, centerY, radius, radarPaint);
			canvas.drawCircle(centerX, centerY, radius * 0.52f, radarPaint);
			canvas.drawLine(centerX - radius, centerY, centerX + radius, centerY, radarPaint);
			canvas.drawLine(centerX, centerY - radius, centerX, centerY + radius, radarPaint);

			float radians = (float) Math.toRadians(sweepAngle);
			float sweepX = centerX + (float) Math.cos(radians) * radius;
			float sweepY = centerY + (float) Math.sin(radians) * radius;
			sweepPaint.setStyle(Paint.Style.STROKE);
			sweepPaint.setStrokeWidth(Kido.px(2));
			sweepPaint.setColor(Kido.LIME);
			canvas.drawLine(centerX, centerY, sweepX, sweepY, sweepPaint);
			canvas.drawArc(centerX - radius, centerY - radius, centerX + radius, centerY + radius,
					sweepAngle - 34f, 34f, false, sweepPaint);

			// Fixed contacts briefly illuminate as the sweep passes their bearings.
			for (int i = 0; i < bearings.length; i++) {
				float angle = (float) Math.toRadians(bearings[i]);
				float bx = centerX + (float) Math.cos(angle) * radius * distances[i];
				float by = centerY + (float) Math.sin(angle) * radius * distances[i];
				float difference = Math.abs(((sweepAngle - bearings[i] + 540f) % 360f) - 180f);
				int alpha = difference < 48f ? 230 : 65;
				blipPaint.setStyle(Paint.Style.FILL);
				blipPaint.setColor(Kido.withAlpha(i == 1 ? Kido.AMBER : Kido.LIME, alpha / 255f));
				float dot = difference < 12f ? Kido.px(3) : Kido.px(2);
				canvas.drawCircle(bx, by, dot, blipPaint);
			}

			// Minimal signal rail carries the radar line toward the event tag.
			radarPaint.setColor(Kido.withAlpha(Kido.AMBER, 0.38f));
			float railStart = centerX + radius + Kido.px(12);
			float railEnd = right;
			float railY = centerY;
			if (railEnd > railStart) {
				canvas.drawLine(railStart, railY, railEnd, railY, radarPaint);
				for (int i = 0; i < 3; i++) {
					float x = railStart + (railEnd - railStart) * (0.2f + i * 0.3f);
					canvas.drawLine(x, railY - Kido.px(3), x, railY + Kido.px(3), radarPaint);
				}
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
			typingTask = null;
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
			if (!headerPanel && animationsEnabled) startTypingAnimation();
		}

		void startTypingAnimation() {
			if (headerPanel || revealedCharacters >= totalCharacters || typingTask != null) return;
			typingTask = new Runnable() {
				@Override
				public void run() {
					if (revealedCharacters >= totalCharacters) {
						typingTask = null;
						return;
					}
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
			typingTask = null;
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
		private final Paint cornerLabelPaint;
		private final Paint cornerKanjiPaint;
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
			cornerLabelPaint = createPaint(Kido.mono, 17, Kido.DIM);
			cornerKanjiPaint = createPaint(Kido.mincho, 46, Kido.AMBER);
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
				drawCornerLabels(canvas);
				drawCentered(canvas, dayText, dayPaint, centerX, centerY);
			}
		}

		private void drawCornerLabels(Canvas canvas) {
			int labelColor = focused ? Kido.DARK_TEXT : Kido.DIM;
			cornerLabelPaint.setColor(labelColor);
			cornerKanjiPaint.setColor(focused ? Kido.DARK_TEXT : Kido.AMBER);
			float inset = Kido.px(28);
			float left = inset;
			float right = getWidth() - inset;
			float topLabelBaseline = inset - cornerLabelPaint.ascent();
			float topKanjiBaseline = inset - cornerKanjiPaint.ascent();
			float bottomLabelBaseline = getHeight() - inset - cornerLabelPaint.descent();

			cornerLabelPaint.setTextAlign(Paint.Align.LEFT);
			cornerKanjiPaint.setTextAlign(Paint.Align.RIGHT);

			// Keep the four readouts on a consistent inset, accounting for each font's metrics.
			canvas.drawText("MAGI // 01", left, topLabelBaseline, cornerLabelPaint);
			canvas.drawText("今", right, topKanjiBaseline, cornerKanjiPaint);
			canvas.drawText("LOCAL // CYCLE", left, bottomLabelBaseline, cornerLabelPaint);
			canvas.drawText("TODAY", right, bottomLabelBaseline, cornerLabelPaint);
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
	private final class MonthNameView extends View {
		private final Paint arrowPaint = createPaint(Kido.mono, 30, Kido.AMBER);
		private final Paint headingPaint = createPaint(Kido.condBold, 32, Kido.CREAM);
		private final char[] headingChars = new char[32];
		private String heading = "";

		MonthNameView(Context context) {
			super(context);
			setFocusable(false);
		}

		void setMonth(String value) {
			heading = value;
			invalidate();
		}

		@Override
		protected void onDraw(Canvas canvas) {
			super.onDraw(canvas);
			float centerY = getHeight() / 2f;
			drawCentered(canvas, "▲", arrowPaint, Kido.px(50), centerY);
			drawTrackedCentered(canvas, heading, headingPaint, getWidth() / 2f, centerY, 0.08f);
			drawCentered(canvas, "▼", arrowPaint, Kido.px(510), centerY);
		}

		private void drawCentered(Canvas canvas, String text, Paint paint, float centerX, float centerY) {
			float baseline = centerY - (paint.ascent() + paint.descent()) / 2f;
			canvas.drawText(text, centerX - paint.measureText(text) / 2f, baseline, paint);
		}

		private void drawTrackedCentered(Canvas canvas, String text, Paint paint,
				float centerX, float centerY, float letterSpacing) {
			if (text.isEmpty()) return;
			int count = Math.min(text.length(), headingChars.length);
			text.getChars(0, count, headingChars, 0);
			float spacing = paint.getTextSize() * letterSpacing;
			float width = paint.measureText(headingChars, 0, count) + spacing * (count - 1);
			float x = centerX - width / 2f;
			float baseline = centerY - (paint.ascent() + paint.descent()) / 2f;
			for (int i = 0; i < count; i++) {
				float charWidth = paint.measureText(headingChars, i, 1);
				canvas.drawText(headingChars, i, 1, x, baseline, paint);
				x += charWidth + spacing;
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
		private boolean firstDrawLogged;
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
			long drawStartedAt = SystemClock.elapsedRealtime();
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
			if (!firstDrawLogged) {
				firstDrawLogged = true;
				logGridStage("FIRST_ON_DRAW", drawStartedAt);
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

	static void preloadTodayEvents(Context context) {
		LocalDate today = LocalDate.now();
		String dayKey = today.format(DateTimeFormatter.ofPattern("MM-dd", Locale.ROOT));
		long startedAt = SystemClock.elapsedRealtime();
		loadDayEvents(context, dayKey);
		android.util.Log.d("KidoCalendar", "today events preload (" + dayKey + ") duration="
				+ (SystemClock.elapsedRealtime() - startedAt) + "ms");
	}

	private JSONArray readEvents(Context context, LocalDate date) {
		String dayKey = date.format(DateTimeFormatter.ofPattern("MM-dd", Locale.ROOT));
		synchronized (DAY_EVENT_CACHE) {
			JSONArray cached = DAY_EVENT_CACHE.get(dayKey);
			if (cached != null) {
				android.util.Log.d("KidoCalendar", "events day cache hit day=" + dayKey);
				return cached;
			}
		}
		return loadDayEvents(context, dayKey);
	}

	private static JSONArray loadDayEvents(Context context, String dayKey) {
		synchronized (DAY_EVENT_CACHE) {
			JSONArray cached = DAY_EVENT_CACHE.get(dayKey);
			if (cached != null) return cached;
		}

		String assetPath = "calendar/" + dayKey + ".json";
		StringBuilder json = new StringBuilder();
		long readStartedAt = SystemClock.elapsedRealtime();
		try (InputStream input = context.getAssets().open(assetPath);
				BufferedReader reader = new BufferedReader(new InputStreamReader(input, "UTF-8"))) {
			String line;
			while ((line = reader.readLine()) != null) json.append(line);
		} catch (Exception error) {
			android.util.Log.w("KidoCalendar", "events asset read failed (" + assetPath + ")", error);
			return null;
		}
		android.util.Log.d("KidoCalendar", "events asset read (" + assetPath + ") duration="
				+ (SystemClock.elapsedRealtime() - readStartedAt) + "ms");

		long parseStartedAt = SystemClock.elapsedRealtime();
		try {
			JSONArray events = new JSONArray(json.toString());
			synchronized (DAY_EVENT_CACHE) {
				DAY_EVENT_CACHE.put(dayKey, events);
			}
			android.util.Log.d("KidoCalendar", "events JSON parse duration="
					+ (SystemClock.elapsedRealtime() - parseStartedAt) + "ms");
			return events;
		} catch (Exception error) {
			android.util.Log.w("KidoCalendar", "events JSON parse failed (" + assetPath + ")", error);
			return null;
		}
	}

	private void updateEventTag() {
		if (eventsInfoTag == null) return;
		JSONObject event = todayEvents != null ? todayEvents.optJSONObject(eventIndex) : null;
		eventsInfoTag.setText(event != null
				? event.optString("tag", "FACT").toUpperCase(Locale.ROOT) : "");
	}

	private void logPanel(String panel, long startedAt) {
		android.util.Log.d("KidoCalendar", "[PANEL] " + panel + " content="
				+ (SystemClock.elapsedRealtime() - startedAt) + "ms");
	}

	private void logGridStage(String stage, long startedAt) {
		android.util.Log.d("KidoCalendar", "[GRID] " + stage + " duration="
				+ (SystemClock.elapsedRealtime() - startedAt) + "ms");
	}

	private void logStage(String stage, long startedAt) {
		android.util.Log.d("KidoCalendar", stage + " duration="
				+ (SystemClock.elapsedRealtime() - startedAt) + "ms");
	}

	@Override
	protected void onAttachedToWindow() {
		super.onAttachedToWindow();
		logStage("calendar view attached", creationStartedAt);
		if (!firstPreDrawLogged) {
			getViewTreeObserver().addOnPreDrawListener(new android.view.ViewTreeObserver.OnPreDrawListener() {
				@Override
				public boolean onPreDraw() {
					if (getViewTreeObserver().isAlive()) {
						getViewTreeObserver().removeOnPreDrawListener(this);
					}
					if (!firstPreDrawLogged) {
						firstPreDrawLogged = true;
						logStage("calendar first pre-draw", creationStartedAt);
					}
					return true;
				}
			});
		}
	}

	void intro() {
		intro(null);
	}

	void intro(Runnable onComplete) {
		frame.trace(620, () -> {
			startAnimations();
			if (onComplete != null) onComplete.run();
		});
	}

	private void startAnimations() {
		animationsEnabled = true;
		if (radarView != null) radarView.startAnimation();
		if (eventsInfoCanvas != null) eventsInfoCanvas.startTypingAnimation();
	}

	@Override
	protected void onDetachedFromWindow() {
		animationsEnabled = false;
		super.onDetachedFromWindow();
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
