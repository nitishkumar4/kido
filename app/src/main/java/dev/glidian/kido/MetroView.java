package dev.glidian.kido;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.view.View;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Offline, geographically positioned Pune Metro network explorer. */
final class MetroView extends View {
	static final class Station {
		final int number;
		final String name, address, info, interchangeId;
		final double latitude, longitude, xKm, yKm;

		Station(JSONObject json) {
			number = json.optInt("station_number");
			name = json.optString("name");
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
		final String id, name;
		final int color;
		final List<Station> stations = new ArrayList<>();
		int selectedIndex;

		Line(String id, String name, int color) {
			this.id = id;
			this.name = name;
			this.color = color;
		}

		Station selected() {
			return stations.isEmpty() ? null : stations.get(Math.max(0, Math.min(selectedIndex, stations.size() - 1)));
		}
	}

	private final List<Line> lines = new ArrayList<>();
	private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
	private final RectF plot = new RectF();
	private int focusedLine;
	private float zoom = 112f;
	private boolean detailsExpanded;
	private static final int PINK = 0xFFE91E8F;
	private static final int PURPLE = 0xFF9B5DE5;
	private static final int AQUA = 0xFF00B8D9;
	private static final int ORANGE = 0xFFFF8C24;
	private static final int GREEN = 0xFF78C850;
	private static final int WHITE = 0xFFF4F0F4;
	private static final int MUTED = 0xFF827783;
	private static final int PANEL = 0xCC0A080D;

	MetroView(Context context) {
		super(context);
		setFocusable(true);
		setFocusableInTouchMode(true);
		setLayerType(View.LAYER_TYPE_SOFTWARE, null);
		loadLine(context, "metro_line_3.json", "line_3", "Pink Line", PINK, 21);
		loadLine(context, "metro_line_1.json", "line_1", "Purple Line", PURPLE, 14);
		loadLine(context, "metro_line_2.json", "line_2", "Aqua Line", AQUA, 10);
		loadLine(context, "metro_line_4.json", "line_4", "Orange Line", ORANGE, 9);
		loadLine(context, "metro_line_4a.json", "line_4a", "Line 4A", GREEN, 4);
	}

	boolean movePrevious() {
		Line line = focused();
		if (line == null || line.selectedIndex <= 0) return false;
		line.selectedIndex--;
		detailsExpanded = false;
		invalidate();
		return true;
	}

	boolean moveNext() {
		Line line = focused();
		if (line == null || line.selectedIndex >= line.stations.size() - 1) return false;
		line.selectedIndex++;
		detailsExpanded = false;
		invalidate();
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
		invalidate();
	}

	void zoomIn() {
		zoom = Math.min(260f, zoom * 1.22f);
		invalidate();
	}

	void zoomOut() {
		zoom = Math.max(48f, zoom / 1.22f);
		invalidate();
	}

	void toggleDetails() {
		detailsExpanded = !detailsExpanded;
		invalidate();
	}

	Station getSelectedStation() {
		Line line = focused();
		return line != null ? line.selected() : null;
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
		animate().cancel();
		setAlpha(0f);
		animate().alpha(1f).setDuration(420).start();
		invalidate();
	}

	private void loadLine(Context context, String asset, String id, String name, int color, int initialIndex) {
		Line line = new Line(id, name, color);
		try (InputStream input = context.getAssets().open(asset);
				BufferedReader reader = new BufferedReader(new InputStreamReader(input, "UTF-8"))) {
			StringBuilder source = new StringBuilder();
			String row;
			while ((row = reader.readLine()) != null) source.append(row);
			JSONArray array = new JSONObject(source.toString()).getJSONArray("stations");
			for (int i = 0; i < array.length(); i++) {
				JSONObject station = array.optJSONObject(i);
				if (station != null) line.stations.add(new Station(station));
			}
		} catch (Exception ignored) {
			line.stations.clear();
		}
		line.selectedIndex = Math.min(initialIndex, Math.max(0, line.stations.size() - 1));
		lines.add(line);
	}

	@Override
	protected void onDraw(Canvas canvas) {
		super.onDraw(canvas);
		float sx = getWidth() / 1920f;
		float sy = getHeight() / 1080f;
		canvas.save();
		canvas.scale(sx, sy);
		drawHeader(canvas);
		drawGraph(canvas);
		drawFooter(canvas);
		canvas.restore();
	}

	private void drawHeader(Canvas canvas) {
		paint.setStyle(Paint.Style.FILL);
		paint.setColor(0xFF040308);
		canvas.drawRect(0, 0, 1920, 1080, paint);
		paint.setColor(getLineColor());
		canvas.drawRect(30, 344, 1530, 352, paint);
		paint.setColor(WHITE);
		paint.setTypeface(Typeface.create("sans-serif-condensed", Typeface.BOLD));
		paint.setTextSize(42);
		canvas.drawText("路線", 120, 405, paint);
		paint.setTextSize(30);
		canvas.drawText("PUNE METRO  /  NETWORK EXPLORER", 220, 402, paint);
		paint.setTypeface(Typeface.create("monospace", Typeface.BOLD));
		paint.setTextSize(19);
		paint.setColor(PINK);
		canvas.drawText("PINK", 1250, 402, paint);
		paint.setColor(PURPLE);
		canvas.drawText("PURPLE", 1355, 402, paint);
		paint.setColor(AQUA);
		canvas.drawText("AQUA", 1495, 402, paint);
		paint.setColor(ORANGE);
		canvas.drawText("ORANGE", 1600, 402, paint);
		paint.setColor(GREEN);
		canvas.drawText("4A", 1750, 402, paint);
		paint.setColor(getLineColor());
		int[] markers = {1234, 1339, 1479, 1584, 1734};
		canvas.drawCircle(markers[Math.min(focusedLine, markers.length - 1)], 395, 4, paint);
	}

	private void drawGraph(Canvas canvas) {
		plot.set(70, 448, 1850, 830);
		paint.setStyle(Paint.Style.FILL);
		paint.setColor(PANEL);
		canvas.drawRoundRect(plot, 12, 12, paint);
		paint.setStyle(Paint.Style.STROKE);
		paint.setStrokeWidth(2);
		paint.setColor(0x553D3440);
		canvas.drawRoundRect(plot, 12, 12, paint);
		canvas.save();
		canvas.clipRect(plot);
		for (int x = 130; x < 1850; x += 100) {
			paint.setColor(0x182F2632);
			paint.setStrokeWidth(1);
			canvas.drawLine(x, plot.top, x, plot.bottom, paint);
		}
		for (int y = 470; y < 830; y += 70) canvas.drawLine(plot.left, y, plot.right, y, paint);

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
					boolean neighbor = activeLine && Math.abs(i - line.selectedIndex) == 1;
					boolean interchange = !station.interchangeId.isEmpty();
					paint.setStyle(Paint.Style.FILL);
					paint.setColor(active ? WHITE : activeLine ? line.color : interchange ? 0xFFD8C7E8 : 0x887D7480);
					canvas.drawCircle(x, y, active ? 11 : interchange ? 7 : activeLine ? 6 : 4, paint);
					if (active) {
						paint.setStyle(Paint.Style.STROKE);
						paint.setStrokeWidth(3);
						paint.setColor(line.color);
						canvas.drawCircle(x, y, 19, paint);
					}
					if (active || neighbor || (!activeLine && interchange)) {
						paint.setStyle(Paint.Style.FILL);
						paint.setColor(active ? WHITE : activeLine ? 0xFFB9AEBB : 0xFFB9AEBB);
						paint.setTypeface(Typeface.create("sans-serif", active ? Typeface.BOLD : Typeface.NORMAL));
						paint.setTextSize(active ? 19 : 15);
						String label = active ? station.name : String.format(Locale.ROOT, "%02d", station.number);
						float labelX = x + 16;
						if (labelX > plot.right - 330) labelX = x - (active ? 330 : 42);
						canvas.drawText(label, labelX, y - 13, paint);
					}
				}
			}
			paint.setStyle(Paint.Style.STROKE);
			paint.setStrokeWidth(2);
			paint.setColor(0x66FFFFFF);
			canvas.drawCircle(cx, cy, 30, paint);
		}
		canvas.restore();
	}

	private void drawFooter(Canvas canvas) {
		Line line = focused();
		Station station = getSelectedStation();
		if (station == null || line == null) {
			paint.setColor(WHITE);
			paint.setTextSize(24);
			canvas.drawText("METRO DATA UNAVAILABLE", 120, 900, paint);
			return;
		}
		paint.setStyle(Paint.Style.FILL);
		paint.setColor(line.color);
		paint.setTextSize(18);
		paint.setTypeface(Typeface.create("monospace", Typeface.BOLD));
		canvas.drawText(String.format(Locale.ROOT, "%s  //  STATION %02d / %02d",
				line.name.toUpperCase(Locale.ROOT), station.number, line.stations.size()), 120, 884, paint);
		paint.setColor(WHITE);
		paint.setTypeface(Typeface.create("sans-serif-condensed", Typeface.BOLD));
		paint.setTextSize(34);
		canvas.drawText(station.name, 120, 932, paint);
		paint.setColor(MUTED);
		paint.setTypeface(Typeface.create("monospace", Typeface.NORMAL));
		paint.setTextSize(18);
		canvas.drawText(String.format(Locale.ROOT, "LAT %.5f   LON %.5f   X %+.2f KM   Y %+.2f KM",
				station.latitude, station.longitude, station.xKm, station.yKm), 120, 970, paint);
		if (detailsExpanded) {
			paint.setColor(WHITE);
			paint.setTypeface(Typeface.create("sans-serif", Typeface.NORMAL));
			paint.setTextSize(16);
			drawWrapped(canvas, station.address, 120, 997, 1660, 19, 1);
			paint.setColor(0xFFBDB3C2);
			drawWrapped(canvas, station.info, 120, 1020, 1660, 19, 2);
		} else {
			paint.setColor(MUTED);
			paint.setTextSize(16);
			canvas.drawText("LEFT / RIGHT  STATION     UP / DOWN  LINE FOCUS     CH + / -  ZOOM     OK  DETAILS     BACK  SYSTEM", 120, 1010, paint);
		}
	}

	private void drawWrapped(Canvas canvas, String text, float x, float y, float maxWidth, float lineHeight, int maxLines) {
		if (text == null || text.isEmpty()) return;
		StringBuilder line = new StringBuilder();
		int drawn = 0;
		for (String word : text.split("\\s+")) {
			String candidate = line.length() == 0 ? word : line + " " + word;
			if (paint.measureText(candidate) > maxWidth && line.length() > 0) {
				canvas.drawText(line.toString(), x, y + drawn * lineHeight, paint);
				drawn++;
				if (drawn >= maxLines) return;
				line.setLength(0);
				line.append(word);
			} else {
				if (line.length() > 0) line.append(' ');
				line.append(word);
			}
		}
		if (line.length() > 0 && drawn < maxLines) canvas.drawText(line.toString(), x, y + drawn * lineHeight, paint);
	}
}
