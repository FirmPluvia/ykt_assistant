package com.ykt.assistant;

import android.app.Activity;
import android.content.Context;
import android.widget.EditText;
import android.widget.LinearLayout;
import org.json.JSONArray;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=28)
public class Phase3ControllersTest {

    @Test public void feedFilterExtractsSortedUniqueCoursesByType() throws Exception {
        JSONArray rows=new JSONArray()
            .put(RainApi.object("coursewareType",14,"coursewareId","101","courseName","高等数学","coursewareTitle","第一讲","createTime",3000L))
            .put(RainApi.object("coursewareType",14,"coursewareId","102","courseName","大学物理","coursewareTitle","第二讲","createTime",2500L))
            .put(RainApi.object("coursewareType",5,"id","hw1","courseName","线性代数","coursewareTitle","课后作业","createTime",2000L))
            .put(RainApi.object("coursewareType",14,"coursewareId","103","courseName","高等数学","coursewareTitle","第三讲","createTime",1500L));
        List<ActivityFeed.Entry> entries=ActivityFeed.from(rows).entries;

        Map<String,String> all=FeedFilterController.courseNames(entries,0);
        assertEquals(3,all.size());
        assertTrue(all.containsKey("高等数学"));
        assertTrue(all.containsKey("大学物理"));
        assertTrue(all.containsKey("线性代数"));

        Map<String,String> lessonsOnly=FeedFilterController.courseNames(entries,14);
        assertEquals(2,lessonsOnly.size());
        assertFalse(lessonsOnly.containsKey("线性代数"));

        Map<String,String> homeworkOnly=FeedFilterController.courseNames(entries,5);
        assertEquals(1,homeworkOnly.size());
        assertTrue(homeworkOnly.containsKey("线性代数"));

        assertEquals("选择课程 · 全部课程",FeedFilterController.courseLabel(""));
        assertEquals("选择课程 · 高等数学",FeedFilterController.courseLabel("高等数学"));
    }

    @Test public void historyExercisePlainTextStripsHtmlAndNullSafely() {
        assertEquals("",HistoryExerciseController.plainText(null));
        assertEquals("求极限值",HistoryExerciseController.plainText("<p><b>求极限值</b></p>"));
        assertEquals("A & B",HistoryExerciseController.plainText("A &amp; B"));
    }

    @Test public void taskControllerValidatesNumbersAndFormatsAccountLabel() throws Exception {
        Context context=RuntimeEnvironment.getApplication();
        EditText field=new EditText(context);
        field.setText("30");
        assertEquals(30,TaskController.taskNumber(field,300,"轮询间隔"));

        field.setText("0");
        assertEquals(0,TaskController.taskNumber(field,60,"等待秒数"));

        field.setText("301");
        try {
            TaskController.taskNumber(field,300,"轮询间隔");
            fail("expected IllegalArgumentException");
        } catch(IllegalArgumentException expected) {
            assertTrue(expected.getMessage().contains("0～300"));
        }

        field.setText("abc");
        try {
            TaskController.taskNumber(field,300,"轮询间隔");
            fail("expected IllegalArgumentException");
        } catch(IllegalArgumentException expected) {
            assertTrue(expected.getMessage().contains("整数"));
        }

        AccountStore.Account account=new AccountStore.Account("0:u1",RainApi.object("service",0,"uid","u1","name","测试同学"));
        assertEquals("测试同学 · "+RainApi.SERVICES[0],TaskController.taskAccountLabel(account));
    }

    @Test public void uiKitCompactCardAndDetailLineRenderExpectedHierarchy() {
        Activity activity=Robolectric.buildActivity(MainActivity.class).create().get();
        try {
            LinearLayout card=UiKit.compactCard(activity);
            assertNotNull(card.getBackground());
            UiKit.detailLine(activity,card,"我的答案","A");
            UiKit.detailLine(activity,card,"正确答案","A");
            // Each detailLine adds 1 row + 1 gap view
            assertEquals(4,card.getChildCount());
        } finally {
            activity.finish();
        }
    }
}
