package com.ykt.assistant;

import org.json.JSONArray;
import org.json.JSONObject;
import okhttp3.Call;
import okhttp3.CookieJar;
import okhttp3.HttpUrl;
import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.TimeUnit;

/** Independent client: no Rain CookieJar, user id, lesson token or interceptors. */
class AiClient implements AutoCloseable {
    interface Factory {AiClient open(AiConfig config,String userAgent);}
    interface ModelClientFactory {AiClient open(String userAgent);}
    private final AiConfig config;private final String userAgent;private final OkHttpClient http;
    private volatile Call pending;private volatile boolean cancelled;
    AiClient(String userAgent){this(null,userAgent,HttpRuntime.newClientBuilder());}
    AiClient(String userAgent,OkHttpClient.Builder transport){this(null,userAgent,transport);}
    AiClient(AiConfig config,String userAgent){this(config,userAgent,HttpRuntime.newClientBuilder());}
    AiClient(AiConfig config,String userAgent,OkHttpClient.Builder transport){this.config=config;this.userAgent=UserAgent.validate(userAgent);http=transport.cookieJar(CookieJar.NO_COOKIES).followRedirects(false).followSslRedirects(false).retryOnConnectionFailure(false).connectTimeout(20,TimeUnit.SECONDS).readTimeout(100,TimeUnit.SECONDS).callTimeout(120,TimeUnit.SECONDS).build();}

    AiQuestion.Result analyze(AiQuestion question,byte[] jpeg)throws Exception{
        if(cancelled)throw new Exception("AI 分析已取消");
        if(jpeg!=null&&jpeg.length>2*1024*1024)throw new Exception("课件图片过大，未发送");
        String b64=jpeg==null?null:Base64.getEncoder().encodeToString(jpeg);
        JSONObject body;
        Request.Builder request=new Request.Builder().url(config.endpoint).header("User-Agent",userAgent).header("Accept","application/json");
        switch(config.protocol){
            case AiConfig.PROTOCOL_OPENAI_RESPONSES:
                body=buildOpenAiResponsesBody(question,b64);
                if(!config.key.isEmpty())request.header("Authorization","Bearer "+config.key);
                break;
            case AiConfig.PROTOCOL_ANTHROPIC:
                body=buildAnthropicBody(question,b64);
                request.header("anthropic-version","2023-06-01");
                if(!config.key.isEmpty())request.header("x-api-key",config.key);
                break;
            case AiConfig.PROTOCOL_GEMINI:
                body=buildGeminiBody(question,b64);
                if(!config.key.isEmpty())request.header("x-goog-api-key",config.key);
                break;
            case AiConfig.PROTOCOL_OLLAMA:
                body=buildOllamaBody(question,b64);
                if(!config.key.isEmpty())request.header("Authorization","Bearer "+config.key);
                break;
            default:
                body=buildOpenAiBody(question,b64);
                if(!config.key.isEmpty())request.header("Authorization","Bearer "+config.key);
                break;
        }
        RequestBody delegate=RequestBody.create(body.toString(),MediaType.get("application/json; charset=utf-8"));
        RequestBody once=new RequestBody(){@Override public MediaType contentType(){return delegate.contentType();}@Override public long contentLength()throws IOException{return delegate.contentLength();}@Override public void writeTo(okio.BufferedSink sink)throws IOException{delegate.writeTo(sink);}@Override public boolean isOneShot(){return true;}};
        request.post(once);
        Call call=http.newCall(request.build());pending=call;if(cancelled){call.cancel();throw new Exception("AI 分析已取消");}
        try(Response response=call.execute()){
            int code=response.code();
            if(code==401||code==403)throw new Exception("AI 鉴权失败，请检查 API Key 和模型权限");
            if(code==429)throw new Exception("AI 请求受限或额度不足，请稍后重试");
            if(code>=300&&code<400)throw new Exception("AI 接口要求重定向，请填写最终 HTTPS 接口地址");
            if(code==400)throw new Exception("AI 请求参数不被接受，请核对协议、模型、图片能力与接口参数");
            if(!response.isSuccessful())throw new Exception("AI 服务返回 HTTP "+code+"，请稍后重试");
            if(response.body()==null)throw new Exception("AI 服务返回空内容");
            String raw=new String(readLimited(response.body().byteStream(),2*1024*1024),StandardCharsets.UTF_8);JSONObject data;
            try{data=new JSONObject(raw);}catch(Exception e){throw new Exception("AI 接口响应不是有效 JSON");}
            String text=extractAnswerText(config.protocol,data);
            if(cancelled)throw new Exception("AI 分析已取消");
            return question.parse(text);
        }catch(IOException e){throw new Exception(cancelled?"AI 分析已取消":"AI 连接失败或超时，请检查接口与网络");}finally{pending=null;}
    }

    private JSONObject buildOpenAiBody(AiQuestion question,String b64)throws Exception{
        Object content=question.payload.toString();
        if(b64!=null)content=new JSONArray().put(RainApi.object("type","text","text",question.payload.toString())).put(RainApi.object("type","image_url","image_url",RainApi.object("url","data:image/jpeg;base64,"+b64)));
        JSONObject body=RainApi.object("model",config.model,"stream",false,"messages",new JSONArray().put(RainApi.object("role","system","content",AiQuestion.SYSTEM_PROMPT)).put(RainApi.object("role","user","content",content)));
        body.put("response_format",RainApi.object("type","json_object"));
        return body;
    }
    private JSONObject buildOpenAiResponsesBody(AiQuestion question,String b64)throws Exception{
        JSONArray parts=new JSONArray().put(RainApi.object("type","input_text","text",question.payload.toString()));
        if(b64!=null)parts.put(RainApi.object("type","input_image","image_url","data:image/jpeg;base64,"+b64));
        return RainApi.object("model",config.model,"instructions",AiQuestion.SYSTEM_PROMPT,"input",new JSONArray().put(RainApi.object("role","user","content",parts)),"text",RainApi.object("format",RainApi.object("type","json_object")));
    }
    private JSONObject buildAnthropicBody(AiQuestion question,String b64)throws Exception{
        Object content=question.payload.toString();
        if(b64!=null)content=new JSONArray().put(RainApi.object("type","text","text",question.payload.toString())).put(RainApi.object("type","image","source",RainApi.object("type","base64","media_type","image/jpeg","data",b64)));
        return RainApi.object("model",config.model,"max_tokens",2048,"system",AiQuestion.SYSTEM_PROMPT,"messages",new JSONArray().put(RainApi.object("role","user","content",content)));
    }
    private JSONObject buildGeminiBody(AiQuestion question,String b64)throws Exception{
        JSONArray parts=new JSONArray().put(RainApi.object("text",question.payload.toString()));
        if(b64!=null)parts.put(RainApi.object("inlineData",RainApi.object("mimeType","image/jpeg","data",b64)));
        return RainApi.object("systemInstruction",RainApi.object("parts",new JSONArray().put(RainApi.object("text",AiQuestion.SYSTEM_PROMPT))),"contents",new JSONArray().put(RainApi.object("role","user","parts",parts)),"generationConfig",RainApi.object("responseMimeType","application/json"));
    }
    private JSONObject buildOllamaBody(AiQuestion question,String b64)throws Exception{
        JSONObject userMsg=RainApi.object("role","user","content",question.payload.toString());
        if(b64!=null)userMsg.put("images",new JSONArray().put(b64));
        return RainApi.object("model",config.model,"stream",false,"format","json","messages",new JSONArray().put(RainApi.object("role","system","content",AiQuestion.SYSTEM_PROMPT)).put(userMsg));
    }

    private String extractAnswerText(String protocol,JSONObject data)throws Exception{
        switch(protocol){
            case AiConfig.PROTOCOL_OPENAI_RESPONSES:{
                if("incomplete".equals(data.optString("status")))throw new Exception("AI 输出被截断，未填入；请调整模型或服务端输出限制");
                String direct=data.optString("output_text","");
                if(!direct.isEmpty())return direct;
                JSONArray output=data.optJSONArray("output");
                if(output==null)throw new Exception("AI 接口未返回 output，请确认已选择正确的接口协议");
                StringBuilder joined=new StringBuilder();
                for(int i=0;i<output.length();i++){
                    JSONObject item=output.optJSONObject(i);if(item==null)continue;
                    if("refusal".equals(item.optString("type")))throw new Exception("模型未提供可解析的答案");
                    JSONArray content=item.optJSONArray("content");if(content==null)continue;
                    for(int j=0;j<content.length();j++){
                        JSONObject part=content.optJSONObject(j);if(part==null)continue;
                        String type=part.optString("type");
                        if("refusal".equals(type))throw new Exception("模型未提供可解析的答案");
                        if("output_text".equals(type)||"text".equals(type))joined.append(part.optString("text",""));
                    }
                }
                if(joined.length()==0)throw new Exception("模型未提供可解析的答案");
                return joined.toString();
            }
            case AiConfig.PROTOCOL_ANTHROPIC:{
                if("max_tokens".equals(data.optString("stop_reason")))throw new Exception("AI 输出被截断，未填入；请调整模型或服务端输出限制");
                JSONArray content=data.optJSONArray("content");
                if(content==null)throw new Exception("AI 接口未返回 content，请确认已选择正确的接口协议");
                StringBuilder joined=new StringBuilder();
                for(int i=0;i<content.length();i++){
                    JSONObject part=content.optJSONObject(i);
                    if(part!=null&&"text".equals(part.optString("type")))joined.append(part.optString("text",""));
                }
                if(joined.length()==0)throw new Exception("模型未提供可解析的答案");
                return joined.toString();
            }
            case AiConfig.PROTOCOL_GEMINI:{
                JSONArray candidates=data.optJSONArray("candidates");
                JSONObject first=candidates==null?null:candidates.optJSONObject(0);
                if(first==null)throw new Exception("AI 接口未返回 candidates，请确认已选择正确的接口协议");
                String finish=first.optString("finishReason","");
                if("MAX_TOKENS".equals(finish))throw new Exception("AI 输出被截断，未填入；请调整模型或服务端输出限制");
                if("SAFETY".equals(finish)||"RECITATION".equals(finish)||"PROHIBITED_CONTENT".equals(finish))throw new Exception("模型未提供可解析的答案");
                JSONObject content=first.optJSONObject("content");
                JSONArray parts=content==null?null:content.optJSONArray("parts");
                if(parts==null)throw new Exception("模型未提供可解析的答案");
                StringBuilder joined=new StringBuilder();
                for(int i=0;i<parts.length();i++){
                    JSONObject part=parts.optJSONObject(i);
                    if(part!=null&&!part.optBoolean("thought",false)&&part.has("text"))joined.append(part.optString("text",""));
                }
                if(joined.length()==0)throw new Exception("模型未提供可解析的答案");
                return joined.toString();
            }
            case AiConfig.PROTOCOL_OLLAMA:{
                if("length".equals(data.optString("done_reason")))throw new Exception("AI 输出被截断，未填入；请调整模型或服务端输出限制");
                JSONObject message=data.optJSONObject("message");
                if(message==null)throw new Exception("AI 接口未返回 message，请确认已选择正确的接口协议");
                String text=message.optString("content","");
                if(text.isEmpty())throw new Exception("模型未提供可解析的答案");
                return text;
            }
            default:{
                JSONArray choices=data.optJSONArray("choices");JSONObject first=choices==null?null:choices.optJSONObject(0);if(first==null)throw new Exception("AI 接口未返回 choices，请使用兼容 Chat Completions 的接口");
                if("length".equals(first.optString("finish_reason")))throw new Exception("AI 输出被截断，未填入；请调整模型或服务端输出限制");
                JSONObject message=first.optJSONObject("message");if(message==null||!message.optString("refusal","").isEmpty())throw new Exception("模型未提供可解析的答案");
                Object value=message.opt("content");String text=value instanceof String?(String)value:"";
                if(value instanceof JSONArray){StringBuilder joined=new StringBuilder();JSONArray parts=(JSONArray)value;for(int i=0;i<parts.length();i++){JSONObject part=parts.optJSONObject(i);if(part!=null&&"text".equals(part.optString("type")))joined.append(part.optString("text",""));}text=joined.toString();}
                return text;
            }
        }
    }

    List<String> listModels(HttpUrl modelsUrl,String key)throws Exception{
        return listModels(AiConfig.PROTOCOL_OPENAI,modelsUrl,key);
    }
    List<String> listModels(String protocol,HttpUrl modelsUrl,String key)throws Exception{
        if(cancelled)throw new Exception("已取消拉取模型");
        String p=AiConfig.normalizeProtocol(protocol);
        String cleanKey=AiConfig.validateKey(key);
        Request.Builder request=new Request.Builder().url(modelsUrl).header("User-Agent",userAgent).header("Accept","application/json").get();
        if(!cleanKey.isEmpty()){
            if(AiConfig.PROTOCOL_ANTHROPIC.equals(p))request.header("x-api-key",cleanKey);
            else if(AiConfig.PROTOCOL_GEMINI.equals(p))request.header("x-goog-api-key",cleanKey);
            else request.header("Authorization","Bearer "+cleanKey);
        }
        if(AiConfig.PROTOCOL_ANTHROPIC.equals(p))request.header("anthropic-version","2023-06-01");
        Call call=http.newCall(request.build());pending=call;if(cancelled){call.cancel();throw new Exception("已取消拉取模型");}
        try(Response response=call.execute()){
            int code=response.code();
            if(code==401||code==403)throw new Exception("AI 鉴权失败，请检查 API Key 和接口权限");
            if(code==404)throw new Exception("该接口不支持拉取模型列表，请手动输入模型名称");
            if(code==429)throw new Exception("AI 请求受限或额度不足，请稍后重试");
            if(code>=300&&code<400)throw new Exception("AI 接口要求重定向，请填写最终 HTTPS 接口地址");
            if(!response.isSuccessful())throw new Exception("AI 服务返回 HTTP "+code+"，请稍后重试");
            if(response.body()==null)throw new Exception("AI 服务返回空内容");
            String raw=new String(readLimited(response.body().byteStream(),2*1024*1024),StandardCharsets.UTF_8).trim();
            JSONArray array=null;
            try{
                if(raw.startsWith("["))array=new JSONArray(raw);
                else{
                    JSONObject obj=new JSONObject(raw);
                    array=obj.optJSONArray("data");
                    if(array==null)array=obj.optJSONArray("models");
                }
            }catch(Exception e){throw new Exception("AI 接口响应不是有效 JSON");}
            if(array==null)throw new Exception("接口未返回可用模型列表，请手动输入模型名称");
            Set<String> found=new LinkedHashSet<>();
            for(int i=0;i<array.length()&&found.size()<500;i++){
                Object item=array.opt(i);String id="";
                if(item instanceof String)id=((String)item).trim();
                else if(item instanceof JSONObject){
                    JSONObject entry=(JSONObject)item;
                    id=entry.optString("id","").trim();
                    if(id.isEmpty())id=entry.optString("name","").trim();
                    if(id.isEmpty())id=entry.optString("model","").trim();
                }
                if(AiConfig.PROTOCOL_GEMINI.equals(p)&&id.startsWith("models/"))id=id.substring("models/".length());
                if(!id.isEmpty()&&id.length()<=256&&id.chars().noneMatch(c->c<32||c==127))found.add(id);
            }
            if(cancelled)throw new Exception("已取消拉取模型");
            if(found.isEmpty())throw new Exception("接口未返回可用模型列表，请手动输入模型名称");
            List<String> sorted=new ArrayList<>(found);
            sorted.sort(String.CASE_INSENSITIVE_ORDER);
            return sorted;
        }catch(IOException e){throw new Exception(cancelled?"已取消拉取模型":"AI 连接失败或超时，请检查接口与网络");}finally{pending=null;}
    }
    private static byte[] readLimited(InputStream stream,int maximum)throws IOException{ByteArrayOutputStream out=new ByteArrayOutputStream();byte[] buffer=new byte[8192];for(int n;(n=stream.read(buffer))!=-1;){if(out.size()+n>maximum)throw new IOException("response too large");out.write(buffer,0,n);}return out.toByteArray();}
    static byte[] prepareImage(byte[] raw)throws Exception{
        if(raw==null||raw.length>16*1024*1024)throw new Exception("课件图片不可用或过大");
        android.graphics.Bitmap decoded=SlideExporter.decode(raw,1280),scaled=decoded;float factor=Math.min(1,1280f/Math.max(decoded.getWidth(),decoded.getHeight()));
        if(factor<1)scaled=android.graphics.Bitmap.createScaledBitmap(decoded,Math.max(1,Math.round(decoded.getWidth()*factor)),Math.max(1,Math.round(decoded.getHeight()*factor)),true);
        android.graphics.Bitmap opaque=android.graphics.Bitmap.createBitmap(scaled.getWidth(),scaled.getHeight(),android.graphics.Bitmap.Config.ARGB_8888);android.graphics.Canvas canvas=new android.graphics.Canvas(opaque);canvas.drawColor(android.graphics.Color.WHITE);canvas.drawBitmap(scaled,0,0,null);ByteArrayOutputStream output=new ByteArrayOutputStream();opaque.compress(android.graphics.Bitmap.CompressFormat.JPEG,82,output);opaque.recycle();if(scaled!=decoded)scaled.recycle();decoded.recycle();if(output.size()>2*1024*1024)throw new Exception("压缩后的课件图片仍过大，未发送");return output.toByteArray();
    }
    @Override public void close(){cancelled=true;Call call=pending;if(call!=null)call.cancel();}
}
