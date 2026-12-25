package com.ykt.assistant;

import android.app.Activity;
import android.app.Dialog;
import android.content.SharedPreferences;
import android.os.Handler;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import org.json.JSONObject;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

/** Encapsulates classroom location check-in flow, random coordinate picker, and multi-account location sync. */
final class LocationCheckinController {
    interface Task<T> { T get() throws Exception; }
    interface Done<T> { void accept(T value) throws Exception; }
    interface Fail { void accept(Exception error); }

    interface Host {
        Activity activity();
        Handler ui();
        SharedPreferences prefs();
        AccountStore accounts();
        RainApi api();
        JSONObject user();
        boolean hasLesson();
        boolean isForeground();
        boolean isLiveReaderVisible();
        boolean isBlockedForLocation();
        int accountEpoch();
        SyncSettings syncSettings();
        RainApi createSavedAccountClient(AccountStore.Account account) throws Exception;
        void showSheet(UiKit.Sheet sheet);
        void toast(String message);
        String error(Exception error);
        <T> void runWork(Task<T> task,Done<T> done,Fail fail);
        void syncLocationState(boolean checking,boolean submitting,Dialog dialog,MultiAccountLocations syncJob);
    }

    private final Host host;
    private int locationRevision;
    private boolean checkingLocation;
    private boolean locationSubmitting;
    private Dialog locationDialog;
    private MultiAccountLocations locationSyncJob;
    private Dialog locationSyncDialog;
    private final Set<String> locationSyncSubmitted=Collections.synchronizedSet(new HashSet<>());

    LocationCheckinController(Host host) {
        this.host=host;
    }

    private void publishState() {
        host.syncLocationState(checkingLocation,locationSubmitting,locationDialog,locationSyncJob);
    }

    boolean isBusy() {
        return checkingLocation||locationSubmitting||locationSyncJob!=null;
    }

    void clearSubmittedHistory() {
        locationSyncSubmitted.clear();
    }

    void stopLocationSync() {
        MultiAccountLocations job=locationSyncJob;
        locationSyncJob=null;
        if(job!=null) job.close();
        Dialog dialog=locationSyncDialog;
        locationSyncDialog=null;
        if(dialog!=null) dialog.dismiss();
        publishState();
    }

    void cancelLocationFlow() {
        stopLocationSync();
        locationRevision++;
        checkingLocation=false;
        locationSubmitting=false;
        if(locationDialog!=null) locationDialog.dismiss();
        locationDialog=null;
        publishState();
    }

    private boolean activeLocation(RainApi owner,String lesson,int revision) {
        Activity a=host.activity();
        return revision==locationRevision&&owner==host.api()&&!owner.isClosed()
            &&lesson.equals(owner.lesson())&&!a.isDestroyed()&&!a.isFinishing();
    }

    void checkLocation() {
        if(!host.hasLesson()||host.isBlockedForLocation()||locationSubmitting||checkingLocation
            ||locationSyncJob!=null||(locationDialog!=null&&locationDialog.isShowing())) return;
        Activity a=host.activity();
        SharedPreferences prefs=host.prefs();
        RainApi owner=host.api();
        String lesson=owner.lesson();
        int revision=++locationRevision;
        checkingLocation=true;
        publishState();
        host.runWork(owner::locationInfo,info->{
            if(revision==locationRevision) { checkingLocation=false; publishState(); }
            if(!activeLocation(owner,lesson,revision)) return;
            SyncSettings locationPrefs=host.syncSettings();
            boolean multiple=locationPrefs!=null&&locationPrefs.available();
            if(info.signed&&(!multiple||info.point==null)) { host.toast("位置签到已由雨课堂确认"); return; }
            if(!info.signed&&Boolean.FALSE.equals(info.needed)) { host.toast("当前位置签到尚未开始或已结束"); return; }
            try { if(!info.signed) info.requireAvailable(); } catch(Exception e) { host.toast(host.error(e)); return; }
            if(!host.isLiveReaderVisible()) return;
            final double teacherRadius=info.effectiveRadius();
            final double[] randomRadius={teacherRadius};
            final boolean[] customRadius={false};
            String savedRadius=prefs.getString(LocationCoordinates.RADIUS_KEY,null);
            if(savedRadius!=null) try { randomRadius[0]=LocationCoordinates.parseRadius(savedRadius); customRadius[0]=true; } catch(IllegalArgumentException ignored) {}
            final Dialog[] radiusPicker={null};
            Supplier<String> hintText=()->{
                String l=LocationCoordinates.radiusLabel(randomRadius[0]);
                return customRadius[0]?"长按随机按钮修改距离 · 当前自定义范围 "+l+" 米"
                    :info.radius!=null?"长按随机按钮修改距离 · 默认老师设定范围 "+l+" 米"
                    :"长按随机按钮修改距离 · 服务端未返回范围，默认 "+l+" 米";
            };
            String defaultDesc="已默认在老师设定范围内随机生成坐标，可重新随机、手动修改或恢复中心位置。";
            if(info.wouldBeLate||info.pastOfficialEnd) defaultDesc+=(info.wouldBeLate?"（当前提交可能记为迟到）":"（已过规定签到截止时间）");
            UiKit.Sheet sheet=UiKit.createSheet(a,
                info.signed?"位置签到已确认":info.submitted?"等待签到确认":"位置签到",
                info.signed?"当前账号已签到，可为所选其他账号提交下面的坐标。"
                    :info.submitted?"本轮已提交位置，雨课堂尚未确认。刷新状态不会重复提交。"
                    :defaultDesc,
                false);
            locationDialog=sheet.dialog;
            publishState();
            LinearLayout position=UiKit.compactCard(a),positionHeader=UiKit.row(a);
            positionHeader.addView(UiKit.text(a,info.address.isEmpty()?"课堂默认位置":info.address,14,UiKit.INK,true),new LinearLayout.LayoutParams(0,-2,1));
            Button random=UiKit.button(a,"随机 "+LocationCoordinates.radiusLabel(randomRadius[0])+" 米",false,()->{});
            random.setTextSize(11);
            random.setPadding(UiKit.dp(a,8),0,UiKit.dp(a,8),0);
            LinearLayout.LayoutParams randomParams=UiKit.lp(a,88,36);
            randomParams.leftMargin=UiKit.dp(a,8);
            positionHeader.addView(random,randomParams);
            position.addView(positionHeader);
            UiKit.gap(a,position,8);
            position.addView(UiKit.text(a,String.format(Locale.ROOT,"%.6f, %.6f",info.point.lat,info.point.lng),12,UiKit.MUTED,false));
            UiKit.gap(a,position,12);
            LinearLayout fields=UiKit.row(a),latColumn=UiKit.column(a),lngColumn=UiKit.column(a);
            latColumn.addView(UiKit.text(a,"纬度",11,UiKit.MUTED,false));
            lngColumn.addView(UiKit.text(a,"经度",11,UiKit.MUTED,false));
            UiKit.gap(a,latColumn,6);
            UiKit.gap(a,lngColumn,6);
            EditText latitude=UiKit.loginField(a,"纬度",false),longitude=UiKit.loginField(a,"经度",false);
            latitude.setTag("location-latitude");
            longitude.setTag("location-longitude");
            latitude.setContentDescription("签到纬度");
            longitude.setContentDescription("签到经度");
            for(EditText input:new EditText[]{latitude,longitude}) {
                input.setInputType(InputType.TYPE_CLASS_NUMBER|InputType.TYPE_NUMBER_FLAG_DECIMAL|InputType.TYPE_NUMBER_FLAG_SIGNED);
                input.setTextSize(13);
                input.setPadding(UiKit.dp(a,10),UiKit.dp(a,10),UiKit.dp(a,10),UiKit.dp(a,10));
                input.setSaveEnabled(false);
            }
            LocationCheckin.Point initialPoint=LocationCoordinates.random(info.point,randomRadius[0]);
            latitude.setText(LocationCoordinates.format(initialPoint.lat));
            longitude.setText(LocationCoordinates.format(initialPoint.lng));
            latColumn.addView(latitude,UiKit.lp(a,-1,46));
            lngColumn.addView(longitude,UiKit.lp(a,-1,46));
            fields.addView(latColumn,new LinearLayout.LayoutParams(0,-2,1));
            LinearLayout.LayoutParams lngParams=new LinearLayout.LayoutParams(0,-2,1);
            lngParams.leftMargin=UiKit.dp(a,10);
            fields.addView(lngColumn,lngParams);
            position.addView(fields);
            UiKit.gap(a,position,10);
            LinearLayout resetRow=UiKit.row(a);
            TextView hint=UiKit.text(a,hintText.get(),10,UiKit.MUTED,false);
            resetRow.addView(hint,new LinearLayout.LayoutParams(0,-2,1));
            TextView reset=UiKit.text(a,"恢复默认",11,UiKit.GREEN,true);
            reset.setMinHeight(UiKit.dp(a,36));
            reset.setGravity(Gravity.CENTER);
            reset.setPadding(UiKit.dp(a,8),0,0,0);
            reset.setOnClickListener(v->{
                latitude.setText(LocationCoordinates.format(info.point.lat));
                longitude.setText(LocationCoordinates.format(info.point.lng));
            });
            resetRow.addView(reset);
            position.addView(resetRow);
            random.setOnClickListener(v->{
                LocationCheckin.Point value=LocationCoordinates.random(info.point,randomRadius[0]);
                latitude.setText(LocationCoordinates.format(value.lat));
                longitude.setText(LocationCoordinates.format(value.lng));
            });
            random.setOnLongClickListener(v->{
                if(!activeLocation(owner,lesson,revision)||!random.isEnabled()) return true;
                UiKit.Sheet editor=UiKit.createSheet(a,"随机距离","默认使用老师设定范围（"+LocationCoordinates.radiusLabel(teacherRadius)+" 米），可自定义 1～10000 米。",false);
                radiusPicker[0]=editor.dialog;
                EditText distance=UiKit.loginField(a,"随机距离（米）",false);
                distance.setTag("location-random-radius");
                distance.setInputType(InputType.TYPE_CLASS_NUMBER|InputType.TYPE_NUMBER_FLAG_DECIMAL);
                distance.setText(LocationCoordinates.radiusLabel(randomRadius[0]));
                editor.panel.addView(distance,UiKit.lp(a,-1,48));
                UiKit.gap(a,editor.panel,10);
                TextView validation=UiKit.text(a,"",12,UiKit.DANGER,false);
                editor.panel.addView(validation);
                UiKit.gap(a,editor.panel,10);
                editor.panel.addView(UiKit.button(a,"保存距离",true,()->{
                    if(!activeLocation(owner,lesson,revision)||locationDialog!=sheet.dialog||!sheet.dialog.isShowing()||!random.isEnabled()) {
                        editor.dialog.dismiss();
                        return;
                    }
                    try {
                        double value=LocationCoordinates.parseRadius(distance.getText().toString());
                        String label=LocationCoordinates.radiusLabel(value);
                        prefs.edit().putString(LocationCoordinates.RADIUS_KEY,label).apply();
                        randomRadius[0]=value;
                        customRadius[0]=true;
                        random.setText("随机 "+label+" 米");
                        hint.setText(hintText.get());
                        editor.dialog.dismiss();
                    } catch(IllegalArgumentException e) {
                        validation.setText(e.getMessage());
                    }
                }));
                UiKit.gap(a,editor.panel,8);
                editor.panel.addView(UiKit.button(a,"恢复老师范围",false,()->{
                    if(!activeLocation(owner,lesson,revision)||locationDialog!=sheet.dialog||!sheet.dialog.isShowing()||!random.isEnabled()) {
                        editor.dialog.dismiss();
                        return;
                    }
                    prefs.edit().remove(LocationCoordinates.RADIUS_KEY).apply();
                    randomRadius[0]=teacherRadius;
                    customRadius[0]=false;
                    String label=LocationCoordinates.radiusLabel(teacherRadius);
                    random.setText("随机 "+label+" 米");
                    hint.setText(hintText.get());
                    editor.dialog.dismiss();
                }));
                editor.dialog.setOnDismissListener(d->{ if(radiusPicker[0]==editor.dialog) radiusPicker[0]=null; });
                host.showSheet(editor);
                return true;
            });
            for(View control:new View[]{latitude,longitude,random,reset}) control.setEnabled(!info.submitted||info.signed);
            sheet.panel.addView(position);
            UiKit.gap(a,sheet.panel,16);
            Button confirm=UiKit.button(a,info.signed?"同步其他账号位置签到":info.submitted?"本轮已提交":"确认位置签到",true,()->{});
            SyncControls locationSync=multiple?new SyncControls(a,locationPrefs,SyncSettings.CHECKIN,()->{
                if(info.signed) confirm.setEnabled(locationPrefs.enabled(SyncSettings.CHECKIN)&&!locationPrefs.selected(SyncSettings.CHECKIN).isEmpty());
            }):null;
            if(locationSync!=null) {
                locationSync.label("同步位置签到");
                sheet.panel.addView(locationSync);
                UiKit.gap(a,sheet.panel,10);
            }
            confirm.setEnabled(info.signed?multiple&&locationPrefs.enabled(SyncSettings.CHECKIN)&&!locationPrefs.selected(SyncSettings.CHECKIN).isEmpty():!info.submitted);
            TextView result=UiKit.text(a,"",12,UiKit.DANGER,false);
            sheet.panel.addView(result);
            UiKit.gap(a,sheet.panel,10);
            sheet.panel.addView(confirm);
            UiKit.gap(a,sheet.panel,10);
            Button refresh=UiKit.button(a,"刷新状态",false,()->{ sheet.dialog.dismiss(); checkLocation(); });
            sheet.panel.addView(refresh);
            View cancel=sheet.close;
            confirm.setOnClickListener(v->{
                if(!activeLocation(owner,lesson,revision)||locationSubmitting) return;
                List<AccountStore.Account> targets=multiple&&locationPrefs.enabled(SyncSettings.CHECKIN)?locationPrefs.selected(SyncSettings.CHECKIN):new ArrayList<>();
                if(info.signed&&targets.isEmpty()) { result.setText("请勾选同步位置签到并选择账号"); return; }
                final LocationCheckin.Point selected;
                try { selected=LocationCoordinates.parse(latitude.getText().toString(),longitude.getText().toString()); }
                catch(IllegalArgumentException e) { result.setText(e.getMessage()); return; }
                if(info.signed) { sheet.dialog.dismiss(); startOtherLocationSigns(owner,info,selected,targets,revision); return; }
                for(View control:new View[]{latitude,longitude,random,reset}) control.setEnabled(false);
                if(locationSync!=null) locationSync.setEnabled(false);
                locationSubmitting=true;
                publishState();
                confirm.setEnabled(false);
                confirm.setText("正在提交…");
                refresh.setEnabled(false);
                cancel.setEnabled(false);
                sheet.dialog.setCancelable(false);
                host.runWork(()->owner.submitServerLocation(info,selected),state->{
                    if(revision==locationRevision) { locationSubmitting=false; publishState(); }
                    if(!activeLocation(owner,lesson,revision)) {
                        if(revision==locationRevision&&owner==host.api()) sheet.dialog.dismiss();
                        return;
                    }
                    if(state.signed) {
                        sheet.dialog.dismiss();
                        host.toast("位置签到成功，雨课堂已确认");
                        startOtherLocationSigns(owner,info,selected,targets,revision);
                        return;
                    }
                    confirm.setText("本轮已提交");
                    result.setText("位置已提交，雨课堂尚未确认。可刷新状态查看结果。");
                    refresh.setEnabled(true);
                    cancel.setEnabled(true);
                    sheet.dialog.setCancelable(true);
                },e->{
                    if(revision==locationRevision) { locationSubmitting=false; publishState(); }
                    if(!activeLocation(owner,lesson,revision)) {
                        if(revision==locationRevision&&owner==host.api()) sheet.dialog.dismiss();
                        return;
                    }
                    result.setText(host.error(e));
                    confirm.setText("请重新查询状态");
                    refresh.setEnabled(true);
                    cancel.setEnabled(true);
                    sheet.dialog.setCancelable(true);
                });
            });
            sheet.dialog.setOnDismissListener(d->{
                if(radiusPicker[0]!=null) radiusPicker[0].dismiss();
                if(locationDialog==sheet.dialog) { locationDialog=null; publishState(); }
            });
            host.showSheet(sheet);
        },e->{
            if(revision==locationRevision&&owner==host.api()) {
                checkingLocation=false;
                publishState();
                host.toast(host.error(e));
            }
        });
    }

    private void startOtherLocationSigns(RainApi owner,LocationCheckin info,LocationCheckin.Point coordinates,List<AccountStore.Account> selected,int revision) {
        if(selected.isEmpty()||locationSyncJob!=null||!host.isForeground()||!activeLocation(owner,info.lesson,revision)) return;
        Activity a=host.activity();
        int epoch=host.accountEpoch(),service=host.prefs().getInt("service",0);
        String active=AccountStore.key(service,host.user().optString("user_id"));
        MultiAccountLocations job=new MultiAccountLocations(host.accounts(),host::createSavedAccountClient,locationSyncSubmitted);
        locationSyncJob=job;
        publishState();
        SyncSettings settings=host.syncSettings();
        boolean concurrent=settings!=null&&settings.concurrent();
        UiKit.Sheet feedback=settings!=null&&settings.resultCards()?UiKit.createSheet(a,"同步位置签到",
            concurrent?"并发查询所选账号，已确认的签到不会重复提交。":"依次查询所选账号，已确认的签到不会重复提交。",false):null;
        Map<String,TextView> labels=new LinkedHashMap<>();
        if(feedback!=null) {
            locationSyncDialog=feedback.dialog;
            for(AccountStore.Account account:selected) {
                feedback.panel.addView(UiKit.text(a,account.name,15,UiKit.INK,true));
                TextView state=UiKit.text(a,"等待处理",12,UiKit.MUTED,false);
                labels.put(account.key,state);
                feedback.panel.addView(state);
                UiKit.gap(a,feedback.panel,12);
            }
            feedback.dialog.setOnDismissListener(d->{
                job.close();
                if(locationSyncJob==job) { locationSyncJob=null; publishState(); }
                if(locationSyncDialog==feedback.dialog) locationSyncDialog=null;
            });
            host.showSheet(feedback);
        }
        BooleanSupplier valid=()->locationSyncJob==job&&epoch==host.accountEpoch()&&host.isForeground()
            &&host.isLiveReaderVisible()&&activeLocation(owner,info.lesson,revision);
        host.runWork(()->job.run(selected,service,active,info,coordinates,owner::locationInfo,valid,concurrent,
            (account,state)->host.ui().post(()->{
                if(valid.getAsBoolean()&&feedback!=null&&labels.containsKey(account.key)) labels.get(account.key).setText(state);
            })),results->{
                boolean show=valid.getAsBoolean()&&!job.cancelled();
                if(locationSyncJob==job) { locationSyncJob=null; publishState(); }
                if(show) {
                    String summary=SyncFeedback.summary("位置签到",results,result->result.success);
                    if(feedback==null) host.toast(summary);
                    else {
                        UiKit.gap(a,feedback.panel,8);
                        feedback.panel.addView(UiKit.text(a,summary,13,UiKit.GREEN,true));
                    }
                }
                job.close();
            },error->{
                if(locationSyncJob==job) { locationSyncJob=null; publishState(); }
                job.close();
                if(epoch==host.accountEpoch()) host.toast("同步位置签到未完成，请重新查询状态");
            });
    }
}
