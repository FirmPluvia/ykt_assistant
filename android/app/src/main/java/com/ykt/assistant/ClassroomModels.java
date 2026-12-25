package com.ykt.assistant;

import org.json.JSONArray;
import org.json.JSONObject;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Strongly-typed immutable protocol DTOs replacing ad-hoc JSONObject string lookups across layers. */
final class ClassroomModels {
    private ClassroomModels() {}

    static final class PresentationSummary {
        final String presentationId;
        final String title;
        final int totalCount;
        final JSONObject raw;

        PresentationSummary(String presentationId,String title,int totalCount,JSONObject raw) {
            this.presentationId=presentationId==null?"":presentationId.trim();
            this.title=title==null||title.trim().isEmpty()?"课堂课件":title.trim();
            this.totalCount=Math.max(0,totalCount);
            this.raw=raw;
        }

        static PresentationSummary fromJson(JSONObject obj,int index) {
            if(obj==null) return null;
            String id=obj.optString("presentationId","").trim();
            if(id.isEmpty()) id=obj.optString("id","").trim();
            String title=ActivityFeed.label(obj,"title","课件 "+(index+1));
            int count=obj.optInt("totalCount",0);
            return new PresentationSummary(id,title,count,obj);
        }

        static List<PresentationSummary> listFrom(JSONArray array) {
            if(array==null||array.length()==0) return Collections.emptyList();
            List<PresentationSummary> out=new ArrayList<>(array.length());
            for(int i=0;i<array.length();i++) {
                PresentationSummary item=fromJson(array.optJSONObject(i),i);
                if(item!=null) out.add(item);
            }
            return Collections.unmodifiableList(out);
        }
    }

    static final class AccountProfile {
        final String userId;
        final String name;
        final String school;
        final JSONObject raw;

        AccountProfile(String userId,String name,String school,JSONObject raw) {
            this.userId=userId==null?"":userId.trim();
            this.name=name==null||name.trim().isEmpty()?"同学":name.trim();
            this.school=school==null||school.trim().isEmpty()?"雨课堂账号":school.trim();
            this.raw=raw;
        }

        static AccountProfile fromJson(JSONObject obj) {
            if(obj==null) return null;
            return new AccountProfile(
                obj.optString("user_id",""),
                obj.optString("name","同学"),
                obj.optString("school","雨课堂账号"),
                obj
            );
        }
    }
}
