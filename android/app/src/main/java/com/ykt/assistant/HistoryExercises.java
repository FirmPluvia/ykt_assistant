package com.ykt.assistant;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;

/** References from the current student's classroom report and released review timeline. */
final class HistoryExercises {
    final String lesson;
    final String identity;
    final List<Entry> entries;
    final String partialError;

    private HistoryExercises(String lesson,String identity,List<Entry> entries,String partialError) {
        this.lesson=lesson;
        this.identity=identity;
        this.entries=Collections.unmodifiableList(entries);
        this.partialError=partialError;
    }

    static final class Entry {
        final String id;
        final JSONObject content;
        Entry(String id,JSONObject content) { this.id=id; this.content=content; }
        String title(int index) {
            String body=content.optString("body","").trim();
            return body.isEmpty()?"第 "+index+" 题":body;
        }
    }

    static HistoryExercises from(String lesson,JSONObject detail,JSONObject review,String partialError) {
        JSONObject attendance=detail==null?null:detail.optJSONObject("detail");
        String identity=LessonQuiz.id(attendance,"identityId");
        JSONObject problems=detail==null?null:detail.optJSONObject("problem");
        JSONArray responses=problems==null?null:problems.optJSONArray("studentList");
        JSONArray timeline=review==null?null:review.optJSONArray("timelineList");
        LinkedHashMap<String,Entry> ordered=new LinkedHashMap<>();
        // The timeline gives the order in which the teacher released the exercises.
        if(timeline!=null)for(int i=0;i<timeline.length();i++){
            JSONObject row=timeline.optJSONObject(i);
            if(row==null||(!row.optBoolean("sendProblem")&&!"problem".equals(row.optString("type"))))continue;
            add(ordered,row);
        }
        if(responses!=null)for(int i=0;i<responses.length();i++){
            JSONObject row=responses.optJSONObject(i);
            if(row!=null)add(ordered,row);
        }
        return new HistoryExercises(lesson,identity,new ArrayList<>(ordered.values()),partialError);
    }

    private static void add(LinkedHashMap<String,Entry> ordered,JSONObject row) {
        JSONObject content=row.optJSONObject("content");
        if(content==null)content=row.optJSONObject("problem");
        if(content==null)content=row;
        String id=LessonQuiz.id(content,"problemId");
        if(id.isEmpty())id=LessonQuiz.id(row,"problemId");
        if(id.isEmpty())id=LessonQuiz.id(row,"prob");
        if(id.isEmpty())return;
        Entry previous=ordered.get(id);
        if(previous==null||previous.content.optString("body","").isEmpty()&&!content.optString("body","").isEmpty()){
            ordered.put(id,new Entry(id,content));
        }
    }

    static String answer(Object value) {
        if(value==null||value==JSONObject.NULL)return "";
        if(value instanceof JSONArray){
            JSONArray items=(JSONArray)value;
            List<String> parts=new ArrayList<>();
            for(int i=0;i<items.length();i++){
                String part=answer(items.opt(i));
                if(!part.isEmpty())parts.add(part);
            }
            return String.join("、",parts);
        }
        if(value instanceof JSONObject){
            JSONObject item=(JSONObject)value;
            for(String key:new String[]{"text","value","answer","content"}){
                Object field=item.opt(key);
                if(field instanceof String||field instanceof Number){
                    String part=answer(field);
                    if(!part.isEmpty())return part;
                }
            }
            return "";
        }
        return value instanceof String||value instanceof Number?String.valueOf(value).trim():"";
    }
}
