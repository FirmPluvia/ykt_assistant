package com.ykt.assistant;

import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.net.Uri;
import android.os.Handler;
import android.os.SystemClock;
import android.provider.DocumentsContract;
import android.text.format.Formatter;
import android.view.Gravity;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.File;
import java.io.InterruptedIOException;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;

/** Encapsulates single presentation export, single slide image save, and multi-lesson batch export flows. */
final class ExportController {
    interface Task<T> { T get() throws Exception; }
    interface Done<T> { void accept(T value); }
    interface Fail { void accept(Exception error); }

    interface Host {
        Activity activity();
        Handler ui();
        SharedPreferences prefs();
        RainApi api();
        int accountEpoch();
        boolean isLoggedIn();
        void openLogin();
        void showSheet(UiKit.Sheet sheet);
        void toast(String message);
        String error(Exception e);
        void startActivityForResult(Intent intent,int requestCode);
        <T> void runExport(Task<T> task,Done<T> done,Fail fail);
        void syncDownloadState(boolean downloading,String pendingFormat,SingleImageFile pendingImage,Object activeDownload);
        LessonReport cachedReport(String lessonId);
        boolean isReportFresh(String lessonId);
        void cacheReport(String lessonId,LessonReport report);
        JSONObject cachedDeck(String key);
        void cacheDeck(String key,JSONObject deck);
        void onBatchExportFinished();
    }

    private final Host host;
    private final int saveRequestCode,saveImageRequestCode,pickBatchDirRequestCode,pickSingleImagesDirRequestCode;

    private boolean downloading;
    private String pendingFormat,pendingFolderName;
    private JSONObject exportPresentation;
    private RainApi pendingExportApi;
    private int pendingExportEpoch;

    private SingleImageFile pendingImage;
    private ImageSaveJob imageJob;
    private DownloadTask activeDownload;

    private BatchExportTask activeBatchExport;
    private List<BatchSlideExporter.LessonItem> pendingBatchItems;
    private String pendingBatchFormat;
    private boolean pendingBatchMerge;
    private RainApi pendingBatchApi;
    private int pendingBatchEpoch;

    ExportController(Host host,int saveRequestCode,int saveImageRequestCode,int pickBatchDirRequestCode,int pickSingleImagesDirRequestCode) {
        this.host=host;
        this.saveRequestCode=saveRequestCode;
        this.saveImageRequestCode=saveImageRequestCode;
        this.pickBatchDirRequestCode=pickBatchDirRequestCode;
        this.pickSingleImagesDirRequestCode=pickSingleImagesDirRequestCode;
    }

    boolean isBusy() {
        return downloading||pendingFormat!=null||activeBatchExport!=null;
    }

    private void publishState() {
        host.syncDownloadState(downloading,pendingFormat,pendingImage,activeDownload);
    }

    void cancelAndReset() {
        if(activeBatchExport!=null) { activeBatchExport.cancel(); activeBatchExport=null; }
        clearPendingBatch();
        if(imageJob!=null) { imageJob.cancel(); imageJob=null; }
        if(activeDownload!=null) { activeDownload.cancel(); activeDownload=null; }
        downloading=false;
        pendingFormat=null;
        pendingFolderName=null;
        pendingImage=null;
        exportPresentation=null;
        pendingExportApi=null;
        ExportForegroundService.stop(host.activity());
        publishState();
    }

    void openPresentationDownloadOptions(JSONObject shown,String classroomName) {
        if(shown==null||shown.optJSONArray("slides")==null||shown.optJSONArray("slides").length()==0) { host.toast("请先加载课件"); return; }
        if(isBusy()) { host.toast("已有保存任务，请先完成"); return; }
        Activity a=host.activity();
        final JSONObject selectedPresentation=shown;
        final RainApi owner=host.api();
        final int account=host.accountEpoch();
        final String folderName=DownloadSettings.sanitizeFolderSegment(classroomName==null||classroomName.trim().isEmpty()?shown.optString("title","雨课堂课件"):classroomName,"雨课堂课件");
        SharedPreferences prefs=host.prefs();
        if(!DownloadSettings.askSingleSettings(prefs)&&DownloadSettings.hasSingleDefaults(prefs)) {
            String fmt=DownloadSettings.singleFormat(prefs);
            if(DownloadSettings.FORMAT_IMAGES.equals(fmt)) startDirectImagesExport(owner,account,selectedPresentation,folderName,null);
            else startDirectPresentationExport(owner,account,selectedPresentation,fmt);
            return;
        }
        UiKit.Sheet sheet=UiKit.createSheet(a,"下载课件",shown.optString("title","当前课件"),false);
        String[] names={"PPTX 演示文稿","ZIP 页面图片","纯图片保存"},details={"图片版幻灯片，适合展示和复习","按页打包为 ZIP，便于整理和查阅","逐页保存原图到 "+DownloadSettings.displaySubDirPath(prefs,null,folderName)},formats={"pptx","zip","images"},badges={"PPTX","ZIP","IMG"};
        String savedFmt=DownloadSettings.singleFormat(prefs);
        final int[] selected={DownloadSettings.FORMAT_ZIP.equals(savedFmt)?1:DownloadSettings.FORMAT_IMAGES.equals(savedFmt)?2:0};
        LinearLayout[] rows=new LinearLayout[names.length];
        FrameLayout[] radios=new FrameLayout[names.length];
        for(int i=0;i<names.length;i++) {
            final int index=i;
            LinearLayout option=UiKit.row(a);
            option.setPadding(UiKit.dp(a,14),UiKit.dp(a,16),UiKit.dp(a,14),UiKit.dp(a,16));
            option.setMinimumHeight(UiKit.dp(a,86));
            option.setFocusable(true);
            TextView badge=UiKit.text(a,badges[i],10,UiKit.GREEN,true);
            badge.setGravity(Gravity.CENTER);
            badge.setBackground(UiKit.bg(a,UiKit.PALE,11,0));
            option.addView(badge,UiKit.lp(a,44,44));
            LinearLayout content=UiKit.column(a);
            content.setPadding(UiKit.dp(a,12),0,UiKit.dp(a,8),0);
            content.addView(UiKit.text(a,names[i],14,UiKit.INK,true));
            UiKit.gap(a,content,7);
            content.addView(UiKit.text(a,details[i],11,UiKit.MUTED,false));
            option.addView(content,new LinearLayout.LayoutParams(0,-2,1));
            FrameLayout radio=new FrameLayout(a);
            option.addView(radio,UiKit.lp(a,24,24));
            radios[i]=radio; rows[i]=option;
            sheet.panel.addView(option,UiKit.lp(a,-1,-2));
            UiKit.gap(a,sheet.panel,10);
            option.setOnClickListener(v -> { selected[0]=index; UiKit.updateFormatRows(a,rows,radios,index); });
        }
        UiKit.updateFormatRows(a,rows,radios,selected[0]);
        UiKit.gap(a,sheet.panel,10);
        sheet.panel.addView(UiKit.text(a,"PPTX 由课件页面图片生成，不是原始可编辑 PPT。",11,UiKit.MUTED,false));
        UiKit.gap(a,sheet.panel,6);
        sheet.panel.addView(UiKit.text(a,"默认保存路径："+DownloadSettings.displayPath(host.prefs()),11,UiKit.GREEN,true));
        UiKit.gap(a,sheet.panel,18);
        Runnable launchPicker=() -> {
            String format=formats[selected[0]];
            if(DownloadSettings.FORMAT_IMAGES.equals(format)) {
                launchSingleImagesDirPicker(owner,account,selectedPresentation,folderName);
                return;
            }
            String mime=SlideExporter.mimeForFormat(format);
            pendingFormat=format; exportPresentation=selectedPresentation; pendingExportApi=owner; pendingExportEpoch=account;
            publishState();
            String title=DownloadSettings.sanitizeFileName(selectedPresentation.optString("title","雨课堂课件"),"雨课堂课件",100);
            Intent save=new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType(mime).putExtra(Intent.EXTRA_TITLE,title+"."+format);
            try { host.startActivityForResult(save,saveRequestCode); } catch(Exception e) { pendingFormat=null; exportPresentation=null; pendingExportApi=null; publishState(); host.toast("未找到系统文件保存程序"); }
        };
        sheet.panel.addView(UiKit.button(a,"保存到默认路径",true,() -> {
            sheet.dialog.dismiss();
            if(account!=host.accountEpoch()||host.api()!=owner||owner==null||owner.isClosed()) { host.toast("账号已变更，请重新选择课件"); return; }
            String format=formats[selected[0]];
            DownloadSettings.rememberFirstSingleFormat(prefs,format);
            if(DownloadSettings.FORMAT_IMAGES.equals(format)) startDirectImagesExport(owner,account,selectedPresentation,folderName,null);
            else startDirectPresentationExport(owner,account,selectedPresentation,format);
        }));
        UiKit.gap(a,sheet.panel,10);
        sheet.panel.addView(UiKit.button(a,"选择保存位置",false,() -> {
            sheet.dialog.dismiss();
            if(account!=host.accountEpoch()||host.api()!=owner||owner==null||owner.isClosed()) { host.toast("账号已变更，请重新选择课件"); return; }
            DownloadSettings.rememberFirstSingleFormat(prefs,formats[selected[0]]);
            launchPicker.run();
        }));
        host.showSheet(sheet);
    }

    private void startDirectPresentationExport(RainApi owner,int ownerEpoch,JSONObject p,String format) {
        if(isBusy()) { host.toast("已有保存任务，请先完成"); return; }
        String title=DownloadSettings.sanitizeFileName(p.optString("title","雨课堂课件"),"雨课堂课件",100);
        String fileName=title+"."+format;
        String mime=SlideExporter.mimeForFormat(format);
        downloading=true;
        DownloadTask job=new DownloadTask(owner,ownerEpoch);
        activeDownload=job;
        publishState();
        String deckTitle=p.optString("title","当前课件");
        DownloadPanel panel=new DownloadPanel(job,deckTitle);
        job.panel=panel;
        ExportForegroundService.start(host.activity(),"正在导出课件",deckTitle);
        host.runExport(() -> {
            DownloadSettings.Target target=DownloadSettings.openTarget(host.activity(),host.prefs(),null,fileName,mime);
            SlideExporter.saveToTarget(host.activity(),s -> owner.slideImage(s,job),p,format,target,job::publish,job);
            return target.displayPath;
        },savedPath -> {
            downloading=false; activeDownload=null; ExportForegroundService.stop(host.activity()); publishState();
            panel.finish(true,false,"课件已保存到 "+savedPath);
        },e -> {
            downloading=false; activeDownload=null; ExportForegroundService.stop(host.activity()); publishState();
            boolean cancelled=job.cancelled.get();
            panel.finish(false,cancelled,cancelled?"保存任务已停止":host.error(e));
        });
    }

    private void launchSingleImagesDirPicker(RainApi owner,int account,JSONObject p,String folderName) {
        pendingFormat=DownloadSettings.FORMAT_IMAGES; pendingFolderName=folderName; exportPresentation=p; pendingExportApi=owner; pendingExportEpoch=account;
        publishState();
        Intent pick=new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
        pick.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION|Intent.FLAG_GRANT_WRITE_URI_PERMISSION|Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
        try { host.startActivityForResult(pick,pickSingleImagesDirRequestCode); } catch(Exception e) { pendingFormat=null; pendingFolderName=null; exportPresentation=null; pendingExportApi=null; publishState(); host.toast("未找到系统目录选择器"); }
    }

    void handleSingleImagesDirResult(int result,Intent data) {
        String folderName=pendingFolderName; JSONObject p=exportPresentation; RainApi owner=pendingExportApi; int ownerEpoch=pendingExportEpoch;
        pendingFormat=null; pendingFolderName=null; exportPresentation=null; pendingExportApi=null;
        publishState();
        if(result!=Activity.RESULT_OK||data==null||data.getData()==null||p==null) return;
        if(owner==null||owner.isClosed()||ownerEpoch!=host.accountEpoch()) { host.toast("账号已变更，请重新选择课件"); return; }
        Uri tree=data.getData();
        DownloadSettings.persistTreePermission(host.activity(),tree,data.getFlags());
        startDirectImagesExport(owner,ownerEpoch,p,folderName,tree);
    }

    private void startDirectImagesExport(RainApi owner,int ownerEpoch,JSONObject p,String folderName,Uri overrideTreeUri) {
        if(isBusy()) { host.toast("已有保存任务，请先完成"); return; }
        downloading=true;
        DownloadTask job=new DownloadTask(owner,ownerEpoch);
        activeDownload=job;
        publishState();
        String deckTitle=p.optString("title","当前课件");
        DownloadPanel panel=new DownloadPanel(job,deckTitle);
        job.panel=panel;
        String destDir=DownloadSettings.displaySubDirPath(host.prefs(),overrideTreeUri,folderName);
        ExportForegroundService.start(host.activity(),"正在导出课件图片",deckTitle);
        host.runExport(() -> {
            int pages=SlideExporter.saveImagesToDirectory(
                host.activity(),
                s -> owner.slideImage(s,job),
                p,
                (fileName,mime) -> DownloadSettings.openTargetInSubDir(host.activity(),host.prefs(),overrideTreeUri,folderName,fileName,mime),
                job::publish,
                job
            );
            return "共 "+pages+" 张图片已保存到 "+destDir;
        },msg -> {
            downloading=false; activeDownload=null; ExportForegroundService.stop(host.activity()); publishState();
            panel.finish(true,false,msg);
        },e -> {
            downloading=false; activeDownload=null; ExportForegroundService.stop(host.activity()); publishState();
            boolean cancelled=job.cancelled.get();
            panel.finish(false,cancelled,cancelled?"保存任务已停止":host.error(e));
        });
    }

    void handleSaveResult(int result,Intent data) {
        String format=pendingFormat; JSONObject p=exportPresentation; RainApi owner=pendingExportApi; int ownerEpoch=pendingExportEpoch;
        pendingFormat=null; exportPresentation=null; pendingExportApi=null;
        publishState();
        if(result!=Activity.RESULT_OK||data==null||data.getData()==null||format==null||p==null) return;
        Uri destination=data.getData();
        if(owner==null||owner.isClosed()||ownerEpoch!=host.accountEpoch()) {
            try { DocumentsContract.deleteDocument(host.activity().getContentResolver(),destination); } catch(Exception ignored) {}
            host.toast("账号已变更，请重新选择课件");
            return;
        }
        RainApi a=owner;
        downloading=true;
        DownloadTask job=new DownloadTask(a,ownerEpoch);
        activeDownload=job;
        publishState();
        String deckTitle=p.optString("title","当前课件");
        DownloadPanel panel=new DownloadPanel(job,deckTitle);
        job.panel=panel;
        ExportForegroundService.start(host.activity(),"正在导出课件",deckTitle);
        host.runExport(() -> {
            try {
                SlideExporter.save(host.activity(),s -> a.slideImage(s,job),p,format,destination,job::publish,job);
                return true;
            } catch(Exception e) {
                try { DocumentsContract.deleteDocument(host.activity().getContentResolver(),destination); } catch(Exception ignored) {}
                throw e;
            }
        },ok -> {
            downloading=false; activeDownload=null; ExportForegroundService.stop(host.activity()); publishState();
            panel.finish(true,false,"课件已保存到所选位置");
        },e -> {
            downloading=false; activeDownload=null; ExportForegroundService.stop(host.activity()); publishState();
            boolean cancelled=job.cancelled.get();
            panel.finish(false,cancelled,cancelled?"保存任务已停止":host.error(e));
        });
    }

    void openImageSaveOptions(JSONObject deck,int index) {
        JSONArray slides=deck==null?null:deck.optJSONArray("slides");
        if(slides==null||index<0||index>=slides.length()||slides.optJSONObject(index)==null) { host.toast("请先加载本页课件"); return; }
        if(isBusy()) { host.toast("已有保存任务，请先完成"); return; }
        final JSONObject slide;
        try { slide=new JSONObject(slides.getJSONObject(index).toString()); } catch(Exception e) { host.toast("本页数据不完整，请刷新课件"); return; }
        Activity a=host.activity();
        RainApi owner=host.api();
        int account=host.accountEpoch();
        String title=deck.optString("title","雨课堂课件");
        UiKit.Sheet sheet=UiKit.createSheet(a,"本页图片",title+" · 第 "+(index+1)+" 页",false);
        sheet.panel.addView(UiKit.text(a,"默认保存路径："+DownloadSettings.displayPath(host.prefs()),11,UiKit.GREEN,true));
        UiKit.gap(a,sheet.panel,14);
        sheet.panel.addView(UiKit.button(a,"保存到默认路径",true,() -> {
            sheet.dialog.dismiss();
            if(account!=host.accountEpoch()||owner==null||host.api()!=owner||owner.isClosed()) { host.toast("账号已变更，请重新选择图片"); return; }
            if(isBusy()) { host.toast("已有保存任务，请先完成"); return; }
            fetchSingleImage(owner,slide,title,index+1,true);
        }));
        UiKit.gap(a,sheet.panel,10);
        sheet.panel.addView(UiKit.button(a,"选择保存位置",false,() -> {
            sheet.dialog.dismiss();
            if(account!=host.accountEpoch()||owner==null||host.api()!=owner||owner.isClosed()) { host.toast("账号已变更，请重新选择图片"); return; }
            if(isBusy()) { host.toast("已有保存任务，请先完成"); return; }
            fetchSingleImage(owner,slide,title,index+1,false);
        }));
        host.showSheet(sheet);
    }

    private void fetchSingleImage(RainApi owner,JSONObject slide,String title,int pageNumber,boolean directSave) {
        Activity a=host.activity();
        ImageSaveJob job=new ImageSaveJob(owner);
        imageJob=job; downloading=true; pendingFormat="image";
        publishState();
        UiKit.Sheet loading=UiKit.createSheet(a,directSave?"正在保存本页图片":"正在读取图片",directSave?"正在下载并保存到 "+DownloadSettings.displayPath(host.prefs()):"读取完成后可选择图片保存位置。",false);
        ProgressBar spinner=new ProgressBar(a);
        spinner.setIndeterminateTintList(ColorStateList.valueOf(UiKit.GREEN));
        LinearLayout.LayoutParams p=UiKit.lp(a,28,28);
        p.gravity=Gravity.CENTER_HORIZONTAL;
        loading.panel.addView(spinner,p);
        UiKit.gap(a,loading.panel,18);
        loading.close.setOnClickListener(v -> { job.cancel(); loading.dialog.cancel(); });
        loading.dialog.setOnDismissListener(d -> { if(imageJob==job&&downloading) job.cancel(); });
        host.showSheet(loading);
        if(directSave) {
            host.runExport(() -> {
                SingleImageFile file=SingleImageFile.from(owner.slideImage(slide,job));
                if(job.getAsBoolean()) throw new InterruptedIOException("保存已取消");
                String name=DownloadSettings.sanitizeFileName(title,"雨课堂课件",80)+"-第"+pageNumber+"页."+file.extension;
                DownloadSettings.Target target=DownloadSettings.openTarget(a,host.prefs(),null,name,file.mime);
                file.saveToTarget(target,job,null);
                return target.displayPath;
            },savedPath -> {
                if(imageJob!=job) return;
                downloading=false; loading.dialog.dismiss(); clearSingleImage(job);
                host.toast("本页图片已保存到 "+savedPath);
            },e -> {
                if(imageJob!=job) return;
                downloading=false; loading.dialog.dismiss(); clearSingleImage(job);
                host.toast(job.getAsBoolean()?"已取消保存":"图片保存失败："+host.error(e));
            });
            return;
        }
        host.runExport(() -> {
            SingleImageFile file=SingleImageFile.from(owner.slideImage(slide,job));
            if(job.getAsBoolean()) throw new InterruptedIOException("保存已取消");
            return file;
        },file -> {
            if(imageJob!=job) return;
            downloading=false; loading.dialog.dismiss();
            if(job.getAsBoolean()) { clearSingleImage(job); host.toast("已取消保存"); return; }
            pendingImage=file;
            publishState();
            String name=DownloadSettings.sanitizeFileName(title,"雨课堂课件",80);
            Intent save=new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType(file.mime).putExtra(Intent.EXTRA_TITLE,name+"-第"+pageNumber+"页."+file.extension);
            try { host.startActivityForResult(save,saveImageRequestCode); } catch(Exception e) { clearSingleImage(job); host.toast("未找到系统文件保存程序"); }
        },e -> {
            if(imageJob!=job) return;
            downloading=false; loading.dialog.dismiss(); clearSingleImage(job);
            host.toast(job.getAsBoolean()?"已取消保存":"图片读取失败："+host.error(e));
        });
    }

    void handleSaveImageResult(int result,Intent data) {
        ImageSaveJob job=imageJob; SingleImageFile file=pendingImage; pendingImage=null;
        if("image".equals(pendingFormat)) pendingFormat=null;
        publishState();
        if(result!=Activity.RESULT_OK||data==null||data.getData()==null) { if(job!=null) { job.cancel(); clearSingleImage(job); } return; }
        Uri uri=data.getData();
        if(job==null||file==null||job.getAsBoolean()||job.owner!=host.api()) {
            deleteImageDocument(uri);
            if(job!=null) clearSingleImage(job);
            host.toast("保存请求已失效，请重新选择图片");
            return;
        }
        Activity a=host.activity();
        downloading=true;
        publishState();
        UiKit.Sheet saving=UiKit.createSheet(a,"保存本页图片","正在保存到你选择的位置…",false);
        ProgressBar bar=new ProgressBar(a,null,android.R.attr.progressBarStyleHorizontal);
        bar.setMax(100); bar.setProgressTintList(ColorStateList.valueOf(UiKit.GREEN));
        saving.panel.addView(bar,UiKit.lp(a,-1,8));
        UiKit.gap(a,saving.panel,16);
        TextView percent=UiKit.text(a,"0%",13,UiKit.GREEN,true);
        percent.setGravity(Gravity.CENTER);
        saving.panel.addView(percent);
        UiKit.gap(a,saving.panel,18);
        saving.close.setOnClickListener(v -> { job.cancel(); saving.dialog.cancel(); });
        saving.dialog.setOnDismissListener(d -> { if(imageJob==job&&downloading) job.cancel(); });
        host.showSheet(saving);
        host.runExport(() -> {
            try {
                file.save(a,uri,job,value -> host.ui().post(() -> {
                    if(!a.isDestroyed()&&imageJob==job&&!job.getAsBoolean()) {
                        bar.setProgress(value);
                        percent.setText(a.getString(R.string.export_percent,value));
                    }
                }));
                return true;
            } catch(Exception e) {
                deleteImageDocument(uri);
                throw e;
            }
        },ok -> {
            downloading=false; clearSingleImage(job); saving.dialog.dismiss();
            host.toast("本页图片已保存");
        },e -> {
            downloading=false; clearSingleImage(job); saving.dialog.dismiss();
            host.toast(job.getAsBoolean()?"已取消保存":"图片保存失败："+host.error(e));
        });
    }

    void openBatchExportOptions(List<BatchSlideExporter.LessonItem> items) {
        if(!host.isLoggedIn()||host.api()==null||host.api().isClosed()) { host.openLogin(); return; }
        if(isBusy()) { host.toast("已有保存任务，请先完成"); return; }
        if(items==null||items.isEmpty()) { host.toast("请先选择要导出的课堂"); return; }
        Activity a=host.activity();
        SharedPreferences prefs=host.prefs();
        final RainApi owner=host.api();
        final int account=host.accountEpoch();
        if(!DownloadSettings.askBatchSettings(prefs)&&DownloadSettings.hasBatchDefaults(prefs)) {
            startBatchExport(owner,account,items,DownloadSettings.batchFormat(prefs),DownloadSettings.batchMerge(prefs),null);
            return;
        }
        UiKit.Sheet sheet=UiKit.createSheet(a,"批量导出课件","已选 "+items.size()+" 节课堂，将自动读取各课堂的全部课件。",false);
        sheet.panel.addView(UiKit.text(a,"1. 选择课件格式",12,UiKit.INK,true));
        UiKit.gap(a,sheet.panel,8);
        String[] fmtNames={"PPTX 演示文稿","ZIP 页面图片","纯图片保存"},fmtDetails={"每个课件生成图片版 PPTX","每个课件保存为页面图片 ZIP","逐页保存原图到 <目录>/课堂名 子目录"},formats={"pptx","zip","images"},fmtBadges={"PPTX","ZIP","IMG"};
        String savedBatchFmt=DownloadSettings.batchFormat(prefs);
        final int[] selectedFmt={DownloadSettings.FORMAT_ZIP.equals(savedBatchFmt)?1:DownloadSettings.FORMAT_IMAGES.equals(savedBatchFmt)?2:0};
        final int[] selectedMode={DownloadSettings.batchMerge(prefs)?0:1};
        final LinearLayout[] fmtRows=new LinearLayout[3];
        final FrameLayout[] fmtRadios=new FrameLayout[3];
        final LinearLayout[] modeRows=new LinearLayout[2];
        final FrameLayout[] modeRadios=new FrameLayout[2];
        final TextView[] modeDetailViews=new TextView[2];
        final Runnable syncModeDetails=() -> {
            if(modeDetailViews[0]==null||modeDetailViews[1]==null) return;
            if(selectedFmt[0]==2) {
                modeDetailViews[0].setText("按 <课堂名>/001.png 单层分目录打包进单个 ZIP");
                modeDetailViews[1].setText("直接按 <目录>/<课堂名>/001.png 保存逐页原图");
            } else {
                modeDetailViews[0].setText("所有导出的课件打包合并为单个 ZIP 压缩包");
                modeDetailViews[1].setText("每份课件单独保存为独立文件到目标目录");
            }
        };
        for(int i=0;i<3;i++) {
            final int index=i;
            LinearLayout option=UiKit.row(a);
            option.setPadding(UiKit.dp(a,12),UiKit.dp(a,12),UiKit.dp(a,12),UiKit.dp(a,12));
            option.setMinimumHeight(UiKit.dp(a,72));
            option.setFocusable(true);
            TextView badge=UiKit.text(a,fmtBadges[i],10,UiKit.GREEN,true);
            badge.setGravity(Gravity.CENTER);
            badge.setBackground(UiKit.bg(a,UiKit.PALE,11,0));
            option.addView(badge,UiKit.lp(a,42,42));
            LinearLayout content=UiKit.column(a);
            content.setPadding(UiKit.dp(a,12),0,UiKit.dp(a,8),0);
            content.addView(UiKit.text(a,fmtNames[i],14,UiKit.INK,true));
            UiKit.gap(a,content,4);
            content.addView(UiKit.text(a,fmtDetails[i],11,UiKit.MUTED,false));
            option.addView(content,new LinearLayout.LayoutParams(0,-2,1));
            FrameLayout radio=new FrameLayout(a);
            option.addView(radio,UiKit.lp(a,22,22));
            fmtRadios[i]=radio; fmtRows[i]=option;
            sheet.panel.addView(option,UiKit.lp(a,-1,-2));
            UiKit.gap(a,sheet.panel,8);
            option.setOnClickListener(v -> {
                boolean switchedToImages=index==2&&selectedFmt[0]!=2;
                selectedFmt[0]=index;
                UiKit.updateFormatRows(a,fmtRows,fmtRadios,index);
                if(switchedToImages&&selectedMode[0]==0) {
                    selectedMode[0]=1;
                    if(modeRows[0]!=null) UiKit.updateFormatRows(a,modeRows,modeRadios,1);
                }
                syncModeDetails.run();
            });
        }
        UiKit.updateFormatRows(a,fmtRows,fmtRadios,selectedFmt[0]);
        UiKit.gap(a,sheet.panel,8);

        sheet.panel.addView(UiKit.text(a,"2. 选择保存方式",12,UiKit.INK,true));
        UiKit.gap(a,sheet.panel,8);
        String[] modeNames={"合并为一个 ZIP","逐个保存到目录"},modeDetails={"所有导出的课件打包合并为单个 ZIP 压缩包","每份课件单独保存为独立文件到目标目录"},modeBadges={"合并","逐个"};
        for(int i=0;i<2;i++) {
            final int index=i;
            LinearLayout option=UiKit.row(a);
            option.setPadding(UiKit.dp(a,12),UiKit.dp(a,12),UiKit.dp(a,12),UiKit.dp(a,12));
            option.setMinimumHeight(UiKit.dp(a,72));
            option.setFocusable(true);
            TextView badge=UiKit.text(a,modeBadges[i],10,UiKit.GREEN,true);
            badge.setGravity(Gravity.CENTER);
            badge.setBackground(UiKit.bg(a,UiKit.PALE,11,0));
            option.addView(badge,UiKit.lp(a,42,42));
            LinearLayout content=UiKit.column(a);
            content.setPadding(UiKit.dp(a,12),0,UiKit.dp(a,8),0);
            content.addView(UiKit.text(a,modeNames[i],14,UiKit.INK,true));
            UiKit.gap(a,content,4);
            TextView detailView=UiKit.text(a,modeDetails[i],11,UiKit.MUTED,false);
            modeDetailViews[i]=detailView;
            content.addView(detailView);
            option.addView(content,new LinearLayout.LayoutParams(0,-2,1));
            FrameLayout radio=new FrameLayout(a);
            option.addView(radio,UiKit.lp(a,22,22));
            modeRadios[i]=radio; modeRows[i]=option;
            sheet.panel.addView(option,UiKit.lp(a,-1,-2));
            UiKit.gap(a,sheet.panel,8);
            option.setOnClickListener(v -> { selectedMode[0]=index; UiKit.updateFormatRows(a,modeRows,modeRadios,index); });
        }
        syncModeDetails.run();
        UiKit.updateFormatRows(a,modeRows,modeRadios,selectedMode[0]);
        UiKit.gap(a,sheet.panel,8);
        sheet.panel.addView(UiKit.text(a,"默认保存路径："+DownloadSettings.displayPath(host.prefs()),11,UiKit.GREEN,true));
        UiKit.gap(a,sheet.panel,16);

        sheet.panel.addView(UiKit.button(a,"开始导出（默认路径）",true,() -> {
            sheet.dialog.dismiss();
            if(account!=host.accountEpoch()||host.api()!=owner||owner==null||owner.isClosed()) { host.toast("账号已变更，请重新选择课堂"); return; }
            DownloadSettings.rememberFirstBatchMode(prefs,formats[selectedFmt[0]],selectedMode[0]==0);
            startBatchExport(owner,account,items,formats[selectedFmt[0]],selectedMode[0]==0,null);
        }));
        UiKit.gap(a,sheet.panel,10);
        sheet.panel.addView(UiKit.button(a,"选择指定目录并导出",false,() -> {
            sheet.dialog.dismiss();
            if(account!=host.accountEpoch()||host.api()!=owner||owner==null||owner.isClosed()) { host.toast("账号已变更，请重新选择课堂"); return; }
            DownloadSettings.rememberFirstBatchMode(prefs,formats[selectedFmt[0]],selectedMode[0]==0);
            pendingBatchItems=items; pendingBatchFormat=formats[selectedFmt[0]]; pendingBatchMerge=selectedMode[0]==0; pendingBatchApi=owner; pendingBatchEpoch=account;
            Intent pick=new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
            pick.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION|Intent.FLAG_GRANT_WRITE_URI_PERMISSION|Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
            try { host.startActivityForResult(pick,pickBatchDirRequestCode); } catch(Exception e) { clearPendingBatch(); host.toast("未找到系统目录选择器"); }
        }));
        host.showSheet(sheet);
    }

    void handleBatchDirResult(int result,Intent data) {
        List<BatchSlideExporter.LessonItem> items=pendingBatchItems;
        String fmt=pendingBatchFormat;
        boolean merge=pendingBatchMerge;
        RainApi owner=pendingBatchApi;
        int epoch=pendingBatchEpoch;
        clearPendingBatch();
        if(result!=Activity.RESULT_OK||data==null||data.getData()==null||items==null||fmt==null) return;
        if(owner==null||owner.isClosed()||epoch!=host.accountEpoch()) { host.toast("账号已变更，请重新选择课堂"); return; }
        Uri tree=data.getData();
        DownloadSettings.persistTreePermission(host.activity(),tree,data.getFlags());
        startBatchExport(owner,epoch,items,fmt,merge,tree);
    }

    private void startBatchExport(RainApi owner,int ownerEpoch,List<BatchSlideExporter.LessonItem> items,String format,boolean merge,Uri overrideTreeUri) {
        if(isBusy()) { host.toast("已有保存任务，请先完成"); return; }
        Activity a=host.activity();
        downloading=true;
        BatchExportTask job=new BatchExportTask(owner,ownerEpoch);
        activeBatchExport=job;
        publishState();
        BatchExportPanel panel=new BatchExportPanel(job,items.size(),format,merge);
        job.panel=panel;
        ExportForegroundService.start(a,"正在批量导出课件","共 "+items.size()+" 节课堂 · "+DownloadSettings.formatLabel(format));
        String destDirLabel=overrideTreeUri!=null?DownloadSettings.formatTreeLabel(overrideTreeUri):DownloadSettings.displayPath(host.prefs());
        BatchSlideExporter.LessonSource source=new BatchSlideExporter.LessonSource() {
            @Override public LessonReport report(String lessonId) throws Exception {
                LessonReport cached=host.cachedReport(lessonId);
                if(cached!=null&&cached.detail!=null&&cached.detailError==null&&host.isReportFresh(lessonId)) return cached;
                JSONObject detail=owner.lessonDetail(lessonId);
                JSONObject info=cached==null?null:cached.info;
                String infoError=cached==null?null:cached.infoError;
                LessonReport fresh=new LessonReport(lessonId,info,detail,infoError,null);
                host.ui().post(() -> { if(!a.isDestroyed()&&host.api()==owner&&ownerEpoch==host.accountEpoch()) host.cacheReport(lessonId,fresh); });
                return fresh;
            }
            @Override public JSONObject presentation(String lessonId,String presentationId) throws Exception {
                String key=lessonId+"|"+presentationId;
                JSONObject cached=host.cachedDeck(key);
                if(cached!=null) return cached;
                JSONObject fresh=owner.originalPresentation(lessonId,presentationId);
                host.ui().post(() -> { if(!a.isDestroyed()&&host.api()==owner&&ownerEpoch==host.accountEpoch()) host.cacheDeck(key,fresh); });
                return fresh;
            }
            @Override public byte[] slideImage(JSONObject slide) throws Exception {
                return owner.slideImage(slide,job);
            }
        };
        host.runExport(() -> BatchSlideExporter.export(
            a,
            items,
            format,
            merge,
            source,
            new BatchSlideExporter.TargetOpener() {
                @Override public DownloadSettings.Target open(String fileName,String mime) throws Exception {
                    return DownloadSettings.openTarget(a,host.prefs(),overrideTreeUri,fileName,mime);
                }
                @Override public DownloadSettings.Target openInSubDir(String subDir,String fileName,String mime) throws Exception {
                    return DownloadSettings.openTargetInSubDir(a,host.prefs(),overrideTreeUri,subDir,fileName,mime);
                }
            },
            p -> {
                ExportForegroundService.update(a,"正在批量导出课件 ("+p.percent+"%)",p.detail!=null&&!p.detail.isEmpty()?p.detail:(p.currentLesson==null?"正在导出…":p.currentLesson),p.percent,false);
                host.ui().post(() -> { if(!a.isDestroyed()&&activeBatchExport==job&&!job.getAsBoolean()) panel.update(p); });
            },
            job
        ),result -> {
            downloading=false; activeBatchExport=null; ExportForegroundService.stop(a); publishState();
            host.onBatchExportFinished();
            String where=result.merged&&!result.savedPaths.isEmpty()?"已保存到 "+result.savedPaths.get(0):"已逐个保存到 "+destDirLabel;
            if(!result.warnings.isEmpty()) {
                int show=Math.min(3,result.warnings.size());
                StringBuilder w=new StringBuilder(where).append("\n");
                for(int i=0;i<show;i++) w.append("· ").append(result.warnings.get(i)).append(i+1<show?"\n":"");
                if(result.warnings.size()>show) w.append("\n另有 ").append(result.warnings.size()-show).append(" 条提示");
                where=w.toString();
            }
            panel.finish(true,false,"批量导出完成",result.summaryLine(),where);
        },e -> {
            downloading=false; activeBatchExport=null; ExportForegroundService.stop(a); publishState();
            boolean cancelled=job.cancelled.get();
            panel.finish(false,cancelled,cancelled?"已取消批量导出":"批量导出失败",cancelled?"批量导出任务已停止":host.error(e),cancelled?"未完成的文件已尝试清理":"可稍后重试或调整所选课堂");
        });
    }

    private void clearSingleImage(ImageSaveJob job) {
        if(imageJob!=job) return;
        imageJob=null; pendingImage=null;
        if("image".equals(pendingFormat)) pendingFormat=null;
        publishState();
    }

    private void clearPendingBatch() {
        pendingBatchItems=null; pendingBatchFormat=null; pendingBatchApi=null; pendingBatchMerge=false;
    }

    private void deleteImageDocument(Uri uri) {
        try {
            if("file".equals(uri.getScheme())) { new File(uri.getPath()).delete(); return; }
            if(!DocumentsContract.deleteDocument(host.activity().getContentResolver(),uri)) host.activity().getContentResolver().delete(uri,null,null);
        } catch(Exception ignored) {}
    }

    private final class ImageSaveJob implements BooleanSupplier {
        final RainApi owner;
        final int epoch=host.accountEpoch();
        final AtomicBoolean cancelled=new AtomicBoolean();
        ImageSaveJob(RainApi owner) { this.owner=owner; }
        @Override public boolean getAsBoolean() { return cancelled.get()||epoch!=host.accountEpoch()||owner.isClosed()||Thread.currentThread().isInterrupted(); }
        void cancel() { cancelled.set(true); owner.cancelOperation(this); }
    }

    final class DownloadTask implements BooleanSupplier {
        final RainApi owner;
        final int epoch;
        final AtomicBoolean cancelled=new AtomicBoolean();
        long lastUpdate;
        ExportProgress.Stage lastStage;
        DownloadPanel panel;
        DownloadTask(RainApi owner,int epoch) { this.owner=owner; this.epoch=epoch; }
        @Override public boolean getAsBoolean() { return cancelled.get()||owner.isClosed()||epoch!=host.accountEpoch()||Thread.currentThread().isInterrupted(); }
        void cancel() {
            cancelled.set(true); owner.cancelOperation(this);
            if(panel!=null&&panel.sheet.dialog.isShowing()) {
                panel.headline.setText("正在取消…");
                panel.description.setText("正在停止下载并清理未完成的文件");
                panel.action.setEnabled(false);
            }
        }
        void publish(ExportProgress progress) {
            long now=SystemClock.elapsedRealtime();
            if(progress.stage==lastStage&&now-lastUpdate<100&&progress.percent()!=100) return;
            lastUpdate=now; lastStage=progress.stage;
            String fgDetail=progress.stage==ExportProgress.Stage.FETCH?"正在获取页面 "+progress.pages+"/"+progress.totalPages:progress.stage==ExportProgress.Stage.BUILD?"正在生成课件文件":"正在保存 "+progress.percent()+"%";
            ExportForegroundService.update(host.activity(),"正在导出课件",fgDetail,progress.percent(),progress.stage==ExportProgress.Stage.BUILD);
            host.ui().post(() -> { if(!host.activity().isDestroyed()&&activeDownload==this&&!getAsBoolean()) panel.update(progress); });
        }
    }

    private final class DownloadPanel {
        final UiKit.Sheet sheet;
        final TextView headline,description,detail;
        final TextView[] stages=new TextView[3];
        final ProgressBar progress;
        final ImageButton action;
        DownloadPanel(DownloadTask job,String title) {
            Activity a=host.activity();
            sheet=UiKit.createSheet(a,"保存课件",title,false);
            LinearLayout steps=UiKit.row(a);
            String[] labels={"1 获取页面","2 生成文件","3 保存文件"};
            for(int i=0;i<3;i++) {
                TextView step=UiKit.text(a,labels[i],10,i==0?UiKit.GREEN:UiKit.MUTED,true);
                step.setGravity(Gravity.CENTER);
                step.setPadding(UiKit.dp(a,4),UiKit.dp(a,10),UiKit.dp(a,4),UiKit.dp(a,10));
                step.setBackground(UiKit.bg(a,i==0?UiKit.PALE:UiKit.BG,10,0));
                stages[i]=step;
                steps.addView(step,new LinearLayout.LayoutParams(0,-2,1));
            }
            sheet.panel.addView(steps); UiKit.gap(a,sheet.panel,28);
            headline=UiKit.text(a,"准备下载",30,UiKit.INK,true); headline.setGravity(Gravity.CENTER); sheet.panel.addView(headline); UiKit.gap(a,sheet.panel,10);
            description=UiKit.text(a,"正在准备课件页面",13,UiKit.MUTED,false); description.setGravity(Gravity.CENTER); sheet.panel.addView(description); UiKit.gap(a,sheet.panel,24);
            progress=new ProgressBar(a,null,android.R.attr.progressBarStyleHorizontal);
            progress.setMax(100); progress.setProgressTintList(ColorStateList.valueOf(UiKit.GREEN)); progress.setProgressBackgroundTintList(ColorStateList.valueOf(UiKit.PALE)); progress.setIndeterminateTintList(ColorStateList.valueOf(UiKit.GREEN));
            sheet.panel.addView(progress,UiKit.lp(a,-1,8)); UiKit.gap(a,sheet.panel,12);
            detail=UiKit.text(a,"",11,UiKit.MUTED,false); detail.setGravity(Gravity.CENTER); sheet.panel.addView(detail); UiKit.gap(a,sheet.panel,26);
            action=sheet.close; action.setOnClickListener(v -> { job.cancel(); sheet.dialog.cancel(); });
            sheet.dialog.setCanceledOnTouchOutside(false); sheet.dialog.setOnCancelListener(d -> job.cancel());
            host.showSheet(sheet);
        }
        void update(ExportProgress state) {
            Activity a=host.activity();
            int phase=state.stage==ExportProgress.Stage.FETCH?0:state.stage==ExportProgress.Stage.BUILD?1:2;
            for(int i=0;i<stages.length;i++) { stages[i].setTextColor(i<=phase?UiKit.GREEN:UiKit.MUTED); stages[i].setBackground(UiKit.bg(a,i==phase?UiKit.PALE:UiKit.BG,10,0)); }
            progress.setIndeterminate(state.stage==ExportProgress.Stage.BUILD);
            if(state.stage!=ExportProgress.Stage.BUILD) progress.setProgress(state.percent());
            if(state.stage==ExportProgress.Stage.FETCH) { headline.setText(a.getString(R.string.page_number,state.pages,state.totalPages)); description.setText("页面已准备"); detail.setText("正在从雨课堂获取课件图片"); }
            else if(state.stage==ExportProgress.Stage.BUILD) { headline.setText("正在生成"); description.setText("正在整理课件文件"); detail.setText("图片已就绪，文件正在本机生成"); }
            else { headline.setText(a.getString(R.string.export_percent,state.percent())); description.setText("正在保存到所选位置"); detail.setText(a.getString(R.string.export_bytes,Formatter.formatShortFileSize(a,state.bytes),Formatter.formatShortFileSize(a,state.totalBytes))); }
        }
        void finish(boolean saved,boolean cancelled,String message) {
            Activity a=host.activity();
            progress.setIndeterminate(false); progress.setProgress(saved?100:0);
            headline.setText(saved?"保存完成":cancelled?"已取消保存":"保存失败");
            description.setText(message);
            detail.setText(saved?"文件已保存到目标位置":cancelled?"未完成的文件已尝试清理":"可刷新课件后重新下载");
            for(TextView stage:stages) stage.setBackground(UiKit.bg(a,saved?UiKit.PALE:UiKit.BG,10,0));
            action.setEnabled(true); action.setContentDescription("关闭保存课件"); action.setOnClickListener(v -> sheet.dialog.dismiss());
        }
    }

    private final class BatchExportTask implements BooleanSupplier {
        final RainApi owner;
        final int epoch;
        final AtomicBoolean cancelled=new AtomicBoolean();
        BatchExportPanel panel;
        BatchExportTask(RainApi owner,int epoch) { this.owner=owner; this.epoch=epoch; }
        @Override public boolean getAsBoolean() { return cancelled.get()||owner.isClosed()||epoch!=host.accountEpoch()||Thread.currentThread().isInterrupted(); }
        void cancel() {
            cancelled.set(true); owner.cancelOperation(this);
            if(panel!=null&&panel.sheet.dialog.isShowing()) {
                panel.headline.setText("正在取消…");
                panel.description.setText("正在停止批量导出并清理未完成的文件");
                panel.action.setEnabled(false);
            }
        }
    }

    private final class BatchExportPanel {
        final UiKit.Sheet sheet;
        final TextView headline,description,detail,stats;
        final ProgressBar progress;
        final ImageButton action;
        BatchExportPanel(BatchExportTask job,int lessonCount,String format,boolean merge) {
            Activity a=host.activity();
            sheet=UiKit.createSheet(a,"批量导出课件","共 "+lessonCount+" 节课堂 · "+DownloadSettings.formatLabel(format)+" · "+(merge?"合并为一个 ZIP":"逐个保存到目录"),false);
            headline=UiKit.text(a,"0%",30,UiKit.INK,true); headline.setGravity(Gravity.CENTER); sheet.panel.addView(headline); UiKit.gap(a,sheet.panel,8);
            description=UiKit.text(a,"正在准备批量导出…",13,UiKit.INK,true); description.setGravity(Gravity.CENTER); sheet.panel.addView(description); UiKit.gap(a,sheet.panel,6);
            detail=UiKit.text(a,"",11,UiKit.MUTED,false); detail.setGravity(Gravity.CENTER); sheet.panel.addView(detail); UiKit.gap(a,sheet.panel,18);
            progress=new ProgressBar(a,null,android.R.attr.progressBarStyleHorizontal);
            progress.setMax(100); progress.setProgressTintList(ColorStateList.valueOf(UiKit.GREEN)); progress.setProgressBackgroundTintList(ColorStateList.valueOf(UiKit.PALE));
            sheet.panel.addView(progress,UiKit.lp(a,-1,8)); UiKit.gap(a,sheet.panel,12);
            stats=UiKit.text(a,"已导出 0 份",11,UiKit.MUTED,false); stats.setGravity(Gravity.CENTER); sheet.panel.addView(stats); UiKit.gap(a,sheet.panel,18);
            action=sheet.close; action.setOnClickListener(v -> { job.cancel(); sheet.dialog.cancel(); });
            sheet.dialog.setCanceledOnTouchOutside(false); sheet.dialog.setOnCancelListener(d -> job.cancel());
            host.showSheet(sheet);
        }
        void update(BatchSlideExporter.Progress p) {
            Activity a=host.activity();
            progress.setProgress(p.percent);
            headline.setText(a.getString(R.string.export_percent,p.percent));
            String head="第 "+p.lessonIndex+"/"+p.lessonTotal+" 节 · "+p.currentLesson;
            if(!p.currentDeck.isEmpty()) head+=" · "+p.currentDeck;
            description.setText(head);
            detail.setText(p.detail);
            StringBuilder s=new StringBuilder("已导出 ").append(p.exportedDecks).append(" 份");
            if(p.skippedLessons>0) s.append(" · 跳过 ").append(p.skippedLessons).append(" 节");
            if(p.failedDecks>0) s.append(" · 失败 ").append(p.failedDecks).append(" 份");
            stats.setText(s.toString());
        }
        void finish(boolean ok,boolean cancelled,String title,String subtitle,String extra) {
            progress.setProgress(ok?100:0);
            headline.setText(title);
            description.setText(subtitle);
            detail.setText(extra);
            action.setEnabled(true); action.setContentDescription("关闭批量导出"); action.setOnClickListener(v -> sheet.dialog.dismiss());
        }
    }
}
