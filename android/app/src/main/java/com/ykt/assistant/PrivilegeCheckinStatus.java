package com.ykt.assistant;

import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import org.json.JSONObject;
import java.io.IOException;
import java.util.concurrent.TimeUnit;

/** Client and model for the public privilege check-in status endpoint. */
final class PrivilegeCheckinStatus {
    static final String STATUS_URL="https://ykt-privilege-checkin.bystarx.com/api/status";
    static final String UNAVAILABLE_ALERT="特权签到已不可用！";
    static final long CACHE_TTL_MS=5*60*1000L;

    static final class EntryStatus {
        final String name;
        final Boolean available; // true | false | null
        final String status;
        final String updatedAt;

        EntryStatus(String name,Boolean available,String status,String updatedAt) {
            this.name=name;
            this.available=available;
            this.status=status;
            this.updatedAt=updatedAt;
        }
    }

    static final class Snapshot {
        final Boolean available; // true | false | null
        final String status;
        final String updatedAt;
        final EntryStatus task1;
        final EntryStatus task2;
        final long fetchedAtMs;

        Snapshot(Boolean available,String status,String updatedAt,EntryStatus task1,EntryStatus task2,long fetchedAtMs) {
            this.available=available;
            this.status=status;
            this.updatedAt=updatedAt;
            this.task1=task1;
            this.task2=task2;
            this.fetchedAtMs=fetchedAtMs;
        }

        /** Strict check: only explicit false on task1 triggers the unavailable alert (null is unknown/error). */
        boolean isTask1Unavailable() {
            return task1!=null&&Boolean.FALSE.equals(task1.available);
        }

        boolean isFresh(long nowMs) {
            return fetchedAtMs>0&&(nowMs-fetchedAtMs)<CACHE_TTL_MS;
        }
    }

    private static volatile Snapshot cached;
    private static final OkHttpClient CLIENT=new OkHttpClient.Builder()
        .connectTimeout(10,TimeUnit.SECONDS)
        .readTimeout(10,TimeUnit.SECONDS)
        .callTimeout(12,TimeUnit.SECONDS)
        .build();

    private PrivilegeCheckinStatus() {}

    static Snapshot cached() {
        return cached;
    }

    static void cache(Snapshot snapshot) {
        cached=snapshot;
    }

    static void clearCache() {
        cached=null;
    }

    static Snapshot errorSnapshot() {
        return new Snapshot(
            null,
            "服务异常",
            null,
            new EntryStatus("特权入口一",null,"服务异常",null),
            new EntryStatus("特权入口二",null,"服务异常",null),
            0L
        );
    }

    static Snapshot fetch() throws IOException {
        return fetch(STATUS_URL,CLIENT);
    }

    static Snapshot fetch(String url) throws IOException {
        return fetch(url,CLIENT);
    }

    static Snapshot fetch(String url,OkHttpClient client) throws IOException {
        Request request=new Request.Builder()
            .url(url)
            .header("Accept","application/json")
            .header("Cache-Control","no-cache")
            .get()
            .build();
        try(Response response=client.newCall(request).execute()) {
            if(!response.isSuccessful()||response.body()==null) {
                throw new IOException("HTTP "+response.code());
            }
            String body=response.body().string();
            Snapshot snapshot=parse(body,System.currentTimeMillis());
            cached=snapshot;
            return snapshot;
        }
    }

    static Snapshot parse(String rawJson,long fetchedAtMs) throws IOException {
        try {
            JSONObject root=new JSONObject(rawJson==null?"{}":rawJson);
            Boolean available=optNullableBoolean(root,"available");
            String status=optCleanString(root,"status",available==null?"未检测":(available?"可用":"不可用"));
            String updatedAt=optNullableString(root,"updatedAt");
            JSONObject tasks=root.optJSONObject("tasks");
            EntryStatus t1=parseEntry(tasks==null?null:tasks.optJSONObject("task1"),"特权入口一");
            EntryStatus t2=parseEntry(tasks==null?null:tasks.optJSONObject("task2"),"特权入口二");
            return new Snapshot(available,status,updatedAt,t1,t2,fetchedAtMs);
        } catch(Exception e) {
            throw new IOException("特权签到状态解析失败",e);
        }
    }

    private static EntryStatus parseEntry(JSONObject obj,String defaultName) {
        if(obj==null) return new EntryStatus(defaultName,null,"未检测",null);
        String name=optCleanString(obj,"name",defaultName);
        Boolean available=optNullableBoolean(obj,"available");
        String status=optCleanString(obj,"status",available==null?"未检测":(available?"可用":"不可用"));
        String updatedAt=optNullableString(obj,"updatedAt");
        return new EntryStatus(name,available,status,updatedAt);
    }

    private static Boolean optNullableBoolean(JSONObject obj,String key) {
        if(obj==null||!obj.has(key)||obj.isNull(key)) return null;
        Object v=obj.opt(key);
        if(v instanceof Boolean) return (Boolean)v;
        return null;
    }

    private static String optNullableString(JSONObject obj,String key) {
        if(obj==null||!obj.has(key)||obj.isNull(key)) return null;
        String s=obj.optString(key,"").trim();
        return s.isEmpty()||"null".equalsIgnoreCase(s)?null:s;
    }

    private static String optCleanString(JSONObject obj,String key,String fallback) {
        String s=optNullableString(obj,key);
        return s==null?fallback:s;
    }
}
