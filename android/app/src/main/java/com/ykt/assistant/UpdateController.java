package com.ykt.assistant;

import android.app.Activity;
import android.app.Dialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Handler;
import android.view.View;
import android.widget.Button;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Encapsulates version update checks, forced/optional update prompts, and failure exit handling. */
final class UpdateController {
    interface Host {
        Activity activity();
        Handler ui();
        SharedPreferences prefs();
        UpdateChecker createUpdateChecker();
        void openWeb(String url);
        void toast(String message);
        void showSheet(UiKit.Sheet sheet);
        void untrackDialog(Dialog dialog);
        void onExitAfterUpdateFailure();
        void syncUpdateState(boolean checking,Dialog dialog,UpdateInfo pending,boolean exiting);
    }

    private final Host host;
    private final ExecutorService updateIo=Executors.newSingleThreadExecutor();
    private final Set<Integer> dismissedUpdates=new HashSet<>();
    private UpdateChecker updateChecker;
    private UpdateInfo pendingUpdate;
    private Dialog updateDialog;
    private boolean checkingUpdate;
    private boolean exitingForUpdate;

    UpdateController(Host host) {
        this.host=host;
    }

    private void publishState() {
        host.syncUpdateState(checkingUpdate,updateDialog,pendingUpdate,exitingForUpdate);
    }

    boolean isExiting() {
        return exitingForUpdate;
    }

    boolean isRequiredPending() {
        return pendingUpdate!=null&&pendingUpdate.required(BuildConfig.VERSION_CODE);
    }

    void checkForUpdates(boolean manual) {
        Activity a=host.activity();
        if(checkingUpdate||exitingForUpdate||a.isDestroyed()||a.isFinishing()) return;
        checkingUpdate=true;
        publishState();
        if(updateChecker==null) updateChecker=host.createUpdateChecker();
        String ua=UserAgent.current(host.prefs());
        UpdateChecker checker=updateChecker;
        updateIo.execute(()->{
            UpdateInfo value=null;
            Exception failure=null;
            try { value=checker.fetch(ua); } catch(Exception e) { failure=e; }
            UpdateInfo info=value;
            Exception problem=failure;
            host.ui().post(()->{
                if(a.isDestroyed()||a.isFinishing()||exitingForUpdate) return;
                checkingUpdate=false;
                publishState();
                if(problem!=null) { exitAfterUpdateFailure(); return; }
                if(updateDialog!=null) { updateDialog.dismiss(); updateDialog=null; publishState(); }
                pendingUpdate=info.newer(BuildConfig.VERSION_CODE)?info:null;
                publishState();
                if(manual) dismissedUpdates.remove(info.versionCode);
                showPendingUpdate();
            });
        });
    }

    private void exitAfterUpdateFailure() {
        Activity a=host.activity();
        if(exitingForUpdate||a.isFinishing()) return;
        exitingForUpdate=true;
        publishState();
        host.onExitAfterUpdateFailure();
        host.toast("无法获取更新信息，将打开项目主页并退出应用");
        try {
            a.startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse(UpdateInfo.PROJECT_URL))
                .addCategory(Intent.CATEGORY_BROWSABLE)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch(Exception e) {
            host.toast("无法打开项目主页，应用即将退出");
        } finally {
            a.finishAndRemoveTask();
        }
    }

    void showPendingUpdate() {
        Activity a=host.activity();
        if(pendingUpdate==null||a.isDestroyed()||a.isFinishing()||(updateDialog!=null&&updateDialog.isShowing())) return;
        UpdateInfo info=pendingUpdate;
        boolean required=info.required(BuildConfig.VERSION_CODE);
        if(!required&&dismissedUpdates.contains(info.versionCode)) return;
        UiKit.Sheet sheet=UiKit.createSheet(a,required?"需要更新后继续使用":info.title,"新版本 "+info.versionName+" · 当前 "+BuildConfig.VERSION_NAME,false);
        updateDialog=sheet.dialog;
        publishState();
        if(!info.description.isEmpty()) {
            sheet.panel.addView(UiKit.text(a,info.description,13,UiKit.INK,false));
            UiKit.gap(a,sheet.panel,18);
        }
        Button disk=UiKit.button(a,"网盘更新",true,()->host.openWeb(info.downloadUrl));
        disk.setEnabled(!info.downloadUrl.isEmpty());
        sheet.panel.addView(disk);
        UiKit.gap(a,sheet.panel,10);
        Button github=UiKit.button(a,"GitHub 更新",false,()->host.openWeb(info.githubUrl));
        github.setEnabled(!info.githubUrl.isEmpty());
        sheet.panel.addView(github);
        UiKit.gap(a,sheet.panel,10);
        if(info.downloadUrl.isEmpty()&&info.githubUrl.isEmpty()) {
            sheet.panel.addView(UiKit.text(a,"更新链接暂未配置，请稍后重新检查。",12,UiKit.MUTED,false));
            UiKit.gap(a,sheet.panel,10);
        }
        sheet.panel.addView(UiKit.button(a,"重新检查",false,()->checkForUpdates(true)));
        UiKit.gap(a,sheet.panel,10);
        if(required) sheet.panel.addView(UiKit.button(a,"退出应用",false,a::finishAndRemoveTask));
        sheet.close.setVisibility(required?View.GONE:View.VISIBLE);
        sheet.dialog.setCancelable(!required);
        sheet.dialog.setCanceledOnTouchOutside(!required);
        sheet.dialog.setOnCancelListener(d->dismissedUpdates.add(info.versionCode));
        sheet.dialog.setOnDismissListener(d->{
            if(updateDialog==sheet.dialog) { updateDialog=null; publishState(); }
        });
        host.showSheet(sheet);
        host.untrackDialog(sheet.dialog);
    }

    void close() {
        if(updateChecker!=null) updateChecker.close();
        updateIo.shutdownNow();
        if(updateDialog!=null) updateDialog.dismiss();
        updateDialog=null;
        publishState();
    }
}
