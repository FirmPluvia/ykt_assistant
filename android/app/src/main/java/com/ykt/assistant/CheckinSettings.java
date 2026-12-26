package com.ykt.assistant;

import android.content.SharedPreferences;

/** Persistent check-in preferences: skip confirmation and privileged check-in mode. */
final class CheckinSettings {
    static final int DEFAULT_SOURCE=21,PRIVILEGED_SOURCE=91;
    static final String SKIP_CONFIRM_KEY="checkin_skip_confirm";
    static final String PRIVILEGED_KEY="checkin_privileged";
    private CheckinSettings() {}
    static boolean skipConfirm(SharedPreferences prefs) { return prefs!=null&&prefs.getBoolean(SKIP_CONFIRM_KEY,false); }
    static void setSkipConfirm(SharedPreferences prefs,boolean value) { prefs.edit().putBoolean(SKIP_CONFIRM_KEY,value).apply(); }
    static boolean privileged(SharedPreferences prefs) { return prefs!=null&&prefs.getBoolean(PRIVILEGED_KEY,false); }
    static void setPrivileged(SharedPreferences prefs,boolean value) { prefs.edit().putBoolean(PRIVILEGED_KEY,value).apply(); }
    static int effectiveSource(SharedPreferences prefs) { return privileged(prefs)?PRIVILEGED_SOURCE:DEFAULT_SOURCE; }
    static String summary(SharedPreferences prefs) {
        String base=privileged(prefs)?"特权签到":"普通签到";
        return skipConfirm(prefs)?base+" · 免二次确认":base;
    }
}
