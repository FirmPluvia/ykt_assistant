package com.ykt.assistant;

import android.annotation.TargetApi;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.DocumentsContract;
import android.provider.MediaStore;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.util.Locale;
import java.util.Set;

/** Shared save/download preferences (path, default format/mode, prompt toggles) and file writers. */
final class DownloadSettings {
    static final String KEY_SUBDIR="download_subdir";
    static final String KEY_TREE_URI="download_tree_uri";
    static final String KEY_TREE_LABEL="download_tree_label";
    static final String KEY_ASK_SINGLE_SETTINGS="download_ask_single_settings";
    static final String KEY_ASK_BATCH_SETTINGS="download_ask_batch_settings";
    static final String KEY_SINGLE_FORMAT="download_single_format";
    static final String KEY_SINGLE_FORMAT_SET="download_single_format_set";
    static final String KEY_BATCH_FORMAT="download_batch_format";
    static final String KEY_BATCH_MERGE="download_batch_merge";
    static final String KEY_BATCH_DEFAULTS_SET="download_batch_defaults_set";

    static final String DEFAULT_SUBDIR="雨课堂课件";
    static final String FORMAT_PPTX="pptx";
    static final String FORMAT_ZIP="zip";
    static final String FORMAT_IMAGES="images";
    static final int MAX_SUBDIR_LENGTH=120;

    static final class Target {
        final Context context;
        final Uri uri;
        final File file;
        final String displayPath;
        final boolean mediaStorePending;

        Target(Context context,Uri uri,File file,String displayPath,boolean mediaStorePending) {
            this.context=context;
            this.uri=uri;
            this.file=file;
            this.displayPath=displayPath;
            this.mediaStorePending=mediaStorePending;
        }

        OutputStream openOutputStream() throws Exception {
            if(file!=null) return new FileOutputStream(file);
            OutputStream out=context.getContentResolver().openOutputStream(uri,"wt");
            if(out==null) out=context.getContentResolver().openOutputStream(uri,"w");
            if(out==null) throw new IOException("无法写入目标文件");
            return out;
        }

        void commit() {
            if(mediaStorePending&&Build.VERSION.SDK_INT>=Build.VERSION_CODES.Q&&uri!=null) {
                try {
                    ContentValues done=new ContentValues();
                    done.put(MediaStore.MediaColumns.IS_PENDING,0);
                    context.getContentResolver().update(uri,done,null,null);
                } catch(Exception ignored) {}
            }
        }

        void abort() {
            try {
                if(file!=null) { file.delete(); return; }
                if(uri==null) return;
                if("file".equals(uri.getScheme())) { new File(uri.getPath()).delete(); return; }
                if(!DocumentsContract.deleteDocument(context.getContentResolver(),uri)) {
                    context.getContentResolver().delete(uri,null,null);
                }
            } catch(Exception ignored) {}
        }
    }

    static String subDir(SharedPreferences prefs) {
        if(prefs==null) return DEFAULT_SUBDIR;
        return normalizeSubDir(prefs.getString(KEY_SUBDIR,DEFAULT_SUBDIR));
    }

    static String treeUriString(SharedPreferences prefs) {
        if(prefs==null) return "";
        String value=prefs.getString(KEY_TREE_URI,"");
        return value==null?"":value.trim();
    }

    static Uri treeUri(SharedPreferences prefs) {
        String raw=treeUriString(prefs);
        return raw.isEmpty()?null:Uri.parse(raw);
    }

    static String treeLabel(SharedPreferences prefs) {
        if(prefs==null) return "";
        String label=prefs.getString(KEY_TREE_LABEL,"");
        return label==null?"":label.trim();
    }

    static boolean askSingleSettings(SharedPreferences prefs) {
        return prefs==null||prefs.getBoolean(KEY_ASK_SINGLE_SETTINGS,true);
    }

    static boolean askBatchSettings(SharedPreferences prefs) {
        return prefs!=null&&prefs.getBoolean(KEY_ASK_BATCH_SETTINGS,false);
    }

    static String singleFormat(SharedPreferences prefs) {
        if(prefs==null) return FORMAT_PPTX;
        return normalizeFormat(prefs.getString(KEY_SINGLE_FORMAT,FORMAT_PPTX));
    }

    static boolean hasSingleDefaults(SharedPreferences prefs) {
        return prefs!=null&&prefs.getBoolean(KEY_SINGLE_FORMAT_SET,false);
    }

    static String batchFormat(SharedPreferences prefs) {
        if(prefs==null) return FORMAT_PPTX;
        return normalizeFormat(prefs.getString(KEY_BATCH_FORMAT,FORMAT_PPTX));
    }

    static boolean batchMerge(SharedPreferences prefs) {
        return prefs==null||prefs.getBoolean(KEY_BATCH_MERGE,true);
    }

    static boolean hasBatchDefaults(SharedPreferences prefs) {
        return prefs!=null&&prefs.getBoolean(KEY_BATCH_DEFAULTS_SET,false);
    }

    static String normalizeFormat(String format) {
        String v=format==null?"":format.trim();
        if(FORMAT_ZIP.equalsIgnoreCase(v)) return FORMAT_ZIP;
        if(FORMAT_IMAGES.equalsIgnoreCase(v)) return FORMAT_IMAGES;
        return FORMAT_PPTX;
    }

    static String formatLabel(String format) {
        String norm=normalizeFormat(format);
        if(FORMAT_IMAGES.equals(norm)) return "纯图片";
        return norm.toUpperCase(Locale.ROOT);
    }

    static String displayPath(SharedPreferences prefs) {
        String uri=treeUriString(prefs);
        if(!uri.isEmpty()) {
            String label=treeLabel(prefs);
            return label.isEmpty()?"自定义目录":label;
        }
        return "Download/"+subDir(prefs);
    }

    static String summary(SharedPreferences prefs) {
        String path=displayPath(prefs);
        String single=formatLabel(singleFormat(prefs));
        String batch=formatLabel(batchFormat(prefs))+"/"+(batchMerge(prefs)?"合并ZIP":"逐个保存");
        return path+" · 单份 "+single+" · 批量 "+batch;
    }

    static String sanitizeFolderSegment(String raw,String fallback) {
        return sanitizeFileName(raw,fallback,80);
    }

    static String displaySubDirPath(SharedPreferences prefs,Uri overrideTreeUri,String extraSubDir) {
        String base=overrideTreeUri!=null?formatTreeLabel(overrideTreeUri):displayPath(prefs);
        String child=sanitizeFolderSegment(extraSubDir,"");
        return child.isEmpty()?base:base+"/"+child;
    }

    static void saveSubDir(SharedPreferences prefs,String raw) {
        String normalized=normalizeSubDir(raw);
        prefs.edit()
            .putString(KEY_SUBDIR,normalized)
            .remove(KEY_TREE_URI)
            .remove(KEY_TREE_LABEL)
            .apply();
    }

    static void saveTreeUri(Context context,SharedPreferences prefs,Uri uri,int flags) {
        if(uri==null) return;
        persistTreePermission(context,uri,flags);
        String label=formatTreeLabel(uri);
        prefs.edit()
            .putString(KEY_TREE_URI,uri.toString())
            .putString(KEY_TREE_LABEL,label)
            .apply();
    }

    static void setAskSingleSettings(SharedPreferences prefs,boolean ask) {
        prefs.edit().putBoolean(KEY_ASK_SINGLE_SETTINGS,ask).apply();
    }

    static void setAskBatchSettings(SharedPreferences prefs,boolean ask) {
        prefs.edit().putBoolean(KEY_ASK_BATCH_SETTINGS,ask).apply();
    }

    static void saveSingleFormat(SharedPreferences prefs,String format) {
        prefs.edit()
            .putString(KEY_SINGLE_FORMAT,normalizeFormat(format))
            .putBoolean(KEY_SINGLE_FORMAT_SET,true)
            .apply();
    }

    static void rememberFirstSingleFormat(SharedPreferences prefs,String format) {
        if(prefs==null||hasSingleDefaults(prefs)) return;
        saveSingleFormat(prefs,format);
    }

    static void saveBatchMode(SharedPreferences prefs,String format,boolean merge) {
        prefs.edit()
            .putString(KEY_BATCH_FORMAT,normalizeFormat(format))
            .putBoolean(KEY_BATCH_MERGE,merge)
            .putBoolean(KEY_BATCH_DEFAULTS_SET,true)
            .apply();
    }

    static void rememberFirstBatchMode(SharedPreferences prefs,String format,boolean merge) {
        if(prefs==null||hasBatchDefaults(prefs)) return;
        saveBatchMode(prefs,format,merge);
    }

    static void reset(SharedPreferences prefs) {
        prefs.edit()
            .remove(KEY_SUBDIR)
            .remove(KEY_TREE_URI)
            .remove(KEY_TREE_LABEL)
            .remove(KEY_ASK_SINGLE_SETTINGS)
            .remove(KEY_ASK_BATCH_SETTINGS)
            .remove(KEY_SINGLE_FORMAT)
            .remove(KEY_SINGLE_FORMAT_SET)
            .remove(KEY_BATCH_FORMAT)
            .remove(KEY_BATCH_MERGE)
            .remove(KEY_BATCH_DEFAULTS_SET)
            .apply();
    }

    static void persistTreePermission(Context context,Uri uri,int flags) {
        if(context==null||uri==null) return;
        int takeFlags=flags&(Intent.FLAG_GRANT_READ_URI_PERMISSION|Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
        if(takeFlags==0) takeFlags=Intent.FLAG_GRANT_READ_URI_PERMISSION|Intent.FLAG_GRANT_WRITE_URI_PERMISSION;
        try { context.getContentResolver().takePersistableUriPermission(uri,takeFlags); } catch(Exception ignored) {}
    }

    static String formatTreeLabel(Uri uri) {
        if(uri==null) return "自定义目录";
        try {
            String docId=DocumentsContract.getTreeDocumentId(uri);
            if(docId!=null&&!docId.trim().isEmpty()) {
                int colon=docId.indexOf(':');
                String volume=colon>=0?docId.substring(0,colon):"";
                String rel=colon>=0?docId.substring(colon+1):docId;
                rel=rel.replace('\\','/').replaceAll("^/+|/+$","");
                if(rel.isEmpty()) return "primary".equalsIgnoreCase(volume)?"内部存储根目录":docId;
                return "primary".equalsIgnoreCase(volume)||volume.isEmpty()?rel:volume+"/"+rel;
            }
        } catch(Exception ignored) {}
        String last=uri.getLastPathSegment();
        if(last!=null&&!last.trim().isEmpty()) return last.trim();
        return "自定义目录";
    }

    static String normalizeSubDir(String raw) {
        if(raw==null) return DEFAULT_SUBDIR;
        String value=raw.trim().replace('\\','/');
        while(value.startsWith("/")) value=value.substring(1);
        while(value.endsWith("/")) value=value.substring(0,value.length()-1);
        String lower=value.toLowerCase(Locale.ROOT);
        if(lower.equals("download")||lower.equals("downloads")) return DEFAULT_SUBDIR;
        if(lower.startsWith("download/")) value=value.substring("download/".length());
        else if(lower.startsWith("downloads/")) value=value.substring("downloads/".length());
        String[] parts=value.split("/");
        StringBuilder out=new StringBuilder();
        for(String part:parts) {
            String segment=part.replaceAll("[\\p{Cntrl}:*?\"<>|]","_").trim();
            if(segment.isEmpty()||".".equals(segment)||"..".equals(segment)) continue;
            if(out.length()>0) out.append('/');
            out.append(segment);
        }
        String result=out.toString();
        if(result.isEmpty()) return DEFAULT_SUBDIR;
        if(result.length()>MAX_SUBDIR_LENGTH) result=result.substring(0,MAX_SUBDIR_LENGTH).replaceAll("/+$","");
        return result.isEmpty()?DEFAULT_SUBDIR:result;
    }

    static String sanitizeFileName(String raw,String fallback,int maxLen) {
        String base=raw==null?"":raw.replace('\\','_').replace('/','_').replaceAll("[\\p{Cntrl}:*?\"<>|]","_").trim();
        while(base.startsWith(".")) base=base.substring(1).trim();
        if(base.isEmpty()) base=fallback;
        if(maxLen>0&&base.length()>maxLen) base=base.substring(0,maxLen).trim();
        return base.isEmpty()?fallback:base;
    }

    static String uniqueName(String base,String ext,Set<String> used) {
        String cleanBase=sanitizeFileName(base,"雨课堂课件",90);
        String cleanExt=ext==null?"":ext.replace(".","").trim();
        String suffix=cleanExt.isEmpty()?"":"."+cleanExt;
        String candidate=cleanBase+suffix;
        if(used==null) return candidate;
        int n=2;
        while(!used.add(candidate.toLowerCase(Locale.ROOT))) {
            candidate=cleanBase+" ("+(n++)+")"+suffix;
        }
        return candidate;
    }

    static Target openTarget(Context context,SharedPreferences prefs,Uri overrideTreeUri,String fileName,String mime) throws Exception {
        return openTargetInSubDir(context,prefs,overrideTreeUri,null,fileName,mime);
    }

    static Target openTargetInSubDir(Context context,SharedPreferences prefs,Uri overrideTreeUri,String extraSubDir,String fileName,String mime) throws Exception {
        String safeName=sanitizeFileName(fileName,"雨课堂课件",120);
        String childDir=extraSubDir==null||extraSubDir.trim().isEmpty()?"":sanitizeFolderSegment(extraSubDir,"课堂课件");
        Uri activeTree=overrideTreeUri!=null?overrideTreeUri:treeUri(prefs);
        if(activeTree!=null) return openTreeTarget(context,activeTree,childDir,safeName,mime);
        String sub=childDir.isEmpty()?subDir(prefs):subDir(prefs)+"/"+childDir;
        if(Build.VERSION.SDK_INT>=Build.VERSION_CODES.Q) return openMediaStoreTarget(context,sub,safeName,mime);
        return openLegacyFileTarget(context,sub,safeName);
    }

    private static final java.util.concurrent.ConcurrentHashMap<String,Uri> TREE_SUBDIR_CACHE=new java.util.concurrent.ConcurrentHashMap<>();

    static void clearTreeSubDirCache() {
        TREE_SUBDIR_CACHE.clear();
    }

    private static Target openTreeTarget(Context context,Uri treeUri,String childDir,String fileName,String mime) throws Exception {
        ContentResolver resolver=context.getContentResolver();
        String parentDocId=DocumentsContract.getTreeDocumentId(treeUri);
        Uri rootDoc=DocumentsContract.buildDocumentUriUsingTree(treeUri,parentDocId);
        Uri parentDoc=rootDoc;
        String labelBase=formatTreeLabel(treeUri);
        String cacheKey=null;
        boolean usedCache=false;
        if(childDir!=null&&!childDir.isEmpty()) {
            cacheKey=treeUri.toString()+"\n"+childDir;
            Uri cached=TREE_SUBDIR_CACHE.get(cacheKey);
            if(cached!=null) {
                parentDoc=cached;
                usedCache=true;
            } else {
                Uri subFolder=findOrCreateTreeSubDir(resolver,treeUri,parentDocId,rootDoc,childDir);
                if(subFolder==null) throw new IOException("无法在所选目录中创建子目录："+childDir);
                if(TREE_SUBDIR_CACHE.size()>64) TREE_SUBDIR_CACHE.clear();
                TREE_SUBDIR_CACHE.put(cacheKey,subFolder);
                parentDoc=subFolder;
            }
            labelBase=labelBase+"/"+childDir;
        }
        Uri created=null;
        try {
            created=DocumentsContract.createDocument(resolver,parentDoc,mime,fileName);
        } catch(Exception e) {
            if(!usedCache) throw e;
        }
        if(created==null&&usedCache) {
            TREE_SUBDIR_CACHE.remove(cacheKey);
            Uri subFolder=findOrCreateTreeSubDir(resolver,treeUri,parentDocId,rootDoc,childDir);
            if(subFolder==null) throw new IOException("无法在所选目录中创建子目录："+childDir);
            TREE_SUBDIR_CACHE.put(cacheKey,subFolder);
            created=DocumentsContract.createDocument(resolver,subFolder,mime,fileName);
        }
        if(created==null) throw new IOException("无法在所选目录中创建文件，请重新授权目录");
        return new Target(context,created,null,labelBase+"/"+fileName,false);
    }

    private static Uri findOrCreateTreeSubDir(ContentResolver resolver,Uri treeUri,String parentDocId,Uri parentDoc,String dirName) throws Exception {
        Uri childrenUri=DocumentsContract.buildChildDocumentsUriUsingTree(treeUri,parentDocId);
        String[] projection={
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE
        };
        try(Cursor cursor=resolver.query(childrenUri,projection,null,null,null)) {
            if(cursor!=null) {
                while(cursor.moveToNext()) {
                    String name=cursor.getString(1);
                    String type=cursor.getString(2);
                    if(dirName.equals(name)&&DocumentsContract.Document.MIME_TYPE_DIR.equals(type)) {
                        return DocumentsContract.buildDocumentUriUsingTree(treeUri,cursor.getString(0));
                    }
                }
            }
        } catch(Exception ignored) {}
        return DocumentsContract.createDocument(resolver,parentDoc,DocumentsContract.Document.MIME_TYPE_DIR,dirName);
    }

    @TargetApi(Build.VERSION_CODES.Q)
    private static Target openMediaStoreTarget(Context context,String subDir,String fileName,String mime) throws Exception {
        ContentValues values=new ContentValues();
        values.put(MediaStore.MediaColumns.DISPLAY_NAME,fileName);
        values.put(MediaStore.MediaColumns.MIME_TYPE,mime);
        values.put(MediaStore.MediaColumns.RELATIVE_PATH,Environment.DIRECTORY_DOWNLOADS+"/"+subDir);
        values.put(MediaStore.MediaColumns.IS_PENDING,1);
        Uri uri=context.getContentResolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI,values);
        if(uri==null) throw new IOException("无法在 Download/"+subDir+" 中创建文件");
        return new Target(context,uri,null,"Download/"+subDir+"/"+fileName,true);
    }

    private static Target openLegacyFileTarget(Context context,String subDir,String fileName) throws Exception {
        File dir=resolveLegacyDir(context,subDir);
        File file=uniqueLegacyFile(dir,fileName);
        return new Target(context,Uri.fromFile(file),file,"Download/"+subDir+"/"+file.getName(),false);
    }

    static File resolveLegacyDir(Context context,String subDir) throws IOException {
        File publicDownloads=Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS);
        if(publicDownloads!=null) {
            File candidate=new File(publicDownloads,subDir);
            if((candidate.isDirectory()||candidate.mkdirs())&&candidate.canWrite()) return candidate;
        }
        File appDownloads=context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS);
        if(appDownloads!=null) {
            File candidate=new File(appDownloads,subDir);
            if(candidate.isDirectory()||candidate.mkdirs()) return candidate;
        }
        File internal=new File(new File(context.getFilesDir(),"Download"),subDir);
        if(internal.isDirectory()||internal.mkdirs()) return internal;
        throw new IOException("无法创建下载目录");
    }

    private static File uniqueLegacyFile(File dir,String fileName) {
        File candidate=new File(dir,fileName);
        if(!candidate.exists()) return candidate;
        int dot=fileName.lastIndexOf('.');
        String stem=dot>0?fileName.substring(0,dot):fileName;
        String ext=dot>0?fileName.substring(dot):"";
        for(int i=2;i<10000;i++) {
            File next=new File(dir,stem+" ("+i+")"+ext);
            if(!next.exists()) return next;
        }
        return new File(dir,stem+"-"+System.currentTimeMillis()+ext);
    }
}
