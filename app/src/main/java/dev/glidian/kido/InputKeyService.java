package dev.glidian.kido;

import android.accessibilityservice.AccessibilityService;
import android.content.Intent;
import android.view.KeyEvent;
import android.view.accessibility.AccessibilityEvent;

/**
 * Opt-in remote key handling for the Input and Home buttons. Other keys pass through untouched.
 * It reads no screen content. While this key filter is bound, Android may stop repeating held volume keys.
 */
public class InputKeyService extends AccessibilityService {
    /** The keys an Input or Source button sends: TV_INPUT on the Mi TV P1 remote, MEDIA_RECORD on some Xiaomi firmware. */
    static final int[] INPUT_KEYS = {KeyEvent.KEYCODE_TV_INPUT, KeyEvent.KEYCODE_MEDIA_RECORD};

    static boolean isInputKey(int code) {
        for (int k : INPUT_KEYS) if (k == code) return true;
        return false;
    }

    @Override
    protected boolean onKeyEvent(KeyEvent e) {
        if (e == null) return false;
        int code = e.getKeyCode();

        if (code == KeyEvent.KEYCODE_HOME) {
            if (!getSharedPreferences("kido", MODE_PRIVATE).getBoolean("intercept_home", false)) return false;
            if (e.getAction() == KeyEvent.ACTION_UP && e.getRepeatCount() == 0 && !e.isCanceled()) {
                Intent i = new Intent(this, KidoActivity.class).addFlags(
                        Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
                startActivity(i);
            }
            return true;
        }

        if (!isInputKey(code)) return false;
        if (!getSharedPreferences("kido", MODE_PRIVATE).getBoolean("inputkey", false)) return false;
        if (e.getAction() == KeyEvent.ACTION_UP && e.getRepeatCount() == 0 && !e.isCanceled()) {
            if (!InputPanelActivity.closeIfOpen()) {
                Intent i = new Intent(this, InputPanelActivity.class)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_NO_ANIMATION);
                startActivity(i);
            }
        }
        return true;
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
    }

    @Override
    public void onInterrupt() {
    }
}
