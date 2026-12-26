package com.ykt.assistant;

import android.content.Context;
import android.content.SharedPreferences;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import okhttp3.HttpUrl;
import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;
import org.json.JSONArray;
import org.json.JSONObject;

/** Dedicated transport for a user-selected task server. */
final class YktTasks {
    private static final String ALIAS="rain.assistant.task-token.v1";
    private static final MediaType JSON=MediaType.get("application/json");
    private static final OkHttpClient HTTP=HttpRuntime.newClientBuilder().followRedirects(false).followSslRedirects(false)
        .retryOnConnectionFailure(false).callTimeout(50,java.util.concurrent.TimeUnit.SECONDS).build();
    private final HttpUrl origin;
    private final String token;
    private final java.util.Map<String,JSONObject> demo;

    YktTasks(String address,String token) {
        HttpUrl url=HttpUrl.parse(address.trim());
        if(url==null||!url.isHttps()||!url.username().isEmpty()||!url.password().isEmpty()
            ||url.query()!=null||url.fragment()!=null||!"/".equals(url.encodedPath()))
            throw new IllegalArgumentException("请输入服务器 HTTPS 根地址，例如 https://tasks.example.com");
        if(!token.matches("[!-~]{32,500}"))throw new IllegalArgumentException("请输入至少 32 个字符的访问令牌");
        origin=url;
        this.token=token;
        demo=null;
    }

    private YktTasks(java.util.Map<String,JSONObject> demo){this.demo=demo;origin=null;token=null;}
    static YktTasks offline(java.util.Map<String,JSONObject> demo){return new YktTasks(demo);}
    String label(){return demo==null?origin.toString():"离线演示服务器";}

    JSONObject config() throws Exception {
        JSONObject response=demo==null?request("GET","v1/config",null):
            RainApi.object("limits",RainApi.object("nodes",35,"coursesPerNode",10,"accountsPerTask",10,
                "maxIntervalSeconds",3600,"maxWaitSeconds",3600,"minutesBeforeOrAfter",720),"checkIntervalSeconds",15);
        JSONObject limits=response.getJSONObject("limits");
        for(String field:new String[]{"nodes","coursesPerNode","accountsPerTask","maxIntervalSeconds","maxWaitSeconds","minutesBeforeOrAfter"})
            if(limits.getInt(field)<=0)throw new IOException("服务器返回的任务上限无效");
        return response;
    }

    JSONArray list() throws Exception {
        if(demo==null)return request("GET","v1/tasks",null).getJSONArray("items");
        synchronized(demo){return new JSONArray(demo.values());}
    }

    void save(JSONObject task) throws Exception {
        if(demo==null){request("PUT","v1/tasks",task);return;}
        JSONObject sample=new JSONObject(task.toString());
        sample.remove("accounts");
        sample.put("accountCount",task.getJSONArray("accounts").length());
        sample.put("status","scheduled");
        sample.put("results",new JSONArray().put(RainApi.object("state","submitted","at",System.currentTimeMillis(),
            "courseId",task.getJSONArray("nodes").getJSONObject(0).getJSONArray("courseIds").getString(0))));
        synchronized(demo){demo.put(task.getString("id"),sample);}
    }

    void cancel(String id) throws Exception {
        if(!id.matches("[a-fA-F0-9-]{36}"))throw new IllegalArgumentException("任务编号无效");
        if(demo==null){request("DELETE","v1/tasks/"+id,null);return;}
        synchronized(demo){demo.remove(id);}
    }

    private JSONObject request(String method,String path,JSONObject body) throws Exception {
        Request request=new Request.Builder().url(origin.resolve(path)).header("Authorization","Bearer "+token)
            .header("Accept","application/json").method(method,body==null?null:RequestBody.create(body.toString(),JSON)).build();
        try(Response response=HTTP.newCall(request).execute()){
            if(response.code()==401||response.code()==403)throw new IOException("访问令牌无效或没有管理权限");
            if(response.isRedirect())throw new IOException("请输入任务服务的最终地址");
            if(response.body()==null)throw new IOException("服务器返回空响应");
            JSONObject data=new JSONObject(new String(RainApi.readLimit(response.body().byteStream(),256*1024),StandardCharsets.UTF_8));
            if(!response.isSuccessful()){
                String error=data.optString("error","");
                throw new IOException(error.matches("[\\p{IsHan}A-Za-z0-9 ～·]{1,100}")?error:"任务服务请求失败（HTTP "+response.code()+"）");
            }
            return data;
        }catch(org.json.JSONException invalid){throw new IOException("服务器响应不是 ykt-tasks 接口");}
    }

    static final class Settings {
        private final SharedPreferences prefs;
        private final AiSettings.CipherCodec codec=new AiSettings.CipherCodec(create->{
            KeyStore store=KeyStore.getInstance("AndroidKeyStore");
            store.load(null);
            SecretKey key=(SecretKey)store.getKey(ALIAS,null);
            if(key!=null)return key;
            if(!create)throw new IOException();
            KeyGenerator generator=KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES,"AndroidKeyStore");
            generator.init(new KeyGenParameterSpec.Builder(ALIAS,KeyProperties.PURPOSE_ENCRYPT|KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build());
            return generator.generateKey();
        });

        Settings(Context context){prefs=context.getSharedPreferences("ykt_task_server",Context.MODE_PRIVATE);}
        String address(){return prefs.getString("origin","");}
        boolean configured(){String a=address();return !a.trim().isEmpty()&&hasTokenFor(a);}
        boolean hasTokenFor(String address){
            HttpUrl candidate=HttpUrl.parse(address.trim());
            return candidate!=null&&candidate.isHttps()&&candidate.equals(HttpUrl.parse(address()))
                &&!prefs.getString("token","").isEmpty();
        }

        YktTasks client(String address,String entered) throws Exception {
            String newAddress=address.trim();
            if(!entered.isEmpty())return new YktTasks(newAddress,entered);
            String stored=address();
            if(!hasTokenFor(newAddress))
                throw new IllegalArgumentException("请填写该服务器的访问令牌");
            String token;
            try{token=codec.decrypt(prefs.getString("token",""));}
            catch(Exception failure){throw new IOException("请重新输入访问令牌");}
            return new YktTasks(stored,token);
        }

        void save(YktTasks client) throws Exception {
            if(!prefs.edit().putString("origin",client.origin.toString()).putString("token",codec.encrypt(client.token))
                .remove("http_origin").commit())
                throw new IOException("无法保存服务器设置");
        }
    }
}
