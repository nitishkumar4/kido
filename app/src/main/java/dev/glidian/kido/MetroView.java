package dev.glidian.kido;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.graphics.Typeface;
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
	static final class Station {
		final int number;
		final String name, type, interchangeId;
		final double latitude, longitude, xKm, yKm;

		Station(JSONObject json) {
			number = json.optInt("station_number");
			name = json.optString("name");
			type = json.optString("type");
			interchangeId = json.optString("interchange_id", "");
			latitude = json.optDouble("latitude");
			longitude = json.optDouble("longitude");
			xKm = json.optDouble("x_km");
			yKm = json.optDouble("y_km");
		}
	}

	private static final class Line {
		final String id, name, direction, hudKanji, mapKanji, colorName;
		final int color;
		final List<Station> stations = new ArrayList<>();
		int selectedIndex;

		Line(String id, String name, String direction, String hudKanji,
				String mapKanji, String colorName, int color) {
			this.id = id;
			this.name = name;
			this.direction = direction;
			this.hudKanji = hudKanji;
			this.mapKanji = mapKanji;
			this.colorName = colorName;
			this.color = color;
		}

		Station selected() {
			return stations.isEmpty() ? null
					: stations.get(Math.max(0, Math.min(selectedIndex, stations.size() - 1)));
		}
	}

	private static final class MapLabel {
		final String label;
		final double latitude, longitude;

		MapLabel(String label, double latitude, double longitude) {
			this.label = label;
			this.latitude = latitude;
			this.longitude = longitude;
		}
	}

	private static final List<MapLabel> MAP_LABELS = java.util.Arrays.asList(
			new MapLabel("PUNE AIRPORT", 18.5822, 73.9197),
			new MapLabel("PUNE JUNCTION", 18.5289, 73.8744),
			new MapLabel("SWARGATE", 18.5018, 73.8636),
			new MapLabel("HINJEWADI IT PARK", 18.5913, 73.7389),
			new MapLabel("KHARADI IT PARK", 18.5515, 73.9348),
			new MapLabel("MAGARPATTA CITY", 18.5158, 73.9272),
			new MapLabel("VIMAN NAGAR", 18.5679, 73.9143),
			new MapLabel("PHOENIX MARKETCITY", 18.5623, 73.9167),
			new MapLabel("AMANORA MALL", 18.5188, 73.9361),
			new MapLabel("THE PAVILLION MALL", 18.5328, 73.8297),
			new MapLabel("RUBY HALL CLINIC", 18.5336, 73.8772),
			new MapLabel("DEENANATH HOSPITAL", 18.5024, 73.8321),
			new MapLabel("SHANIWAR WADA", 18.5195, 73.8553),
			new MapLabel("AGA KHAN PALACE", 18.5525, 73.9015),
			new MapLabel("PASHAN LAKE", 18.5362, 73.7885),
			new MapLabel("KHADAKWASLA DAM", 18.4422, 73.7676),
			new MapLabel("PARVATI HILL", 18.4969, 73.8465),
			new MapLabel("KOREGAON PARK", 18.5362, 73.8940),
			new MapLabel("FC ROAD", 18.5226, 73.8415),
			new MapLabel("BALEWADI HIGH STREET", 18.5764, 73.7764),
			new MapLabel("PUNE UNIVERSITY", 18.5529, 73.8246)
	);

	private static final int PINK = 0xFFE91E8F;
	private static final int PURPLE = 0xFF9B5DE5;
	private static final int AQUA = 0xFF00B8D9;
	private static final int ORANGE = 0xFFFF8C24;
	private static final int YELLOW = 0xFFFFD400;
	private static final int WHITE = 0xFFF4F0F4;
	private static final int MUTED = 0xFF827783;
	private static final int PANEL = 0xE60A080D;

	private final List<Line> lines = new ArrayList<>();
	private final MapCanvas mapCanvas;
	private final TraceView frame;
	private final View accent;
	private final LinearLayout stationFooter;
	private final TextView latitudeTag, longitudeTag, routeEndpoints, controls, neighbor;
	private final FrameLayout detailsOverlay;
	private int focusedLine;
	private float zoom = 112f;
	private boolean detailsExpanded;

	MetroView(Context context) {
		super(context);
		setFocusable(true);
		setFocusableInTouchMode(true);
		setDescendantFocusability(FOCUS_BLOCK_DESCENDANTS);

		loadLine(context, "metro_line_3.json", 21);
		loadLine(context, "metro_line_1.json", 14);
		loadLine(context, "metro_line_2.json", 10);
		loadLine(context, "metro_line_4.json", 9);
		loadLine(context, "metro_line_4a.json", 4);

		mapCanvas = new MapCanvas(context);
		addView(mapCanvas, new FrameLayout.LayoutParams(Kido.px(1920), Kido.px(1080)));

		frame = new TraceView(context);
		place(frame, 30, 432, 1840, 608);

		accent = new View(context);
		accent.setBackground(new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
				new int[]{Kido.withAlpha(Kido.LIME, 0.55f), Kido.withAlpha(Kido.AMBER, 0.5f),
						Kido.withAlpha(Kido.RED, 0.55f)}));
		accent.setPivotX(0);
		accent.setScaleX(0f);
		place(accent, 30, 344, 1500, 8);

		LinearLayout title = new LinearLayout(context);
		title.setOrientation(LinearLayout.HORIZONTAL);
		title.setGravity(Gravity.BOTTOM);
		title.addView(label("路線", Kido.mincho, 46, Kido.AMBER, 0));
		title.addView(gap(18));
		title.addView(label("METRO NAVIGATOR", Kido.condBold, 30, Kido.INK, 0.14f));
		title.addView(gap(14));
		title.addView(label("SEC-03", Kido.mono, 22, Kido.DIM, 0));
		place(title, 120, 360, -1, 58);

		routeEndpoints = label("", Kido.mono, 22, Kido.DIM, 0.08f);
		routeEndpoints.setGravity(Gravity.CENTER);
		routeEndpoints.setSingleLine(true);
		routeEndpoints.setEllipsize(android.text.TextUtils.TruncateAt.END);
		place(routeEndpoints, 620, 382, 660, 28);

		TextView networkCount = label(networkSummary(), Kido.mono, 22, Kido.DIM, 0.08f);
		networkCount.setGravity(Gravity.END);
		place(networkCount, 1300, 382, 508, 28);

		place(new RulerView(context, 440), 36, 446, 64, 540);

		stationFooter = new LinearLayout(context);
		stationFooter.setOrientation(LinearLayout.HORIZONTAL);
		stationFooter.setGravity(Gravity.CENTER_VERTICAL);
		latitudeTag = createCoordinateTag(context);
		longitudeTag = createCoordinateTag(context);
		stationFooter.addView(latitudeTag);
		View coordinateGap = gap(8);
		stationFooter.addView(coordinateGap);
		stationFooter.addView(longitudeTag);
		place(stationFooter, 122, 966, 350, 34);

		controls = label("LEFT/RIGHT // STATION   UP/DOWN // LINE   CH +/- // ZOOM   OK // DETAILS",
				Kido.mono, 18, Kido.DIM, 0.02f);
		controls.setSingleLine(true);
		controls.setEllipsize(android.text.TextUtils.TruncateAt.END);
		place(controls, 500, 966, 1000, 34);
		controls.setGravity(Gravity.CENTER);

		neighbor = label("系統  SYSTEM  ▶", Kido.condBold, 26, Kido.DIM, 0.14f);
		neighbor.setGravity(Gravity.END);
		place(neighbor, 122, 966, 1676, 34);

		detailsOverlay = new FrameLayout(context);
		detailsOverlay.setPivotX(Kido.px(960));
		detailsOverlay.setPivotY(Kido.px(650));
		detailsOverlay.setVisibility(View.GONE);
		addView(detailsOverlay, new FrameLayout.LayoutParams(Kido.px(1920), Kido.px(1080)));

		updateReadout();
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
		return line != null ? line.name.toUpperCase(Locale.ROOT) : "METRO";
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
		accent.animate().cancel();
		accent.setScaleX(0f);
		accent.animate().scaleX(1f).setDuration(560)
				.setInterpolator(new android.view.animation.PathInterpolator(0.77f, 0f, 0.18f, 1f))
				.start();
		
	}

	private void loadLine(Context context, String asset, int initialIndex) {
		Line line;
		try (InputStream input = context.getAssets().open(asset);
				BufferedReader reader = new BufferedReader(new InputStreamReader(input, "UTF-8"))) {
			StringBuilder source = new StringBuilder();
			String row;
			while ((row = reader.readLine()) != null) source.append(row);
			JSONObject root = new JSONObject(source.toString());
			JSONObject metadata = root.getJSONObject("line");
			String id = metadata.getString("id");
			String name = metadata.getString("name");
			String direction = metadata.optString("direction", "");
			String hudKanji = metadata.optString("hud_kanji", "路線");
			String mapKanji = metadata.optString("map_kanji", "");
			String colorName = metadata.optString("color_name", "");
			int color = Color.parseColor(metadata.getString("color"));
			line = new Line(id, name, direction, hudKanji, mapKanji, colorName, color);
			JSONArray array = root.getJSONArray("stations");
			for (int i = 0; i < array.length(); i++) {
				JSONObject station = array.optJSONObject(i);
				if (station != null) line.stations.add(new Station(station));
			}
		} catch (Exception ignored) {
			line = new Line(asset, "METRO DATA UNAVAILABLE", "", "路線", "", "", WHITE);
		}
		line.selectedIndex = Math.min(initialIndex, Math.max(0, line.stations.size() - 1));
		lines.add(line);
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
		mapCanvas.revealStationType();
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
		latitudeTag.setText(String.format(Locale.ROOT, "%.5f", station.latitude));
		longitudeTag.setText(String.format(Locale.ROOT, "%.5f", station.longitude));
		((GradientDrawable) latitudeTag.getBackground()).setStroke(Kido.px(1), line.color);
		((GradientDrawable) longitudeTag.getBackground()).setStroke(Kido.px(1), line.color);
		routeEndpoints.setText(line.direction.toUpperCase(Locale.ROOT).replace(" TO ", "  >  "));
		controls.setText(detailsExpanded
				? "OK // BACK  CLOSE STATION DATA"
				: "LEFT/RIGHT // STATION   UP/DOWN // LINE   CH +/- // ZOOM   OK // DETAILS");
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

			// A diffuse, theme-aware phosphor wash gives the empty map some depth
			// without adding labels, shapes, animation, or competing with the routes.
			paint.setShader(new RadialGradient(plot.centerX(), plot.centerY() + 24,
					820, new int[]{
						Kido.withAlpha(Kido.GREEN, 0.18f),
						Kido.withAlpha(Kido.GREEN, 0.07f),
						0x00000000
				}, new float[]{0f, 0.58f, 1f}, Shader.TileMode.CLAMP));
			canvas.drawRect(plot, paint);
			paint.setShader(null);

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
					paint.setColor(active ? line.color : (line.color & 0x00FFFFFF) | 0x99000000);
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
						boolean interchange = !station.interchangeId.isEmpty();
						paint.setStyle(Paint.Style.FILL);
						paint.setColor(active ? WHITE : activeLine ? line.color
								: interchange ? 0xFFD8C7E8 : 0x887D7480);
						canvas.drawCircle(x, y, active ? 11 : interchange ? 7 : activeLine ? 6 : 4, paint);
						if (active) {
							paint.setStyle(Paint.Style.STROKE);
							paint.setStrokeWidth(3);
							paint.setColor(line.color);
							canvas.drawCircle(x, y, 19, paint);
						}
					}
				}
				drawMapLabels(canvas, selected, cx, cy);

				paint.setStyle(Paint.Style.STROKE);
				paint.setStrokeWidth(2);
				paint.setColor(0x66FFFFFF);
				canvas.drawCircle(cx, cy, 30, paint);
				Line activeLine = focused();
				if (!detailsExpanded && activeLine != null) {
					drawSelectedStationLabel(canvas, selected, activeLine, cx, cy);
				}
			}

			drawLineIdentity(canvas);
			drawCompass(canvas);
			drawScale(canvas);
			if (detailsExpanded) drawStationCallouts(canvas);
			canvas.restore();
		}

		private void drawMapLabels(Canvas canvas, Station selected, float cx, float cy) {
			final double originLatitude = 18.52833;
			final double originLongitude = 73.85609;
			final double longitudeScale = 111.32 * Math.cos(Math.toRadians(originLatitude));
			final ArrayList<RectF> occupied = new ArrayList<>();

			paint.setStyle(Paint.Style.FILL);
			paint.setTypeface(Typeface.create("sans-serif-condensed", Typeface.BOLD));
			paint.setTextSize(15);
			paint.setTextAlign(Paint.Align.CENTER);
			paint.setColor(Kido.withAlpha(Kido.CREAM, 0.72f));
			paint.setShadowLayer(3, 0, 1, 0xDD000000);

			for (MapLabel label : MAP_LABELS) {
				double xKm = (label.longitude - originLongitude) * longitudeScale;
				double yKm = (label.latitude - originLatitude) * 111.32;
				float x = cx + (float) (xKm - selected.xKm) * zoom;
				float y = cy - (float) (yKm - selected.yKm) * zoom;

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

		private float typeGlow = 1f;
		private ValueAnimator typeAnimator;

		void revealStationType() {
			if (typeAnimator != null) typeAnimator.cancel();
			typeGlow = 0f;
			typeAnimator = ValueAnimator.ofFloat(0.02f, 0.08f, 0.01f, 0.42f,
					0.12f, 0.78f, 0.48f, 1f);
			typeAnimator.setDuration(920);
			typeAnimator.addUpdateListener(animation -> {
				typeGlow = (float) animation.getAnimatedValue();
				invalidate();
			});
			typeAnimator.start();
		}

		void stopStationTypeReveal() {
			if (typeAnimator != null) {
				typeAnimator.cancel();
				typeAnimator = null;
			}
			typeGlow = 1f;
			invalidate();
		}

		private void drawStationCallouts(Canvas canvas) {
			Station station = getSelectedStation();
			if (station == null) return;

			String type = station.type == null ? "" : station.type.trim().toUpperCase(Locale.ROOT);
			if (type.isEmpty()) return;

			// Bare phosphor typography: no dossier, panel, border, or connector.
			float x = 1240;
			float right = plot.right - 72;
			float centerY = plot.centerY();
			float alpha = Math.max(0.02f, Math.min(1f, typeGlow));
			int glowColor = Kido.withAlpha(Kido.GREEN, alpha);
			int textColor = Kido.withAlpha(Kido.LIME, Math.min(1f, 0.35f + alpha * 0.65f));

			paint.setStyle(Paint.Style.FILL);
			paint.setTypeface(mono);
			paint.setTextAlign(Paint.Align.RIGHT);
			paint.setTextSize(15);
			paint.setColor(glowColor);
			paint.setShadowLayer(5 + alpha * 18, 0, 0, glowColor);
			canvas.drawText("STATION TYPE", right, centerY - 24, paint);

			paint.setTypeface(Typeface.create("sans-serif-condensed", Typeface.BOLD));
			paint.setTextSize(30);
			paint.setColor(textColor);
			paint.setShadowLayer(8 + alpha * 24, 0, 0, glowColor);

			float available = right - x;
			ArrayList<String> wrapped = new ArrayList<>();
			String remaining = type;
			while (!remaining.isEmpty() && wrapped.size() < 4) {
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
			float baseline = centerY + 20;
			for (String row : wrapped) {
				canvas.drawText(row, right, baseline, paint);
				baseline += 38;
			}
			paint.clearShadowLayer();
			paint.setTextAlign(Paint.Align.LEFT);
		}

		private void drawSelectedStationLabel(Canvas canvas, Station station, Line line,
				float cx, float cy) {
			String name = station.name.toUpperCase(Locale.ROOT);
			Typeface displayFace = Typeface.create("sans-serif-condensed", Typeface.BOLD);
			paint.setTypeface(displayFace);
			paint.setTextSize(25);
			float textWidth = paint.measureText(name);
			float width = Math.min(620, Math.max(300, textWidth + 76));
			float left = cx - width / 2f;
			float top = cy + 48;
			float right = left + width;
			float bottom = top + 76;
			int accentColor = line.color;
			int phosphor = Kido.LIME;

			// MAGI target-acquisition readout: dark glass, open corners, route-coloured phosphor.
			paint.setStyle(Paint.Style.FILL);
			paint.setColor(0xE9090D0B);
			canvas.drawRect(left, top, right, bottom, paint);

			paint.setStyle(Paint.Style.STROKE);
			paint.setStrokeWidth(1);
			paint.setColor(Kido.withAlpha(accentColor, 0.62f));
			canvas.drawRect(left + 5, top + 5, right - 5, bottom - 5, paint);

			// Four separated corner brackets give the plate a targeting-reticle silhouette.
			paint.setStrokeWidth(3);
			paint.setColor(accentColor);
			canvas.drawLine(left, top + 17, left, top, paint);
			canvas.drawLine(left, top, left + 26, top, paint);
			canvas.drawLine(right - 26, top, right, top, paint);
			canvas.drawLine(right, top, right, top + 17, paint);
			canvas.drawLine(left, bottom - 17, left, bottom, paint);
			canvas.drawLine(left, bottom, left + 26, bottom, paint);
			canvas.drawLine(right - 26, bottom, right, bottom, paint);
			canvas.drawLine(right, bottom - 17, right, bottom, paint);

			// Header telemetry.
			paint.setStyle(Paint.Style.FILL);
			paint.setTypeface(mono);
			paint.setTextAlign(Paint.Align.LEFT);
			paint.setTextSize(10);
			paint.setColor(phosphor);
			paint.setShadowLayer(6, 0, 0, Kido.withAlpha(phosphor, 0.85f));
			canvas.drawText("MAGI  //  TARGET ACQUIRED", left + 18, top + 20, paint);
			paint.clearShadowLayer();
			paint.setTextAlign(Paint.Align.RIGHT);
			paint.setTextSize(11);
			paint.setColor(accentColor);
			canvas.drawText(String.format(Locale.ROOT, "STN-%03d", station.number),
					right - 18, top + 20, paint);

			// Fine telemetry rule with a bright target-lock segment.
			paint.setStyle(Paint.Style.STROKE);
			paint.setStrokeWidth(1);
			paint.setColor(Kido.withAlpha(phosphor, 0.34f));
			canvas.drawLine(left + 18, top + 28, right - 18, top + 28, paint);
			paint.setStrokeWidth(2);
			paint.setColor(accentColor);
			canvas.drawLine(left + 18, top + 28, left + Math.min(width - 36, 92), top + 28, paint);

			// Station name is the primary signal, glowing in the active line's own colour.
			paint.setStyle(Paint.Style.FILL);
			paint.setTypeface(displayFace);
			paint.setTextSize(25);
			paint.setTextAlign(Paint.Align.CENTER);
			String displayName = name;
			while (paint.measureText(displayName) > width - 38 && displayName.length() > 4) {
				displayName = displayName.substring(0, displayName.length() - 2) + "…";
			}
			paint.setColor(accentColor);
			paint.setShadowLayer(10, 0, 0, Kido.withAlpha(accentColor, 0.95f));
			canvas.drawText(displayName, cx, top + 58, paint);
			paint.clearShadowLayer();

			// Small phosphor ticks make the readout feel like a live instrument.
			paint.setTextAlign(Paint.Align.LEFT);
			paint.setStrokeWidth(2);
			paint.setColor(phosphor);
			canvas.drawLine(left + 18, bottom - 12, left + 42, bottom - 12, paint);
			canvas.drawLine(left + 48, bottom - 12, left + 56, bottom - 12, paint);
			paint.setTextSize(8);
			paint.setTypeface(mono);
			paint.setColor(Kido.withAlpha(phosphor, 0.82f));
			canvas.drawText("LOCK", right - 48, bottom - 10, paint);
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
