package dev.glidian.kido;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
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
		final String name, type, address, info, interchangeId;
		final double latitude, longitude, xKm, yKm;

		Station(JSONObject json) {
			number = json.optInt("station_number");
			name = json.optString("name");
			type = json.optString("type");
			address = json.optString("address");
			info = json.optString("info");
			interchangeId = json.optString("interchange_id", "");
			latitude = json.optDouble("latitude");
			longitude = json.optDouble("longitude");
			xKm = json.optDouble("x_km");
			yKm = json.optDouble("y_km");
		}
	}

	private static final class Line {
		final String id, name, direction;
		final int color;
		final List<Station> stations = new ArrayList<>();
		int selectedIndex;

		Line(String id, String name, String direction, int color) {
			this.id = id;
			this.name = name;
			this.direction = direction;
			this.color = color;
		}

		Station selected() {
			return stations.isEmpty() ? null
					: stations.get(Math.max(0, Math.min(selectedIndex, stations.size() - 1)));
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

		loadLine(context, "metro_line_3.json", "line_3", "Pink Line", PINK, 21);
		loadLine(context, "metro_line_1.json", "line_1", "Purple Line", PURPLE, 14);
		loadLine(context, "metro_line_2.json", "line_2", "Aqua Line", AQUA, 10);
		loadLine(context, "metro_line_4.json", "line_4", "Orange Line 4", ORANGE, 9);
		loadLine(context, "metro_line_4a.json", "line_4a", "Yellow Line 4A", YELLOW, 4);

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
		if (line == null) return "路線";
		switch (line.id) {
			case "line_3": return "桃色線";
			case "line_1": return "紫色線";
			case "line_2": return "水色線";
			case "line_4a": return "黄色線";
			default: return "橙色線";
		}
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

	private void loadLine(Context context, String asset, String id, String name, int color, int initialIndex) {
		Line line;
		try (InputStream input = context.getAssets().open(asset);
				BufferedReader reader = new BufferedReader(new InputStreamReader(input, "UTF-8"))) {
			StringBuilder source = new StringBuilder();
			String row;
			while ((row = reader.readLine()) != null) source.append(row);
			JSONObject root = new JSONObject(source.toString());
			JSONObject metadata = root.optJSONObject("line");
			String direction = metadata != null ? metadata.optString("direction", "") : "";
			line = new Line(id, name, direction, color);
			JSONArray array = root.getJSONArray("stations");
			for (int i = 0; i < array.length(); i++) {
				JSONObject station = array.optJSONObject(i);
				if (station != null) line.stations.add(new Station(station));
			}
		} catch (Exception ignored) {
			line = new Line(id, name, "", color);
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

	private View createInfoPanel(Context context, String eyebrow, String heading,
			String content, int color) {
		FrameLayout frame = new FrameLayout(context);
		GradientDrawable background = new GradientDrawable();
		background.setColor(0xF5080B12);
		background.setCornerRadius(Kido.px(3));
		background.setStroke(Kido.px(1), 0xAA59616F);
		frame.setBackground(background);

		LinearLayout panel = new LinearLayout(context);
		panel.setOrientation(LinearLayout.VERTICAL);
		panel.setPadding(Kido.px(25), Kido.px(23), Kido.px(25), Kido.px(22));
		TextView tag = label(eyebrow, Kido.mono, 17, color, 0.12f);
		panel.addView(tag, new LinearLayout.LayoutParams(-1, Kido.px(26)));
		TextView title = label(heading, Kido.condBold, 23, WHITE, 0.09f);
		LinearLayout.LayoutParams titleParams = new LinearLayout.LayoutParams(-1, Kido.px(34));
		titleParams.topMargin = Kido.px(12);
		panel.addView(title, titleParams);

		View rule = new View(context);
		rule.setBackgroundColor((color & 0x00FFFFFF) | 0x99000000);
		LinearLayout.LayoutParams ruleParams = new LinearLayout.LayoutParams(-1, Kido.px(2));
		ruleParams.topMargin = Kido.px(13);
		ruleParams.bottomMargin = Kido.px(17);
		panel.addView(rule, ruleParams);

		TextView body = label(content, Kido.mono, 18, Kido.CREAM, 0.015f);
		body.setLineSpacing(Kido.px(6), 1f);
		body.setMaxLines(7);
		body.setEllipsize(android.text.TextUtils.TruncateAt.END);
		panel.addView(body, new LinearLayout.LayoutParams(-1, 0, 1f));
		frame.addView(panel, new FrameLayout.LayoutParams(-1, -1));
		frame.addView(new MagiFrameView(context, color),
				new FrameLayout.LayoutParams(-1, -1));
		return frame;
	}

	/** Angular MAGI-style frame details, drawn with lightweight vector strokes. */
	private final class MagiFrameView extends View {
		private final Paint framePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
		private final int accent;

		MagiFrameView(Context context, int accent) {
			super(context);
			this.accent = accent;
		}

		@Override
		protected void onDraw(Canvas canvas) {
			super.onDraw(canvas);
			canvas.save();
			canvas.scale(getWidth() / 536f, getHeight() / 300f);
			framePaint.setStyle(Paint.Style.STROKE);
			framePaint.setStrokeWidth(1.5f);
			framePaint.setColor((accent & 0x00FFFFFF) | 0xDD000000);
			canvas.drawLine(2, 22, 2, 2, framePaint);
			canvas.drawLine(2, 2, 22, 2, framePaint);
			canvas.drawLine(514, 2, 534, 2, framePaint);
			canvas.drawLine(534, 2, 534, 22, framePaint);
			canvas.drawLine(2, 278, 2, 298, framePaint);
			canvas.drawLine(2, 298, 22, 298, framePaint);
			canvas.drawLine(514, 298, 534, 298, framePaint);
			canvas.drawLine(534, 278, 534, 298, framePaint);
			framePaint.setStyle(Paint.Style.FILL);
			framePaint.setColor(accent);
			canvas.drawRect(28, 0, 116, 3, framePaint);
			canvas.drawRect(122, 0, 136, 3, framePaint);
			canvas.drawRect(400, 297, 508, 300, framePaint);
			framePaint.setColor(0x8899A7B8);
			canvas.drawRect(500, 12, 503, 18, framePaint);
			canvas.drawRect(508, 12, 511, 18, framePaint);
			canvas.restore();
		}
	}

	private void showDetails() {
		Station station = getSelectedStation();
		Line line = focused();
		if (station == null || line == null) return;
		detailsOverlay.removeAllViews();

		View scrim = new View(getContext());
		scrim.setBackgroundColor(0xB8000000);
		detailsOverlay.addView(scrim, panelParams(100, 438, 1720, 390));

		View typePanel = createInfoPanel(getContext(), "01  /  TYPE",
				"STATION CLASSIFICATION", station.type, line.color);
		View addressPanel = createInfoPanel(getContext(), "02  /  ADDRESS",
				"LOCATION REFERENCE", station.address, PURPLE);
		View travelPanel = createInfoPanel(getContext(), "03  /  KNOW BEFORE YOU GO",
				"TRAVEL INFORMATION", station.info, ORANGE);
		View[] panels = {typePanel, addressPanel, travelPanel};
		detailsOverlay.addView(typePanel, panelParams(112, 500, 536, 300));
		detailsOverlay.addView(addressPanel, panelParams(692, 500, 536, 300));
		detailsOverlay.addView(travelPanel, panelParams(1272, 500, 536, 300));

		detailsOverlay.setVisibility(View.VISIBLE);
		detailsOverlay.setAlpha(1f);
		detailsOverlay.setScaleX(1f);
		detailsOverlay.setScaleY(1f);
		// A single synchronized fluorescent ignition flicker for all panels.
		for (View panel : panels) {
			panel.setAlpha(0.08f);
			panel.setScaleX(0.985f);
			panel.setScaleY(0.985f);
			panel.animate().scaleX(1f).scaleY(1f).setDuration(420)
					.setInterpolator(new android.view.animation.DecelerateInterpolator(1.6f))
					.start();
		}
		ValueAnimator ignition = ValueAnimator.ofFloat(0.08f, 0.92f, 0.22f, 1f, 0.58f, 1f);
		ignition.setDuration(520);
		ignition.setInterpolator(new android.view.animation.LinearInterpolator());
		ignition.addUpdateListener(animator -> {
			float alpha = (float) animator.getAnimatedValue();
			for (View panel : panels) panel.setAlpha(alpha);
		});
		ignition.start();
	}

	private void hideDetails() {
		detailsOverlay.animate().cancel();
		detailsOverlay.animate().alpha(0f).scaleX(0.99f).scaleY(0.99f).setDuration(180)
				.withEndAction(() -> detailsOverlay.setVisibility(View.GONE)).start();
	}

	private void hideDetailsImmediately() {
		detailsOverlay.animate().cancel();
		detailsOverlay.setAlpha(0f);
		detailsOverlay.setScaleX(1f);
		detailsOverlay.setScaleY(1f);
		detailsOverlay.setVisibility(View.GONE);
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
				paint.setStyle(Paint.Style.STROKE);
				paint.setStrokeWidth(2);
				paint.setColor(0x66FFFFFF);
				canvas.drawCircle(cx, cy, 30, paint);
				Line activeLine = focused();
				if (activeLine != null) drawSelectedStationLabel(canvas, selected, activeLine, cx, cy);
			}

			drawLineIdentity(canvas);
			drawCompass(canvas);
			drawScale(canvas);
			canvas.restore();
		}

		private void drawSelectedStationLabel(Canvas canvas, Station station, Line line,
				float cx, float cy) {
			String name = station.name.toUpperCase(Locale.ROOT);
			paint.setTypeface(Typeface.create("sans-serif-condensed", Typeface.BOLD));
			paint.setTextSize(23);
			float textWidth = paint.measureText(name);
			float width = Math.min(560, textWidth + 56);
			float left = cx - width / 2f;
			float top = cy + 48;
			float right = left + width;
			float bottom = top + 48;

			// Opaque instrument plate keeps the station name clear of route strokes.
			paint.setStyle(Paint.Style.FILL);
			paint.setColor(0xF20A080D);
			canvas.drawRect(left, top, right, bottom, paint);

			paint.setStyle(Paint.Style.STROKE);
			paint.setStrokeWidth(1.5f);
			paint.setColor(line.color);
			canvas.drawRect(left, top, right, bottom, paint);

			paint.setStyle(Paint.Style.FILL);
			paint.setColor(line.color);
			canvas.drawRect(left, top, left + 42, top + 3, paint);
			canvas.drawRect(right - 42, bottom - 3, right, bottom, paint);

			paint.setTypeface(Typeface.create("sans-serif-condensed", Typeface.BOLD));
			paint.setTextSize(23);
			paint.setTextAlign(Paint.Align.CENTER);
			paint.setColor(WHITE);
			String displayName = name;
			while (paint.measureText(displayName) > width - 28 && displayName.length() > 4) {
				displayName = displayName.substring(0, displayName.length() - 2) + "…";
			}
			canvas.drawText(displayName, cx, top + 31, paint);
			paint.setTextAlign(Paint.Align.LEFT);
		}

		private void drawLineIdentity(Canvas canvas) {
			Line line = focused();
			if (line == null) return;

			String kanji;
			String route;
			String colorName;
			switch (line.id) {
				case "line_3":
					kanji = "桃";
					route = "LINE 3";
					colorName = "PINK";
					break;
				case "line_1":
					kanji = "紫";
					route = "LINE 1";
					colorName = "PURPLE";
					break;
				case "line_2":
					kanji = "青";
					route = "LINE 2";
					colorName = "AQUA";
					break;
				case "line_4a":
					kanji = "黄";
					route = "YELLOW LINE";
					colorName = "YELLOW";
					break;
				default:
					kanji = "橙";
					route = "ORANGE LINE";
					colorName = "ORANGE";
					break;
			}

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
