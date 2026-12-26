package com.ykt.assistant;

import android.content.SharedPreferences;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=28)
public class CheckinSettingsTest {
    @Test public void defaultsAreBothEnabledAndCanBeToggledWithoutCustomSource() {
        SharedPreferences prefs=RuntimeEnvironment.getApplication().getSharedPreferences("checkin_test_1",0);
        prefs.edit().clear().commit();
        assertTrue(CheckinSettings.skipConfirm(prefs));
        assertTrue(CheckinSettings.privileged(prefs));
        assertEquals(91,CheckinSettings.effectiveSource(prefs));
        assertEquals("特权签到 · 免二次确认",CheckinSettings.summary(prefs));
        assertFalse(CheckinSettings.summary(prefs).contains("（"));
        assertFalse(CheckinSettings.summary(prefs).contains("("));

        CheckinSettings.setPrivileged(prefs,false);
        assertEquals(21,CheckinSettings.effectiveSource(prefs));
        assertEquals("普通签到 · 免二次确认",CheckinSettings.summary(prefs));

        CheckinSettings.setSkipConfirm(prefs,false);
        assertFalse(CheckinSettings.skipConfirm(prefs));
        assertEquals("普通签到",CheckinSettings.summary(prefs));

        CheckinSettings.setPrivileged(prefs,true);
        assertEquals(91,CheckinSettings.effectiveSource(prefs));
        assertEquals("特权签到",CheckinSettings.summary(prefs));
    }
}
