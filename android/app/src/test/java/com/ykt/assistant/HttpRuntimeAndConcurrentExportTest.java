package com.ykt.assistant;

import android.content.Context;
import okhttp3.OkHttpClient;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import java.io.File;
import java.io.InterruptedIOException;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Enumeration;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=28)
public class HttpRuntimeAndConcurrentExportTest {
    private static final byte[] PNG_1X1=Base64.getDecoder().decode(
        "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mP8/x8AAwMCAO+a4n8AAAAASUVORK5CYII="
    );

    @Test public void derivedHttpClientsShareConnectionPoolAndDispatcher() {
        OkHttpClient a=HttpRuntime.newClientBuilder().readTimeout(15,TimeUnit.SECONDS).build();
        OkHttpClient b=HttpRuntime.newClientBuilder().readTimeout(30,TimeUnit.SECONDS).build();
        assertSame(HttpRuntime.sharedClient().connectionPool(),a.connectionPool());
        assertSame(a.connectionPool(),b.connectionPool());
        assertSame(a.dispatcher(),b.dispatcher());
        assertEquals(15_000,a.readTimeoutMillis());
        assertEquals(30_000,b.readTimeoutMillis());
    }

    @Test public void isolatedPoolsPreventExportSaturationFromBlockingRealtimeLane() throws Exception {
        HttpRuntime.Pools pools=new HttpRuntime.Pools(2,1,1);
        CountDownLatch exportStarted=new CountDownLatch(1);
        CountDownLatch releaseExport=new CountDownLatch(1);
        CountDownLatch realtimeDone=new CountDownLatch(1);
        try {
            pools.export.execute(() -> {
                exportStarted.countDown();
                try { releaseExport.await(5,TimeUnit.SECONDS); } catch(InterruptedException ignored) {}
            });
            assertTrue(exportStarted.await(3,TimeUnit.SECONDS));
            pools.realtime.execute(realtimeDone::countDown);
            assertTrue("realtime lane must not be blocked by export lane",realtimeDone.await(3,TimeUnit.SECONDS));
        } finally {
            releaseExport.countDown();
            pools.shutdownNow();
        }
    }

    @Test public void slideExporterFetchesConcurrentlyWhilePreservingExactPageOrder() throws Exception {
        Context context=RuntimeEnvironment.getApplication();
        File folder=new File(context.getCacheDir(),"concurrent-slide-test-"+System.nanoTime());
        JSONArray slides=new JSONArray();
        for(int i=1;i<=6;i++) slides.put(RainApi.object("id","s"+i,"index",i));
        JSONObject deck=RainApi.object("title","并发测试","slides",slides);

        AtomicInteger inFlight=new AtomicInteger();
        AtomicInteger maxInFlight=new AtomicInteger();
        CountDownLatch parallelObserved=new CountDownLatch(2);
        try {
            File zip=SlideExporter.buildFile(slide -> {
                int idx=slide.getInt("index");
                int active=inFlight.incrementAndGet();
                maxInFlight.accumulateAndGet(active,Math::max);
                parallelObserved.countDown();
                parallelObserved.await(2,TimeUnit.SECONDS);
                // Reverse sleep so later pages finish before earlier pages
                Thread.sleep((7-idx)*10L);
                inFlight.decrementAndGet();
                byte[] marker=("PAGE-"+idx).getBytes(StandardCharsets.UTF_8);
                byte[] out=new byte[PNG_1X1.length+marker.length];
                System.arraycopy(PNG_1X1,0,out,0,PNG_1X1.length);
                System.arraycopy(marker,0,out,PNG_1X1.length,marker.length);
                return out;
            },deck,"zip",folder,null,() -> false);

            assertTrue("expected concurrent fetching (>1 in flight)",maxInFlight.get()>=2);
            assertTrue("concurrency must stay bounded",maxInFlight.get()<=SlideExporter.MAX_FETCH_CONCURRENCY);

            Map<String,String> contents=new LinkedHashMap<>();
            try(ZipFile zf=new ZipFile(zip)) {
                Enumeration<? extends ZipEntry> e=zf.entries();
                while(e.hasMoreElements()) {
                    ZipEntry entry=e.nextElement();
                    byte[] bytes=zf.getInputStream(entry).readAllBytes();
                    String tail=new String(bytes,PNG_1X1.length,bytes.length-PNG_1X1.length,StandardCharsets.UTF_8);
                    contents.put(entry.getName(),tail);
                }
            }
            assertEquals(6,contents.size());
            for(int i=1;i<=6;i++) {
                assertEquals("PAGE-"+i,contents.get(String.format("00%d.png",i)));
            }
        } finally {
            SlideExporter.cleanup(folder);
        }
    }

    @Test public void slideExporterConcurrentFetchAbortsQuicklyOnCancel() throws Exception {
        Context context=RuntimeEnvironment.getApplication();
        File folder=new File(context.getCacheDir(),"concurrent-cancel-test-"+System.nanoTime());
        JSONArray slides=new JSONArray();
        for(int i=1;i<=4;i++) slides.put(RainApi.object("id","s"+i));
        JSONObject deck=RainApi.object("title","取消测试","slides",slides);
        AtomicBoolean cancelled=new AtomicBoolean(false);
        try {
            SlideExporter.buildFile(slide -> {
                cancelled.set(true);
                throw new InterruptedIOException("下载已取消");
            },deck,"zip",folder,null,cancelled::get);
            fail("expected InterruptedIOException");
        } catch(InterruptedIOException expected) {
            assertTrue(expected.getMessage().contains("取消"));
        } catch(Exception other) {
            fail("unexpected exception: "+other);
        } finally {
            SlideExporter.cleanup(folder);
        }
    }

    @Test public void slideExporterRetriesTransientFailureAndPreservesOrder() throws Exception {
        Context context=RuntimeEnvironment.getApplication();
        File folder=new File(context.getCacheDir(),"retry-test-"+System.nanoTime());
        JSONArray slides=new JSONArray();
        for(int i=1;i<=3;i++) slides.put(RainApi.object("id","s"+i,"index",i));
        JSONObject deck=RainApi.object("title","重试测试","slides",slides);
        AtomicInteger page2Attempts=new AtomicInteger();
        try {
            File zip=SlideExporter.buildFile(slide -> {
                int idx=slide.getInt("index");
                if(idx==2&&page2Attempts.incrementAndGet()==1) {
                    throw new java.io.IOException("transient timeout");
                }
                byte[] tag=("P"+idx).getBytes(StandardCharsets.UTF_8);
                byte[] data=new byte[PNG_1X1.length+tag.length];
                System.arraycopy(PNG_1X1,0,data,0,PNG_1X1.length);
                System.arraycopy(tag,0,data,PNG_1X1.length,tag.length);
                return data;
            },deck,"zip",folder,null,() -> false);
            assertEquals(2,page2Attempts.get());
            assertTrue(zip.exists());
            try(ZipFile zf=new ZipFile(zip)) {
                assertEquals(3,zf.size());
                assertNotNull(zf.getEntry("001.png"));
                assertNotNull(zf.getEntry("002.png"));
                assertNotNull(zf.getEntry("003.png"));
            }
        } finally {
            SlideExporter.cleanup(folder);
        }
    }
}
