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
import android.os.SystemClock;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Lightweight dataSync foreground service keeping single and batch slide exports alive
 * when the user switches apps or locks the screen.
 */
public final class ExportForegroundService extends Service {
    static final String CHANNEL_ID="ykt_export_progress";
    static final int NOTIFICATION_ID=4102;
    static final String ACTION_START="com.ykt.assistant.action.EXPORT_START";
    static final String ACTION_STOP="com.ykt.assistant.action.EXPORT_STOP";
    static final String EXTRA_TITLE="title";
    static final String EXTRA_DETAIL="detail";
    static final String EXTRA_PROGRESS="progress";
    static final String EXTRA_INDETERMINATE="indeterminate";

    private static final AtomicBoolean RUNNING=new AtomicBoolean();
    private static final AtomicLong LAST_NOTIFY_MS=new AtomicLong();

    static boolean isRunning() {
        return RUNNING.get();
    }

    static void start(Context context,String title,String detail) {
        if(context==null) return;
        Context app=context.getApplicationContext();
        Intent intent=new Intent(app,ExportForegroundService.class);
        intent.setAction(ACTION_START);
        intent.putExtra(EXTRA_TITLE,title==null||title.isEmpty()?"正在导出课件":title);
        intent.putExtra(EXTRA_DETAIL,detail==null?"":detail);
        intent.putExtra(EXTRA_PROGRESS,0);
        intent.putExtra(EXTRA_INDETERMINATE,true);
        LAST_NOTIFY_MS.set(0);
        try {
            app.startForegroundService(intent);
        } catch(Exception ignored) {
            // Gracefully degrade if the OS disallows foreground start from background.
        }
    }

    static void update(Context context,String title,String detail,int progress,boolean indeterminate) {
        if(context==null||!RUNNING.get()) return;
        int clamped=Math.max(0,Math.min(100,progress));
        long now=SystemClock.elapsedRealtime();
        long prev=LAST_NOTIFY_MS.get();
        if(clamped<100&&now-prev<500) return;
        if(!LAST_NOTIFY_MS.compareAndSet(prev,now)) return;
        try {
            Context app=context.getApplicationContext();
            NotificationManager nm=(NotificationManager)app.getSystemService(Context.NOTIFICATION_SERVICE);
            if(nm==null) return;
            ensureChannel(nm);
            nm.notify(NOTIFICATION_ID,buildNotification(app,title,detail,clamped,indeterminate));
        } catch(Exception ignored) {}
    }

    static void stop(Context context) {
        RUNNING.set(false);
        LAST_NOTIFY_MS.set(0);
        if(context==null) return;
        Context app=context.getApplicationContext();
        try {
            app.stopService(new Intent(app,ExportForegroundService.class));
        } catch(Exception ignored) {}
        try {
            NotificationManager nm=(NotificationManager)app.getSystemService(Context.NOTIFICATION_SERVICE);
            if(nm!=null) nm.cancel(NOTIFICATION_ID);
        } catch(Exception ignored) {}
    }

    static Notification buildNotification(Context context,String title,String detail,int progress,boolean indeterminate) {
        int clamped=Math.max(0,Math.min(100,progress));
        Intent open=new Intent(context,MainActivity.class);
        open.setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP|Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent pending=PendingIntent.getActivity(context,0,open,PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);
        Notification.Builder builder=new Notification.Builder(context,CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(title==null||title.isEmpty()?"正在导出课件":title)
            .setContentText(detail==null?"":detail)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(pending)
            .setProgress(100,clamped,indeterminate);
        if(Build.VERSION.SDK_INT>=Build.VERSION_CODES.S) {
            builder.setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE);
        }
        return builder.build();
    }

    static void ensureChannel(NotificationManager nm) {
        if(nm==null) return;
        if(nm.getNotificationChannel(CHANNEL_ID)!=null) return;
        NotificationChannel channel=new NotificationChannel(CHANNEL_ID,"课件导出进度",NotificationManager.IMPORTANCE_LOW);
        channel.setDescription("在后台导出单份或批量雨课堂课件时保持任务稳定运行");
        channel.setShowBadge(false);
        nm.createNotificationChannel(channel);
    }

    @Override public int onStartCommand(Intent intent,int flags,int startId) {
        if(intent!=null&&ACTION_STOP.equals(intent.getAction())) {
            RUNNING.set(false);
            stopSelf();
            return START_NOT_STICKY;
        }
        NotificationManager nm=(NotificationManager)getSystemService(Context.NOTIFICATION_SERVICE);
        ensureChannel(nm);
        String title=intent==null?null:intent.getStringExtra(EXTRA_TITLE);
        String detail=intent==null?null:intent.getStringExtra(EXTRA_DETAIL);
        int progress=intent==null?0:intent.getIntExtra(EXTRA_PROGRESS,0);
        boolean indeterminate=intent==null||intent.getBooleanExtra(EXTRA_INDETERMINATE,true);
        Notification notification=buildNotification(this,title,detail,progress,indeterminate);
        try {
            if(Build.VERSION.SDK_INT>=Build.VERSION_CODES.Q) {
                startForeground(NOTIFICATION_ID,notification,ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);
            } else {
                startForeground(NOTIFICATION_ID,notification);
            }
            RUNNING.set(true);
        } catch(Exception ignored) {
            RUNNING.set(false);
            stopSelf();
        }
        return START_NOT_STICKY;
    }

    @Override public void onTimeout(int startId,int fgsType) {
        RUNNING.set(false);
        stopSelf();
    }

    @Override public void onDestroy() {
        RUNNING.set(false);
        try { stopForeground(STOP_FOREGROUND_REMOVE); } catch(Exception ignored) {}
        super.onDestroy();
    }

    @Override public IBinder onBind(Intent intent) {
        return null;
    }
}
