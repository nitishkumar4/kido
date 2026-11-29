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

/** Offline, geographically positioned Pune Metro Line 3 explorer. */
final class MetroView extends View {
	static final class Station {
		final int number;
		final String name;
		final double latitude, longitude, xKm, yKm;

		Station(JSONObject json) {
			number = json.optInt("station_number");
			name = json.optString("name");
			latitude = json.optDouble("latitude");
			longitude = json.optDouble("longitude");
			xKm = json.optDouble("x_km");
			yKm = json.optDouble("y_km");
		}
	}

	private final List<Station> stations = new ArrayList<>();
	private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
	private final RectF plot = new RectF();
	private int selectedIndex;
	private float zoom = 112f;
	private boolean detailsExpanded;
	private static final int PINK = 0xFFE91E8F;
	private static final int WHITE = 0xFFF4F0F4;
	private static final int MUTED = 0xFF827783;
	private static final int PANEL = 0xCC0A080D;

	MetroView(Context context) {
		super(context);
		setFocusable(true);
		setFocusableInTouchMode(true);
		setLayerType(View.LAYER_TYPE_SOFTWARE, null);
		loadStations(context);
		selectedIndex = Math.max(0, stations.size() - 1);
	}

	boolean movePrevious() {
		if (selectedIndex <= 0) return false;
		selectedIndex--;
		detailsExpanded = false;
		invalidate();
		return true;
	}

	boolean moveNext() {
		if (selectedIndex >= stations.size() - 1) return false;
		selectedIndex++;
		detailsExpanded = false;
		invalidate();
		return true;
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
		return stations.isEmpty() ? null : stations.get(selectedIndex);
	}

	void intro() {
		animate().cancel();
		setAlpha(0f);
		animate().alpha(1f).setDuration(420).start();
		invalidate();
	}

	private void loadStations(Context context) {
		try (InputStream input = context.getAssets().open("metro_line_3.json");
				BufferedReader reader = new BufferedReader(new InputStreamReader(input, "UTF-8"))) {
			StringBuilder source = new StringBuilder();
			String line;
			while ((line = reader.readLine()) != null) source.append(line);
			JSONArray array = new JSONObject(source.toString()).getJSONArray("stations");
			for (int i = 0; i < array.length(); i++) {
				JSONObject station = array.optJSONObject(i);
				if (station != null) stations.add(new Station(station));
			}
		} catch (Exception ignored) {
			stations.clear();
		}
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
		paint.setColor(PINK);
		canvas.drawRect(30, 344, 1530, 352, paint);
		paint.setColor(WHITE);
		paint.setTypeface(Typeface.create("sans-serif-condensed", Typeface.BOLD));
		paint.setTextSize(42);
		canvas.drawText("路線", 120, 405, paint);
		paint.setTextSize(30);
		canvas.drawText("PUNE METRO  /  LINE 03", 220, 402, paint);
		paint.setColor(MUTED);
		paint.setTypeface(Typeface.create("monospace", Typeface.NORMAL));
		paint.setTextSize(20);
		canvas.drawText("PINK LINE  //  OFFLINE NETWORK", 1370, 402, paint);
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
		for (int y = 470; y < 830; y += 70) {
			canvas.drawLine(plot.left, y, plot.right, y, paint);
		}

		if (!stations.isEmpty()) {
			Station selected = stations.get(selectedIndex);
			float cx = plot.centerX();
			float cy = plot.centerY();
			paint.setStyle(Paint.Style.STROKE);
			paint.setStrokeWidth(5);
			paint.setStrokeCap(Paint.Cap.ROUND);
			paint.setColor(PINK);
			for (int i = 0; i < stations.size() - 1; i++) {
				float x1 = cx + (float) (stations.get(i).xKm - selected.xKm) * zoom;
				float y1 = cy - (float) (stations.get(i).yKm - selected.yKm) * zoom;
				float x2 = cx + (float) (stations.get(i + 1).xKm - selected.xKm) * zoom;
				float y2 = cy - (float) (stations.get(i + 1).yKm - selected.yKm) * zoom;
				canvas.drawLine(x1, y1, x2, y2, paint);
			}

			for (int i = 0; i < stations.size(); i++) {
				Station station = stations.get(i);
				float x = cx + (float) (station.xKm - selected.xKm) * zoom;
				float y = cy - (float) (station.yKm - selected.yKm) * zoom;
				if (x < plot.left - 20 || x > plot.right + 20 || y < plot.top - 20 || y > plot.bottom + 20) continue;
				boolean active = i == selectedIndex;
				paint.setStyle(Paint.Style.FILL);
				paint.setColor(active ? WHITE : PINK);
				canvas.drawCircle(x, y, active ? 11 : 6, paint);
				if (active) {
					paint.setStyle(Paint.Style.STROKE);
					paint.setStrokeWidth(3);
					paint.setColor(PINK);
					canvas.drawCircle(x, y, 19, paint);
				}
				if (active || Math.abs(i - selectedIndex) == 1) {
					paint.setStyle(Paint.Style.FILL);
					paint.setColor(active ? WHITE : 0xFFB9AEBB);
					paint.setTypeface(Typeface.create("sans-serif", active ? Typeface.BOLD : Typeface.NORMAL));
					paint.setTextSize(active ? 19 : 15);
					String label = active ? station.name : String.format(Locale.ROOT, "%02d", station.number);
					float labelX = x + 16;
					if (labelX > plot.right - 330) labelX = x - (active ? 330 : 42);
					canvas.drawText(label, labelX, y - 13, paint);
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
		Station station = getSelectedStation();
		if (station == null) {
			paint.setColor(WHITE);
			paint.setTextSize(24);
			canvas.drawText("METRO DATA UNAVAILABLE", 120, 900, paint);
			return;
		}
		paint.setStyle(Paint.Style.FILL);
		paint.setColor(PINK);
		paint.setTextSize(18);
		paint.setTypeface(Typeface.create("monospace", Typeface.BOLD));
		canvas.drawText(String.format(Locale.ROOT, "STATION %02d / %02d", station.number, stations.size()), 120, 884, paint);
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
			paint.setTextSize(18);
			canvas.drawText("GEOGRAPHIC POSITION  //  DISTRICT COURT ORIGIN  //  NORTH +Y  EAST +X", 120, 1010, paint);
		} else {
			paint.setColor(MUTED);
			paint.setTextSize(16);
			canvas.drawText("LEFT / RIGHT  STATION     CHANNEL + / -  ZOOM     OK  DETAILS     BACK  SYSTEM", 120, 1010, paint);
		}
	}
}
