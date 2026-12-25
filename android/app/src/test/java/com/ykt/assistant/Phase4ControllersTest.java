package com.ykt.assistant;

import android.app.Dialog;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowDialog;
import org.robolectric.shadows.ShadowLooper;
import java.lang.reflect.Method;

import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=28)
public class Phase4ControllersTest {

    @Test public void authControllerOpensCookieLoginAndSwitchesServiceViaServicePicker() throws Exception {
        MainActivity activity=Robolectric.buildActivity(MainActivity.class).create().start().resume().get();
        try {
            Method openCookieLogin=MainActivity.class.getDeclaredMethod("openCookieLogin");
            openCookieLogin.setAccessible(true);
            openCookieLogin.invoke(activity);
            ShadowLooper.idleMainLooper();

            Dialog cookieDialog=ShadowDialog.getLatestDialog();
            assertNotNull(cookieDialog);
            assertTrue(cookieDialog.isShowing());
            View panel=cookieDialog.getWindow().getDecorView();
            assertNotNull(find(panel,"Cookie 登录"));
            assertNotNull(panel.findViewWithTag("cookie-login-action"));

            // Click server button to open chooseService dialog
            View serverBtn=find(panel,RainApi.SERVICES[0]);
            assertNotNull(serverBtn);
            assertTrue(serverBtn.performClick());
            ShadowLooper.idleMainLooper();

            Dialog picker=ShadowDialog.getLatestDialog();
            assertNotNull(picker);
            assertNotSame(cookieDialog,picker);
            assertNotNull(find(picker.getWindow().getDecorView(),"选择雨课堂版本"));
            picker.dismiss();
            cookieDialog.dismiss();
        } finally {
            activity.finish();
        }
    }

    @Test public void accountManagerControllerOpensEmptyAccountListAndActionHelperRenders() throws Exception {
        MainActivity activity=Robolectric.buildActivity(MainActivity.class).create().start().resume().get();
        try {
            TextView action=UiKit.accountAction(activity,"切换",()->{});
            assertEquals("切换",action.getText().toString());
            assertNotNull(action.getBackground());

            Method openMgr=MainActivity.class.getDeclaredMethod("openAccountManager");
            openMgr.setAccessible(true);
            openMgr.invoke(activity);
            ShadowLooper.idleMainLooper();

            Dialog sheet=ShadowDialog.getLatestDialog();
            assertNotNull(sheet);
            assertTrue(sheet.isShowing());
            View panel=sheet.getWindow().getDecorView();
            assertNotNull(find(panel,"账号管理"));
            assertNotNull(find(panel,"添加账号"));
            sheet.dismiss();
        } finally {
            activity.finish();
        }
    }

    private static View find(View root,String text) {
        if(root instanceof TextView&&text.equals(((TextView)root).getText().toString())) return root;
        if(root instanceof ViewGroup) {
            ViewGroup g=(ViewGroup)root;
            for(int i=0;i<g.getChildCount();i++) {
                View hit=find(g.getChildAt(i),text);
                if(hit!=null) return hit;
            }
        }
        return null;
    }
}
