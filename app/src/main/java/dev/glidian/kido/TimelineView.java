package dev.glidian.kido;

import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.DecelerateInterpolator;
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
	private final FrameLayout[] cards = new FrameLayout[3];
	private final TextView[] cardDates = new TextView[3];
	private final TextView[] cardTitles = new TextView[3];
	private final TextView[] cardCategories = new TextView[3];
	private final TextView[] cardDescriptions = new TextView[3];
	private final TextView[] cardMeta = new TextView[3];
	private boolean animating;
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

		// Three-card album-art carousel. Side cards sit behind the central event.
		createEventCard(0, 390, 480, 420, false);
		createEventCard(2, 1100, 480, 420, false);
		createEventCard(1, 700, 440, 500, true);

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
		if (!dataReady || events.isEmpty() || animating) return;
		int next = selectedIndex + direction;
		if (next < 0 || next >= events.size()) return;
		animating = true;
		for (int i = 0; i < cards.length; i++) {
			View card = cards[i];
			float distance = Kido.px(direction > 0 ? (i == 1 ? -310 : -400) : (i == 0 ? 310 : 400));
			float scale = direction > 0
					? (i == 2 ? 1.19f : i == 1 ? 0.84f : 0.9f)
					: (i == 0 ? 1.19f : i == 1 ? 0.84f : 0.9f);
			card.animate().translationX(distance)
					.scaleX(scale).scaleY(scale).alpha(i == (direction > 0 ? 0 : 2) ? 0.65f : 1f)
					.setDuration(220).setInterpolator(new DecelerateInterpolator());
		}
		postDelayed(() -> {
			selectedIndex = next;
			render();
			for (FrameLayout card : cards) {
				card.setTranslationX(0f);
				card.setScaleX(1f);
				card.setScaleY(1f);
				card.setAlpha(1f);
			}
			animating = false;
		}, 225);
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
		status.setText(dataReady ? events.size() + " RECORDS  /  " + LocalDate.now().getYear() : "LOADING LOCAL EVENTS");
		for (int slot = 0; slot < cards.length; slot++) {
			int eventIndex = selectedIndex + slot - 1;
			Event event = eventIndex >= 0 && eventIndex < events.size() ? events.get(eventIndex) : null;
			boolean center = slot == 1;
			if (event == null) {
				cardDates[slot].setText("");
				cardTitles[slot].setText(slot == 1 ? "NO EVENTS" : "");
				cardCategories[slot].setText("");
				cardDescriptions[slot].setText("");
				cardMeta[slot].setText("");
				cards[slot].setVisibility(center ? View.VISIBLE : View.INVISIBLE);
				continue;
			}
			cards[slot].setVisibility(View.VISIBLE);
			cardDates[slot].setText(event.date.format(CARD_DATE).toUpperCase(Locale.ROOT));
			cardTitles[slot].setText(event.title.toUpperCase(Locale.ROOT));
			cardCategories[slot].setText(event.category.toUpperCase(Locale.ROOT));
			cardCategories[slot].setTextColor(categoryColor(event.category));
			cardDescriptions[slot].setText(event.description);
			long offset = ChronoUnit.DAYS.between(LocalDate.now(), event.date);
			String relative = offset == 0 ? "TODAY" : offset > 0 ? "IN " + offset + " DAYS" : Math.abs(offset) + " DAYS AGO";
			cardMeta[slot].setText(relative + "  /  " + event.region + "  /  " + (eventIndex + 1) + " OF " + events.size());
			cards[slot].setBackground(panel(center ? Kido.withAlpha(Kido.ORANGE, 0.18f)
					: Kido.withAlpha(Kido.PANEL, 0.98f), center ? Kido.AMBER : Kido.LINE));
			cardDates[slot].setTextColor(center ? Kido.AMBER : Kido.DIM);
			cardTitles[slot].setTextColor(center ? Kido.CREAM : Kido.INK);
		}
	}

	private void createEventCard(int slot, int x, int y, int size, boolean center) {
		FrameLayout card = new FrameLayout(getContext());
		cards[slot] = card;
		card.setBackground(panel(Kido.withAlpha(Kido.PANEL, 0.98f), center ? Kido.AMBER : Kido.LINE));
		card.setElevation(Kido.px(center ? 8 : 2));
		place(this, card, x, y, size, size);

		int pad = center ? 34 : 26;
		cardDates[slot] = label("--", Kido.mono, center ? 19 : 15, Kido.AMBER, 0.04f);
		place(card, cardDates[slot], pad, pad, size - pad * 2, 32);
		cardTitles[slot] = label("", Kido.condBold, center ? 42 : 30, Kido.CREAM, 0.01f);
		cardTitles[slot].setMaxLines(center ? 3 : 2);
		cardTitles[slot].setEllipsize(android.text.TextUtils.TruncateAt.END);
		place(card, cardTitles[slot], pad, center ? 112 : 94, size - pad * 2, center ? 168 : 112);
		cardCategories[slot] = label("", Kido.mono, center ? 17 : 13, Kido.LIME, 0.05f);
		cardCategories[slot].setMaxLines(2);
		cardCategories[slot].setEllipsize(android.text.TextUtils.TruncateAt.END);
		place(card, cardCategories[slot], pad, center ? 306 : 238, size - pad * 2, 48);
		View rule = new View(getContext());
		rule.setBackgroundColor(Kido.withAlpha(Kido.LINE, 0.9f));
		place(card, rule, pad, size - (center ? 112 : 96), size - pad * 2, 2);
		cardDescriptions[slot] = label("", Kido.mono, center ? 16 : 12, Kido.INK, 0.01f);
		cardDescriptions[slot].setMaxLines(center ? 3 : 2);
		cardDescriptions[slot].setEllipsize(android.text.TextUtils.TruncateAt.END);
		place(card, cardDescriptions[slot], pad, size - (center ? 94 : 78), size - pad * 2, center ? 56 : 38);
		cardMeta[slot] = label("", Kido.mono, center ? 13 : 10, Kido.DIM, 0.03f);
		cardMeta[slot].setSingleLine(true);
		cardMeta[slot].setEllipsize(android.text.TextUtils.TruncateAt.END);
		place(card, cardMeta[slot], pad, size - 42, size - pad * 2, 20);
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
