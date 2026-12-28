package com.niteowltv.ondemand;

import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.SeekBar;

/** Remote navigation between the cinema timeline and its horizontally scrolling buttons. */
final class TvCinemaRemote {
    private int revealKey = KeyEvent.KEYCODE_UNKNOWN;
    private View lastButton;

    private boolean available(View view) {
        return view != null && view.isShown() && view.isEnabled() && view.isFocusable();
    }

    void focusControls(View play, SeekBar timeline, View menu) {
        if (menu.isShown()) return;
        ViewGroup row = (ViewGroup) play.getParent();
        View focused = play.getRootView().findFocus();
        if (focused == timeline && available(timeline)) return;
        if (available(focused) && focused.getParent() == row) return;
        if (available(lastButton) && lastButton.getParent() == row) lastButton.requestFocus();
        else play.requestFocus();
    }

    boolean handle(KeyEvent event, View overlay, View menu, View play, SeekBar timeline) {
        int key = event.getKeyCode();
        boolean horizontal = key == KeyEvent.KEYCODE_DPAD_LEFT || key == KeyEvent.KEYCODE_DPAD_RIGHT;
        boolean vertical = key == KeyEvent.KEYCODE_DPAD_UP || key == KeyEvent.KEYCODE_DPAD_DOWN;
        boolean select = key == KeyEvent.KEYCODE_DPAD_CENTER || key == KeyEvent.KEYCODE_ENTER
                || key == KeyEvent.KEYCODE_NUMPAD_ENTER;
        if (!(horizontal || vertical || select)) return false;
        if (key == revealKey) {
            if (event.getAction() == KeyEvent.ACTION_UP) {
                revealKey = KeyEvent.KEYCODE_UNKNOWN;
                return true;
            }
            if (event.getRepeatCount() > 0) return true;
        }
        if (event.getAction() != KeyEvent.ACTION_DOWN || menu.isShown()) return false;

        ViewGroup row = (ViewGroup) play.getParent();
        View focused = play.getRootView().findFocus();
        if (!overlay.isShown() || focused == null || (focused != timeline && focused.getParent() != row)) {
            overlay.setVisibility(View.VISIBLE);
            focusControls(play, timeline, menu);
            revealKey = key;
            return true;
        }
        if (select) return false; // Let the focused control receive the full click.
        if (focused == timeline) {
            if (horizontal) return false; // Keep the SeekBar's native left/right scrubbing.
            if (key == KeyEvent.KEYCODE_DPAD_DOWN) {
                (available(lastButton) ? lastButton : play).requestFocus();
            }
            return true;
        }
        lastButton = focused;
        if (key == KeyEvent.KEYCODE_DPAD_UP && available(timeline)) timeline.requestFocus();
        if (horizontal) {
            int step = key == KeyEvent.KEYCODE_DPAD_RIGHT ? 1 : -1;
            for (int i = row.indexOfChild(focused) + step; i >= 0 && i < row.getChildCount(); i += step) {
                View next = row.getChildAt(i);
                if (available(next) && next.requestFocus()) {
                    lastButton = next;
                    break;
                }
            }
        }
        return true;
    }
}
