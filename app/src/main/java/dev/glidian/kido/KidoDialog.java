package dev.glidian.kido;

import android.app.Dialog;
import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/** Lightweight, Settings-menu styled input dialog for TV remote navigation. */
final class KidoDialog {
    private final Context context;
    private final Dialog dialog;
    private final LinearLayout panel;
    private final LinearLayout fields;
    private final List<EditText> inputs = new ArrayList<>();
    private final TextView errorView;
    private final List<TextView> actions = new ArrayList<>();
    private TextView primaryAction;

    KidoDialog(Context context, String title, String subtitle) {
        this.context = context;
        dialog = new Dialog(context);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);

        FrameLayout frame = new FrameLayout(context);
        frame.setPadding(Kido.px(12), 0, Kido.px(12), 0);
        // Keep the inset around the panel transparent; the dialog window handles fullscreen dimming.

        panel = new LinearLayout(context);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(Kido.px(38), Kido.px(24), Kido.px(38), Kido.px(24));
        panel.setBackground(background(0xFF050403, Kido.AMBER));
        panel.setAlpha(0f); // Start hidden; fade in only after the window is positioned.

        LinearLayout heading = new LinearLayout(context);
        heading.setGravity(Gravity.BOTTOM | Gravity.CENTER_VERTICAL);
        TextView kanji = text("操作", Kido.mincho, 50, Kido.AMBER);
        heading.addView(kanji);
        TextView options = text("INPUT", Kido.condBold, 29, Kido.INK);
        LinearLayout.LayoutParams optionsParams = new LinearLayout.LayoutParams(-2, -2);
        optionsParams.leftMargin = Kido.px(14);
        heading.addView(options, optionsParams);
        panel.addView(heading);

        TextView subtitleView = text(subtitle, Kido.mono, 20, Kido.DIM);
        subtitleView.setPadding(0, Kido.px(6), 0, Kido.px(14));
        panel.addView(subtitleView);

        TextView titleView = text(title, Kido.condBold, 28, Kido.CREAM);
        titleView.setPadding(0, 0, 0, Kido.px(12));
        panel.addView(titleView);

        fields = new LinearLayout(context);
        fields.setOrientation(LinearLayout.VERTICAL);
        ScrollView scroll = new ScrollView(context);
        scroll.setFillViewport(false);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        scroll.addView(fields);
        panel.addView(scroll, new LinearLayout.LayoutParams(-1, -2));

        errorView = text("", Kido.mono, 19, Kido.WARN);
        errorView.setPadding(0, Kido.px(6), 0, Kido.px(2));
        errorView.setVisibility(View.GONE);
        panel.addView(errorView);

        LinearLayout buttonRow = new LinearLayout(context);
        buttonRow.setGravity(Gravity.CENTER_VERTICAL);
        buttonRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams buttonRowParams = new LinearLayout.LayoutParams(-1, Kido.px(64));
        buttonRowParams.topMargin = Kido.px(16);
        panel.addView(buttonRow, buttonRowParams);
        panel.setFocusableInTouchMode(true);

        FrameLayout.LayoutParams panelParams = new FrameLayout.LayoutParams(
                Kido.px(760), -2, Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        panelParams.topMargin = Kido.px(24);
        frame.addView(panel, panelParams);
        dialog.setContentView(frame);
        dialog.setCancelable(true);

        // Set the final window geometry before the first frame is displayed.
        // This prevents the dialog appearing at the default position and then moving.
        Window window = dialog.getWindow();
        if (window != null) {
            window.setBackgroundDrawableResource(android.R.color.transparent);
            window.setWindowAnimations(0);
            WindowManager.LayoutParams params = window.getAttributes();
            params.width = Kido.px(784);
            params.height = WindowManager.LayoutParams.WRAP_CONTENT;
            params.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
            params.x = 0;
            params.y = 0;
            window.setAttributes(params);
            // The panel itself has a fixed 24dp top margin inside the window.
            window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING
                    | WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE);
        }

        dialog.setOnShowListener(ignored -> {
            panel.animate().cancel();
            panel.animate().alpha(1f).setDuration(220).setInterpolator(new android.view.animation.DecelerateInterpolator()).start();
            if (!inputs.isEmpty()) {
                EditText input = inputs.get(0);
                input.requestFocus();
                input.post(() -> {
                    InputMethodManager imm = (InputMethodManager) context.getSystemService(Context.INPUT_METHOD_SERVICE);
                    if (imm != null && dialog.isShowing()) imm.showSoftInput(input, InputMethodManager.SHOW_IMPLICIT);
                });
            } else panel.requestFocus();
        });
        buttonRow.setTag("actions");
        actionContainer = buttonRow;
    }

    private final LinearLayout actionContainer;

    void addField(String label, String hint, String value, int inputType, boolean masked) {
        LinearLayout field = new LinearLayout(context);
        field.setOrientation(LinearLayout.VERTICAL);
        field.setPadding(0, 0, 0, Kido.px(13));

        TextView caption = text(label, Kido.mono, 19, Kido.DIM);
        caption.setPadding(Kido.px(2), 0, 0, Kido.px(6));
        field.addView(caption);

        LinearLayout inputRow = new LinearLayout(context);
        inputRow.setGravity(Gravity.CENTER_VERTICAL);
        EditText input = new EditText(context);
        input.setSingleLine(true);
        input.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, Kido.px(22));
        input.setTypeface(Kido.mono);
        input.setTextColor(Kido.CREAM);
        input.setHintTextColor(Kido.DIM);
        input.setHint(hint);
        input.setInputType(inputType);
        input.setImeOptions((inputs.isEmpty() ? android.view.inputmethod.EditorInfo.IME_ACTION_NEXT
                : android.view.inputmethod.EditorInfo.IME_ACTION_DONE)
                | android.view.inputmethod.EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        input.setId(View.generateViewId());
        if (!inputs.isEmpty()) {
            EditText previous = inputs.get(inputs.size() - 1);
            previous.setNextFocusDownId(input.getId());
            input.setNextFocusUpId(previous.getId());
        }
        input.setPadding(Kido.px(20), Kido.px(14), Kido.px(20), Kido.px(14));
        input.setBackground(background(Kido.PANEL, Kido.LINE));
        input.setText(value == null ? "" : value);
        input.setSelectAllOnFocus(false);
        input.setOnFocusChangeListener((view, focused) -> {
            view.setBackground(background(Kido.PANEL, focused ? Kido.FOCUS_RIM : Kido.LINE));
            if (focused) {
                caption.setTextColor(Kido.AMBER);
            } else {
                caption.setTextColor(Kido.DIM);
            }
        });
        inputRow.addView(input, new LinearLayout.LayoutParams(0, Kido.px(60), 1f));
        inputs.add(input);

        if (masked) {
            TextView toggle = text("SHOW", Kido.condBold, 22, Kido.AMBER);
            toggle.setId(View.generateViewId());
            toggle.setGravity(Gravity.CENTER);
            toggle.setFocusable(true);
            toggle.setClickable(true);
            toggle.setPadding(Kido.px(16), 0, Kido.px(16), 0);
            final boolean[] passwordVisible = {false};
            toggle.setOnClickListener(v -> {
                passwordVisible[0] = !passwordVisible[0];
                int selection = input.getSelectionStart();
                input.setTransformationMethod(passwordVisible[0]
                        ? android.text.method.HideReturnsTransformationMethod.getInstance()
                        : android.text.method.PasswordTransformationMethod.getInstance());
                int end = Math.max(0, Math.min(selection, input.length()));
                input.setSelection(end);
                toggle.setText(passwordVisible[0] ? "HIDE" : "SHOW");
            });
            GradientDrawable toggleBg = background(Kido.PANEL, Kido.LINE);
            toggle.setBackground(toggleBg);
            toggle.setOnFocusChangeListener((v, focused) -> {
                toggleBg.setColor(focused ? Kido.ORANGE : Kido.PANEL);
                toggleBg.setStroke(Kido.px(2), focused ? Kido.FOCUS_RIM : Kido.LINE);
                toggle.setTextColor(focused ? Kido.DARK_TEXT : Kido.AMBER);
            });
            inputRow.addView(toggle, new LinearLayout.LayoutParams(Kido.px(112), Kido.px(60)));
            input.setNextFocusRightId(toggle.getId());
            toggle.setNextFocusLeftId(input.getId());
        }
        field.addView(inputRow);
        fields.addView(field);
    }

    void setPrimaryAction(String label, Consumer<KidoDialog> action) {
        primaryAction = addAction(label, actionContainer, action);
    }

    void performPrimaryAction() {
        if (primaryAction != null && primaryAction.isEnabled()) primaryAction.performClick();
    }

    void setSecondaryAction(String label, Consumer<KidoDialog> action) {
        addAction(label, actionContainer, action);
    }

    void setTertiaryAction(String label, Consumer<KidoDialog> action) {
        addAction(label, actionContainer, action);
    }

    private TextView addAction(String label, LinearLayout row, Consumer<KidoDialog> action) {
        TextView button = text(label, Kido.condBold, 27, Kido.CREAM);
        button.setId(View.generateViewId());
        button.setNextFocusRightId(button.getId());
        if (!actions.isEmpty()) {
            TextView previous = actions.get(actions.size() - 1);
            previous.setNextFocusRightId(button.getId());
            button.setNextFocusLeftId(previous.getId());
        }
        if (!inputs.isEmpty()) button.setNextFocusUpId(inputs.get(inputs.size() - 1).getId());
        button.setGravity(Gravity.CENTER);
        button.setFocusable(true);
        button.setClickable(true);
        button.setPadding(Kido.px(18), 0, Kido.px(18), 0);
        GradientDrawable bg = background(Kido.PANEL, Kido.LINE);
        button.setBackground(bg);
        button.setOnFocusChangeListener((v, focused) -> {
            bg.setColor(focused ? Kido.ORANGE : Kido.PANEL);
            bg.setStroke(Kido.px(2), focused ? Kido.FOCUS_RIM : Kido.LINE);
            button.setTextColor(focused ? Kido.DARK_TEXT : Kido.CREAM);
        });
        button.setOnClickListener(v -> action.accept(this));
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, -1, 1f);
        if (row.getChildCount() > 0) params.leftMargin = Kido.px(10);
        row.addView(button, params);
        actions.add(button);
        if (inputs.size() > 0 && actions.size() == 1) inputs.get(inputs.size() - 1).setNextFocusDownId(button.getId());
        return button;
    }

    void setError(String message) {
        errorView.setText(message == null ? "" : message);
        errorView.setVisibility(message == null || message.isEmpty() ? View.GONE : View.VISIBLE);
    }

    void setBusy(boolean busy) {
        for (TextView action : actions) {
            action.setEnabled(!busy);
            action.setAlpha(busy ? 0.45f : 1f);
        }
    }

    String getValue(int index) {
        return index >= 0 && index < inputs.size() ? inputs.get(index).getText().toString().trim() : "";
    }

    EditText getInput(int index) {
        return index >= 0 && index < inputs.size() ? inputs.get(index) : null;
    }

    void show() {
        dialog.show();
    }

    boolean isShowing() {
        return dialog.isShowing();
    }

    void dismiss() {
        if (!dialog.isShowing()) return;
        InputMethodManager imm = (InputMethodManager) context.getSystemService(Context.INPUT_METHOD_SERVICE);
        if (imm != null && !inputs.isEmpty()) imm.hideSoftInputFromWindow(inputs.get(0).getWindowToken(), 0);
        panel.animate().cancel();
        panel.animate().alpha(0f).setDuration(160)
                .setInterpolator(new android.view.animation.AccelerateInterpolator())
                .withEndAction(dialog::dismiss).start();
    }

    private TextView text(String value, android.graphics.Typeface typeface, int size, int color) {
        TextView view = new TextView(context);
        view.setText(value);
        view.setTypeface(typeface);
        view.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, Kido.px(size));
        view.setTextColor(color);
        view.setIncludeFontPadding(false);
        return view;
    }

    private GradientDrawable background(int color, int stroke) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(color);
        drawable.setCornerRadius(Kido.px(2));
        drawable.setStroke(Kido.px(2), stroke);
        return drawable;
    }
}
