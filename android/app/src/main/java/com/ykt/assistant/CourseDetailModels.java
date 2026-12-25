package com.ykt.assistant;

import org.json.JSONArray;
import org.json.JSONObject;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Immutable data models and defensive parsers for Rain Classroom course details
 * (classroom metadata, 2D grouped classroom_logs activities, todos, and chapter progress).
 */
final class CourseDetailModels {

    static final class Summary {
        final String courseId;
        final String classroomId;
        final String universityId;
        final String courseName;
        final String classroomName;
        final String teacherName;
        final String courseSign;
        final String skuId;
        final int studentsCount;
        final boolean onLesson;
        final String studySchedule;
        final int doneUnits;
        final int totalUnits;
        final String classEndText;
        final List<ActivityItem> activities;
        final List<TodoItem> todos;
        final List<ChapterItem> chapters;
        final List<String> warnings;

        Summary(String courseId,String classroomId,String universityId,
                String courseName,String classroomName,String teacherName,
                String courseSign,String skuId,int studentsCount,boolean onLesson,
                String studySchedule,int doneUnits,int totalUnits,String classEndText,
                List<ActivityItem> activities,List<TodoItem> todos,
                List<ChapterItem> chapters,List<String> warnings) {
            this.courseId=courseId;
            this.classroomId=classroomId;
            this.universityId=universityId;
            this.courseName=courseName;
            this.classroomName=classroomName;
            this.teacherName=teacherName;
            this.courseSign=courseSign;
            this.skuId=skuId;
            this.studentsCount=studentsCount;
            this.onLesson=onLesson;
            this.studySchedule=studySchedule;
            this.doneUnits=doneUnits;
            this.totalUnits=totalUnits;
            this.classEndText=classEndText;
            this.activities=Collections.unmodifiableList(activities);
            this.todos=Collections.unmodifiableList(todos);
            this.chapters=Collections.unmodifiableList(chapters);
            this.warnings=Collections.unmodifiableList(warnings);
        }

        int progressPercent() {
            if(totalUnits>0) return Math.max(0,Math.min(100,(int)Math.round(doneUnits*100.0/totalUnits)));
            if(studySchedule!=null) {
                String digits=studySchedule.replaceAll("[^0-9.]","");
                if(!digits.isEmpty()) {
                    try { return Math.max(0,Math.min(100,(int)Math.round(Double.parseDouble(digits)))); }
                    catch(Exception ignored) {}
                }
            }
            return -1;
        }
    }

    static final class ActivityItem {
        final String id;
        final String title;
        final int type;
        final String coursewareId;
        final long createTimeMs;

        ActivityItem(String id,String title,int type,String coursewareId,long createTimeMs) {
            this.id=id;
            this.title=title;
            this.type=type;
            this.coursewareId=coursewareId;
            this.createTimeMs=createTimeMs;
        }

        String typeLabel() {
            if(type==14) return "课件/回放";
            if(type==5) return "作业";
            if(type==2) return "公告";
            return "课堂活动";
        }
    }

    static final class TodoItem {
        final String name;
        final int type;
        final String leafId;
        final String leafTypeId;
        final String deadlineText;
        final String deadlineLeft;
        final boolean expired;
        final boolean scored;

        TodoItem(String name,int type,String leafId,String leafTypeId,
                 String deadlineText,String deadlineLeft,boolean expired,boolean scored) {
            this.name=name;
            this.type=type;
            this.leafId=leafId;
            this.leafTypeId=leafTypeId;
            this.deadlineText=deadlineText;
            this.deadlineLeft=deadlineLeft;
            this.expired=expired;
            this.scored=scored;
        }

        String typeLabel() {
            if(type==5) return "作业";
            if(type==8) return "课件/课堂";
            return "待办";
        }
    }

    static final class LeafItem {
        final String id;
        final String name;
        final int leafType;
        final boolean locked;
        final String progressText;
        final boolean completed;

        LeafItem(String id,String name,int leafType,boolean locked,String progressText,boolean completed) {
            this.id=id;
            this.name=name;
            this.leafType=leafType;
            this.locked=locked;
            this.progressText=progressText;
            this.completed=completed;
        }

        String typeLabel() {
            if(leafType==5) return "作业";
            if(leafType==8) return "课件";
            if(leafType==0) return "视频";
            return "学习单元";
        }
    }

    static final class ChapterItem {
        final String name;
        final List<LeafItem> leaves;

        ChapterItem(String name,List<LeafItem> leaves) {
            this.name=name;
            this.leaves=Collections.unmodifiableList(leaves);
        }
    }

    static String optId(JSONObject obj,String... keys) {
        if(obj==null) return "";
        for(String k:keys) {
            if(!obj.has(k)||obj.isNull(k)) continue;
            String v=obj.optString(k,"").trim();
            if(!v.isEmpty()&&!"null".equalsIgnoreCase(v)) return v;
        }
        return "";
    }

    static String extractCourseSign(JSONObject logsResp,JSONObject classroomResp,JSONObject rawCourse) {
        if(logsResp!=null) {
            JSONObject data=logsResp.optJSONObject("data");
            JSONObject course=data==null?null:data.optJSONObject("course");
            String s=optId(course,"sign","course_sign");
            if(!s.isEmpty()) return s;
        }
        if(classroomResp!=null) {
            JSONObject data=classroomResp.optJSONObject("data");
            String s=optId(data,"course_sign","sign");
            if(!s.isEmpty()) return s;
            JSONObject course=data==null?null:data.optJSONObject("course");
            s=optId(course,"sign","course_sign");
            if(!s.isEmpty()) return s;
        }
        return optId(rawCourse,"course_sign","sign");
    }

    /** Flattens the 2D day-grouped classroom_logs.data.activities array (and also accepts 1D arrays). */
    static List<ActivityItem> parseActivities(JSONArray groups) {
        List<ActivityItem> out=new ArrayList<>();
        if(groups==null) return out;
        for(int i=0;i<groups.length();i++) {
            JSONArray day=groups.optJSONArray(i);
            if(day!=null) {
                for(int j=0;j<day.length();j++) addActivity(out,day.optJSONObject(j));
            } else {
                addActivity(out,groups.optJSONObject(i));
            }
        }
        return out;
    }

    private static void addActivity(List<ActivityItem> out,JSONObject o) {
        if(o==null) return;
        long rawTime=o.optLong("create_time",0L);
        long ms=rawTime>0&&rawTime<10_000_000_000L?rawTime*1000L:rawTime;
        String title=optId(o,"title","name","courseware_title");
        if(title.isEmpty()) title="未命名活动";
        out.add(new ActivityItem(
            optId(o,"id","activity_id"),
            title,
            o.optInt("type",-1),
            optId(o,"courseware_id","coursewareId"),
            ms
        ));
    }

    static List<TodoItem> parseTodos(JSONObject todoResp) {
        List<TodoItem> out=new ArrayList<>();
        JSONObject data=todoResp==null?null:todoResp.optJSONObject("data");
        JSONArray arr=data==null?null:data.optJSONArray("result");
        if(arr==null&&data!=null) arr=data.optJSONArray("list");
        if(arr==null) return out;
        for(int i=0;i<arr.length();i++) {
            JSONObject o=arr.optJSONObject(i);
            if(o==null) continue;
            String name=optId(o,"name","title");
            if(name.isEmpty()) name="未命名任务";
            out.add(new TodoItem(
                name,
                o.optInt("type",0),
                optId(o,"leaf_id","leafId"),
                optId(o,"leaf_type_id","leafTypeId"),
                optId(o,"score_deadline","deadline"),
                optId(o,"score_deadline_left","deadline_left"),
                o.optBoolean("is_expired",false),
                o.optBoolean("is_score",false)
            ));
        }
        return out;
    }

    /** Merges course_chapter with mixed-type leaf_schedules (integer status or {status,done,total,score} object). */
    static List<ChapterItem> parseChapters(JSONObject chapterResp,JSONObject scheduleResp) {
        List<ChapterItem> out=new ArrayList<>();
        JSONObject data=chapterResp==null?null:chapterResp.optJSONObject("data");
        JSONArray chapters=data==null?null:data.optJSONArray("course_chapter");
        if(chapters==null) return out;
        JSONObject schedData=scheduleResp==null?null:scheduleResp.optJSONObject("data");
        JSONObject leafSchedules=schedData==null?null:schedData.optJSONObject("leaf_schedules");

        for(int i=0;i<chapters.length();i++) {
            JSONObject ch=chapters.optJSONObject(i);
            if(ch==null) continue;
            String chapterName=optId(ch,"name","title");
            if(chapterName.isEmpty()) chapterName="第 "+(i+1)+" 章";
            List<LeafItem> leaves=new ArrayList<>();
            JSONArray leafArr=ch.optJSONArray("section_leaf_list");
            if(leafArr!=null) {
                for(int j=0;j<leafArr.length();j++) {
                    JSONObject leaf=leafArr.optJSONObject(j);
                    if(leaf==null) continue;
                    String leafId=optId(leaf,"id","leaf_id");
                    String leafName=optId(leaf,"name","title");
                    if(leafName.isEmpty()) leafName="未命名单元";
                    int leafType=leaf.optInt("leaf_type",-1);
                    boolean locked=leaf.optBoolean("is_locked",false);
                    String[] progress=formatLeafProgress(leafSchedules,leafId,locked);
                    leaves.add(new LeafItem(leafId,leafName,leafType,locked,progress[0],"1".equals(progress[1])));
                }
            }
            out.add(new ChapterItem(chapterName,leaves));
        }
        return out;
    }

    private static String[] formatLeafProgress(JSONObject leafSchedules,String leafId,boolean locked) {
        if(locked) return new String[]{"已锁定","0"};
        if(leafSchedules==null||leafId.isEmpty()||!leafSchedules.has(leafId)||leafSchedules.isNull(leafId)) {
            return new String[]{"未开始","0"};
        }
        JSONObject obj=leafSchedules.optJSONObject(leafId);
        if(obj!=null) {
            int done=obj.optInt("done",-1);
            int total=obj.optInt("total",-1);
            int status=obj.optInt("status",0);
            if(total>0&&done>=0) {
                boolean finished=done>=total||status==1;
                return new String[]{finished?"已完成 ("+done+"/"+total+")":done+"/"+total,finished?"1":"0"};
            }
            if(status==1) return new String[]{"已完成","1"};
            if(status>0) return new String[]{"进行中","0"};
            return new String[]{"未开始","0"};
        }
        double raw=leafSchedules.optDouble(leafId,0.0);
        if(raw>=1.0) return new String[]{"已完成","1"};
        if(raw>0.0) return new String[]{Math.round(raw*100)+"%","0"};
        return new String[]{"未开始","0"};
    }

    static Summary buildSummary(JSONObject rawCourse,boolean onLesson,
                                JSONObject classroomResp,JSONObject logsResp,
                                JSONObject todoResp,JSONObject chapterResp,
                                JSONObject scheduleResp,List<String> warnings) {
        JSONObject clsData=classroomResp==null?null:classroomResp.optJSONObject("data");
        JSONObject logsData=logsResp==null?null:logsResp.optJSONObject("data");
        JSONObject schedData=scheduleResp==null?null:scheduleResp.optJSONObject("data");

        String courseId=optId(rawCourse,"course_id","courseId");
        if(courseId.isEmpty()) courseId=optId(clsData,"course_id","courseId");
        String classroomId=optId(rawCourse,"classroom_id","classroomId");
        if(classroomId.isEmpty()) classroomId=optId(clsData,"classroom_id","id");
        String universityId=optId(rawCourse,"uv_id","university_id");
        if(universityId.isEmpty()) universityId=optId(clsData,"uv_id","university_id");

        String courseName=optId(rawCourse,"course_name","name");
        if(courseName.isEmpty()) courseName=optId(clsData,"course_name","name");
        if(courseName.isEmpty()) courseName="未命名课程";

        String classroomName=optId(clsData,"name","classroom_name");
        if(classroomName.isEmpty()) classroomName=optId(rawCourse,"classroom_name","classroomName");

        String teacherName="";
        JSONObject teacher=rawCourse==null?null:rawCourse.optJSONObject("teacher");
        if(teacher!=null) teacherName=optId(teacher,"name");
        if(teacherName.isEmpty()&&clsData!=null) {
            JSONObject clsTeacher=clsData.optJSONObject("teacher");
            if(clsTeacher!=null) teacherName=optId(clsTeacher,"name");
            if(teacherName.isEmpty()) teacherName=optId(clsData,"teacher_name");
        }

        String courseSign=extractCourseSign(logsResp,classroomResp,rawCourse);
        String skuId=optId(clsData,"sku_id","skuId");
        if(skuId.isEmpty()) skuId=optId(rawCourse,"sku_id","skuId");

        int studentsCount=clsData==null?0:clsData.optInt("students_count",clsData.optInt("student_count",0));
        String classEndText=optId(clsData,"class_end_text","end_time_str","class_end");
        String studySchedule=optId(schedData,"study_schedule","schedule");
        int doneUnits=schedData==null?0:schedData.optInt("user_final_unit_count",0);
        int totalUnits=schedData==null?0:schedData.optInt("total_unit_count",0);

        List<ActivityItem> activities=parseActivities(logsData==null?null:logsData.optJSONArray("activities"));
        List<TodoItem> todos=parseTodos(todoResp);
        List<ChapterItem> chapters=parseChapters(chapterResp,scheduleResp);

        return new Summary(
            courseId,classroomId,universityId,
            courseName,classroomName,teacherName,
            courseSign,skuId,studentsCount,onLesson,
            studySchedule,doneUnits,totalUnits,classEndText,
            activities,todos,chapters,
            warnings==null?Collections.emptyList():new ArrayList<>(warnings)
        );
    }
}
