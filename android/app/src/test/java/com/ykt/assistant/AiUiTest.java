package com.ykt.assistant;
import android.app.Activity;
import android.app.Dialog;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.TextView;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Before;
import org.junit.After;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.LooperMode;
import org.robolectric.shadows.ShadowDialog;
import org.robolectric.shadows.ShadowLooper;
import okhttp3.*;
import okio.Buffer;
import java.util.List;
import java.util.ArrayList;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;
import static org.junit.Assert.*;
@RunWith(RobolectricTestRunner.class) @Config(sdk=28,qualifiers="w393dp-h851dp-hdpi") @LooperMode(LooperMode.Mode.PAUSED)
public class AiUiTest {
    ActivityController<Activity> controller;Activity activity;ExecutorService worker;LessonQuiz quiz;LessonQuiz.Question q;ClassroomQuizDialog sheet;AiSettingsDialog settingsDialog;Fake api;AtomicBoolean current=new AtomicBoolean(true);CountDownLatch entered,release;
    static class Fake extends RainApi {int submissions;Fake()throws Exception{super(HttpUrl.get("https://www.yuketang.cn/"),new RainApiTest.Store());}@Override public JSONObject submitAnswer(LessonQuiz.Submission s)throws Exception{submissions++;return RainApi.object("code",0);}}
    @Before public void setup()throws Exception{RuntimeEnvironment.getApplication().getSharedPreferences("ai_settings",0).edit().clear().commit();controller=Robolectric.buildActivity(Activity.class).setup();activity=controller.get();worker=Executors.newSingleThreadExecutor();api=new Fake();quiz=new LessonQuiz("lesson",()->1800000000000L,()->1000L);JSONObject spec=RainApi.object("problemId","q","problemType",1,"body","题目","options",new JSONArray("[{\"key\":\"A\",\"value\":\"甲\"},{\"key\":\"B\",\"value\":\"乙\"}]"));quiz.deck("pres",RainApi.object("slides",new JSONArray().put(RainApi.object("problem",spec))));quiz.ingest(RainApi.object("op","unlockproblem","problem",RainApi.object("prob","q","dt",1800000000000L,"limit",60)));q=quiz.get("q");}
    @After public void cleanup(){if(release!=null)release.countDown();if(sheet!=null)sheet.close();if(settingsDialog!=null)settingsDialog.close();worker.shutdownNow();api.close();controller.pause().stop().destroy();ShadowLooper.idleMainLooper();}
    View root(){List<Dialog> list=ShadowDialog.getShownDialogs();for(int i=list.size()-1;i>=0;i--)if(list.get(i).isShowing())return list.get(i).getWindow().getDecorView();return activity.getWindow().getDecorView();}
    List<View> all(View v){List<View> out=new ArrayList<>();out.add(v);if(v instanceof ViewGroup)for(int i=0;i<((ViewGroup)v).getChildCount();i++)out.addAll(all(((ViewGroup)v).getChildAt(i)));return out;}
    View find(String text){for(View v:all(root()))if(v instanceof TextView&&((TextView)v).getText().toString().equals(text))return v;return null;}
    void click(String text){View v=find(text);assertNotNull(text,v);v.performClick();ShadowLooper.idleMainLooper();}
    void waitFor(BooleanSupplier ready)throws Exception{for(int i=0;i<250;i++){ShadowLooper.idleMainLooper();if(ready.getAsBoolean())return;Thread.sleep(10);}fail("callback timeout");}
    void configure(boolean auto)throws Exception{new AiSettings(activity).save("https://ai.example/v1","model","",false,true,false,auto,()->false);}
    void show()throws Exception{sheet=new ClassroomQuizDialog(activity,api,quiz,worker,current::get);sheet.setAiFactory((config,ua)->new AiClient(config,ua,new OkHttpClient.Builder().addInterceptor(chain->{if(entered!=null){entered.countDown();try{release.await(5,TimeUnit.SECONDS);}catch(InterruptedException e){Thread.currentThread().interrupt();}}Buffer buffer=new Buffer();chain.request().body().writeTo(buffer);try{JSONObject request=new JSONObject(buffer.readUtf8());JSONObject question=new JSONObject(request.getJSONArray("messages").getJSONObject(1).getString("content"));JSONObject answer=RainApi.object("schema_version",1,"question_token",question.getString("question_token"),"problem_type",1,"status","answered","answer",RainApi.object("option_keys",new JSONArray().put("B"),"blank_values",new JSONArray(),"text",""),"explanation","测试模型的理由","confidence",.8);String body=RainApi.object("choices",new JSONArray().put(RainApi.object("finish_reason","stop","message",RainApi.object("content",answer.toString())))).toString();return new Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("OK").body(ResponseBody.create(body,MediaType.get("application/json"))).build();}catch(Exception e){throw new java.io.IOException(e);}})));sheet.show("q");ShadowLooper.idleMainLooper();}
    @Test public void parsedSuggestionFillsOnTapAndNeverSubmits()throws Exception{configure(false);show();click("AI 分析");waitFor(()->find("分析完成")!=null);assertTrue(q.selected.isEmpty());click("填入答案");assertEquals(java.util.Collections.singleton("B"),q.selected);assertEquals(0,api.submissions);assertNotNull(find("已填入，尚未提交"));assertNull(find("再次填入答案"));assertEquals(View.GONE,find("填入答案").getVisibility());assertNotNull(find("提交"));root().findViewWithTag("card-close").performClick();ShadowLooper.idleMainLooper();assertTrue(((android.widget.CheckBox)find("B. 乙")).isChecked());}
    @Test public void optionalAutoFillSelectsWithoutSubmitting()throws Exception{configure(true);show();click("AI 分析");waitFor(()->find("已自动填入，尚未提交")!=null);assertEquals(java.util.Collections.singleton("B"),q.selected);assertEquals(0,api.submissions);}
    @Test public void changedRoundCancelsAndDiscardsLateSuggestion()throws Exception{configure(true);entered=new CountDownLatch(1);release=new CountDownLatch(1);show();click("AI 分析");assertTrue(entered.await(3,TimeUnit.SECONDS));q.round++;sheet.changed();release.countDown();waitFor(()->find("AI 分析")!=null);for(int i=0;i<10;i++){Thread.sleep(10);ShadowLooper.idleMainLooper();}assertTrue(q.selected.isEmpty());assertEquals(0,api.submissions);}
    @Test public void settingsNeverPrefillStoredKeyAndBlankSavePreservesIt()throws Exception{
        javax.crypto.KeyGenerator g=javax.crypto.KeyGenerator.getInstance("AES");g.init(128);javax.crypto.SecretKey secret=g.generateKey();AiSettings settings=new AiSettings(activity,new AiSettings.CipherCodec(create->secret));settings.save("https://ai.example/v1","model","saved-private-key",false,false,false,false,()->false);AtomicBoolean saved=new AtomicBoolean();settingsDialog=new AiSettingsDialog(activity,settings,worker,()->saved.set(true));settingsDialog.show();EditText key=root().findViewWithTag("ai-key");assertEquals("",key.getText().toString());assertTrue(key.getHint().toString().contains("已保存"));click("保存 AI 配置");click("确认并保存");waitFor(saved::get);assertEquals("saved-private-key",settings.read().key);assertEquals("model",settings.preview().accountStatus());
    }
    @Test public void httpRequiresConfirmationAndIsScopedToTheConfirmedOrigin() throws Exception {
        AiSettings settings=new AiSettings(activity);
        settingsDialog=new AiSettingsDialog(activity,settings,worker,()->{});
        settingsDialog.show();
        EditText endpoint=root().findViewWithTag("ai-endpoint");
        EditText model=root().findViewWithTag("ai-model");
        endpoint.setText("http://192.168.1.20:8000/v1");
        model.setText("model");
        android.widget.CheckBox allow=(android.widget.CheckBox)find("允许 HTTP");
        assertFalse(allow.isChecked());
        click("保存 AI 配置");
        assertFalse(settings.preview().configured());
        click("允许 HTTP");
        assertNotNull(find("允许 AI 答题 使用 HTTP？"));
        assertFalse(allow.isChecked());
        root().findViewWithTag("card-close").performClick();
        ShadowLooper.idleMainLooper();
        assertFalse(allow.isChecked());
        click("允许 HTTP");
        click("确认使用 HTTP");
        assertTrue(allow.isChecked());
        endpoint.setText("http://192.168.1.20:8001/v1");
        assertFalse(allow.isChecked());
        click("允许 HTTP");
        click("确认使用 HTTP");
        click("保存 AI 配置");
        click("确认并保存");
        waitFor(()->settings.preview().configured());
        assertEquals("http://192.168.1.20:8001/v1/chat/completions",settings.read().endpoint.toString());
    }

    @Test public void analysisSubmitFillsAndSendsOnlyOnExplicitTap()throws Exception {
        configure(false);show();click("AI 分析");waitFor(()->find("分析完成")!=null);assertEquals(0,api.submissions);click("提交");waitFor(()->q.submitted);assertEquals(java.util.Collections.singleton("B"),q.selected);assertEquals(1,api.submissions);assertNotNull(find("已提交"));
    }
    @Test public void expiredAnalysisSubmitRetainsRetryConfirmation()throws Exception {
        configure(false);show();click("AI 分析");waitFor(()->find("分析完成")!=null);q.deadline=0;click("提交");assertNotNull(find("确认补交答案？"));assertEquals(0,api.submissions);root().findViewWithTag("card-close").performClick();ShadowLooper.idleMainLooper();assertEquals(0,api.submissions);assertEquals(java.util.Collections.singleton("B"),q.selected);
    }
    @Test public void newSettingsUseExampleHintAndHideRemovedOptions()throws Exception {
        settingsDialog=new AiSettingsDialog(activity,new AiSettings(activity),worker,()->{});settingsDialog.show();EditText endpoint=root().findViewWithTag("ai-endpoint");assertEquals("",endpoint.getText().toString());assertTrue(endpoint.getHint().toString().contains("https://"));assertNull(find("清除已保存的 Key"));assertNull(find("启用 JSON 模式参数（接口需支持）"));assertNull(find("查看 JSON 输出约定"));assertNotNull(root().findViewWithTag("card-rounded-viewport"));
    }
    @Test public void fetchModelsPopulatesModelFieldOnSelection()throws Exception {
        settingsDialog=new AiSettingsDialog(activity,new AiSettings(activity),worker,()->{});
        settingsDialog.setModelClientFactory(ua->new AiClient(ua,new OkHttpClient.Builder().addInterceptor(chain->new Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("OK").body(ResponseBody.create("{\"data\":[{\"id\":\"gpt-4o-mini\"},{\"id\":\"deepseek-chat\"}]}",MediaType.get("application/json"))).build())));
        settingsDialog.show();
        ((EditText)root().findViewWithTag("ai-endpoint")).setText("https://ai.example/v1");
        click("拉取模型");
        waitFor(()->find("deepseek-chat")!=null);
        click("deepseek-chat");
        assertEquals("deepseek-chat",((EditText)root().findViewWithTag("ai-model")).getText().toString());
    }
    @Test public void saveApplyAndDeletePresetInSettingsDialog()throws Exception {
        javax.crypto.KeyGenerator g=javax.crypto.KeyGenerator.getInstance("AES");g.init(128);javax.crypto.SecretKey secret=g.generateKey();
        AiSettings settings=new AiSettings(activity,new AiSettings.CipherCodec(create->secret));
        AtomicBoolean savedFlag=new AtomicBoolean();
        settingsDialog=new AiSettingsDialog(activity,settings,worker,()->savedFlag.set(true));
        settingsDialog.show();
        ((EditText)root().findViewWithTag("ai-endpoint")).setText("https://api.deepseek.com/v1");
        ((EditText)root().findViewWithTag("ai-model")).setText("deepseek-chat");
        ((EditText)root().findViewWithTag("ai-key")).setText("preset-secret");
        click("保存为预设");
        click("确认保存预设");
        waitFor(()->settings.presets().size()==1&&find("预设管理（1）")!=null);
        ((EditText)root().findViewWithTag("ai-model")).setText("other-model");
        click("预设管理（1）");
        View apply=root().findViewWithTag("ai-preset-apply:deepseek-chat");assertNotNull(apply);apply.performClick();ShadowLooper.idleMainLooper();
        waitFor(()->savedFlag.get()&&"deepseek-chat".equals(settings.preview().model)&&find("预设管理（1）")!=null);
        assertEquals("preset-secret",settings.read().key);
        click("预设管理（1）");
        View del=root().findViewWithTag("ai-preset-delete:deepseek-chat");assertNotNull(del);del.performClick();ShadowLooper.idleMainLooper();
        assertTrue(settings.presets().isEmpty());
    }
    @Test public void protocolPickerUpdatesEndpointResolutionAndPersists()throws Exception {
        AiSettings settings=new AiSettings(activity);
        AtomicBoolean savedFlag=new AtomicBoolean();
        settingsDialog=new AiSettingsDialog(activity,settings,worker,()->savedFlag.set(true));
        settingsDialog.show();
        View protoBtn=root().findViewWithTag("ai-protocol");assertNotNull(protoBtn);protoBtn.performClick();ShadowLooper.idleMainLooper();
        View geminiOpt=root().findViewWithTag("ai-protocol-option:gemini");assertNotNull(geminiOpt);geminiOpt.performClick();ShadowLooper.idleMainLooper();
        ((EditText)root().findViewWithTag("ai-endpoint")).setText("https://generativelanguage.googleapis.com/v1beta");
        ((EditText)root().findViewWithTag("ai-preset-name-inline")).setText("主力 Gemini");
        ((EditText)root().findViewWithTag("ai-model")).setText("gemini-2.5-flash");
        click("保存 AI 配置");
        waitFor(savedFlag::get);
        assertEquals("主力 Gemini",settings.preview().accountStatus());
        assertEquals(AiConfig.PROTOCOL_GEMINI,settings.read().protocol);
        assertEquals("https://generativelanguage.googleapis.com/v1beta/models/gemini-2.5-flash:generateContent",settings.read().endpoint.toString());
    }
    @Test public void unopenedQuestionCanBePreAnalyzedAndAutoSubmitsWhenUnlocked()throws Exception {
        JSONObject preSpec=RainApi.object("problemId","pre","problemType",1,"body","未开放题目","options",new JSONArray("[{\"key\":\"A\",\"value\":\"甲\"},{\"key\":\"B\",\"value\":\"乙\"}]"));
        quiz.deck("pres2",RainApi.object("slides",new JSONArray().put(RainApi.object("problem",preSpec))));
        LessonQuiz.Question pre=quiz.get("pre");assertFalse(pre.opened);
        configure(true);new AiSettings(activity).saveAutoSubmit(true,AiSettings.AUTO_DELAY_FIXED,0,50);
        sheet=new ClassroomQuizDialog(activity,api,quiz,worker,current::get);
        sheet.setAiFactory((config,ua)->new AiClient(config,ua,new OkHttpClient.Builder().addInterceptor(chain->{Buffer buffer=new Buffer();chain.request().body().writeTo(buffer);try{JSONObject request=new JSONObject(buffer.readUtf8());JSONObject question=new JSONObject(request.getJSONArray("messages").getJSONObject(1).getString("content"));JSONObject answer=RainApi.object("schema_version",1,"question_token",question.getString("question_token"),"problem_type",1,"status","answered","answer",RainApi.object("option_keys",new JSONArray().put("B"),"blank_values",new JSONArray(),"text",""),"explanation","提前分析","confidence",.9);String body=RainApi.object("choices",new JSONArray().put(RainApi.object("finish_reason","stop","message",RainApi.object("content",answer.toString())))).toString();return new Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("OK").body(ResponseBody.create(body,MediaType.get("application/json"))).build();}catch(Exception e){throw new java.io.IOException(e);}})));
        sheet.show("pre");ShadowLooper.idleMainLooper();
        click("AI 分析");
        waitFor(()->find("已自动填入，尚未提交")!=null);
        assertEquals(java.util.Collections.singleton("B"),pre.selected);
        assertEquals(0,api.submissions);
        root().findViewWithTag("card-close").performClick();ShadowLooper.idleMainLooper();
        assertNotNull(find("草稿已就绪，老师开放题目后将按设定延迟自动提交"));
        quiz.ingest(RainApi.object("op","unlockproblem","problem",RainApi.object("prob","pre","dt",1800000000000L,"limit",60)));
        sheet.changed();ShadowLooper.idleMainLooper();
        waitFor(()->pre.submitted);
        assertEquals(1,api.submissions);
    }
    @Test public void autoSubmitRespectsRatioDelayAndCanBeCancelled()throws Exception {
        configure(false);new AiSettings(activity).saveAutoSubmit(true,AiSettings.AUTO_DELAY_RATIO,0,50);
        show();
        click("A. 甲");
        ShadowLooper.idleMainLooper();
        assertEquals(0,api.submissions);
        View cancelBtn=root().findViewWithTag("cancel-auto-submit");assertNotNull(cancelBtn);assertEquals(View.VISIBLE,cancelBtn.getVisibility());
        cancelBtn.performClick();ShadowLooper.idleMainLooper();
        ShadowLooper.idleMainLooper(35,TimeUnit.SECONDS);
        assertEquals(0,api.submissions);assertFalse(q.submitted);
    }
    @Test public void autoFillDefaultsOnAndAutoSubmitAfterFillVisibilityAndExecutionWork() throws Exception {
        AiSettings settings=new AiSettings(activity);
        assertTrue(settings.preview().autoFill);
        assertFalse(settings.preview().autoSubmitAfterFill);
        settingsDialog=new AiSettingsDialog(activity,settings,worker,()->{});
        settingsDialog.show();
        android.widget.CheckBox fillBox=root().findViewWithTag("ai-auto-fill");
        android.widget.CheckBox subFillBox=root().findViewWithTag("ai-auto-submit-after-fill");
        assertNotNull(fillBox); assertNotNull(subFillBox);
        assertTrue(fillBox.isChecked());
        assertEquals(View.VISIBLE,subFillBox.getVisibility());
        fillBox.setChecked(false); ShadowLooper.idleMainLooper();
        assertEquals(View.GONE,subFillBox.getVisibility());
        fillBox.setChecked(true); ShadowLooper.idleMainLooper();
        assertEquals(View.VISIBLE,subFillBox.getVisibility());
        settingsDialog.close();

        configure(true);
        settings.saveAutoSubmitAfterFill(true);
        show();
        click("AI 分析");
        waitFor(()->q.submitted);
        assertEquals(java.util.Collections.singleton("B"),q.selected);
        assertEquals(1,api.submissions);
    }
}
