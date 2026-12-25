package com.ykt.assistant;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.android.controller.ServiceController;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowService;

import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk={28,35})
public class ExportForegroundServiceTest {

    @Test public void startsInForegroundCreatesChannelUpdatesAndStopsCleanly() {
        Context app=RuntimeEnvironment.getApplication();
        Intent startIntent=new Intent(app,ExportForegroundService.class)
            .setAction(ExportForegroundService.ACTION_START)
            .putExtra(ExportForegroundService.EXTRA_TITLE,"正在批量导出课件")
            .putExtra(ExportForegroundService.EXTRA_DETAIL,"共 3 节课堂")
            .putExtra(ExportForegroundService.EXTRA_PROGRESS,10)
            .putExtra(ExportForegroundService.EXTRA_INDETERMINATE,false);

        ServiceController<ExportForegroundService> controller=Robolectric.buildService(ExportForegroundService.class,startIntent).create().startCommand(0,1);
        ExportForegroundService service=controller.get();
        ShadowService shadow=Shadows.shadowOf(service);

        assertTrue(ExportForegroundService.isRunning());
        assertEquals(ExportForegroundService.NOTIFICATION_ID,shadow.getLastForegroundNotificationId());
        Notification notif=shadow.getLastForegroundNotification();
        assertNotNull(notif);
        assertEquals("正在批量导出课件",notif.extras.getCharSequence(Notification.EXTRA_TITLE));
        assertEquals("共 3 节课堂",notif.extras.getCharSequence(Notification.EXTRA_TEXT));

        NotificationManager nm=(NotificationManager)app.getSystemService(Context.NOTIFICATION_SERVICE);
        NotificationChannel channel=nm.getNotificationChannel(ExportForegroundService.CHANNEL_ID);
        assertNotNull(channel);
        assertEquals(NotificationManager.IMPORTANCE_LOW,channel.getImportance());

        // Progress update at 100% bypasses throttle and posts updated notification
        ExportForegroundService.update(app,"正在批量导出课件 (100%)","已完成",100,false);
        assertTrue(ExportForegroundService.isRunning());

        // Timeout or explicit stop clears running state
        service.onTimeout(1,ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);
        assertFalse(ExportForegroundService.isRunning());
        assertTrue(shadow.isStoppedBySelf());

        controller.destroy();
        assertFalse(ExportForegroundService.isRunning());
    }

    @Test public void stopActionDoesNotEnterForeground() {
        Context app=RuntimeEnvironment.getApplication();
        Intent stopIntent=new Intent(app,ExportForegroundService.class).setAction(ExportForegroundService.ACTION_STOP);
        ServiceController<ExportForegroundService> controller=Robolectric.buildService(ExportForegroundService.class,stopIntent).create().startCommand(0,1);
        ShadowService shadow=Shadows.shadowOf(controller.get());
        assertFalse(ExportForegroundService.isRunning());
        assertTrue(shadow.isStoppedBySelf());
        controller.destroy();
    }
}
