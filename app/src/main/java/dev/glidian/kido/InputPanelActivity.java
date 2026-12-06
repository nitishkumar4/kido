package dev.glidian.kido;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.media.tv.TvContract;
import android.media.tv.TvInputInfo;
import android.media.tv.TvInputManager;
import android.net.Uri;
import android.os.Bundle;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.animation.PathInterpolator;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * The inputs panel the remote's Input button opens over any app, like the stock launcher's side panel:
 * every HDMI port (named after the console on it when the TV knows), AV and TV. OK switches, Back closes.
 */
public class InputPanelActivity extends Activity {
    private static WeakReference<InputPanelActivity> open = new WeakReference<>(null);

    /** The Input key again while the panel is up closes it. */
    static boolean closeIfOpen() {
        InputPanelActivity a = open.get();
        if (a == null || a.isFinishing()) return false;
        a.close();
        return true;
    }

    private static final int W = 560;
    private static final int CYBER_CYAN = 0xFF35E7FF;
    private static final int CYBER_MAGENTA = 0xFFFF3BC8;
    private final PathInterpolator fluid = new PathInterpolator(0.2f, 0f, 0f, 1f);
    private LinearLayout panel;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        Kido.scale = getResources().getDisplayMetrics().widthPixels / 1920f;
        Kido.loadFonts(this);
        // Kido.applyTheme(getSharedPreferences("kido", MODE_PRIVATE).getInt("theme", 0));
        Kido.loadTheme(this);
        open = new WeakReference<>(this);

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(0x99000000);
        root.setClipChildren(false);
        root.setClipToPadding(false);
        root.setOnClickListener(v -> close());
        panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setClipChildren(false);
        panel.setClipToPadding(false);
        GradientDrawable bg = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{0xF20A1018, 0xF205080D, 0xF209070F});
        bg.setStroke(Kido.px(2), CYBER_CYAN);
        panel.setBackground(bg);
        panel.setForeground(Backdrop.scanlines(getResources(), 0x30000000));
        panel.setPadding(0, 0, 0, 0);

        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setSmoothScrollingEnabled(true);
        scroll.setClipToPadding(false);
        scroll.setVerticalScrollBarEnabled(false);

        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setClipChildren(false);
        content.setClipToPadding(false);
        content.setPadding(Kido.px(34), Kido.px(40), Kido.px(34), Kido.px(30));

        LinearLayout status = new LinearLayout(this);
        status.setGravity(Gravity.CENTER_VERTICAL);
        TextView statusLeft = text("MAGI // INPUT TERMINAL", Kido.mono, 13, CYBER_CYAN, 0.08f);
        status.addView(statusLeft, new LinearLayout.LayoutParams(0, -2, 1f));
        TextView statusRight = text("● ONLINE", Kido.mono, 13, Kido.LIME, 0.04f);
        status.addView(statusRight);
        content.addView(status);

        View topRule = new View(this);
        topRule.setBackgroundColor(Kido.withAlpha(CYBER_CYAN, 0.65f));
        LinearLayout.LayoutParams topRuleLp = new LinearLayout.LayoutParams(-1, Kido.px(2));
        topRuleLp.topMargin = Kido.px(10);
        topRuleLp.bottomMargin = Kido.px(14);
        content.addView(topRule, topRuleLp);

        LinearLayout head = new LinearLayout(this);
        head.setGravity(Gravity.BOTTOM);
        head.addView(text(getString(R.string.eva_title), Kido.condBold, 40, Kido.INK, 0.18f));
        TextView kanji = text("知能", Kido.mincho, 34, CYBER_MAGENTA, 0.02f);
        LinearLayout.LayoutParams kanjiLp = new LinearLayout.LayoutParams(-2, -2);
        kanjiLp.leftMargin = Kido.px(12);
        head.addView(kanji, kanjiLp);
        content.addView(head);

        TextView subhead = text("TACTICAL INTERFACE  /  SOURCE CONTROL", Kido.mono, 12,
                Kido.withAlpha(Kido.CREAM, 0.68f), 0.06f);
        LinearLayout.LayoutParams subheadLp = new LinearLayout.LayoutParams(-1, -2);
        subheadLp.topMargin = Kido.px(4);
        content.addView(subhead, subheadLp);

        List<View> recentRows = new ArrayList<>();
        List<View> inputRows = new ArrayList<>();
        List<View> shortcutRows = new ArrayList<>();
        EVAEngine.EVAResponse eva = EVAEngine.buildRecentAppsResponse(this);

        View evaHead = sectionHeader(getString(R.string.eva_section), "01");
        LinearLayout.LayoutParams evaHeadLp = new LinearLayout.LayoutParams(-1, -2);
        evaHeadLp.topMargin = Kido.px(22);
        evaHead.setAlpha(0f);
        evaHead.setVisibility(View.INVISIBLE);
        content.addView(evaHead, evaHeadLp);

        TextView evaMessage = text(eva.message, Kido.mono, 18, Kido.LIME, 0.025f);
        evaMessage.setMaxLines(2);
        evaMessage.setEllipsize(android.text.TextUtils.TruncateAt.END);
        evaMessage.setPadding(0, Kido.px(8), 0, Kido.px(8));
        evaMessage.setText("");
        content.addView(evaMessage);

        for (int i = 0; i < eva.options.size(); i++) {
            View r = evaRow(eva.options.get(i), i);
            r.setAlpha(0f);
            r.setVisibility(View.INVISIBLE);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, Kido.px(62));
            lp.topMargin = Kido.px(6);
            content.addView(r, lp);
            recentRows.add(r);
        }

        View inputsHead = sectionHeader(getString(R.string.eva_inputs_section), "02");
        LinearLayout.LayoutParams inputsHeadLp = new LinearLayout.LayoutParams(-1, -2);
        inputsHeadLp.topMargin = Kido.px(22);
        inputsHead.setAlpha(0f);
        inputsHead.setVisibility(View.INVISIBLE);
        content.addView(inputsHead, inputsHeadLp);

        TextView inputsHint = text(getString(R.string.eva_inputs_message), Kido.mono, 18, Kido.LIME, 0.025f);
        inputsHint.setPadding(0, Kido.px(6), 0, Kido.px(8));
        inputsHint.setText("");
        content.addView(inputsHint);

        List<Entry> inputEntries = entries();
        if (inputEntries.isEmpty()) {
            TextView none = text(getString(R.string.panel_none), Kido.condBold, 26, Kido.DIM, 0.12f);
            content.addView(none);
        }
        for (Entry e : inputEntries) {
            View r = row(e, inputEntries.indexOf(e));
            addHiddenRow(content, inputRows, r);
        }

        View shortcutsHead = sectionHeader(getString(R.string.eva_shortcuts_section), "03");
        LinearLayout.LayoutParams shortcutsHeadLp = new LinearLayout.LayoutParams(-1, -2);
        shortcutsHeadLp.topMargin = Kido.px(22);
        shortcutsHead.setAlpha(0f);
        shortcutsHead.setVisibility(View.INVISIBLE);
        content.addView(shortcutsHead, shortcutsHeadLp);

        TextView shortcutsHint = text(getString(R.string.eva_shortcuts_message),
                Kido.mono, 18, Kido.LIME, 0.025f);
        shortcutsHint.setPadding(0, Kido.px(6), 0, Kido.px(8));
        shortcutsHint.setText("");
        content.addView(shortcutsHint);

        LinearLayout shortcutButtons = new LinearLayout(this);
        shortcutButtons.setOrientation(LinearLayout.HORIZONTAL);
        shortcutButtons.setGravity(Gravity.CENTER_VERTICAL);
        shortcutButtons.setClipChildren(false);
        shortcutButtons.setClipToPadding(false);
        View backShortcut = shortcutRow(getString(R.string.eva_shortcut_back),
                "01", this::close);
        backShortcut.setAlpha(0f);
        backShortcut.setVisibility(View.INVISIBLE);
        shortcutButtons.addView(backShortcut,
                new LinearLayout.LayoutParams(0, Kido.px(62), 1f));
        shortcutRows.add(backShortcut);

        View homeShortcut = shortcutRow(getString(R.string.eva_shortcut_home),
                "02", this::goHome);
        homeShortcut.setAlpha(0f);
        homeShortcut.setVisibility(View.INVISIBLE);
        LinearLayout.LayoutParams homeLp = new LinearLayout.LayoutParams(0, Kido.px(62), 1f);
        homeLp.leftMargin = Kido.px(8);
        shortcutButtons.addView(homeShortcut, homeLp);
        shortcutRows.add(homeShortcut);
        LinearLayout.LayoutParams shortcutButtonsLp = new LinearLayout.LayoutParams(-1, -2);
        shortcutButtonsLp.topMargin = Kido.px(6);
        content.addView(shortcutButtons, shortcutButtonsLp);

        List<View> allRows = new ArrayList<>();
        allRows.addAll(recentRows);
        allRows.addAll(inputRows);
        allRows.addAll(shortcutRows);
        for (View r : allRows) r.setId(View.generateViewId());
        for (int i = 0; i < allRows.size(); i++) {
            View r = allRows.get(i);
            r.setNextFocusLeftId(r.getId());
            r.setNextFocusRightId(r.getId());
            r.setNextFocusUpId(allRows.get(Math.max(0, i - 1)).getId());
            r.setNextFocusDownId(allRows.get(Math.min(allRows.size() - 1, i + 1)).getId());
        }

        // Reveal each section heading, message, and its actions in sequence.
        revealView(evaHead, () ->
                typeMessage(evaMessage, eva.message, () ->
                        revealRowsInOrder(recentRows, 0, () ->
                                revealView(inputsHead, () ->
                                        typeMessage(inputsHint, getString(R.string.eva_inputs_message), () ->
                                                revealRowsInOrder(inputRows, 0, () ->
                                                        revealView(shortcutsHead, () ->
                                                                typeMessage(shortcutsHint,
                                                                        getString(R.string.eva_shortcuts_message), () -> {
                                                                            revealRowsInOrder(shortcutRows, 0, () -> {
                                                                                if (!recentRows.isEmpty()) recentRows.get(0).requestFocus();
                                                                                else if (!inputRows.isEmpty()) inputRows.get(0).requestFocus();
                                                                                else if (!shortcutRows.isEmpty()) shortcutRows.get(0).requestFocus();
                                                                            });
                                                                        }))))))));

        // Keep the panel itself as the fixed viewport; only its content scrolls.
        scroll.addView(content, new ScrollView.LayoutParams(-1, -2));
        panel.addView(scroll, new LinearLayout.LayoutParams(-1, -1));

        FrameLayout.LayoutParams plp = new FrameLayout.LayoutParams(Kido.px(W), -1, Gravity.END);
        root.addView(panel, plp);
        setContentView(root);
        panel.setTranslationX(Kido.px(W));
        panel.animate().translationX(0).setDuration(260).setInterpolator(fluid).start();
    }

    @Override
    protected void onDestroy() {
        if (open.get() == this) open = new WeakReference<>(null);
        super.onDestroy();
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent e) {
        if (e.getKeyCode() == KeyEvent.KEYCODE_BACK) {
            if (e.getAction() == KeyEvent.ACTION_UP) close();
            return true;
        }
        return super.dispatchKeyEvent(e);
    }

    private boolean closing;

    private void close() {
        if (closing) return;
        closing = true;
        panel.animate().translationX(Kido.px(W)).setDuration(200).setInterpolator(fluid)
                .withEndAction(() -> {
                    finish();
                    overridePendingTransition(0, 0);
                }).start();
    }

    // ---------------------------------------------------------------- the list

    static final class Entry {
        final String kanji, label, meta, state;
        final Intent intent;

        Entry(String kanji, String label, String meta, String state, Intent intent) {
            this.kanji = kanji;
            this.label = label;
            this.meta = meta;
            this.state = state;
            this.intent = intent;
        }
    }

    private List<Entry> entries() {
        List<Entry> out = new ArrayList<>();
        TvInputManager tim = (TvInputManager) getSystemService(TV_INPUT_SERVICE);
        if (tim == null) return out;
        List<TvInputInfo> all = tim.getTvInputList();
        List<String> hdmiIds = new ArrayList<>();
        for (TvInputInfo i : all) if (i.isPassthroughInput() && i.getType() == TvInputInfo.TYPE_HDMI) hdmiIds.add(i.getId());
        List<TvInputInfo> ports = new ArrayList<>(), av = new ArrayList<>();
        for (TvInputInfo i : all) {
            if (!i.isPassthroughInput()) continue;
            if (i.getType() == TvInputInfo.TYPE_HDMI) {
                String parent = i.getParentId();
                if (parent == null || !hdmiIds.contains(parent)) ports.add(i);
            } else if (i.getType() == TvInputInfo.TYPE_COMPOSITE || i.getType() == TvInputInfo.TYPE_COMPONENT
                    || i.getType() == TvInputInfo.TYPE_SVIDEO || i.getType() == TvInputInfo.TYPE_SCART
                    || i.getType() == TvInputInfo.TYPE_VGA) {
                av.add(i);
            }
        }
        Collections.sort(ports, (a, b) -> label(a).compareToIgnoreCase(label(b)));
        String linkedText = getString(R.string.linked), emptyText = getString(R.string.empty);
        int n = 1;
        for (TvInputInfo p : ports) {
            String port = label(p);
            if (!port.contains("HDMI")) port = "HDMI " + port;
            String dev = null;
            for (TvInputInfo c : all) {
                if (!p.getId().equals(c.getParentId())) continue;
                dev = name(c, true);
                if (dev != null) break;
            }
            if (dev == null) dev = name(p, false);
            boolean linked = tim.getInputState(p.getId()) == TvInputManager.INPUT_STATE_CONNECTED || hasChild(all, p.getId());
            out.add(new Entry("入力", dev != null ? dev : port,
                    dev != null ? port : String.format(Locale.ROOT, getString(R.string.port_n), n),
                    linked ? linkedText : emptyText, passthrough(p.getId())));
            n++;
        }
        for (TvInputInfo a : av) {
            String l = label(a);
            boolean linked = tim.getInputState(a.getId()) == TvInputManager.INPUT_STATE_CONNECTED;
            out.add(new Entry("入力", l.isEmpty() ? "AV" : l, getString(R.string.analog), linked ? linkedText : emptyText,
                    passthrough(a.getId())));
        }
        Intent tv = getPackageManager().getLeanbackLaunchIntentForPackage("com.mediatek.wwtv.tvcenter");
        if (tv != null) out.add(new Entry("放送", "TV", getString(R.string.antenna_cable), "", tv));
        return out;
    }

    private static boolean hasChild(List<TvInputInfo> all, String id) {
        for (TvInputInfo c : all) if (id.equals(c.getParentId())) return true;
        return false;
    }

    private static Intent passthrough(String id) {
        Uri uri = TvContract.buildChannelUriForPassthroughInput(id);
        return new Intent(Intent.ACTION_VIEW).setDataAndType(uri, "vnd.android.cursor.item/channel");
    }

    private String label(TvInputInfo i) {
        CharSequence l = i.loadLabel(this);
        return l == null ? "" : l.toString().trim().toUpperCase(Locale.ROOT);
    }

    private String name(TvInputInfo i, boolean orLabel) {
        CharSequence c = i.loadCustomLabel(this);
        if (c != null && c.toString().trim().length() > 0) return c.toString().trim().toUpperCase(Locale.ROOT);
        if (!orLabel) return null;
        String l = label(i);
        return l.isEmpty() ? null : l;
    }

    private View evaRow(EVAEngine.EVAOption option, int index) {
        FrameLayout r = new FrameLayout(this);
        r.setFocusable(true);
        r.setClickable(true);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xE80A1720);
        bg.setStroke(Kido.px(1), Kido.withAlpha(CYBER_CYAN, 0.42f));
        r.setBackground(bg);
        addCyberRail(r);

        TextView number = text(String.format(Locale.ROOT, "%02d", index + 1),
                Kido.mono, 20, Kido.AMBER, 0.04f);
        place(r, number, 22, 20);

        TextView label = text(option.label.toUpperCase(Locale.ROOT), Kido.condBold, 27, Kido.CREAM, 0.08f);
        label.setSingleLine(true);
        label.setEllipsize(android.text.TextUtils.TruncateAt.END);
        FrameLayout.LayoutParams labelLp = new FrameLayout.LayoutParams(
                Kido.px(W - 68 - 100), -2);
        labelLp.leftMargin = Kido.px(100);
        labelLp.gravity = Gravity.CENTER_VERTICAL;
        r.addView(label, labelLp);

        r.setOnFocusChangeListener((v, has) -> {
            int dark = 0xFF021A0A;
            bg.setColor(has ? Kido.GREEN : 0xE80A1720);
            bg.setStroke(Kido.px(has ? 3 : 1), has ? CYBER_MAGENTA : Kido.withAlpha(CYBER_CYAN, 0.42f));
            number.setTextColor(has ? dark : Kido.AMBER);
            label.setTextColor(has ? dark : Kido.CREAM);
            v.animate().translationX(0).setDuration(140).setInterpolator(fluid).start();
        });

        r.setOnClickListener(v -> {
            try {
                if (!option.action.startsWith("launch:")) return;
                startActivity(new Intent(option.launchIntent).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                getSharedPreferences("kido", MODE_PRIVATE).edit()
                        .putLong("last_opened:" + option.packageName, System.currentTimeMillis())
                        .apply();
                finish();
                overridePendingTransition(0, 0);
            } catch (RuntimeException ex) {
                Toast.makeText(this, R.string.cant_open, Toast.LENGTH_SHORT).show();
            }
        });
        return r;
    }


    private View sectionHeader(String title, String number) {
        LinearLayout bar = new LinearLayout(this);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        TextView index = text(number, Kido.mono, 15, CYBER_CYAN, 0.08f);
        bar.addView(index);
        TextView label = text(title, Kido.condBold, 23, Kido.AMBER, 0.12f);
        LinearLayout.LayoutParams labelLp = new LinearLayout.LayoutParams(-2, -2);
        labelLp.leftMargin = Kido.px(12);
        bar.addView(label, labelLp);
        View rule = new View(this);
        rule.setBackgroundColor(Kido.withAlpha(CYBER_MAGENTA, 0.72f));
        LinearLayout.LayoutParams ruleLp = new LinearLayout.LayoutParams(0, Kido.px(1), 1f);
        ruleLp.leftMargin = Kido.px(14);
        bar.addView(rule, ruleLp);
        return bar;
    }

    private void addCyberRail(FrameLayout card) {
        View rail = new View(this);
        GradientDrawable glow = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{CYBER_MAGENTA, CYBER_CYAN});
        rail.setBackground(glow);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(Kido.px(3), -1, Gravity.START);
        card.addView(rail, lp);
    }

    private void addHiddenRow(LinearLayout parent, List<View> rows, View row) {
        row.setAlpha(0f);
        row.setVisibility(View.INVISIBLE);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, Kido.px(62));
        lp.topMargin = Kido.px(6);
        parent.addView(row, lp);
        rows.add(row);
    }

    private View shortcutRow(String labelText, String numberText, Runnable action) {
        FrameLayout r = new FrameLayout(this);
        r.setFocusable(true);
        r.setClickable(true);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xE80A1720);
        bg.setStroke(Kido.px(1), Kido.withAlpha(CYBER_CYAN, 0.42f));
        r.setBackground(bg);
        addCyberRail(r);
        TextView number = text(numberText, Kido.mono, 18, Kido.AMBER, 0.02f);
        place(r, number, 12, 22);
        TextView label = text(labelText.toUpperCase(Locale.ROOT),
                Kido.condBold, 22, Kido.CREAM, 0.05f);
        label.setSingleLine(true);
        label.setEllipsize(android.text.TextUtils.TruncateAt.END);
        FrameLayout.LayoutParams labelLp = new FrameLayout.LayoutParams(
                -1, -2);
        labelLp.leftMargin = Kido.px(54);
        labelLp.rightMargin = Kido.px(8);
        labelLp.gravity = Gravity.CENTER_VERTICAL;
        r.addView(label, labelLp);
        r.setOnFocusChangeListener((v, has) -> {
            int dark = 0xFF021A0A;
            bg.setColor(has ? Kido.GREEN : 0xE80A1720);
            bg.setStroke(Kido.px(has ? 3 : 1), has ? CYBER_MAGENTA : Kido.withAlpha(CYBER_CYAN, 0.42f));
            number.setTextColor(has ? dark : Kido.AMBER);
            label.setTextColor(has ? dark : Kido.CREAM);
            v.animate().translationX(0).setDuration(140).setInterpolator(fluid).start();
        });
        r.setOnClickListener(v -> action.run());
        return r;
    }

    private void goHome() {
        try {
            Intent home = getPackageManager().getLeanbackLaunchIntentForPackage(getPackageName());
            if (home == null) home = getPackageManager().getLaunchIntentForPackage(getPackageName());
            if (home != null) startActivity(home.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                    | Intent.FLAG_ACTIVITY_CLEAR_TOP));
        } catch (RuntimeException ignored) {
        }
        close();
    }

    private View row(Entry e, int index) {
        FrameLayout r = new FrameLayout(this);
        r.setFocusable(true);
        r.setClickable(true);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xE80A1720);
        bg.setStroke(Kido.px(1), Kido.withAlpha(CYBER_CYAN, 0.42f));
        r.setBackground(bg);
        addCyberRail(r);

        TextView number = text(String.format(Locale.ROOT, "%02d", index + 1),
                Kido.mono, 20, Kido.AMBER, 0.04f);
        place(r, number, 22, 22);

        TextView label = text(e.label.toUpperCase(Locale.ROOT), Kido.condBold, 25, Kido.CREAM, 0.08f);
        label.setSingleLine(true);
        label.setEllipsize(android.text.TextUtils.TruncateAt.END);
        FrameLayout.LayoutParams labelLp = new FrameLayout.LayoutParams(
                Kido.px(W - 68 - 170), -2);
        labelLp.leftMargin = Kido.px(100);
        labelLp.gravity = Gravity.CENTER_VERTICAL;
        labelLp.rightMargin = Kido.px(70);
        r.addView(label, labelLp);

        String details = e.meta + (e.state.isEmpty() ? "" : " // " + e.state);
        TextView meta = text(details, Kido.mono, 15, Kido.DIM, 0.04f);
        meta.setSingleLine(true);
        meta.setEllipsize(android.text.TextUtils.TruncateAt.END);
        FrameLayout.LayoutParams metaLp = new FrameLayout.LayoutParams(
                Kido.px(150), -2, Gravity.END | Gravity.CENTER_VERTICAL);
        metaLp.rightMargin = Kido.px(18);
        r.addView(meta, metaLp);

        r.setOnFocusChangeListener((v, has) -> {
            int dark = 0xFF021A0A;
            bg.setColor(has ? Kido.GREEN : 0xE80A1720);
            bg.setStroke(Kido.px(has ? 3 : 1), has ? CYBER_MAGENTA : Kido.withAlpha(CYBER_CYAN, 0.42f));
            number.setTextColor(has ? dark : Kido.AMBER);
            label.setTextColor(has ? dark : Kido.CREAM);
            meta.setTextColor(has ? dark : Kido.DIM);
            // The green focus treatment is already prominent; avoid translating the card
            // beyond the panel's left edge where Android TV can clip it.
            v.animate().translationX(0).setDuration(140).setInterpolator(fluid).start();
        });
        r.setOnClickListener(v -> {
            try {
                startActivity(e.intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            } catch (RuntimeException ex) {
                Toast.makeText(this, R.string.cant_open_input, Toast.LENGTH_SHORT).show();
            }
            finish();
            overridePendingTransition(0, 0);
        });
        return r;
    }

    /** Reveals a section heading before its message and actions. */
    private void revealView(View view, Runnable onComplete) {
        view.setVisibility(View.VISIBLE);
        view.setTranslationY(Kido.px(6));
        view.animate().alpha(1f).translationY(0).setDuration(180).setInterpolator(fluid)
                .withEndAction(() -> {
                    if (!isFinishing()) onComplete.run();
                }).start();
    }

    /** Types one EVA message, then starts the next stage of the sequence. */
    private void typeMessage(TextView target, String message, Runnable onComplete) {
        android.animation.ValueAnimator animator = android.animation.ValueAnimator.ofInt(0, message.length());
        animator.setDuration(Math.max(250L, message.length() * 14L));
        animator.setInterpolator(new android.view.animation.LinearInterpolator());
        animator.addUpdateListener(animation -> target.setText(
                message.substring(0, (int) animation.getAnimatedValue())));
        animator.addListener(new android.animation.AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(android.animation.Animator animation) {
                if (!isFinishing()) onComplete.run();
            }
        });
        animator.start();
    }

    /** Reveals the current section's actionable rows one at a time. */
    private void revealRowsInOrder(List<View> rows, int index, Runnable onComplete) {
        if (index >= rows.size() || isFinishing()) {
            if (!isFinishing()) onComplete.run();
            return;
        }
        View row = rows.get(index);
        row.setVisibility(View.VISIBLE);
        row.setTranslationY(Kido.px(8));
        row.animate().alpha(1f).translationY(0).setDuration(150).setInterpolator(fluid)
                .withEndAction(() -> row.postDelayed(
                        () -> revealRowsInOrder(rows, index + 1, onComplete), 65))
                .start();
    }

    private TextView text(String s, Typeface tf, float size, int color, float spacing) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTypeface(tf);
        t.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, Kido.px(size));
        t.setTextColor(color);
        t.setIncludeFontPadding(false);
        if (spacing != 0) t.setLetterSpacing(spacing);
        return t;
    }

    private static void place(FrameLayout parent, View v, float x, float y) {
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(-2, -2);
        lp.leftMargin = Kido.px(x);
        lp.topMargin = Kido.px(y);
        parent.addView(v, lp);
    }
}
