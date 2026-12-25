package com.ykt.assistant;

import android.content.SharedPreferences;

/** Persistent check-in preferences: skip confirmation, privileged source=91, and custom source. */
final class CheckinSettings {
    static final int DEFAULT_SOURCE=21,PRIVILEGED_SOURCE=91;
    static final String SKIP_CONFIRM_KEY="checkin_skip_confirm";
    static final String PRIVILEGED_KEY="checkin_privileged";
    static final String CUSTOM_SOURCE_KEY="checkin_custom_source";
    private CheckinSettings() {}
    static boolean skipConfirm(SharedPreferences prefs) { return prefs!=null&&prefs.getBoolean(SKIP_CONFIRM_KEY,false); }
    static void setSkipConfirm(SharedPreferences prefs,boolean value) { prefs.edit().putBoolean(SKIP_CONFIRM_KEY,value).apply(); }
    static boolean privileged(SharedPreferences prefs) { return prefs!=null&&prefs.getBoolean(PRIVILEGED_KEY,false); }
    static void setPrivileged(SharedPreferences prefs,boolean value) { prefs.edit().putBoolean(PRIVILEGED_KEY,value).apply(); }
    static int parseSource(String raw) {
        if(raw==null||raw.trim().isEmpty()) throw new IllegalArgumentException("请输入有效的签到 source（1～9999）");
        int value;
        try { value=Integer.parseInt(raw.trim()); } catch(NumberFormatException e) { throw new IllegalArgumentException("签到 source 须为整数"); }
        if(value<1||value>9999) throw new IllegalArgumentException("签到 source 须在 1 到 9999 之间");
        return value;
    }
    static int customSource(SharedPreferences prefs) {
        if(prefs==null) return DEFAULT_SOURCE;
        int saved=prefs.getInt(CUSTOM_SOURCE_KEY,DEFAULT_SOURCE);
        return saved>=1&&saved<=9999?saved:DEFAULT_SOURCE;
    }
    static void setCustomSource(SharedPreferences prefs,int value) {
        if(value<1||value>9999) throw new IllegalArgumentException("签到 source 须在 1 到 9999 之间");
        prefs.edit().putInt(CUSTOM_SOURCE_KEY,value).apply();
    }
    static void resetCustomSource(SharedPreferences prefs) { prefs.edit().remove(CUSTOM_SOURCE_KEY).apply(); }
    static int effectiveSource(SharedPreferences prefs) { return privileged(prefs)?PRIVILEGED_SOURCE:customSource(prefs); }
    static String summary(SharedPreferences prefs) {
        int src=effectiveSource(prefs);
        String base=privileged(prefs)?"特权签到（source="+PRIVILEGED_SOURCE+"）":src==DEFAULT_SOURCE?"默认 source="+DEFAULT_SOURCE:"自定义 source="+src;
        return skipConfirm(prefs)?base+" · 免二次确认":base;
    }
}
