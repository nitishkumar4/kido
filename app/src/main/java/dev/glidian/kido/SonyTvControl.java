package dev.glidian.kido;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.LinkProperties;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.LinkAddress;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/** Minimal Sony BRAVIA REST API client for the picture-off shortcut. */
final class SonyTvControl {
    interface Callback {
        void onResult(boolean success, String value, String error);
    }

    private static final String PREFS = "kido";
    private static final String ENCRYPTED_PSK = "sony_tv_psk_enc";
    private static final String KEY_ALIAS = "kido_sony_tv_psk";
    private static final ExecutorService EXECUTOR = Executors.newSingleThreadExecutor();

    private SonyTvControl() {}

    static String getPsk(Context context) {
        String encrypted = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getString(ENCRYPTED_PSK, null);
        if (encrypted == null) return null;
        try {
            byte[] payload = Base64.decode(encrypted, Base64.NO_WRAP);
            int ivLength = payload[0] & 0xff;
            if (ivLength <= 0 || payload.length <= ivLength + 1) return null;
            byte[] iv = new byte[ivLength];
            byte[] ciphertext = new byte[payload.length - ivLength - 1];
            System.arraycopy(payload, 1, iv, 0, ivLength);
            System.arraycopy(payload, ivLength + 1, ciphertext, 0, ciphertext.length);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), new GCMParameterSpec(128, iv));
            return new String(cipher.doFinal(ciphertext), StandardCharsets.UTF_8);
        } catch (Exception e) {
            return null;
        }
    }

    static void savePsk(Context context, String psk) {
        try {
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey());
            byte[] iv = cipher.getIV();
            byte[] ciphertext = cipher.doFinal(psk.getBytes(StandardCharsets.UTF_8));
            ByteArrayOutputStream output = new ByteArrayOutputStream();
            output.write(iv.length);
            output.write(iv);
            output.write(ciphertext);
            String encrypted = Base64.encodeToString(output.toByteArray(), Base64.NO_WRAP);
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                    .putString(ENCRYPTED_PSK, encrypted).apply();
        } catch (Exception ignored) {
            // Do not persist a plaintext fallback if Android Keystore is unavailable.
        }
    }

    static void validate(Context context, String psk, Callback callback) {
        EXECUTOR.execute(() -> {
            try {
                String ip = getTvAddress(context);
                String mode = getPowerSavingMode(ip);
                setPowerSavingMode(ip, psk, mode);
                callback.onResult(true, mode, null);
            } catch (Exception e) {
                callback.onResult(false, null, safeMessage(e));
            }
        });
    }

    static void turnScreenOff(Context context, String psk, Callback callback) {
        EXECUTOR.execute(() -> {
            try {
                String ip = getTvAddress(context);
                String previousMode = getPowerSavingMode(ip);
                if ("pictureOff".equals(previousMode)) previousMode = "off";
                setPowerSavingMode(ip, psk, "pictureOff");
                callback.onResult(true, previousMode, null);
            } catch (Exception e) {
                callback.onResult(false, null, safeMessage(e));
            }
        });
    }

    static void restoreScreen(Context context, String psk, String previousMode, Callback callback) {
        EXECUTOR.execute(() -> {
            try {
                String ip = getTvAddress(context);
                String mode = previousMode == null || previousMode.isEmpty() || "pictureOff".equals(previousMode)
                        ? "off" : previousMode;
                setPowerSavingMode(ip, psk, mode);
                callback.onResult(true, mode, null);
            } catch (Exception e) {
                callback.onResult(false, null, safeMessage(e));
            }
        });
    }

    private static SecretKey getOrCreateKey() throws Exception {
        KeyStore keyStore = KeyStore.getInstance("AndroidKeyStore");
        keyStore.load(null);
        if (keyStore.containsAlias(KEY_ALIAS)) {
            return ((KeyStore.SecretKeyEntry) keyStore.getEntry(KEY_ALIAS, null)).getSecretKey();
        }
        KeyGenerator generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
        generator.init(new KeyGenParameterSpec.Builder(KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setRandomizedEncryptionRequired(true)
                .build());
        return generator.generateKey();
    }

    private static String getTvAddress(Context context) throws IOException {
        ConnectivityManager manager = (ConnectivityManager) context.getSystemService(Context.CONNECTIVITY_SERVICE);
        if (manager != null) {
            for (Network network : manager.getAllNetworks()) {
                NetworkCapabilities capabilities = manager.getNetworkCapabilities(network);
                if (capabilities == null || (!capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
                        && !capabilities.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET))) continue;
                LinkProperties properties = manager.getLinkProperties(network);
                if (properties == null) continue;
                for (LinkAddress link : properties.getLinkAddresses()) {
                    InetAddress address = link.getAddress();
                    if (address instanceof Inet4Address && !address.isLoopbackAddress()
                            && !address.isLinkLocalAddress() && address.isSiteLocalAddress()) {
                        return address.getHostAddress();
                    }
                }
            }
        }
        throw new IOException("No active local network connection");
    }

    private static String getPowerSavingMode(String ip) throws Exception {
        JSONObject response = request(ip, null, "getPowerSavingMode", new JSONArray());
        JSONArray result = response.optJSONArray("result");
        if (result == null || result.length() == 0) throw new IOException("TV returned no power mode");
        String mode = result.getJSONObject(0).optString("mode", "off");
        return mode.isEmpty() ? "off" : mode;
    }

    private static void setPowerSavingMode(String ip, String psk, String mode) throws Exception {
        JSONArray params = new JSONArray().put(new JSONObject().put("mode", mode));
        request(ip, psk, "setPowerSavingMode", params);
    }

    private static JSONObject request(String ip, String psk, String method, JSONArray params) throws Exception {
        HttpURLConnection connection = (HttpURLConnection) new URL("http://" + ip + "/sony/system").openConnection();
        connection.setRequestMethod("POST");
        connection.setConnectTimeout(2500);
        connection.setReadTimeout(2500);
        connection.setUseCaches(false);
        connection.setDoOutput(true);
        connection.setRequestProperty("Content-Type", "application/json; charset=UTF-8");
        if (psk != null) connection.setRequestProperty("X-Auth-PSK", psk);
        JSONObject body = new JSONObject()
                .put("method", method)
                .put("id", 1)
                .put("params", params)
                .put("version", "1.0");
        try {
            byte[] bytes = body.toString().getBytes(StandardCharsets.UTF_8);
            try (java.io.OutputStream output = connection.getOutputStream()) {
                output.write(bytes);
                output.flush();
            }
            int status = connection.getResponseCode();
            InputStream stream = status >= 400 ? connection.getErrorStream() : connection.getInputStream();
            StringBuilder responseText = new StringBuilder();
            if (stream != null) {
                try (BufferedReader reader = new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8))) {
                    String line;
                    while ((line = reader.readLine()) != null) responseText.append(line);
                }
            }
            if (status < 200 || status >= 300) {
                throw new IOException(status == 401 || status == 403
                        ? "Invalid PSK or IP Control authentication is disabled"
                        : "HTTP " + status);
            }
            JSONObject response = new JSONObject(responseText.toString());
            if (response.has("error")) throw new IOException(response.optJSONArray("error") != null
                    ? response.optJSONArray("error").toString() : "TV rejected the request");
            return response;
        } finally {
            connection.disconnect();
        }
    }

    private static String safeMessage(Exception error) {
        String message = error.getMessage();
        return message == null || message.isEmpty() ? "Communication error" : message;
    }
}
