package com.ykt.assistant;

import android.app.Activity;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.graphics.drawable.RippleDrawable;
import android.os.Handler;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;
import org.json.JSONObject;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Encapsulates multi-account management, account switching, and multi-account synchronized check-in. */
final class AccountManagerController {
    interface Task<T> { T get() throws Exception; }
    interface Done<T> { void accept(T value) throws Exception; }
    interface Fail { void accept(Exception error); }

    interface Host {
        Activity activity();
        Handler ui();
        SharedPreferences prefs();
        AccountStore accounts();
        SessionVault vault();
        LessonCache lessonCache();
        RainApi api();
        JSONObject user();
        int accountEpoch();
        boolean isAccountOperationBlocked();
        SyncSettings syncSettings();
        RainApi createSavedAccountClient(AccountStore.Account account) throws Exception;
        void retire(RainApi client);
        void resetAccount(boolean explicitLogout);
        void loginSuccess(JSONObject profile,RainApi client);
        void logout();
        void openLogin();
        void showSheet(UiKit.Sheet sheet);
        void toast(String message);
        String error(Exception error);
        <T> void runWork(Task<T> task,Done<T> done,Fail fail);
        void syncAccountManagerState(boolean switching,MultiAccountCheckin batchJob,String addingFrom);
    }

    private final Host host;
    private boolean switchingAccount;
    private MultiAccountCheckin batchCheckin;
    private String addingAccountFrom;

    AccountManagerController(Host host) {
        this.host=host;
    }

    private void publishState() {
        host.syncAccountManagerState(switchingAccount,batchCheckin,addingAccountFrom);
    }

    void clearAddingAccountFrom() {
        addingAccountFrom=null;
        publishState();
    }

    void cancelBatchCheckin() {
        if(batchCheckin!=null) {
            batchCheckin.close();
            batchCheckin=null;
            publishState();
        }
    }

    private TextView accountAction(Activity a,String label,Runnable action) {
        TextView view=UiKit.text(a,label,12,UiKit.GREEN,true);
        view.setGravity(Gravity.CENTER);
        view.setMinHeight(UiKit.dp(a,44));
        view.setPadding(UiKit.dp(a,8),0,UiKit.dp(a,8),0);
        view.setFocusable(true);
        view.setBackground(new RippleDrawable(ColorStateList.valueOf(0x142c5846),UiKit.bg(a,UiKit.PALE,10,0),UiKit.bg(a,UiKit.WHITE,10,0)));
        view.setOnClickListener(v->action.run());
        return view;
    }

    private void removeSavedAccount(AccountStore.Account account,boolean current) {
        if(current) { host.logout(); return; }
        Activity a=host.activity();
        UiKit.Sheet confirm=UiKit.createSheet(a,"移除保存的账号？",account.name+" · "+RainApi.SERVICES[account.service],false);
        confirm.panel.addView(UiKit.button(a,"确认移除",true,()->{
            try {
                host.accounts().remove(account.key);
                confirm.dialog.dismiss();
                openAccountManager();
            } catch(Exception e) {
                host.toast("无法移除账号，请重试");
            }
        }));
        host.showSheet(confirm);
    }

    void openAccountManager() {
        if(host.isAccountOperationBlocked()) { host.toast("请先完成当前任务"); return; }
        Activity a=host.activity();
        SharedPreferences prefs=host.prefs();
        JSONObject user=host.user();
        List<AccountStore.Account> saved=host.accounts().list();
        UiKit.Sheet sheet=UiKit.createSheet(a,"账号管理","已保存 "+saved.size()+" 个账号",false);
        if(saved.isEmpty()) {
            sheet.panel.addView(UiKit.text(a,"添加账号后，可在这里切换登录。",13,UiKit.MUTED,false));
            UiKit.gap(a,sheet.panel,16);
        }
        for(AccountStore.Account account:saved) {
            boolean current=user!=null&&account.key.equals(AccountStore.key(prefs.getInt("service",0),user.optString("user_id")));
            LinearLayout item=UiKit.row(a);
            item.setPadding(UiKit.dp(a,12),UiKit.dp(a,10),UiKit.dp(a,10),UiKit.dp(a,10));
            item.setBackground(UiKit.bg(a,UiKit.WHITE,14,UiKit.LINE));
            String initial=account.name.isEmpty()?"雨":account.name.substring(0,1);
            TextView avatar=UiKit.text(a,initial,15,UiKit.GREEN,true);
            avatar.setGravity(Gravity.CENTER);
            avatar.setBackground(UiKit.bg(a,UiKit.PALE,12,0));
            LinearLayout.LayoutParams avatarParams=UiKit.lp(a,32,32);
            avatarParams.rightMargin=UiKit.dp(a,10);
            item.addView(avatar,avatarParams);
            LinearLayout names=UiKit.column(a),title=UiKit.row(a);
            TextView name=UiKit.text(a,account.name,14,UiKit.INK,true);
            name.setSingleLine(true);
            name.setEllipsize(TextUtils.TruncateAt.END);
            title.addView(name,new LinearLayout.LayoutParams(0,-2,1));
            names.addView(title);
            UiKit.gap(a,names,5);
            TextView server=UiKit.text(a,RainApi.SERVICES[account.service],11,UiKit.MUTED,false);
            server.setSingleLine(true);
            names.addView(server);
            LinearLayout.LayoutParams namesParams=new LinearLayout.LayoutParams(0,-2,1);
            namesParams.rightMargin=UiKit.dp(a,8);
            item.addView(names,namesParams);
            TextView change=accountAction(a,current?"当前":"切换",()->{
                if(!current) { sheet.dialog.dismiss(); switchSavedAccount(account.key); }
            });
            if(current) { change.setOnClickListener(null); change.setClickable(false); change.setFocusable(false); }
            item.addView(change,UiKit.lp(a,48,44));
            TextView remove=accountAction(a,"移除",()->{ sheet.dialog.dismiss(); removeSavedAccount(account,current); });
            remove.setTextColor(UiKit.MUTED);
            LinearLayout.LayoutParams removeParams=UiKit.lp(a,48,44);
            removeParams.leftMargin=UiKit.dp(a,6);
            item.addView(remove,removeParams);
            sheet.panel.addView(item);
            UiKit.gap(a,sheet.panel,8);
        }
        UiKit.gap(a,sheet.panel,6);
        LinearLayout footer=UiKit.row(a);
        footer.addView(UiKit.button(a,"添加账号",true,()->{ sheet.dialog.dismiss(); beginAddAccount(); }),new LinearLayout.LayoutParams(0,UiKit.dp(a,46),1));
        sheet.panel.addView(footer);
        host.showSheet(sheet);
    }

    void beginAddAccount() {
        if(host.isAccountOperationBlocked()) { host.toast("请先完成当前任务"); return; }
        try {
            JSONObject user=host.user();
            RainApi api=host.api();
            if(user!=null&&api!=null&&!api.isClosed()) {
                String old=host.accounts().remember(host.prefs().getInt("service",0),user,api.cookieSnapshot());
                host.accounts().active(old);
                addingAccountFrom=old;
                publishState();
                host.resetAccount(false);
            }
            host.openLogin();
        } catch(Exception e) {
            host.toast("无法保存当前账号，请稍后重试");
        }
    }

    void maybeRestoreAddedAccount(java.util.function.BooleanSupplier authDialogsClosed) {
        Activity a=host.activity();
        host.ui().post(()->{
            if(addingAccountFrom!=null&&host.user()==null&&authDialogsClosed.getAsBoolean()&&!switchingAccount&&!a.isDestroyed()&&!a.isFinishing()) {
                String key=addingAccountFrom;
                addingAccountFrom=null;
                publishState();
                switchSavedAccount(key);
            }
        });
    }

    void switchSavedAccount(String key) {
        if(host.isAccountOperationBlocked()) { host.toast("请先完成当前任务"); return; }
        AccountStore.Account saved=host.accounts().get(key);
        if(saved==null) { host.toast("该账号已移除"); return; }
        JSONObject user=host.user();
        SharedPreferences prefs=host.prefs();
        if(user!=null&&key.equals(AccountStore.key(prefs.getInt("service",0),user.optString("user_id")))) return;
        RainApi candidate;
        try { candidate=host.createSavedAccountClient(saved); }
        catch(Exception e) { host.toast("无法读取账号，请重新添加"); return; }
        Activity a=host.activity();
        switchingAccount=true;
        publishState();
        UiKit.Sheet sheet=UiKit.createSheet(a,"切换账号",saved.name+" · "+RainApi.SERVICES[saved.service],false);
        TextView status=UiKit.text(a,"正在校验账号…",13,UiKit.MUTED,false);
        sheet.panel.addView(status);
        UiKit.gap(a,sheet.panel,18);
        final boolean[] accepted={false},closed={false};
        sheet.dialog.setOnDismissListener(d->{
            closed[0]=true;
            switchingAccount=false;
            publishState();
            if(!accepted[0]) host.retire(candidate);
        });
        host.showSheet(sheet);
        host.runWork(()->{
            JSONObject profile=candidate.profile();
            if(!saved.uid.equals(profile.optString("user_id"))) throw new RainApi.Failure("账号身份已变更，请重新添加该账号",401);
            return profile;
        },profile->{
            if(closed[0]) { host.retire(candidate); return; }
            accepted[0]=true;
            prefs.edit().putInt("service",saved.service).apply();
            host.resetAccount(false);
            host.retire(host.api());
            try {
                candidate.configure(host.lessonCache().session());
                candidate.promoteSession(host.vault().session());
                host.loginSuccess(profile,candidate);
            } catch(Exception e) {
                host.retire(candidate);
                host.toast("切换失败，请重新添加账号");
            }
        },e->{
            host.retire(candidate);
            switchingAccount=false;
            publishState();
            if(!closed[0]) status.setText("切换失败："+host.error(e));
        });
    }

    void startOtherCheckins(String id,List<AccountStore.Account> selected) {
        JSONObject user=host.user();
        if(selected.isEmpty()||batchCheckin!=null||user==null) return;
        Activity a=host.activity();
        int account=host.accountEpoch(),service=host.prefs().getInt("service",0);
        String current=AccountStore.key(service,user.optString("user_id"));
        List<AccountStore.Account> targets=new ArrayList<>();
        for(AccountStore.Account item:selected) {
            if(item.service==service&&!item.key.equals(current)&&host.accounts().get(item.key)!=null) targets.add(item);
        }
        if(targets.isEmpty()) return;
        MultiAccountCheckin job=new MultiAccountCheckin(host.accounts(),host::createSavedAccountClient);
        batchCheckin=job;
        publishState();
        SyncSettings feedback=host.syncSettings();
        boolean concurrent=feedback!=null&&feedback.concurrent();
        if(feedback!=null&&!feedback.resultCards()) {
            host.runWork(()->job.run(targets,service,id,null,concurrent,(item,state)->{}),results->{
                if(batchCheckin==job) { batchCheckin=null; publishState(); }
                if(account==host.accountEpoch()&&!job.cancelled()) host.toast(SyncFeedback.summary("签到",results,result->result.success));
                job.close();
            },e->{
                if(batchCheckin==job) { batchCheckin=null; publishState(); }
                if(account==host.accountEpoch()&&!job.cancelled()) host.toast("本次同步签到未完成，请核对签到记录");
                job.close();
            });
            return;
        }
        UiKit.Sheet sheet=UiKit.createSheet(a,"其他账号签到入课",
            concurrent?"正在并发处理所选账号，取消将中止未完成请求。":"取消将停止后续账号，已提交的签到不会撤销。",false);
        Map<String,TextView> labels=new LinkedHashMap<>();
        for(AccountStore.Account item:targets) {
            LinearLayout card=UiKit.compactCard(a);
            card.addView(UiKit.text(a,item.name,15,UiKit.INK,true));
            UiKit.gap(a,card,8);
            TextView state=UiKit.text(a,"等待处理",12,UiKit.MUTED,false);
            card.addView(state);
            labels.put(item.key,state);
            sheet.panel.addView(card);
            UiKit.gap(a,sheet.panel,10);
        }
        View close=sheet.close;
        sheet.dialog.setOnDismissListener(d->{
            job.close();
            if(batchCheckin==job) { batchCheckin=null; publishState(); }
        });
        host.showSheet(sheet);
        host.runWork(()->job.run(targets,service,id,null,concurrent,(item,state)->host.ui().post(()->{
            if(account==host.accountEpoch()&&sheet.dialog.isShowing()&&batchCheckin==job) labels.get(item.key).setText(state);
        })),results->{
            if(batchCheckin==job) { batchCheckin=null; publishState(); }
            if(sheet.dialog.isShowing()) close.setContentDescription("关闭其他账号签到入课");
        },e->{
            if(batchCheckin==job) { batchCheckin=null; publishState(); }
            if(sheet.dialog.isShowing()) {
                close.setContentDescription("关闭其他账号签到入课");
                host.toast("处理已停止，请查看各账号结果");
            }
        });
    }
}
