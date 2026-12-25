package com.ykt.assistant;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;
import java.util.List;

import static org.junit.Assert.*;

public class ClassroomModelsTest {
    @Test public void presentationSummaryParsesBothPresentationIdAndLegacyId() throws Exception {
        JSONArray arr=new JSONArray()
            .put(RainApi.object("presentationId","P100","title","第一讲","totalCount",18))
            .put(RainApi.object("id","P200","title","","totalCount",-3));
        List<ClassroomModels.PresentationSummary> list=ClassroomModels.PresentationSummary.listFrom(arr);
        assertEquals(2,list.size());
        assertEquals("P100",list.get(0).presentationId);
        assertEquals("第一讲",list.get(0).title);
        assertEquals(18,list.get(0).totalCount);
        assertEquals("P200",list.get(1).presentationId);
        assertEquals("课件 2",list.get(1).title);
        assertEquals(0,list.get(1).totalCount);
    }

    @Test public void lessonReportExposesTypedPresentationList() throws Exception {
        JSONObject detail=RainApi.object("presentation",new JSONArray()
            .put(RainApi.object("presentationId","deck-1","title","导数","totalCount",12)));
        LessonReport report=new LessonReport("lesson-1",null,detail,null,null);
        List<ClassroomModels.PresentationSummary> decks=report.presentationList();
        assertEquals(1,decks.size());
        assertEquals("deck-1",decks.get(0).presentationId);
        assertEquals("导数",decks.get(0).title);
        assertEquals(12,decks.get(0).totalCount);
    }

    @Test public void accountProfileAppliesCleanDefaults() throws Exception {
        ClassroomModels.AccountProfile profile=ClassroomModels.AccountProfile.fromJson(
            RainApi.object("user_id","u42","name","  ","school","")
        );
        assertNotNull(profile);
        assertEquals("u42",profile.userId);
        assertEquals("同学",profile.name);
        assertEquals("雨课堂账号",profile.school);
    }
}
