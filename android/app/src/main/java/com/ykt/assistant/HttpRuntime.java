package com.ykt.assistant;

import okhttp3.ConnectionPool;
import okhttp3.Dispatcher;
import okhttp3.OkHttpClient;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/** Shared OkHttp transport runtime and isolated execution lanes for realtime, background, and export work. */
final class HttpRuntime {
    private static final OkHttpClient SHARED=createSharedClient();

    private HttpRuntime() {}

    private static OkHttpClient createSharedClient() {
        Dispatcher dispatcher=new Dispatcher();
        dispatcher.setMaxRequests(32);
        dispatcher.setMaxRequestsPerHost(8);
        return new OkHttpClient.Builder()
            .connectionPool(new ConnectionPool(8,5,TimeUnit.MINUTES))
            .dispatcher(dispatcher)
            .build();
    }

    static OkHttpClient sharedClient() { return SHARED; }

    static OkHttpClient.Builder newClientBuilder() { return SHARED.newBuilder(); }

    static ThreadFactory namedDaemonFactory(String prefix) {
        AtomicInteger seq=new AtomicInteger(1);
        return runnable -> {
            Thread thread=new Thread(runnable,prefix+"-"+seq.getAndIncrement());
            thread.setDaemon(true);
            return thread;
        };
    }

    static ExecutorService fixedPool(int threads,String prefix) {
        return Executors.newFixedThreadPool(Math.max(1,threads),namedDaemonFactory(prefix));
    }

    /** Isolated Activity-scoped worker lanes so bulk exports cannot starve classroom check-in or quiz submits. */
    static final class Pools {
        final ExecutorService realtime;
        final ExecutorService background;
        final ExecutorService export;

        Pools() {
            this(4,3,2);
        }

        Pools(int realtimeThreads,int backgroundThreads,int exportThreads) {
            this.realtime=fixedPool(realtimeThreads,"ykt-realtime");
            this.background=fixedPool(backgroundThreads,"ykt-bg");
            this.export=fixedPool(exportThreads,"ykt-export");
        }

        boolean isShutdown() {
            return realtime.isShutdown()&&background.isShutdown()&&export.isShutdown();
        }

        void shutdownNow() {
            realtime.shutdownNow();
            background.shutdownNow();
            export.shutdownNow();
        }
    }
}
