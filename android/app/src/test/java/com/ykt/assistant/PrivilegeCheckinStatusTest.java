package com.ykt.assistant;

import android.content.Context;
import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.MockWebServer;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=28)
public class PrivilegeCheckinStatusTest {

    @Test public void parseHandlesAvailableUnavailableAndNullStatesStrictly() throws Exception {
        String okJson="{\"available\":true,\"status\":\"可用\",\"updatedAt\":\"2026-12-26 07:00:12\",\"tasks\":{\"task1\":{\"name\":\"特权入口一\",\"available\":true,\"status\":\"可用\",\"updatedAt\":\"2026-12-26 07:00:05\"},\"task2\":{\"name\":\"特权入口二\",\"available\":false,\"status\":\"不可用\",\"updatedAt\":\"2026-12-26 07:00:12\"}}}";
        PrivilegeCheckinStatus.Snapshot ok=PrivilegeCheckinStatus.parse(okJson,1000L);
        assertEquals(Boolean.TRUE,ok.available);
        assertEquals("可用",ok.status);
        assertEquals(Boolean.TRUE,ok.task1.available);
        assertEquals("可用",ok.task1.status);
        assertEquals(Boolean.FALSE,ok.task2.available);
        assertEquals("不可用",ok.task2.status);
        assertFalse(ok.isTask1Unavailable());

        String downJson="{\"available\":false,\"status\":\"不可用\",\"updatedAt\":\"2026-12-26 07:00:10\",\"tasks\":{\"task1\":{\"name\":\"特权入口一\",\"available\":false,\"status\":\"不可用\",\"updatedAt\":\"2026-12-26 07:00:04\"},\"task2\":{\"name\":\"特权入口二\",\"available\":false,\"status\":\"不可用\",\"updatedAt\":\"2026-12-26 07:00:10\"}}}";
        PrivilegeCheckinStatus.Snapshot down=PrivilegeCheckinStatus.parse(downJson,2000L);
        assertEquals(Boolean.FALSE,down.available);
        assertTrue(down.isTask1Unavailable());

        String errJson="{\"available\":null,\"status\":\"服务异常\",\"updatedAt\":\"2026-12-26 07:00:08\",\"tasks\":{\"task1\":{\"name\":\"特权入口一\",\"available\":null,\"status\":\"服务异常\",\"updatedAt\":\"2026-12-26 07:00:08\"},\"task2\":{\"name\":\"特权入口二\",\"available\":null,\"status\":\"未检测\",\"updatedAt\":null}}}";
        PrivilegeCheckinStatus.Snapshot err=PrivilegeCheckinStatus.parse(errJson,3000L);
        assertNull(err.available);
        assertNull(err.task1.available);
        assertEquals("服务异常",err.task1.status);
        assertEquals("未检测",err.task2.status);
        assertNull(err.task2.updatedAt);
        // Critical: null must NOT be treated as false
        assertFalse(err.isTask1Unavailable());
    }

    @Test public void fetchFromHttpEndpointParsesAndCachesSnapshot() throws Exception {
        PrivilegeCheckinStatus.clearCache();
        try(MockWebServer server=new MockWebServer()) {
            server.enqueue(new MockResponse()
                .setHeader("Content-Type","application/json; charset=utf-8")
                .setBody("{\"available\":false,\"status\":\"不可用\",\"updatedAt\":\"2026-12-26 07:00:10\",\"tasks\":{\"task1\":{\"name\":\"特权入口一\",\"available\":false,\"status\":\"不可用\",\"updatedAt\":\"2026-12-26 07:00:04\"},\"task2\":{\"name\":\"特权入口二\",\"available\":true,\"status\":\"可用\",\"updatedAt\":\"2026-12-26 07:00:10\"}}}"));
            server.start();
            PrivilegeCheckinStatus.Snapshot snap=PrivilegeCheckinStatus.fetch(server.url("/api/status").toString());
            assertTrue(snap.isTask1Unavailable());
            assertEquals("可用",snap.task2.status);
            assertSame(snap,PrivilegeCheckinStatus.cached());
        } finally {
            PrivilegeCheckinStatus.clearCache();
        }
    }

    @Test public void aiSettingsActivePresetNameUpdatesInPlaceAndDrivesAccountStatus() throws Exception {
        Context context=RuntimeEnvironment.getApplication();
        context.getSharedPreferences("ai_settings",0).edit().clear().commit();
        javax.crypto.KeyGenerator g=javax.crypto.KeyGenerator.getInstance("AES");g.init(128);
        javax.crypto.SecretKey key=g.generateKey();
        AiSettings settings=new AiSettings(context,new AiSettings.CipherCodec(create->key));

        assertEquals("未配置",settings.preview().accountStatus());
        AiSettings.Preset first=settings.saveActivePreset("","主力 DeepSeek",AiConfig.PROTOCOL_OPENAI,"https://api.deepseek.com/v1","deepseek-chat","sec-1",false,true,false,true,"",()->false);
        assertEquals("主力 DeepSeek",settings.preview().accountStatus());
        assertEquals(1,settings.presets().size());

        AiSettings.Preset edited=settings.saveActivePreset(first.id,"主力 DeepSeek V3",AiConfig.PROTOCOL_OPENAI,"https://api.deepseek.com/v1","deepseek-reasoner","",false,true,true,true,"",()->false);
        assertEquals(first.id,edited.id);
        assertEquals(1,settings.presets().size());
        assertEquals("主力 DeepSeek V3",settings.preview().accountStatus());
        assertEquals("sec-1",settings.read().key);
    }
}
