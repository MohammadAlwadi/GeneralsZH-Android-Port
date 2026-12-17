package com.generalsx.zerohour;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * Mohammad Alwadi 17/12/2026 How Zero Hour skirmish matches handle diplomacy, chosen in the launcher
 * before the game starts (SetupActivity, the Diplomacy card) -- a way to play, apart from the cheat menu:
 * <ul>
 *   <li>{@link #MODE_OFF}: the original game;</li>
 *   <li>{@link #MODE_LIVE}: live diplomacy -- relationship meters, alliance offers, gifts and bought
 *       wars; alliances only as far as the meter allows;</li>
 *   <li>{@link #MODE_FREE}: free diplomacy (a cheat) -- any side ally or enemy of any other.</li>
 * </ul>
 * plus "last side standing". GeneralsZHActivity hands them to the engine, which applies them as
 * logic messages at the start of every match, so replays know them too.
 */
final class DiplomacySettings {
    static final int MODE_OFF = 0;
    static final int MODE_LIVE = 1;
    static final int MODE_FREE = 2;

    private static final String PREFS = "gx_diplomacy";
    private static final String KEY_MODE = "mode";
    private static final String KEY_LAST_SIDE_STANDING = "last_side_standing";

    private DiplomacySettings() {
    }

    private static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    static int mode(Context context) {
        int mode = prefs(context).getInt(KEY_MODE, MODE_OFF);
        return mode == MODE_LIVE || mode == MODE_FREE ? mode : MODE_OFF;
    }

    static void setMode(Context context, int mode) {
        prefs(context).edit().putInt(KEY_MODE, mode).apply();
    }

    static boolean lastSideStanding(Context context) {
        return prefs(context).getBoolean(KEY_LAST_SIDE_STANDING, false);
    }

    static void setLastSideStanding(Context context, boolean on) {
        prefs(context).edit().putBoolean(KEY_LAST_SIDE_STANDING, on).apply();
    }
}
