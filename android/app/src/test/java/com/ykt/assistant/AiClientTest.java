package com.ykt.assistant;
import org.junit.Test;
import org.json.JSONObject;
import org.json.JSONArray;
import okhttp3.*;
import okio.Buffer;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import static org.junit.Assert.*;
public class AiClientTest {
    Response response(Request request,int code,String content){return new Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(code).message("test").body(ResponseBody.create(content,MediaType.get("application/json"))).build();}
    AiQuestion question()throws Exception{AiProtocolTest fixture=new AiProtocolTest();fixture.question(1);return fixture.snapshot;}
    String result(AiQuestion q)throws Exception{return RainApi.object("schema_version",1,"question_token",q.token,"problem_type",1,"status","answered","answer",RainApi.object("option_keys",new JSONArray().put("A"),"blank_values",new JSONArray(),"text",""),"explanation","理由","confidence",.9).toString();}
    String envelope(String content)throws Exception{return RainApi.object("choices",new JSONArray().put(RainApi.object("finish_reason","stop","message",RainApi.object("content",content)))).toString();}
    AiConfig config(boolean json,boolean image){return new AiConfig("https://ai.example/v1","model-name","local-test-key",json,image,false);}
    @Test public void isolatedRequestUsesJsonPromptAndOnlyProviderCredentials()throws Exception{AiQuestion q=question();AtomicInteger seen=new AtomicInteger();AiClient client=new AiClient(config(true,false),"Chosen-UA",new OkHttpClient.Builder().addInterceptor(chain->{Request r=chain.request();seen.incrementAndGet();assertEquals("Bearer local-test-key",r.header("Authorization"));assertEquals("Chosen-UA",r.header("User-Agent"));assertNull(r.header("Cookie"));assertNull(r.header("x-uid"));assertNull(r.header("sessionid"));assertTrue(r.body().isOneShot());Buffer buffer=new Buffer();r.body().writeTo(buffer);try{JSONObject body=new JSONObject(buffer.readUtf8());assertEquals("model-name",body.getString("model"));assertFalse(body.getBoolean("stream"));assertEquals("json_object",body.getJSONObject("response_format").getString("type"));assertEquals(AiQuestion.SYSTEM_PROMPT,body.getJSONArray("messages").getJSONObject(0).getString("content"));return response(r,200,envelope(result(q)));}catch(Exception e){throw new java.io.IOException(e);}}));assertTrue(client.analyze(q,null).answered());assertEquals(1,seen.get());client.close();}
    @Test public void imageIsInlineAndJsonModeAlwaysSent()throws Exception{AiQuestion q=question();AiClient client=new AiClient(config(false,true),"UA",new OkHttpClient.Builder().addInterceptor(chain->{Buffer buffer=new Buffer();chain.request().body().writeTo(buffer);try{JSONObject body=new JSONObject(buffer.readUtf8());assertEquals("json_object",body.getJSONObject("response_format").getString("type"));JSONArray content=body.getJSONArray("messages").getJSONObject(1).getJSONArray("content");assertTrue(content.getJSONObject(1).getJSONObject("image_url").getString("url").startsWith("data:image/jpeg;base64,"));return response(chain.request(),200,envelope(result(q)));}catch(Exception e){throw new java.io.IOException(e);}}));assertTrue(client.analyze(q,new byte[]{1,2,3}).answered());client.close();}
    @Test public void authAndProviderErrorsDoNotEchoSecretsOrRetry()throws Exception{for(int code:new int[]{401,403,429,503,302}){AtomicInteger count=new AtomicInteger();AiClient client=new AiClient(config(false,false),"UA",new OkHttpClient.Builder().addInterceptor(chain->{count.incrementAndGet();return response(chain.request(),code,"local-test-key provider secret");}));try{client.analyze(question(),null);fail();}catch(Exception e){assertFalse(e.getMessage().contains("local-test-key"));}assertEquals(1,count.get());client.close();}}
    @Test public void anonymousProviderOmitsAuthorizationHeader()throws Exception{AiQuestion q=question();AiClient client=new AiClient(new AiConfig("https://ai.example/v1","m","",false,false,false),"UA",new OkHttpClient.Builder().addInterceptor(chain->{assertNull(chain.request().header("Authorization"));try{return response(chain.request(),200,envelope(result(q)));}catch(Exception e){throw new java.io.IOException(e);}}));assertTrue(client.analyze(q,null).answered());client.close();}
    @Test public void malformedEnvelopeAndTruncationNeverProduceAnswer()throws Exception{for(String body:new String[]{"not json","{}","{\"choices\":[{\"finish_reason\":\"length\",\"message\":{\"content\":\"{}\"}}]}"}){AiClient client=new AiClient(config(false,false),"UA",new OkHttpClient.Builder().addInterceptor(chain->response(chain.request(),200,body)));try{client.analyze(question(),null);fail();}catch(Exception expected){}client.close();}}
    @Test public void closingClientCancelsInFlightRequest()throws Exception{CountDownLatch entered=new CountDownLatch(1);AiClient client=new AiClient(config(false,false),"UA",new OkHttpClient.Builder().addInterceptor(chain->{entered.countDown();while(!chain.call().isCanceled())try{Thread.sleep(5);}catch(InterruptedException e){Thread.currentThread().interrupt();break;}throw new java.io.IOException("cancelled");}));ExecutorService worker=Executors.newSingleThreadExecutor();try{Future<?> future=worker.submit(()->{try{client.analyze(question(),null);fail();}catch(Exception e){assertTrue(e.getMessage().contains("取消"));}});assertTrue(entered.await(3,TimeUnit.SECONDS));client.close();future.get(3,TimeUnit.SECONDS);}finally{client.close();worker.shutdownNow();}}
    @Test public void modelsEndpointNormalizesChatCompletionsAndBaseUrl(){assertEquals("https://api.openai.com/v1/models",AiConfig.modelsEndpoint("https://api.openai.com/v1","").toString());assertEquals("https://api.openai.com/v1/models",AiConfig.modelsEndpoint("https://api.openai.com/v1/chat/completions","").toString());assertEquals("https://api.deepseek.com/v1/models",AiConfig.modelsEndpoint("https://api.deepseek.com","").toString());assertEquals("https://api.example.com/v1/models",AiConfig.modelsEndpoint("https://api.example.com/v1/models","").toString());}
    @Test public void listModelsParsesSortsDeduplicatesAndIsolatesHeaders()throws Exception{AiClient client=new AiClient("Chosen-UA",new OkHttpClient.Builder().addInterceptor(chain->{Request r=chain.request();assertEquals("GET",r.method());assertEquals("https://ai.example/v1/models",r.url().toString());assertEquals("Bearer local-test-key",r.header("Authorization"));assertEquals("Chosen-UA",r.header("User-Agent"));assertNull(r.header("Cookie"));return response(r,200,"{\"data\":[{\"id\":\"gpt-4o\"},{\"id\":\"deepseek-chat\"},{\"id\":\"gpt-4o\"}]}");}));assertEquals(java.util.Arrays.asList("deepseek-chat","gpt-4o"),client.listModels(AiConfig.modelsEndpoint("https://ai.example/v1",""),"local-test-key"));client.close();}
    @Test public void listModelsErrorsDoNotLeakKey(){for(int code:new int[]{401,404}){AiClient client=new AiClient("UA",new OkHttpClient.Builder().addInterceptor(chain->response(chain.request(),code,"local-test-key secret")));try{client.listModels(AiConfig.modelsEndpoint("https://ai.example/v1",""),"local-test-key");fail();}catch(Exception e){assertFalse(e.getMessage().contains("local-test-key"));}client.close();}}
    @Test public void multiProtocolEndpointsAndRequestsWork()throws Exception{
        AiQuestion q=question();String ans=result(q);
        // OpenAI Responses
        AiConfig respCfg=new AiConfig(AiConfig.PROTOCOL_OPENAI_RESPONSES,"https://api.openai.com/v1","gpt-4.1","rk",true,false,false,"");
        assertEquals("https://api.openai.com/v1/responses",respCfg.endpoint.toString());
        assertEquals("https://api.openai.com/v1/models",AiConfig.modelsEndpoint(AiConfig.PROTOCOL_OPENAI_RESPONSES,"https://api.openai.com/v1/responses","").toString());
        AiClient respClient=new AiClient(respCfg,"UA",new OkHttpClient.Builder().addInterceptor(chain->{
            assertEquals("Bearer rk",chain.request().header("Authorization"));
            try{return response(chain.request(),200,RainApi.object("status","completed","output",new JSONArray().put(RainApi.object("type","message","content",new JSONArray().put(RainApi.object("type","output_text","text",ans))))).toString());}catch(Exception e){throw new java.io.IOException(e);}
        }));
        assertTrue(respClient.analyze(q,null).answered());respClient.close();

        // Anthropic Messages
        AiConfig claudeCfg=new AiConfig(AiConfig.PROTOCOL_ANTHROPIC,"https://api.anthropic.com/v1","claude-sonnet-4-5","ak",true,true,false,"");
        assertEquals("https://api.anthropic.com/v1/messages",claudeCfg.endpoint.toString());
        assertEquals("https://api.anthropic.com/v1/models",AiConfig.modelsEndpoint(AiConfig.PROTOCOL_ANTHROPIC,"https://api.anthropic.com/v1/messages","").toString());
        AiClient claudeClient=new AiClient(claudeCfg,"UA",new OkHttpClient.Builder().addInterceptor(chain->{
            assertEquals("ak",chain.request().header("x-api-key"));assertEquals("2023-06-01",chain.request().header("anthropic-version"));assertNull(chain.request().header("Authorization"));
            try{return response(chain.request(),200,RainApi.object("stop_reason","end_turn","content",new JSONArray().put(RainApi.object("type","text","text",ans))).toString());}catch(Exception e){throw new java.io.IOException(e);}
        }));
        assertTrue(claudeClient.analyze(q,new byte[]{1,2}).answered());claudeClient.close();

        // Google Gemini
        AiConfig gemCfg=new AiConfig(AiConfig.PROTOCOL_GEMINI,"https://generativelanguage.googleapis.com/v1beta","gemini-2.5-flash","gk",true,true,false,"");
        assertEquals("https://generativelanguage.googleapis.com/v1beta/models/gemini-2.5-flash:generateContent",gemCfg.endpoint.toString());
        assertEquals("https://generativelanguage.googleapis.com/v1beta/models",AiConfig.modelsEndpoint(AiConfig.PROTOCOL_GEMINI,gemCfg.endpoint.toString(),"").toString());
        AiClient gemClient=new AiClient(gemCfg,"UA",new OkHttpClient.Builder().addInterceptor(chain->{
            assertEquals("gk",chain.request().header("x-goog-api-key"));assertNull(chain.request().header("Authorization"));
            try{return response(chain.request(),200,RainApi.object("candidates",new JSONArray().put(RainApi.object("finishReason","STOP","content",RainApi.object("parts",new JSONArray().put(RainApi.object("thought",true,"text","thinking")).put(RainApi.object("text",ans)))))).toString());}catch(Exception e){throw new java.io.IOException(e);}
        }));
        assertTrue(gemClient.analyze(q,new byte[]{1,2}).answered());gemClient.close();
        AiClient gemModels=new AiClient("UA",new OkHttpClient.Builder().addInterceptor(chain->{assertEquals("gk",chain.request().header("x-goog-api-key"));return response(chain.request(),200,"{\"models\":[{\"name\":\"models/gemini-2.5-flash\"}]}");}));
        assertEquals(java.util.Collections.singletonList("gemini-2.5-flash"),gemModels.listModels(AiConfig.PROTOCOL_GEMINI,AiConfig.modelsEndpoint(AiConfig.PROTOCOL_GEMINI,"https://generativelanguage.googleapis.com/v1beta",""),"gk"));gemModels.close();

        // Ollama Native
        AiConfig olCfg=new AiConfig(AiConfig.PROTOCOL_OLLAMA,"http://127.0.0.1:11434","qwen2.5","",true,false,false,"http://127.0.0.1:11434/");
        assertEquals("http://127.0.0.1:11434/api/chat",olCfg.endpoint.toString());
        assertEquals("http://127.0.0.1:11434/api/tags",AiConfig.modelsEndpoint(AiConfig.PROTOCOL_OLLAMA,"http://127.0.0.1:11434","http://127.0.0.1:11434/").toString());
        AiClient olClient=new AiClient(olCfg,"UA",new OkHttpClient.Builder().addInterceptor(chain->{
            try{return response(chain.request(),200,RainApi.object("done_reason","stop","message",RainApi.object("role","assistant","content",ans)).toString());}catch(Exception e){throw new java.io.IOException(e);}
        }));
        assertTrue(olClient.analyze(q,null).answered());olClient.close();
        AiClient olModels=new AiClient("UA",new OkHttpClient.Builder().addInterceptor(chain->response(chain.request(),200,"{\"models\":[{\"name\":\"qwen2.5:7b\"}]}")));
        assertEquals(java.util.Collections.singletonList("qwen2.5:7b"),olModels.listModels(AiConfig.PROTOCOL_OLLAMA,AiConfig.modelsEndpoint(AiConfig.PROTOCOL_OLLAMA,"http://127.0.0.1:11434","http://127.0.0.1:11434/"),""));olModels.close();
    }
}
