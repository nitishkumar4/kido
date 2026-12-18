package dev.glidian.kido;

import android.util.Log;

import java.io.BufferedInputStream;
import java.io.IOException;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Map;

/** Reads ICY title metadata on a separate lightweight connection; audio stays on MediaExtractor. */
final class IcyMetadataReader implements Runnable {
	interface Listener {
		void onTitle(String title);
	}

	private static final String TAG = "KidoRadio";
	private final String url;
	private final Listener listener;
	private volatile boolean stopped;
	private volatile HttpURLConnection connection;
	private Thread thread;

	IcyMetadataReader(String url, Listener listener) {
		this.url = url;
		this.listener = listener;
	}

	void start() {
		if (thread != null) return;
		thread = new Thread(this, "KidoIcyMetadata");
		thread.setDaemon(true);
		thread.start();
	}

	void stop() {
		stopped = true;
		HttpURLConnection current = connection;
		if (current != null) current.disconnect();
		Thread currentThread = thread;
		if (currentThread != null) currentThread.interrupt();
	}

	@Override public void run() {
		try {
			HttpURLConnection http = (HttpURLConnection) new URL(url).openConnection();
			connection = http;
			http.setRequestProperty("Icy-MetaData", "1");
			http.setConnectTimeout(10000);
			http.setReadTimeout(15000);
			http.setRequestProperty("User-Agent", "KidoRadio/1.0");
			http.connect();

			int interval = getIcyMetaInt(http.getHeaderFields());
			if (interval <= 0) {
				Log.d(TAG, "ICY metadata not advertised by stream");
				return;
			}

			try (BufferedInputStream input = new BufferedInputStream(http.getInputStream())) {
				byte[] audio = new byte[interval];
				while (!stopped) {
					if (!readFully(input, audio, interval)) break;
					int blocks = input.read();
					if (blocks < 0) break;
					int length = blocks * 16;
					if (length == 0) continue;

					byte[] metadata = new byte[length];
					if (!readFully(input, metadata, length)) break;
					String title = extractTitle(new String(metadata, StandardCharsets.UTF_8));
					if (!title.isEmpty() && !stopped) listener.onTitle(title);
				}
			}
		} catch (IOException e) {
			if (!stopped) Log.d(TAG, "ICY metadata reader ended: " + e.getMessage());
		} finally {
			HttpURLConnection current = connection;
			connection = null;
			if (current != null) current.disconnect();
		}
	}

	private static int getIcyMetaInt(Map<String, java.util.List<String>> headers) {
		for (Map.Entry<String, java.util.List<String>> entry : headers.entrySet()) {
			if (entry.getKey() != null && entry.getKey().equalsIgnoreCase("icy-metaint")
					&& entry.getValue() != null && !entry.getValue().isEmpty()) {
				try {
					return Integer.parseInt(entry.getValue().get(0).trim());
				} catch (NumberFormatException ignored) {
					return -1;
				}
			}
		}
		return -1;
	}

	private static boolean readFully(BufferedInputStream input, byte[] buffer, int length)
			throws IOException {
		int offset = 0;
		while (offset < length) {
			int count = input.read(buffer, offset, length - offset);
			if (count < 0) return false;
			offset += count;
		}
		return true;
	}

	private static String extractTitle(String metadata) {
		int start = metadata.indexOf("StreamTitle=");
		if (start < 0) return "";
		start += "StreamTitle=".length();
		while (start < metadata.length() && Character.isWhitespace(metadata.charAt(start))) start++;
		if (start >= metadata.length()) return "";
		char quote = metadata.charAt(start);
		if (quote == '\'' || quote == '"') {
			int end = metadata.indexOf(quote, start + 1);
			if (end < 0) return "";
			return metadata.substring(start + 1, end).trim();
		}
		int end = metadata.indexOf(';', start);
		return metadata.substring(start, end < 0 ? metadata.length() : end).trim();
	}
}
