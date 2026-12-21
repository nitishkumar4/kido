package dev.glidian.kido;

import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/** Lightweight local-event timeline. UI is ready before the local event database is parsed. */
final class TimelineView extends FrameLayout {
	static final class Event {
		final LocalDate date;
		final String title;
		final String category;
		final String day;
		final String description;
		final String region;

		Event(LocalDate date, String day, String title, String category, String description, String region) {
			this.date = date;
			this.day = day;
			this.title = title;
			this.category = category;
			this.description = description;
			this.region = region;
		}
	}

	private static final DateTimeFormatter CARD_DATE = DateTimeFormatter.ofPattern("EEE  dd MMM", Locale.ENGLISH);
	private static final DateTimeFormatter DETAIL_DATE = DateTimeFormatter.ofPattern("EEEE, dd MMMM yyyy", Locale.ENGLISH);

	private final TraceView frame;
	private final List<Event> events = new ArrayList<>();
	private FrameLayout datePanel, dayPanel, eventPanel, infoPanel;
	private TextView dateValue, dayValue, eventDate, eventTitle, eventCategory;
	private TextView eventDescription, eventMeta, infoRegion, infoPosition;
	private final TextView status;
	private int selectedIndex;
	private boolean dataReady;
	private Runnable onDataReady;

	TimelineView(Context context) {
		super(context);
		setFocusable(true);
		setFocusableInTouchMode(true);
		setDescendantFocusability(FOCUS_BLOCK_DESCENDANTS);

		frame = new TraceView(context);
		place(this, frame, 30, 432, 1840, 608);

		View gradientBar = new View(context);
		gradientBar.setBackground(new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
				new int[]{Kido.withAlpha(Kido.LIME, 0.55f), Kido.withAlpha(Kido.AMBER, 0.5f),
						Kido.withAlpha(Kido.RED, 0.55f)}));
		place(this, gradientBar, 30, 344, 1500, 8);

		// Header
		place(this, label("時線", Kido.mincho, 46, Kido.AMBER, 0f), 112, 344, 100, 58);
		place(this, label("TIMELINE", Kido.condBold, 30, Kido.INK, 0.12f), 224, 362, 280, 38);
		place(this, label("INDIA  /  PUBLIC EVENTS", Kido.mono, 15, Kido.DIM, 0.08f), 520, 372, 420, 24);
		status = label("LOADING LOCAL EVENTS", Kido.mono, 15, Kido.AMBER, 0.08f);
		status.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
		place(this, status, 1320, 364, 488, 28);

		// Calendar-style instrument panels.
		buildPanels(context);

		place(this, label("◀  ARCHIVE", Kido.condBold, 22, Kido.DIM, 0.1f), 116, 1000, 280, 30);
		TextView controls = label("LEFT / RIGHT  SELECT EVENT       OK  TODAY", Kido.mono, 17, Kido.DIM, 0.06f);
		controls.setGravity(Gravity.CENTER);
		place(this, controls, 500, 1000, 1000, 30);

		loadEventsAsync(context.getApplicationContext());
	}

	void setOnDataReady(Runnable listener) {
		onDataReady = listener;
		if (dataReady && listener != null) listener.run();
	}

	Event getSelectedEvent() {
		if (events.isEmpty()) return null;
		return events.get(Math.max(0, Math.min(selectedIndex, events.size() - 1)));
	}

	void previousEvent() {
		moveSelection(-1);
	}

	void nextEvent() {
		moveSelection(1);
	}

	private void moveSelection(int direction) {
		if (!dataReady || events.isEmpty()) return;
		int next = selectedIndex + direction;
		if (next < 0 || next >= events.size()) return;
		selectedIndex = next;
		render();
	}

	void resetToToday() {
		if (!dataReady || events.isEmpty()) return;
		selectedIndex = todayIndex();
		render();
	}

	void intro() {
		intro(null);
	}

	void intro(Runnable onComplete) {
		frame.trace(620, onComplete);
	}

	private void loadEventsAsync(Context context) {
		Thread loader = new Thread(() -> {
			List<Event> loaded = readEvents(context);
			LocalDate today = LocalDate.now();
			boolean hasToday = false;
			for (Event event : loaded) {
				if (event.date.equals(today)) {
					hasToday = true;
					break;
				}
			}
			if (!hasToday) {
				loaded.add(new Event(today, today.getDayOfWeek().name(), "TODAY", "NO EVENT",
						"No public holiday or festival is listed for today.", "IN"));
			}
			Collections.sort(loaded, Comparator.comparing(event -> event.date));
			post(() -> {
				events.clear();
				events.addAll(loaded);
				dataReady = true;
				selectedIndex = todayIndex();
				render();
				if (onDataReady != null) onDataReady.run();
			});
		}, "Kido-Timeline-Load");
		loader.setDaemon(true);
		loader.start();
	}

	private List<Event> readEvents(Context context) {
		List<Event> loaded = new ArrayList<>();
		try (InputStream input = context.getAssets().open("holidays.json");
				BufferedReader reader = new BufferedReader(new InputStreamReader(input, "UTF-8"))) {
			StringBuilder json = new StringBuilder(16384);
			char[] buffer = new char[4096];
			int count;
			while ((count = reader.read(buffer)) != -1) json.append(buffer, 0, count);
			JSONArray array = new JSONArray(json.toString());
			for (int i = 0; i < array.length(); i++) {
				JSONObject item = array.optJSONObject(i);
				if (item == null) continue;
				try {
					LocalDate date = LocalDate.parse(item.optString("date"));
					loaded.add(new Event(date, item.optString("day", date.getDayOfWeek().name()),
							item.optString("event"), item.optString("category"),
							item.optString("description"), item.optString("region", "IN")));
				} catch (Exception ignored) {
					// Skip malformed entries without failing the whole timeline.
				}
			}
		} catch (Exception ignored) {
			loaded.clear();
		}
		return loaded;
	}

	private int todayIndex() {
		LocalDate today = LocalDate.now();
		for (int i = 0; i < events.size(); i++) {
			if (events.get(i).date.equals(today)) return i;
		}
		for (int i = 0; i < events.size(); i++) {
			if (!events.get(i).date.isBefore(today)) return i;
		}
		return Math.max(0, events.size() - 1);
	}

	private void buildPanels(Context context) {
		datePanel = sectionPanel(context, 110, 452, 320, 245);
		dayPanel = sectionPanel(context, 110, 707, 320, 245);
		eventPanel = sectionPanel(context, 450, 452, 560, 500);
		infoPanel = sectionPanel(context, 1030, 452, 780, 500);

		addLabel(datePanel, "DATE", 24, 20, 280, 24, Kido.DIM, 14);
		dateValue = label("-- ---", Kido.condBold, 54, Kido.CREAM, 0.01f);
		place(datePanel, dateValue, 24, 78, 272, 76);
		addLabel(dayPanel, "DAY", 24, 20, 280, 24, Kido.DIM, 14);
		dayValue = label("--------", Kido.condBold, 42, Kido.CREAM, 0.01f);
		place(dayPanel, dayValue, 24, 82, 272, 58);

		addLabel(eventPanel, "SELECTED EVENT", 30, 24, 500, 24, Kido.DIM, 15);
		eventDate = label("--", Kido.mono, 20, Kido.AMBER, 0.04f);
		place(eventPanel, eventDate, 30, 82, 500, 34);
		eventTitle = label("LOADING", Kido.condBold, 42, Kido.CREAM, 0.01f);
		eventTitle.setMaxLines(4);
		eventTitle.setEllipsize(android.text.TextUtils.TruncateAt.END);
		place(eventPanel, eventTitle, 30, 142, 500, 190);
		eventCategory = label("", Kido.mono, 17, Kido.LIME, 0.05f);
		eventCategory.setMaxLines(2);
		eventCategory.setEllipsize(android.text.TextUtils.TruncateAt.END);
		place(eventPanel, eventCategory, 30, 390, 500, 54);

		addLabel(infoPanel, "EVENT INFORMATION", 30, 24, 700, 24, Kido.DIM, 15);
		View rule = new View(context);
		rule.setBackgroundColor(Kido.withAlpha(Kido.LINE, 0.9f));
		place(infoPanel, rule, 30, 72, 720, 2);
		eventDescription = label("", Kido.mono, 20, Kido.CREAM, 0.01f);
		eventDescription.setMaxLines(7);
		eventDescription.setEllipsize(android.text.TextUtils.TruncateAt.END);
		place(infoPanel, eventDescription, 30, 112, 710, 220);
		eventMeta = label("", Kido.mono, 15, Kido.DIM, 0.04f);
		eventMeta.setSingleLine(true);
		eventMeta.setEllipsize(android.text.TextUtils.TruncateAt.END);
		place(infoPanel, eventMeta, 30, 420, 710, 28);
		infoRegion = label("INDIA", Kido.mono, 15, Kido.DIM, 0.04f);
		place(infoPanel, infoRegion, 30, 460, 710, 22);
		infoPosition = label("", Kido.mono, 15, Kido.DIM, 0.04f);
		place(infoPanel, infoPosition, 30, 490, 710, 22);
	}

	private FrameLayout sectionPanel(Context context, int x, int y, int width, int height) {
		FrameLayout panelView = new FrameLayout(context);
		panelView.setBackground(panel(Kido.PANEL, Kido.LINE));
		place(this, panelView, x, y, width, height);
		return panelView;
	}

	private void addLabel(FrameLayout parent, String value, int x, int y, int width, int height, int color, int size) {
		place(parent, label(value, Kido.mono, size, color, 0.06f), x, y, width, height);
	}

	private void render() {
		Event event = getSelectedEvent();
		status.setText(dataReady ? events.size() + " RECORDS  /  " + LocalDate.now().getYear() : "LOADING LOCAL EVENTS");
		if (event == null) {
			dateValue.setText("-- ---");
			dayValue.setText("--------");
			eventDate.setText("--");
			eventTitle.setText("NO EVENTS");
			eventCategory.setText("");
			eventDescription.setText("");
			eventMeta.setText("");
			infoRegion.setText("");
			infoPosition.setText("");
			return;
		}
		dateValue.setText(event.date.format(DateTimeFormatter.ofPattern("dd MMM", Locale.ENGLISH)).toUpperCase(Locale.ROOT));
		dayValue.setText(event.date.getDayOfWeek().name());
		eventDate.setText(event.date.format(DETAIL_DATE).toUpperCase(Locale.ROOT));
		eventTitle.setText(event.title.toUpperCase(Locale.ROOT));
		eventCategory.setText(event.category.toUpperCase(Locale.ROOT));
		eventCategory.setTextColor(categoryColor(event.category));
		eventDescription.setText(event.description);
		long offset = ChronoUnit.DAYS.between(LocalDate.now(), event.date);
		String relative = offset == 0 ? "TODAY" : offset > 0 ? "IN " + offset + " DAYS" : Math.abs(offset) + " DAYS AGO";
		eventMeta.setText(relative);
		infoRegion.setText("REGION  /  " + event.region);
		infoPosition.setText("RECORD  /  " + (selectedIndex + 1) + " OF " + events.size());
	}

	static int categoryColor(String category) {
		if (category == null) return Kido.DIM;
		switch (category.toUpperCase(Locale.ROOT)) {
			case "CULTURAL FESTIVAL":
			case "RELIGIOUS FESTIVAL":
				return 0xFFFF9F43;
			case "NATIONAL HOLIDAY":
			case "PUBLIC HOLIDAY":
			case "STATE PUBLIC HOLIDAY":
				return 0xFFFFD34E;
			case "STATE OBSERVANCE":
			case "UT OBSERVANCE":
			case "NATIONAL OBSERVANCE":
			case "INTERNATIONAL OBSERVANCE":
			case "RELIGIOUS OBSERVANCE":
			case "SEASONAL OBSERVANCE":
			case "CULTURAL OBSERVANCE":
				return 0xFF6B9DFF;
			case "CULTURAL COMMEMORATION":
			case "HISTORICAL COMMEMORATION":
				return 0xFF70D68A;
			default:
				return Kido.DIM;
		}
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

	private GradientDrawable panel(int color, int stroke) {
		GradientDrawable drawable = new GradientDrawable();
		drawable.setColor(color);
		drawable.setCornerRadius(0f);
		drawable.setStroke(Kido.px(1), stroke);
		return drawable;
	}

	private void place(ViewGroup parent, View view, int x, int y, int width, int height) {
		FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(
				width < 0 ? width : Kido.px(width), height < 0 ? height : Kido.px(height));
		params.leftMargin = Kido.px(x);
		params.topMargin = Kido.px(y);
		parent.addView(view, params);
	}
}
