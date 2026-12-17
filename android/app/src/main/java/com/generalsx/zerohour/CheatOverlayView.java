package com.generalsx.zerohour;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Handler;
import android.os.Looper;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.text.style.RelativeSizeSpan;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.RelativeLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/**
 * The floating cheat button ("GX") and its menu, drawn over the game.
 *
 * Hiding: "Hide button" at the bottom of the menu, or a long press on GX. The button then becomes a
 * thin, half-transparent tab on the nearest screen edge, at the button's height; one tap on the tab
 * brings the button back where it was, and the tab can be dragged along the edge (or across to the
 * other edge). While shown and left alone, the button fades to 40% and comes back on touch.
 *
 * Two kinds of visibility are kept apart: the engine's (none in multiplayer games,
 * {@link #setVisible}) and the player's (button or tab). The launcher's "Show cheat button" switch
 * ({@link #isEnabled}) decides whether the overlay is created at all.
 */
final class CheatOverlayView {

    static final String PREFS = "gx_cheat_overlay";
    static final String KEY_ENABLED = "enabled";
    // Preference keys; the diplomacy button's carry a "dip_" prefix so the two buttons keep their
    // own place, tab and folded sections (see the constructor).
    private final String KEY_HIDDEN;
    private final String KEY_X;
    private final String KEY_Y;
    private final String KEY_TAB_RIGHT;
    private final String KEY_TAB_Y;
    /** What the button holds (DiplomacySettings decides, GeneralsZHActivity creates it). */
    static final int KIND_CHEATS = 0;      // cheats only (diplomacy off)
    static final int KIND_DIPLOMACY = 1;   // diplomacy only, no cheats (live diplomacy)
    static final int KIND_COMBINED = 2;    // cheats and live diplomacy together in one button (free diplomacy)
    static final int KIND_GENERALS = 3;    // Generals (original game): money, general point, instant build, reveal map
    /** The diplomacy-only button: its own look and place. */
    private final boolean diplomacy;
    /** The button has the diplomacy panel (alone or as a section of the cheat menu). */
    private final boolean withDiplomacy;
    private final boolean combined;
    private final boolean generals;

    private static final long FADE_DELAY_MS = 4000;
    private static final float FADED_ALPHA = 0.4f;
    private static final int TAB_TOUCH_WIDTH_DP = 22;
    private static final int TAB_STRIP_WIDTH_DP = 6;
    private static final int TAB_HEIGHT_DP = 56;
    private static final int BUTTON_DP = 46;
    private static final int PANEL_DP = 226;
    private static final int PANEL_HEIGHT_DP = 300;

    // Native command numbers beyond the menu rows (AndroidCheatOverlay.cpp).
    private static final int PLAYERS_REQUEST = 100;
    private static final int LAST_MAN_STANDING_OFF = 101;
    private static final int LAST_MAN_STANDING_ON = 102;
    private static final int OFFER_ACCEPT = 103;
    private static final int OFFER_REJECT = 104;
    private static final int LIVE_DIPLOMACY_OFF = 105;
    private static final int LIVE_DIPLOMACY_ON = 106;
    private static final int GIFT_BASE = 1000;     // + index * 2 + (5,000 ? 1 : 0)
    private static final int BRIBE_BASE = 1100;    // + ally * 16 + target
    private static final int OPINION_OFFER = 80;
    private static final int OPINION_BREAK = 50;
    private static final int BRIBE_MIN_OPINION = 70;
    private static final int DIPLOMACY_BASE = 200;
    private static final int ENEMIES = 0;
    private static final int ALLIES = 2;

    // Indexes are the native command numbers (AndroidCheatOverlay.cpp): never reorder.
    private static final String[] COMMANDS = {
        "Toggle Special Power Delays",
        "Switch Teams",
        "Touch of Destruction",
        "Instant Build",
        "Deshroud",
        "Add Cash (+10,000)",
        "Give All Sciences",
        "Give Science Purchase Point",
        "Show Health",
        "Toggle Message Text",
        "Instant Build (All Players)"
    };

    private static final String[] ARABIC_COMMANDS = {
        "إلغاء مؤقت القدرات",
        "تبديل الفرق",
        "لمسة دمار",
        "البناء الفوري",
        "كشف الخريطة",
        "إضافة 10,000 نقداً",
        "منح جميع التقنيات",
        "منح نقطة شراء تقنية",
        "إظهار الصحة",
        "إظهار/إخفاء نص الرسائل",
        "البناء الفوري للجميع"
    };

    /** The menu's sections: English title, Arabic title, accent colour, commands. */
    private static final Object[][] SECTIONS = {
        { "ECONOMY", "الاقتصاد", 0xFF34D399, new int[] { 5, 7, 6 } },
        { "BUILD", "البناء", 0xFF60A5FA, new int[] { 3, 10 } },
        { "COMBAT", "القتال", 0xFFF87171, new int[] { 2, 0, 1 } },
        { "MAP & VIEW", "الخريطة والعرض", 0xFFFBBF24, new int[] { 4, 8, 9 } }
    };

    /**
     * Mohammad Alwadi 17/12/2026 The Generals (original game) menu: the four cheats its engine can
     * apply as logic messages (AndroidCheatOverlay.cpp, executeGeneralsCommand).
     */
    private static final Object[][] SECTIONS_GENERALS = {
        { "ECONOMY", "الاقتصاد", 0xFF34D399, new int[] { 5, 7 } },
        { "BUILD", "البناء", 0xFF60A5FA, new int[] { 3 } },
        { "MAP", "الخريطة", 0xFFFBBF24, new int[] { 4 } }
    };

    /** The launcher's "Show cheat button" switch; on unless turned off. */
    static boolean isEnabled(Context context) {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getBoolean(KEY_ENABLED, true);
    }

    static void setEnabled(Context context, boolean enabled) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit().putBoolean(KEY_ENABLED, enabled).apply();
    }

    private final Activity activity;
    private final ViewGroup parent;
    private final SharedPreferences preferences;
    private final FrameLayout root;
    private final LinearLayout content;
    private final Button toggleButton;
    private final ScrollView scroll;
    private LinearLayout playersBox;

    /** The diplomacy matrix as the engine last sent it (updatePlayers). */
    private static final class Side {
        final int index;
        final int color;
        final boolean local;
        final String name;

        Side(int index, int color, boolean local, String name) {
            this.index = index;
            this.color = color;
            this.local = local;
            this.name = name;
        }
    }

    private final java.util.List<Side> sides = new java.util.ArrayList<>();
    private final java.util.Map<Integer, Integer> relations = new java.util.HashMap<>();
    private final java.util.Set<Integer> betrayed = new java.util.HashSet<>();
    /** Live diplomacy's meter: each computer player's opinion of the local player, 0-100. */
    private final java.util.Map<Integer, Integer> opinions = new java.util.HashMap<>();
    private int bribeChooserFor = -1;   // the ally whose "declare war on..." list is open
    private boolean lastManStanding;
    private boolean liveDiplomacy;
    private View offerCard;
    private View requestCard;
    private static final int REQUEST_ACCEPT = 108;
    private static final int REQUEST_REJECT = 109;
    private static final int REQUEST_HELP = 1;
    private static final int REQUEST_MONEY = 2;
    private static final int REQUEST_TRUCE = 3;
    private View alertCard;
    // An anonymous class, not a lambda: a lambda in a field initializer may not read the final
    // field `parent` before the constructor has set it.
    private final Runnable hideAlert = new Runnable() {
        @Override
        public void run() {
            if (alertCard != null) {
                parent.removeView(alertCard);
                alertCard = null;
            }
        }
    };
    private int perspective = -1;   // the side whose relationships the list shows
    private final FrameLayout tab;
    private final View tabStrip;
    private final int touchSlop;
    private final Handler handler = new Handler(Looper.getMainLooper());

    private final RelativeLayout.LayoutParams rootParams;
    private final RelativeLayout.LayoutParams tabParams;
    private final FrameLayout.LayoutParams stripParams;

    private boolean engineVisible = true;
    private boolean userHidden;
    private boolean tabOnRight;
    private boolean menuOpen;

    private float downRawX;
    private float downRawY;
    private int startX;
    private int startY;
    private boolean dragging;
    private boolean longPressFired;

    private boolean tabDragging;
    private float tabDownRawX;
    private float tabDownRawY;
    private int tabStartY;

    private final Runnable fadeRunnable = new Runnable() {
        @Override
        public void run() {
            if (!menuOpen && root.getVisibility() == View.VISIBLE) {
                root.animate().alpha(FADED_ALPHA).setDuration(300).start();
            }
        }
    };

    private final Runnable longPressRunnable = new Runnable() {
        @Override
        public void run() {
            if (dragging) {
                return;
            }
            longPressFired = true;
            toggleButton.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
            hide();
        }
    };

    CheatOverlayView(Activity activity, ViewGroup parent, int kind) {
        this.diplomacy = kind == KIND_DIPLOMACY;
        this.combined = kind == KIND_COMBINED;
        this.generals = kind == KIND_GENERALS;
        this.withDiplomacy = kind == KIND_DIPLOMACY || kind == KIND_COMBINED;
        String prefix = diplomacy ? "dip_" : "";
        KEY_HIDDEN = prefix + "hidden";
        KEY_X = prefix + "x";
        KEY_Y = prefix + "y";
        KEY_TAB_RIGHT = prefix + "tab_right";
        KEY_TAB_Y = prefix + "tab_y";
        this.activity = activity;
        this.parent = parent;
        this.preferences = activity.getSharedPreferences(PREFS, Activity.MODE_PRIVATE);
        this.touchSlop = ViewConfiguration.get(activity).getScaledTouchSlop();
        this.userHidden = preferences.getBoolean(KEY_HIDDEN, false);
        this.tabOnRight = preferences.getBoolean(KEY_TAB_RIGHT, false);

        root = new FrameLayout(activity);
        root.setClipChildren(false);
        root.setClipToPadding(false);

        content = new LinearLayout(activity);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setGravity(Gravity.CENTER_HORIZONTAL);
        content.setClipChildren(false);
        content.setClipToPadding(false);
        // Room for the shadows, which are drawn outside the views.
        content.setPadding(dp(6), dp(6), dp(6), dp(10));

        // The floating button: a round gradient badge with a thin light ring and a soft shadow.
        toggleButton = new Button(activity);
        toggleButton.setText(diplomacy ? "🤝" : "GX");
        toggleButton.setTextColor(Color.WHITE);
        toggleButton.setTextSize(12);
        toggleButton.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        toggleButton.setLetterSpacing(0.08f);
        toggleButton.setAllCaps(false);
        toggleButton.setPadding(0, 0, 0, 0);
        toggleButton.setStateListAnimator(null);
        toggleButton.setBackground(buttonBackground(false));
        toggleButton.setElevation(dp(8));
        LinearLayout.LayoutParams toggleParams =
                new LinearLayout.LayoutParams(dp(BUTTON_DP), dp(BUTTON_DP));
        toggleParams.gravity = Gravity.CENTER_HORIZONTAL;
        content.addView(toggleButton, toggleParams);

        // The menu: a dark, rounded "glass" card.
        // As tall as its content, up to PANEL_HEIGHT_DP: folded sections make the card shorter.
        scroll = new ScrollView(activity) {
            @Override
            protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
                super.onMeasure(widthMeasureSpec,
                        MeasureSpec.makeMeasureSpec(dp(PANEL_HEIGHT_DP), MeasureSpec.AT_MOST));
            }
        };
        scroll.setFillViewport(false);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        GradientDrawable panel = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[] { 0xF21B2230, 0xF20E131B });
        panel.setCornerRadius(dp(18));
        panel.setStroke(dp(1), 0x33FFFFFF);
        scroll.setBackground(panel);
        scroll.setElevation(dp(12));
        scroll.setClipToOutline(true);
        scroll.setVisibility(View.GONE);

        LinearLayout commands = new LinearLayout(activity);
        commands.setOrientation(LinearLayout.VERTICAL);
        commands.setPadding(dp(10), dp(12), dp(10), dp(8));

        LinearLayout header = new LinearLayout(activity);
        header.setOrientation(LinearLayout.VERTICAL);
        header.setPadding(dp(4), 0, dp(4), dp(6));
        TextView title = new TextView(activity);
        title.setText(diplomacy ? "DIPLOMACY  ·  الدبلوماسية" : "CHEATS  ·  الغش");
        title.setTextColor(Color.WHITE);
        title.setTextSize(13);
        title.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        title.setLetterSpacing(0.06f);
        header.addView(title);
        TextView subtitle = new TextView(activity);
        subtitle.setText("Generals Zero Hour");
        subtitle.setTextColor(0x99FFFFFF);
        subtitle.setTextSize(9);
        header.addView(subtitle);
        commands.addView(header);

        if (diplomacy) {
            // One row per side, filled by the engine (updatePlayers) each time the menu opens.
            playersBox = new LinearLayout(activity);
            playersBox.setOrientation(LinearLayout.VERTICAL);
            playersBox.setTag("players");
            commands.addView(playersBox, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            showPlayersMessage("Loading players…", "جارٍ تحميل اللاعبين…");
        }

        // Every section folds: its header opens and closes it, and the choice is remembered.
        for (Object[] section : diplomacy ? new Object[0][] : combined ? withDiplomacySection() : generals ? SECTIONS_GENERALS : SECTIONS) {
            int accent = (Integer) section[2];
            String key = (String) section[0];
            LinearLayout body = new LinearLayout(activity);
            body.setOrientation(LinearLayout.VERTICAL);
            commands.addView(sectionHeader(key, (String) section[1], accent, body));
            commands.addView(body, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            if ("DIPLOMACY".equals(key)) {
                // Free diplomacy, inside the cheat menu: the matrix, filled when the section opens.
                playersBox = new LinearLayout(activity);
                playersBox.setOrientation(LinearLayout.VERTICAL);
                playersBox.setTag("players");
                body.addView(playersBox, new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
                showPlayersMessage("Loading players…", "جارٍ تحميل اللاعبين…");
            }
            for (int command : (int[]) section[3]) {
                final int index = command;
                View row = menuRow(COMMANDS[index], ARABIC_COMMANDS[index], accent);
                row.setOnClickListener(v -> sendCommand(index));
                body.addView(row, menuRowParams());
            }
        }

        View divider = new View(activity);
        divider.setBackgroundColor(0x22FFFFFF);
        LinearLayout.LayoutParams dividerParams =
                new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1));
        dividerParams.topMargin = dp(8);
        dividerParams.bottomMargin = dp(8);
        commands.addView(divider, dividerParams);

        View hideRow = menuRow("Hide button", "إخفاء الزر", 0xFF94A3B8);
        hideRow.setOnClickListener(v -> hide());
        commands.addView(hideRow, menuRowParams());

        TextView signature = new TextView(activity);
        signature.setText("Cheat menu by Mohammad Alwadi");
        signature.setTextColor(0x66FFFFFF);
        signature.setTextSize(8);
        signature.setGravity(Gravity.CENTER);
        signature.setPadding(dp(6), dp(8), dp(6), dp(2));
        commands.addView(signature);

        scroll.addView(commands);
        LinearLayout.LayoutParams scrollParams =
                new LinearLayout.LayoutParams(dp(PANEL_DP), ViewGroup.LayoutParams.WRAP_CONTENT);
        scrollParams.topMargin = dp(8);
        content.addView(scroll, scrollParams);

        // A fixed width, the open menu's: dragging keeps the whole menu on screen, not just the button.
        final int rootWidth = dp(PANEL_DP + 12);
        root.addView(content, new FrameLayout.LayoutParams(
                rootWidth, ViewGroup.LayoutParams.WRAP_CONTENT));
        rootParams = new RelativeLayout.LayoutParams(
                rootWidth, ViewGroup.LayoutParams.WRAP_CONTENT);

        rootParams.leftMargin = preferences.getInt(KEY_X, dp(12));
        rootParams.topMargin = preferences.getInt(KEY_Y, dp(diplomacy ? 170 : 100));

        parent.addView(root, rootParams);

        // The tab: a touch area a little wider than the visible strip, so it is easy to hit
        // without covering more of the game than a few millimetres.
        tab = new FrameLayout(activity);
        tabStrip = new View(activity);
        GradientDrawable stripBackground = new GradientDrawable();
        stripBackground.setColor(diplomacy ? 0xB3A855F7 : 0xB36366F1);
        stripBackground.setCornerRadius(dp(4));
        tabStrip.setBackground(stripBackground);
        stripParams = new FrameLayout.LayoutParams(dp(TAB_STRIP_WIDTH_DP), dp(TAB_HEIGHT_DP));
        tab.addView(tabStrip, stripParams);
        tabParams = new RelativeLayout.LayoutParams(dp(TAB_TOUCH_WIDTH_DP), dp(TAB_HEIGHT_DP));
        tabParams.topMargin = preferences.getInt(KEY_TAB_Y, dp(diplomacy ? 170 : 100));
        tab.setVisibility(View.GONE);
        parent.addView(tab, tabParams);
        placeTabSide();

        root.post(() -> {
            int margin = dp(12);
            int maxX = Math.max(margin, parent.getWidth() - root.getWidth() - margin);
            int maxY = Math.max(margin, parent.getHeight() - toggleButton.getHeight() - margin);

            float x = Math.max(margin, Math.min(maxX, root.getX()));
            root.setX(x);

            rootParams.topMargin = Math.max(margin, Math.min(maxY, rootParams.topMargin));
            root.setLayoutParams(rootParams);

            tabParams.topMargin = clampTabY(tabParams.topMargin);
            tab.setLayoutParams(tabParams);

            preferences.edit()
                    .putInt(KEY_X, Math.round(x))
                    .putInt(KEY_Y, rootParams.topMargin)
                    .apply();
        });

        toggleButton.setOnTouchListener((view, event) -> {
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    downRawX = event.getRawX();
                    downRawY = event.getRawY();
                    startX = Math.round(root.getX());
                    startY = rootParams.topMargin;
                    dragging = false;
                    longPressFired = false;
                    wakeUp();
                    handler.postDelayed(longPressRunnable, ViewConfiguration.getLongPressTimeout());
                    return true;

                case MotionEvent.ACTION_MOVE:
                    if (longPressFired) {
                        return true;
                    }
                    float dx = event.getRawX() - downRawX;
                    float dy = event.getRawY() - downRawY;

                    if (!dragging && (Math.abs(dx) > touchSlop ||
                            Math.abs(dy) > touchSlop)) {
                        dragging = true;
                        handler.removeCallbacks(longPressRunnable);
                    }

                    if (dragging) {
                        int margin = dp(12);
                        int maxX = Math.max(margin, parent.getWidth() - root.getWidth() - margin);
                        int maxY = Math.max(margin, parent.getHeight() - toggleButton.getHeight() - margin);

                        float newX = Math.max(margin, Math.min(maxX, startX + dx));
                        root.setX(newX);

                        rootParams.topMargin = Math.round(
                                Math.max(margin, Math.min(maxY, startY + dy)));

                        root.setLayoutParams(rootParams);
                    }
                    return true;

                case MotionEvent.ACTION_UP:
                    handler.removeCallbacks(longPressRunnable);
                    if (longPressFired) {
                        return true;
                    }
                    if (dragging) {
                        preferences.edit()
                                .putInt(KEY_X, Math.round(root.getX()))
                                .putInt(KEY_Y, rootParams.topMargin)
                                .apply();
                    } else {
                        setMenuOpen(!menuOpen);
                    }
                    scheduleFade();
                    return true;

                case MotionEvent.ACTION_CANCEL:
                    handler.removeCallbacks(longPressRunnable);
                    scheduleFade();
                    return true;
            }
            return true;
        });

        tab.setOnTouchListener((view, event) -> {
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    tabDownRawX = event.getRawX();
                    tabDownRawY = event.getRawY();
                    tabStartY = tabParams.topMargin;
                    tabDragging = false;
                    return true;

                case MotionEvent.ACTION_MOVE:
                    float dx = event.getRawX() - tabDownRawX;
                    float dy = event.getRawY() - tabDownRawY;
                    if (!tabDragging && (Math.abs(dx) > touchSlop || Math.abs(dy) > touchSlop)) {
                        tabDragging = true;
                    }
                    if (tabDragging) {
                        tabParams.topMargin = clampTabY(Math.round(tabStartY + dy));
                        // Dragged across the middle of the screen: move to that edge.
                        int[] origin = new int[2];
                        parent.getLocationOnScreen(origin);
                        boolean right = event.getRawX() - origin[0] > parent.getWidth() / 2f;
                        if (right != tabOnRight) {
                            tabOnRight = right;
                            placeTabSide();
                        }
                        tab.setLayoutParams(tabParams);
                    }
                    return true;

                case MotionEvent.ACTION_UP:
                    if (tabDragging) {
                        preferences.edit()
                                .putInt(KEY_TAB_Y, tabParams.topMargin)
                                .putBoolean(KEY_TAB_RIGHT, tabOnRight)
                                .apply();
                    } else {
                        show();
                    }
                    return true;

                case MotionEvent.ACTION_CANCEL:
                    return true;
            }
            return true;
        });

        applyVisibility();
        scheduleFade();
    }

    /** The engine's visibility: false in multiplayer games, where cheats are refused anyway. */
    void setVisible(boolean visible) {
        engineVisible = visible;
        if (!visible && offerCard != null) {
            parent.removeView(offerCard);
            offerCard = null;
        }
        if (!visible && requestCard != null) {
            parent.removeView(requestCard);
            requestCard = null;
        }
        applyVisibility();
    }

    /** Hide the button and its menu behind the edge tab. */
    void hide() {
        handler.removeCallbacks(longPressRunnable);
        setMenuOpen(false);

        // The tab goes to the edge nearest the button, at the button's height.
        float centerX = root.getX() + toggleButton.getLeft() + toggleButton.getWidth() / 2f;
        tabOnRight = centerX > parent.getWidth() / 2f;
        placeTabSide();
        tabParams.topMargin = clampTabY(rootParams.topMargin
                + toggleButton.getHeight() / 2 - dp(TAB_HEIGHT_DP) / 2);
        tab.setLayoutParams(tabParams);

        userHidden = true;
        preferences.edit()
                .putBoolean(KEY_HIDDEN, true)
                .putBoolean(KEY_TAB_RIGHT, tabOnRight)
                .putInt(KEY_TAB_Y, tabParams.topMargin)
                .apply();
        applyVisibility();
    }

    /** Bring the button back where it was. */
    void show() {
        userHidden = false;
        preferences.edit().putBoolean(KEY_HIDDEN, false).apply();
        applyVisibility();
        wakeUp();
        scheduleFade();
    }

    private void applyVisibility() {
        boolean showButton = engineVisible && !userHidden;
        boolean showTab = engineVisible && userHidden;
        if (!showButton) {
            setMenuOpen(false);
        }
        root.setVisibility(showButton ? View.VISIBLE : View.GONE);
        tab.setVisibility(showTab ? View.VISIBLE : View.GONE);
        if (showTab) {
            tab.bringToFront();
        }
    }

    private void setMenuOpen(boolean open) {
        boolean changed = open != menuOpen;
        menuOpen = open;
        toggleButton.setBackground(buttonBackground(open));
        toggleButton.setText(open ? "✕" : diplomacy ? "🤝" : "GX");
        if (open) {
            scroll.setVisibility(View.VISIBLE);
            if (changed) {
                if (withDiplomacy) {
                    requestPlayers();
                }
                scroll.setAlpha(0f);
                scroll.setTranslationY(-dp(8));
                scroll.animate().alpha(1f).translationY(0f).setDuration(160).start();
            }
        } else {
            scroll.animate().cancel();
            scroll.setVisibility(View.GONE);
        }
        if (open) {
            wakeUp();
        } else {
            scheduleFade();
        }
    }

    /** Full opacity now; fades again after a while left alone. */
    private void wakeUp() {
        handler.removeCallbacks(fadeRunnable);
        root.animate().cancel();
        root.setAlpha(1f);
    }

    private void scheduleFade() {
        handler.removeCallbacks(fadeRunnable);
        handler.postDelayed(fadeRunnable, FADE_DELAY_MS);
    }

    private void placeTabSide() {
        tabParams.removeRule(RelativeLayout.ALIGN_PARENT_LEFT);
        tabParams.removeRule(RelativeLayout.ALIGN_PARENT_RIGHT);
        tabParams.addRule(tabOnRight ? RelativeLayout.ALIGN_PARENT_RIGHT
                : RelativeLayout.ALIGN_PARENT_LEFT);
        stripParams.gravity = (tabOnRight ? Gravity.END : Gravity.START) | Gravity.CENTER_VERTICAL;
        tabStrip.setLayoutParams(stripParams);
    }

    private int clampTabY(int y) {
        int margin = dp(8);
        int max = Math.max(margin, parent.getHeight() - dp(TAB_HEIGHT_DP) - margin);
        if (parent.getHeight() <= 0) {
            return Math.max(margin, y);
        }
        return Math.max(margin, Math.min(max, y));
    }

    // ---------------------------------------------------------------------------------------
    // Diplomacy list

    /** The cheat sections plus a Diplomacy section (free diplomacy: one button for both). */
    private static Object[][] withDiplomacySection() {
        Object[][] all = new Object[SECTIONS.length + 1][];
        System.arraycopy(SECTIONS, 0, all, 0, SECTIONS.length);
        all[SECTIONS.length] = new Object[] { "DIPLOMACY", "الدبلوماسية", 0xFFC084FC, new int[0] };
        return all;
    }

    private void requestPlayers() {
        if (activity instanceof GeneralsZHActivity) {
            ((GeneralsZHActivity) activity).sendCheatOverlayCommand(PLAYERS_REQUEST);
        }
    }

    /**
     * The engine's answer to {@link #requestPlayers}, one record per line:
     * "P TAB index TAB colour(ARGB hex) TAB local(1/0) TAB name" for each side, then
     * "R TAB a TAB b TAB relationship of a towards b (0 enemy, 1 neutral, 2 ally)".
     */
    void updatePlayers(String payload) {
        if (playersBox == null) {
            return;
        }
        sides.clear();
        relations.clear();
        betrayed.clear();
        opinions.clear();
        for (String line : payload.split("\n")) {
            String[] f = line.split("\t", 5);
            try {
                if (f.length >= 5 && "P".equals(f[0])) {
                    sides.add(new Side(Integer.parseInt(f[1]),
                            (int) Long.parseLong(f[2], 16) | 0xFF000000,
                            "1".equals(f[3]), f[4]));
                } else if (f.length >= 4 && "R".equals(f[0])) {
                    int key = pairKey(Integer.parseInt(f[1]), Integer.parseInt(f[2]));
                    relations.put(key, Integer.parseInt(f[3]));
                    if (f.length >= 5 && "1".equals(f[4])) {
                        betrayed.add(key);
                    }
                } else if (f.length >= 2 && "L".equals(f[0])) {
                    lastManStanding = "1".equals(f[1]);
                } else if (f.length >= 2 && "D".equals(f[0])) {
                    liveDiplomacy = "1".equals(f[1]);
                } else if (f.length >= 3 && "O".equals(f[0])) {
                    opinions.put(Integer.parseInt(f[1]), Integer.parseInt(f[2]));
                }
            } catch (NumberFormatException ignored) {
                // a malformed line: skip it
            }
        }
        // Keep the side being looked at if it is still there, else start from the player's own.
        boolean kept = false;
        for (Side side : sides) {
            kept |= side.index == perspective;
        }
        if (!kept) {
            perspective = -1;
            for (Side side : sides) {
                if (side.local) {
                    perspective = side.index;
                }
            }
            if (perspective < 0 && !sides.isEmpty()) {
                perspective = sides.get(0).index;
            }
        }
        rebuildDiplomacy();
    }

    private static int pairKey(int a, int b) {
        return a * 16 + b;
    }

    private void rebuildDiplomacy() {
        if (sides.size() < 2) {
            showPlayersMessage("No other players", "لا يوجد لاعبون آخرون");
            return;
        }
        // Live diplomacy chosen in the launcher but not running (campaign, or the first moments of
        // a match): never fall back to the free matrix, which is a cheat.
        // Free diplomacy runs the same live rules (with the cheats beside them).
        int launcherMode = DiplomacySettings.mode(activity);
        if (!liveDiplomacy && (launcherMode == DiplomacySettings.MODE_LIVE
                || launcherMode == DiplomacySettings.MODE_FREE)) {
            showPlayersMessage("Live diplomacy runs in skirmish matches only",
                    "الدبلوماسية الحية تعمل في معارك Skirmish فقط");
            return;
        }
        playersBox.removeAllViews();


        // Live diplomacy: only the player's own relationships, which follow the meter.
        if (liveDiplomacy) {
            for (Side side : sides) {
                if (side.local) {
                    perspective = side.index;
                }
            }
            TextView note = new TextView(activity);
            note.setText(localizedCommand(
                    "Alliances need relations of 50%+. Gifts and fighting their enemies raise them.",
                    "التحالف يحتاج علاقة 50% أو أكثر. الهدايا ومحاربة أعدائهم ترفعها."));
            note.setTextColor(0x99FFFFFF);
            note.setTextSize(8);
            note.setPadding(dp(4), dp(2), dp(4), dp(6));
            playersBox.addView(note);
            for (Side side : sides) {
                if (side.index == perspective) {
                    continue;
                }
                Integer relation = relations.get(pairKey(perspective, side.index));
                playersBox.addView(playerRow(side, relation == null ? 1 : relation), menuRowParams());
            }
            return;
        }

        // Whose relationships: one chip per side.
        TextView hint = new TextView(activity);
        hint.setText(localizedCommand("Relations of:", "علاقات:"));
        hint.setTextColor(0x99FFFFFF);
        hint.setTextSize(8);
        hint.setPadding(dp(4), 0, dp(4), dp(4));
        playersBox.addView(hint);

        android.widget.HorizontalScrollView chipScroll = new android.widget.HorizontalScrollView(activity);
        chipScroll.setHorizontalScrollBarEnabled(false);
        chipScroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        LinearLayout chips = new LinearLayout(activity);
        chips.setOrientation(LinearLayout.HORIZONTAL);
        for (Side side : sides) {
            chips.addView(sideChip(side, side.index == perspective));
        }
        chipScroll.addView(chips);
        LinearLayout.LayoutParams chipParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        chipParams.bottomMargin = dp(6);
        playersBox.addView(chipScroll, chipParams);

        // Towards every other side: Enemy / Ally.
        for (Side side : sides) {
            if (side.index == perspective) {
                continue;
            }
            Integer relation = relations.get(pairKey(perspective, side.index));
            playersBox.addView(playerRow(side, relation == null ? 1 : relation), menuRowParams());
        }
    }

    private void toggleSetting(int command) {
        wakeUp();
        if (activity instanceof GeneralsZHActivity) {
            ((GeneralsZHActivity) activity).sendCheatOverlayCommand(command);
        }
        rebuildDiplomacy();
        handler.postDelayed(this::requestPlayers, 600);
    }

    /** An on/off row with a small hand-drawn switch (track, knob left = off, right = on). */
    private View switchRow(String english, String arabic, boolean on, View.OnClickListener onClick) {
        LinearLayout row = new LinearLayout(activity);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(10), dp(6), dp(8), dp(6));
        GradientDrawable fill = new GradientDrawable();
        fill.setColor(on ? 0x26C084FC : 0x14FFFFFF);
        fill.setCornerRadius(dp(12));
        if (on) {
            fill.setStroke(dp(1), 0x99C084FC);
        }
        row.setBackground(fill);

        TextView text = new TextView(activity);
        text.setText(localizedCommand(english, arabic));
        text.setTextColor(0xF2FFFFFF);
        text.setTextSize(10);
        row.addView(text, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        FrameLayout track = new FrameLayout(activity);
        GradientDrawable trackShape = new GradientDrawable();
        trackShape.setCornerRadius(dp(10));
        trackShape.setColor(on ? 0xFFA855F7 : 0x33FFFFFF);
        track.setBackground(trackShape);
        View knob = new View(activity);
        GradientDrawable knobShape = new GradientDrawable();
        knobShape.setShape(GradientDrawable.OVAL);
        knobShape.setColor(Color.WHITE);
        knob.setBackground(knobShape);
        FrameLayout.LayoutParams knobParams = new FrameLayout.LayoutParams(dp(16), dp(16));
        knobParams.gravity = (on ? Gravity.END : Gravity.START) | Gravity.CENTER_VERTICAL;
        knobParams.leftMargin = dp(2);
        knobParams.rightMargin = dp(2);
        track.addView(knob, knobParams);
        row.addView(track, new LinearLayout.LayoutParams(dp(36), dp(20)));

        row.setOnClickListener(onClick);
        return row;
    }

    // ---------------------------------------------------------------------------------------
    // Alliance offers (live diplomacy)

    /**
     * Called (on the UI thread) when the engine's pending alliance offer changes: index -1 takes
     * the card down. The card sits at the top centre of the screen, over the game, until answered
     * or withdrawn by the engine.
     */
    void showOffer(int index, String name, int color) {
        if (offerCard != null) {
            parent.removeView(offerCard);
            offerCard = null;
        }
        if (index < 0 || !engineVisible) {
            return;
        }
        color |= 0xFF000000;

        LinearLayout card = new LinearLayout(activity);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(14), dp(12), dp(14), dp(12));
        GradientDrawable panel = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[] { 0xF21B2230, 0xF20E131B });
        panel.setCornerRadius(dp(16));
        panel.setStroke(dp(1.5f), color);
        card.setBackground(panel);
        card.setElevation(dp(14));
        card.setClickable(true);

        LinearLayout titleRow = new LinearLayout(activity);
        titleRow.setOrientation(LinearLayout.HORIZONTAL);
        titleRow.setGravity(Gravity.CENTER_VERTICAL);
        View dot = new View(activity);
        GradientDrawable dotShape = new GradientDrawable();
        dotShape.setShape(GradientDrawable.OVAL);
        dotShape.setColor(color);
        dot.setBackground(dotShape);
        LinearLayout.LayoutParams dotParams = new LinearLayout.LayoutParams(dp(12), dp(12));
        dotParams.rightMargin = dp(8);
        titleRow.addView(dot, dotParams);
        TextView who = new TextView(activity);
        who.setText(name.isEmpty() ? "Player " + index : name);
        who.setTextColor(color);
        who.setTextSize(13);
        who.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        titleRow.addView(who);
        card.addView(titleRow);

        TextView body = new TextView(activity);
        body.setText(localizedCommand("offers you an alliance", "يعرض عليك تحالفاً"));
        body.setTextColor(0xE6FFFFFF);
        body.setTextSize(11);
        body.setPadding(0, dp(6), 0, dp(10));
        card.addView(body);

        LinearLayout buttons = new LinearLayout(activity);
        buttons.setOrientation(LinearLayout.HORIZONTAL);
        TextView accept = relationButton("Accept", "قبول", 0xFF22C55E, true);
        TextView reject = relationButton("Reject", "رفض", 0xFFEF4444, true);
        LinearLayout.LayoutParams acceptParams = new LinearLayout.LayoutParams(0, dp(38), 1f);
        acceptParams.rightMargin = dp(8);
        buttons.addView(accept, acceptParams);
        buttons.addView(reject, new LinearLayout.LayoutParams(0, dp(38), 1f));
        card.addView(buttons);

        accept.setOnClickListener(v -> answerOffer(true));
        reject.setOnClickListener(v -> answerOffer(false));

        RelativeLayout.LayoutParams params = new RelativeLayout.LayoutParams(
                dp(250), ViewGroup.LayoutParams.WRAP_CONTENT);
        params.addRule(RelativeLayout.CENTER_HORIZONTAL);
        params.addRule(RelativeLayout.ALIGN_PARENT_TOP);
        params.topMargin = dp(16);
        parent.addView(card, params);
        card.bringToFront();
        card.setAlpha(0f);
        card.setTranslationY(-dp(20));
        card.animate().alpha(1f).translationY(0f).setDuration(220).start();
        offerCard = card;
    }

    // ---------------------------------------------------------------------------------------
    // Diplomacy warnings

    private static final int EVENT_BETRAYAL = 1;
    private static final int EVENT_ALLIANCE_BROKEN = 2;
    private static final int EVENT_COALITION = 3;
    private static final int EVENT_BETRAYAL_KILLS = 4;

    /**
     * A warning banner at the top of the screen for a diplomacy event (live diplomacy, betrayal),
     * names in their players' colours. Goes away after a few seconds or on a tap.
     */
    void showAlert(int kind, String nameA, int colorA, String nameB, int colorB,
                   String nameC, int colorC) {
        hideAlert.run();
        handler.removeCallbacks(hideAlert);
        if (!engineVisible) {
            return;
        }
        colorA |= 0xFF000000;
        colorB |= 0xFF000000;
        colorC |= 0xFF000000;

        final int accent;
        final String titleEn;
        final String titleAr;
        android.text.SpannableStringBuilder en = new android.text.SpannableStringBuilder();
        android.text.SpannableStringBuilder ar = new android.text.SpannableStringBuilder();
        switch (kind) {
            case EVENT_BETRAYAL:
                accent = 0xFFEF4444;
                titleEn = "BETRAYAL!";
                titleAr = "خيانة!";
                appendName(en, nameA, colorA); en.append(" has betrayed "); appendName(en, nameB, colorB);
                appendName(ar, nameA, colorA); ar.append(" خان "); appendName(ar, nameB, colorB);
                break;
            case EVENT_BETRAYAL_KILLS:
                // A is the player who destroyed the units, B the ally that lost them.
                accent = 0xFFEF4444;
                titleEn = "ALLY TURNED ENEMY";
                titleAr = "حليف صار عدواً";
                en.append("You destroyed units of "); appendName(en, nameB, colorB);
                en.append(": enemies for good");
                ar.append("دمّرت وحدات "); appendName(ar, nameB, colorB);
                ar.append(": أصبح عدوك بشكل دائم");
                break;
            case EVENT_ALLIANCE_BROKEN:
                accent = 0xFFFBBF24;
                titleEn = "ALLIANCE BROKEN";
                titleAr = "انهيار تحالف";
                appendName(en, nameA, colorA); en.append(" and "); appendName(en, nameB, colorB);
                en.append(" are now at war");
                ar.append("الحرب بين "); appendName(ar, nameA, colorA); ar.append(" و");
                appendName(ar, nameB, colorB);
                break;
            case EVENT_COALITION:
                accent = 0xFFF97316;
                titleEn = "COALITION";
                titleAr = "تكتّل";
                appendName(en, nameA, colorA); en.append(" and "); appendName(en, nameB, colorB);
                en.append(" allied against "); appendName(en, nameC, colorC);
                appendName(ar, nameA, colorA); ar.append(" و"); appendName(ar, nameB, colorB);
                ar.append(" تحالفا ضد "); appendName(ar, nameC, colorC);
                break;
            case 5:   // EVENT_ALLIANCE_ENDED
                accent = 0xFFF43F5E;
                titleEn = "ALLIANCE ENDED";
                titleAr = "انتهى التحالف";
                appendName(en, nameA, colorA); en.append(" ended the alliance (relations under 50%)");
                appendName(ar, nameA, colorA); ar.append(" أنهى التحالف معك (العلاقة أقل من 50%)");
                break;
            case 6:   // EVENT_WAR_BOUGHT
                accent = 0xFFA855F7;
                titleEn = "WAR DECLARED";
                titleAr = "إعلان حرب";
                appendName(en, nameA, colorA); en.append(" declared war on "); appendName(en, nameB, colorB);
                appendName(ar, nameA, colorA); ar.append(" أعلن الحرب على "); appendName(ar, nameB, colorB);
                break;
            default:
                return;
        }

        LinearLayout card = new LinearLayout(activity);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(14), dp(10), dp(14), dp(10));
        GradientDrawable panel = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[] { 0xF2261418, 0xF2140C0E });
        panel.setCornerRadius(dp(14));
        panel.setStroke(dp(2), accent);
        card.setBackground(panel);
        card.setElevation(dp(16));
        card.setClickable(true);
        card.setOnClickListener(v -> {
            handler.removeCallbacks(hideAlert);
            hideAlert.run();
        });

        TextView title = new TextView(activity);
        title.setText("⚠  " + titleEn + "  ·  " + titleAr);
        title.setTextColor(accent);
        title.setTextSize(12);
        title.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        title.setLetterSpacing(0.06f);
        card.addView(title);

        TextView lineEn = new TextView(activity);
        lineEn.setText(en);
        lineEn.setTextColor(0xF2FFFFFF);
        lineEn.setTextSize(11);
        lineEn.setPadding(0, dp(5), 0, 0);
        card.addView(lineEn);

        TextView lineAr = new TextView(activity);
        lineAr.setText(ar);
        lineAr.setTextColor(0xBFFFFFFF);
        lineAr.setTextSize(10);
        card.addView(lineAr);

        RelativeLayout.LayoutParams params = new RelativeLayout.LayoutParams(
                dp(280), ViewGroup.LayoutParams.WRAP_CONTENT);
        params.addRule(RelativeLayout.CENTER_HORIZONTAL);
        params.addRule(RelativeLayout.ALIGN_PARENT_TOP);
        // Under an alliance offer if one is showing.
        View above = offerCard != null ? offerCard : requestCard;
        params.topMargin = above != null ? dp(24) + above.getHeight() : dp(16);
        parent.addView(card, params);
        card.bringToFront();
        card.setAlpha(0f);
        card.setScaleX(0.9f);
        card.setScaleY(0.9f);
        card.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(200).start();
        card.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS);
        alertCard = card;
        handler.postDelayed(hideAlert, 6000);
    }

    private static void appendName(android.text.SpannableStringBuilder out, String name, int color) {
        int start = out.length();
        out.append(name.isEmpty() ? "?" : name);
        out.setSpan(new ForegroundColorSpan(color), start, out.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        out.setSpan(new android.text.style.StyleSpan(Typeface.BOLD), start, out.length(),
                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
    }

    // ---------------------------------------------------------------------------------------
    // Requests (live diplomacy): help, money, a paid truce

    /**
     * The engine's pending request to the player (kind 0 takes the card down): an ally asking for
     * help against `target` or for money, or an enemy paying for a truce. Accept / Reject.
     */
    void showRequest(int kind, String name, int color, String target, int targetColor, int amount) {
        if (requestCard != null) {
            parent.removeView(requestCard);
            requestCard = null;
        }
        if (kind == 0 || !engineVisible) {
            return;
        }
        color |= 0xFF000000;
        targetColor |= 0xFF000000;
        String money = String.format(java.util.Locale.US, "%,d", amount);

        android.text.SpannableStringBuilder en = new android.text.SpannableStringBuilder();
        android.text.SpannableStringBuilder ar = new android.text.SpannableStringBuilder();
        final String titleEn;
        final String titleAr;
        switch (kind) {
            case REQUEST_HELP:
                titleEn = "ASKS FOR HELP";
                titleAr = "طلب مساعدة";
                en.append("Destroy 5 units or buildings of ");
                appendName(en, target, targetColor);
                en.append(" within 6 minutes");
                ar.append("دمّر 5 وحدات أو مبانٍ لـ");
                appendName(ar, target, targetColor);
                ar.append(" خلال 6 دقائق");
                break;
            case REQUEST_MONEY:
                titleEn = "ASKS FOR MONEY";
                titleAr = "طلب مال";
                en.append("Give " + money + " from your funds");
                ar.append("أعطه " + money + " من مالك");
                break;
            case REQUEST_TRUCE:
                titleEn = "OFFERS A TRUCE";
                titleAr = "عرض هدنة";
                en.append("Pays you " + money + " to stop the war");
                ar.append("يدفع لك " + money + " مقابل وقف الحرب");
                break;
            default:
                return;
        }

        LinearLayout card = new LinearLayout(activity);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(14), dp(12), dp(14), dp(12));
        GradientDrawable panel = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[] { 0xF21B2230, 0xF20E131B });
        panel.setCornerRadius(dp(16));
        panel.setStroke(dp(1.5f), color);
        card.setBackground(panel);
        card.setElevation(dp(14));
        card.setClickable(true);

        TextView who = new TextView(activity);
        android.text.SpannableStringBuilder head = new android.text.SpannableStringBuilder();
        appendName(head, name, color);
        head.append("  ·  " + titleEn + "  ·  " + titleAr);
        who.setText(head);
        who.setTextColor(0xE6FFFFFF);
        who.setTextSize(12);
        card.addView(who);

        TextView lineEn = new TextView(activity);
        lineEn.setText(en);
        lineEn.setTextColor(0xE6FFFFFF);
        lineEn.setTextSize(11);
        lineEn.setPadding(0, dp(6), 0, 0);
        card.addView(lineEn);
        TextView lineAr = new TextView(activity);
        lineAr.setText(ar);
        lineAr.setTextColor(0xBFFFFFFF);
        lineAr.setTextSize(10);
        lineAr.setPadding(0, 0, 0, dp(10));
        card.addView(lineAr);

        LinearLayout buttons = new LinearLayout(activity);
        buttons.setOrientation(LinearLayout.HORIZONTAL);
        TextView accept = relationButton("Accept", "قبول", 0xFF22C55E, true);
        TextView reject = relationButton("Reject", "رفض", 0xFFEF4444, true);
        LinearLayout.LayoutParams acceptParams = new LinearLayout.LayoutParams(0, dp(38), 1f);
        acceptParams.rightMargin = dp(8);
        buttons.addView(accept, acceptParams);
        buttons.addView(reject, new LinearLayout.LayoutParams(0, dp(38), 1f));
        card.addView(buttons);
        accept.setOnClickListener(v -> answerRequest(true));
        reject.setOnClickListener(v -> answerRequest(false));

        RelativeLayout.LayoutParams params = new RelativeLayout.LayoutParams(
                dp(270), ViewGroup.LayoutParams.WRAP_CONTENT);
        params.addRule(RelativeLayout.CENTER_HORIZONTAL);
        params.addRule(RelativeLayout.ALIGN_PARENT_TOP);
        params.topMargin = dp(16);
        parent.addView(card, params);
        card.bringToFront();
        card.setAlpha(0f);
        card.setTranslationY(-dp(20));
        card.animate().alpha(1f).translationY(0f).setDuration(220).start();
        card.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS);
        requestCard = card;
    }

    private void answerRequest(boolean accept) {
        if (activity instanceof GeneralsZHActivity) {
            ((GeneralsZHActivity) activity).sendCheatOverlayCommand(accept ? REQUEST_ACCEPT : REQUEST_REJECT);
        }
        if (requestCard != null) {
            parent.removeView(requestCard);
            requestCard = null;
        }
        handler.postDelayed(this::requestPlayers, 600);
    }

    private void answerOffer(boolean accept) {
        if (activity instanceof GeneralsZHActivity) {
            ((GeneralsZHActivity) activity).sendCheatOverlayCommand(accept ? OFFER_ACCEPT : OFFER_REJECT);
        }
        if (offerCard != null) {
            parent.removeView(offerCard);
            offerCard = null;
        }
        handler.postDelayed(this::requestPlayers, 600);
    }

    private View sideChip(Side side, boolean selected) {
        LinearLayout chip = new LinearLayout(activity);
        chip.setOrientation(LinearLayout.HORIZONTAL);
        chip.setGravity(Gravity.CENTER_VERTICAL);
        chip.setPadding(dp(8), dp(5), dp(10), dp(5));
        GradientDrawable shape = new GradientDrawable();
        shape.setCornerRadius(dp(14));
        if (selected) {
            shape.setColor((side.color & 0x00FFFFFF) | 0x59000000);
            shape.setStroke(dp(1.5f), side.color);
        } else {
            shape.setColor(0x14FFFFFF);
            shape.setStroke(dp(1), 0x22FFFFFF);
        }
        chip.setBackground(shape);

        View dot = new View(activity);
        GradientDrawable dotShape = new GradientDrawable();
        dotShape.setShape(GradientDrawable.OVAL);
        dotShape.setColor(side.color);
        dot.setBackground(dotShape);
        LinearLayout.LayoutParams dotParams = new LinearLayout.LayoutParams(dp(9), dp(9));
        dotParams.rightMargin = dp(5);
        chip.addView(dot, dotParams);

        TextView label = new TextView(activity);
        label.setText(side.local ? displayName(side) + " (أنت)" : displayName(side));
        label.setTextColor(selected ? Color.WHITE : 0xCCFFFFFF);
        label.setTextSize(9);
        label.setSingleLine(true);
        label.setMaxWidth(dp(96));
        label.setEllipsize(android.text.TextUtils.TruncateAt.END);
        chip.addView(label);

        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        params.rightMargin = dp(5);
        chip.setLayoutParams(params);
        chip.setOnClickListener(v -> {
            wakeUp();
            perspective = side.index;
            rebuildDiplomacy();
        });
        return chip;
    }

    private static String displayName(Side side) {
        return side.name.isEmpty() ? "Player " + side.index : side.name;
    }

    private void showPlayersMessage(String english, String arabic) {
        playersBox.removeAllViews();
        TextView note = new TextView(activity);
        note.setText(localizedCommand(english, arabic));
        note.setTextColor(0x99FFFFFF);
        note.setTextSize(9);
        note.setPadding(dp(6), dp(2), dp(6), dp(6));
        playersBox.addView(note);
    }

    /** Another side: its colour, its name, and Enemy / Ally (towards the chosen side) with the current one lit. */
    private View playerRow(Side side, int relation) {
        LinearLayout row = new LinearLayout(activity);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(8), dp(5), dp(6), dp(5));
        GradientDrawable fill = new GradientDrawable();
        fill.setColor(0x14FFFFFF);
        fill.setCornerRadius(dp(12));
        fill.setStroke(dp(1), (side.color & 0x00FFFFFF) | 0x55000000);
        row.setBackground(fill);

        View swatch = new View(activity);
        GradientDrawable swatchShape = new GradientDrawable();
        swatchShape.setShape(GradientDrawable.OVAL);
        swatchShape.setColor(side.color);
        swatchShape.setStroke(dp(1), 0x66FFFFFF);
        swatch.setBackground(swatchShape);
        LinearLayout.LayoutParams swatchParams = new LinearLayout.LayoutParams(dp(12), dp(12));
        swatchParams.rightMargin = dp(8);
        row.addView(swatch, swatchParams);

        TextView label = new TextView(activity);
        label.setText(side.local ? displayName(side) + " (أنت)" : displayName(side));
        label.setTextColor(side.color);
        label.setTextSize(10);
        label.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        label.setSingleLine(true);
        label.setEllipsize(android.text.TextUtils.TruncateAt.END);
        row.addView(label, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        final boolean locked = betrayed.contains(pairKey(perspective, side.index));
        final TextView enemy = relationButton("Enemy", "عدو", 0xFFEF4444, relation == ENEMIES);
        final TextView ally = locked
                ? relationButton("Betrayed", "خيانة", 0xFF64748B, false)
                : relationButton("Ally", "حليف", 0xFF22C55E, relation == ALLIES);
        LinearLayout.LayoutParams enemyParams = new LinearLayout.LayoutParams(dp(46), dp(32));
        enemyParams.leftMargin = dp(6);
        LinearLayout.LayoutParams allyParams = new LinearLayout.LayoutParams(dp(46), dp(32));
        allyParams.leftMargin = dp(4);
        row.addView(enemy, enemyParams);
        row.addView(ally, allyParams);

        final int a = perspective;
        final int b = side.index;
        enemy.setOnClickListener(v -> setRelation(a, b, false, enemy, ally));
        if (locked) {
            // A betrayal is final (the engine refuses it too): the Ally button stays dead.
            ally.setAlpha(0.6f);
        } else {
            ally.setOnClickListener(v -> setRelation(a, b, true, enemy, ally));
        }

        Integer opinion = opinions.get(side.index);
        if (!liveDiplomacy || opinion == null) {
            return row;
        }

        // Live diplomacy: the relationship meter, gifts, and buying a war from an ally.
        LinearLayout card = new LinearLayout(activity);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(row.getBackground());
        row.setBackground(null);
        row.setPadding(dp(8), dp(5), dp(6), dp(2));
        card.addView(row);
        card.addView(opinionBar(opinion));

        LinearLayout actions = new LinearLayout(activity);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        actions.setPadding(dp(8), dp(2), dp(8), dp(6));
        TextView giftSmall = relationButton("Gift 1,000", "هدية", 0xFF38BDF8, false);
        TextView giftBig = relationButton("Gift 5,000", "هدية", 0xFF38BDF8, false);
        actions.addView(giftSmall, new LinearLayout.LayoutParams(0, dp(30), 1f));
        LinearLayout.LayoutParams bigParams = new LinearLayout.LayoutParams(0, dp(30), 1f);
        bigParams.leftMargin = dp(4);
        actions.addView(giftBig, bigParams);
        giftSmall.setOnClickListener(v -> sendAndRefresh(GIFT_BASE + side.index * 2));
        giftBig.setOnClickListener(v -> sendAndRefresh(GIFT_BASE + side.index * 2 + 1));
        if (relation == ALLIES) {
            TextView war = relationButton("War on…", "حرب على…", 0xFFA855F7, bribeChooserFor == side.index);
            LinearLayout.LayoutParams warParams = new LinearLayout.LayoutParams(0, dp(30), 1f);
            warParams.leftMargin = dp(4);
            actions.addView(war, warParams);
            war.setOnClickListener(v -> {
                wakeUp();
                bribeChooserFor = bribeChooserFor == side.index ? -1 : side.index;
                rebuildDiplomacy();
            });
        }
        card.addView(actions);

        if (relation == ALLIES && bribeChooserFor == side.index) {
            card.addView(bribeChooser(side, opinion));
        }
        return card;
    }

    /** "Relations 72%" and a bar: red under 50 (an ally leaves), amber, green over 80 (offers an alliance). */
    private View opinionBar(int opinion) {
        int color = opinion < OPINION_BREAK ? 0xFFEF4444 : opinion > OPINION_OFFER ? 0xFF22C55E : 0xFFFBBF24;
        LinearLayout line = new LinearLayout(activity);
        line.setOrientation(LinearLayout.HORIZONTAL);
        line.setGravity(Gravity.CENTER_VERTICAL);
        line.setPadding(dp(8), dp(2), dp(8), dp(4));

        TextView label = new TextView(activity);
        label.setText("العلاقة " + opinion + "%");
        label.setTextColor(color);
        label.setTextSize(8);
        LinearLayout.LayoutParams labelParams = new LinearLayout.LayoutParams(dp(62), ViewGroup.LayoutParams.WRAP_CONTENT);
        line.addView(label, labelParams);

        LinearLayout track = new LinearLayout(activity);
        track.setOrientation(LinearLayout.HORIZONTAL);
        GradientDrawable trackShape = new GradientDrawable();
        trackShape.setColor(0x26FFFFFF);
        trackShape.setCornerRadius(dp(3));
        track.setBackground(trackShape);
        View fill = new View(activity);
        GradientDrawable fillShape = new GradientDrawable();
        fillShape.setColor(color);
        fillShape.setCornerRadius(dp(3));
        fill.setBackground(fillShape);
        track.addView(fill, new LinearLayout.LayoutParams(0, dp(6), Math.max(1, opinion)));
        track.addView(new View(activity), new LinearLayout.LayoutParams(0, dp(6), Math.max(1, 100 - opinion)));
        line.addView(track, new LinearLayout.LayoutParams(0, dp(6), 1f));
        return line;
    }

    /** The sides an ally can be paid (5,000) to declare war on: not the player, not already its enemies. */
    private View bribeChooser(Side ally, int opinion) {
        LinearLayout box = new LinearLayout(activity);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(8), 0, dp(8), dp(6));
        TextView hint = new TextView(activity);
        hint.setText(localizedCommand("Pay 5,000 to make it declare war on:",
                "ادفع 5,000 ليعلن الحرب على:"));
        hint.setTextColor(opinion >= BRIBE_MIN_OPINION ? 0x99FFFFFF : 0xFFEF4444);
        hint.setTextSize(8);
        box.addView(hint);
        if (opinion < BRIBE_MIN_OPINION) {
            TextView low = new TextView(activity);
            low.setText(localizedCommand("Needs relations of 70% or more", "يحتاج علاقة 70% أو أكثر"));
            low.setTextColor(0xFFEF4444);
            low.setTextSize(8);
            box.addView(low);
        }
        int count = 0;
        for (Side target : sides) {
            Integer r = relations.get(pairKey(ally.index, target.index));
            if (target.local || target.index == ally.index || (r != null && r == ENEMIES)) {
                continue;
            }
            TextView button = relationButton("", "", target.color, false);
            button.setText("⚔  " + displayName(target) + "   ·   5,000");
            button.setTextSize(9);
            button.setTextColor(target.color);
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, dp(30));
            params.topMargin = dp(4);
            box.addView(button, params);
            final int targetIndex = target.index;
            button.setOnClickListener(v -> {
                bribeChooserFor = -1;
                sendAndRefresh(BRIBE_BASE + ally.index * 16 + targetIndex);
            });
            count++;
        }
        if (count == 0) {
            TextView none = new TextView(activity);
            none.setText(localizedCommand("Already at war with everyone", "في حرب مع الجميع"));
            none.setTextColor(0x99FFFFFF);
            none.setTextSize(8);
            box.addView(none);
        }
        return box;
    }

    private void sendAndRefresh(int command) {
        wakeUp();
        if (activity instanceof GeneralsZHActivity) {
            ((GeneralsZHActivity) activity).sendCheatOverlayCommand(command);
        }
        handler.postDelayed(this::requestPlayers, 600);
    }

    private void setRelation(int a, int b, boolean toAlly, TextView enemy, TextView ally) {
        wakeUp();
        styleRelationButton(enemy, 0xFFEF4444, !toAlly);
        styleRelationButton(ally, 0xFF22C55E, toAlly);
        int value = toAlly ? ALLIES : ENEMIES;
        relations.put(pairKey(a, b), value);
        relations.put(pairKey(b, a), value);
        if (activity instanceof GeneralsZHActivity) {
            ((GeneralsZHActivity) activity).sendCheatOverlayCommand(
                    DIPLOMACY_BASE + (a * 16 + b) * 2 + (toAlly ? 1 : 0));
        }
        // The change lands in the game a frame or two later: read the matrix back then.
        handler.postDelayed(this::requestPlayers, 600);
    }

    private TextView relationButton(String english, String arabic, int accent, boolean selected) {
        TextView button = new TextView(activity);
        button.setGravity(Gravity.CENTER);
        button.setTextSize(8);
        button.setText(localizedCommand(english, arabic));
        button.setClickable(true);
        styleRelationButton(button, accent, selected);
        return button;
    }

    private void styleRelationButton(TextView button, int accent, boolean selected) {
        GradientDrawable shape = new GradientDrawable();
        shape.setCornerRadius(dp(10));
        if (selected) {
            shape.setColor((accent & 0x00FFFFFF) | 0xD9000000);
            button.setTextColor(Color.WHITE);
        } else {
            shape.setColor(0x10FFFFFF);
            shape.setStroke(dp(1), (accent & 0x00FFFFFF) | 0x66000000);
            button.setTextColor(0xCCFFFFFF);
        }
        button.setBackground(shape);
    }

    /** The round button's face: a blue gradient, or a warmer one while the menu is open. */
    private GradientDrawable buttonBackground(boolean open) {
        GradientDrawable face = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                open ? new int[] { 0xFFF97316, 0xFFDB2777 }
                     : diplomacy ? new int[] { 0xFFA855F7, 0xFFEC4899 } : new int[] { 0xFF3B82F6, 0xFF6366F1 });
        face.setShape(GradientDrawable.OVAL);
        face.setStroke(dp(1.5f), 0x66FFFFFF);
        return face;
    }

    /**
     * A section's header: its name in the section colour and a chevron. A tap folds or unfolds
     * {@code body}; whether each section is open is kept in the preferences (closed by default).
     */
    private View sectionHeader(String english, String arabic, int accent, View body) {
        final String prefKey = (diplomacy ? "dip_" : "") + "section_open_" + english;
        LinearLayout header = new LinearLayout(activity);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(dp(8), dp(7), dp(8), dp(7));
        header.setClickable(true);

        GradientDrawable fill = new GradientDrawable();
        fill.setColor((accent & 0x00FFFFFF) | 0x14000000);
        fill.setCornerRadius(dp(10));
        GradientDrawable mask = new GradientDrawable();
        mask.setColor(Color.WHITE);
        mask.setCornerRadius(dp(10));
        header.setBackground(new RippleDrawable(
                ColorStateList.valueOf((accent & 0x00FFFFFF) | 0x44000000), fill, mask));

        TextView label = new TextView(activity);
        label.setText(english + "  ·  " + arabic);
        label.setTextColor(accent);
        label.setTextSize(9);
        label.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        label.setLetterSpacing(0.08f);
        header.addView(label, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        final TextView chevron = new TextView(activity);
        chevron.setText("▾");
        chevron.setTextColor(accent);
        chevron.setTextSize(12);
        header.addView(chevron);

        boolean open = preferences.getBoolean(prefKey, false);
        body.setVisibility(open ? View.VISIBLE : View.GONE);
        chevron.setRotation(open ? 0f : -90f);

        header.setOnClickListener(v -> {
            wakeUp();
            boolean nowOpen = body.getVisibility() != View.VISIBLE;
            body.setVisibility(nowOpen ? View.VISIBLE : View.GONE);
            chevron.animate().rotation(nowOpen ? 0f : -90f).setDuration(150).start();
            preferences.edit().putBoolean(prefKey, nowOpen).apply();
            if (nowOpen && body.findViewWithTag("players") != null) {
                requestPlayers();
            }
        });

        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        params.topMargin = dp(4);
        params.bottomMargin = dp(4);
        header.setLayoutParams(params);
        return header;
    }

    /** One command: a rounded row with a coloured dot, the English name and the Arabic one below. */
    private View menuRow(String english, String arabic, int accent) {
        LinearLayout row = new LinearLayout(activity);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(10), dp(6), dp(10), dp(6));
        row.setClickable(true);
        row.setFocusable(true);

        GradientDrawable fill = new GradientDrawable();
        fill.setColor(0x14FFFFFF);
        fill.setCornerRadius(dp(12));
        GradientDrawable mask = new GradientDrawable();
        mask.setColor(Color.WHITE);
        mask.setCornerRadius(dp(12));
        row.setBackground(new RippleDrawable(
                ColorStateList.valueOf((accent & 0x00FFFFFF) | 0x55000000), fill, mask));

        View dot = new View(activity);
        GradientDrawable dotShape = new GradientDrawable();
        dotShape.setShape(GradientDrawable.OVAL);
        dotShape.setColor(accent);
        dot.setBackground(dotShape);
        LinearLayout.LayoutParams dotParams = new LinearLayout.LayoutParams(dp(7), dp(7));
        dotParams.rightMargin = dp(10);
        row.addView(dot, dotParams);

        TextView text = new TextView(activity);
        text.setText(localizedCommand(english, arabic));
        text.setTextColor(0xF2FFFFFF);
        text.setTextSize(10);
        text.setLineSpacing(0, 1.05f);
        row.addView(text, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        return row;
    }

    private LinearLayout.LayoutParams menuRowParams() {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        params.bottomMargin = dp(4);
        return params;
    }

    private CharSequence localizedCommand(String english, String arabic) {
        String text = english + "\n" + arabic;
        SpannableString styled = new SpannableString(text);
        int arabicStart = english.length() + 1;
        styled.setSpan(new RelativeSizeSpan(0.88f), arabicStart, text.length(),
                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        styled.setSpan(new ForegroundColorSpan(0xA6FFFFFF), arabicStart, text.length(),
                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        return styled;
    }

    private void sendCommand(int command) {
        wakeUp();
        if (activity instanceof GeneralsZHActivity) {
            ((GeneralsZHActivity) activity).sendCheatOverlayCommand(command);
        }
    }

    private int dp(float value) {
        return (int) (value * activity.getResources()
                .getDisplayMetrics().density + 0.5f);
    }
}
