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
    private static final int PRIORITY_NORMAL = 0;

    private EVAEngine() {}

    static final class EVAOption {
        final String label;
        final String action;
        final String packageName;
        final Intent launchIntent;

        EVAOption(String label, String action, String packageName, Intent launchIntent) {
            this.label = label;
            this.action = action;
            this.packageName = packageName;
            this.launchIntent = launchIntent;
        }
    }

    static final class EVAResponse {
        final String message;
        final List<EVAOption> options;
        final int priority;
        final String context;

        EVAResponse(String message, List<EVAOption> options, int priority, String context) {
            this.message = message;
            this.options = Collections.unmodifiableList(options);
            this.priority = priority;
            this.context = context;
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
    static EVAResponse buildRecentAppsResponse(Context context) {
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
        List<EVAOption> options = new ArrayList<>(MAX_RECENT_APPS);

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
                options.add(new EVAOption(label, "launch:" + packageName, packageName, launch));
            } catch (PackageManager.NameNotFoundException ignored) {
                // The app may have been uninstalled since its last launch.
            }
        }

        String message = context.getString(options.isEmpty()
                ? R.string.eva_message_empty
                : R.string.eva_message_recent);
        return new EVAResponse(message, options, PRIORITY_NORMAL, "recent_apps");
    }
}
