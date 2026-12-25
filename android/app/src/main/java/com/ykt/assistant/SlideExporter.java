package com.ykt.assistant;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.net.Uri;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

final class SlideExporter {
    static final int MAX_FETCH_CONCURRENCY=3;
    private static final long MAX_DECK_BYTES=150L*1024*1024;

    interface ImageSource { byte[] fetch(JSONObject slide) throws Exception; }
    interface Progress { void update(ExportProgress progress); }
    interface TargetOpener { DownloadSettings.Target open(String fileName,String mime) throws Exception; }

    static String mimeForFormat(String format) {
        if("pptx".equals(format)) return "application/vnd.openxmlformats-officedocument.presentationml.presentation";
        if("zip".equals(format)) return "application/zip";
        if("images".equals(format)) return "image/*";
        throw new IllegalArgumentException("不支持的导出格式");
    }

    static String imageMimeForExt(String ext) {
        String clean=ext==null?"":ext.replace(".","").toLowerCase(Locale.ROOT);
        if("png".equals(clean)) return "image/png";
        if("gif".equals(clean)) return "image/gif";
        if("webp".equals(clean)) return "image/webp";
        return "image/jpeg";
    }

    static Bitmap decode(byte[] data,int maxEdge) throws Exception {
        BitmapFactory.Options bounds=new BitmapFactory.Options(); bounds.inJustDecodeBounds=true; BitmapFactory.decodeByteArray(data,0,data.length,bounds);
        if(bounds.outWidth<=0||bounds.outHeight<=0||bounds.outWidth>30000||bounds.outHeight>30000) throw new Exception("图片尺寸无效或过大");
        BitmapFactory.Options options=new BitmapFactory.Options(); options.inSampleSize=1;
        while(Math.max(bounds.outWidth,bounds.outHeight)/options.inSampleSize>maxEdge) options.inSampleSize*=2;
        Bitmap b=BitmapFactory.decodeByteArray(data,0,data.length,options); if(b==null) throw new Exception("图片无法解码"); return b;
    }

    private static final int MAX_SLIDE_FETCH_ATTEMPTS=3;

    private static byte[] fetchWithRetry(ImageSource source,JSONObject slide,java.util.function.BooleanSupplier cancelled) throws Exception {
        Exception last=null;
        for(int attempt=0;attempt<MAX_SLIDE_FETCH_ATTEMPTS;attempt++) {
            active(cancelled);
            try {
                byte[] data=source.fetch(slide);
                active(cancelled);
                return data;
            } catch(java.io.InterruptedIOException e) {
                throw e;
            } catch(Exception e) {
                if(cancelled!=null&&cancelled.getAsBoolean()) throw new java.io.InterruptedIOException("下载已取消");
                if(e instanceof RainApi.Failure) {
                    int code=((RainApi.Failure)e).code;
                    if(code>=400&&code<500) throw e;
                }
                last=e;
                if(attempt+1<MAX_SLIDE_FETCH_ATTEMPTS) {
                    try { Thread.sleep(attempt==0?250L:700L); }
                    catch(InterruptedException ie) { Thread.currentThread().interrupt(); throw new java.io.InterruptedIOException("下载已取消"); }
                }
            }
        }
        throw last!=null?last:new Exception("页面图片下载失败");
    }

    private static File fetchSingleSlide(
        ImageSource source,
        JSONObject slide,
        int index,
        String format,
        File folder,
        AtomicLong totalSize,
        AtomicReference<Double> firstRatio,
        java.util.function.BooleanSupplier cancelled
    ) throws Exception {
        byte[] bytes=fetchWithRetry(source,slide,cancelled);
        if(totalSize.addAndGet(bytes.length)>MAX_DECK_BYTES) throw new Exception("课件超过 150MB，请分次保存页面");
        String ext=bytes.length>3&&bytes[0]==(byte)0x89?"png":bytes.length>3&&bytes[0]=='G'?"gif":bytes.length>12&&bytes[0]=='R'?"webp":"jpg";
        File file=new File(folder,(index+1)+"."+(format.equals("pptx")?"jpg":ext));
        try(FileOutputStream out=new FileOutputStream(file)) {
            if(format.equals("pptx")) {
                Bitmap decoded=decode(bytes,4096);
                if(index==0) firstRatio.set((double)decoded.getWidth()/decoded.getHeight());
                Bitmap rgb=Bitmap.createBitmap(decoded.getWidth(),decoded.getHeight(),Bitmap.Config.ARGB_8888);
                Canvas canvas=new Canvas(rgb); canvas.drawColor(Color.WHITE); canvas.drawBitmap(decoded,0,0,null); decoded.recycle();
                if(!rgb.compress(Bitmap.CompressFormat.JPEG,95,out)) throw new Exception("页面转换失败"); rgb.recycle();
            } else {
                out.write(bytes);
            }
        }
        return file;
    }

    static List<File> fetchAllSlides(
        ImageSource source,
        JSONObject p,
        String format,
        File folder,
        AtomicReference<Double> firstImageRatio,
        Progress progress,
        java.util.function.BooleanSupplier cancelled
    ) throws Exception {
        active(cancelled);
        JSONArray slides=p.getJSONArray("slides");
        if(!format.equals("pptx")&&!format.equals("zip")&&!format.equals("images")) throw new IllegalArgumentException("不支持的导出格式");
        int count=slides.length();
        if(count==0||count>200) throw new Exception("仅支持导出 1–200 页的课件");
        if(!folder.isDirectory()&&!folder.mkdirs()) throw new Exception("无法创建临时目录");
        File[] ordered=new File[count];
        AtomicLong totalSize=new AtomicLong();
        if(progress!=null) progress.update(ExportProgress.fetching(0,count));
        if(count==1) {
            ordered[0]=fetchSingleSlide(source,slides.getJSONObject(0),0,format,folder,totalSize,firstImageRatio,cancelled);
            if(progress!=null) progress.update(ExportProgress.fetching(1,1));
        } else {
            int threads=Math.min(MAX_FETCH_CONCURRENCY,count);
            ExecutorService pool=HttpRuntime.fixedPool(threads,"ykt-slide-fetch");
            AtomicBoolean abort=new AtomicBoolean();
            AtomicInteger completed=new AtomicInteger();
            java.util.function.BooleanSupplier stopped=() -> abort.get()||cancelled.getAsBoolean();
            List<Future<File>> futures=new ArrayList<>(count);
            try {
                for(int i=0;i<count;i++) {
                    final int idx=i;
                    final JSONObject slide=slides.getJSONObject(i);
                    futures.add(pool.submit(() -> {
                        try {
                            File file=fetchSingleSlide(source,slide,idx,format,folder,totalSize,firstImageRatio,stopped);
                            int done=completed.incrementAndGet();
                            if(progress!=null&&!stopped.getAsBoolean()) progress.update(ExportProgress.fetching(done,count));
                            return file;
                        } catch(Exception e) {
                            abort.set(true);
                            throw e;
                        }
                    }));
                }
                Exception firstError=null;
                for(int i=0;i<count;i++) {
                    try {
                        ordered[i]=futures.get(i).get();
                    } catch(ExecutionException e) {
                        abort.set(true);
                        Throwable cause=e.getCause();
                        Exception mapped=cause instanceof Exception?(Exception)cause:new Exception(cause);
                        if(firstError==null) firstError=mapped;
                    } catch(InterruptedException e) {
                        abort.set(true);
                        Thread.currentThread().interrupt();
                        if(firstError==null) firstError=new java.io.InterruptedIOException("下载已取消");
                    }
                }
                if(firstError!=null) {
                    if(cancelled.getAsBoolean()) throw new java.io.InterruptedIOException("下载已取消");
                    throw firstError;
                }
            } finally {
                pool.shutdownNow();
            }
        }
        return Arrays.asList(ordered);
    }

    static File buildFile(ImageSource source,JSONObject p,String format,File folder,Progress progress,java.util.function.BooleanSupplier cancelled) throws Exception {
        if(!format.equals("pptx")&&!format.equals("zip")) throw new IllegalArgumentException("不支持的导出格式");
        AtomicReference<Double> firstImageRatio=new AtomicReference<>(16.0/9);
        List<File> files=fetchAllSlides(source,p,format,folder,firstImageRatio,progress,cancelled);
        int count=files.size();
        active(cancelled); if(progress!=null) progress.update(ExportProgress.building(count));
        File result=new File(folder,"result."+format);
        try(OutputStream out=guard(new FileOutputStream(result),cancelled)) {
            if(format.equals("pptx")) {
                double ratio=p.optDouble("width",0)/p.optDouble("height",0); if(!Double.isFinite(ratio)||ratio<=0) ratio=firstImageRatio.get();
                PptxWriter.write(out,p.optString("title","雨课堂课件"),ratio,files);
            } else {
                try(ZipOutputStream zip=new ZipOutputStream(out)) {
                    for(int i=0;i<files.size();i++) {
                        File f=files.get(i); String ext=f.getName().substring(f.getName().lastIndexOf('.'));
                        zip.putNextEntry(new ZipEntry(String.format(Locale.ROOT,"%03d",i+1)+ext));
                        try(FileInputStream input=new FileInputStream(f)) { byte[] buffer=new byte[8192]; int n; while((n=input.read(buffer))!=-1) zip.write(buffer,0,n); } zip.closeEntry();
                    }
                }
            }
        }
        return result;
    }

    static int saveImagesToDirectory(Context context,ImageSource source,JSONObject p,TargetOpener opener,Progress progress,java.util.function.BooleanSupplier cancelled) throws Exception {
        active(cancelled);
        File folder=new File(context.getCacheDir(),"export-img-"+java.util.UUID.randomUUID());
        try {
            AtomicReference<Double> ratio=new AtomicReference<>(16.0/9);
            List<File> files=fetchAllSlides(source,p,"images",folder,ratio,progress,cancelled);
            long totalBytes=0;
            for(File f:files) totalBytes+=f.length();
            long written=0;
            if(progress!=null) progress.update(ExportProgress.saving(files.size(),0,Math.max(1,totalBytes)));
            for(int i=0;i<files.size();i++) {
                active(cancelled);
                File f=files.get(i);
                String ext=f.getName().substring(f.getName().lastIndexOf('.'));
                String fileName=String.format(Locale.ROOT,"%03d",i+1)+ext;
                DownloadSettings.Target target=opener.open(fileName,imageMimeForExt(ext));
                try(FileInputStream input=new FileInputStream(f); OutputStream out=guard(target.openOutputStream(),cancelled)) {
                    byte[] buffer=new byte[32768]; int n;
                    while((n=input.read(buffer))!=-1) {
                        active(cancelled);
                        out.write(buffer,0,n);
                        written+=n;
                        if(progress!=null) progress.update(ExportProgress.saving(files.size(),written,Math.max(1,totalBytes)));
                    }
                    out.flush();
                    target.commit();
                } catch(Exception e) {
                    target.abort();
                    throw e;
                }
            }
            return files.size();
        } finally {
            cleanup(folder);
        }
    }

    static void copyToStream(File result,OutputStream rawOut,int totalPages,Progress progress,java.util.function.BooleanSupplier cancelled) throws Exception {
        active(cancelled); long length=result.length(),written=0;
        if(progress!=null) progress.update(ExportProgress.saving(totalPages,0,length));
        try(FileInputStream input=new FileInputStream(result); OutputStream out=guard(rawOut,cancelled)) {
            byte[] buffer=new byte[32768]; int n;
            while((n=input.read(buffer))!=-1) { active(cancelled); out.write(buffer,0,n); written+=n; if(progress!=null) progress.update(ExportProgress.saving(totalPages,written,length)); }
        }
    }

    static void save(Context context,ImageSource source,JSONObject p,String format,Uri dest,Progress progress,java.util.function.BooleanSupplier cancelled) throws Exception {
        active(cancelled);
        JSONArray slides=p.getJSONArray("slides");
        if(!format.equals("pptx")&&!format.equals("zip")) throw new IllegalArgumentException("不支持的导出格式");
        File folder=new File(context.getCacheDir(),"export-"+java.util.UUID.randomUUID());
        try {
            File result=buildFile(source,p,format,folder,progress,cancelled);
            copyToStream(result,context.getContentResolver().openOutputStream(dest,"wt"),slides.length(),progress,cancelled);
        } finally { cleanup(folder); }
    }

    static void saveToTarget(Context context,ImageSource source,JSONObject p,String format,DownloadSettings.Target target,Progress progress,java.util.function.BooleanSupplier cancelled) throws Exception {
        active(cancelled);
        JSONArray slides=p.getJSONArray("slides");
        if(!format.equals("pptx")&&!format.equals("zip")) throw new IllegalArgumentException("不支持的导出格式");
        File folder=new File(context.getCacheDir(),"export-"+java.util.UUID.randomUUID());
        try {
            File result=buildFile(source,p,format,folder,progress,cancelled);
            copyToStream(result,target.openOutputStream(),slides.length(),progress,cancelled);
            target.commit();
        } catch(Exception e) {
            target.abort();
            throw e;
        } finally { cleanup(folder); }
    }

    static void cleanup(File folder) {
        if(folder==null||!folder.exists()) return;
        File[] cached=folder.listFiles();
        if(cached!=null) for(File f:cached) {
            if(f.isDirectory()) cleanup(f);
            else if(!f.delete()) f.deleteOnExit();
        }
        if(!folder.delete()) folder.deleteOnExit();
    }

    private static void active(java.util.function.BooleanSupplier cancelled) throws java.io.InterruptedIOException {
        if(cancelled.getAsBoolean()) throw new java.io.InterruptedIOException("下载已取消");
    }

    static OutputStream guard(OutputStream output,java.util.function.BooleanSupplier cancelled) throws Exception {
        if(output==null) throw new Exception("无法写入文件");
        return new java.io.FilterOutputStream(output) {
            @Override public void write(int b) throws java.io.IOException { active(cancelled); out.write(b); }
            @Override public void write(byte[] b,int off,int len) throws java.io.IOException { active(cancelled); out.write(b,off,len); }
        };
    }
}
