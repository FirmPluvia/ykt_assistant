package com.ykt.assistant;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.IBinder;
import android.os.PowerManager;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Foreground service + bounded partial WakeLock that keeps the classroom WebSocket
 * connection and pending auto-submit countdowns alive when the app is in background
 * or the screen is locked.
 */
public final class AutoSubmitKeepAliveService extends Service {
    static final String CHANNEL_ID="ykt_autosubmit_keepalive";
    static final int NOTIFICATION_ID=4103;
    static final String ACTION_START="com.ykt.assistant.action.AUTOSUBMIT_START";
    static final String ACTION_STOP="com.ykt.assistant.action.AUTOSUBMIT_STOP";
    static final String EXTRA_TITLE="title";
    static final String EXTRA_DETAIL="detail";
    private static final long MIN_WAKELOCK_MS=30_000L;
    private static final long MAX_WAKELOCK_MS=10*60_000L;

    private static final AtomicBoolean RUNNING=new AtomicBoolean();
    private static final Object LOCK=new Object();
    private static PowerManager.WakeLock wakeLock;

    static boolean isRunning() {
        return RUNNING.get();
    }

    static boolean isWakeLockHeld() {
        synchronized(LOCK) {
            return wakeLock!=null&&wakeLock.isHeld();
        }
    }

    static long clampWakeLockMs(long delayMs) {
        long requested=Math.max(0L,delayMs)+15_000L;
        return Math.max(MIN_WAKELOCK_MS,Math.min(MAX_WAKELOCK_MS,requested));
    }

    static void start(Context context,String title,String detail) {
        if(context==null) return;
        Context app=context.getApplicationContext();
        String safeTitle=title==null||title.isEmpty()?"课堂自动提交守护中":title;
        String safeDetail=detail==null||detail.isEmpty()?"保持课堂连接，题目开放后将按设定延迟自动提交":detail;
        if(RUNNING.get()) {
            update(app,safeTitle,safeDetail);
            return;
        }
        Intent intent=new Intent(app,AutoSubmitKeepAliveService.class);
        intent.setAction(ACTION_START);
        intent.putExtra(EXTRA_TITLE,safeTitle);
        intent.putExtra(EXTRA_DETAIL,safeDetail);
        try {
            app.startForegroundService(intent);
        } catch(Exception ignored) {
            // Gracefully degrade if OS restricts background foreground-service start.
        }
    }

    static void startWithWakeLock(Context context,String title,String detail,long delayMs) {
        if(context==null) return;
        acquireWakeLock(context,clampWakeLockMs(delayMs));
        start(context,title,detail);
    }

    static void acquireWakeLock(Context context,long timeoutMs) {
        if(context==null) return;
        long clamped=Math.max(MIN_WAKELOCK_MS,Math.min(MAX_WAKELOCK_MS,timeoutMs));
        synchronized(LOCK) {
            try {
                PowerManager pm=(PowerManager)context.getApplicationContext().getSystemService(Context.POWER_SERVICE);
                if(pm==null) return;
                if(wakeLock==null) {
                    wakeLock=pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK,"ykt_assistant:autosubmit");
                    wakeLock.setReferenceCounted(false);
                }
                wakeLock.acquire(clamped);
            } catch(Exception ignored) {}
        }
    }

    static void releaseWakeLock() {
        synchronized(LOCK) {
            try {
                if(wakeLock!=null&&wakeLock.isHeld()) wakeLock.release();
            } catch(Exception ignored) {}
        }
    }

    static void update(Context context,String title,String detail) {
        if(context==null||!RUNNING.get()) return;
        try {
            Context app=context.getApplicationContext();
            NotificationManager nm=(NotificationManager)app.getSystemService(Context.NOTIFICATION_SERVICE);
            if(nm==null) return;
            ensureChannel(nm);
            nm.notify(NOTIFICATION_ID,buildNotification(app,title,detail));
        } catch(Exception ignored) {}
    }

    static void stop(Context context) {
        RUNNING.set(false);
        releaseWakeLock();
        if(context==null) return;
        Context app=context.getApplicationContext();
        try {
            app.stopService(new Intent(app,AutoSubmitKeepAliveService.class));
        } catch(Exception ignored) {}
        try {
            NotificationManager nm=(NotificationManager)app.getSystemService(Context.NOTIFICATION_SERVICE);
            if(nm!=null) nm.cancel(NOTIFICATION_ID);
        } catch(Exception ignored) {}
    }

    static Notification buildNotification(Context context,String title,String detail) {
        Intent open=new Intent(context,MainActivity.class);
        open.setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP|Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent pending=PendingIntent.getActivity(context,1,open,PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);
        Notification.Builder builder=new Notification.Builder(context,CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_popup_sync)
            .setContentTitle(title==null||title.isEmpty()?"课堂自动提交守护中":title)
            .setContentText(detail==null||detail.isEmpty()?"保持课堂连接，等待题目开放":detail)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(pending);
        if(Build.VERSION.SDK_INT>=Build.VERSION_CODES.S) {
            builder.setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE);
        }
        return builder.build();
    }

    static void ensureChannel(NotificationManager nm) {
        if(nm==null) return;
        if(nm.getNotificationChannel(CHANNEL_ID)!=null) return;
        NotificationChannel channel=new NotificationChannel(CHANNEL_ID,"课堂自动提交保活",NotificationManager.IMPORTANCE_LOW);
        channel.setDescription("开启自动提交题目后，在后台或息屏时保持课堂连接与定时提交");
        channel.setShowBadge(false);
        nm.createNotificationChannel(channel);
    }

    @Override public int onStartCommand(Intent intent,int flags,int startId) {
        if(intent!=null&&ACTION_STOP.equals(intent.getAction())) {
            RUNNING.set(false);
            releaseWakeLock();
            stopSelf();
            return START_NOT_STICKY;
        }
        NotificationManager nm=(NotificationManager)getSystemService(Context.NOTIFICATION_SERVICE);
        ensureChannel(nm);
        String title=intent==null?null:intent.getStringExtra(EXTRA_TITLE);
        String detail=intent==null?null:intent.getStringExtra(EXTRA_DETAIL);
        Notification notification=buildNotification(this,title,detail);
        try {
            if(Build.VERSION.SDK_INT>=Build.VERSION_CODES.Q) {
                startForeground(NOTIFICATION_ID,notification,ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);
            } else {
                startForeground(NOTIFICATION_ID,notification);
            }
            RUNNING.set(true);
        } catch(Exception ignored) {
            RUNNING.set(false);
            releaseWakeLock();
            stopSelf();
        }
        return START_NOT_STICKY;
    }

    @Override public void onTimeout(int startId,int fgsType) {
        RUNNING.set(false);
        releaseWakeLock();
        stopSelf();
    }

    @Override public void onDestroy() {
        RUNNING.set(false);
        releaseWakeLock();
        try { stopForeground(STOP_FOREGROUND_REMOVE); } catch(Exception ignored) {}
        super.onDestroy();
    }

    @Override public IBinder onBind(Intent intent) {
        return null;
    }
}
