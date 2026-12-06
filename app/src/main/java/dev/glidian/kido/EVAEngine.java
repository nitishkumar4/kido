package dev.glidian.kido;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * EVA's UI-independent response logic.
 *
 * The first version reuses KIDŌ's existing app launch history. It does not inspect other apps,
 * monitor launches, or introduce another persistence mechanism.
 */
final class EVAEngine {
    private static final String LAST_OPENED_PREFIX = "last_opened:";
    private static final int MAX_RECENT_APPS = 5;

    private EVAEngine() {}

    static final class Option {
        final String packageName;
        final String label;
        final Intent launchIntent;

        Option(String packageName, String label, Intent launchIntent) {
            this.packageName = packageName;
            this.label = label;
            this.launchIntent = launchIntent;
        }
    }

    static final class Response {
        final String message;
        final List<Option> options;

        Response(String message, List<Option> options) {
            this.message = message;
            this.options = Collections.unmodifiableList(options);
        }
    }

    private static final class Recent {
        final String packageName;
        final long openedAt;

        Recent(String packageName, long openedAt) {
            this.packageName = packageName;
            this.openedAt = openedAt;
        }
    }

    /** Builds the current INPUT-panel response from KIDŌ's saved launch history. */
    static Response forInputPanel(Context context) {
        SharedPreferences prefs = context.getSharedPreferences("kido", Context.MODE_PRIVATE);
        Map<String, ?> saved = prefs.getAll();
        List<Recent> recent = new ArrayList<>();

        for (Map.Entry<String, ?> entry : saved.entrySet()) {
            String key = entry.getKey();
            Object value = entry.getValue();
            if (!key.startsWith(LAST_OPENED_PREFIX) || !(value instanceof Number)) continue;

            String packageName = key.substring(LAST_OPENED_PREFIX.length());
            long openedAt = ((Number) value).longValue();
            if (!packageName.isEmpty() && openedAt > 0L) recent.add(new Recent(packageName, openedAt));
        }

        Collections.sort(recent, (a, b) -> Long.compare(b.openedAt, a.openedAt));

        Set<String> hidden = new HashSet<>(Arrays.asList(Kido.HIDDEN));
        hidden.addAll(prefs.getStringSet("hidden_apps", Collections.emptySet()));

        PackageManager pm = context.getPackageManager();
        List<Option> options = new ArrayList<>(MAX_RECENT_APPS);

        for (Recent item : recent) {
            if (options.size() >= MAX_RECENT_APPS) break;
            String packageName = item.packageName;
            if (packageName.equals(context.getPackageName()) || hidden.contains(packageName)) continue;

            Intent launch = pm.getLeanbackLaunchIntentForPackage(packageName);
            if (launch == null) continue;

            try {
                CharSequence appLabel = pm.getApplicationLabel(pm.getApplicationInfo(packageName, 0));
                String label = String.valueOf(appLabel);
                String customName = prefs.getString("app_name:" + packageName, null);
                if (customName != null && !customName.trim().isEmpty()) label = customName.trim();
                options.add(new Option(packageName, label, launch));
            } catch (PackageManager.NameNotFoundException ignored) {
                // The app may have been uninstalled since its last launch.
            }
        }

        String message = context.getString(options.isEmpty()
                ? R.string.eva_message_empty
                : R.string.eva_message_recent);
        return new Response(message, options);
    }
}
