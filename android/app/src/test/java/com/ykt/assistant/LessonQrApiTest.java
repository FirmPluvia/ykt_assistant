package com.ykt.assistant;

import org.junit.Test;
import org.json.JSONObject;
import okhttp3.mockwebserver.*;
import static org.junit.Assert.*;

public class LessonQrApiTest {
    private static final String QR="https://www.yuketang.cn/api/v3/lesson/check-in/dynamic-qr-code?sig=a%2Fb%3D&time=1700000000";
    @Test public void dynamicQrPostsCompleteUrlWithOwnAccountCookieAndNoClassroomBearer() throws Exception {
        try(MockWebServer server=new MockWebServer()) { server.start(); RainApi api=new RainApi(server.url("/"),new RainApiTest.Store()); api.importLoginCookies("sessionid=own-fixture; csrftoken=own-csrf"); server.enqueue(new MockResponse().setBody("{\"data\":{\"value\":\"1801803512884878080\"}}")); assertEquals("1801803512884878080",api.resolveLessonQr(LessonQr.parse(QR,0))); RecordedRequest request=server.takeRequest(); assertEquals("POST",request.getMethod()); assertEquals("/api/v3/app/scan",request.getPath()); assertEquals(QR,new JSONObject(request.getBody().readUtf8()).getString("url")); assertTrue(request.getHeader("Cookie").contains("sessionid=own-fixture")); assertEquals("own-csrf",request.getHeader("x-csrftoken")); assertNull(request.getHeader("Authorization")); assertNull(api.lesson()); api.close(); }
    }
    @Test public void v2DynamicQrScanAndVerifyPostsQrContentAndQrTime() throws Exception {
        String v2="https://www.yuketang.cn/api/v3/lesson/check-in/dynamic-qr-code?c=abc&t=1797214650549&s=7A0DBF344F202F70&v=2";
        try(MockWebServer server=new MockWebServer()) {
            server.start(); RainApi api=new RainApi(server.url("/"),new RainApiTest.Store());
            api.importLoginCookies("sessionid=own-fixture; csrftoken=own-csrf");
            server.enqueue(new MockResponse().setBody("{\"code\":0,\"data\":{\"flow\":\"normal\",\"type\":\"dynamic_checkin\",\"value\":\"1840272410613133056\"}}"));
            server.enqueue(new MockResponse().setBody("{\"code\":0,\"msg\":\"OK\",\"data\":{\"ticket\":\"qr-ticket-123\"}}"));
            server.enqueue(new MockResponse().setHeader("set-auth","bearer-jwt").setBody("{\"code\":0,\"data\":{\"lessonToken\":\"ws-jwt\",\"identityId\":\"9001\"}}"));
            RainApi.QrScanResult scan=api.scanLessonQr(LessonQr.parse(v2,0));
            assertTrue(scan.isDynamicCheckin());
            assertEquals("1840272410613133056",scan.lessonId);
            String ticket=api.verifyDynamicQr(scan.url);
            assertEquals("qr-ticket-123",ticket);
            api.checkin(scan.lessonId,ticket);
            RecordedRequest scanReq=server.takeRequest();
            assertEquals("/api/v3/app/scan",scanReq.getPath());
            assertEquals("v3",scanReq.getHeader("x-app-flow"));
            assertEquals("1.3.7",scanReq.getHeader("version"));
            RecordedRequest verifyReq=server.takeRequest();
            assertEquals("/api/v3/app/qr-code/verify",verifyReq.getPath());
            JSONObject verifyBody=new JSONObject(verifyReq.getBody().readUtf8());
            assertEquals(v2,verifyBody.getString("qrContent"));
            assertTrue(verifyBody.getLong("qrTime")>0);
            RecordedRequest checkinReq=server.takeRequest();
            assertEquals("/api/v3/lesson/checkin",checkinReq.getPath());
            assertEquals("qr-ticket-123",new JSONObject(checkinReq.getBody().readUtf8()).getString("ticket"));
            api.close();
        }
    }
    @Test public void directIdDoesNotSendAParseOrCheckinRequest() throws Exception {
        try(MockWebServer server=new MockWebServer()) { server.start(); RainApi api=new RainApi(server.url("/"),new RainApiTest.Store()); assertEquals("123456",api.resolveLessonQr(LessonQr.parse("123456",0))); assertEquals(0,server.getRequestCount()); assertNull(api.lesson()); api.close(); }
    }
    @Test public void expiredOrMalformedQrDoesNotProduceLessonCredentials() throws Exception {
        try(MockWebServer server=new MockWebServer()) { server.start(); RainApi api=new RainApi(server.url("/"),new RainApiTest.Store()); server.enqueue(new MockResponse().setBody("{\"code\":51203}")); try { api.resolveLessonQr(LessonQr.parse(QR,0)); fail(); } catch(RainApi.Failure expected) { assertEquals(51203,expected.code); }
            for(String response:new String[]{"{\"data\":{\"value\":0}}","{\"data\":{\"value\":\"classroom-123\"}}","{\"data\":{}}"}) { server.enqueue(new MockResponse().setBody(response)); try { api.resolveLessonQr(LessonQr.parse(QR,0)); fail(); } catch(RainApi.Failure expected) { assertEquals(502,expected.code); } }
            assertNull(api.lesson()); api.close(); }
    }
}
