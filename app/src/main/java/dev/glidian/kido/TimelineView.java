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

	private static final DateTimeFormatter CARD_DATE = DateTimeFormatter.ofPattern("EEE  •  dd MMM", Locale.ENGLISH);
	private static final DateTimeFormatter DETAIL_DATE = DateTimeFormatter.ofPattern("EEEE, dd MMMM yyyy", Locale.ENGLISH);

	private final TraceView frame;
	private final List<Event> events = new ArrayList<>();
	private final TextView[] rowDates = new TextView[5];
	private final TextView[] rowTitles = new TextView[5];
	private final TextView[] rowCategories = new TextView[5];
	private final View[] rowAccents = new View[5];
	private final TextView selectedDate;
	private final TextView selectedTitle;
	private final TextView selectedCategory;
	private final TextView selectedDescription;
	private final TextView selectedMeta;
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

		// Header
		place(this, label("時線", Kido.mincho, 46, Kido.AMBER, 0f), 112, 344, 100, 58);
		place(this, label("TIMELINE", Kido.condBold, 30, Kido.INK, 0.12f), 224, 362, 280, 38);
		place(this, label("INDIA  /  PUBLIC EVENTS", Kido.mono, 15, Kido.DIM, 0.08f), 520, 372, 420, 24);
		status = label("LOADING LOCAL EVENTS", Kido.mono, 15, Kido.AMBER, 0.08f);
		status.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
		place(this, status, 1320, 364, 488, 28);

		// Simple event list
		place(this, label("UPCOMING & RECENT", Kido.mono, 16, Kido.DIM, 0.1f), 116, 438, 620, 24);
		for (int i = 0; i < 5; i++) {
			int y = 476 + i * 88;
			FrameLayout row = new FrameLayout(context);
			row.setBackground(panel(Kido.withAlpha(Kido.PANEL, 0.96f), Kido.LINE));
			place(this, row, 112, y, 650, 76);

			rowAccents[i] = new View(context);
			place(row, rowAccents[i], 0, 0, 4, 76);

			rowDates[i] = label("--", Kido.mono, 16, Kido.DIM, 0.03f);
			place(row, rowDates[i], 20, 12, 160, 24);

			rowTitles[i] = label(" ", Kido.condBold, 23, Kido.CREAM, 0.02f);
			rowTitles[i].setSingleLine(true);
			rowTitles[i].setEllipsize(android.text.TextUtils.TruncateAt.END);
			place(row, rowTitles[i], 190, 10, 430, 30);

			rowCategories[i] = label("", Kido.mono, 12, Kido.DIM, 0.04f);
			rowCategories[i].setSingleLine(true);
			rowCategories[i].setEllipsize(android.text.TextUtils.TruncateAt.END);
			place(row, rowCategories[i], 190, 43, 430, 18);
		}

		// One clear detail panel; no decorative sub-panels or animated elements.
		FrameLayout detail = new FrameLayout(context);
		detail.setBackground(panel(Kido.withAlpha(Kido.PANEL, 0.98f), Kido.LINE));
		place(this, detail, 800, 438, 1008, 478);

		View accent = new View(context);
		accent.setBackgroundColor(Kido.AMBER);
		place(detail, accent, 0, 0, 5, 478);

		place(detail, label("SELECTED EVENT", Kido.mono, 15, Kido.DIM, 0.1f), 32, 28, 400, 24);
		selectedDate = label(" ", Kido.condBold, 28, Kido.AMBER, 0.03f);
		place(detail, selectedDate, 32, 76, 900, 42);
		selectedTitle = label("Preparing timeline…", Kido.condBold, 48, Kido.CREAM, 0.015f);
		selectedTitle.setMaxLines(2);
		selectedTitle.setEllipsize(android.text.TextUtils.TruncateAt.END);
		place(detail, selectedTitle, 32, 142, 900, 112);
		selectedCategory = label("", Kido.mono, 17, Kido.LIME, 0.06f);
		place(detail, selectedCategory, 32, 280, 900, 28);

		View divider = new View(context);
		divider.setBackgroundColor(Kido.withAlpha(Kido.LINE, 0.9f));
		place(detail, divider, 32, 330, 920, 2);

		selectedDescription = label("", Kido.mono, 18, Kido.INK, 0.01f);
		selectedDescription.setMaxLines(3);
		selectedDescription.setEllipsize(android.text.TextUtils.TruncateAt.END);
		place(detail, selectedDescription, 32, 354, 920, 72);

		selectedMeta = label("", Kido.mono, 14, Kido.DIM, 0.04f);
		place(this, selectedMeta, 812, 938, 980, 24);

		place(this, label("◀  ARCHIVE", Kido.condBold, 22, Kido.DIM, 0.1f), 116, 1000, 280, 30);
		TextView controls = label("LEFT / RIGHT  SELECT EVENT       OK  TODAY", Kido.mono, 17, Kido.DIM, 0.06f);
		controls.setGravity(Gravity.CENTER);
		place(this, controls, 500, 1000, 1000, 30);
		place(this, new RulerView(context, 440), 36, 446, 64, 580);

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

	private void render() {
		Event selected = getSelectedEvent();
		if (selected == null) {
			status.setText("NO EVENT DATA");
			selectedTitle.setText("No events available");
			selectedDate.setText("");
			selectedCategory.setText("");
			selectedDescription.setText("The local event database could not be loaded.");
			selectedMeta.setText("");
			for (int i = 0; i < rowDates.length; i++) {
				rowDates[i].setText("--");
				rowTitles[i].setText("");
				rowCategories[i].setText("");
				rowAccents[i].setBackgroundColor(Kido.LINE);
			}
			return;
		}

		status.setText(events.size() + " RECORDS  /  " + LocalDate.now().getYear());
		for (int slot = 0; slot < rowDates.length; slot++) {
			int index = selectedIndex + slot - 2;
			boolean active = slot == 2;
			if (index < 0 || index >= events.size()) {
				rowDates[slot].setText("");
				rowTitles[slot].setText("");
				rowCategories[slot].setText("");
				rowAccents[slot].setBackgroundColor(Kido.LINE);
				continue;
			}
			Event event = events.get(index);
			int color = categoryColor(event.category);
			rowDates[slot].setText(event.date.format(CARD_DATE).toUpperCase(Locale.ROOT));
			rowTitles[slot].setText(event.title.toUpperCase(Locale.ROOT));
			rowCategories[slot].setText(event.category.toUpperCase(Locale.ROOT));
			rowDates[slot].setTextColor(active ? Kido.AMBER : Kido.DIM);
			rowTitles[slot].setTextColor(active ? Kido.CREAM : Kido.INK);
			rowCategories[slot].setTextColor(active ? color : Kido.DIM);
			rowAccents[slot].setBackgroundColor(active ? Kido.AMBER : Kido.withAlpha(color, 0.55f));
			FrameLayout row = (FrameLayout) rowAccents[slot].getParent();
			row.setBackground(panel(active ? Kido.withAlpha(Kido.ORANGE, 0.13f)
					: Kido.withAlpha(Kido.PANEL, 0.96f), active ? Kido.AMBER : Kido.LINE));
		}

		LocalDate today = LocalDate.now();
		long offset = ChronoUnit.DAYS.between(today, selected.date);
		String relative = offset == 0 ? "TODAY" : offset > 0 ? "IN " + offset + " DAYS" : Math.abs(offset) + " DAYS AGO";
		selectedDate.setText(selected.date.format(DETAIL_DATE).toUpperCase(Locale.ROOT));
		selectedTitle.setText(selected.title.toUpperCase(Locale.ROOT));
		selectedCategory.setText("◆  " + selected.category.toUpperCase(Locale.ROOT));
		selectedCategory.setTextColor(categoryColor(selected.category));
		selectedDescription.setText(selected.description);
		selectedMeta.setText(relative + "    /    " + selected.region + "    /    EVENT "
				+ (selectedIndex + 1) + " OF " + events.size());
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
