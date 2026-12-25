package com.ykt.assistant;

import android.content.Context;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InterruptedIOException;
import java.io.OutputStream;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/** Batch exports presentations from multiple selected classroom entries as a merged ZIP or individual files. */
final class BatchSlideExporter {
    static final class LessonItem {
        final String lessonId;
        final String course;
        final String title;
        final long created;

        LessonItem(String lessonId,String course,String title,long created) {
            this.lessonId=lessonId==null?"":lessonId.trim();
            this.course=course==null?"":course.trim();
            this.title=title==null?"":title.trim();
            this.created=created;
        }

        static LessonItem from(ActivityFeed.Entry entry) {
            return new LessonItem(entry.lessonId(),entry.course(),entry.title(),entry.created());
        }

        String label() {
            if(!course.isEmpty()&&!title.isEmpty()&&!course.equals(title)) return course+" · "+title;
            return !course.isEmpty()?course:!title.isEmpty()?title:"课堂 "+lessonId;
        }
    }

    interface LessonSource {
        LessonReport report(String lessonId) throws Exception;
        JSONObject presentation(String lessonId,String presentationId) throws Exception;
        byte[] slideImage(JSONObject slide) throws Exception;
    }

    interface TargetOpener {
        DownloadSettings.Target open(String fileName,String mime) throws Exception;
        default DownloadSettings.Target openInSubDir(String subDir,String fileName,String mime) throws Exception {
            return open(subDir+"/"+fileName,mime);
        }
    }

    interface ProgressListener {
        void onProgress(Progress progress);
    }

    static final class Progress {
        final int lessonIndex;
        final int lessonTotal;
        final int deckIndex;
        final int deckTotal;
        final int exportedDecks;
        final int skippedLessons;
        final int failedDecks;
        final String currentLesson;
        final String currentDeck;
        final String detail;
        final int percent;

        Progress(int lessonIndex,int lessonTotal,int deckIndex,int deckTotal,int exportedDecks,int skippedLessons,int failedDecks,String currentLesson,String currentDeck,String detail,int percent) {
            this.lessonIndex=lessonIndex;
            this.lessonTotal=lessonTotal;
            this.deckIndex=deckIndex;
            this.deckTotal=deckTotal;
            this.exportedDecks=exportedDecks;
            this.skippedLessons=skippedLessons;
            this.failedDecks=failedDecks;
            this.currentLesson=currentLesson;
            this.currentDeck=currentDeck;
            this.detail=detail;
            this.percent=Math.max(0,Math.min(100,percent));
        }
    }

    static final class Result {
        final int selectedLessons;
        final int exportedDecks;
        final int skippedLessons;
        final int failedLessons;
        final int failedDecks;
        final boolean merged;
        final String format;
        final List<String> savedPaths;
        final List<String> warnings;

        Result(int selectedLessons,int exportedDecks,int skippedLessons,int failedLessons,int failedDecks,boolean merged,String format,List<String> savedPaths,List<String> warnings) {
            this.selectedLessons=selectedLessons;
            this.exportedDecks=exportedDecks;
            this.skippedLessons=skippedLessons;
            this.failedLessons=failedLessons;
            this.failedDecks=failedDecks;
            this.merged=merged;
            this.format=format;
            this.savedPaths=Collections.unmodifiableList(savedPaths);
            this.warnings=Collections.unmodifiableList(warnings);
        }

        String summaryLine() {
            StringBuilder sb=new StringBuilder();
            sb.append("成功导出 ").append(exportedDecks).append(" 份 ").append(DownloadSettings.formatLabel(format)).append(" 课件");
            if(skippedLessons>0) sb.append(" · ").append(skippedLessons).append(" 节无课件");
            if(failedLessons>0) sb.append(" · ").append(failedLessons).append(" 节读取失败");
            if(failedDecks>0) sb.append(" · ").append(failedDecks).append(" 份导出失败");
            return sb.toString();
        }
    }

    static String mergedArchiveName(String format,long nowMs) {
        String stamp=new SimpleDateFormat("yyyyMMdd-HHmm",Locale.ROOT).format(new Date(nowMs));
        return "雨课堂课件批量导出-"+DownloadSettings.formatLabel(format)+"-"+stamp+".zip";
    }

    static String deckBaseName(LessonItem lesson,String deckTitle) {
        String course=lesson.course.trim();
        String title=deckTitle==null?"":deckTitle.trim();
        if(title.isEmpty()) title=lesson.title.trim();
        if(title.isEmpty()) title="课件";
        if(course.isEmpty()||title.contains(course)) return title;
        return course+"-"+title;
    }

    static Result export(
        Context context,
        List<LessonItem> lessons,
        String format,
        boolean mergeToSingleZip,
        LessonSource source,
        TargetOpener targetOpener,
        ProgressListener listener,
        BooleanSupplier cancelled
    ) throws Exception {
        active(cancelled);
        if(lessons==null||lessons.isEmpty()) throw new IllegalArgumentException("请先选择至少一节课堂");
        String mime=SlideExporter.mimeForFormat(format);
        File root=new File(context.getCacheDir(),"batch-export-"+UUID.randomUUID());
        if(!root.mkdirs()) throw new Exception("无法创建批量导出临时目录");
        int totalLessons=lessons.size();
        int exportedDecks=0,skippedLessons=0,failedLessons=0,failedDecks=0;
        List<String> savedPaths=new ArrayList<>();
        List<String> warnings=new ArrayList<>();
        Set<String> usedNames=new HashSet<>();
        File mergedTemp=mergeToSingleZip?new File(root,"merged.zip"):null;
        ZipOutputStream mergedZip=null;
        try {
            if(mergeToSingleZip) mergedZip=new ZipOutputStream(SlideExporter.guard(new FileOutputStream(mergedTemp),cancelled));
            for(int li=0;li<totalLessons;li++) {
                active(cancelled);
                LessonItem lesson=lessons.get(li);
                int basePct=lessonPercent(li,totalLessons,0,1,mergeToSingleZip);
                publish(listener,new Progress(li+1,totalLessons,0,0,exportedDecks,skippedLessons,failedDecks,lesson.label(),"","正在读取课堂课件列表…",basePct));
                LessonReport report;
                try {
                    report=source.report(lesson.lessonId);
                } catch(InterruptedIOException e) {
                    throw e;
                } catch(Exception e) {
                    active(cancelled);
                    failedLessons++;
                    warnings.add(lesson.label()+"：课堂详情读取失败（"+messageOf(e)+"）");
                    continue;
                }
                List<ClassroomModels.PresentationSummary> presentations=report==null?Collections.emptyList():report.presentationList();
                if(presentations.isEmpty()) {
                    skippedLessons++;
                    continue;
                }
                int deckCount=presentations.size();
                for(int di=0;di<deckCount;di++) {
                    active(cancelled);
                    ClassroomModels.PresentationSummary item=presentations.get(di);
                    String presentationId=item.presentationId;
                    String deckTitle=item.title;
                    if(presentationId.isEmpty()) {
                        failedDecks++;
                        warnings.add(lesson.label()+" / "+deckTitle+"：缺少课件标识");
                        continue;
                    }
                    int deckBasePct=lessonPercent(li,totalLessons,di,deckCount,mergeToSingleZip);
                    publish(listener,new Progress(li+1,totalLessons,di+1,deckCount,exportedDecks,skippedLessons,failedDecks,lesson.label(),deckTitle,"正在获取课件页面信息…",deckBasePct));
                    File deckDir=new File(root,"deck-"+li+"-"+di);
                    try {
                        JSONObject full=source.presentation(lesson.lessonId,presentationId);
                        JSONArray slides=full==null?null:full.optJSONArray("slides");
                        if(slides==null||slides.length()==0) {
                            failedDecks++;
                            warnings.add(lesson.label()+" / "+deckTitle+"：课件暂无可导出页面");
                            continue;
                        }
                        final int lessonIdx=li,deckIdx=di,finalExported=exportedDecks,finalSkipped=skippedLessons,finalFailed=failedDecks;
                        String rawTitle=full.optString("title","").trim(); final String finalTitle=rawTitle.isEmpty()?deckTitle:rawTitle;
                        SlideExporter.Progress deckProgress=p -> {
                            int subPct=p.stage==ExportProgress.Stage.FETCH
                                ?(int)(p.percent()*0.75)
                                :p.stage==ExportProgress.Stage.BUILD?82:92;
                            int pct=lessonPercent(lessonIdx,totalLessons,deckIdx,deckCount,mergeToSingleZip)
                                +(int)(subPct/(double)(totalLessons*deckCount)*(mergeToSingleZip?0.9:1.0));
                            String detail=p.stage==ExportProgress.Stage.FETCH
                                ?"正在下载第 "+p.pages+"/"+p.totalPages+" 页"
                                :p.stage==ExportProgress.Stage.BUILD?"正在生成 "+format.toUpperCase(Locale.ROOT)+" 文件"
                                :"正在写入文件";
                            publish(listener,new Progress(lessonIdx+1,totalLessons,deckIdx+1,deckCount,finalExported,finalSkipped,finalFailed,lesson.label(),finalTitle,detail,pct));
                        };
                        if(DownloadSettings.FORMAT_IMAGES.equals(format)) {
                            String folderName=DownloadSettings.uniqueName(deckBaseName(lesson,finalTitle),"",usedNames);
                            java.util.concurrent.atomic.AtomicReference<Double> ratioRef=new java.util.concurrent.atomic.AtomicReference<>(16.0/9);
                            List<File> pageFiles=SlideExporter.fetchAllSlides(source::slideImage,full,format,deckDir,ratioRef,deckProgress,cancelled);
                            if(mergeToSingleZip) {
                                for(int pi=0;pi<pageFiles.size();pi++) {
                                    active(cancelled);
                                    File pf=pageFiles.get(pi);
                                    String ext=pf.getName().substring(pf.getName().lastIndexOf('.'));
                                    mergedZip.putNextEntry(new ZipEntry(folderName+"/"+String.format(Locale.ROOT,"%03d",pi+1)+ext));
                                    try(FileInputStream in=new FileInputStream(pf)) {
                                        byte[] buf=new byte[32768]; int n;
                                        while((n=in.read(buf))!=-1) { active(cancelled); mergedZip.write(buf,0,n); }
                                    }
                                    mergedZip.closeEntry();
                                }
                                exportedDecks++;
                            } else {
                                for(int pi=0;pi<pageFiles.size();pi++) {
                                    active(cancelled);
                                    File pf=pageFiles.get(pi);
                                    String ext=pf.getName().substring(pf.getName().lastIndexOf('.'));
                                    String pageName=String.format(Locale.ROOT,"%03d",pi+1)+ext;
                                    DownloadSettings.Target target=targetOpener.openInSubDir(folderName,pageName,SlideExporter.imageMimeForExt(ext));
                                    try {
                                        SlideExporter.copyToStream(pf,target.openOutputStream(),pageFiles.size(),null,cancelled);
                                        target.commit();
                                    } catch(Exception e) {
                                        target.abort();
                                        throw e;
                                    }
                                }
                                savedPaths.add(folderName);
                                exportedDecks++;
                            }
                        } else {
                            File built=SlideExporter.buildFile(source::slideImage,full,format,deckDir,deckProgress,cancelled);
                            String fileName=DownloadSettings.uniqueName(deckBaseName(lesson,finalTitle),format,usedNames);
                            if(mergeToSingleZip) {
                                mergedZip.putNextEntry(new ZipEntry(fileName));
                                try(FileInputStream in=new FileInputStream(built)) {
                                    byte[] buf=new byte[32768]; int n;
                                    while((n=in.read(buf))!=-1) { active(cancelled); mergedZip.write(buf,0,n); }
                                }
                                mergedZip.closeEntry();
                                exportedDecks++;
                            } else {
                                DownloadSettings.Target target=targetOpener.open(fileName,mime);
                                try {
                                    SlideExporter.copyToStream(built,target.openOutputStream(),slides.length(),deckProgress,cancelled);
                                    target.commit();
                                    savedPaths.add(target.displayPath);
                                    exportedDecks++;
                                } catch(Exception e) {
                                    target.abort();
                                    throw e;
                                }
                            }
                        }
                    } catch(InterruptedIOException e) {
                        throw e;
                    } catch(Exception e) {
                        active(cancelled);
                        failedDecks++;
                        warnings.add(lesson.label()+" / "+deckTitle+"："+messageOf(e));
                    } finally {
                        SlideExporter.cleanup(deckDir);
                    }
                }
            }
            if(mergeToSingleZip) {
                mergedZip.close();
                mergedZip=null;
                active(cancelled);
                if(exportedDecks==0) throw new Exception(emptyExportMessage(skippedLessons,failedLessons,failedDecks));
                String archiveName=mergedArchiveName(format,System.currentTimeMillis());
                publish(listener,new Progress(totalLessons,totalLessons,0,0,exportedDecks,skippedLessons,failedDecks,"正在打包保存",archiveName,"正在写入合并 ZIP 压缩包…",95));
                DownloadSettings.Target target=targetOpener.open(archiveName,"application/zip");
                try {
                    SlideExporter.copyToStream(mergedTemp,target.openOutputStream(),exportedDecks,null,cancelled);
                    target.commit();
                    savedPaths.add(target.displayPath);
                } catch(Exception e) {
                    target.abort();
                    throw e;
                }
            } else if(exportedDecks==0) {
                throw new Exception(emptyExportMessage(skippedLessons,failedLessons,failedDecks));
            }
            publish(listener,new Progress(totalLessons,totalLessons,0,0,exportedDecks,skippedLessons,failedDecks,"批量导出完成","","共导出 "+exportedDecks+" 份课件",100));
            return new Result(totalLessons,exportedDecks,skippedLessons,failedLessons,failedDecks,mergeToSingleZip,format,savedPaths,warnings);
        } finally {
            if(mergedZip!=null) try { mergedZip.close(); } catch(Exception ignored) {}
            SlideExporter.cleanup(root);
        }
    }

    private static String emptyExportMessage(int skippedLessons,int failedLessons,int failedDecks) {
        if(failedLessons>0||failedDecks>0) return "所选课堂未能成功导出任何课件，请检查网络后重试";
        if(skippedLessons>0) return "所选课堂中暂无可导出的课件";
        return "未找到可导出的课件";
    }

    private static int lessonPercent(int lessonIdx,int totalLessons,int deckIdx,int deckCount,boolean reserveTail) {
        double scale=reserveTail?90.0:100.0;
        double lessonSpan=scale/Math.max(1,totalLessons);
        double deckFraction=deckCount>0?(deckIdx/(double)deckCount):0.0;
        return (int)Math.round((lessonIdx+deckFraction)*lessonSpan);
    }

    private static void publish(ProgressListener listener,Progress progress) {
        if(listener!=null) listener.onProgress(progress);
    }

    private static void active(BooleanSupplier cancelled) throws InterruptedIOException {
        if(cancelled!=null&&cancelled.getAsBoolean()) throw new InterruptedIOException("批量导出已取消");
    }

    private static String messageOf(Exception e) {
        String msg=e.getMessage();
        return msg==null||msg.trim().isEmpty()?e.getClass().getSimpleName():msg.trim();
    }
}
