package com.ykt.assistant;

import android.content.SharedPreferences;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=28)
public class CheckinSettingsTest {
    private SharedPreferences prefs;
    @Before public void setup() { prefs=RuntimeEnvironment.getApplication().getSharedPreferences("checkin-settings-test",0); prefs.edit().clear().commit(); }
    @Test public void defaultsAreConservativeAndStandardSource() {
        assertFalse(CheckinSettings.skipConfirm(prefs));
        assertFalse(CheckinSettings.privileged(prefs));
        assertEquals(21,CheckinSettings.customSource(prefs));
        assertEquals(21,CheckinSettings.effectiveSource(prefs));
        assertEquals("默认 source=21",CheckinSettings.summary(prefs));
    }
    @Test public void privilegedOverridesCustomSourceWithoutLosingSavedValue() {
        CheckinSettings.setCustomSource(prefs,42);
        assertEquals(42,CheckinSettings.effectiveSource(prefs));
        CheckinSettings.setPrivileged(prefs,true);
        assertEquals(91,CheckinSettings.effectiveSource(prefs));
        assertEquals(42,CheckinSettings.customSource(prefs));
        assertTrue(CheckinSettings.summary(prefs).contains("特权签到"));
        CheckinSettings.setPrivileged(prefs,false);
        assertEquals(42,CheckinSettings.effectiveSource(prefs));
    }
    @Test public void parseSourceValidatesBoundsAndSkipConfirmPersists() {
        assertEquals(1,CheckinSettings.parseSource(" 1 "));
        assertEquals(9999,CheckinSettings.parseSource("9999"));
        for(String bad:new String[]{"","0","-1","10000","abc","21.5"}) try { CheckinSettings.parseSource(bad); fail(); } catch(IllegalArgumentException expected) {}
        CheckinSettings.setSkipConfirm(prefs,true);
        assertTrue(CheckinSettings.skipConfirm(prefs));
        assertTrue(CheckinSettings.summary(prefs).contains("免二次确认"));
    }
}
