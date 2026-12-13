package dev.glidian.kido;

import android.animation.ValueAnimator;
import android.view.animation.AccelerateDecelerateInterpolator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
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
	private FrameLayout todayPanel, weekdayPanel, monthPanel, monthNamePanel, eventsHeaderPanel, eventsInfoPanel, eventsFooterPanel;
	private TodayPanelView weekdayCanvas;
	private TodayPanelView todayCanvas;
	private MonthNameView monthNameCanvas;
	private CalendarGridView calendarGrid;
	private JSONArray todayEvents;
	private EventPanelView eventsHeaderCanvas, eventsInfoCanvas;
	private DayInfoView dayInfoCanvas;
	private MonthFocusCornersView monthFocusCorners;
	private int dayInfoIndex;
	private boolean animationsEnabled;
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
		buildEventsFooterPanel(context);
		buildFooter(context);
		android.util.Log.d("KidoCalendar", "Calendar view creation END duration="
				+ (SystemClock.elapsedRealtime() - started) + "ms");
	}

	boolean nextEvent() {
		if (todayEvents == null || todayEvents.length() < 2) return false;
		eventIndex = (eventIndex + 1) % todayEvents.length();
		if (eventsHeaderCanvas != null) eventsHeaderCanvas.setEvent(todayEvents.optJSONObject(eventIndex));
		if (eventsInfoCanvas != null) eventsInfoCanvas.setEvent(todayEvents.optJSONObject(eventIndex));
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
		return todayPanel != null && (todayPanel.hasFocus() || weekdayPanel.hasFocus() || monthPanel.hasFocus());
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
		if (focusedSection < 1) focusSection(focusedSection + 1);
	}

	int getFocusedSection() {
		return focusedSection;
	}

	private void focusSection(int section) {
		View target = section == 0 ? todayPanel : monthPanel;
		target.requestFocus();
	}

	YearMonth getDisplayedMonth() { return displayedMonth; }

	void previousMonth() {
		if (monthPanel != null && monthPanel.hasFocus() && monthFocusCorners != null) monthFocusCorners.bounce();
		displayedMonth = displayedMonth.minusMonths(1);
		renderMonth();
	}

	void nextMonth() {
		if (monthPanel != null && monthPanel.hasFocus() && monthFocusCorners != null) monthFocusCorners.bounce();
		displayedMonth = displayedMonth.plusMonths(1);
		renderMonth();
	}

	void resetMonth() {
		YearMonth current = YearMonth.now();
		if (!displayedMonth.equals(current)) {
			displayedMonth = current;
			renderMonth();
		}
		if (calendarGrid != null) calendarGrid.animateTodayMarker();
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
		monthFocusCorners = new MonthFocusCornersView(context);
		monthFocusCorners.setVisibility(View.GONE);
		monthPanel.addView(monthFocusCorners, new FrameLayout.LayoutParams(
				ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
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
		eventsHeaderPanel = sectionPanel(context, "events header", 1030, 452, 780, 245, 2, false);
		eventsInfoPanel = sectionPanel(context, "events information", 1030, 707, 780, 245, 2, false);
		int infoPanelLine = Kido.withAlpha(Kido.AMBER, 0.16f);
		eventsHeaderPanel.setBackground(outline(Kido.PANEL, infoPanelLine));
		eventsInfoPanel.setBackground(outline(Kido.PANEL, infoPanelLine));
		if (!todayEventsLoaded) {
			todayEvents = readEvents(context, LocalDate.now());
			todayEventsLoaded = true;
		}
		eventIndex = 0;
		long yearPanelStartedAt = SystemClock.elapsedRealtime();
		eventsHeaderCanvas = new EventPanelView(context, true);
		place(eventsHeaderPanel, eventsHeaderCanvas, 0, 0, 780, 245);
		addInfoPanelCorners(eventsHeaderPanel);
		logPanel("YEAR_PANEL", yearPanelStartedAt);
		long infoPanelStartedAt = SystemClock.elapsedRealtime();
		eventsInfoCanvas = new EventPanelView(context, false);
		place(eventsInfoPanel, eventsInfoCanvas, 0, 0, 780, 150);
		addInfoPanelCorners(eventsInfoPanel);
		logPanel("INFO_PANEL", infoPanelStartedAt);
		logStage("events section construction (includes cached data lookup)", sectionStartedAt);
	}

	private FrameLayout sectionPanel(Context context, String panelName, int x, int y, int width, int height, int section) {
		return sectionPanel(context, panelName, x, y, width, height, section, true);
	}

	private FrameLayout sectionPanel(Context context, String panelName, int x, int y, int width, int height, int section, boolean focusable) {
		long panelStartedAt = SystemClock.elapsedRealtime();
		FrameLayout panel = new FrameLayout(context);
		panel.setFocusable(focusable);
		panel.setFocusableInTouchMode(focusable);
		panel.setDescendantFocusability(FOCUS_BLOCK_DESCENDANTS);
		panel.setBackground(outline(Kido.PANEL, Kido.LINE));
		place(this, panel, x, y, width, height);
		logStage(panelName + " panel creation and attachment", panelStartedAt);
		if (focusable) panel.setOnFocusChangeListener((view, hasFocus) -> {
			if (hasFocus) {
				focusedSection = section;
				if (section == 1) {
					panel.setBackground(outline(Kido.PANEL, Kido.LINE));
					if (monthFocusCorners != null) {
						monthFocusCorners.setVisibility(View.VISIBLE);
					}
				} else {
					panel.setBackground(outline(Kido.ORANGE, Kido.FOCUS_RIM));
					setPanelTextColor(panel, Kido.DARK_TEXT, section);
				}
				if (sectionFocusListener != null) sectionFocusListener.onSectionFocused();
			} else {
				panel.setBackground(outline(Kido.PANEL, Kido.LINE));
				if (section == 1) {
					if (monthFocusCorners != null) {
						monthFocusCorners.setVisibility(View.GONE);
					}
				} else {
					setPanelTextColor(panel, Kido.CREAM, section);
				}
			}
		});
		return panel;
	}

	private void setPanelTextColor(FrameLayout panel, int color, int section) {
		if (section == 0) {
			if (todayCanvas != null) todayCanvas.setFocused(panel == todayPanel && color == Kido.DARK_TEXT);
			if (weekdayCanvas != null) weekdayCanvas.setFocused(panel == weekdayPanel && color == Kido.DARK_TEXT);
		}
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


	private final class MonthFocusCornersView extends View {
		private final Paint cornerPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
		private final Paint accentPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
		private ValueAnimator bounceAnimator;
		private float bounceProgress;

		MonthFocusCornersView(Context context) {
			super(context);
			setFocusable(false);
			cornerPaint.setColor(Kido.GREEN);
			cornerPaint.setStyle(Paint.Style.STROKE);
			cornerPaint.setStrokeWidth(Kido.px(2));
			cornerPaint.setStrokeCap(Paint.Cap.SQUARE);
			accentPaint.setColor(Kido.AMBER);
			accentPaint.setStrokeWidth(Kido.px(2));
			accentPaint.setStrokeCap(Paint.Cap.SQUARE);
		}

		void bounce() {
			if (bounceAnimator != null) bounceAnimator.cancel();
			bounceAnimator = ValueAnimator.ofFloat(0f, 1f, 0f);
			bounceAnimator.setDuration(220);
			bounceAnimator.setInterpolator(new AccelerateDecelerateInterpolator());
			bounceAnimator.addUpdateListener(animation -> {
				bounceProgress = (float) animation.getAnimatedValue();
				invalidate();
			});
			bounceAnimator.addListener(new android.animation.AnimatorListenerAdapter() {
				@Override
				public void onAnimationEnd(android.animation.Animator animation) {
					bounceProgress = 0f;
					bounceAnimator = null;
					invalidate();
				}
			});
			bounceAnimator.start();
		}

		@Override
		protected void onDetachedFromWindow() {
			if (bounceAnimator != null) {
				bounceAnimator.cancel();
				bounceAnimator = null;
			}
			bounceProgress = 0f;
			super.onDetachedFromWindow();
		}

		@Override
		protected void onDraw(Canvas canvas) {
			super.onDraw(canvas);
			float inset = Kido.px(9);
			float shift = Kido.px(5) * bounceProgress;
			float length = Kido.px(30) * (1f - 0.22f * bounceProgress);
			float tick = Kido.px(6);
			float left = inset + shift;
			float top = inset + shift;
			float right = getWidth() - inset - shift;
			float bottom = getHeight() - inset - shift;

			// Each complete bracket travels inward, then returns to its resting corner.
			canvas.drawLine(left, top, left + length, top, cornerPaint);
			canvas.drawLine(left, top, left, top + length, cornerPaint);
			canvas.drawLine(right - length, top, right, top, cornerPaint);
			canvas.drawLine(right, top, right, top + length, cornerPaint);
			canvas.drawLine(left, bottom, left + length, bottom, cornerPaint);
			canvas.drawLine(left, bottom - length, left, bottom, cornerPaint);
			canvas.drawLine(right - length, bottom, right, bottom, cornerPaint);
			canvas.drawLine(right, bottom - length, right, bottom, cornerPaint);

			canvas.drawLine(left + length - tick, top, left + length, top, accentPaint);
			canvas.drawLine(right - length, top, right - length + tick, top, accentPaint);
			canvas.drawLine(left + length - tick, bottom, left + length, bottom, accentPaint);
			canvas.drawLine(right - length, bottom, right - length + tick, bottom, accentPaint);
		}
	}

	private final class DayInfoView extends View {
		private final Paint labelPaint = createPaint(Kido.mono, 16, Kido.GREEN);
		private final Paint valuePaint = createPaint(Kido.condBold, 34, Kido.AMBER);
		private final Paint railPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
		private final Paint framePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
		private final Paint accentPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
		private final Paint textPaint = createPaint(Kido.mono, 9, Kido.DIM);
		private final Path hexPath = new Path();
		private ValueAnimator hudAnimator;
		private float hudProgress;
		private final String[] labels = {"WEEK", "DAY OF YEAR", "WEEKDAY", "QUARTER"};
		private final String[] values;

		DayInfoView(Context context) {
			super(context);
			LocalDate date = LocalDate.now();
			int week = date.get(java.time.temporal.WeekFields.ISO.weekOfWeekBasedYear());
			int dayOfYear = date.getDayOfYear();
			int daysInYear = date.lengthOfYear();
			int quarter = (date.getMonthValue() - 1) / 3 + 1;
			String weekday = date.getDayOfWeek().name();
			values = new String[] {
					String.format(Locale.ROOT, "%02d", week),
					String.format(Locale.ROOT, "%03d / %03d", dayOfYear, daysInYear),
					weekday,
					"Q" + quarter
			};
			railPaint.setStyle(Paint.Style.STROKE);
			railPaint.setStrokeWidth(Kido.px(1));
			railPaint.setStrokeCap(Paint.Cap.SQUARE);
			framePaint.setStyle(Paint.Style.STROKE);
			framePaint.setStrokeWidth(Kido.px(1.5f));
			framePaint.setStrokeCap(Paint.Cap.SQUARE);
			accentPaint.setStyle(Paint.Style.STROKE);
			accentPaint.setStrokeWidth(Kido.px(2));
			accentPaint.setStrokeCap(Paint.Cap.SQUARE);
			labelPaint.setShadowLayer(Kido.px(4), 0, 0, Kido.withAlpha(Kido.GREEN, 0.55f));
			valuePaint.setShadowLayer(Kido.px(6), 0, 0, Kido.withAlpha(Kido.AMBER, 0.45f));
			setFocusable(false);
		}

		void animateMagI() {
			if (hudAnimator != null) hudAnimator.cancel();
			hudAnimator = ValueAnimator.ofFloat(0f, 1f, 0f);
			hudAnimator.setDuration(760);
			hudAnimator.setInterpolator(new AccelerateDecelerateInterpolator());
			hudAnimator.addUpdateListener(animation -> {
				hudProgress = (float) animation.getAnimatedValue();
				invalidate();
			});
			hudAnimator.addListener(new android.animation.AnimatorListenerAdapter() {
				@Override
				public void onAnimationEnd(android.animation.Animator animation) {
					hudProgress = 0f;
					hudAnimator = null;
					invalidate();
				}
			});
			hudAnimator.start();
		}

		@Override
		protected void onDraw(Canvas canvas) {
			super.onDraw(canvas);
			float centerY = getHeight() / 2f;
			String label = labels[dayInfoIndex];
			String value = values[dayInfoIndex];
			float labelX = Kido.px(28);
			float valueX = getWidth() - Kido.px(28);
			float labelBaseline = centerY - (labelPaint.ascent() + labelPaint.descent()) / 2f;
			float valueBaseline = centerY - (valuePaint.ascent() + valuePaint.descent()) / 2f;
			canvas.drawText(label, labelX, labelBaseline, labelPaint);
			valuePaint.setTextAlign(Paint.Align.RIGHT);
			canvas.drawText(value, valueX, valueBaseline, valuePaint);
			valuePaint.setTextAlign(Paint.Align.LEFT);

			float left = labelX + labelPaint.measureText(label) + Kido.px(18);
			float right = valueX - valuePaint.measureText(value) - Kido.px(18);
			float centerX = getWidth() / 2f;
			if (right - left < Kido.px(80)) return;

			// MAGI data bus: segmented rails feed a compact geometric core, not a waveform.
			float coreRadius = Kido.px(19);
			float railY = centerY;
			railPaint.setColor(Kido.withAlpha(Kido.GREEN, 0.42f));
			canvas.drawLine(left, railY, centerX - coreRadius - Kido.px(8), railY, railPaint);
			canvas.drawLine(centerX + coreRadius + Kido.px(8), railY, right, railY, railPaint);

			float tickStart = left + Kido.px(5);
			for (int i = 0; i < 5; i++) {
				float x = tickStart + Kido.px(i * 7);
				canvas.drawLine(x, railY - Kido.px(3), x, railY + Kido.px(3), railPaint);
			}
			for (int i = 0; i < 5; i++) {
				float x = right - Kido.px(5 + i * 7);
				canvas.drawLine(x, railY - Kido.px(3), x, railY + Kido.px(3), railPaint);
			}

			float top = centerY - Kido.px(29);
			float bottom = centerY + Kido.px(29);
			textPaint.setColor(Kido.withAlpha(Kido.GREEN, 0.7f));
			textPaint.setTextAlign(Paint.Align.CENTER);
			canvas.drawText("MAGI // DATA CORE", centerX, top, textPaint);
			canvas.drawText("SEC-06  /  " + String.format(Locale.ROOT, "%02d", dayInfoIndex + 1),
					centerX, bottom, textPaint);
			textPaint.setTextAlign(Paint.Align.LEFT);

			float pulse = hudProgress;
			float radius = coreRadius + Kido.px(3 + 5 * pulse);
			framePaint.setColor(Kido.withAlpha(Kido.AMBER, 0.72f));
			hexPath.reset();
			for (int i = 0; i < 6; i++) {
				double angle = Math.toRadians(60 * i - 30 + pulse * 60);
				float x = centerX + (float) Math.cos(angle) * radius;
				float y = centerY + (float) Math.sin(angle) * radius * 0.72f;
				if (i == 0) hexPath.moveTo(x, y);
				else hexPath.lineTo(x, y);
			}
			hexPath.close();
			canvas.drawPath(hexPath, framePaint);

			float inner = Kido.px(8 + 3 * pulse);
			accentPaint.setColor(Kido.withAlpha(Kido.GREEN, 0.85f));
			canvas.drawCircle(centerX, centerY, inner, accentPaint);
			canvas.drawLine(centerX - inner * 0.55f, centerY,
					centerX + inner * 0.55f, centerY, accentPaint);
			canvas.drawLine(centerX, centerY - inner * 0.55f,
					centerX, centerY + inner * 0.55f, accentPaint);

			if (hudAnimator != null) {
				float orbit = Kido.px(27);
				float angle = (float) (Math.PI * 2 * hudProgress - Math.PI / 2);
				float nodeX = centerX + (float) Math.cos(angle) * orbit;
				float nodeY = centerY + (float) Math.sin(angle) * orbit * 0.72f;
				accentPaint.setColor(Kido.AMBER);
				canvas.drawCircle(nodeX, nodeY, Kido.px(2.5f), accentPaint);
				framePaint.setColor(Kido.withAlpha(Kido.RED, (int) (150 * hudProgress) / 255f));
				canvas.drawLine(centerX - Kido.px(3), top - Kido.px(4),
					centerX + Kido.px(3), top - Kido.px(4), framePaint);
			}
		}

		@Override
		protected void onDetachedFromWindow() {
			if (hudAnimator != null) {
				hudAnimator.cancel();
				hudAnimator = null;
			}
			hudProgress = 0f;
			super.onDetachedFromWindow();
		}

		private Paint createPaint(android.graphics.Typeface typeface, int size, int color) {
			Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
			paint.setTypeface(typeface);
			paint.setTextSize(Kido.px(size));
			paint.setColor(color);
			return paint;
		}
	}
	private final class EventPanelView extends View {
		private final Paint headingPaint = createPaint(Kido.mono, 18, Kido.DIM);
		private final Paint yearPaint = createPaint(Kido.condBold, 245, Kido.AMBER);
		private final Paint historyPaint = createPaint(Kido.condBold, 112, Kido.GREEN);
		private final Paint tagPaint = createPaint(Kido.condBold, 34, Kido.AMBER);
		private final Paint sourcePaint = createPaint(Kido.mono, 15, Kido.GREEN);
		private final Paint messagePaint = createPaint(android.graphics.Typeface.create("sans-serif-condensed", android.graphics.Typeface.BOLD), 30, Kido.LIME);
		private final String heading = "WHAT HAPPENED ON THIS DAY";
		private final boolean headerPanel;
		private String yearText = "";
		private float yearSlideProgress = 1f;
		private ValueAnimator yearAnimator;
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
			if (yearAnimator != null) {
				yearAnimator.cancel();
				yearAnimator = null;
			}
			String nextYear = event == null ? "" : String.valueOf(event.optInt("year"));
			if (headerPanel && !yearText.isEmpty()
					&& !nextYear.isEmpty() && !nextYear.equals(yearText) && animationsEnabled) {
				yearSlideProgress = 0f;
				yearAnimator = ValueAnimator.ofFloat(0f, 1f);
				yearAnimator.setDuration(300);
				yearAnimator.setInterpolator(
						new android.view.animation.PathInterpolator(0.2f, 0f, 0f, 1f));
				yearAnimator.addUpdateListener(animator -> {
					yearSlideProgress = (float) animator.getAnimatedValue();
					invalidate();
				});
				yearAnimator.addListener(new android.animation.AnimatorListenerAdapter() {
					@Override
					public void onAnimationEnd(android.animation.Animator animation) {
						yearSlideProgress = 1f;
						yearAnimator = null;
						invalidate();
					}
				});
				yearAnimator.start();
			} else {
				yearSlideProgress = 1f;
			}
			yearText = nextYear;
			if (event == null) {
				tagText = "";
				messageLines = new String[]{"NO HISTORICAL RECORD AVAILABLE."};
			} else {
				tagText = event.optString("tag", "FACT").toUpperCase(Locale.ROOT);
				messageLines = wrapMessage(event.optString("title", "Historical event").toUpperCase(Locale.ROOT));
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
			if (yearAnimator != null) {
				yearAnimator.cancel();
				yearAnimator = null;
			}
			super.onDetachedFromWindow();
		}


		private String[] wrapMessage(String message) {
			java.util.ArrayList<String> lines = new java.util.ArrayList<>();
			StringBuilder line = new StringBuilder();
			float maxWidth = Kido.px(724);
			float firstLineWidth = maxWidth - Kido.px(48);
			for (String word : message.split("\\s+")) {
				String candidate = line.length() == 0 ? word : line + " " + word;
				float availableWidth = lines.isEmpty() ? firstLineWidth : maxWidth;
				if (line.length() > 0 && messagePaint.measureText(candidate) > availableWidth) {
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
				int historyColor = historyPaint.getColor();
				int tagColor = tagPaint.getColor();
				if (focused) {
					headingPaint.setColor(Kido.DARK_TEXT);
					yearPaint.setColor(Kido.DARK_TEXT);
					historyPaint.setColor(Kido.DARK_TEXT);
					historyPaint.clearShadowLayer();
					tagPaint.setColor(Kido.DARK_TEXT);
				}
				canvas.drawText(heading, Kido.px(24), Kido.px(54), headingPaint);
				if (!yearText.isEmpty()) {
					float yearCenter = getHeight() / 2f;
					float yearBaseline = yearCenter - (yearPaint.ascent() + yearPaint.descent()) / 2f;
					float yearSlotWidth = yearPaint.measureText("8888");
					float yearCenterX = getWidth() - Kido.px(28) - yearSlotWidth / 2f;
					historyPaint.setTextAlign(Paint.Align.LEFT);
					canvas.drawText("歴史", Kido.px(28), yearBaseline, historyPaint);
					yearPaint.setTextAlign(Paint.Align.CENTER);
					if (yearSlideProgress < 1f) {
						int save = canvas.save();
						canvas.clipRect(yearCenterX - yearSlotWidth / 2f, 0,
								yearCenterX + yearSlotWidth / 2f, getHeight());
						float progress = yearSlideProgress;
						int originalAlpha = yearPaint.getAlpha();
						yearPaint.setAlpha((int) (originalAlpha * progress));
						canvas.drawText(yearText, yearCenterX - Kido.px(14) * (1f - progress),
								yearBaseline, yearPaint);
						yearPaint.setAlpha(originalAlpha);
						canvas.restoreToCount(save);
					} else {
						canvas.drawText(yearText, yearCenterX, yearBaseline, yearPaint);
					}
					yearPaint.setTextAlign(Paint.Align.LEFT);
					historyPaint.setTextAlign(Paint.Align.LEFT);
				}
				headingPaint.setColor(headingColor);
				yearPaint.setColor(yearColor);
				historyPaint.setColor(historyColor);
				historyPaint.clearShadowLayer();
				tagPaint.setColor(tagColor);
				return;
			}

			int messageColor = messagePaint.getColor();
			int sourceColor = sourcePaint.getColor();
			sourcePaint.setColor(focused ? Kido.DARK_TEXT : Kido.GREEN);
			messagePaint.setColor(focused ? Kido.DARK_TEXT : Kido.LIME);
			if (focused) {
				sourcePaint.clearShadowLayer();
				messagePaint.clearShadowLayer();
			} else {
				sourcePaint.setShadowLayer(Kido.px(5), 0, 0, Kido.GREEN);
				messagePaint.setShadowLayer(Kido.px(8), 0, 0, Kido.GREEN);
			}
			float baseline = Kido.px(74);
			float lineHeight = Kido.px(38);
			int remaining = revealedCharacters;
			if (messageLines.length > 0) {
				float labelX = Kido.px(28);
				canvas.drawText("MAGI-01 // MELCHIOR", labelX, Kido.px(40), sourcePaint);
				float messageX = labelX;
				int visible = Math.min(messageLines[0].length(), remaining);
				if (visible > 0) {
					canvas.drawText(messageLines[0], 0, visible, messageX, baseline, messagePaint);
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
			messagePaint.setColor(messageColor);
			messagePaint.clearShadowLayer();
			sourcePaint.setColor(sourceColor);
			sourcePaint.clearShadowLayer();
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
		private final Paint todayMarkerPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
		private final Path todayMarkerPath = new Path();
		private ValueAnimator todayMarkerAnimator;
		private float todayMarkerProgress;
		private boolean firstDrawLogged;
		private final String[] weekdays = {"SUN", "MON", "TUE", "WED", "THU", "FRI", "SAT"};
		private final float cellWidth = Kido.px(72);
		private final float cellHeight = Kido.px(50);
		private final float headerHeight = Kido.px(30);
		private boolean focused;

		CalendarGridView(Context context) {
			super(context);
			paint.setTextAlign(Paint.Align.CENTER);
			todayMarkerPaint.setColor(Kido.GREEN);
			todayMarkerPaint.setStyle(Paint.Style.STROKE);
			todayMarkerPaint.setStrokeWidth(Kido.px(2));
		}

		void setFocused(boolean value) {
			if (focused != value) {
				focused = value;
				invalidate();
			}
		}


		void animateTodayMarker() {
			if (todayMarkerAnimator != null) todayMarkerAnimator.cancel();
			todayMarkerAnimator = ValueAnimator.ofFloat(0f, 1f, 1f, 0f);
			todayMarkerAnimator.setDuration(2400);
			todayMarkerAnimator.setInterpolator(new AccelerateDecelerateInterpolator());
			todayMarkerAnimator.addUpdateListener(animation -> {
				todayMarkerProgress = (float) animation.getAnimatedValue();
				invalidate();
			});
			todayMarkerAnimator.start();
		}
		@Override
		protected void onDraw(Canvas canvas) {
			long drawStartedAt = SystemClock.elapsedRealtime();
			super.onDraw(canvas);
			LocalDate today = LocalDate.now();
			int offset = displayedMonth.atDay(1).getDayOfWeek().getValue() % 7;
			int days = displayedMonth.lengthOfMonth();
			int previousMonthDays = displayedMonth.minusMonths(1).lengthOfMonth();
			int rows = 6;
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
			for (int slot = 0; slot < 42; slot++) {
				int day = slot - offset + 1;
				boolean adjacentMonth = day < 1 || day > days;
				int displayDay = day < 1 ? previousMonthDays + day
						: day > days ? day - days : day;
				int column = slot % 7;
				int row = slot / 7;
				boolean weekend = column == 0 || column == 6;
				boolean isToday = !adjacentMonth
						&& displayedMonth.equals(YearMonth.from(today))
						&& day == today.getDayOfMonth();
				paint.setColor(adjacentMonth ? Kido.CREAM : focused ? Kido.DARK_TEXT
						: isToday ? Kido.LIME : weekend ? Kido.AMBER : Kido.CREAM);
				paint.setAlpha(adjacentMonth ? 38 : 255);
				float x = (column + 0.5f) * cellWidth;
				float baseline = top + headerHeight + (row + 0.5f) * cellHeight
						- (paint.ascent() + paint.descent()) / 2f;
				canvas.drawText(String.valueOf(displayDay), x, baseline, paint);
				if (isToday && todayMarkerProgress > 0f) {
					float centerY = top + headerHeight + (row + 0.5f) * cellHeight;
					float radiusX = Kido.px(25);
					float radiusY = Kido.px(21);
					float halfX = radiusX * 0.5f;
					todayMarkerPath.reset();
					todayMarkerPath.moveTo(x - radiusX, centerY);
					todayMarkerPath.lineTo(x - halfX, centerY - radiusY);
					todayMarkerPath.lineTo(x + halfX, centerY - radiusY);
					todayMarkerPath.lineTo(x + radiusX, centerY);
					todayMarkerPath.lineTo(x + halfX, centerY + radiusY);
					todayMarkerPath.lineTo(x - halfX, centerY + radiusY);
					todayMarkerPath.close();
					todayMarkerPaint.setAlpha((int) (230 * todayMarkerProgress));
					canvas.drawPath(todayMarkerPath, todayMarkerPaint);
				}
			}
			paint.setAlpha(255);
			if (!firstDrawLogged) {
				firstDrawLogged = true;
				logGridStage("FIRST_ON_DRAW", drawStartedAt);
			}
		}
	}

	private void addInfoPanelCorners(FrameLayout panel) {
		panel.addView(new InfoPanelCornersView(panel.getContext()),
				new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
						ViewGroup.LayoutParams.MATCH_PARENT));
	}

	private final class InfoPanelCornersView extends View {
		private final Paint cornerPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

		InfoPanelCornersView(Context context) {
			super(context);
			setFocusable(false);
			setClickable(false);
			cornerPaint.setColor(Kido.withAlpha(Kido.AMBER, 0.48f));
			cornerPaint.setStyle(Paint.Style.STROKE);
			cornerPaint.setStrokeWidth(Kido.px(2));
			cornerPaint.setStrokeCap(Paint.Cap.SQUARE);
		}

		@Override
		protected void onDraw(Canvas canvas) {
			super.onDraw(canvas);
			float inset = Kido.px(2);
			float length = Kido.px(18);
			float left = inset;
			float top = inset;
			float right = getWidth() - inset;
			float bottom = getHeight() - inset;

			canvas.drawLine(left, top, left + length, top, cornerPaint);
			canvas.drawLine(left, top, left, top + length, cornerPaint);
			canvas.drawLine(right - length, top, right, top, cornerPaint);
			canvas.drawLine(right, top, right, top + length, cornerPaint);
			canvas.drawLine(left, bottom, left + length, bottom, cornerPaint);
			canvas.drawLine(left, bottom - length, left, bottom, cornerPaint);
			canvas.drawLine(right - length, bottom, right, bottom, cornerPaint);
			canvas.drawLine(right, bottom - length, right, bottom, cornerPaint);
		}
	}

	private void buildEventsFooterPanel(Context context) {
		eventsFooterPanel = new FrameLayout(context);
		eventsFooterPanel.setFocusable(false);
		eventsFooterPanel.setBackgroundColor(0);
		place(this, eventsFooterPanel, 1030, 869, 780, 83);
		dayInfoCanvas = new DayInfoView(context);
		place(eventsFooterPanel, dayInfoCanvas, 0, 0, 780, 83);
	}

	void nextDayInfo() {
		dayInfoIndex = (dayInfoIndex + 1) % 4;
		if (dayInfoCanvas != null) {
			dayInfoCanvas.animateMagI();
			dayInfoCanvas.invalidate();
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
