package com.ykt.assistant;

import android.app.Activity;
import android.widget.LinearLayout;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=28)
public class Phase5ControllersTest {

    @Test public void feedViewRendererAttendanceHelpersAndSlideCacheKeyWorkAsExpected() throws Exception {
        CourseCatalog liveCatalog=CourseCatalog.from(RainApi.object(
            "courses",new JSONArray().put(RainApi.object("course_id","c1","course_name","高等数学")),
            "live",new JSONArray().put(RainApi.object("courseId","c1","lessonId","L-live"))
        ));
        assertEquals("待确认",FeedViewRenderer.activityAttendance(liveCatalog,"L-live",null));
        assertEquals("查询中",FeedViewRenderer.activityAttendance(liveCatalog,"L-other",null));
        assertEquals(UiKit.GREEN,FeedViewRenderer.attendanceColor("已签到"));
        assertEquals(UiKit.ATTENDANCE_WARNING,FeedViewRenderer.attendanceColor("缺勤"));
        assertEquals(UiKit.MUTED,FeedViewRenderer.attendanceColor("待确认"));

        JSONObject deck=RainApi.object("id","deck-9","version","v2");
        assertEquals("deck-9:v2:4",SlideReaderController.slideCacheKey(deck,4));
    }

    @Test public void uiKitPillBuildsCenteredBadge() {
        Activity activity=Robolectric.buildActivity(Activity.class).create().get();
        android.widget.TextView pill=UiKit.pill(activity,"已签到",UiKit.GREEN,UiKit.PALE);
        assertEquals("已签到",pill.getText().toString());
        assertNotNull(pill.getBackground());
        LinearLayout container=UiKit.column(activity);
        container.addView(pill);
        assertEquals(1,container.getChildCount());
    }
}
