package com.ykt.assistant;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.android.controller.ServiceController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.LooperMode;
import org.robolectric.shadows.ShadowLooper;
import org.robolectric.shadows.ShadowService;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk={28,35})
@LooperMode(LooperMode.Mode.PAUSED)
public class AutoSubmitKeepAliveTest {

    public static class KeepAliveHost extends MainActivity {
        StubApi stub;
        @Override protected RainApi createStartupApi() throws Exception { stub=new StubApi(); return stub; }
        @Override protected void checkForUpdates(boolean manual) {}
    }

    static final class StubApi extends RainApi {
        int connectAttempts;
        final AtomicInteger submissions=new AtomicInteger();
        Events events;
        StubApi() throws Exception { super(okhttp3.HttpUrl.get("https://www.yuketang.cn/"),new RainApiTest.Store()); }
        @Override public String lesson() { return "lesson-bg"; }
        @Override public boolean isClassroomConnected() { return false; }
        @Override public boolean isClassroomConnecting() { return false; }
        @Override public void connect(Events e) { connectAttempts++; events=e; }
        @Override public JSONObject submitAnswer(LessonQuiz.Submission submission) { submissions.incrementAndGet(); return new JSONObject(); }
    }

    @Test public void serviceStartsInForegroundHoldsAndReleasesWakeLockAndHandlesTimeout() {
        Context app=RuntimeEnvironment.getApplication();
        assertEquals(30_000L,AutoSubmitKeepAliveService.clampWakeLockMs(0));
        assertEquals(45_000L,AutoSubmitKeepAliveService.clampWakeLockMs(30_000L));
        assertEquals(600_000L,AutoSubmitKeepAliveService.clampWakeLockMs(900_000L));

        Intent startIntent=new Intent(app,AutoSubmitKeepAliveService.class)
            .setAction(AutoSubmitKeepAliveService.ACTION_START)
            .putExtra(AutoSubmitKeepAliveService.EXTRA_TITLE,"课堂自动提交守护中")
            .putExtra(AutoSubmitKeepAliveService.EXTRA_DETAIL,"题目已开放，将在 5 秒后自动提交");

        ServiceController<AutoSubmitKeepAliveService> controller=Robolectric.buildService(AutoSubmitKeepAliveService.class,startIntent).create().startCommand(0,1);
        AutoSubmitKeepAliveService service=controller.get();
        ShadowService shadow=Shadows.shadowOf(service);

        assertTrue(AutoSubmitKeepAliveService.isRunning());
        assertEquals(AutoSubmitKeepAliveService.NOTIFICATION_ID,shadow.getLastForegroundNotificationId());
        Notification notif=shadow.getLastForegroundNotification();
        assertNotNull(notif);
        assertEquals("课堂自动提交守护中",notif.extras.getCharSequence(Notification.EXTRA_TITLE));

        NotificationManager nm=(NotificationManager)app.getSystemService(Context.NOTIFICATION_SERVICE);
        NotificationChannel channel=nm.getNotificationChannel(AutoSubmitKeepAliveService.CHANNEL_ID);
        assertNotNull(channel);
        assertEquals(NotificationManager.IMPORTANCE_LOW,channel.getImportance());

        AutoSubmitKeepAliveService.acquireWakeLock(app,40_000L);
        assertTrue(AutoSubmitKeepAliveService.isWakeLockHeld());

        service.onTimeout(1,ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);
        assertFalse(AutoSubmitKeepAliveService.isRunning());
        assertFalse(AutoSubmitKeepAliveService.isWakeLockHeld());
        assertTrue(shadow.isStoppedBySelf());

        controller.destroy();
    }

    @Test public void armedAutoSubmitKeepsReconnectAliveAndSubmitsInBackground() throws Exception {
        Context app=RuntimeEnvironment.getApplication();
        app.getSharedPreferences("native_preferences",0).edit().clear().commit();
        new AiSettings(app).saveAutoSubmit(true,AiSettings.AUTO_DELAY_FIXED,0,50);

        ActivityController<KeepAliveHost> controller=Robolectric.buildActivity(KeepAliveHost.class).setup();
        try {
            KeepAliveHost host=controller.get();
            set(host,"user",RainApi.object("user_id","u1","name","测试同学"));
            set(host,"tab",1);
            set(host,"dynamicView",2);

            // Prepare a draft answer before teacher unlocks the problem
            Method ensureQuiz=MainActivity.class.getDeclaredMethod("ensureQuiz");
            ensureQuiz.setAccessible(true);
            LessonQuiz quiz=(LessonQuiz)ensureQuiz.invoke(host);
            quiz.deck("pres-1",RainApi.object("id","pres-1","slides",new JSONArray().put(
                RainApi.object("problem",RainApi.object(
                    "problemId","p-bg",
                    "problemType",1,
                    "body","测试题",
                    "options",new JSONArray().put(RainApi.object("key","A","value","甲"))
                ))
            )));
            LessonQuiz.Question q=quiz.all().get(0);
            q.selected.add("A");

            // Move Activity to background
            controller.pause().stop();
            ShadowLooper.idleMainLooper(5,TimeUnit.SECONDS);
            assertTrue("classroom reconnect should stay alive in background when auto-submit is armed",host.stub.connectAttempts>=1);

            // Teacher unlocks the problem while app is in background
            assertNotNull(host.stub.events);
            host.stub.events.receive(RainApi.object("op","unlockproblem","problem",RainApi.object("prob","p-bg","dt",System.currentTimeMillis(),"limit",60)));
            ShadowLooper.idleMainLooper();

            for(int i=0;i<100;i++) {
                ShadowLooper.idleMainLooper(100,TimeUnit.MILLISECONDS);
                if(host.stub.submissions.get()>=1) break;
                Thread.sleep(10);
            }
            assertEquals("prepared draft should auto-submit even while in background",1,host.stub.submissions.get());
        } finally {
            AutoSubmitKeepAliveService.stop(app);
            controller.destroy();
        }
    }

    private static void set(Object target,String field,Object value) throws Exception {
        Field f=MainActivity.class.getDeclaredField(field);
        f.setAccessible(true);
        f.set(target,value);
    }
}
