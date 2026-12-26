package com.ykt.assistant;

import android.app.Dialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.net.Uri;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.TextView;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.shadows.ShadowDialog;
import org.robolectric.shadows.ShadowLooper;
import java.io.File;
import java.io.InterruptedIOException;
import java.io.OutputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.Enumeration;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=28)
public class DownloadSettingsAndBatchExportTest {
    private static final byte[] PNG_1X1=Base64.getDecoder().decode(
        "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mP8/x8AAwMCAO+a4n8AAAAASUVORK5CYII="
    );

    @Test public void downloadSettingsDefaultsNormalizeAndPersist() {
        Context context=RuntimeEnvironment.getApplication();
        SharedPreferences prefs=context.getSharedPreferences("download_settings_test",Context.MODE_PRIVATE);
        prefs.edit().clear().apply();

        assertEquals("雨课堂课件",DownloadSettings.subDir(prefs));
        assertEquals("Download/雨课堂课件",DownloadSettings.displayPath(prefs));
        assertTrue(DownloadSettings.summary(prefs).startsWith("Download/雨课堂课件"));
        assertTrue(DownloadSettings.askSingleSettings(prefs));
        assertFalse(DownloadSettings.askBatchSettings(prefs));
        assertEquals("pptx",DownloadSettings.singleFormat(prefs));
        assertEquals("pptx",DownloadSettings.batchFormat(prefs));
        assertTrue(DownloadSettings.batchMerge(prefs));

        assertEquals("高数课件",DownloadSettings.normalizeSubDir("Download/高数课件"));
        assertEquals("2026/物理",DownloadSettings.normalizeSubDir("/Downloads/2026/物理/"));
        assertEquals("雨课堂课件",DownloadSettings.normalizeSubDir("  /Download/  "));
        assertEquals("课程_A/第一章",DownloadSettings.normalizeSubDir("../课程:A/./第一章"));

        DownloadSettings.saveSubDir(prefs,"Download/雨课堂课件/高数");
        assertEquals("雨课堂课件/高数",DownloadSettings.subDir(prefs));
        assertEquals("Download/雨课堂课件/高数",DownloadSettings.displayPath(prefs));

        Uri tree=Uri.parse("content://com.android.externalstorage.documents/tree/primary%3ADocuments%2FMySlides");
        DownloadSettings.saveTreeUri(context,prefs,tree,0);
        assertEquals("Documents/MySlides",DownloadSettings.displayPath(prefs));

        assertTrue(DownloadSettings.summary(prefs).startsWith("Documents/MySlides"));
        DownloadSettings.rememberFirstSingleFormat(prefs,"zip");
        assertEquals("zip",DownloadSettings.singleFormat(prefs));
        DownloadSettings.rememberFirstSingleFormat(prefs,"pptx");
        assertEquals("zip",DownloadSettings.singleFormat(prefs));
        DownloadSettings.rememberFirstBatchMode(prefs,"zip",false);
        assertEquals("zip",DownloadSettings.batchFormat(prefs));
        assertFalse(DownloadSettings.batchMerge(prefs));
        DownloadSettings.rememberFirstBatchMode(prefs,"pptx",true);
        assertEquals("zip",DownloadSettings.batchFormat(prefs));
        assertFalse(DownloadSettings.batchMerge(prefs));

        DownloadSettings.reset(prefs);
        assertEquals("Download/雨课堂课件",DownloadSettings.displayPath(prefs));
    }

    @Test public void uniqueNameDeduplicatesCaseInsensitively() {
        Set<String> used=new HashSet<>();
        assertEquals("高数-第一章.pptx",DownloadSettings.uniqueName("高数-第一章","pptx",used));
        assertEquals("高数-第一章 (2).pptx",DownloadSettings.uniqueName("高数-第一章","pptx",used));
        assertEquals("高数-第一章 (3).pptx",DownloadSettings.uniqueName("高数-第一章","pptx",used));
    }

    @Test public void batchExporterMergesIntoSingleZipAndSkipsEmptyLessons() throws Exception {
        Context context=RuntimeEnvironment.getApplication();
        File outDir=new File(context.getCacheDir(),"batch-merged-test-"+System.nanoTime());
        assertTrue(outDir.mkdirs());
        List<File> created=new ArrayList<>();
        try {
            List<BatchSlideExporter.LessonItem> lessons=Arrays.asList(
                new BatchSlideExporter.LessonItem("L1","高等数学","第一章",1000L),
                new BatchSlideExporter.LessonItem("L2","大学物理","无课件课堂",2000L),
                new BatchSlideExporter.LessonItem("L3","高等数学","第一章",3000L)
            );
            BatchSlideExporter.LessonSource source=new BatchSlideExporter.LessonSource() {
                @Override public LessonReport report(String lessonId) throws Exception {
                    if("L2".equals(lessonId)) return new LessonReport(lessonId,null,RainApi.object("presentation",new JSONArray()),null,null);
                    JSONArray decks=new JSONArray().put(RainApi.object("presentationId","P-"+lessonId,"title","第一章","totalCount",1));
                    return new LessonReport(lessonId,null,RainApi.object("presentation",decks),null,null);
                }
                @Override public JSONObject presentation(String lessonId,String presentationId) throws Exception {
                    return RainApi.object("title","第一章","slides",new JSONArray().put(RainApi.object("id","s1")));
                }
                @Override public byte[] slideImage(JSONObject slide) { return PNG_1X1; }
            };
            BatchSlideExporter.TargetOpener opener=(fileName,mime) -> {
                File f=new File(outDir,fileName);
                created.add(f);
                return new DownloadSettings.Target(context,Uri.fromFile(f),f,"Download/雨课堂课件/"+fileName,false);
            };
            BatchSlideExporter.Result result=BatchSlideExporter.export(context,lessons,"zip",true,source,opener,null,() -> false);
            assertEquals(3,result.selectedLessons);
            assertEquals(2,result.exportedDecks);
            assertEquals(1,result.skippedLessons);
            assertEquals(0,result.failedDecks);
            assertTrue(result.merged);
            assertEquals(1,created.size());
            assertTrue(created.get(0).exists());
            assertTrue(created.get(0).length()>0);
            List<String> entries=new ArrayList<>();
            try(ZipFile zf=new ZipFile(created.get(0))) {
                Enumeration<? extends ZipEntry> e=zf.entries();
                while(e.hasMoreElements()) entries.add(e.nextElement().getName());
            }
            assertEquals(2,entries.size());
            assertTrue(entries.contains("高等数学-第一章.zip"));
            assertTrue(entries.contains("高等数学-第一章 (2).zip"));
        } finally {
            SlideExporter.cleanup(outDir);
        }
    }

    @Test public void batchExporterSavesIndividualFilesToDirectory() throws Exception {
        Context context=RuntimeEnvironment.getApplication();
        File outDir=new File(context.getCacheDir(),"batch-indiv-test-"+System.nanoTime());
        assertTrue(outDir.mkdirs());
        List<File> created=new ArrayList<>();
        try {
            List<BatchSlideExporter.LessonItem> lessons=Arrays.asList(
                new BatchSlideExporter.LessonItem("L1","线性代数","矩阵",1000L)
            );
            BatchSlideExporter.LessonSource source=new BatchSlideExporter.LessonSource() {
                @Override public LessonReport report(String lessonId) throws Exception {
                    JSONArray decks=new JSONArray()
                        .put(RainApi.object("presentationId","P1","title","矩阵乘法","totalCount",1))
                        .put(RainApi.object("presentationId","P2","title","矩阵乘法","totalCount",1));
                    return new LessonReport(lessonId,null,RainApi.object("presentation",decks),null,null);
                }
                @Override public JSONObject presentation(String lessonId,String presentationId) throws Exception {
                    return RainApi.object("title","矩阵乘法","slides",new JSONArray().put(RainApi.object("id","s1")));
                }
                @Override public byte[] slideImage(JSONObject slide) { return PNG_1X1; }
            };
            BatchSlideExporter.TargetOpener opener=(fileName,mime) -> {
                File f=new File(outDir,fileName);
                created.add(f);
                return new DownloadSettings.Target(context,Uri.fromFile(f),f,"Download/雨课堂课件/"+fileName,false);
            };
            BatchSlideExporter.Result result=BatchSlideExporter.export(context,lessons,"zip",false,source,opener,null,() -> false);
            assertEquals(2,result.exportedDecks);
            assertFalse(result.merged);
            assertEquals(2,created.size());
            assertEquals("线性代数-矩阵乘法.zip",created.get(0).getName());
            assertEquals("线性代数-矩阵乘法 (2).zip",created.get(1).getName());
            assertTrue(created.get(0).length()>0);
            assertTrue(created.get(1).length()>0);
        } finally {
            SlideExporter.cleanup(outDir);
        }
    }

    @Test public void batchExporterRespectsCancellation() {
        Context context=RuntimeEnvironment.getApplication();
        AtomicBoolean cancelled=new AtomicBoolean(true);
        List<BatchSlideExporter.LessonItem> lessons=Arrays.asList(
            new BatchSlideExporter.LessonItem("L1","数据结构","树",1000L)
        );
        try {
            BatchSlideExporter.export(context,lessons,"zip",true,new BatchSlideExporter.LessonSource() {
                @Override public LessonReport report(String lessonId) { fail("should cancel before report"); return null; }
                @Override public JSONObject presentation(String lessonId,String presentationId) { fail("should cancel"); return null; }
                @Override public byte[] slideImage(JSONObject slide) { fail("should cancel"); return null; }
            },(n,m) -> { fail("should not open target"); return null; },null,cancelled::get);
            fail("expected InterruptedIOException");
        } catch(InterruptedIOException expected) {
            assertTrue(expected.getMessage().contains("取消"));
        } catch(Exception other) {
            fail("unexpected exception: "+other);
        }
    }

    @Test public void settingsDialogUpdatesDefaultDownloadPathAndFeedBatchSelectionOpensOptions() throws Exception {
        MainActivity activity=Robolectric.buildActivity(MainActivity.class).create().start().resume().get();
        try {
            // 1. Settings tab -> 下载路径 -> 路径设置
            set(activity,"tab",2);
            call(activity,"render");
            View root=activity.getWindow().getDecorView();
            assertNotNull(find(root,"保存设置"));
            click(root,"设置保存");

            Dialog sheet=ShadowDialog.getLatestDialog();
            assertNotNull(sheet);
            View panel=sheet.getWindow().getDecorView();
            assertNotNull(panel.findViewWithTag("download-ask-single-settings"));
            assertNotNull(panel.findViewWithTag("download-ask-batch-settings"));
            assertNull(panel.findViewWithTag("download-ask-every-time"));
            assertNotNull(panel.findViewWithTag("save-single-zip"));
            assertNotNull(panel.findViewWithTag("save-single-images"));
            assertNotNull(panel.findViewWithTag("save-batch-images"));
            assertNotNull(panel.findViewWithTag("save-batch-indiv"));
            panel.findViewWithTag("save-single-zip").performClick();
            panel.findViewWithTag("save-batch-zip").performClick();
            panel.findViewWithTag("save-batch-indiv").performClick();
            SharedPreferences appPrefs=activity.getSharedPreferences("native_preferences",0);
            assertEquals("zip",DownloadSettings.singleFormat(appPrefs));
            assertEquals("zip",DownloadSettings.batchFormat(appPrefs));
            assertFalse(DownloadSettings.batchMerge(appPrefs));

            EditText input=(EditText)panel.findViewWithTag("download-subdir-input");
            assertNotNull(input);
            assertEquals("雨课堂课件",input.getText().toString());
            input.setText("雨课堂课件/高数");
            click(panel,"保存默认子目录");
            assertEquals("Download/雨课堂课件/高数",DownloadSettings.displayPath(appPrefs));

            click(panel,"恢复默认设置");
            assertEquals("Download/雨课堂课件",DownloadSettings.displayPath(appPrefs));
            assertEquals("pptx",DownloadSettings.singleFormat(appPrefs));
            assertTrue(DownloadSettings.batchMerge(appPrefs));
            assertFalse(DownloadSettings.askBatchSettings(appPrefs));
            sheet.dismiss();
            DownloadSettings.setAskBatchSettings(appPrefs,true);

            // 2. Dynamic feed -> 批量导出 multi-select -> open batch export options
            set(activity,"user",RainApi.object("user_id","u1","name","测试同学"));
            JSONArray rows=new JSONArray()
                .put(RainApi.object("coursewareType",14,"coursewareId","1001","courseName","高等数学","coursewareTitle","第一讲","createTime",2000L))
                .put(RainApi.object("coursewareType",5,"id","hw1","courseName","高等数学","coursewareTitle","课后作业","createTime",1500L));
            set(activity,"activityFeed",ActivityFeed.from(rows));
            set(activity,"tab",1);
            set(activity,"dynamicView",0);
            call(activity,"render");

            click(root,"批量导出");
            assertNotNull(find(root,"退出多选"));
            assertNotNull(find(root,"已选 0 节课堂"));
            View moreBtn=root.findViewWithTag("feed-batch-more");
            View allBtn=root.findViewWithTag("feed-batch-all");
            assertNotNull(moreBtn);
            assertNotNull(allBtn);
            ViewGroup batchRow=(ViewGroup)allBtn.getParent();
            assertTrue(batchRow.indexOfChild(moreBtn)<batchRow.indexOfChild(allBtn));
            click(root,"全选本页");
            assertNotNull(find(root,"已选 1 节课堂"));
            click(root,"开始批量导出");

            Dialog batchSheet=ShadowDialog.getLatestDialog();
            assertNotNull(batchSheet);
            View batchPanel=batchSheet.getWindow().getDecorView();
            assertNotNull(find(batchPanel,"PPTX 演示文稿"));
            assertNotNull(find(batchPanel,"ZIP 页面图片"));
            assertNotNull(find(batchPanel,"纯图片保存"));
            assertNotNull(find(batchPanel,"合并为一个 ZIP"));
            assertNotNull(find(batchPanel,"逐个保存到目录"));
            assertNotNull(find(batchPanel,"默认保存路径：Download/雨课堂课件"));
            batchSheet.dismiss();
        } finally {
            activity.finish();
        }
    }


    @Test public void pureImagesDisplaySubDirPathAndSingleDirectoryExport() throws Exception {
        Context context=RuntimeEnvironment.getApplication();
        SharedPreferences prefs=context.getSharedPreferences("download_settings_images_test",Context.MODE_PRIVATE);
        prefs.edit().clear().apply();

        assertEquals("images",DownloadSettings.normalizeFormat("IMAGES"));
        assertEquals("纯图片",DownloadSettings.formatLabel(DownloadSettings.FORMAT_IMAGES));
        assertEquals("Download/雨课堂课件/高等数学",DownloadSettings.displaySubDirPath(prefs,null,"高等数学"));

        DownloadSettings.saveSubDir(prefs,"我的课件");
        assertEquals("Download/我的课件/高等数学",DownloadSettings.displaySubDirPath(prefs,null,"高等数学"));

        Uri tree=Uri.parse("content://com.android.externalstorage.documents/tree/primary%3ADocuments%2FMySlides");
        assertEquals("Documents/MySlides/高等数学",DownloadSettings.displaySubDirPath(prefs,tree,"高等数学"));
        DownloadSettings.saveTreeUri(context,prefs,tree,0);
        assertEquals("Documents/MySlides/高等数学",DownloadSettings.displaySubDirPath(prefs,null,"高等数学"));

        DownloadSettings.saveSingleFormat(prefs,DownloadSettings.FORMAT_IMAGES);
        assertEquals("images",DownloadSettings.singleFormat(prefs));
        assertTrue(DownloadSettings.summary(prefs).contains("单份 纯图片"));

        File outDir=new File(context.getCacheDir(),"single-images-test-"+System.nanoTime());
        assertTrue(outDir.mkdirs());
        List<File> saved=new ArrayList<>();
        try {
            JSONObject deck=RainApi.object("title","第一章","slides",new JSONArray()
                .put(RainApi.object("id","s1"))
                .put(RainApi.object("id","s2")));
            int pages=SlideExporter.saveImagesToDirectory(
                context,
                slide -> PNG_1X1,
                deck,
                (fileName,mime) -> {
                    File f=new File(outDir,fileName);
                    saved.add(f);
                    return new DownloadSettings.Target(context,Uri.fromFile(f),f,"Download/雨课堂课件/高等数学/"+fileName,false);
                },
                null,
                () -> false
            );
            assertEquals(2,pages);
            assertEquals(2,saved.size());
            assertEquals("001.png",saved.get(0).getName());
            assertEquals("002.png",saved.get(1).getName());
            assertTrue(saved.get(0).length()>0);
            assertTrue(saved.get(1).length()>0);
        } finally {
            SlideExporter.cleanup(outDir);
        }
    }

    @Test public void batchExporterSupportsPureImagesPerSubDirAndMergedZip() throws Exception {
        Context context=RuntimeEnvironment.getApplication();
        File outDir=new File(context.getCacheDir(),"batch-images-test-"+System.nanoTime());
        assertTrue(outDir.mkdirs());
        List<String> createdRelPaths=new ArrayList<>();
        try {
            List<BatchSlideExporter.LessonItem> lessons=Arrays.asList(
                new BatchSlideExporter.LessonItem("L1","高等数学","第一讲",1000L)
            );
            BatchSlideExporter.LessonSource source=new BatchSlideExporter.LessonSource() {
                @Override public LessonReport report(String lessonId) throws Exception {
                    JSONArray decks=new JSONArray().put(RainApi.object("presentationId","P1","title","极限","totalCount",2));
                    return new LessonReport(lessonId,null,RainApi.object("presentation",decks),null,null);
                }
                @Override public JSONObject presentation(String lessonId,String presentationId) throws Exception {
                    return RainApi.object("title","极限","slides",new JSONArray()
                        .put(RainApi.object("id","s1"))
                        .put(RainApi.object("id","s2")));
                }
                @Override public byte[] slideImage(JSONObject slide) { return PNG_1X1; }
            };
            BatchSlideExporter.TargetOpener opener=new BatchSlideExporter.TargetOpener() {
                @Override public DownloadSettings.Target open(String fileName,String mime) {
                    File f=new File(outDir,fileName);
                    createdRelPaths.add(fileName);
                    return new DownloadSettings.Target(context,Uri.fromFile(f),f,"Download/雨课堂课件/"+fileName,false);
                }
                @Override public DownloadSettings.Target openInSubDir(String subDir,String fileName,String mime) {
                    File dir=new File(outDir,subDir);
                    dir.mkdirs();
                    File f=new File(dir,fileName);
                    createdRelPaths.add(subDir+"/"+fileName);
                    return new DownloadSettings.Target(context,Uri.fromFile(f),f,"Download/雨课堂课件/"+subDir+"/"+fileName,false);
                }
            };

            // 1. Individual subdirectories mode
            BatchSlideExporter.Result indiv=BatchSlideExporter.export(context,lessons,DownloadSettings.FORMAT_IMAGES,false,source,opener,null,() -> false);
            assertEquals(1,indiv.exportedDecks);
            assertFalse(indiv.merged);
            assertEquals(Arrays.asList("高等数学-极限/001.png","高等数学-极限/002.png"),createdRelPaths);

            // 2. Merged ZIP mode
            createdRelPaths.clear();
            BatchSlideExporter.Result merged=BatchSlideExporter.export(context,lessons,DownloadSettings.FORMAT_IMAGES,true,source,opener,null,() -> false);
            assertEquals(1,merged.exportedDecks);
            assertTrue(merged.merged);
            assertEquals(1,createdRelPaths.size());
            File zipFile=new File(outDir,createdRelPaths.get(0));
            assertTrue(zipFile.exists());
            List<String> entries=new ArrayList<>();
            try(ZipFile zf=new ZipFile(zipFile)) {
                Enumeration<? extends ZipEntry> e=zf.entries();
                while(e.hasMoreElements()) entries.add(e.nextElement().getName());
            }
            assertEquals(Arrays.asList("高等数学-极限/001.png","高等数学-极限/002.png"),entries);
        } finally {
            SlideExporter.cleanup(outDir);
        }
    }

    @Test public void batchExportOptionsPureImageAutoSelectsIndividualModeAndUpdatesSubtitles() throws Exception {
        android.content.SharedPreferences np=RuntimeEnvironment.getApplication().getSharedPreferences("native_preferences",0);
        np.edit().clear().commit();
        DownloadSettings.setAskBatchSettings(np,true);
        ActivityController<MainActivity> controller=Robolectric.buildActivity(MainActivity.class).setup();
        try {
            MainActivity activity=controller.get();
            set(activity,"user",RainApi.object("user_id","u1","name","测试同学"));
            Field ecField=MainActivity.class.getDeclaredField("exportController");
            ecField.setAccessible(true);
            ExportController ec=(ExportController)ecField.get(activity);
            ec.openBatchExportOptions(Arrays.asList(new BatchSlideExporter.LessonItem("L1","高等数学","第一讲",1000L)));
            ShadowLooper.idleMainLooper();
            Dialog dialog=ShadowDialog.getLatestDialog();
            assertNotNull(dialog);
            View panel=dialog.getWindow().getDecorView();

            View mergeRow=(View)find(panel,"合并为一个 ZIP").getParent().getParent();
            View indivRow=(View)find(panel,"逐个保存到目录").getParent().getParent();
            assertTrue(mergeRow.isSelected());
            assertFalse(indivRow.isSelected());
            assertNotNull(find(panel,"所有导出的课件打包合并为单个 ZIP 压缩包"));
            assertNotNull(find(panel,"每份课件单独保存为独立文件到目标目录"));

            ((View)find(panel,"纯图片保存").getParent().getParent()).performClick();
            ShadowLooper.idleMainLooper();
            assertFalse(mergeRow.isSelected());
            assertTrue(indivRow.isSelected());
            assertNotNull(find(panel,"按 <课堂名>/001.png 单层分目录打包进单个 ZIP"));
            assertNotNull(find(panel,"直接按 <目录>/<课堂名>/001.png 保存逐页原图"));

            ((View)find(panel,"PPTX 演示文稿").getParent().getParent()).performClick();
            ShadowLooper.idleMainLooper();
            assertNotNull(find(panel,"所有导出的课件打包合并为单个 ZIP 压缩包"));
            assertNotNull(find(panel,"每份课件单独保存为独立文件到目标目录"));
            dialog.dismiss();
        } finally {
            controller.destroy();
        }
    }

    @Test public void readerShowPagePrefetchesAdjacentSlideIntoBitmapCache() throws Exception {
        ActivityController<MainActivity> controller=Robolectric.buildActivity(MainActivity.class).setup();
        try {
            MainActivity activity=controller.get();
            Field apiField=MainActivity.class.getDeclaredField("api");
            apiField.setAccessible(true);
            RainApi oldApi=(RainApi)apiField.get(activity);
            if(oldApi!=null) oldApi.close();
            RainApi stub=new RainApi(okhttp3.HttpUrl.get("https://www.yuketang.cn/"),new RainApiTest.Store()) {
                @Override public byte[] slideImage(JSONObject slide) { return PNG_1X1; }
            };
            apiField.set(activity,stub);
            set(activity,"user",RainApi.object("user_id","u1","name","测试同学"));
            set(activity,"historyPresentation",RainApi.object(
                "id","deck-1",
                "version","v1",
                "title","预加载测试",
                "slides",new JSONArray()
                    .put(RainApi.object("id","s0"))
                    .put(RainApi.object("id","s1"))
                    .put(RainApi.object("id","s2"))
            ));
            set(activity,"tab",1);
            set(activity,"dynamicView",3);
            call(activity,"render");

            Field bmpField=MainActivity.class.getDeclaredField("bitmaps");
            bmpField.setAccessible(true);
            @SuppressWarnings("unchecked")
            android.util.LruCache<String,android.graphics.Bitmap> cache=(android.util.LruCache<String,android.graphics.Bitmap>)bmpField.get(activity);
            for(int i=0;i<150;i++) {
                ShadowLooper.idleMainLooper();
                if(cache.get("deck-1:v1:0")!=null&&cache.get("deck-1:v1:1")!=null) break;
                Thread.sleep(20);
            }
            assertNotNull("current slide should be cached",cache.get("deck-1:v1:0"));
            assertNotNull("next adjacent slide should be prefetched",cache.get("deck-1:v1:1"));
            assertNull("non-adjacent slide should not be prefetched",cache.get("deck-1:v1:2"));
        } finally {
            controller.destroy();
        }
    }

    private static void set(Object target,String field,Object value) throws Exception {
        Field f=target.getClass().getDeclaredField(field);
        f.setAccessible(true);
        f.set(target,value);
    }

    private static Object call(Object target,String method) throws Exception {
        Method m=target.getClass().getDeclaredMethod(method);
        m.setAccessible(true);
        return m.invoke(target);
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

    private static void click(View root,String text) {
        View target=find(root,text);
        assertNotNull("Missing view with text: "+text,target);
        assertTrue(target.performClick());
    }
}
