package com.ykt.assistant;

import android.app.Activity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;
import okhttp3.mockwebserver.Dispatcher;
import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.MockWebServer;
import okhttp3.mockwebserver.RecordedRequest;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=28)
public class CourseDetailTest {

    @Test public void modelsFlatten2dActivitiesAndParseNestedChaptersWithoutLoss() throws Exception {
        JSONArray activities2d=new JSONArray()
            .put(new JSONArray().put(RainApi.object("id","a1","title","第一讲极限","type",14,"courseware_id","cw1","create_time",1767225600L)))
            .put(new JSONArray().put(RainApi.object("id","a2","title","第一章作业","type",5,"courseware_id","hw1","create_time",1767312000L)));
        List<CourseDetailModels.ActivityItem> acts=CourseDetailModels.parseActivities(activities2d);
        assertEquals(2,acts.size());
        assertEquals("课件/回放",acts.get(0).typeLabel());
        assertEquals(1767225600000L,acts.get(0).createTimeMs);
        assertEquals("作业",acts.get(1).typeLabel());

        JSONObject chapterResp=RainApi.object("data",RainApi.object("course_chapter",new JSONArray()
            .put(RainApi.object("name","第一章 函数与极限","section_leaf_list",new JSONArray()
                .put(RainApi.object("id","l1","name","导学视频","leaf_type",0,"is_locked",false))
                .put(RainApi.object("name","1.2 节分组","leaf_list",new JSONArray()
                    .put(RainApi.object("id","l2","name","随堂课件","leaf_type",8,"is_locked",false))
                    .put(RainApi.object("id","l3","name","课后作业","leaf_type",5,"is_locked",true))))))
            .put(RainApi.object("name","第二章 导数与微分","section_list",new JSONArray()
                .put(RainApi.object("name","2.1 导数概念","leaf_list",new JSONArray()
                    .put(RainApi.object("id","l4","name","概念讲解","leaf_type",0,"is_locked",false))))))
        ));
        JSONObject scheduleResp=RainApi.object("data",RainApi.object(
            "study_schedule","34%",
            "user_final_unit_count",12,
            "total_unit_count",35,
            "leaf_schedules",RainApi.object(
                "l1",1,
                "l2",RainApi.object("status",0,"done",7,"total",9)
            )
        ));
        List<CourseDetailModels.ChapterItem> chapters=CourseDetailModels.parseChapters(chapterResp,scheduleResp);
        assertEquals(2,chapters.size());
        assertEquals(3,chapters.get(0).leaves.size());
        assertEquals("已完成",chapters.get(0).leaves.get(0).progressText);
        assertTrue(chapters.get(0).leaves.get(0).completed);
        assertEquals("7/9",chapters.get(0).leaves.get(1).progressText);
        assertFalse(chapters.get(0).leaves.get(1).completed);
        assertEquals("已锁定",chapters.get(0).leaves.get(2).progressText);
        assertEquals(1,chapters.get(1).leaves.size());
        assertEquals("1.2 节分组 · 随堂课件",chapters.get(0).leaves.get(1).name);
        assertEquals("2.1 导数概念 · 概念讲解",chapters.get(1).leaves.get(0).name);
    }

    @Test public void dateFormatterAndClassroomNameResolutionHandleTimestampsAndDuplicates() throws Exception {
        String secFormatted=CourseDetailModels.formatDateValue("1798675200");
        assertTrue(secFormatted.matches("^\\d{4}年\\d{2}月\\d{2}日$"));
        String msFormatted=CourseDetailModels.formatDateValue("1798675200000");
        assertEquals(secFormatted,msFormatted);
        assertEquals("2027年01月31日",CourseDetailModels.formatDateValue("2027-01-31T08:00:00Z"));
        assertEquals("",CourseDetailModels.formatDateValue("0"));

        JSONObject clsData=RainApi.object(
            "name","高等数学",
            "classroom_name","2026秋高数一班",
            "end_time",1798675200L
        );
        JSONObject rawCourse=RainApi.object("course_name","高等数学");
        assertEquals("2026秋高数一班",CourseDetailModels.resolveClassroomName(rawCourse,clsData,"高等数学"));
        assertTrue(CourseDetailModels.extractEndTime(clsData,rawCourse).matches("^\\d{4}年\\d{2}月\\d{2}日$"));

        JSONObject nestedClsData=RainApi.object(
            "name","高等数学",
            "classroom",RainApi.object("name","高数二班")
        );
        assertEquals("高数二班",CourseDetailModels.resolveClassroomName(rawCourse,nestedClsData,"高等数学"));
    }

    @Test public void rainApiCourseDetailUsesClassroomIdForChapterAndDegradesGracefullyOnPartialError() throws Exception {
        List<RecordedRequest> captured=new CopyOnWriteArrayList<>();
        try(MockWebServer server=new MockWebServer()) {
            server.setDispatcher(new Dispatcher() {
                @Override public MockResponse dispatch(RecordedRequest req) {
                    captured.add(req);
                    String path=req.getRequestUrl().encodedPath();
                    if(path.equals("/v2/api/web/classrooms/cls-99")) {
                        return json("{\"code\":0,\"data\":{\"name\":\"高等数学\",\"classroom_name\":\"高数一班\",\"course_sign\":\"fallback-sign\",\"students_count\":86,\"uv_id\":\"uv-7\",\"end_time\":1801353600}}");
                    }
                    if(path.equals("/v2/api/web/logs/learn/cls-99")) {
                        return json("{\"code\":0,\"data\":{\"course\":{\"sign\":\"logs-sign\"},\"activities\":[[{\"id\":\"a1\",\"title\":\"第一次课\",\"type\":14,\"create_time\":1767225600}]]}}");
                    }
                    if(path.equals("/v2/api/web/classrooms/cls-99/todo_list")) {
                        return new MockResponse().setResponseCode(500);
                    }
                    if(path.equals("/mooc-api/v1/lms/learn/course/chapter")) {
                        if(!"cls-99".equals(req.getRequestUrl().queryParameter("cid"))||!"logs-sign".equals(req.getRequestUrl().queryParameter("sign"))) {
                            return new MockResponse().setResponseCode(400);
                        }
                        return json("{\"code\":0,\"data\":{\"course_chapter\":[{\"name\":\"第一章\",\"section_leaf_list\":[{\"id\":\"lf1\",\"name\":\"绪论\",\"leaf_type\":8}]}]}}");
                    }
                    if(path.equals("/mooc-api/v1/lms/learn/course/schedule")) {
                        return json("{\"code\":0,\"data\":{\"study_schedule\":\"50%\",\"user_final_unit_count\":1,\"total_unit_count\":2,\"leaf_schedules\":{\"lf1\":1}}}");
                    }
                    return new MockResponse().setResponseCode(404);
                }
            });
            server.start();
            RainApi api=new RainApi(server.url("/"),new RainApiTest.Store());
            JSONObject rawCourse=RainApi.object("course_id","c-1","classroom_id","cls-99","course_name","高等数学","teacher",RainApi.object("name","张老师"));
            CourseDetailModels.Summary summary=api.courseDetail(rawCourse,true);

            assertEquals("高等数学",summary.courseName);
            assertEquals("高数一班",summary.classroomName);
            assertEquals("张老师",summary.teacherName);
            assertEquals("logs-sign",summary.courseSign);
            assertEquals(86,summary.studentsCount);
            assertEquals(50,summary.progressPercent());
            assertTrue(summary.classEndText.matches("^\\d{4}年\\d{2}月\\d{2}日$"));
            assertEquals(1,summary.activities.size());
            assertEquals(1,summary.chapters.size());
            assertEquals("已完成",summary.chapters.get(0).leaves.get(0).progressText);
            assertEquals(Collections.singletonList("待办任务"),summary.warnings);

            boolean verifiedHeader=false;
            for(RecordedRequest r:captured) {
                if("/mooc-api/v1/lms/learn/course/chapter".equals(r.getRequestUrl().encodedPath())) {
                    assertEquals("web",r.getHeader("X-Client"));
                    assertEquals("cls-99",r.getHeader("classroom-id"));
                    assertEquals("uv-7",r.getHeader("uv-id"));
                    verifiedHeader=true;
                }
            }
            assertTrue(verifiedHeader);
            api.close();
        }
    }

    @Test public void controllerRendersFullSecondLevelPageWithoutTruncationOrCards() throws Exception {
        Activity activity=Robolectric.buildActivity(Activity.class).create().get();
        LinearLayout content=UiKit.column(activity);
        AtomicBoolean closed=new AtomicBoolean(false);
        CourseDetailController controller=new CourseDetailController(new CourseDetailController.Host() {
            @Override public Activity activity() { return activity; }
            @Override public RainApi api() { return null; }
            @Override public int accountEpoch() { return 0; }
            @Override public void addBackLink(String label,Runnable action) {
                TextView back=UiKit.text(activity,"← "+label,14,UiKit.GREEN,true);
                back.setOnClickListener(v -> action.run());
                content.addView(back);
            }
            @Override public void onOpenCourseDetail(CourseCatalog.Entry entry) {}
            @Override public void onCloseCourseDetail() { closed.set(true); }
            @Override public void onCourseDetailUpdated() {}
            @Override public void onEnterLiveClass(CourseCatalog.Entry entry) {}
            @Override public void toast(String message) {}
            @Override public String error(Exception e) { return e.getMessage(); }
            @Override public <T> void runBackground(CourseDetailController.Task<T> task,CourseDetailController.Done<T> done,CourseDetailController.Fail fail) {}
        });

        List<CourseDetailModels.ChapterItem> manyChapters=new ArrayList<>();
        for(int i=1;i<=15;i++) {
            List<CourseDetailModels.LeafItem> leaves=new ArrayList<>();
            int leafCount=(i==1)?10:1;
            for(int j=1;j<=leafCount;j++) {
                leaves.add(new CourseDetailModels.LeafItem("lf-"+i+"-"+j,"单元 "+i+"-"+j,8,false,"已完成",true));
            }
            manyChapters.add(new CourseDetailModels.ChapterItem("第"+i+"章",leaves));
        }

        CourseDetailModels.Summary summary=new CourseDetailModels.Summary(
            "c1","cls-99","uv-7","高等数学","高数一班","张老师","sign-1","sku-1",86,false,
            "34%",12,35,"2027年01月31日",
            Collections.singletonList(new CourseDetailModels.ActivityItem("a1","第一讲极限",14,"cw1",1767225600000L)),
            Collections.singletonList(new CourseDetailModels.TodoItem("课后习题一",5,"l1","t1","2026年12月30日","剩3天",false,true)),
            manyChapters,
            Collections.emptyList()
        );
        CourseCatalog.Entry entry=new CourseCatalog.Entry(RainApi.object("course_id","c1","classroom_id","cls-99","course_name","高等数学"),null);
        controller.renderPage(content,entry,summary,false,null);

        View backView=findText(content,"← 返回课堂");
        assertNotNull(backView);
        backView.performClick();
        assertTrue(closed.get());

        assertNotNull(findText(content,"高数一班"));
        assertNotNull(findText(content,"86 人"));
        assertNotNull(findText(content,"2027年01月31日"));
        assertNotNull(findText(content,"34% · 12/35 单元"));
        assertNotNull(findText(content,"课后习题一"));
        assertNotNull(findText(content,"第一讲极限"));
        // Verify all 15 chapters and all 10 leaves of chapter 1 are rendered without truncation
        assertNotNull(findText(content,"第15章"));
        assertNotNull(findText(content,"课件 · 单元 1-10"));
    }

    private static MockResponse json(String body) {
        return new MockResponse().setHeader("Content-Type","application/json").setBody(body);
    }

    private static View findText(View root,String target) {
        if(root instanceof TextView&&target.equals(((TextView)root).getText().toString())) return root;
        if(root instanceof ViewGroup) {
            ViewGroup g=(ViewGroup)root;
            for(int i=0;i<g.getChildCount();i++) {
                View hit=findText(g.getChildAt(i),target);
                if(hit!=null) return hit;
            }
        }
        return null;
    }
}
