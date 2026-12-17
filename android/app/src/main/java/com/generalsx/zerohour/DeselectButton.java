package com.generalsx.zerohour;

import android.app.Activity;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.RelativeLayout;
import android.widget.TextView;

/**
 * Mohammad Alwadi 17/12/2026 A see-through "deselect" button on the right edge of the screen,
 * in the middle: one tap clears the selection, the same as tapping empty ground
 * (native DESELECT_COMMAND, AndroidCheatOverlay.cpp). Mostly transparent so the battlefield
 * behind it stays visible; brighter while pressed. The engine shows it only during a match
 * (setDeselectButtonVisible), in both games and in multiplayer -- it is not a cheat.
 * It starts on the left edge; a long press picks it up so it can be dragged anywhere, and the
 * place is remembered.
 */
final class DeselectButton {

    private static final int DESELECT_COMMAND = 107;
    private static final int SIZE_DP = 44;
    private static final float IDLE_ALPHA = 0.45f;
    private static final float PRESSED_ALPHA = 0.9f;

    private static final String PREFS = "gx_deselect_button";
    private static final String KEY_X = "x";   // left edge, as a fraction of the free width
    private static final String KEY_Y = "y";   // top edge, as a fraction of the free height

    private final FrameLayout button;
    private final ViewGroup parent;
    private final SharedPreferences preferences;
    private final int size;
    private final int margin;

    // Dragging after a long press.
    private boolean pressed;
    private boolean dragging;
    private float downRawX;
    private float downRawY;
    private float startX;
    private float startY;
    private final Runnable startDrag = new Runnable() {
        @Override
        public void run() {
            if (!pressed) {
                return;
            }
            dragging = true;
            button.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
            button.setScaleX(1.2f);
            button.setScaleY(1.2f);
        }
    };

    DeselectButton(Activity activity, ViewGroup parent, Runnable onTap) {
        float density = activity.getResources().getDisplayMetrics().density;
        this.parent = parent;
        this.preferences = activity.getSharedPreferences(PREFS, Activity.MODE_PRIVATE);
        this.size = Math.round(SIZE_DP * density);
        this.margin = Math.round(10 * density);
        final int longPress = ViewConfiguration.getLongPressTimeout();

        button = new FrameLayout(activity);
        GradientDrawable circle = new GradientDrawable();
        circle.setShape(GradientDrawable.OVAL);
        circle.setColor(0x33000000);
        circle.setStroke(Math.round(1.5f * density), 0x99FFFFFF);
        button.setBackground(circle);

        // A dashed selection box with an x in it: "clear the selection".
        View box = new View(activity);
        GradientDrawable boxShape = new GradientDrawable();
        boxShape.setCornerRadius(3 * density);
        boxShape.setStroke(Math.round(1.5f * density), Color.WHITE, 3 * density, 2 * density);
        box.setBackground(boxShape);
        FrameLayout.LayoutParams boxParams = new FrameLayout.LayoutParams(
                Math.round(22 * density), Math.round(22 * density));
        boxParams.gravity = Gravity.CENTER;
        button.addView(box, boxParams);

        TextView cross = new TextView(activity);
        cross.setText("✕");
        cross.setTextColor(Color.WHITE);
        cross.setTextSize(11);
        cross.setGravity(Gravity.CENTER);
        button.addView(cross, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        button.setAlpha(IDLE_ALPHA);
        button.setClickable(true);
        button.setContentDescription("Deselect");
        button.setOnTouchListener((view, event) -> {
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    view.setAlpha(PRESSED_ALPHA);
                    pressed = true;
                    dragging = false;
                    downRawX = event.getRawX();
                    downRawY = event.getRawY();
                    startX = view.getX();
                    startY = view.getY();
                    view.postDelayed(startDrag, longPress);
                    break;
                case MotionEvent.ACTION_MOVE:
                    if (dragging) {
                        moveTo(startX + event.getRawX() - downRawX, startY + event.getRawY() - downRawY);
                    }
                    break;
                case MotionEvent.ACTION_UP:
                    view.removeCallbacks(startDrag);
                    pressed = false;
                    view.setAlpha(IDLE_ALPHA);
                    if (dragging) {
                        dragging = false;
                        view.setScaleX(1f);
                        view.setScaleY(1f);
                        savePosition();
                    } else if (event.getX() >= 0 && event.getY() >= 0
                            && event.getX() <= view.getWidth() && event.getY() <= view.getHeight()) {
                        onTap.run();
                    }
                    break;
                case MotionEvent.ACTION_CANCEL:
                    view.removeCallbacks(startDrag);
                    pressed = false;
                    if (dragging) {
                        dragging = false;
                        view.setScaleX(1f);
                        view.setScaleY(1f);
                        savePosition();
                    }
                    view.setAlpha(IDLE_ALPHA);
                    break;
            }
            return true;
        });

        // Placed at (0, 0) and moved with setX/setY: on the left edge, in the middle, until dragged.
        RelativeLayout.LayoutParams params = new RelativeLayout.LayoutParams(size, size);
        params.addRule(RelativeLayout.ALIGN_PARENT_LEFT);
        params.addRule(RelativeLayout.ALIGN_PARENT_TOP);
        button.setVisibility(View.GONE);
        parent.addView(button, params);
        parent.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            if (!dragging && (r - l != or - ol || b - t != ob - ot)) {
                restorePosition();
            }
        });
        parent.post(this::restorePosition);
    }

    private float freeWidth() {
        return Math.max(1, parent.getWidth() - size - 2 * margin);
    }

    private float freeHeight() {
        return Math.max(1, parent.getHeight() - size - 2 * margin);
    }

    private void moveTo(float x, float y) {
        float maxX = parent.getWidth() - size - margin;
        float maxY = parent.getHeight() - size - margin;
        button.setX(Math.max(margin, Math.min(x, Math.max(margin, maxX))));
        button.setY(Math.max(margin, Math.min(y, Math.max(margin, maxY))));
    }

    private void restorePosition() {
        if (parent.getWidth() == 0 || parent.getHeight() == 0) {
            return;
        }
        float fx = preferences.getFloat(KEY_X, 0f);
        float fy = preferences.getFloat(KEY_Y, 0.5f);
        moveTo(margin + fx * freeWidth(), margin + fy * freeHeight());
    }

    private void savePosition() {
        float fx = (button.getX() - margin) / freeWidth();
        float fy = (button.getY() - margin) / freeHeight();
        preferences.edit()
                .putFloat(KEY_X, Math.max(0f, Math.min(1f, fx)))
                .putFloat(KEY_Y, Math.max(0f, Math.min(1f, fy)))
                .apply();
    }

    static int command() {
        return DESELECT_COMMAND;
    }

    void setVisible(boolean visible) {
        button.setVisibility(visible ? View.VISIBLE : View.GONE);
        if (visible) {
            button.bringToFront();
            restorePosition();
        }
    }
}
