package com.ykt.assistant;

import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.view.Gravity;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Encapsulates application preference sheets (Sync, User-Agent, Check-in, Download Path) outside MainActivity. */
final class SettingsController {
    interface Host {
        Activity activity();
        SharedPreferences prefs();
        RainApi api();
        SyncSettings syncSettings();
        void showSheet(UiKit.Sheet sheet);
        void refreshSettingsIfVisible();
        void toast(String message);
        void startActivityForResult(Intent intent,int requestCode);
        PrivilegeCheckinStatus.Snapshot cachedPrivilegeStatus();
        void refreshPrivilegeStatus(boolean force,java.util.function.Consumer<PrivilegeCheckinStatus.Snapshot> onResult);
    }

    private final Host host;
    private final int pickDownloadDirRequestCode;
    private Runnable refreshDownloadSettingsUi;

    SettingsController(Host host,int pickDownloadDirRequestCode) {
        this.host=host;
        this.pickDownloadDirRequestCode=pickDownloadDirRequestCode;
    }

    void openSyncSettings() {
        SyncSettings sync=host.syncSettings();
        if(sync==null||!sync.available()) return;
        Activity a=host.activity();
        UiKit.Sheet sheet=UiKit.createSheet(a,"同步请求设置","仅同步同服务器的其他账号",false);
        SyncControls checkin=new SyncControls(a,sync,SyncSettings.CHECKIN,null);
        SyncControls answer=new SyncControls(a,sync,SyncSettings.ANSWER,null);
        sheet.panel.addView(checkin);
        UiKit.gap(a,sheet.panel,8);
        sheet.panel.addView(answer);
        UiKit.gap(a,sheet.panel,12);

        CheckBox subjective=UiKit.checkBox(a,"主观题分别编辑答案",sync.independentSubjective(),null);
        subjective.setOnCheckedChangeListener((v,value) -> sync.independentSubjective(value));
        sheet.panel.addView(subjective);
        UiKit.gap(a,sheet.panel,8);

        CheckBox feedback=UiKit.checkBox(a,"同步签到与答题结果使用卡片提示",sync.resultCards(),"sync-result-cards");
        feedback.setOnCheckedChangeListener((v,value) -> sync.resultCards(value));
        sheet.panel.addView(feedback);
        UiKit.gap(a,sheet.panel,8);

        CheckBox concurrent=UiKit.checkBox(a,"并发发送同步请求（关闭时按顺序逐个发送）",sync.concurrent(),"sync-concurrent");
        concurrent.setOnCheckedChangeListener((v,value) -> sync.concurrent(value));
        sheet.panel.addView(concurrent);

        sheet.dialog.setOnDismissListener(d -> host.refreshSettingsIfVisible());
        host.showSheet(sheet);
    }

    void openUserAgentSettings() {
        Activity a=host.activity();
        SharedPreferences prefs=host.prefs();
        UiKit.Sheet sheet=UiKit.createSheet(a,"自定义 User-Agent","设备默认值会读取 Android 版本、手机型号和 Build 编号。保存后对后续请求生效。",false);
        EditText input=new EditText(a);
        input.setText(UserAgent.current(prefs));
        input.setTextSize(12);
        input.setTextColor(UiKit.INK);
        input.setPadding(UiKit.dp(a,14),UiKit.dp(a,12),UiKit.dp(a,14),UiKit.dp(a,12));
        input.setBackground(UiKit.bg(a,UiKit.WHITE,12,UiKit.LINE));
        input.setInputType(android.text.InputType.TYPE_CLASS_TEXT|android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE|android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        input.setMinLines(3);
        input.setMaxLines(6);
        input.setGravity(Gravity.TOP);
        input.setContentDescription("User-Agent 内容");
        sheet.panel.addView(input,UiKit.lp(a,-1,-2));
        UiKit.gap(a,sheet.panel,10);

        TextView errorLabel=UiKit.text(a,"",12,UiKit.DANGER,false);
        sheet.panel.addView(errorLabel);
        UiKit.gap(a,sheet.panel,12);

        sheet.panel.addView(UiKit.button(a,"保存 User-Agent",true,() -> {
            String value;
            try { value=UserAgent.validate(input.getText().toString()); } catch(IllegalArgumentException e) { errorLabel.setText(e.getMessage()); return; }
            prefs.edit().putString(UserAgent.KEY,value).apply();
            RainApi api=host.api();
            if(api!=null&&!api.isClosed()) api.setUserAgent(value);
            sheet.dialog.dismiss();
            host.refreshSettingsIfVisible();
            host.toast("User-Agent 已保存");
        }));
        UiKit.gap(a,sheet.panel,10);
        sheet.panel.addView(UiKit.button(a,"恢复设备默认",false,() -> {
            prefs.edit().remove(UserAgent.KEY).apply();
            RainApi api=host.api();
            if(api!=null&&!api.isClosed()) api.setUserAgent(UserAgent.deviceDefault());
            sheet.dialog.dismiss();
            host.refreshSettingsIfVisible();
            host.toast("已恢复设备默认 User-Agent");
        }));
        host.showSheet(sheet);
        if(sheet.dialog.getWindow()!=null) sheet.dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
    }

    void openCheckinSettings() {
        Activity a=host.activity();
        SharedPreferences prefs=host.prefs();
        UiKit.Sheet sheet=UiKit.createSheet(a,"签到与入课设置","配置入课确认方式与特权签到，修改后对后续入课生效。",false);
        CheckBox skipConfirm=UiKit.checkBox(a,"关闭入课二次确认",CheckinSettings.skipConfirm(prefs),"checkin-skip-confirm");
        skipConfirm.setOnCheckedChangeListener((v,value) -> CheckinSettings.setSkipConfirm(prefs,value));
        sheet.panel.addView(skipConfirm);
        UiKit.gap(a,sheet.panel,6);

        CheckBox privileged=UiKit.checkBox(a,"开启特权签到",CheckinSettings.privileged(prefs),"checkin-privileged");
        sheet.panel.addView(privileged);
        UiKit.gap(a,sheet.panel,12);

        LinearLayout statusBox=UiKit.column(a);
        statusBox.setPadding(UiKit.dp(a,14),UiKit.dp(a,12),UiKit.dp(a,14),UiKit.dp(a,12));
        statusBox.setBackground(UiKit.bg(a,UiKit.WHITE,14,UiKit.LINE));

        LinearLayout statusHeader=UiKit.row(a);
        statusHeader.setGravity(Gravity.CENTER_VERTICAL);
        statusHeader.addView(UiKit.text(a,"特权签到状态",13,UiKit.INK,true),new LinearLayout.LayoutParams(0,-2,1));
        TextView refreshBtn=UiKit.text(a,"刷新",12,UiKit.GREEN,true);
        refreshBtn.setTag("checkin-privilege-refresh");
        refreshBtn.setPadding(UiKit.dp(a,8),UiKit.dp(a,4),0,UiKit.dp(a,4));
        statusHeader.addView(refreshBtn);
        statusBox.addView(statusHeader);
        UiKit.gap(a,statusBox,8);

        LinearLayout row1=UiKit.row(a);
        row1.setGravity(Gravity.CENTER_VERTICAL);
        TextView name1=UiKit.text(a,"特权入口一",12,UiKit.INK,false);
        row1.addView(name1,new LinearLayout.LayoutParams(0,-2,1));
        TextView badge1=UiKit.pill(a,"检测中…",UiKit.MUTED,UiKit.BG);
        badge1.setTag("checkin-privilege-task1");
        row1.addView(badge1);
        statusBox.addView(row1);
        UiKit.gap(a,statusBox,6);

        LinearLayout row2=UiKit.row(a);
        row2.setGravity(Gravity.CENTER_VERTICAL);
        TextView name2=UiKit.text(a,"特权入口二",12,UiKit.INK,false);
        row2.addView(name2,new LinearLayout.LayoutParams(0,-2,1));
        TextView badge2=UiKit.pill(a,"检测中…",UiKit.MUTED,UiKit.BG);
        badge2.setTag("checkin-privilege-task2");
        row2.addView(badge2);
        statusBox.addView(row2);
        UiKit.gap(a,statusBox,6);

        TextView updatedLabel=UiKit.text(a,"正在获取状态…",11,UiKit.MUTED,false);
        updatedLabel.setTag("checkin-privilege-updated");
        statusBox.addView(updatedLabel);
        sheet.panel.addView(statusBox,UiKit.lp(a,-1,-2));

        java.util.function.Consumer<PrivilegeCheckinStatus.Snapshot> bindStatus=snap -> {
            if(snap==null) return;
            applyEntryBadge(a,name1,badge1,snap.task1,"特权入口一");
            applyEntryBadge(a,name2,badge2,snap.task2,"特权入口二");
            updatedLabel.setText(snap.updatedAt!=null&&!snap.updatedAt.isEmpty()?"更新于 "+snap.updatedAt:"状态："+snap.status);
            if(snap.isTask1Unavailable()&&(CheckinSettings.privileged(prefs)||privileged.isChecked())) {
                CheckinSettings.setPrivileged(prefs,false);
                RainApi api=host.api();
                if(api!=null&&!api.isClosed()) api.setCheckinSource(CheckinSettings.effectiveSource(prefs));
                privileged.setChecked(false);
            }
        };

        PrivilegeCheckinStatus.Snapshot initial=host.cachedPrivilegeStatus();
        if(initial!=null) bindStatus.accept(initial);

        Runnable triggerFetch=() -> {
            refreshBtn.setEnabled(false);
            updatedLabel.setText("正在获取状态…");
            host.refreshPrivilegeStatus(true,snap -> {
                if(!sheet.dialog.isShowing()||a.isDestroyed()) return;
                refreshBtn.setEnabled(true);
                bindStatus.accept(snap);
            });
        };
        refreshBtn.setOnClickListener(v -> triggerFetch.run());

        host.refreshPrivilegeStatus(false,snap -> {
            if(!sheet.dialog.isShowing()||a.isDestroyed()) return;
            refreshBtn.setEnabled(true);
            bindStatus.accept(snap);
        });

        privileged.setOnCheckedChangeListener((v,value) -> {
            if(value) {
                PrivilegeCheckinStatus.Snapshot current=host.cachedPrivilegeStatus();
                if(current!=null&&current.isTask1Unavailable()) {
                    CheckinSettings.setPrivileged(prefs,false);
                    RainApi api=host.api();
                    if(api!=null&&!api.isClosed()) api.setCheckinSource(CheckinSettings.effectiveSource(prefs));
                    privileged.setChecked(false);
                    host.toast(PrivilegeCheckinStatus.UNAVAILABLE_ALERT);
                    return;
                }
            }
            CheckinSettings.setPrivileged(prefs,value);
            RainApi api=host.api();
            if(api!=null&&!api.isClosed()) api.setCheckinSource(CheckinSettings.effectiveSource(prefs));
        });
        sheet.dialog.setOnDismissListener(d -> host.refreshSettingsIfVisible());
        host.showSheet(sheet);
    }

    private void applyEntryBadge(Activity a,TextView nameView,TextView badgeView,PrivilegeCheckinStatus.EntryStatus entry,String fallbackName) {
        String label=entry!=null&&entry.name!=null&&!entry.name.isEmpty()?entry.name:fallbackName;
        String status=entry!=null&&entry.status!=null&&!entry.status.isEmpty()?entry.status:"未检测";
        nameView.setText(label);
        badgeView.setText(status);
        int textColor=UiKit.MUTED,bgColor=UiKit.BG;
        if(entry!=null&&Boolean.TRUE.equals(entry.available)) {
            textColor=UiKit.GREEN; bgColor=UiKit.PALE;
        } else if(entry!=null&&Boolean.FALSE.equals(entry.available)) {
            textColor=UiKit.DANGER; bgColor=0xfffbeeee;
        } else if("服务异常".equals(status)) {
            textColor=0xffb26a00; bgColor=0xfffff4e5;
        }
        badgeView.setTextColor(textColor);
        badgeView.setBackground(UiKit.bg(a,bgColor,10,0));
    }

    private Button modeChip(Activity a,String label,String tag,Runnable onClick) {
        Button b=UiKit.button(a,label,false,onClick);
        b.setTag(tag);
        b.setTextSize(12);
        return b;
    }

    private void styleModeGroup(Activity a,Button[] buttons,int activeIndex) {
        for(int i=0;i<buttons.length;i++) {
            boolean active=i==activeIndex;
            buttons[i].setTextColor(active?UiKit.WHITE:UiKit.GREEN);
            buttons[i].setBackground(UiKit.bg(a,active?UiKit.GREEN:UiKit.WHITE,10,active?0:UiKit.LINE));
        }
    }

    void openDownloadSettings() {
        Activity a=host.activity();
        SharedPreferences prefs=host.prefs();
        UiKit.Sheet sheet=UiKit.createSheet(a,"保存设置","默认保存到 Download/雨课堂课件，可在下方自定义格式与路径。",false);
        sheet.panel.setPadding(UiKit.dp(a,16),UiKit.dp(a,12),UiKit.dp(a,16),UiKit.dp(a,14));

        CheckBox askSingle=UiKit.checkBox(a,"单份下载前每次询问保存设置",DownloadSettings.askSingleSettings(prefs),"download-ask-single-settings");
        askSingle.setMinHeight(UiKit.dp(a,34)); askSingle.setMinimumHeight(UiKit.dp(a,34));
        sheet.panel.addView(askSingle);

        CheckBox askBatch=UiKit.checkBox(a,"批量下载前每次询问保存设置",DownloadSettings.askBatchSettings(prefs),"download-ask-batch-settings");
        askBatch.setMinHeight(UiKit.dp(a,34)); askBatch.setMinimumHeight(UiKit.dp(a,34));
        sheet.panel.addView(askBatch);
        UiKit.gap(a,sheet.panel,6);

        sheet.panel.addView(UiKit.text(a,"单份课件默认格式",11,UiKit.MUTED,false));
        UiKit.gap(a,sheet.panel,4);
        LinearLayout singleRow=UiKit.row(a);
        Button singlePptx=modeChip(a,"PPTX","save-single-pptx",() -> {});
        Button singleZip=modeChip(a,"ZIP","save-single-zip",() -> {});
        Button singleImages=modeChip(a,"纯图片","save-single-images",() -> {});
        singleRow.addView(singlePptx,new LinearLayout.LayoutParams(0,UiKit.dp(a,34),1));
        LinearLayout.LayoutParams sMidLp=new LinearLayout.LayoutParams(0,UiKit.dp(a,34),1); sMidLp.leftMargin=UiKit.dp(a,6);
        singleRow.addView(singleZip,sMidLp);
        LinearLayout.LayoutParams sRightLp=new LinearLayout.LayoutParams(0,UiKit.dp(a,34),1); sRightLp.leftMargin=UiKit.dp(a,6);
        singleRow.addView(singleImages,sRightLp);
        sheet.panel.addView(singleRow,UiKit.lp(a,-1,-2));
        UiKit.gap(a,sheet.panel,6);

        sheet.panel.addView(UiKit.text(a,"批量导出默认格式",11,UiKit.MUTED,false));
        UiKit.gap(a,sheet.panel,4);
        LinearLayout batchFmtRow=UiKit.row(a);
        Button batchPptx=modeChip(a,"PPTX","save-batch-pptx",() -> {});
        Button batchZip=modeChip(a,"ZIP","save-batch-zip",() -> {});
        Button batchImages=modeChip(a,"纯图片","save-batch-images",() -> {});
        batchFmtRow.addView(batchPptx,new LinearLayout.LayoutParams(0,UiKit.dp(a,34),1));
        LinearLayout.LayoutParams bMidLp=new LinearLayout.LayoutParams(0,UiKit.dp(a,34),1); bMidLp.leftMargin=UiKit.dp(a,6);
        batchFmtRow.addView(batchZip,bMidLp);
        LinearLayout.LayoutParams bRightLp=new LinearLayout.LayoutParams(0,UiKit.dp(a,34),1); bRightLp.leftMargin=UiKit.dp(a,6);
        batchFmtRow.addView(batchImages,bRightLp);
        sheet.panel.addView(batchFmtRow,UiKit.lp(a,-1,-2));
        UiKit.gap(a,sheet.panel,6);

        sheet.panel.addView(UiKit.text(a,"批量导出默认打包方式",11,UiKit.MUTED,false));
        UiKit.gap(a,sheet.panel,4);
        LinearLayout batchModeRow=UiKit.row(a);
        Button batchMerge=modeChip(a,"合并为一个 ZIP","save-batch-merge",() -> {});
        Button batchIndiv=modeChip(a,"逐个保存到目录","save-batch-indiv",() -> {});
        batchModeRow.addView(batchMerge,new LinearLayout.LayoutParams(0,UiKit.dp(a,34),1));
        LinearLayout.LayoutParams rightLp3=new LinearLayout.LayoutParams(0,UiKit.dp(a,34),1); rightLp3.leftMargin=UiKit.dp(a,6);
        batchModeRow.addView(batchIndiv,rightLp3);
        sheet.panel.addView(batchModeRow,UiKit.lp(a,-1,-2));
        UiKit.gap(a,sheet.panel,8);

        TextView currentPath=UiKit.text(a,"",11,UiKit.GREEN,true);
        currentPath.setTag("download-current-path");
        sheet.panel.addView(currentPath);
        UiKit.gap(a,sheet.panel,6);

        LinearLayout subDirRow=UiKit.row(a);
        EditText subDirInput=UiKit.loginField(a,"Download 下的默认子目录",false);
        subDirInput.setTag("download-subdir-input");
        subDirInput.setContentDescription("默认下载子目录");
        subDirRow.addView(subDirInput,new LinearLayout.LayoutParams(0,UiKit.dp(a,40),1));
        Button saveSubDir=UiKit.button(a,"保存默认子目录",true,() -> {});
        saveSubDir.setTag("download-save-subdir");
        saveSubDir.setTextSize(12);
        LinearLayout.LayoutParams saveSubLp=new LinearLayout.LayoutParams(UiKit.dp(a,112),UiKit.dp(a,40)); saveSubLp.leftMargin=UiKit.dp(a,6);
        subDirRow.addView(saveSubDir,saveSubLp);
        sheet.panel.addView(subDirRow,UiKit.lp(a,-1,-2));
        UiKit.gap(a,sheet.panel,8);

        LinearLayout bottomRow=UiKit.row(a);
        Button pickTree=UiKit.button(a,"选择自定义目录",false,() -> {
            Intent pick=new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
            pick.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION|Intent.FLAG_GRANT_WRITE_URI_PERMISSION|Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
            try { host.startActivityForResult(pick,pickDownloadDirRequestCode); } catch(Exception e) { host.toast("未找到系统目录选择器"); }
        });
        pickTree.setTag("download-pick-tree");
        pickTree.setTextSize(12);
        bottomRow.addView(pickTree,new LinearLayout.LayoutParams(0,UiKit.dp(a,38),1));

        Button resetPath=UiKit.button(a,"恢复默认设置",false,() -> {});
        resetPath.setTag("download-reset-path");
        resetPath.setTextSize(12);
        LinearLayout.LayoutParams resetLp=new LinearLayout.LayoutParams(0,UiKit.dp(a,38),1); resetLp.leftMargin=UiKit.dp(a,6);
        bottomRow.addView(resetPath,resetLp);
        sheet.panel.addView(bottomRow,UiKit.lp(a,-1,-2));

        Runnable syncUi=() -> {
            currentPath.setText("当前默认路径："+DownloadSettings.displayPath(prefs));
            subDirInput.setText(DownloadSettings.subDir(prefs));
            askSingle.setChecked(DownloadSettings.askSingleSettings(prefs));
            askBatch.setChecked(DownloadSettings.askBatchSettings(prefs));
            String sf=DownloadSettings.singleFormat(prefs);
            String bf=DownloadSettings.batchFormat(prefs);
            styleModeGroup(a,new Button[]{singlePptx,singleZip,singleImages},DownloadSettings.FORMAT_ZIP.equals(sf)?1:DownloadSettings.FORMAT_IMAGES.equals(sf)?2:0);
            styleModeGroup(a,new Button[]{batchPptx,batchZip,batchImages},DownloadSettings.FORMAT_ZIP.equals(bf)?1:DownloadSettings.FORMAT_IMAGES.equals(bf)?2:0);
            styleModeGroup(a,new Button[]{batchMerge,batchIndiv},DownloadSettings.batchMerge(prefs)?0:1);
        };
        syncUi.run();
        refreshDownloadSettingsUi=syncUi;

        askSingle.setOnCheckedChangeListener((v,value) -> DownloadSettings.setAskSingleSettings(prefs,value));
        askBatch.setOnCheckedChangeListener((v,value) -> DownloadSettings.setAskBatchSettings(prefs,value));
        singlePptx.setOnClickListener(v -> { DownloadSettings.saveSingleFormat(prefs,DownloadSettings.FORMAT_PPTX); syncUi.run(); });
        singleZip.setOnClickListener(v -> { DownloadSettings.saveSingleFormat(prefs,DownloadSettings.FORMAT_ZIP); syncUi.run(); });
        singleImages.setOnClickListener(v -> { DownloadSettings.saveSingleFormat(prefs,DownloadSettings.FORMAT_IMAGES); syncUi.run(); });
        batchPptx.setOnClickListener(v -> { DownloadSettings.saveBatchMode(prefs,DownloadSettings.FORMAT_PPTX,DownloadSettings.batchMerge(prefs)); syncUi.run(); });
        batchZip.setOnClickListener(v -> { DownloadSettings.saveBatchMode(prefs,DownloadSettings.FORMAT_ZIP,DownloadSettings.batchMerge(prefs)); syncUi.run(); });
        batchImages.setOnClickListener(v -> { DownloadSettings.saveBatchMode(prefs,DownloadSettings.FORMAT_IMAGES,DownloadSettings.batchMerge(prefs)); syncUi.run(); });
        batchMerge.setOnClickListener(v -> { DownloadSettings.saveBatchMode(prefs,DownloadSettings.batchFormat(prefs),true); syncUi.run(); });
        batchIndiv.setOnClickListener(v -> { DownloadSettings.saveBatchMode(prefs,DownloadSettings.batchFormat(prefs),false); syncUi.run(); });

        saveSubDir.setOnClickListener(v -> {
            DownloadSettings.saveSubDir(prefs,subDirInput.getText().toString());
            syncUi.run();
            host.toast("默认保存路径已保存为 "+DownloadSettings.displayPath(prefs));
        });
        resetPath.setOnClickListener(v -> {
            DownloadSettings.reset(prefs);
            syncUi.run();
            host.toast("已恢复默认保存设置：Download/"+DownloadSettings.DEFAULT_SUBDIR);
        });
        sheet.dialog.setOnDismissListener(d -> {
            if(refreshDownloadSettingsUi==syncUi) refreshDownloadSettingsUi=null;
            host.refreshSettingsIfVisible();
        });
        host.showSheet(sheet);
        if(sheet.dialog.getWindow()!=null) sheet.dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
    }

    void handleDownloadDirResult(int resultCode,Intent data) {
        if(resultCode!=Activity.RESULT_OK||data==null||data.getData()==null) return;
        DownloadSettings.saveTreeUri(host.activity(),host.prefs(),data.getData(),data.getFlags());
        if(refreshDownloadSettingsUi!=null) refreshDownloadSettingsUi.run();
        host.refreshSettingsIfVisible();
        host.toast("默认下载目录已设为 "+DownloadSettings.displayPath(host.prefs()));
    }
}
