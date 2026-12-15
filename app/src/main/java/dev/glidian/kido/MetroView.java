package dev.glidian.kido;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.os.SystemClock;
import android.util.Log;
import android.util.JsonReader;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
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
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Offline, geographically positioned Pune Metro network explorer. */
final class MetroView extends FrameLayout {
	private static final String TAG = "KidoMetro";
	static final class Station {
		final int number;
		String name = "", type = "", interchangeId = "";
		final double xKm, yKm;

		Station(int number, double xKm, double yKm) {
			this.number = number;
			this.xKm = xKm;
			this.yKm = yKm;
		}
	}

	private static final class Line {
		final String id, name, direction, hudKanji, mapKanji, colorName;
		final int color;
		final List<Station> stations = new ArrayList<>();
		final int initialIndex;
		int selectedIndex;
		boolean detailsLoaded;

		Line(String id, String name, String direction, String hudKanji,
				String mapKanji, String colorName, int color, int initialIndex) {
			this.id = id;
			this.name = name;
			this.direction = direction;
			this.hudKanji = hudKanji;
			this.mapKanji = mapKanji;
			this.colorName = colorName;
			this.color = color;
			this.initialIndex = initialIndex;
		}

		Station selected() {
			return stations.isEmpty() ? null
					: stations.get(Math.max(0, Math.min(selectedIndex, stations.size() - 1)));
		}
	}

	private static final class Junction {
		final double xKm, yKm;

		Junction(double xKm, double yKm) {
			this.xKm = xKm;
			this.yKm = yKm;
		}
	}

	private static final class MapLabel {
		final String label;
		final double xKm, yKm;

		MapLabel(String label, double xKm, double yKm) {
			this.label = label;
			this.xKm = xKm;
			this.yKm = yKm;
		}
	}


	private static final int PINK = 0xFFE91E8F;
	private static final int PURPLE = 0xFF9B5DE5;
	private static final int AQUA = 0xFF00B8D9;
	private static final int ORANGE = 0xFFFF8C24;
	private static final int YELLOW = 0xFFFFD400;
	private static final int WHITE = 0xFFF4F0F4;
	private static final int MUTED = 0xFF827783;
	private static final int PANEL = 0xE60A080D;

	private final List<Line> lines = new ArrayList<>();
	private final List<Junction> junctions = new ArrayList<>();
	private final List<MapLabel> mapLabels = new ArrayList<>();
	private final MapCanvas mapCanvas;
	private final TraceView frame;
	private final View accent;
	private final LinearLayout stationFooter;
	private final TextView xTag, yTag, routeEndpoints, controls, neighbor;
	private final FrameLayout detailsOverlay;
	private int focusedLine;
	private float zoom = 112f;
	private boolean detailsExpanded;
	private boolean routeFocusMode;

	MetroView(Context context) {
		super(context);
		long createStart = SystemClock.elapsedRealtime();
		setFocusable(true);
		setFocusableInTouchMode(true);
		setDescendantFocusability(FOCUS_BLOCK_DESCENDANTS);

		loadGraph(context);
		if (!lines.isEmpty()) loadLineDetails(context, lines.get(0));
		loadMapLabels(context);
		long uiStart = SystemClock.elapsedRealtime();

		long uiStage = SystemClock.elapsedRealtimeNanos();
		mapCanvas = new MapCanvas(context);
		addView(mapCanvas, new FrameLayout.LayoutParams(Kido.px(1920), Kido.px(1080)));
		long mapCanvasNanos = SystemClock.elapsedRealtimeNanos() - uiStage;

		uiStage = SystemClock.elapsedRealtimeNanos();
		frame = new TraceView(context);
		place(frame, 30, 432, 1840, 608);
		long frameNanos = SystemClock.elapsedRealtimeNanos() - uiStage;

		uiStage = SystemClock.elapsedRealtimeNanos();
		accent = new View(context);
		accent.setBackground(new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
				new int[]{Kido.withAlpha(Kido.LIME, 0.55f), Kido.withAlpha(Kido.AMBER, 0.5f),
						Kido.withAlpha(Kido.RED, 0.55f)}));
		accent.setPivotX(0);
		accent.setScaleX(1f);
		place(accent, 30, 344, 1500, 8);
		long accentNanos = SystemClock.elapsedRealtimeNanos() - uiStage;

		uiStage = SystemClock.elapsedRealtimeNanos();
		LinearLayout title = new LinearLayout(context);
		title.setOrientation(LinearLayout.HORIZONTAL);
		title.setGravity(Gravity.BOTTOM);
		long titleContainerNanos = SystemClock.elapsedRealtimeNanos() - uiStage;

		uiStage = SystemClock.elapsedRealtimeNanos();
		title.addView(label("路線", Kido.mincho, 46, Kido.AMBER, 0));
		long titleKanjiNanos = SystemClock.elapsedRealtimeNanos() - uiStage;

		uiStage = SystemClock.elapsedRealtimeNanos();
		title.addView(gap(18));
		long titleGapOneNanos = SystemClock.elapsedRealtimeNanos() - uiStage;

		uiStage = SystemClock.elapsedRealtimeNanos();
		title.addView(label("METRO NAVIGATOR", Kido.condBold, 30, Kido.INK, 0.14f));
		long titleTextNanos = SystemClock.elapsedRealtimeNanos() - uiStage;

		uiStage = SystemClock.elapsedRealtimeNanos();
		title.addView(gap(14));
		long titleGapTwoNanos = SystemClock.elapsedRealtimeNanos() - uiStage;

		uiStage = SystemClock.elapsedRealtimeNanos();
		title.addView(label("SEC-03", Kido.mono, 22, Kido.DIM, 0));
		long titleCodeNanos = SystemClock.elapsedRealtimeNanos() - uiStage;

		uiStage = SystemClock.elapsedRealtimeNanos();
		place(title, 120, 360, -1, 58);
		long titlePlaceNanos = SystemClock.elapsedRealtimeNanos() - uiStage;

		uiStage = SystemClock.elapsedRealtimeNanos();
		routeEndpoints = label("", Kido.mono, 22, Kido.DIM, 0.08f);
		routeEndpoints.setGravity(Gravity.CENTER);
		routeEndpoints.setSingleLine(true);
		routeEndpoints.setEllipsize(android.text.TextUtils.TruncateAt.END);
		long endpointsSetupNanos = SystemClock.elapsedRealtimeNanos() - uiStage;

		uiStage = SystemClock.elapsedRealtimeNanos();
		place(routeEndpoints, 620, 382, 660, 28);
		long endpointsPlaceNanos = SystemClock.elapsedRealtimeNanos() - uiStage;

		uiStage = SystemClock.elapsedRealtimeNanos();
		String networkSummary = networkSummary();
		long networkSummaryNanos = SystemClock.elapsedRealtimeNanos() - uiStage;

		uiStage = SystemClock.elapsedRealtimeNanos();
		TextView networkCount = label(networkSummary, Kido.mono, 22, Kido.DIM, 0.08f);
		networkCount.setGravity(Gravity.END);
		long networkLabelNanos = SystemClock.elapsedRealtimeNanos() - uiStage;

		uiStage = SystemClock.elapsedRealtimeNanos();
		place(networkCount, 1300, 382, 508, 28);
		long networkPlaceNanos = SystemClock.elapsedRealtimeNanos() - uiStage;

		long headerNanos = titleContainerNanos + titleKanjiNanos + titleGapOneNanos
				+ titleTextNanos + titleGapTwoNanos + titleCodeNanos + titlePlaceNanos
				+ endpointsSetupNanos + endpointsPlaceNanos + networkSummaryNanos
				+ networkLabelNanos + networkPlaceNanos;

		uiStage = SystemClock.elapsedRealtimeNanos();
		place(new RulerView(context, 440), 36, 446, 64, 540);
		long rulerNanos = SystemClock.elapsedRealtimeNanos() - uiStage;

		uiStage = SystemClock.elapsedRealtimeNanos();
		stationFooter = new LinearLayout(context);
		stationFooter.setOrientation(LinearLayout.HORIZONTAL);
		stationFooter.setGravity(Gravity.CENTER_VERTICAL);
		xTag = createCoordinateTag(context);
		yTag = createCoordinateTag(context);
		stationFooter.addView(xTag);
		View coordinateGap = gap(8);
		stationFooter.addView(coordinateGap);
		stationFooter.addView(yTag);
		place(stationFooter, 122, 966, 350, 34);
		long footerNanos = SystemClock.elapsedRealtimeNanos() - uiStage;

		uiStage = SystemClock.elapsedRealtimeNanos();
		controls = label("LEFT/RIGHT // STATION   UP/DOWN // LINE   CH +/- // ZOOM   OK // DETAILS",
				Kido.mono, 18, Kido.DIM, 0.02f);
		controls.setSingleLine(false);
		controls.setGravity(Gravity.CENTER);
		controls.setLineSpacing(Kido.px(3), 1f);
		place(controls, 500, 974, 1000, 54);
		long controlsNanos = SystemClock.elapsedRealtimeNanos() - uiStage;

		uiStage = SystemClock.elapsedRealtimeNanos();
		neighbor = label("系統  SYSTEM  ▶", Kido.condBold, 26, Kido.DIM, 0.14f);
		neighbor.setGravity(Gravity.END);
		place(neighbor, 122, 966, 1676, 34);
		long neighborNanos = SystemClock.elapsedRealtimeNanos() - uiStage;

		uiStage = SystemClock.elapsedRealtimeNanos();
		detailsOverlay = new FrameLayout(context);
		detailsOverlay.setPivotX(Kido.px(960));
		detailsOverlay.setPivotY(Kido.px(650));
		detailsOverlay.setVisibility(View.GONE);
		addView(detailsOverlay, new FrameLayout.LayoutParams(Kido.px(1920), Kido.px(1080)));
		long detailsOverlayNanos = SystemClock.elapsedRealtimeNanos() - uiStage;

		uiStage = SystemClock.elapsedRealtimeNanos();
		updateReadout();
		long readoutNanos = SystemClock.elapsedRealtimeNanos() - uiStage;
		long creationEnd = SystemClock.elapsedRealtime();
		Log.d(TAG, "UI components mapCanvas=" + (mapCanvasNanos / 1_000_000f)
				+ "ms frame=" + (frameNanos / 1_000_000f)
				+ "ms accent=" + (accentNanos / 1_000_000f)
				+ "ms header=" + (headerNanos / 1_000_000f)
				+ "ms headerParts titleContainer=" + (titleContainerNanos / 1_000_000f)
				+ "ms kanji=" + (titleKanjiNanos / 1_000_000f)
				+ "ms gap1=" + (titleGapOneNanos / 1_000_000f)
				+ "ms titleText=" + (titleTextNanos / 1_000_000f)
				+ "ms gap2=" + (titleGapTwoNanos / 1_000_000f)
				+ "ms titleCode=" + (titleCodeNanos / 1_000_000f)
				+ "ms titlePlace=" + (titlePlaceNanos / 1_000_000f)
				+ "ms endpointsSetup=" + (endpointsSetupNanos / 1_000_000f)
				+ "ms endpointsPlace=" + (endpointsPlaceNanos / 1_000_000f)
				+ "ms networkSummary=" + (networkSummaryNanos / 1_000_000f)
				+ "ms networkLabel=" + (networkLabelNanos / 1_000_000f)
				+ "ms networkPlace=" + (networkPlaceNanos / 1_000_000f)
				+ "ms ruler=" + (rulerNanos / 1_000_000f)
				+ "ms footer=" + (footerNanos / 1_000_000f)
				+ "ms controls=" + (controlsNanos / 1_000_000f)
				+ "ms neighbor=" + (neighborNanos / 1_000_000f)
				+ "ms detailsOverlay=" + (detailsOverlayNanos / 1_000_000f)
				+ "ms readout=" + (readoutNanos / 1_000_000f) + "ms");
		Log.d(TAG, "UI creation=" + (creationEnd - uiStart) + "ms");
		Log.d(TAG, "total creation=" + (creationEnd - createStart) + "ms");
	}

	boolean movePrevious() {
		Line line = focused();
		if (line == null || line.selectedIndex <= 0) return false;
		line.selectedIndex--;
		detailsExpanded = false;
		hideDetailsImmediately();
		updateReadout();
		mapCanvas.invalidate();
		return true;
	}

	boolean moveNext() {
		Line line = focused();
		if (line == null || line.selectedIndex >= line.stations.size() - 1) return false;
		line.selectedIndex++;
		detailsExpanded = false;
		hideDetailsImmediately();
		updateReadout();
		mapCanvas.invalidate();
		return true;
	}

	void switchLine(boolean next) {
		if (lines.size() < 2) return;
		Line current = focused();
		Station station = current != null ? current.selected() : null;
		int targetIndex = (focusedLine + (next ? 1 : lines.size() - 1)) % lines.size();
		Line target = lines.get(targetIndex);
		loadLineDetails(getContext(), target);
		if (station != null) {
			int nearest = 0;
			double nearestDistance = Double.MAX_VALUE;
			for (int i = 0; i < target.stations.size(); i++) {
				Station candidate = target.stations.get(i);
				if (!station.interchangeId.isEmpty() && station.interchangeId.equals(candidate.interchangeId)) {
					nearest = i;
					nearestDistance = -1;
					break;
				}
				double dx = candidate.xKm - station.xKm;
				double dy = candidate.yKm - station.yKm;
				double distance = dx * dx + dy * dy;
				if (distance < nearestDistance) {
					nearestDistance = distance;
					nearest = i;
				}
			}
			target.selectedIndex = nearest;
		}
		focusedLine = targetIndex;
		detailsExpanded = false;
		hideDetailsImmediately();
		updateReadout();
		mapCanvas.invalidate();
	}

	void zoomIn() {
		zoom = Math.min(260f, zoom * 1.22f);
		mapCanvas.invalidate();
	}

	void zoomOut() {
		zoom = Math.max(48f, zoom / 1.22f);
		mapCanvas.invalidate();
	}

	boolean toggleRouteFocusMode() {
		routeFocusMode = !routeFocusMode;
		if (routeFocusMode && detailsExpanded) {
			detailsExpanded = false;
			hideDetailsImmediately();
		}
		updateReadout();
		mapCanvas.invalidate();
		return routeFocusMode;
	}

	boolean isRouteFocusMode() {
		return routeFocusMode;
	}

	boolean isDetailsExpanded() {
		return detailsExpanded;
	}

	void toggleDetails() {
		detailsExpanded = !detailsExpanded;
		if (detailsExpanded) showDetails();
		else hideDetails();
		updateReadout();
	}

	Station getSelectedStation() {
		Line line = focused();
		return line != null ? line.selected() : null;
	}

	String getLineKanji() {
		Line line = focused();
		return line != null ? line.hudKanji : "路線";
	}

	String getLineName() {
		Line line = focused();
		if (line == null) return "METRO";
		return line.colorName.isEmpty()
				? line.name.toUpperCase(Locale.ROOT)
				: line.colorName.toUpperCase(Locale.ROOT) + " LINE";
	}

	int getLineColor() {
		Line line = focused();
		return line != null ? line.color : WHITE;
	}

	int getSelectedCount() {
		Line line = focused();
		return line != null ? line.stations.size() : 0;
	}

	private Line focused() {
		return lines.isEmpty() ? null : lines.get(focusedLine);
	}

	void intro() {
		frame.trace(620);
	}

	private Line createLine(String id) {
		switch (id) {
			case "3":
				return new Line("3", "Line 3", "Maan to District Court",
						"桃色線", "桃", "PINK", PINK, 21);
			case "1":
				return new Line("1", "Line 1", "Bhakti Shakti to Katraj",
						"紫色線", "紫", "PURPLE", PURPLE, 14);
			case "2":
				return new Line("2", "Line 2", "Chandni Chowk to Vitthalwadi",
						"水色線", "青", "AQUA", AQUA, 10);
			case "4":
				return new Line("4", "Line 4", "Khadakwasla to Kharadi",
						"橙色線", "橙", "ORANGE", ORANGE, 9);
			case "4a":
				return new Line("4a", "Line 4A", "Nal Stop to Manik Baug",
						"黄色線", "黄", "YELLOW", YELLOW, 4);
			default:
				return null;
		}
	}

	private static int parseInt(String value, int start, int end) {
		int result = 0;
		for (int i = start; i < end; i++) {
			result = result * 10 + value.charAt(i) - '0';
		}
		return result;
	}

	private static double parseDouble(String value, int start, int end) {
		boolean negative = value.charAt(start) == '-';
		if (negative) start++;

		double result = 0;
		while (start < end && value.charAt(start) != '.') {
			result = result * 10 + value.charAt(start++) - '0';
		}

		if (start < end) {
			double fraction = 0.1;
			for (start++; start < end; start++) {
				result += (value.charAt(start) - '0') * fraction;
				fraction *= 0.1;
			}
		}

		return negative ? -result : result;
	}

	private void loadGraph(Context context) {
		long start = SystemClock.elapsedRealtime();
		long stage = SystemClock.elapsedRealtimeNanos();
		long readEnd = stage;
		long parseEnd = stage;
		long stationCreationNanos = 0;
		try {
			for (String id : new String[]{"3", "1", "2", "4", "4a"}) {
				Line line = createLine(id);
				if (line != null) lines.add(line);
			}
			long lineSetupEnd = SystemClock.elapsedRealtimeNanos();

			Line[] lineLookup = new Line[5];
			for (Line line : lines) {
				switch (line.id) {
					case "3": lineLookup[0] = line; break;
					case "1": lineLookup[1] = line; break;
					case "2": lineLookup[2] = line; break;
					case "4": lineLookup[3] = line; break;
					case "4a": lineLookup[4] = line; break;
				}
			}
			int stationCount = 0;
		long junctionParseNanos = 0;
			try (InputStream input = context.getAssets().open("graph.json")) {
				readEnd = SystemClock.elapsedRealtimeNanos();
				try (JsonReader reader = new JsonReader(new InputStreamReader(input, "UTF-8"))) {
					reader.beginObject();
					while (reader.hasNext()) {
						String key = reader.nextName();
						if ("junctions".equals(key)) {
							long junctionStart = SystemClock.elapsedRealtimeNanos();
							reader.beginArray();
							while (reader.hasNext()) {
								reader.beginArray();
								double xKm = reader.nextDouble();
								double yKm = reader.nextDouble();
								reader.endArray();
								junctions.add(new Junction(xKm, yKm));
							}
							reader.endArray();
							junctionParseNanos += SystemClock.elapsedRealtimeNanos() - junctionStart;
						} else if ("stations".equals(key)) {
							reader.beginArray();
							while (reader.hasNext()) {
								String value = reader.nextString();
								int firstDash = value.indexOf('-');
								int firstPipe = value.indexOf('|', firstDash + 1);
								int secondPipe = value.indexOf('|', firstPipe + 1);
								if (firstDash <= 0 || firstPipe <= firstDash || secondPipe <= firstPipe) continue;

								Line line;
								String lineId = value.substring(0, firstDash);
								if ("3".equals(lineId)) line = lineLookup[0];
								else if ("1".equals(lineId)) line = lineLookup[1];
								else if ("2".equals(lineId)) line = lineLookup[2];
								else if ("4".equals(lineId)) line = lineLookup[3];
								else if ("4a".equals(lineId)) line = lineLookup[4];
								else continue;
								if (line == null) continue;

								int number = parseInt(value, firstDash + 1, firstPipe);
								double xKm = parseDouble(value, firstPipe + 1, secondPipe);
								double yKm = parseDouble(value, secondPipe + 1, value.length());
								line.stations.add(new Station(number, xKm, yKm));
								stationCount++;
							}
							reader.endArray();
						} else {
							reader.skipValue();
						}
					}
					reader.endObject();
				}
			}			parseEnd = SystemClock.elapsedRealtimeNanos();

			for (Line line : lines) {
				line.selectedIndex = Math.min(line.initialIndex, Math.max(0, line.stations.size() - 1));
			}
			long selectionEnd = SystemClock.elapsedRealtimeNanos();


			long graphReadAndParseNanos = parseEnd - readEnd;
			long graphParseNanos = graphReadAndParseNanos - stationCreationNanos;
			Log.d(TAG, "graph line setup=" + ((lineSetupEnd - stage) / 1_000_000f) + "ms");
			Log.d(TAG, "graph asset read=" + ((readEnd - lineSetupEnd) / 1_000_000f) + "ms");
			Log.d(TAG, "graph JSON parse=" + (graphParseNanos / 1_000_000f) + "ms");
			Log.d(TAG, "graph station creation=" + (stationCreationNanos / 1_000_000f) + "ms");
			Log.d(TAG, "graph stream read + JSON parse=" + (graphReadAndParseNanos / 1_000_000f) + "ms");
			Log.d(TAG, "graph junction coordinates count=" + junctions.size() + " parse="
					+ (junctionParseNanos / 1_000_000f) + "ms");
			Log.d(TAG, "graph selection setup=" + ((selectionEnd - parseEnd) / 1_000_000f) + "ms");
			Log.d(TAG, "graph ready stations=" + stationCount + " duration="
					+ (SystemClock.elapsedRealtime() - start) + "ms");
		} catch (Exception ignored) {
			lines.clear();
		}
	}

	private void loadLineDetails(Context context, Line line) {
		if (line == null || line.detailsLoaded) return;
		long start = SystemClock.elapsedRealtime();
		long readStart = SystemClock.elapsedRealtimeNanos();
		long readEnd = readStart;
		long parseEnd = readStart;
		long stationJsonReadNanos = 0;
		long stationLookupNanos = 0;
		long stationFieldsNanos = 0;
		int stationCount = 0;
		try (InputStream input = context.getAssets().open("metro_line_" + line.id + ".json")) {
			readEnd = SystemClock.elapsedRealtimeNanos();
			try (JsonReader reader = new JsonReader(new InputStreamReader(input, "UTF-8"))) {
				reader.beginObject();
				while (reader.hasNext()) {
					String key = reader.nextName();
					if (!"stations".equals(key)) {
						reader.skipValue();
						continue;
					}
					reader.beginArray();
					while (reader.hasNext()) {
						long jsonReadStart = SystemClock.elapsedRealtimeNanos();
						reader.beginObject();
						int number = 0;
						String name = "";
						String interchangeId = "";
						while (reader.hasNext()) {
							String field = reader.nextName();
							if ("station_number".equals(field)) {
								if (reader.peek() == android.util.JsonToken.NULL) reader.nextNull();
								else number = reader.nextInt();
							} else if ("name".equals(field)) {
								if (reader.peek() == android.util.JsonToken.NULL) reader.nextNull();
								else name = reader.nextString();
							} else if ("interchange_id".equals(field)) {
								if (reader.peek() == android.util.JsonToken.NULL) reader.nextNull();
								else interchangeId = reader.nextString();
							} else {
								reader.skipValue();
							}
						}
						reader.endObject();
						stationJsonReadNanos += SystemClock.elapsedRealtimeNanos() - jsonReadStart;
						stationCount++;

						long lookupStart = SystemClock.elapsedRealtimeNanos();
						if (number > 0 && number <= line.stations.size()) {
							Station station = line.stations.get(number - 1);
							if (station.number == number) {
								long fieldsStart = SystemClock.elapsedRealtimeNanos();
								station.name = name;
								station.interchangeId = interchangeId;
								stationFieldsNanos += SystemClock.elapsedRealtimeNanos() - fieldsStart;
							}
						}
						stationLookupNanos += SystemClock.elapsedRealtimeNanos() - lookupStart;
					}
					reader.endArray();
					break;
				}
			}
			parseEnd = SystemClock.elapsedRealtimeNanos();

			line.detailsLoaded = true;
			Log.d(TAG, "details asset read=" + ((readEnd - readStart) / 1_000_000f) + "ms");
			Log.d(TAG, "details JSON parse=" + ((parseEnd - readEnd) / 1_000_000f) + "ms");
			Log.d(TAG, "details stream read + JSON parse=" + ((parseEnd - readStart) / 1_000_000f) + "ms");
			Log.d(TAG, "details station JSON read=" + (stationJsonReadNanos / 1_000_000f) + "ms");
			Log.d(TAG, "details station lookup=" + (stationLookupNanos / 1_000_000f) + "ms");
			Log.d(TAG, "details station fields=" + (stationFieldsNanos / 1_000_000f) + "ms");
			Log.d(TAG, "details ready line=" + line.id + " stations=" + stationCount
					+ " duration=" + (SystemClock.elapsedRealtime() - start) + "ms");
		} catch (Exception ignored) {
			// Keep graph coordinates available even if station names cannot be read.
		}
	}

	private void loadMapLabels(Context context) {
		long totalStart = SystemClock.elapsedRealtimeNanos();
		long assetOpenEnd = totalStart;
		long parseEnd = totalStart;
		int labelCount = 0;
		try (InputStream input = context.getAssets().open("pune_map_labels.txt")) {
			assetOpenEnd = SystemClock.elapsedRealtimeNanos();
			try (BufferedReader reader = new BufferedReader(new InputStreamReader(input, "UTF-8"))) {
				String record;
				while ((record = reader.readLine()) != null) {
					int firstPipe = record.indexOf('|');
					int secondPipe = record.indexOf('|', firstPipe + 1);
					if (firstPipe <= 0 || secondPipe <= firstPipe) continue;

					String name = record.substring(0, firstPipe);
					if (name.isEmpty()) continue;
					double xKm = parseDouble(record, firstPipe + 1, secondPipe);
					double yKm = parseDouble(record, secondPipe + 1, record.length());
					mapLabels.add(new MapLabel(name, xKm, yKm));
					labelCount++;
				}
			}
			parseEnd = SystemClock.elapsedRealtimeNanos();
		} catch (Exception ignored) {
			mapLabels.clear();
			parseEnd = SystemClock.elapsedRealtimeNanos();
		}
		long totalEnd = SystemClock.elapsedRealtimeNanos();
		Log.d(TAG, "map labels TOTAL=" + ((totalEnd - totalStart) / 1_000_000f) + "ms");
		Log.d(TAG, "map labels asset open=" + ((assetOpenEnd - totalStart) / 1_000_000f) + "ms"
				+ " text read + parse=" + ((parseEnd - assetOpenEnd) / 1_000_000f) + "ms"
				+ " records=" + labelCount);
	}

	private String networkSummary() {
		int stations = 0;
		for (Line line : lines) stations += line.stations.size();
		return String.format(Locale.ROOT, "%02d ROUTES  //  %03d STATION RECORDS", lines.size(), stations);
	}


	private FrameLayout.LayoutParams panelParams(int x, int y, int width, int height) {
		FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(
				Kido.px(width), Kido.px(height));
		params.leftMargin = Kido.px(x);
		params.topMargin = Kido.px(y);
		return params;
	}

	private void showDetails() {
		detailsOverlay.setVisibility(View.GONE);
		loadSelectedStationType(getContext(), focused(), getSelectedStation());
		mapCanvas.revealStationType();
	}

	private void loadSelectedStationType(Context context, Line line, Station selected) {
		if (line == null || selected == null) return;
		try (InputStream input = context.getAssets().open("metro_line_" + line.id + ".json");
				JsonReader reader = new JsonReader(new InputStreamReader(input, "UTF-8"))) {
			reader.beginObject();
			while (reader.hasNext()) {
				String key = reader.nextName();
				if (!"station_details".equals(key)) {
					reader.skipValue();
					continue;
				}
				reader.beginArray();
				while (reader.hasNext()) {
					reader.beginObject();
					int number = 0;
					String type = "";
					while (reader.hasNext()) {
						String field = reader.nextName();
						if ("station_number".equals(field)) {
							if (reader.peek() == android.util.JsonToken.NULL) reader.nextNull();
							else number = reader.nextInt();
						} else if ("type".equals(field)) {
							if (reader.peek() == android.util.JsonToken.NULL) reader.nextNull();
							else type = reader.nextString();
						} else {
							reader.skipValue();
						}
					}
					reader.endObject();
					if (number == selected.number) {
						selected.type = type;
						return;
					}
				}
				reader.endArray();
				return;
			}
		} catch (Exception ignored) {
			// Station names and graph coordinates remain available if details cannot be read.
		}
	}

	private void hideDetails() {
		detailsOverlay.animate().cancel();
		detailsOverlay.setVisibility(View.GONE);
		mapCanvas.stopStationTypeReveal();
	}

	private void hideDetailsImmediately() {
		detailsOverlay.animate().cancel();
		detailsOverlay.setAlpha(0f);
		detailsOverlay.setScaleX(1f);
		detailsOverlay.setScaleY(1f);
		detailsOverlay.setVisibility(View.GONE);
		mapCanvas.stopStationTypeReveal();
	}

	private void updateReadout() {
		Line line = focused();
		Station station = getSelectedStation();
		if (station == null || line == null) {
			return;
		}
		xTag.setText(String.format(Locale.ROOT, "X %.3f KM", station.xKm));
		yTag.setText(String.format(Locale.ROOT, "Y %.3f KM", station.yKm));
		((GradientDrawable) xTag.getBackground()).setStroke(Kido.px(1), line.color);
		((GradientDrawable) yTag.getBackground()).setStroke(Kido.px(1), line.color);
		routeEndpoints.setText(line.direction.toUpperCase(Locale.ROOT).replace(" TO ", "  >  "));
		String controlHint = detailsExpanded
				? "OK // BACK  CLOSE STATION DATA"
				: routeFocusMode
						? "ROUTE FOCUS // LONG OK TO EXIT   LEFT/RIGHT // STATION"
						: "LEFT/RIGHT // STATION   UP/DOWN // LINE   CH +/- // ZOOM   OK // INFO";
		controls.setText(routeFocusMode ? controlHint : controlHint + "\nLONG OK // ROUTE FOCUS");
	}

	private TextView createCoordinateTag(Context context) {
		TextView tag = label("", Kido.mono, 18, Kido.CREAM, 0.04f);
		tag.setSingleLine(true);
		tag.setGravity(Gravity.CENTER);
		tag.setPadding(Kido.px(9), Kido.px(4), Kido.px(9), Kido.px(4));
		GradientDrawable background = new GradientDrawable();
		background.setColor(0xCC0A080D);
		background.setCornerRadius(Kido.px(2));
		background.setStroke(Kido.px(1), Kido.LINE);
		tag.setBackground(background);
		return tag;
	}

	private TextView label(String value, Typeface face, int size, int color, float spacing) {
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

	private void place(View view, int x, int y, int width, int height) {
		FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(
				width < 0 ? width : Kido.px(width), height < 0 ? height : Kido.px(height));
		params.leftMargin = Kido.px(x);
		params.topMargin = Kido.px(y);
		addView(view, params);
	}

	private final class MapCanvas extends View {
		private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
		private final RectF plot = new RectF();
		private final Typeface mono = Typeface.create("monospace", Typeface.NORMAL);
		private boolean junctionDrawLogged;

		MapCanvas(Context context) {
			super(context);
			setLayerType(View.LAYER_TYPE_SOFTWARE, null);
		}

		@Override
		protected void onDraw(Canvas canvas) {
			super.onDraw(canvas);
			float sx = getWidth() / 1920f;
			float sy = getHeight() / 1080f;
			canvas.save();
			canvas.scale(sx, sy);
			drawGraph(canvas);
			canvas.restore();
		}

		private void drawGraph(Canvas canvas) {
			plot.set(112, 452, 1808, 952);
			paint.setStyle(Paint.Style.FILL);
			paint.setColor(PANEL);
			canvas.drawRect(plot, paint);

			// Square MAGI-style perimeter with restrained segmented corner accents.
			paint.setStyle(Paint.Style.STROKE);
			paint.setStrokeWidth(1.5f);
			paint.setColor(Kido.LINE);
			canvas.drawRect(plot, paint);
			paint.setStrokeWidth(3);
			paint.setColor(Kido.DIM);
			float corner = 34;
			canvas.drawLine(plot.left, plot.top, plot.left + corner, plot.top, paint);
			canvas.drawLine(plot.left, plot.top, plot.left, plot.top + corner, paint);
			canvas.drawLine(plot.right - corner, plot.top, plot.right, plot.top, paint);
			canvas.drawLine(plot.right, plot.top, plot.right, plot.top + corner, paint);
			canvas.drawLine(plot.left, plot.bottom - corner, plot.left, plot.bottom, paint);
			canvas.drawLine(plot.left, plot.bottom, plot.left + corner, plot.bottom, paint);
			canvas.drawLine(plot.right - corner, plot.bottom, plot.right, plot.bottom, paint);
			canvas.drawLine(plot.right, plot.bottom - corner, plot.right, plot.bottom, paint);

			canvas.save();
			canvas.clipRect(plot);
			for (int x = 150; x < 1808; x += 100) {
				paint.setColor(0x182F2632);
				paint.setStrokeWidth(1);
				canvas.drawLine(x, plot.top, x, plot.bottom, paint);
			}
			for (int y = 472; y < 836; y += 70) {
				canvas.drawLine(plot.left, y, plot.right, y, paint);
			}

			if (routeFocusMode) {
				paint.setStyle(Paint.Style.FILL);
				paint.setColor(0xA0000000);
				canvas.drawRect(plot, paint);
			}

			Station selected = getSelectedStation();
			if (selected != null) {
				float cx = plot.centerX();
				float cy = plot.centerY();
				for (int lineIndex = 0; lineIndex < lines.size(); lineIndex++) {
					Line line = lines.get(lineIndex);
					if (line.stations.size() < 2) continue;
					boolean active = lineIndex == focusedLine;
					paint.setStyle(Paint.Style.STROKE);
					paint.setStrokeWidth(active ? 7 : 4);
					paint.setStrokeCap(Paint.Cap.ROUND);
					paint.setColor(active ? line.color : routeFocusMode
							? (line.color & 0x00FFFFFF) | 0x33000000
							: (line.color & 0x00FFFFFF) | 0x99000000);
					for (int i = 0; i < line.stations.size() - 1; i++) {
						Station a = line.stations.get(i), b = line.stations.get(i + 1);
						float x1 = cx + (float) (a.xKm - selected.xKm) * zoom;
						float y1 = cy - (float) (a.yKm - selected.yKm) * zoom;
						float x2 = cx + (float) (b.xKm - selected.xKm) * zoom;
						float y2 = cy - (float) (b.yKm - selected.yKm) * zoom;
						canvas.drawLine(x1, y1, x2, y2, paint);
					}
				}

				for (int lineIndex = 0; lineIndex < lines.size(); lineIndex++) {
					Line line = lines.get(lineIndex);
					boolean activeLine = lineIndex == focusedLine;
					for (int i = 0; i < line.stations.size(); i++) {
						Station station = line.stations.get(i);
						float x = cx + (float) (station.xKm - selected.xKm) * zoom;
						float y = cy - (float) (station.yKm - selected.yKm) * zoom;
						if (x < plot.left - 20 || x > plot.right + 20 || y < plot.top - 20 || y > plot.bottom + 20) continue;
						boolean active = activeLine && i == line.selectedIndex;
						paint.setStyle(Paint.Style.FILL);
						paint.setColor(active ? WHITE : activeLine ? line.color
								: routeFocusMode ? 0x337D7480 : 0x887D7480);
						canvas.drawCircle(x, y, active ? 11 : activeLine ? 6 : 4, paint);
						if (active) {
							paint.setStyle(Paint.Style.STROKE);
							paint.setStrokeWidth(3);
							paint.setColor(line.color);							canvas.drawCircle(x, y, 19, paint);
						}
					}
				}
				drawJunctions(canvas, selected, cx, cy);
				if (routeFocusMode) drawRouteStationNames(canvas, focused(), cx, cy);
				drawMapLabels(canvas, selected, cx, cy);

				paint.setStyle(Paint.Style.STROKE);
				paint.setStrokeWidth(2);
				paint.setColor(0x66FFFFFF);
				canvas.drawCircle(cx, cy, 30, paint);
				Line activeLine = focused();
				if (!detailsExpanded && !routeFocusMode && activeLine != null) {
					drawSelectedStationLabel(canvas, selected, activeLine, cx, cy);
				}
			}

			drawLineIdentity(canvas);
			drawCompass(canvas);
			drawScale(canvas);
			if (detailsExpanded) drawStationCallouts(canvas);
			canvas.restore();
		}

		private void drawJunctions(Canvas canvas, Station selected, float cx, float cy) {
			long drawStart = junctionDrawLogged ? 0 : SystemClock.elapsedRealtimeNanos();
			paint.setStyle(Paint.Style.FILL);
			for (Junction junction : junctions) {
				float x = cx + (float) (junction.xKm - selected.xKm) * zoom;
				float y = cy - (float) (junction.yKm - selected.yKm) * zoom;
				if (x < plot.left - 5 || x > plot.right + 5
						|| y < plot.top - 5 || y > plot.bottom + 5) continue;
				paint.setColor(0xFF08070A);
				canvas.drawCircle(x, y, 7f, paint);
				paint.setColor(WHITE);
				canvas.drawCircle(x, y, 4.2f, paint);
			}
			if (!junctionDrawLogged) {
				junctionDrawLogged = true;
				Log.d(TAG, "junction overlay draw (first frame)="
						+ ((SystemClock.elapsedRealtimeNanos() - drawStart) / 1_000_000f) + "ms");
			}
		}

		private void drawMapLabels(Canvas canvas, Station selected, float cx, float cy) {
			final ArrayList<RectF> occupied = new ArrayList<>();

			paint.setStyle(Paint.Style.FILL);
			paint.setTypeface(Typeface.create("sans-serif-condensed", Typeface.BOLD));
			paint.setTextSize(15);
			paint.setTextAlign(Paint.Align.CENTER);
			paint.setColor(Kido.withAlpha(Kido.CREAM, routeFocusMode ? 0.16f : 0.42f));
			paint.setShadowLayer(3, 0, 1, 0xDD000000);

			for (MapLabel label : mapLabels) {
				float x = cx + (float) (label.xKm - selected.xKm) * zoom;
				float y = cy - (float) (label.yKm - selected.yKm) * zoom;

				if (x < plot.left + 8 || x > plot.right - 8
						|| y < plot.top + 18 || y > plot.bottom - 8) continue;

				float width = paint.measureText(label.label);
				RectF bounds = new RectF(x - width / 2f - 5, y - 17, x + width / 2f + 5, y + 4);
				boolean overlaps = false;
				for (RectF previous : occupied) {
					if (RectF.intersects(bounds, previous)) {
						overlaps = true;
						break;
					}
				}
				if (overlaps) continue;

				occupied.add(bounds);
				canvas.drawText(label.label, x, y, paint);
			}
			paint.clearShadowLayer();
			paint.setTextAlign(Paint.Align.LEFT);
		}

		private ValueAnimator typeAnimator;
		private int typeRevealCount;

		void revealStationType() {
			if (typeAnimator != null) typeAnimator.cancel();
			Line line = focused();
			Station station = getSelectedStation();
			if (line == null || station == null) return;

			int total = stationDetailCharacterCount();
			typeRevealCount = 0;
			typeAnimator = ValueAnimator.ofInt(0, total);
			typeAnimator.setDuration(Math.max(250, total * 14L));
			typeAnimator.setInterpolator(new android.view.animation.LinearInterpolator());
			typeAnimator.addUpdateListener(animation -> {
				typeRevealCount = (int) animation.getAnimatedValue();
				invalidate();
			});
			typeAnimator.addListener(new android.animation.AnimatorListenerAdapter() {
				@Override
				public void onAnimationEnd(android.animation.Animator animation) {
					if (typeAnimator == animation) typeAnimator = null;
				}
			});
			typeAnimator.start();
		}

		void stopStationTypeReveal() {
			if (typeAnimator != null) {
				typeAnimator.cancel();
				typeAnimator = null;
			}
			typeRevealCount = 0;
			invalidate();
		}

		private String detailValue(String value) {
			String result = value == null ? "" : value.trim().toUpperCase(Locale.ROOT);
			return result.isEmpty() ? "UNAVAILABLE" : result;
		}

		private int stationDetailCharacterCount() {
			Line line = focused();
			Station station = getSelectedStation();
			if (line == null || station == null) return 0;
			int index = line.selectedIndex;
			String next = index < line.stations.size() - 1
					? line.stations.get(index + 1).name : "TERMINAL STATION";
			String previous = index > 0
					? line.stations.get(index - 1).name : "TERMINAL STATION";
			return detailValue(next).length() + detailValue(previous).length()
					+ detailValue(station.name).length() + detailValue(station.type).length();
		}

		private void drawStationCallouts(Canvas canvas) {
			Line line = focused();
			Station station = getSelectedStation();
			if (station == null || line == null) return;

			int index = line.selectedIndex;
			String next = index < line.stations.size() - 1
					? line.stations.get(index + 1).name : "TERMINAL STATION";
			String previous = index > 0
					? line.stations.get(index - 1).name : "TERMINAL STATION";

			float leftColumnStart = plot.left + 48;
			float leftColumnEnd = 760;
			float rightColumnStart = 1240;
			float rightColumnEnd = plot.right - 72;
			int glowColor = Kido.GREEN;
			int textColor = Kido.LIME;
			int[] revealBudget = {typeRevealCount};

			float leftWidth = leftColumnEnd - leftColumnStart;
			float rightWidth = rightColumnEnd - rightColumnStart;
			float leftHeight = detailSectionHeight(next, 2, leftWidth)
					+ detailSectionHeight(previous, 2, leftWidth);
			float rightHeight = detailSectionHeight(station.name, 2, rightWidth)
					+ detailSectionHeight(station.type, 3, rightWidth);

			float leftTop = plot.centerY() - leftHeight / 2f + 30;
			leftTop = drawDetailSection(canvas, "NEXT STATION", next,
					leftColumnStart, leftColumnEnd, leftTop, 2, glowColor, textColor, false, revealBudget);
			drawDetailSection(canvas, "PREVIOUS STATION", previous,
					leftColumnStart, leftColumnEnd, leftTop, 2, glowColor, textColor, false, revealBudget);

			float rightTop = plot.centerY() - rightHeight / 2f + 30;
			rightTop = drawDetailSection(canvas, "STATION NAME", station.name,
					rightColumnStart, rightColumnEnd, rightTop, 2, glowColor, textColor, true, revealBudget);
			drawDetailSection(canvas, "STATION TYPE", station.type,
					rightColumnStart, rightColumnEnd, rightTop, 3, glowColor, textColor, true, revealBudget);

			paint.clearShadowLayer();
			paint.setTextAlign(Paint.Align.LEFT);
		}

		private float detailSectionHeight(String value, int maxLines, float available) {
			paint.setTypeface(Typeface.create("sans-serif-condensed", Typeface.BOLD));
			paint.setTextSize(30);
			String remaining = value == null ? "" : value.trim().toUpperCase(Locale.ROOT);
			if (remaining.isEmpty()) remaining = "UNAVAILABLE";
			int lines = 0;
			while (!remaining.isEmpty() && lines < maxLines) {
				int count = paint.breakText(remaining, true, available, null);
				if (count <= 0) break;
				int end = count;
				if (count < remaining.length()) {
					int space = remaining.lastIndexOf(' ', count);
					if (space > 0) end = space;
				}
				remaining = remaining.substring(end).trim();
				lines++;
			}
			return 54 + 38 * lines;
		}

		private float drawDetailSection(Canvas canvas, String heading, String value,
				float left, float right, float top, int maxLines, int glowColor, int textColor,
				boolean alignRight, int[] revealBudget) {
			float textX = alignRight ? right : left;
			paint.setStyle(Paint.Style.FILL);
			paint.setTypeface(mono);
			paint.setTextAlign(alignRight ? Paint.Align.RIGHT : Paint.Align.LEFT);
			paint.setTextSize(15);
			paint.setColor(glowColor);
			paint.setShadowLayer(5, 0, 0, glowColor);
			boolean sectionActive = revealBudget[0] >= 0;
			if (sectionActive) {
				canvas.drawText(heading, textX, top + 14, paint);
			}

			paint.setTypeface(Typeface.create("sans-serif-condensed", Typeface.BOLD));
			paint.setTextSize(30);
			paint.setColor(textColor);
			paint.setShadowLayer(8, 0, 0, glowColor);

			String fullValue = detailValue(value);
			int visibleLength = sectionActive
					? Math.min(fullValue.length(), revealBudget[0]) : 0;
			if (sectionActive) {
				revealBudget[0] -= visibleLength;
				if (visibleLength < fullValue.length()) revealBudget[0] = -1;
			}
			String remaining = fullValue.substring(0, visibleLength);
			ArrayList<String> wrapped = new ArrayList<>();
			float available = right - left;
			while (!remaining.isEmpty() && wrapped.size() < maxLines) {
				int count = paint.breakText(remaining, true, available, null);
				if (count <= 0) break;
				int end = count;
				if (count < remaining.length()) {
					int space = remaining.lastIndexOf(' ', count);
					if (space > 0) end = space;
				}
				wrapped.add(remaining.substring(0, end).trim());
				remaining = remaining.substring(end).trim();
			}
			if (!remaining.isEmpty() && !wrapped.isEmpty()) {
				int lastIndex = wrapped.size() - 1;
				String last = wrapped.get(lastIndex);
				while (paint.measureText(last + "…") > available && last.length() > 1) {
					last = last.substring(0, last.length() - 1);
				}
				wrapped.set(lastIndex, last + "…");
			}

			float baseline = top + 45;
			for (String row : wrapped) {
				canvas.drawText(row, textX, baseline, paint);
				baseline += 38;
			}
			return baseline + 9;
		}

		private void drawSelectedStationLabel(Canvas canvas, Station station, Line line,
				float cx, float cy) {
			String name = station.name.toUpperCase(Locale.ROOT);
			paint.setStyle(Paint.Style.FILL);
			paint.setTypeface(Typeface.create("sans-serif-condensed", Typeface.BOLD));
			paint.setTextSize(24);
			paint.setTextAlign(Paint.Align.CENTER);

			float maxWidth = 520;
			while (paint.measureText(name) > maxWidth && name.length() > 4) {
				name = name.substring(0, name.length() - 2) + "…";
			}
			paint.setStyle(Paint.Style.STROKE);
			paint.setStrokeWidth(2);
			paint.setStrokeJoin(Paint.Join.ROUND);
			paint.setColor(0xFF08070A);
			canvas.drawText(name, cx, cy + 58, paint);

			paint.setStyle(Paint.Style.FILL);
			paint.setColor(line.color);
			canvas.drawText(name, cx, cy + 58, paint);
			paint.setTextAlign(Paint.Align.LEFT);
		}

		private void drawRouteStationNames(Canvas canvas, Line line, float cx, float cy) {
			if (line == null || line.stations.isEmpty()) return;
			Station origin = getSelectedStation();
			if (origin == null) return;

			paint.setTypeface(Typeface.create("sans-serif-condensed", Typeface.BOLD));
			paint.setTextSize(14);
			paint.setStrokeJoin(Paint.Join.ROUND);

			for (int i = 0; i < line.stations.size(); i++) {
				Station station = line.stations.get(i);
				float x = cx + (float) (station.xKm - origin.xKm) * zoom;
				float y = cy - (float) (station.yKm - origin.yKm) * zoom;
				if (x < plot.left + 24 || x > plot.right - 24
						|| y < plot.top + 24 || y > plot.bottom - 24) continue;

				Station before = line.stations.get(Math.max(0, i - 1));
				Station after = line.stations.get(Math.min(line.stations.size() - 1, i + 1));
				float dx = (float) (after.xKm - before.xKm);
				float dy = (float) -(after.yKm - before.yKm);
				float length = (float) Math.hypot(dx, dy);
				if (length < 0.001f) continue;

				// Keep text horizontal, alternate sides of each station, and lift it
				// slightly perpendicular to the route so the path stays unobstructed.
				float normalY = dx / length;
				float labelY = y + (normalY >= 0 ? 1f : -1f) * 18f;
				boolean rightSide = (i % 2) == 0;
				float labelX = x + (rightSide ? 13f : -13f);
				if (labelY < plot.top + 14 || labelY > plot.bottom - 8) labelY = y;
				if (rightSide && labelX > plot.right - 12) rightSide = false;
				else if (!rightSide && labelX < plot.left + 12) rightSide = true;
				labelX = x + (rightSide ? 13f : -13f);

				String name = station.name.toUpperCase(Locale.ROOT);
				paint.setTextAlign(rightSide ? Paint.Align.LEFT : Paint.Align.RIGHT);
				float available = rightSide ? plot.right - labelX - 8 : labelX - plot.left - 8;
				if (available < 24) continue;
				while (paint.measureText(name) > available && name.length() > 4) {
					name = name.substring(0, name.length() - 2) + "…";
				}

				paint.setStyle(Paint.Style.STROKE);
				paint.setStrokeWidth(3f);
				paint.setColor(0xFF08070A);
				canvas.drawText(name, labelX, labelY, paint);
				paint.setStyle(Paint.Style.FILL);
				paint.setColor(i == line.selectedIndex ? WHITE : Kido.CREAM);
				canvas.drawText(name, labelX, labelY, paint);
			}
			paint.setTextAlign(Paint.Align.LEFT);
		}

		private void drawLineIdentity(Canvas canvas) {
			Line line = focused();
			if (line == null) return;

			String kanji = line.mapKanji;
			String route = line.name.toUpperCase(Locale.ROOT);
			String colorName = line.colorName;

			float x = plot.left + 24;
			float y = plot.top + 24;
			paint.setStyle(Paint.Style.FILL);
			paint.setTypeface(Typeface.create("sans-serif", Typeface.NORMAL));
			paint.setTextAlign(Paint.Align.LEFT);
			paint.setTextSize(104);
			paint.setColor(line.color);
			paint.setShadowLayer(24, 0, 0, (line.color & 0x00FFFFFF) | 0xCC000000);
			canvas.drawText(kanji, x, y + 104, paint);
			paint.clearShadowLayer();
			paint.setColor(WHITE);
			canvas.drawText(kanji, x, y + 104, paint);

			paint.setTypeface(mono);
			paint.setTextSize(12);
			paint.setColor(Kido.DIM);
			canvas.drawText("LINE IDENTIFICATION", x + 112, y + 34, paint);
			paint.setTextSize(27);
			paint.setColor(WHITE);
			canvas.drawText(route, x + 112, y + 70, paint);
			paint.setTextSize(14);
			paint.setColor(line.color);
			canvas.drawText(colorName, x + 112, y + 94, paint);

			paint.setStyle(Paint.Style.STROKE);
			paint.setStrokeWidth(2);
			paint.setColor(line.color);
			canvas.drawLine(x + 112, y + 111, x + 232, y + 111, paint);
			paint.setStrokeWidth(1);
			paint.setColor(Kido.LINE);
			canvas.drawLine(x + 112, y + 119, x + 196, y + 119, paint);

		}

		private void drawCompass(Canvas canvas) {
			float cx = plot.right - 60;
			float cy = plot.top + 72;
			float radius = 25;

			paint.setStyle(Paint.Style.STROKE);
			paint.setStrokeWidth(2);
			paint.setColor(Kido.LINE);
			canvas.drawCircle(cx, cy, radius, paint);
			canvas.drawLine(cx, cy - radius - 7, cx, cy + radius + 7, paint);
			canvas.drawLine(cx - radius - 7, cy, cx + radius + 7, cy, paint);

			android.graphics.Path needle = new android.graphics.Path();
			needle.moveTo(cx, cy - radius + 5);
			needle.lineTo(cx - 8, cy + 5);
			needle.lineTo(cx, cy);
			needle.lineTo(cx + 8, cy + 5);
			needle.close();
			paint.setStyle(Paint.Style.FILL);
			paint.setColor(Kido.AMBER);
			canvas.drawPath(needle, paint);
			paint.setColor(WHITE);
			canvas.drawCircle(cx, cy, 3, paint);
			paint.setTypeface(mono);
			paint.setTextSize(15);
			paint.setTextAlign(Paint.Align.CENTER);
			paint.setColor(Kido.AMBER);
			canvas.drawText("N", cx, cy - radius - 13, paint);
			paint.setTextAlign(Paint.Align.LEFT);
		}

		private void drawScale(Canvas canvas) {
			float length = zoom;
			float x = plot.right - length - 36;
			float y = plot.bottom - 34;
			float left = x - 18;
			float right = x + length + 18;
			float top = y - 48;
			float bottom = y + 17;

			// Minimal MAGI-style corner marks, with no backing panel.
			paint.setStyle(Paint.Style.STROKE);
			paint.setStrokeWidth(1.2f);
			paint.setColor(Kido.LINE);
			canvas.drawLine(left, top, left + 18, top, paint);
			canvas.drawLine(left, top, left, top + 12, paint);
			canvas.drawLine(right - 18, bottom, right, bottom, paint);
			canvas.drawLine(right, bottom - 12, right, bottom, paint);

			// One kilometre is exactly one zoom-unit span on the map.
			paint.setStyle(Paint.Style.STROKE);
			paint.setStrokeCap(Paint.Cap.SQUARE);
			paint.setStrokeWidth(5);
			paint.setColor(Kido.LINE);
			canvas.drawLine(x, y, x + length, y, paint);
			paint.setStrokeWidth(2.5f);
			paint.setColor(Kido.AMBER);
			canvas.drawLine(x, y, x + length, y, paint);
			paint.setStrokeWidth(2);
			canvas.drawLine(x, y - 8, x, y + 8, paint);
			canvas.drawLine(x + length, y - 8, x + length, y + 8, paint);
			paint.setColor(Kido.ORANGE);
			canvas.drawLine(x + length / 2f, y - 4, x + length / 2f, y + 4, paint);

			paint.setStyle(Paint.Style.FILL);
			paint.setTypeface(mono);
			paint.setTextAlign(Paint.Align.CENTER);
			paint.setTextSize(17);
			paint.setColor(Kido.AMBER);
			canvas.drawText("1.00 KM", x + length / 2f, y - 17, paint);
			paint.setTextAlign(Paint.Align.LEFT);
			paint.setTextSize(11);
			paint.setColor(Kido.DIM);
			canvas.drawText("RANGE / METRIC", left + 5, y + 31, paint);

			drawZoomIndicator(canvas, plot.left + 24, y - 42);
		}

		private void drawZoomIndicator(Canvas canvas, float x, float top) {
			float width = 224;
			float barY = top + 37;
			float normalized = (zoom - 48f) / (260f - 48f);
			float fill = width * Math.max(0f, Math.min(1f, normalized));

			// Open-corner instrument frame, matching the scale's MAGI treatment.
			paint.setStyle(Paint.Style.STROKE);
			paint.setStrokeWidth(1.2f);
			paint.setColor(Kido.LINE);
			canvas.drawLine(x, top, x + 14, top, paint);
			canvas.drawLine(x, top, x, top + 10, paint);
			canvas.drawLine(x + width + 82, top + 46, x + width + 96, top + 46, paint);
			canvas.drawLine(x + width + 96, top + 36, x + width + 96, top + 46, paint);

			paint.setStyle(Paint.Style.FILL);
			paint.setTypeface(mono);
			paint.setTextAlign(Paint.Align.LEFT);
			paint.setTextSize(12);
			paint.setColor(Kido.DIM);
			canvas.drawText("ZOOM LEVEL", x + 2, top + 13, paint);

			paint.setTextSize(18);
			paint.setColor(Kido.AMBER);
			canvas.drawText(String.format(Locale.ROOT, "%.0f PX/KM", zoom), x + 104, top + 15, paint);

			paint.setStyle(Paint.Style.STROKE);
			paint.setStrokeWidth(3);
			paint.setColor(Kido.LINE);
			canvas.drawLine(x + 2, barY, x + width, barY, paint);
			paint.setStrokeWidth(3.5f);
			paint.setColor(Kido.AMBER);
			canvas.drawLine(x + 2, barY, x + 2 + fill, barY, paint);

			paint.setStrokeWidth(1);
			paint.setColor(Kido.DIM);
			for (int i = 0; i <= 8; i++) {
				float tickX = x + 2 + width * i / 8f;
				float tickHeight = i % 2 == 0 ? 7 : 4;
				canvas.drawLine(tickX, barY - tickHeight, tickX, barY + tickHeight, paint);
			}

			paint.setStyle(Paint.Style.FILL);
			paint.setColor(Kido.ORANGE);
			canvas.drawCircle(x + 2 + fill, barY, 4, paint);
			paint.setColor(Kido.DIM);
			paint.setTextSize(9);
			canvas.drawText("MIN", x + 2, top + 51, paint);
			paint.setTextAlign(Paint.Align.RIGHT);
			canvas.drawText("MAX", x + width, top + 51, paint);
			paint.setTextAlign(Paint.Align.LEFT);
		}
	}
}