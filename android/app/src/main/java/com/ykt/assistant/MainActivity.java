package com.ykt.assistant;

import android.app.Activity;
import android.app.Dialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.content.res.ColorStateList;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.DocumentsContract;
import android.util.LruCache;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import org.json.JSONArray;
import org.json.JSONObject;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MainActivity extends Activity {
    private static final int GREEN=UiKit.GREEN,INK=UiKit.INK,MUTED=UiKit.MUTED,BG=UiKit.BG,LINE=UiKit.LINE,PALE=UiKit.PALE,WHITE=UiKit.WHITE;
    private static final String PROJECT_URL="https://github.com/FirmPluvia/ykt_assistant";
    private static final int ATTENDANCE_WARNING=UiKit.ATTENDANCE_WARNING;
    private static final int ATTENDANCE_CHECK=UiKit.ATTENDANCE_CHECK,ATTENDANCE_CROSS=UiKit.ATTENDANCE_CROSS,ATTENDANCE_PENDING=UiKit.ATTENDANCE_PENDING;
    private static final int SAVE=42,SAVE_IMAGE=44,SCAN_LESSON=46,PICK_DOWNLOAD_DIR=48,PICK_BATCH_DIR=50,PICK_SINGLE_IMAGE_DIR=52;
    private SettingsController settingsController;
    private ExportController exportController;
    private TaskController taskController;
    private HistoryExerciseController historyExerciseController;
    private FeedFilterController feedFilterController;
    private LocationCheckinController locationController;
    private UpdateController updateController;
    private AccountManagerController accountManagerController;
    private AuthController authController;
    private final Handler ui=new Handler(Looper.getMainLooper());
    private final HttpRuntime.Pools ioPools=new HttpRuntime.Pools();
    private final ExecutorService workers=ioPools.realtime;
    private final LruCache<String,Bitmap> bitmaps=new LruCache<String,Bitmap>(16*1024*1024) {
        @Override protected int sizeOf(String key,Bitmap value) { return value.getAllocationByteCount(); }
    };
    private RainApi api;
    private boolean foreground,classroomRetryScheduled,classroomFinished;
    private int classroomConnectionRevision;
    private LessonQuiz lessonQuiz;
    private ClassroomQuizDialog quizDialog;
    private final java.util.Map<String,Runnable> backgroundAutoSubmits=new java.util.HashMap<>();
    private AiSettingsDialog aiSettingsDialog;
    private Button quizEntry;
    private QrLoginController qrController;
    private SessionVault vault;
    private CookieSettings cookieSettings;
    private AccountStore accounts;
    private String addingAccountFrom;
    private boolean switchingAccount;
    private MultiAccountCheckin batchCheckin;
    private java.util.concurrent.atomic.AtomicBoolean dynamicCredentialLookup;
    private String pendingLiveReportId;
    private RainApi scanOwner;
    private int scanEpoch,scanService;
    private boolean scanningLesson,resolvingLessonScan;
    private Dialog cookieDialog;
    private LessonCache lessonCache;
    private SharedPreferences prefs;
    private LinearLayout root,body,nav;
    private FrameLayout content;
    private ProgressBar loading;
    private TextView slideNumber,connectionLabel;
    private ImageView slideImage;
    private CheckBox follow;
    private LinearLayout thumbStrip;
    private SlideReaderController slideReaderController;
    private CourseDetailController courseDetailController;
    private FeedViewRenderer.FeedCardHost feedCardHost;
    private FeedViewRenderer.DetailHost feedDetailHost;
    private JSONObject user,presentation;
    private CourseCatalog catalog;
    private CourseCatalog.Entry selectedCourse;
    private String courseError;
    private long courseUpdated;
    private String currentCourse="",connection="等待课堂连接",pendingFormat;
    private Runnable cancelEntryLookup;
    private boolean checkingCredentials,onlyLive,fetchingPpt,joining,downloading,loadingCourses,locationSubmitting;
    private int tab,page,imageEpoch,loginEpoch,busyCount,lessonEpoch,entryRevision;
    private volatile int accountEpoch;
    private final List<Dialog> dialogs=new ArrayList<>();
    private Dialog loginDialog,fullDialog,humanVerificationDialog;
    private ZoomImageView fullImage;
    interface Task<T> { T get() throws Exception; }
    interface Done<T> { void accept(T value) throws Exception; }
    interface Fail { void accept(Exception error); }
    private <T> void work(Task<T> task,Done<T> done) { workOn(ioPools.realtime,task,done,e -> toast(error(e))); }
    private <T> void work(Task<T> task,Done<T> done,Fail fail) { workOn(ioPools.realtime,task,done,fail); }
    private <T> void workBackground(Task<T> task,Done<T> done,Fail fail) { workOn(ioPools.background,task,done,fail); }
    private <T> void workExport(Task<T> task,Done<T> done,Fail fail) { workOn(ioPools.export,task,done,fail); }
    private <T> void workOn(ExecutorService lane,Task<T> task,Done<T> done,Fail fail) {
        if(isDestroyed()||isFinishing()||lane.isShutdown()) return;
        final int epoch=accountEpoch; busyCount++; showLoading();
        lane.execute(() -> { T result=null; Exception error=null; try { result=task.get(); } catch(Exception e) { error=e; }
            T value=result; Exception failure=error;
            ui.post(() -> { if(isDestroyed()||epoch!=accountEpoch) return; busyCount=Math.max(0,busyCount-1); showLoading();
                if(failure!=null) { fail.accept(failure); } else try { done.accept(value); } catch(Exception e) { fail.accept(e); }
            });
        });
    }
    private void showLoading() { if(loading!=null) loading.setVisibility(busyCount>0?View.VISIBLE:View.INVISIBLE); }
    private String error(Exception e) { if(e.getMessage()!=null&&!e.getMessage().isEmpty()) return e.getMessage(); return "网络请求失败，请检查网络后重试"; }
    private void toast(String text) { Toast.makeText(this,text,Toast.LENGTH_LONG).show(); }
    private int dp(float n) { return UiKit.dp(this,n); }
    private GradientDrawable bg(int color,float radius,int stroke) { return UiKit.bg(this,color,radius,stroke); }
    private LinearLayout column() { return UiKit.column(this); }
    private LinearLayout row() { return UiKit.row(this); }
    private LinearLayout.LayoutParams lp(int width,int height) { return UiKit.lp(this,width,height); }
    private void gap(LinearLayout layout,int height) { UiKit.gap(this,layout,height); }
    private TextView text(String value,int size,int color,boolean bold) { return UiKit.text(this,value,size,color,bold); }
    private Button button(String label,boolean primary,Runnable action) { return UiKit.button(this,label,primary,action); }
    private void initControllers() {
        settingsController=new SettingsController(new SettingsController.Host() {
            @Override public Activity activity() { return MainActivity.this; }
            @Override public SharedPreferences prefs() { return prefs; }
            @Override public RainApi api() { return api; }
            @Override public SyncSettings syncSettings() { return MainActivity.this.syncSettings(); }
            @Override public void showSheet(UiKit.Sheet sheet) { showUiSheet(sheet); }
            @Override public void refreshSettingsIfVisible() { if(tab==2&&!isDestroyed()) render(); }
            @Override public void toast(String message) { MainActivity.this.toast(message); }
            @Override public void startActivityForResult(Intent intent,int requestCode) { MainActivity.this.startActivityForResult(intent,requestCode); }
            @Override public PrivilegeCheckinStatus.Snapshot cachedPrivilegeStatus() { return PrivilegeCheckinStatus.cached(); }
            @Override public void refreshPrivilegeStatus(boolean force,java.util.function.Consumer<PrivilegeCheckinStatus.Snapshot> onResult) { loadPrivilegeCheckinStatus(force,false,onResult); }
        },PICK_DOWNLOAD_DIR);
        exportController=new ExportController(new ExportController.Host() {
            @Override public Activity activity() { return MainActivity.this; }
            @Override public Handler ui() { return ui; }
            @Override public SharedPreferences prefs() { return prefs; }
            @Override public RainApi api() { return api; }
            @Override public int accountEpoch() { return accountEpoch; }
            @Override public boolean isLoggedIn() { return user!=null; }
            @Override public void openLogin() { MainActivity.this.openLogin(); }
            @Override public void showSheet(UiKit.Sheet sheet) { showUiSheet(sheet); }
            @Override public void toast(String message) { MainActivity.this.toast(message); }
            @Override public String error(Exception e) { return MainActivity.this.error(e); }
            @Override public void startActivityForResult(Intent intent,int requestCode) { MainActivity.this.startActivityForResult(intent,requestCode); }
            @Override public <T> void runExport(ExportController.Task<T> task,ExportController.Done<T> done,ExportController.Fail fail) { workExport(task::get,done::accept,fail::accept); }
            @Override public void syncDownloadState(boolean busy,String format,SingleImageFile image,Object download) { downloading=busy; pendingFormat=format; pendingImage=image; activeDownload=download; }
            @Override public LessonReport cachedReport(String lessonId) { return reports.get(lessonId); }
            @Override public boolean isReportFresh(String lessonId) { return reportFresh(lessonId); }
            @Override public void cacheReport(String lessonId,LessonReport report) { acceptReport(lessonId,report); }
            @Override public JSONObject cachedDeck(String key) { return historyDecks.get(key); }
            @Override public void cacheDeck(String key,JSONObject deck) { historyDecks.put(key,deck); deckAt.put(key,System.currentTimeMillis()); persistActivities(); }
            @Override public void onBatchExportFinished() { batchSelectMode=false; batchSelectedLessons.clear(); if(tab==1&&dynamicView==FEED) bindFeed(); }
        },SAVE,SAVE_IMAGE,PICK_BATCH_DIR,PICK_SINGLE_IMAGE_DIR);
        taskController=new TaskController(new TaskController.Host() {
            @Override public Activity activity() { return MainActivity.this; }
            @Override public SharedPreferences prefs() { return prefs; }
            @Override public AccountStore accounts() { return accounts; }
            @Override public boolean isLoggedIn() { return user!=null; }
            @Override public int accountEpoch() { return accountEpoch; }
            @Override public SyncSettings syncSettings() { return MainActivity.this.syncSettings(); }
            @Override public RainApi createSavedAccountClient(AccountStore.Account account) throws Exception { return MainActivity.this.createSavedAccountClient(account); }
            @Override public void showSheet(UiKit.Sheet sheet) { showUiSheet(sheet); }
            @Override public void toast(String message) { MainActivity.this.toast(message); }
            @Override public String error(Exception e) { return MainActivity.this.error(e); }
            @Override public String formatTime(long millis) { return MainActivity.this.time(millis); }
            @Override public <T> void runWork(TaskController.Task<T> task,TaskController.Done<T> done,TaskController.Fail fail) { work(task::get,done::accept,fail::accept); }
        });
        historyExerciseController=new HistoryExerciseController(new HistoryExerciseController.Host() {
            @Override public Activity activity() { return MainActivity.this; }
            @Override public RainApi api() { return api; }
            @Override public boolean isDetailCurrent(RainApi owner,String lesson,int revision) {
                return api==owner&&tab==1&&dynamicView==DETAIL&&historyRevision==revision
                    &&selectedActivity!=null&&lesson.equals(selectedActivity.lessonId());
            }
            @Override public void showSheet(UiKit.Sheet sheet) { showUiSheet(sheet); }
            @Override public String error(Exception e) { return MainActivity.this.error(e); }
            @Override public <T> void runWork(HistoryExerciseController.Task<T> task,HistoryExerciseController.Done<T> done,HistoryExerciseController.Fail fail) { work(task::get,done::accept,fail::accept); }
        });
        feedFilterController=new FeedFilterController(new FeedFilterController.Host() {
            @Override public Activity activity() { return MainActivity.this; }
            @Override public int accountEpoch() { return accountEpoch; }
            @Override public List<ActivityFeed.Entry> cachedActivities() { return MainActivity.this.cachedActivities(); }
            @Override public void showSheet(UiKit.Sheet sheet) { showUiSheet(sheet); }
            @Override public void applyFilter(String course,int type) { MainActivity.this.applyActivityFilter(course,type); }
        });
        locationController=new LocationCheckinController(new LocationCheckinController.Host() {
            @Override public Activity activity() { return MainActivity.this; }
            @Override public Handler ui() { return ui; }
            @Override public SharedPreferences prefs() { return prefs; }
            @Override public AccountStore accounts() { return accounts; }
            @Override public RainApi api() { return api; }
            @Override public JSONObject user() { return user; }
            @Override public boolean hasLesson() { return MainActivity.this.hasLesson(); }
            @Override public boolean isForeground() { return foreground; }
            @Override public boolean isLiveReaderVisible() { return tab==1&&dynamicView==LIVE_READER; }
            @Override public boolean isBlockedForLocation() { return joining||batchCheckin!=null; }
            @Override public int accountEpoch() { return accountEpoch; }
            @Override public SyncSettings syncSettings() { return MainActivity.this.syncSettings(); }
            @Override public RainApi createSavedAccountClient(AccountStore.Account account) throws Exception { return MainActivity.this.createSavedAccountClient(account); }
            @Override public void showSheet(UiKit.Sheet sheet) { showUiSheet(sheet); }
            @Override public void toast(String message) { MainActivity.this.toast(message); }
            @Override public String error(Exception e) { return MainActivity.this.error(e); }
            @Override public <T> void runWork(LocationCheckinController.Task<T> task,LocationCheckinController.Done<T> done,LocationCheckinController.Fail fail) { work(task::get,done::accept,fail::accept); }
            @Override public void syncLocationState(boolean checking,boolean submitting,Dialog dialog,MultiAccountLocations syncJob) {
                checkingLocation=checking; locationSubmitting=submitting; locationDialog=dialog; locationSyncJob=syncJob;
            }
        });
        updateController=new UpdateController(new UpdateController.Host() {
            @Override public Activity activity() { return MainActivity.this; }
            @Override public Handler ui() { return ui; }
            @Override public SharedPreferences prefs() { return prefs; }
            @Override public UpdateChecker createUpdateChecker() { return MainActivity.this.createUpdateChecker(); }
            @Override public void openWeb(String url) { MainActivity.this.openWeb(url); }
            @Override public void toast(String message) { MainActivity.this.toast(message); }
            @Override public void showSheet(UiKit.Sheet sheet) { showUiSheet(sheet); }
            @Override public void untrackDialog(Dialog dialog) { dialogs.remove(dialog); }
            @Override public void onExitAfterUpdateFailure() { accountEpoch++; loginEpoch++; if(authController!=null) authController.closeAll(); if(api!=null) api.cancel(); }
            @Override public void syncUpdateState(boolean checking,Dialog dialog,UpdateInfo pending,boolean exiting) {
                checkingUpdate=checking; updateDialog=dialog; pendingUpdate=pending; exitingForUpdate=exiting;
            }
        });
        accountManagerController=new AccountManagerController(new AccountManagerController.Host() {
            @Override public Activity activity() { return MainActivity.this; }
            @Override public Handler ui() { return ui; }
            @Override public SharedPreferences prefs() { return prefs; }
            @Override public AccountStore accounts() { return accounts; }
            @Override public SessionVault vault() { return vault; }
            @Override public LessonCache lessonCache() { return lessonCache; }
            @Override public RainApi api() { return api; }
            @Override public JSONObject user() { return user; }
            @Override public int accountEpoch() { return accountEpoch; }
            @Override public boolean isAccountOperationBlocked() { return accountOperationBlocked(); }
            @Override public SyncSettings syncSettings() { return MainActivity.this.syncSettings(); }
            @Override public RainApi createSavedAccountClient(AccountStore.Account account) throws Exception { return MainActivity.this.createSavedAccountClient(account); }
            @Override public void retire(RainApi client) { MainActivity.this.retire(client); }
            @Override public void resetAccount(boolean explicitLogout) { MainActivity.this.resetAccount(explicitLogout); }
            @Override public void loginSuccess(JSONObject profile,RainApi client) { MainActivity.this.loginSuccess(profile,client); }
            @Override public void logout() { MainActivity.this.logout(); }
            @Override public void openLogin() { MainActivity.this.openLogin(); }
            @Override public void showSheet(UiKit.Sheet sheet) { showUiSheet(sheet); }
            @Override public void toast(String message) { MainActivity.this.toast(message); }
            @Override public String error(Exception e) { return MainActivity.this.error(e); }
            @Override public <T> void runWork(AccountManagerController.Task<T> task,AccountManagerController.Done<T> done,AccountManagerController.Fail fail) { work(task::get,done::accept,fail::accept); }
            @Override public void syncAccountManagerState(boolean switching,MultiAccountCheckin batchJob,String addingFrom) {
                switchingAccount=switching; batchCheckin=batchJob; addingAccountFrom=addingFrom;
            }
        });
        authController=new AuthController(new AuthController.Host() {
            @Override public Activity activity() { return MainActivity.this; }
            @Override public Handler ui() { return ui; }
            @Override public SharedPreferences prefs() { return prefs; }
            @Override public SessionVault vault() { return vault; }
            @Override public LessonCache lessonCache() { return lessonCache; }
            @Override public RainApi api() { return api; }
            @Override public void setApi(RainApi next) { api=next; }
            @Override public JSONObject user() { return user; }
            @Override public boolean isBlockedForLogin() { return downloading||joining||batchCheckin!=null||switchingAccount; }
            @Override public boolean isBlockedForCookieLogin() { return downloading||pendingFormat!=null||joining||checkingCredentials||checkingLocation||locationSubmitting; }
            @Override public boolean isBlockedForAccountLogin() { return downloading||joining; }
            @Override public int nextLoginEpoch() { return ++loginEpoch; }
            @Override public int loginEpoch() { return loginEpoch; }
            @Override public void bumpAccountEpochAndResetBusy() { accountEpoch++; busyCount=0; showLoading(); }
            @Override public RainApi configureApi(RainApi client) { return MainActivity.this.configureApi(client); }
            @Override public RainApi createLoginClient(int service,RainApi.CookieStorage storage) throws Exception { return MainActivity.this.createLoginClient(service,storage); }
            @Override public Dialog showHumanVerification(RainApi client,HumanVerification.Callback callback) { return MainActivity.this.showHumanVerification(client,callback); }
            @Override public void retire(RainApi client) { MainActivity.this.retire(client); }
            @Override public void resetAccount(boolean explicitLogout) { MainActivity.this.resetAccount(explicitLogout); }
            @Override public void loginSuccess(JSONObject profile,RainApi client) { MainActivity.this.loginSuccess(profile,client); }
            @Override public void maybeRestoreAddedAccount() { MainActivity.this.maybeRestoreAddedAccount(); }
            @Override public void showSheet(UiKit.Sheet sheet) { showUiSheet(sheet); }
            @Override public void toast(String message) { MainActivity.this.toast(message); }
            @Override public String error(Exception e) { return MainActivity.this.error(e); }
            @Override public <T> void runWork(AuthController.Task<T> task,AuthController.Done<T> done,AuthController.Fail fail) { work(task::get,done::accept,fail::accept); }
            @Override public void syncAuthState(Dialog login,Dialog cookie,QrLoginController qr) {
                loginDialog=login; cookieDialog=cookie; qrController=qr;
            }
        });
        feedCardHost=new FeedViewRenderer.FeedCardHost() {
            @Override public Activity activity() { return MainActivity.this; }
            @Override public boolean isBatchSelectMode() { return batchSelectMode; }
            @Override public java.util.Set<String> batchSelectedLessons() { return batchSelectedLessons; }
            @Override public java.util.Map<String,LessonReport> reports() { return reports; }
            @Override public CourseCatalog catalog() { return catalog; }
            @Override public String formatTime(long millis) { return time(millis); }
            @Override public void toast(String message) { MainActivity.this.toast(message); }
            @Override public void onSelectionChanged() { bindFeed(); }
            @Override public void openActivity(ActivityFeed.Entry entry) { MainActivity.this.openActivity(entry); }
        };
        feedDetailHost=new FeedViewRenderer.DetailHost() {
            @Override public Activity activity() { return MainActivity.this; }
            @Override public CourseCatalog catalog() { return catalog; }
            @Override public String formatTime(long millis) { return time(millis); }
            @Override public CourseCatalog.Entry liveActivityEntry(ActivityFeed.Entry entry) { return MainActivity.this.liveActivityEntry(entry); }
            @Override public void addBackLink(String label,Runnable action) { backLink(label,action); }
            @Override public void addSection(String title,String actionLabel,Runnable action) { section(title,actionLabel,action); }
            @Override public void addCard(LinearLayout card) { MainActivity.this.addCard(card); }
            @Override public void addEmptyCard(String title,String subtitle,String actionLabel,Runnable action) { emptyCard(title,subtitle,actionLabel,action); }
            @Override public void onShowFeed() { showFeed(); }
            @Override public void onRefreshReport() { loadActivityReport(true); }
            @Override public void onOpenHistoryExercises() { openHistoryExercises(); }
            @Override public void onConfirmCheckin(CourseCatalog.Entry live) { confirmCheckin(live); }
            @Override public void onOpenPresentation(JSONObject summary) { loadHistoryPresentation(summary); }
        };
        slideReaderController=new SlideReaderController(new SlideReaderController.Host() {
            @Override public Activity activity() { return MainActivity.this; }
            @Override public SharedPreferences prefs() { return prefs; }
            @Override public Handler ui() { return ui; }
            @Override public ExecutorService realtimePool() { return workers; }
            @Override public ExecutorService backgroundPool() { return ioPools.background; }
            @Override public LruCache<String,Bitmap> bitmaps() { return bitmaps; }
            @Override public RainApi api() { return api; }
            @Override public int accountEpoch() { return accountEpoch; }
            @Override public int tab() { return tab; }
            @Override public boolean isHistoricalReader() { return dynamicView==HISTORY_READER; }
            @Override public boolean hasLesson() { return MainActivity.this.hasLesson(); }
            @Override public String courseName() { return dynamicView==HISTORY_READER&&selectedActivity!=null?selectedActivity.course():hasLesson()?currentCourse:""; }
            @Override public String connectionText() { return connection; }
            @Override public String historyError() { return historyError; }
            @Override public JSONObject readerPresentation() { return MainActivity.this.readerPresentation(); }
            @Override public int readerIndex() { return MainActivity.this.readerIndex(); }
            @Override public void setReaderIndex(boolean historical,int index) { if(historical) historyPage=index; else page=index; }
            @Override public int nextImageEpoch() { return ++imageEpoch; }
            @Override public int currentImageEpoch() { return imageEpoch; }
            @Override public void syncReaderViews(ImageView sImg,TextView sNum,LinearLayout tStrip,CheckBox fCheck,TextView cLabel,Button qEntry) {
                slideImage=sImg; slideNumber=sNum; thumbStrip=tStrip; follow=fCheck; connectionLabel=cLabel; quizEntry=qEntry;
            }
            @Override public void syncFullScreenViews(Dialog fDialog,ZoomImageView fImage) { fullDialog=fDialog; fullImage=fImage; }
            @Override public void addCard(LinearLayout card) { MainActivity.this.addCard(card); }
            @Override public void addEmptyCard(String title,String subtitle,String actionLabel,Runnable action) { emptyCard(title,subtitle,actionLabel,action); }
            @Override public void onGoToCourses() { tab=0; render(); }
            @Override public void onConnectClass() { connectClass(); }
            @Override public void onRefreshDeck(boolean historical) { if(historical) loadHistoryPresentation(historySummary,true); else fetchPresentation(true); }
            @Override public void onOpenDownloadOptions() { downloadOptions(); }
            @Override public void onOpenImageOptions() { imageOptions(); }
            @Override public void onOpenClassroomQuiz() { openClassroomQuiz(); }
            @Override public void onUpdateQuizEntry() { updateQuizEntry(); }
            @Override public void onCheckLocation() { checkLocation(); }
            @Override public void addSyncControlsIfAvailable(LinearLayout targetBody) {
                SyncSettings sync=syncSettings();
                if(sync!=null&&sync.available()) {
                    targetBody.addView(new SyncControls(MainActivity.this,sync,SyncSettings.CHECKIN,() -> {
                        if(sync.enabled(SyncSettings.CHECKIN)&&hasLesson()&&!accountOperationBlocked()) startOtherCheckins(api.lesson(),sync.selected(SyncSettings.CHECKIN));
                    }));
                    gap(targetBody,10);
                }
            }
            @Override public void toast(String message) { MainActivity.this.toast(message); }
            @Override public String error(Exception e) { return MainActivity.this.error(e); }
        });
        courseDetailController=new CourseDetailController(new CourseDetailController.Host() {
            @Override public Activity activity() { return MainActivity.this; }
            @Override public RainApi api() { return api; }
            @Override public int accountEpoch() { return accountEpoch; }
            @Override public void addBackLink(String label,Runnable action) { backLink(label,action); }
            @Override public void onOpenCourseDetail(CourseCatalog.Entry entry) { selectedCourse=entry; tab=0; render(); }
            @Override public void onCloseCourseDetail() { selectedCourse=null; if(courseDetailController!=null) courseDetailController.clear(); render(); }
            @Override public void onCourseDetailUpdated() { if(tab==0&&selectedCourse!=null) render(); }
            @Override public void onEnterLiveClass(CourseCatalog.Entry entry) { confirmCheckin(entry); }
            @Override public void toast(String message) { MainActivity.this.toast(message); }
            @Override public String error(Exception e) { return MainActivity.this.error(e); }
            @Override public <T> void runBackground(CourseDetailController.Task<T> task,CourseDetailController.Done<T> done,CourseDetailController.Fail fail) { workBackground(task::get,done::accept,fail::accept); }
        });
    }
    private void showUiSheet(UiKit.Sheet sheet) {
        dialogs.removeIf(d -> !d.isShowing()); dialogs.add(sheet.dialog);
        sheet.dialog.setContentView(sheet.panel);
        sheet.dialog.show();
    }
    private TextView pill(String value,int color,int background) { return UiKit.pill(this,value,color,background); }
    private LinearLayout compactCard() { return UiKit.compactCard(this); }
    private LinearLayout card() { return UiKit.card(this); }
    private void addCard(LinearLayout c) { body.addView(c,lp(-1,-2)); gap(body,12); }
    private TextView lineLabel(String value) { TextView t=text(value,11,MUTED,true); t.setLetterSpacing(.12f); return t; }
    private void backLink(String label,Runnable action) {
        TextView back=text("← "+label,14,GREEN,true); back.setMinHeight(dp(44)); back.setGravity(Gravity.CENTER_VERTICAL); back.setOnClickListener(v -> action.run()); body.addView(back); gap(body,4);
    }
    private void heading(String eyebrow,String title,String subtitle) { body.addView(lineLabel(eyebrow)); gap(body,8); body.addView(text(title,26,INK,true)); gap(body,6); body.addView(text(subtitle,12,MUTED,false)); gap(body,16); }
    private void section(String title,String right,Runnable action) { LinearLayout r=row(); r.addView(text(title,17,INK,true),new LinearLayout.LayoutParams(0,-2,1)); if(right!=null) { TextView t=text(right,12,GREEN,true); t.setGravity(Gravity.CENTER); t.setPadding(dp(14),dp(12),0,dp(12)); t.setMinHeight(dp(44)); t.setOnClickListener(v -> action.run()); r.addView(t); } body.addView(r,lp(-1,-2)); gap(body,10); }
    @Override public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState); prefs=getSharedPreferences("native_preferences",MODE_PRIVATE); vault=new SessionVault(this); cookieSettings=new CookieSettings(this); accounts=new AccountStore(this); initControllers();
        lessonCache=new LessonCache(this); activityStore=new FeedStore(this);
        // The v1 WebView relay configuration is intentionally neither read nor used.
        getSharedPreferences("assistant",MODE_PRIVATE).edit().clear().apply();
        root=column(); root.setBackgroundColor(BG);
        if(android.os.Build.VERSION.SDK_INT>=30) root.setOnApplyWindowInsetsListener((v,insets) -> { android.graphics.Insets i=insets.getInsets(WindowInsets.Type.systemBars()); v.setPadding(i.left,i.top,i.right,i.bottom); return insets; }); else root.setFitsSystemWindows(true);
        setContentView(root);
        loading=new ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal); loading.setIndeterminate(true); loading.setIndeterminateTintList(android.content.res.ColorStateList.valueOf(GREEN)); root.addView(loading,lp(-1,2)); loading.setVisibility(View.INVISIBLE);
        content=new FrameLayout(this); root.addView(content,new LinearLayout.LayoutParams(-1,0,1));
        FrameLayout dock=new FrameLayout(this); dock.setBackgroundColor(BG);
        nav=row(); nav.setPadding(dp(8),dp(6),dp(8),dp(6)); nav.setBackground(bg(WHITE,24,LINE));
        int dockWidth=Math.min(getResources().getDisplayMetrics().widthPixels-dp(40),dp(480));
        int navHeight=Math.max(70,Math.round(54+14*getResources().getConfiguration().fontScale));
        FrameLayout.LayoutParams dockParams=new FrameLayout.LayoutParams(dockWidth,dp(navHeight),Gravity.TOP|Gravity.CENTER_HORIZONTAL); dockParams.topMargin=dp(6);
        dock.addView(nav,dockParams); root.addView(dock,lp(-1,navHeight+18));
        render();
        try {
            api=createStartupApi();
        } catch(Exception e) { vault.clear(); toast("本机会话无法读取，请重新登录"); try { api=configureApi(new RainApi(prefs.getInt("service",0),vault.session())); } catch(Exception ignored) {} }
        restoreStartupSession();
        checkPrivilegeStatusOnStartup();
    }
    protected RainApi createStartupApi() throws Exception { RainApi current=configureApi(new RainApi(prefs.getInt("service",0),vault.session())); AccountStore.Account saved=accounts.get(accounts.active()); if(!current.hasCookies()&&saved!=null) { current.close(); prefs.edit().putInt("service",saved.service).apply(); return createSavedAccountClient(saved); } return current; }

    private void render() {
        updateClassroomRetry();
        if(user!=null&&cookieDialog!=null&&cookieDialog.getWindow()!=null) { View loginAction=cookieDialog.getWindow().getDecorView().findViewWithTag("cookie-login-action"); if(loginAction!=null) loginAction.setVisibility(View.GONE); }
        imageEpoch++;
        if(tab==1&&dynamicView==FEED&&user!=null&&feedScroll!=null&&feedAccount==accountEpoch&&!resetFeedScroll) {
            contentScroll=feedScroll; body=feedBody;
            if(feedScroll.getParent()!=content) { content.removeAllViews(); content.addView(feedScroll,new FrameLayout.LayoutParams(-1,-1)); }
            renderNavigation(); bindFeed(); return;
        }
        if(resetFeedScroll) clearFeedViews(); resetFeedScroll=false;
        ScrollView scroll=new ScrollView(this); scroll.setFillViewport(true); scroll.setClipToPadding(false); contentScroll=scroll;
        FrameLayout center=new FrameLayout(this); body=column(); body.setPadding(dp(20),dp((tab==1&&dynamicView!=FEED)||(tab==0&&selectedCourse!=null)?8:28),dp(20),dp(24));
        int width=Math.min(getResources().getDisplayMetrics().widthPixels,dp(720)); FrameLayout.LayoutParams p=new FrameLayout.LayoutParams(width,-2,Gravity.TOP|Gravity.CENTER_HORIZONTAL); center.addView(body,p); scroll.addView(center); content.removeAllViews(); content.addView(scroll,new FrameLayout.LayoutParams(-1,-1));
        renderNavigation();
        if(tab==0) coursesPage(); else if(tab==1) dynamicsPage(); else accountPage();

    }
    private void renderNavigation() {
        nav.removeAllViews(); String[] labels={"课堂","动态","我的"};
        for(int i=0;i<labels.length;i++) {
            final int target=i; boolean selected=i==tab;
            LinearLayout item=column(); item.setGravity(Gravity.CENTER); item.setSelected(selected);
            item.setBackground(new RippleDrawable(ColorStateList.valueOf(0x142c5846),bg(WHITE,18,0),bg(WHITE,18,0)));
            FrameLayout iconPill=new FrameLayout(this); iconPill.setBackground(bg(selected?PALE:WHITE,16,0));
            View icon=Icon(this,i,selected?GREEN:MUTED); iconPill.addView(icon,new FrameLayout.LayoutParams(dp(22),dp(22),Gravity.CENTER));
            item.addView(iconPill,lp(58,30)); gap(item,4);
            TextView label=text(labels[i],11,selected?GREEN:MUTED,selected); label.setGravity(Gravity.CENTER); item.addView(label,lp(-1,-2));
            nav.addView(item,new LinearLayout.LayoutParams(0,-1,1));
            item.setContentDescription(labels[i]); item.setFocusable(true);
            item.setOnClickListener(v -> { if(target!=tab&&dynamicCredentialLookup!=null) dynamicCredentialLookup.set(true); if(target!=tab&&cancelEntryLookup!=null) cancelEntryLookup.run(); if(target==1) { tab=1; showFeed(); if(user!=null&&!loadingActivities) loadActivities(); } else if(target==0&&tab==0&&selectedCourse!=null) { selectedCourse=null; if(courseDetailController!=null) courseDetailController.clear(); render(); } else if(tab!=target) { tab=target; render(); } });
        }
    }
    private void courseFilters() {
        LinearLayout segmented=row(); segmented.setPadding(dp(4),dp(4),dp(4),dp(4)); segmented.setBackground(bg(PALE,14,0));
        String[] labels={"正在上课","全部课程"};
        for(int i=0;i<labels.length;i++) {
            final boolean live=i==0; boolean selected=onlyLive==live;
            TextView choice=text(labels[i],12,selected?GREEN:MUTED,selected); choice.setGravity(Gravity.CENTER); choice.setSelected(selected);
            choice.setBackground(new RippleDrawable(ColorStateList.valueOf(0x142c5846),bg(selected?WHITE:PALE,11,selected?LINE:0),bg(WHITE,11,0)));
            choice.setOnClickListener(v -> { if(onlyLive!=live) { onlyLive=live; render(); } }); choice.setFocusable(true);
            LinearLayout.LayoutParams c=new LinearLayout.LayoutParams(0,dp(44),1); c.setMargins(dp(2),0,dp(2),0); segmented.addView(choice,c);
        }
        body.addView(segmented,lp(-1,52)); gap(body,12);
    }
    private void coursesPage() {
        if(user!=null&&selectedCourse!=null) { courseDetailController.renderPage(body); return; }
        heading("YOUR LEARNING SPACE",user==null?"每一堂课，都从容开始":user.optString("name","同学")+"，上课见",user==null?"查看课堂，轻松签到，把重要的每一页留在身边。":"先上好这一堂课，再把知识留在身边。");
        if(user==null) {
            LinearLayout hero=column(); hero.setPadding(dp(24),dp(24),dp(24),dp(24)); hero.setBackground(bg(GREEN,24,0));
            hero.addView(pill("专注学习，从这里开始",0xffe0eadc,0xff426b53)); gap(hero,20); hero.addView(text("连接课堂的\n每一个瞬间",26,WHITE,true)); gap(hero,12); hero.addView(text("扫码连接你的账号，\n让课程、签到与课件井井有条。",13,0xffc5d6c0,false)); gap(hero,24);
            Button start=button("扫码登录雨课堂",false,this::openLogin); start.setBackground(bg(0xffedf2e6,12,0)); hero.addView(start); addCard(hero); return;
        }
        boolean hasLive=catalog!=null&&catalog.hasLive();
        LinearLayout stats=row(); stat(stats,"我的课程",catalog==null?"—":String.valueOf(catalog.courseCount)); stat(stats,"正在上课",catalog==null?"—":hasLive?String.valueOf(catalog.liveCount()):"无"); body.addView(stats,lp(-1,-2)); gap(body,16);
        LinearLayout entryActions=row(); Button idEntry=button("使用课堂 ID 入课",false,this::openLessonIdEntry),scanEntry=button("扫码入课",false,this::openLessonScanner); idEntry.setTextSize(12); scanEntry.setTextSize(12); entryActions.addView(idEntry,new LinearLayout.LayoutParams(0,dp(48),1)); LinearLayout.LayoutParams scanParams=new LinearLayout.LayoutParams(0,dp(48),1); scanParams.leftMargin=dp(10); entryActions.addView(scanEntry,scanParams); body.addView(entryActions); gap(body,12);
        section(hasLive?"我的课堂":"全部课程",loadingCourses?"刷新中…":"刷新课堂",this::loadCourses);
        if(hasLive) courseFilters();
        if(courseError!=null) {
            LinearLayout warning=card(); warning.setBackground(bg(0xfffaf3eb,16,0xffeee0cd)); warning.addView(text(catalog==null?"课程加载失败":"刷新未完成",14,0xff8c6844,true)); gap(warning,8); warning.addView(text(courseError,12,MUTED,false)); gap(warning,14); warning.addView(button("重新刷新",false,this::loadCourses)); addCard(warning);
        }
        if(catalog==null) { if(courseError==null) emptyCard("正在获取你的课程","正在直接连接雨课堂，请稍候。",null,null); return; }
        List<CourseCatalog.Entry> entries=catalog.entries(onlyLive);
        if(entries.isEmpty()) emptyCard("还没有课程","可以稍后刷新，或在官方雨课堂确认你的课程。","刷新课堂",this::loadCourses);
        for(CourseCatalog.Entry entry:entries) courseCard(entry);
        if(courseUpdated>0) { TextView updated=text("更新于 "+android.text.format.DateFormat.format("HH:mm",courseUpdated)+" · 来自雨课堂",10,MUTED,false); updated.setGravity(Gravity.CENTER); body.addView(updated); }
    }
    private void stat(LinearLayout row,String label,String value) {
        LinearLayout item=column(); item.setPadding(dp(14),dp(12),dp(12),dp(12)); item.setBackground(bg(WHITE,16,LINE)); item.addView(text(value,23,INK,true)); gap(item,6); item.addView(text(label,11,MUTED,false));
        LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(0,-2,1);
        if(row.getChildCount()>0) { p.leftMargin=dp(5); View previous=row.getChildAt(row.getChildCount()-1); LinearLayout.LayoutParams prev=(LinearLayout.LayoutParams)previous.getLayoutParams(); prev.rightMargin=dp(5); previous.setLayoutParams(prev); }
        row.addView(item,p);
    }
    private void emptyCard(String title,String description,String action,Runnable run) { LinearLayout c=card(); c.addView(text(title,17,INK,true)); gap(c,10); c.addView(text(description,12,MUTED,false)); if(action!=null) { gap(c,20); c.addView(button(action,true,run)); } addCard(c); }
    private void courseCard(CourseCatalog.Entry item) {
        JSONObject c=item.course; boolean live=item.live!=null; LinearLayout card=compactCard(),top=row(),names=column(); top.setGravity(Gravity.TOP);
        FrameLayout tile=new FrameLayout(this); tile.setBackground(bg(PALE,12,0)); tile.addView(Icon(this,0,GREEN),new FrameLayout.LayoutParams(dp(20),dp(20),Gravity.CENTER)); LinearLayout.LayoutParams tileParams=lp(36,36); tileParams.rightMargin=dp(12); top.addView(tile,tileParams);
        String courseName=c.optString("course_name","未命名课程");
        TextView title=text(courseName,16,INK,true); title.setMaxLines(2); title.setEllipsize(android.text.TextUtils.TruncateAt.END); names.addView(title);
        JSONObject teacher=c.optJSONObject("teacher"); String teacherName=teacher==null?"":teacher.optString("name",""); String classroomName=CourseDetailModels.resolveClassroomName(c,null,courseName);
        if(classroomName.equals(courseName)) classroomName="";
        String subtitleText=!classroomName.isEmpty()&&!teacherName.isEmpty()?classroomName+" · "+teacherName:!classroomName.isEmpty()?classroomName:!teacherName.isEmpty()?teacherName:"教师待更新";
        gap(names,6); TextView teacherLabel=text(subtitleText,12,MUTED,false); teacherLabel.setSingleLine(true); teacherLabel.setEllipsize(android.text.TextUtils.TruncateAt.END); names.addView(teacherLabel);
        top.addView(names,new LinearLayout.LayoutParams(0,-2,1)); TextView state=pill(live?"正在上课":"暂未上课",live?GREEN:MUTED,live?PALE:BG); LinearLayout.LayoutParams badge=lp(-2,-2); badge.leftMargin=dp(10); top.addView(state,badge); card.addView(top);
        if(live) {
            gap(card,10); LinearLayout actions=row(); actions.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
            TextView copy=text("复制课堂 ID",11,GREEN,true); copy.setGravity(Gravity.CENTER); copy.setLayoutDirection(View.LAYOUT_DIRECTION_LTR); copy.setPadding(dp(6),0,dp(6),0); copy.setBackground(new RippleDrawable(ColorStateList.valueOf(0x142c5846),bg(PALE,10,0),bg(WHITE,10,0))); copy.setContentDescription("复制课堂 ID："+item.live.optString("lessonId","")); copy.setFocusable(true); copy.setOnClickListener(v -> copyLessonId(item.live.optString("lessonId","")));
            LinearLayout.LayoutParams copyParams=lp(96,44); copyParams.rightMargin=dp(10); actions.addView(copy,copyParams); actions.addView(button("查看课堂",true,() -> confirmCheckin(item)),new LinearLayout.LayoutParams(0,dp(46),1)); card.addView(actions);
        }
        card.setBackground(new RippleDrawable(ColorStateList.valueOf(0x142c5846),bg(WHITE,16,LINE),bg(WHITE,16,0)));
        card.setFocusable(true);
        card.setOnClickListener(v -> courseDetailController.open(item));
        card.setMinimumHeight(dp(84)); addCard(card);
    }
    private void copyLessonId(String id) {
        if(id.isEmpty()) { toast("未获取到课堂 ID，请刷新课堂"); return; }
        android.content.ClipboardManager clipboard=(android.content.ClipboardManager)getSystemService(CLIPBOARD_SERVICE);
        if(clipboard==null) { toast("无法访问剪贴板"); return; }
        clipboard.setPrimaryClip(android.content.ClipData.newPlainText("雨课堂课堂 ID",id)); toast("课堂 ID 已复制");
    }
    private void openLessonScanner() {
        if(user==null||api==null||api.isClosed()) { openLogin(); return; }
        if(accountOperationBlocked()) { toast("请先完成当前任务"); return; }
        scanOwner=api; scanEpoch=accountEpoch; scanService=prefs.getInt("service",0); scanningLesson=true;
        try { startActivityForResult(new Intent(this,QrScanActivity.class),SCAN_LESSON); }
        catch(Exception e) { scanningLesson=false; scanOwner=null; toast("无法打开扫码页面，可使用课堂 ID 入课"); }
    }
    private void scannedLessonResult(int result,Intent data) {
        scanningLesson=false; RainApi owner=scanOwner; int epoch=scanEpoch,service=scanService; scanOwner=null;
        if(result!=RESULT_OK||data==null) return;
        if(owner==null||api!=owner||owner.isClosed()||epoch!=accountEpoch||user==null) { toast("账号已变更，请重新扫码"); return; }
        LessonQr.Payload payload;
        try { payload=LessonQr.parse(data.getStringExtra(QrScanActivity.CONTENT),service); }
        catch(IllegalArgumentException e) { lessonScanFailure(e.getMessage()); return; }
        resolvingLessonScan=true;
        work(() -> {
            RainApi.QrScanResult scan=owner.scanLessonQr(payload);
            if(scan.isDynamicCheckin()) {
                String ticket=owner.verifyDynamicQr(scan.url);
                owner.checkin(scan.lessonId,ticket);
            }
            return scan;
        },scan -> {
            resolvingLessonScan=false; if(api!=owner||owner.isClosed()||epoch!=accountEpoch) return;
            CourseCatalog.Entry selected=null; if(catalog!=null) for(CourseCatalog.Entry entry:catalog.entries(false)) if(entry.live!=null&&scan.lessonId.equals(entry.live.optString("lessonId"))) { selected=entry; break; }
            if(selected==null) selected=new CourseCatalog.Entry(RainApi.object("course_name","课堂 "+scan.lessonId),RainApi.object("lessonId",scan.lessonId));
            if(scan.isDynamicCheckin()) { showLiveClass(selected,true); toast(owner.storageWarning()!=null?owner.storageWarning():"动态二维码签到并入课成功"); }
            else confirmCheckin(selected);
        },e -> { resolvingLessonScan=false; if(api==owner&&epoch==accountEpoch) lessonScanFailure(error(e)); });
    }
    private void lessonScanFailure(String message) {
        UiKit.Sheet sheet=createSheet("暂时无法扫码入课",message); sheet.panel.addView(button("重新扫码",true,() -> { sheet.dialog.dismiss(); openLessonScanner(); }));  showSheet(sheet);
    }
    private void openLessonIdEntry() {
        if(user==null||api==null||api.isClosed()) { openLogin(); return; }
        if(checkingCredentials||joining||locationSubmitting||checkingLocation||scanningLesson||resolvingLessonScan) { toast("请先完成当前课堂操作"); return; }
        if(downloading||pendingFormat!=null) { toast("请先完成课件保存，再切换课堂"); return; }
        RainApi owner=api; int account=accountEpoch;
        UiKit.Sheet sheet=createSheet("使用课堂 ID 入课","请输入本次上课的课堂 ID。");
        android.widget.EditText input=loginField("课堂 ID",false); input.setInputType(android.text.InputType.TYPE_CLASS_NUMBER); input.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_DONE); sheet.panel.addView(input,lp(-1,50)); gap(sheet.panel,10);
        TextView issue=text("",12,0xffa35445,false); sheet.panel.addView(issue); gap(sheet.panel,10);
        Button next=button("继续入课",true,() -> {}); sheet.panel.addView(next);
        next.setOnClickListener(v -> {
            if(api!=owner||accountEpoch!=account||owner.isClosed()) { sheet.dialog.dismiss(); return; }
            String id=input.getText().toString().trim();
            if(!id.matches("[0-9]{1,20}")||id.matches("0+")) { issue.setText("请输入有效的数字课堂 ID（最多 20 位）"); return; }
            CourseCatalog.Entry selected=null;
            if(catalog!=null) for(CourseCatalog.Entry entry:catalog.entries(false)) if(entry.live!=null&&id.equals(entry.live.optString("lessonId"))) { selected=entry; break; }
            if(selected==null) try { selected=new CourseCatalog.Entry(RainApi.object("course_name","课堂 "+id),RainApi.object("lessonId",id)); } catch(Exception e) { issue.setText("无法读取课堂 ID，请重新输入"); return; }
            next.setEnabled(false); sheet.dialog.dismiss(); confirmCheckin(selected);
        });
        input.setOnEditorActionListener((v,action,event) -> { if(action==android.view.inputmethod.EditorInfo.IME_ACTION_DONE) { next.performClick(); return true; } return false; }); showSheet(sheet);
    }
    private boolean hasLesson() { return api!=null&&api.lesson()!=null; }
    private void loadCourses() {
        if(user==null||api==null||api.isClosed()) { openLogin(); return; }
        if(loadingCourses) return;
        RainApi a=api; loadingCourses=true; courseError=null; if(tab==0) render();
        work(() -> CourseCatalog.from(a.courses()),data -> {
            loadingCourses=false; catalog=data; onlyLive=data.hasLive(); courseUpdated=System.currentTimeMillis(); courseError=null; if(tab==0) render();
        },e -> { loadingCourses=false; courseError=error(e); if(tab==0) render(); else toast("刷新课程失败："+courseError); });
    }
    private void confirmCheckin(CourseCatalog.Entry entry) {
        if(user==null||api==null||api.isClosed()) { openLogin(); return; }
        if(checkingCredentials) { toast("正在读取课堂凭证，请稍候"); return; }
        if(joining||locationSubmitting||checkingLocation||batchCheckin!=null||switchingAccount||scanningLesson||resolvingLessonScan) { toast("请先完成当前课堂操作"); return; }
        if(downloading||pendingFormat!=null) { toast("请先完成课件保存，再切换课堂"); return; }
        if(entry.live==null||entry.live.optString("lessonId","").isEmpty()) { toast("当前课程没有正在进行的课堂"); return; }
        final RainApi owner=api; final String id=entry.live.optString("lessonId"); final int revision=++entryRevision,account=accountEpoch;
        if(id.equals(owner.lesson())) { showLiveClass(entry,false); return; }
        final boolean[] completed={false}; final java.util.concurrent.atomic.AtomicBoolean cancelled=new java.util.concurrent.atomic.AtomicBoolean(); checkingCredentials=true;
        final UiKit.Sheet[] waiting={null};
        Runnable showWaiting=() -> {
            if(completed[0]||cancelled.get()||revision!=entryRevision||account!=accountEpoch||api!=owner||isDestroyed()||isFinishing()) return;
            UiKit.Sheet sheet=createSheet("读取课堂凭证","正在检查本机保存的课堂凭证。"); waiting[0]=sheet;
            ProgressBar progress=new ProgressBar(this); progress.setIndeterminateTintList(ColorStateList.valueOf(GREEN)); LinearLayout.LayoutParams pp=lp(28,28); pp.gravity=Gravity.CENTER_HORIZONTAL; sheet.panel.addView(progress,pp); gap(sheet.panel,20);
            sheet.dialog.setOnDismissListener(d -> { if(!completed[0]) { cancelled.set(true); if(revision==entryRevision) { checkingCredentials=false; entryRevision++; cancelEntryLookup=null; } } }); showSheet(sheet);
        };
        cancelEntryLookup=() -> {
            cancelled.set(true); completed[0]=true; ui.removeCallbacks(showWaiting);
            if(revision==entryRevision) { checkingCredentials=false; entryRevision++; cancelEntryLookup=null; }
            if(waiting[0]!=null) waiting[0].dialog.dismiss();
        };
        ui.postDelayed(showWaiting,500);
        work(() -> owner.restoreLesson(id,() -> cancelled.get()||account!=accountEpoch),restored -> {
            ui.removeCallbacks(showWaiting);
            if(revision!=entryRevision||api!=owner||cancelled.get()) return;
            completed[0]=true; checkingCredentials=false; cancelEntryLookup=null; if(waiting[0]!=null) waiting[0].dialog.dismiss();
            if(restored) showLiveClass(entry,true); else if(CheckinSettings.skipConfirm(prefs)) directCheckin(entry); else showEntryDialog(entry);
        },e -> {
            ui.removeCallbacks(showWaiting);
            if(revision!=entryRevision||api!=owner||cancelled.get()) return;
            completed[0]=true; checkingCredentials=false; cancelEntryLookup=null; if(waiting[0]!=null) waiting[0].dialog.dismiss(); if(CheckinSettings.skipConfirm(prefs)) directCheckin(entry); else showEntryDialog(entry);
        });
    }
    private void directCheckin(CourseCatalog.Entry entry) {
        String id=entry.live.optString("lessonId"); RainApi owner=api;
        if(api!=owner||owner==null||owner.isClosed()||joining) return;
        joining=true; toast("正在签到并进入课堂…");
        work(() -> { owner.checkin(id); return true; },ok -> {
            joining=false; if(api!=owner||owner.isClosed()) return;
            showLiveClass(entry,true); toast(owner.storageWarning()!=null?owner.storageWarning():"入课并签到成功，位置签到可单独查询");
        },e -> { joining=false; if(api==owner) toast("入课失败："+error(e)); });
    }

    private void showEntryDialog(CourseCatalog.Entry entry) {
        String id=entry.live.optString("lessonId"); RainApi owner=api;
        UiKit.Sheet sheet=createSheet("未找到课堂凭证","是否签到并进入课堂？");
        LinearLayout summary=compactCard(); summary.addView(text(entry.course.optString("course_name","当前课堂"),17,INK,true)); gap(summary,6); summary.addView(text("课堂 ID："+id,12,MUTED,false)); JSONObject teacher=entry.course.optJSONObject("teacher"); if(teacher!=null&&!teacher.optString("name","").isEmpty()) { gap(summary,8); summary.addView(text(teacher.optString("name"),12,MUTED,false)); } sheet.panel.addView(summary); gap(sheet.panel,18);
        SyncSettings sync=syncSettings();SyncControls others=sync==null?null:new SyncControls(this,sync,SyncSettings.CHECKIN,null);if(others!=null&&sync.available())sheet.panel.addView(others);
        gap(sheet.panel,12);
        TextView errorLabel=text("",12,0xffa35445,false); sheet.panel.addView(errorLabel); gap(sheet.panel,10);
        Button confirm=button("签到并进入课堂",true,() -> {}); sheet.panel.addView(confirm); View cancel=sheet.close;
        confirm.setOnClickListener(v -> {
            if(api!=owner||owner==null||owner.isClosed()||joining) return;
            joining=true; if(others!=null)others.setEnabled(false); confirm.setEnabled(false); confirm.setText("正在进入课堂…"); cancel.setEnabled(false); sheet.dialog.setCancelable(false); errorLabel.setText("");
            work(() -> { owner.checkin(id); return true; },ok -> {
                joining=false; sheet.dialog.dismiss(); showLiveClass(entry,true); toast(owner.storageWarning()!=null?owner.storageWarning():"入课并签到成功，位置签到可单独查询");
            },e -> { joining=false; if(others!=null)others.setEnabled(true); confirm.setEnabled(true); confirm.setText("重试进入课堂"); cancel.setEnabled(true); sheet.dialog.setCancelable(true); errorLabel.setText(error(e)); });
        });
        showSheet(sheet);
    }
    private void showLiveClass(CourseCatalog.Entry entry,boolean fresh) {
        currentCourse=entry.course.optString("course_name","当前课堂");
        if(fresh) { classroomFinished=false; classroomConnectionRevision++; closeQuiz(); ensureQuiz(); cancelLocationFlow(); lessonEpoch++; fetchingPpt=false; presentation=null; page=0; bitmaps.evictAll(); if(slideReaderController!=null) slideReaderController.clearPrefetching(); connection="正在连接课堂…"; }
        tab=1; dynamicView=LIVE_READER; render(); if(fresh)connectClass();SyncSettings sync=syncSettings();if(sync!=null&&sync.available()&&sync.enabled(SyncSettings.CHECKIN))startOtherCheckins(api.lesson(),sync.selected(SyncSettings.CHECKIN));
    }
    private static final int FEED=0,DETAIL=1,LIVE_READER=2,HISTORY_READER=3;
    private ActivityFeed activityFeed;
    private int feedVisibleLimit=10;
    private String activityCourseFilter="";
    private int activityTypeFilter=0;

    private boolean hasActivityFilter() {
        return !activityCourseFilter.isEmpty() || activityTypeFilter!=0;
    }

    private List<ActivityFeed.Entry> displayedActivities() {
        if(activityFeed==null) return java.util.Collections.emptyList();
        if(!hasActivityFilter()) return activityFeed.entries.subList(0,visibleActivityCount());
        String query=activityCourseFilter.toLowerCase(java.util.Locale.ROOT);
        List<ActivityFeed.Entry> matches=new ArrayList<>();
        for(ActivityFeed.Entry entry:cachedActivities()) {
            if(activityTypeFilter!=0 && entry.type()!=activityTypeFilter) continue;
            String courseName=ActivityFeed.label(entry.raw,"courseName","");
            String normalizedName=courseName.toLowerCase(java.util.Locale.ROOT);
            boolean matchesCourse=query.isEmpty() || normalizedName.equals(query);
            if(matchesCourse) matches.add(entry);
        }
        return matches;
    }

    private List<ActivityFeed.Entry> cachedActivities() {
        if(activityFeed==null) return java.util.Collections.emptyList();
        return activityTimeline==null ? activityFeed.entries : activityTimeline.cachedEntries();
    }

    private void openActivityFilters() { feedFilterController.open(activityCourseFilter,activityTypeFilter); }

    private void applyActivityFilter(String course,int type) {
        activityCourseFilter=course;
        activityTypeFilter=type;
        bindFeed();
        if(feedScroll!=null) feedScroll.scrollTo(0,0);
    }
    private int visibleActivityCount() { return activityFeed==null?0:Math.min(feedVisibleLimit,activityFeed.entries.size()); }
    private final java.util.Map<String,LessonReport> reports=new java.util.LinkedHashMap<>();
    private final java.util.Set<String> attendanceLoading=new java.util.HashSet<>();
    private ActivityFeed.Entry selectedActivity;
    private LessonReport selectedReport;
    private JSONObject historyPresentation,historySummary;
    private String activityError,historyError;
    private boolean loadingActivities,loadingReport,loadingHistory,loadingMore;
    private String waitingActivityReport;
    private String pageError;
    private ScrollView contentScroll;
    private boolean resetFeedScroll;
    private int dynamicView=FEED,activityRevision,historyRevision,historyPage,reportSerial;
    private final java.util.Map<String,Integer> reportTickets=new java.util.HashMap<>();
    private long activityUpdated;
    private JSONObject readerPresentation() { return dynamicView==HISTORY_READER?historyPresentation:presentation; }
    private int readerIndex() { return dynamicView==HISTORY_READER?historyPage:page; }
    private String time(long millis) { return millis>0?android.text.format.DateFormat.format("MM月dd日 HH:mm",millis).toString():"未提供"; }
    private void showFeed() {
        if(dynamicCredentialLookup!=null) dynamicCredentialLookup.set(true); pendingLiveReportId=null;
        dynamicView=FEED; historyRevision++; loadingHistory=false; render();
        if(user!=null&&activityFeed==null&&!loadingActivities) loadActivities();
    }
    private void dynamicsPage() {
        if(dynamicView==LIVE_READER||dynamicView==HISTORY_READER) {
            backLink(dynamicView==HISTORY_READER?"返回课堂详情":"返回动态",() -> { if(dynamicView==HISTORY_READER) { dynamicView=DETAIL; render(); } else showFeed(); }); readerPage(); return;
        }
        if(dynamicView==DETAIL&&selectedActivity!=null) { activityDetailPage(); return; }
        heading("YOUR CLASSROOM JOURNAL","课堂动态","回顾最近的课堂，把上课与签到记录留在一起。");
        if(user==null) { emptyCard("登录后查看课堂动态","扫码连接账号，查看最近上课、签到与课件。","扫码登录",this::openLogin); return; }
        LinearLayout section=row(); section.addView(text("最近课堂",18,INK,true),new LinearLayout.LayoutParams(0,-2,1));
        feedRefresh=text("刷新动态",12,GREEN,true); feedRefresh.setGravity(Gravity.CENTER); feedRefresh.setPadding(dp(14),dp(12),0,dp(12)); feedRefresh.setMinHeight(dp(44)); feedRefresh.setOnClickListener(v -> loadActivities()); section.addView(feedRefresh); body.addView(section); gap(body,12);
        LinearLayout feedTools=row();
        feedFilter=button("筛选动态",false,this::openActivityFilters);
        feedFilter.setMinimumHeight(dp(44));
        feedTools.addView(feedFilter,new LinearLayout.LayoutParams(0,-2,1));
        feedBatchToggle=button(batchSelectMode?"退出多选":"批量导出",false,this::toggleBatchSelectMode);
        feedBatchToggle.setMinimumHeight(dp(44));
        feedBatchToggle.setTag("feed-batch-toggle");
        LinearLayout.LayoutParams batchToggleLp=lp(112,-2); batchToggleLp.leftMargin=dp(10);
        feedTools.addView(feedBatchToggle,batchToggleLp);
        body.addView(feedTools,lp(-1,-2)); gap(body,10);
        feedBatchBar=compactCard();
        feedBatchBar.setTag("feed-batch-bar");
        LinearLayout batchTop=row();
        feedBatchCount=text("已选 0 节课堂",13,INK,true);
        batchTop.addView(feedBatchCount,new LinearLayout.LayoutParams(0,-2,1));
        feedBatchMore=button("加载更多",false,this::loadMoreActivities);
        feedBatchMore.setMinimumHeight(dp(38));
        feedBatchMore.setTextSize(12);
        feedBatchMore.setPadding(dp(10),0,dp(10),0);
        feedBatchMore.setTag("feed-batch-more");
        batchTop.addView(feedBatchMore,lp(88,38));
        feedBatchAll=button("全选本页",false,this::toggleSelectAllFeedLessons);
        feedBatchAll.setMinimumHeight(dp(38));
        feedBatchAll.setTextSize(12);
        feedBatchAll.setPadding(dp(10),0,dp(10),0);
        feedBatchAll.setTag("feed-batch-all");
        LinearLayout.LayoutParams batchAllLp=lp(88,38); batchAllLp.leftMargin=dp(8);
        batchTop.addView(feedBatchAll,batchAllLp);
        feedBatchBar.addView(batchTop); gap(feedBatchBar,10);
        feedBatchStart=button("开始批量导出",true,this::openBatchExportOptions);
        feedBatchStart.setMinimumHeight(dp(44));
        feedBatchStart.setTag("feed-batch-start");
        feedBatchBar.addView(feedBatchStart,lp(-1,-2));
        LinearLayout.LayoutParams batchBarLp=lp(-1,-2); batchBarLp.bottomMargin=dp(12);
        body.addView(feedBatchBar,batchBarLp);
        feedScroll=contentScroll; feedBody=body; feedAccount=accountEpoch; feedCards.clear();
        feedScroll.setFocusableInTouchMode(true); feedScroll.setDescendantFocusability(ViewGroup.FOCUS_BEFORE_DESCENDANTS); feedScroll.requestFocus();
        feedWarning=column(); feedEmpty=column(); feedRows=column(); body.addView(feedWarning); body.addView(feedEmpty); body.addView(feedRows);
        feedPageError=text("",12,0xffa35445,false); body.addView(feedPageError); gap(body,14);
        feedMore=button("加载更多动态",false,this::loadMoreActivities); body.addView(feedMore); gap(body,18);
        feedEnd=text("",11,MUTED,false); body.addView(feedEnd); gap(body,14); feedUpdated=text("",10,MUTED,false); feedUpdated.setGravity(Gravity.CENTER); body.addView(feedUpdated); bindFeed();
    }
    private ScrollView feedScroll;
    private LinearLayout feedBody,feedRows,feedWarning,feedEmpty,feedBatchBar;
    private TextView feedRefresh,feedPageError,feedEnd,feedUpdated,feedBatchCount;
    private Button feedMore,feedFilter,feedBatchToggle,feedBatchMore,feedBatchAll,feedBatchStart;
    private boolean batchSelectMode;
    private final java.util.LinkedHashSet<String> batchSelectedLessons=new java.util.LinkedHashSet<>();
    private int feedAccount=-1;
    private final java.util.Map<String,FeedViewRenderer.FeedCard> feedCards=new java.util.LinkedHashMap<>();
    private String feedKey(ActivityFeed.Entry entry) { return entry.lessonId().isEmpty()?ActivityFeed.label(entry.raw,"id",entry.raw.toString()):"lesson:"+entry.lessonId(); }
    private void clearFeedViews() {
        feedScroll=null; feedBody=null; feedRows=null; feedWarning=null; feedEmpty=null; feedBatchBar=null; feedBatchCount=null; feedBatchToggle=null; feedBatchMore=null; feedBatchAll=null; feedBatchStart=null; feedCards.clear(); feedAccount=-1;
    }
    private void setLabel(TextView view,String value) { if(!view.getText().toString().equals(value)) view.setText(value); }
    private void bindFeed() {
        if(feedRows==null) return;
        setLabel(feedRefresh,loadingActivities?"刷新中…":"刷新动态");
        feedWarning.removeAllViews();
        if(activityError!=null) {
            LinearLayout warning=card(); warning.addView(text(activityFeed==null?"动态加载失败":"刷新未完成",15,INK,true)); gap(warning,8); warning.addView(text(activityError,12,MUTED,false)); gap(warning,16); warning.addView(button("重新刷新",false,this::loadActivities)); feedWarning.addView(warning,lp(-1,-2)); gap(feedWarning,12);
        }
        String filterLabel=activityTypeFilter==5?"作业":activityTypeFilter==14?"课堂":"全部类型";
        if(!activityCourseFilter.isEmpty()) filterLabel+=" · "+activityCourseFilter;
        setLabel(feedFilter,hasActivityFilter()?"筛选动态 · "+filterLabel:"筛选动态");
        List<ActivityFeed.Entry> displayed=displayedActivities();
        if(feedBatchToggle!=null) setLabel(feedBatchToggle,batchSelectMode?"退出多选":"批量导出");
        if(feedBatchBar!=null) {
            feedBatchBar.setVisibility(batchSelectMode?View.VISIBLE:View.GONE);
            if(batchSelectMode) {
                int selectable=0,selectedVisible=0;
                for(ActivityFeed.Entry item:displayed) if(!item.lessonId().isEmpty()) { selectable++; if(batchSelectedLessons.contains(item.lessonId())) selectedVisible++; }
                setLabel(feedBatchCount,"已选 "+batchSelectedLessons.size()+" 节课堂");
                boolean allSelected=selectable>0&&selectedVisible==selectable;
                setLabel(feedBatchAll,allSelected?"取消全选":"全选本页");
                feedBatchAll.setEnabled(selectable>0);
                feedBatchStart.setEnabled(!batchSelectedLessons.isEmpty());
            }
        }
        feedEmpty.removeAllViews();
        if(hasActivityFilter()&&activityFeed!=null&&displayed.isEmpty()) {
            LinearLayout empty=card();
            empty.addView(text("本机暂无符合条件的动态",16,INK,true));
            gap(empty,8);
            empty.addView(text("可修改筛选条件，或加载更多动态。",12,MUTED,false));
            feedEmpty.addView(empty,lp(-1,-2)); gap(feedEmpty,12);
        } else if(activityFeed==null||activityFeed.entries.isEmpty()) {
            if(activityFeed!=null||activityError==null) {
                LinearLayout empty=card(); empty.addView(text(activityFeed==null?(loadingActivities?"正在同步最近课堂":"查看你的课堂足迹"):"最近还没有课堂动态",17,INK,true)); gap(empty,10); empty.addView(text("刷新后可查看最新的课堂记录。",12,MUTED,false));
                if(!loadingActivities) { gap(empty,18); empty.addView(button("刷新动态",false,this::loadActivities)); }
                feedEmpty.addView(empty,lp(-1,-2)); gap(feedEmpty,12);
            }
        }
        java.util.Set<String> keys=new java.util.LinkedHashSet<>(); int position=0;
        for(ActivityFeed.Entry entry:displayed) {
            String key=feedKey(entry); keys.add(key); FeedViewRenderer.FeedCard card=feedCards.get(key);
            if(card==null) { card=new FeedViewRenderer.FeedCard(feedCardHost,entry); feedCards.put(key,card); } else card.bind(entry);
            if(feedRows.indexOfChild(card.view)!=position) {
                if(card.view.getParent()==feedRows) feedRows.removeView(card.view);
                LinearLayout.LayoutParams params=lp(-1,-2); params.bottomMargin=dp(8); feedRows.addView(card.view,position,params);
            }
            position++;
        }
        for(String key:new ArrayList<>(feedCards.keySet())) if(!keys.contains(key)) { feedRows.removeView(feedCards.remove(key).view); }
        boolean more=activityFeed!=null&&((!hasActivityFilter()&&visibleActivityCount()<activityFeed.entries.size())||activityFeed.hasMore()); feedMore.setVisibility(more?View.VISIBLE:View.GONE); feedMore.setEnabled(!loadingMore&&!loadingActivities); setLabel(feedMore,loadingMore?"正在加载…":pageError==null?"加载更多动态":"重试加载更多");
        if(feedBatchMore!=null) { feedBatchMore.setEnabled(more&&!loadingMore&&!loadingActivities); setLabel(feedBatchMore,loadingMore?"加载中…":more?"加载更多":"已全加载"); }
        feedPageError.setVisibility(pageError==null?View.GONE:View.VISIBLE); setLabel(feedPageError,pageError==null?"":"加载更多失败："+pageError);
        boolean ended=activityFeed!=null&&!activityFeed.entries.isEmpty()&&!more; feedEnd.setVisibility(ended?View.VISIBLE:View.GONE);
        if(ended) setLabel(feedEnd,activityFeed.endReached?(hasActivityFilter()?"已筛选全部本机记录":"已加载全部动态"):activityFeed.stalled?"分页位置未更新，请刷新后重试":"服务未提供后续分页位置");
        feedUpdated.setVisibility(activityUpdated>0?View.VISIBLE:View.GONE);
        if(activityUpdated>0) setLabel(feedUpdated,"已显示 "+displayed.size()+" 条 · 更新于 "+android.text.format.DateFormat.format("HH:mm",activityUpdated));
    }
    private FeedStore activityStore;
    private final ExecutorService feedIo=Executors.newSingleThreadExecutor();
    private FeedStore.Session activitySession;
    private String activityScope="";
    private boolean activityCacheLoaded,activityCacheWarning;
    private FeedTimeline activityTimeline;
    private final java.util.Map<String,Long> reportAt=new java.util.HashMap<>(),deckAt=new java.util.HashMap<>();
    private final java.util.Map<String,JSONObject> historyDecks=new java.util.HashMap<>();
    private final Runnable saveActivityCache=this::flushActivityCache;
    private void bindActivityCache(RainApi owner) {
        String scope=owner.host()+"|"+user.optString("user_id");
        if(!scope.equals(activityScope)) { if(!activityScope.isEmpty()) { activityFeed=null; activityTimeline=null; reports.clear(); reportAt.clear(); historyDecks.clear(); deckAt.clear(); batchSelectMode=false; batchSelectedLessons.clear(); clearFeedViews(); } activityScope=scope; activitySession=activityStore.session(owner.host(),user.optString("user_id")); activityCacheLoaded=false; activityCacheWarning=false; }
    }
    private void persistActivities() { ui.removeCallbacks(saveActivityCache); ui.postDelayed(saveActivityCache,250); }
    private void flushActivityCache() {
        ui.removeCallbacks(saveActivityCache); if(user==null||activityFeed==null||activitySession==null||feedIo.isShutdown()) return;
        ActivitySnapshot snapshot=new ActivitySnapshot(activityTimeline==null?new FeedTimeline(activityFeed):activityTimeline,reports,reportAt,historyDecks,deckAt); FeedStore.Session session=activitySession; int account=accountEpoch;
        feedIo.execute(() -> { try { session.write(snapshot.encode()); } catch(Exception e) { ui.post(() -> { if(!isDestroyed()&&account==accountEpoch&&!activityCacheWarning) { activityCacheWarning=true; toast("动态缓存暂无法保存，本次仍可正常查看"); } }); } });
    }
    private void acceptReport(String id,LessonReport report) {
        LessonReport previous=reports.get(id);
        if(previous!=null&&previous.detail!=null&&report.detail!=null) try { if(!FeedStore.canonical(previous.detail).equals(FeedStore.canonical(report.detail))) invalidateDecks(id); } catch(Exception ignored) {}
        reports.put(id,report); if(report.detailError==null&&report.detail!=null) reportAt.put(id,System.currentTimeMillis()); persistActivities();
    }
    private boolean reportFresh(String id) { return ActivitySnapshot.fresh(reports.get(id),reportAt.getOrDefault(id,0L),System.currentTimeMillis()); }
    private void fetchNeededReports() {
        if(activityFeed==null) return; long now=System.currentTimeMillis();
        for(ActivityFeed.Entry entry:activityFeed.entries.subList(0,visibleActivityCount())) {
            String id=entry.lessonId(); if(id.isEmpty()||reportFresh(id)) continue;
            LessonReport record=reports.get(id); long age=now-reportAt.getOrDefault(id,0L);
            if(record!=null&&record.detail!=null&&record.detailError==null&&age>=0&&age<ActivitySnapshot.ACTIVE_TTL) continue;
            loadAttendance(id);
        }
    }
    private void compareActivityHead(FeedTimeline previous,org.json.JSONArray rows) {
        if(previous==null) return;
        java.util.Map<String,ActivityFeed.Entry> old=new java.util.HashMap<>(); for(ActivityFeed.Entry e:previous.visible.entries) old.put(ActivityFeed.key(e),e); for(ActivityFeed tail:previous.deferred) for(ActivityFeed.Entry e:tail.entries) old.putIfAbsent(ActivityFeed.key(e),e);
        for(int i=0;i<rows.length();i++) {
            JSONObject raw=rows.optJSONObject(i); if(raw==null) continue; ActivityFeed.Entry fresh=new ActivityFeed.Entry(raw),before=old.get(ActivityFeed.key(fresh));
            if(before!=null&&!fresh.lessonId().isEmpty()) try { if(!FeedStore.canonical(before.raw).equals(FeedStore.canonical(raw))) invalidateActivityReport(fresh.lessonId()); } catch(Exception ignored) {}
        }
    }
    private void invalidateActivityReport(String id) {
        reports.remove(id); reportAt.remove(id); reportTickets.remove(id); attendanceLoading.remove(id); invalidateDecks(id);
        if(selectedActivity!=null&&id.equals(selectedActivity.lessonId())) { loadingReport=false; waitingActivityReport=null; }
    }
    private void invalidateDecks(String id) { for(String key:new ArrayList<>(historyDecks.keySet())) if(key.startsWith(id+"|")) { historyDecks.remove(key); deckAt.remove(key); }
    }
    private void pruneActivityCache() {
        if(activityTimeline==null) return; java.util.Set<String> lessons=new java.util.HashSet<>();
        for(ActivityFeed.Entry entry:activityTimeline.visible.entries) if(!entry.lessonId().isEmpty()) lessons.add(entry.lessonId());
        for(ActivityFeed segment:activityTimeline.deferred) for(ActivityFeed.Entry entry:segment.entries) if(!entry.lessonId().isEmpty()) lessons.add(entry.lessonId());
        for(String id:new ArrayList<>(reports.keySet())) if(!lessons.contains(id)) invalidateActivityReport(id);
        for(String key:new ArrayList<>(historyDecks.keySet())) { int split=key.indexOf('|'); if(split<0||!lessons.contains(key.substring(0,split))) { historyDecks.remove(key); deckAt.remove(key); } }
    }
    private void fetchActivityHead(RainApi owner,int revision) {
        workBackground(owner::activities,rows -> {
            if(revision!=activityRevision||owner!=api) return;
            FeedTimeline previous=activityTimeline; if(previous==null&&activityFeed!=null) previous=new FeedTimeline(activityFeed);
            compareActivityHead(previous,rows); activityTimeline=previous==null?new FeedTimeline(ActivityFeed.from(rows)):previous.refresh(rows); activityFeed=activityTimeline.visible;
            loadingActivities=false; activityUpdated=System.currentTimeMillis();
            if(selectedActivity!=null) for(ActivityFeed.Entry entry:activityFeed.entries) if(ActivityFeed.key(entry).equals(ActivityFeed.key(selectedActivity))) { selectedActivity=entry; break; }
            pruneActivityCache(); persistActivities(); if(tab==1&&dynamicView==FEED) render(); fetchNeededReports();
        },e -> { if(revision!=activityRevision||owner!=api) return; loadingActivities=false; activityError=error(e); if(tab==1&&dynamicView==FEED) render(); else toast("动态刷新失败："+activityError); });
    }
    private void loadActivities() {
        if(user==null||api==null||api.isClosed()) { openLogin(); return; } if(loadingActivities) return;
        int revision=++activityRevision; feedVisibleLimit=10; loadingMore=false; pageError=null; resetFeedScroll=true;
        loadingActivities=true; activityError=null; RainApi owner=api; bindActivityCache(owner); if(tab==1&&dynamicView==FEED) render();
        if(activityCacheLoaded) { fetchActivityHead(owner,revision); return; }
        FeedStore.Session session=activitySession;
        work(() -> { JSONObject data=session.read(); return data==null?null:ActivitySnapshot.decode(data); },snapshot -> {
            if(revision!=activityRevision||owner!=api) return; activityCacheLoaded=true;
            if(snapshot!=null) {
                if(activityFeed==null) { activityTimeline=snapshot.timeline; activityFeed=activityTimeline.visible; }
                for(String id:snapshot.reports.keySet()) if(!reports.containsKey(id)) { reports.put(id,snapshot.reports.get(id)); reportAt.put(id,snapshot.reportAt.getOrDefault(id,0L)); }
                for(String key:snapshot.decks.keySet()) if(!historyDecks.containsKey(key)) { historyDecks.put(key,snapshot.decks.get(key)); deckAt.put(key,snapshot.deckAt.getOrDefault(key,0L)); }
                if(tab==1&&dynamicView==FEED) render();
            }
            fetchActivityHead(owner,revision);
        },e -> { if(revision!=activityRevision||owner!=api) return; activityCacheLoaded=true; fetchActivityHead(owner,revision); });
    }
    private void loadMoreActivities() {
        if(user==null||api==null||api.isClosed()) { openLogin(); return; }
        if(loadingMore||loadingActivities||activityFeed==null) return;
        if(!hasActivityFilter()&&visibleActivityCount()<activityFeed.entries.size()) { feedVisibleLimit=Integer.MAX_VALUE; pageError=null; render(); fetchNeededReports(); return; }
        if(!activityFeed.hasMore()) return;
        feedVisibleLimit=Integer.MAX_VALUE;
        ActivityFeed previous=activityFeed; FeedTimeline timeline=activityTimeline==null?new FeedTimeline(previous):activityTimeline; int revision=activityRevision; RainApi owner=api;
        loadingMore=true; pageError=null; if(tab==1&&dynamicView==FEED) render();
        workBackground(() -> timeline.append(owner.activities(previous.nextCursor)),next -> {
            if(revision!=activityRevision||activityFeed!=previous) return;
            loadingMore=false; activityTimeline=next; activityFeed=next.visible; persistActivities(); if(tab==1&&dynamicView==FEED) render(); fetchNeededReports();
        },e -> { if(revision!=activityRevision||activityFeed!=previous) return; loadingMore=false; pageError=error(e); if(tab==1&&dynamicView==FEED) render(); });
    }
    private void loadAttendance(String id) {
        if(attendanceLoading.contains(id)||(loadingReport&&selectedActivity!=null&&id.equals(selectedActivity.lessonId()))) return;
        attendanceLoading.add(id); int ticket=++reportSerial; reportTickets.put(id,ticket); RainApi owner=api; LessonReport cached=reports.get(id); long age=System.currentTimeMillis()-reportAt.getOrDefault(id,0L);
        workBackground(() -> {
            JSONObject detail=cached!=null&&cached.detail!=null&&cached.detailError==null&&age>=0&&age<ActivitySnapshot.ACTIVE_TTL?cached.detail:owner.lessonDetail(id),info=cached==null?null:cached.info; String infoError=cached==null?null:cached.infoError;
            LessonReport candidate=new LessonReport(id,info,detail,infoError,null);
            if(info==null||!candidate.ended()) try { info=owner.lessonInfo(id); infoError=null; } catch(Exception e) { infoError=error(e); }
            return new LessonReport(id,info,detail,infoError,null);
        },report -> {
            if(api!=owner||!Integer.valueOf(ticket).equals(reportTickets.get(id))) return; reportTickets.remove(id); attendanceLoading.remove(id); acceptReport(id,report);
            updateSelectedActivityReport(id);
        },e -> { if(api!=owner||!Integer.valueOf(ticket).equals(reportTickets.get(id))) return; reportTickets.remove(id); attendanceLoading.remove(id); LessonReport old=reports.get(id); reports.put(id,new LessonReport(id,old==null?null:old.info,old==null?null:old.detail,old==null?null:old.infoError,error(e))); updateSelectedActivityReport(id); });
    }
    private void updateSelectedActivityReport(String id) {
        if(selectedActivity!=null&&id.equals(selectedActivity.lessonId())) { selectedReport=reports.get(id); if(id.equals(waitingActivityReport)) { waitingActivityReport=null; loadingReport=false; } if(tab==1&&dynamicView==DETAIL) render(); }
        if(tab==1&&dynamicView==FEED) render();
        if(id.equals(pendingLiveReportId)&&tab==1&&dynamicView==DETAIL&&selectedActivity!=null&&id.equals(selectedActivity.lessonId())&&!loadingReport) { pendingLiveReportId=null; if(liveActivityEntry(selectedActivity)!=null) openActivity(selectedActivity); }
    }
    private CourseCatalog.Entry liveActivityEntry(ActivityFeed.Entry entry) {
        if(catalog!=null) for(CourseCatalog.Entry course:catalog.entries(false)) if(course.live!=null&&entry.lessonId().equals(course.live.optString("lessonId"))) return course;
        LessonReport report=reports.get(entry.lessonId()); if((api!=null&&entry.lessonId().equals(api.lesson())&&(report==null||!report.ended()))||(report!=null&&report.info!=null&&report.infoError==null&&report.start()>0&&report.start()<=System.currentTimeMillis()&&!report.ended())) try { return new CourseCatalog.Entry(RainApi.object("course_name",entry.course()),RainApi.object("lessonId",entry.lessonId())); } catch(Exception ignored) {}
        return null;
    }
    private void openActivity(ActivityFeed.Entry entry) {
        if(user==null||api==null||api.isClosed()) { openLogin(); return; }
        if(entry.lessonId().isEmpty()) { toast("当前只支持课堂记录的课程信息和课件"); return; }
        if(accountOperationBlocked()) { toast("请先完成当前任务"); return; }
        if(dynamicCredentialLookup!=null) dynamicCredentialLookup.set(true);
        selectedActivity=entry; selectedReport=reports.get(entry.lessonId()); historyPresentation=null; historySummary=null; historyError=null; int revision=++historyRevision; loadingHistory=false; dynamicView=DETAIL;
        CourseCatalog.Entry live=liveActivityEntry(entry);
        if(live==null) { pendingLiveReportId=entry.lessonId(); loadActivityReport(false); return; }
        pendingLiveReportId=null;
        RainApi owner=api;
        if(entry.lessonId().equals(owner.lesson())) { showLiveClass(live,false); if(presentation==null) connectClass(); return; }
        java.util.concurrent.atomic.AtomicBoolean cancelled=new java.util.concurrent.atomic.AtomicBoolean(); dynamicCredentialLookup=cancelled; render();
        work(() -> owner.restoreLesson(entry.lessonId(),cancelled::get),restored -> {
            if(cancelled.get()||revision!=historyRevision||selectedActivity!=entry||api!=owner) return;
            dynamicCredentialLookup=null; if(restored) showLiveClass(live,true); else loadActivityReport(false);
        },e -> { if(!cancelled.get()&&revision==historyRevision&&selectedActivity==entry&&api==owner) { dynamicCredentialLookup=null; loadActivityReport(false); } });
    }
    private void loadActivityReport(boolean refresh) {
        if(selectedActivity==null) return; final String id=selectedActivity.lessonId();
        if(attendanceLoading.contains(id)) { waitingActivityReport=id; loadingReport=true; if(tab==1&&dynamicView==DETAIL) render(); return; }
        waitingActivityReport=null; final RainApi owner=api;
        LessonReport cached=selectedReport; long fetchedAt=reportAt.getOrDefault(id,0L); if(!refresh&&reportFresh(id)) { loadingReport=false; if(tab==1&&dynamicView==DETAIL) render(); return; } loadingReport=true; int ticket=++reportSerial; reportTickets.put(id,ticket); attendanceLoading.add(id); if(tab==1&&dynamicView==DETAIL) render();
        work(() -> {
            JSONObject info=cached==null?null:cached.info,detail=cached==null?null:cached.detail; String infoError=null,detailError=null;
            try { info=owner.lessonInfo(id); } catch(Exception e) { infoError=error(e); }
            if(!refresh&&cached!=null&&cached.detail!=null&&cached.detailError==null&&System.currentTimeMillis()>=fetchedAt&&System.currentTimeMillis()-fetchedAt<ActivitySnapshot.ACTIVE_TTL) detail=cached.detail;
            else try { detail=owner.lessonDetail(id); } catch(Exception e) { detailError=error(e); }
            return new LessonReport(id,info,detail,infoError,detailError);
        },report -> {
            if(api!=owner||!Integer.valueOf(ticket).equals(reportTickets.get(id))) return; reportTickets.remove(id); attendanceLoading.remove(id); acceptReport(id,report);
            if(selectedActivity!=null&&id.equals(selectedActivity.lessonId())) { loadingReport=false; selectedReport=report; }
            updateSelectedActivityReport(id);
        },e -> { if(api!=owner||!Integer.valueOf(ticket).equals(reportTickets.get(id))) return; reportTickets.remove(id); attendanceLoading.remove(id);
            if(selectedActivity!=null&&id.equals(selectedActivity.lessonId())) { loadingReport=false; waitingActivityReport=null; if(tab==1&&dynamicView==DETAIL) { toast(error(e)); render(); } } });
    }
    private void activityDetailPage() {
        FeedViewRenderer.renderDetailPage(feedDetailHost,body,selectedActivity,selectedReport,loadingReport,loadingHistory,historySummary,historyError);
    }
    private void openHistoryExercises() { historyExerciseController.open(selectedActivity,selectedReport,historyRevision); }
    private void loadHistoryPresentation(JSONObject summary) { loadHistoryPresentation(summary,false); }
    private void loadHistoryPresentation(JSONObject summary,boolean refresh) {
        if(selectedActivity==null||loadingHistory) return; RainApi owner=api; String id=selectedActivity.lessonId(),key=id+"|"+summary.optString("presentationId",""); int revision=++historyRevision; historySummary=summary; historyError=null;
        long age=System.currentTimeMillis()-deckAt.getOrDefault(key,0L); if(!refresh&&historyDecks.containsKey(key)&&age>=0&&age<ActivitySnapshot.DECK_TTL) { historyPresentation=historyDecks.get(key); historyPage=0; dynamicView=HISTORY_READER; render(); return; }
        loadingHistory=true;
        if(tab==1) render();
        workBackground(() -> owner.originalPresentation(id,summary.optString("presentationId","")),p -> {
            if(revision!=historyRevision||selectedActivity==null||!id.equals(selectedActivity.lessonId())) return; loadingHistory=false; if(p.optString("title","").isEmpty()) { try { p.put("title",ActivityFeed.label(summary,"title","课堂课件")); } catch(Exception ignored) {} } historyPresentation=p; historyDecks.put(key,p); deckAt.put(key,System.currentTimeMillis()); persistActivities(); historyPage=0; dynamicView=HISTORY_READER; if(tab==1) render();
        },e -> { if(revision!=historyRevision) return; loadingHistory=false; historyError=error(e); if(tab==1) render(); });
    }
    private void readerPage() { slideReaderController.renderReaderPage(body); }
    private void updateQuizEntry() { if(quizEntry!=null) quizEntry.setText(lessonQuiz==null||lessonQuiz.all().isEmpty()?"课堂答题":"课堂答题（"+lessonQuiz.all().size()+"）"); }
    private LessonQuiz ensureQuiz() {
        if(api==null||api.lesson()==null) return null;
        if(lessonQuiz==null||!api.lesson().equals(lessonQuiz.lesson)) { closeQuiz(); lessonQuiz=new LessonQuiz(api.lesson(),System::currentTimeMillis,android.os.SystemClock::elapsedRealtime); }
        return lessonQuiz;
    }
    private java.util.function.Consumer<List<Uri>> pendingQuizImages;
    private static final int PICK_QUIZ_IMAGES=3971;
    private void pickQuizImages(java.util.function.Consumer<List<Uri>> done){pendingQuizImages=done;Intent pick=new Intent(Intent.ACTION_OPEN_DOCUMENT);pick.setType("image/*");pick.addCategory(Intent.CATEGORY_OPENABLE);pick.putExtra(Intent.EXTRA_ALLOW_MULTIPLE,true);pick.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);try{startActivityForResult(pick,PICK_QUIZ_IMAGES);}catch(Exception e){pendingQuizImages=null;toast("未找到系统图片选择器");}}
    private boolean autoSubmitKeepAliveActive() {
        if(isDestroyed()||isFinishing()||joining||classroomFinished||api==null||api.isClosed()||api.lesson()==null) return false;
        if(!backgroundAutoSubmits.isEmpty()) return true;
        return new AiSettings(this).preview().autoSubmit;
    }
    private void updateAutoSubmitKeepAlive(String detail) {
        if(autoSubmitKeepAliveActive()) {
            String text=detail!=null&&!detail.isEmpty()?detail:(!backgroundAutoSubmits.isEmpty()?"有 "+backgroundAutoSubmits.size()+" 道题目正在等待自动提交":connection);
            AutoSubmitKeepAliveService.start(this,"课堂自动提交守护中",text);
        } else {
            AutoSubmitKeepAliveService.stop(this);
        }
    }
    private void cancelBackgroundAutoSubmits() { for(Runnable r:backgroundAutoSubmits.values()) ui.removeCallbacks(r); backgroundAutoSubmits.clear(); AutoSubmitKeepAliveService.releaseWakeLock(); }
    private void scheduleBackgroundAutoSubmit(LessonQuiz quiz) {
        if(quiz==null||api==null||api.isClosed()||isDestroyed()||isFinishing()) return;
        if(foreground&&quizDialog!=null&&quizDialog.showing()) return;
        AiSettings.Preview ai=new AiSettings(this).preview();
        if(!ai.autoSubmit) return;
        RainApi owner=api; int epoch=accountEpoch;
        long maxDelayMs=-1L;
        String latestNotice=null;
        for(LessonQuiz.Question q:quiz.all()){
            if(!q.opened||q.submitted||q.sending||q.imageBusy||quiz.expired(q)||q.autoSubmitCancelledRound==q.round||!quiz.canPrepare(q)) continue;
            String key=q.id+"|"+q.round;
            if(backgroundAutoSubmits.containsKey(key)) continue;
            long delayMs=AiSettings.computeAutoSubmitDelayMs(ai.autoSubmitMode,ai.autoSubmitSeconds,ai.autoSubmitPercent,q.limitMs,quiz.remainingMs(q));
            long sec=(delayMs+999)/1000;
            latestNotice=sec>0?"题目已开放，将在 "+sec+" 秒后自动提交":"题目已开放，正在自动提交";
            if(foreground) toast(latestNotice);
            maxDelayMs=Math.max(maxDelayMs,delayMs);
            Runnable task=()->{
                backgroundAutoSubmits.remove(key);
                if(isDestroyed()||isFinishing()||api!=owner||owner.isClosed()||epoch!=accountEpoch||lessonQuiz!=quiz) { if(backgroundAutoSubmits.isEmpty()) AutoSubmitKeepAliveService.releaseWakeLock(); return; }
                if(foreground&&quizDialog!=null&&quizDialog.showing()) { if(backgroundAutoSubmits.isEmpty()) AutoSubmitKeepAliveService.releaseWakeLock(); return; }
                if(!q.opened||q.submitted||q.sending||q.imageBusy||quiz.expired(q)||q.autoSubmitCancelledRound==q.round) { if(backgroundAutoSubmits.isEmpty()) AutoSubmitKeepAliveService.releaseWakeLock(); return; }
                try{
                    LessonQuiz.Submission sub=quiz.prepare(q);
                    quiz.begin(sub);
                    workers.execute(()->{
                        String failure=null;
                        try{ owner.submitAnswer(sub); }catch(Exception ex){ failure=error(ex); }
                        String err=failure;
                        ui.post(()->{
                            quiz.complete(sub,err);
                            String statusMsg=err==null?"已自动提交课堂答案":"自动提交失败："+err;
                            if(backgroundAutoSubmits.isEmpty()) AutoSubmitKeepAliveService.releaseWakeLock();
                            if(!isDestroyed()&&epoch==accountEpoch&&lessonQuiz==quiz){
                                updateQuizEntry();
                                if(quizDialog!=null) quizDialog.changed();
                                if(foreground) toast(statusMsg);
                                updateAutoSubmitKeepAlive(statusMsg);
                            }
                        });
                    });
                }catch(Exception ignored){ if(backgroundAutoSubmits.isEmpty()) AutoSubmitKeepAliveService.releaseWakeLock(); }
            };
            backgroundAutoSubmits.put(key,task);
            ui.postDelayed(task,delayMs);
        }
        if(maxDelayMs>=0) {
            AutoSubmitKeepAliveService.startWithWakeLock(this,"课堂自动提交守护中",latestNotice,maxDelayMs);
            updateClassroomRetry();
        }
    }
    private void closeQuiz() { cancelBackgroundAutoSubmits(); AutoSubmitKeepAliveService.stop(this); pendingQuizImages=null; if(quizDialog!=null) quizDialog.close(); quizDialog=null; }
    private void openClassroomQuiz() {
        if(!hasLesson()) { toast("请先进入课堂"); return; } if(quizDialog!=null&&quizDialog.showing()) return; cancelBackgroundAutoSubmits();
        RainApi owner=api; int epoch=accountEpoch; LessonQuiz quiz=ensureQuiz(); if(quiz==null) return;
        try { if(presentation!=null) quiz.deck(presentation.optString("id"),presentation); } catch(Exception e) { toast(error(e)); }
        if(quiz.all().isEmpty()){toast("当前课堂未收到任何题目");return;}
        String initial=""; JSONArray slides=presentation==null?null:presentation.optJSONArray("slides"); JSONObject slide=slides==null?null:slides.optJSONObject(page); if(slide!=null) initial=LessonQuiz.id(slide.optJSONObject("problem"),"problemId");
        quizDialog=new ClassroomQuizDialog(this,owner,quiz,workers,()->!isDestroyed()&&!isFinishing()&&api==owner&&!owner.isClosed()&&accountEpoch==epoch&&lessonQuiz==quiz&&quiz.lesson.equals(owner.lesson())); quizDialog.setAiFactory(this::createAiClient);quizDialog.setImagePicker(this::pickQuizImages); quizDialog.setOtherAccounts(new MultiAccountAnswers(accounts,prefs.getInt("service",0),AccountStore.key(prefs.getInt("service",0),user.optString("user_id")),this::createSavedAccountClient)); quizDialog.show(initial);
    }
    private boolean classroomRetryEligible() { return !isDestroyed()&&!isFinishing()&&!joining&&!classroomFinished&&api!=null&&!api.isClosed()&&api.lesson()!=null&&((foreground&&tab==1&&dynamicView==LIVE_READER)||autoSubmitKeepAliveActive()); }
    private void stopClassroomRetry() { ui.removeCallbacks(classroomRetry); classroomRetryScheduled=false; }
    private void updateClassroomRetry() { if(!classroomRetryEligible()) { stopClassroomRetry(); return; } if(!classroomRetryScheduled) { classroomRetryScheduled=true; ui.postDelayed(classroomRetry,5000); } }
    private final Runnable classroomRetry=()-> { classroomRetryScheduled=false; if(!classroomRetryEligible()) return; if(!locationSubmitting&&!api.isClassroomConnected()&&!api.isClassroomConnecting()) connectClass(); updateClassroomRetry(); };
    protected AiClient createAiClient(AiConfig config,String userAgent) { return new AiClient(config,userAgent); }
    private void openAiSettings() { if(aiSettingsDialog!=null) aiSettingsDialog.close(); aiSettingsDialog=new AiSettingsDialog(this,new AiSettings(this),workers,()->{ if(!isDestroyed()) { updateClassroomRetry(); updateAutoSubmitKeepAlive(null); if(tab==2) render(); } }); aiSettingsDialog.show(); }
    private void connectClass() {
        if(api==null||api.isClosed()||api.lesson()==null||api.isClassroomConnecting()||classroomFinished) return; RainApi a=api; int epoch=accountEpoch,lesson=lessonEpoch,attempt=++classroomConnectionRevision;
        connection="正在连接课堂…"; if(connectionLabel!=null&&tab==1&&dynamicView==LIVE_READER) connectionLabel.setText(connection);
        try { a.connect(e -> ui.post(() -> {
            if(isDestroyed()||epoch!=accountEpoch||api!=a||lesson!=lessonEpoch||attempt!=classroomConnectionRevision||joining) return;
            String op=e.optString("op");
            LessonQuiz quiz=ensureQuiz(); if(quiz!=null) { boolean changed=quiz.ingest(e); updateQuizEntry(); if(quizDialog!=null) quizDialog.changed(); if(changed&&(!foreground||quizDialog==null||!quizDialog.showing())){ scheduleBackgroundAutoSubmit(quiz); if(op.equals("unlockproblem")&&backgroundAutoSubmits.isEmpty()&&foreground) toast("老师已开放课堂题目，可在课堂答题中作答"); } }
            if(op.equals("connection")) { String state=e.optString("state"); connection=state.equals("credentials-expired")?"课堂凭证已失效，请返回首页重新进入":state.equals("connected")?"●  课堂已连接":state.equals("closed")?"连接已断开，将每 5 秒重试":"连接失败，将每 5 秒重试"; }
            else connection=e.optBoolean("finished")?"本次课堂已结束 · 课件仍可阅读":"●  课堂已连接 · 实时更新中";
            if(e.optBoolean("finished")) classroomFinished=true; updateClassroomRetry(); updateAutoSubmitKeepAlive(connection);
            if(connectionLabel!=null&&tab==1&&dynamicView==LIVE_READER) connectionLabel.setText(connection);
            String id=e.optString("presentationId");
            if(!id.isEmpty()&&(presentation==null||!id.equals(presentation.optString("id"))||op.equals("showpresentation"))) fetchPresentation(false);
            else if(presentation!=null&&e.has("slide")&&prefs.getBoolean("follow",true)&&tab==1&&dynamicView==LIVE_READER) showPage(e.optInt("slide",1)-1,false);
            if(op.equals("locationcheckinext")) { cancelLocationFlow(); toast("老师已开启位置签到，可在课堂签到卡片确认签到"); }
            if(op.equals("locationcheckinend")||e.optBoolean("finished")) { cancelLocationFlow(); if(op.equals("locationcheckinend")) toast("本轮位置签到已结束"); }
        })); updateClassroomRetry(); } catch(Exception e) { connection=error(e); if(connectionLabel!=null&&tab==1&&dynamicView==LIVE_READER) connectionLabel.setText(connection); updateClassroomRetry(); }
    }
    private void fetchPresentation(boolean notify) {
        if(!hasLesson()) { toast("请先签到进入课堂"); return; }
        if(fetchingPpt||joining) return; RainApi a=api; String lesson=a.lesson(); final int revision=lessonEpoch; fetchingPpt=true;
        work(a::fetchPresentation,p -> {
            if(revision!=lessonEpoch) return; fetchingPpt=false; if(!lesson.equals(a.lesson())) return;
            if(!p.optString("id").equals(a.presentation())) { fetchPresentation(false); return; }
            boolean changed=presentation==null||!presentation.optString("id").equals(p.optString("id")); presentation=p; LessonQuiz quiz=ensureQuiz(); if(quiz!=null) quiz.deck(p.optString("id"),p); if(quizDialog!=null) quizDialog.changed(); bitmaps.evictAll(); if(slideReaderController!=null) slideReaderController.clearPrefetching();
            if(changed&&prefs.getBoolean("follow",true)) page=a.livePage()-1;
            if(tab==1&&dynamicView==LIVE_READER) render(); if(notify) toast("课件已刷新");
        },e -> { if(revision!=lessonEpoch) return; fetchingPpt=false; if(notify) toast(error(e)); else { connection=error(e); if(connectionLabel!=null&&tab==1&&dynamicView==LIVE_READER) connectionLabel.setText(connection); } });
    }
    private void showPage(int target,boolean manual) { slideReaderController.showPage(target,manual); }
    private void fullscreen() { slideReaderController.openFullscreen(); }
    private void swipePage(int direction) { slideReaderController.swipePage(direction); }
    private String accountInitial() { String name=user==null?"雨":user.optString("name","同学"); return name.isEmpty()?"同":name.substring(0,1); }
    private void accountSection(String title) { body.addView(text(title,16,INK,true)); gap(body,8); }
    private void addAccountCard(LinearLayout card) { body.addView(card,lp(-1,-2)); gap(body,12); }
    private void accountPage() {
        heading("YOUR OWN LEARNING SPACE","我的","账号与应用设置");
        LinearLayout profile=compactCard(),top=row(); TextView avatar=text(user==null?"雨":accountInitial(),18,GREEN,true); avatar.setGravity(Gravity.CENTER); avatar.setBackground(bg(PALE,14,0)); top.addView(avatar,lp(40,40));
        LinearLayout info=column(); info.setPadding(dp(12),0,0,0); info.addView(text(user==null?"尚未登录":user.optString("name","同学"),18,INK,true)); gap(info,4); TextView school=text(user==null?"连接你的雨课堂账号":user.optString("school","雨课堂账号"),11,MUTED,false); school.setSingleLine(true); school.setEllipsize(android.text.TextUtils.TruncateAt.END); info.addView(school); top.addView(info,new LinearLayout.LayoutParams(0,-2,1)); profile.addView(top); gap(profile,12);
        LinearLayout actions=row(); actions.addView(button(user==null?"登录账号":"退出当前账号",user==null,user==null?this::openLogin:this::logout),new LinearLayout.LayoutParams(0,dp(44),1)); LinearLayout.LayoutParams accountParams=new LinearLayout.LayoutParams(0,dp(44),1); accountParams.leftMargin=dp(10); actions.addView(button("账号管理",false,this::openAccountManager),accountParams); profile.addView(actions); addAccountCard(profile);
        accountSection("请求设置");
        LinearLayout ua=compactCard(),uaRow=row(); uaRow.addView(text("User-Agent",14,INK,true),new LinearLayout.LayoutParams(0,-2,1)); TextView editUa=accountAction("修改",this::userAgentSettings); editUa.setContentDescription("修改 User-Agent"); uaRow.addView(editUa,lp(104,44)); ua.addView(uaRow); addAccountCard(ua);
        if(user!=null) { LinearLayout management=compactCard(),line=row(); line.addView(text("Cookie 管理",14,INK,true),new LinearLayout.LayoutParams(0,-2,1)); line.addView(accountAction("管理 Cookie",this::openCookieSettings),lp(104,44)); management.addView(line); addAccountCard(management); }
        else { LinearLayout cookieLogin=compactCard(),line=row(); line.addView(text("使用 Cookie",14,INK,true),new LinearLayout.LayoutParams(0,-2,1)); line.addView(accountAction("Cookie 登录",this::openCookieLogin),lp(104,44)); cookieLogin.addView(line); addAccountCard(cookieLogin); }
        LinearLayout checkinCard=compactCard(),checkinRow=row(); checkinRow.addView(text("签到与入课",14,INK,true),new LinearLayout.LayoutParams(0,-2,1)); TextView editCheckin=accountAction("设置",this::openCheckinSettings); editCheckin.setContentDescription("签到与入课设置"); checkinRow.addView(editCheckin,lp(104,44)); checkinCard.addView(checkinRow); addAccountCard(checkinCard);
        SyncSettings sync=syncSettings();if(sync!=null&&sync.available()){LinearLayout syncCard=compactCard(),syncRow=row();syncRow.addView(text("同步请求",14,INK,true),new LinearLayout.LayoutParams(0,-2,1));syncRow.addView(accountAction("同步设置",this::openSyncSettings),lp(104,44));syncCard.addView(syncRow);addAccountCard(syncCard);}
        LinearLayout downloadCard=compactCard(),downloadRow=row(); downloadRow.addView(text("保存设置",14,INK,true),new LinearLayout.LayoutParams(0,-2,1)); TextView editDownload=accountAction("设置保存",this::openDownloadSettings); editDownload.setContentDescription("保存设置"); downloadRow.addView(editDownload,lp(104,44)); downloadCard.addView(downloadRow); addAccountCard(downloadCard);
        accountSection("高级服务");
        LinearLayout aiCard=compactCard(),aiRow=row(),aiNames=column(); aiNames.addView(text("AI 答题",14,INK,true)); gap(aiNames,4); TextView aiSummary=text(new AiSettings(this).preview().accountStatus(),11,MUTED,false); aiSummary.setSingleLine(true); aiSummary.setEllipsize(android.text.TextUtils.TruncateAt.END); aiNames.addView(aiSummary); aiRow.addView(aiNames,new LinearLayout.LayoutParams(0,-2,1)); aiRow.addView(accountAction("配置 AI",this::openAiSettings),lp(104,44)); aiCard.addView(aiRow); addAccountCard(aiCard);
        LinearLayout taskCard=compactCard(),taskRow=row(),taskNames=column(); taskNames.addView(text("定时签到",14,INK,true)); gap(taskNames,4); TextView taskSummary=text(new YktTasks.Settings(this).configured()?"已配置":"未配置",11,MUTED,false); taskSummary.setSingleLine(true); taskSummary.setEllipsize(android.text.TextUtils.TruncateAt.END); taskNames.addView(taskSummary); taskRow.addView(taskNames,new LinearLayout.LayoutParams(0,-2,1)); taskRow.addView(accountAction("管理任务",this::openTaskSettings),lp(104,44)); taskCard.addView(taskRow); addAccountCard(taskCard);
        accountSection("使用小提示"); LinearLayout guide=compactCard(); guideRow(guide,"01","连接账号","支持二维码、账号密码、短信及 Cookie 登录"); guideRow(guide,"02","确认签到与入课","点击查看课堂以签到入课或使用课堂ID/扫码签到入课"); guideRow(guide,"03","AI答题","配置AI答题的API接口与Key，随后可在答题时使用AI辅助分析"); guideRow(guide,"04","保存课件","支持图片版 PPTX、图片 ZIP、单页保存及动态页批量导出"); addAccountCard(guide);
        accountSection("关于应用"); LinearLayout about=compactCard(),aboutRow=row(); aboutRow.addView(text("作者 FirmPluvia",13,INK,true),new LinearLayout.LayoutParams(0,-2,1)); aboutRow.addView(accountAction("项目主页",() -> openWeb(PROJECT_URL)),lp(88,44)); about.addView(aboutRow); addAccountCard(about);
        TextView foot=text("雨课堂助手 "+BuildConfig.VERSION_NAME,10,MUTED,false); foot.setGravity(Gravity.CENTER); body.addView(foot);
    }
    private void openTaskSettings() { taskController.openTaskSettings(); }

    private SyncSettings syncSettings(){if(user==null)return null;int service=prefs.getInt("service",0);return new SyncSettings(this,accounts,service,AccountStore.key(service,user.optString("user_id")));}
    private void openSyncSettings() { settingsController.openSyncSettings(); }
    private boolean accountOperationBlocked() { return scanningLesson||resolvingLessonScan||switchingAccount||batchCheckin!=null||locationSyncJob!=null||joining||checkingCredentials||downloading||pendingFormat!=null||checkingLocation||locationSubmitting; }
    private RainApi createSavedAccountClient(AccountStore.Account account) throws Exception {
        AccountStore.Account latest=accounts.get(account.key); if(latest==null) throw new RainApi.Failure("该账号已移除，请重新选择",409); LoginCookies.Memory cookies=new LoginCookies.Memory(); cookies.write(latest.cookies); return configureApi(createLoginClient(latest.service,cookies));
    }
    private TextView accountAction(String label,Runnable action) { return UiKit.accountAction(this,label,action); }
    private void openAccountManager() { accountManagerController.openAccountManager(); }
    private void beginAddAccount() { accountManagerController.beginAddAccount(); }
    private void maybeRestoreAddedAccount() { accountManagerController.maybeRestoreAddedAccount(() -> loginDialog==null&&cookieDialog==null); }
    private void switchSavedAccount(String key) { accountManagerController.switchSavedAccount(key); }
    private void startOtherCheckins(String id,List<AccountStore.Account> selected) { accountManagerController.startOtherCheckins(id,selected); }
    private void openCookieSettings() { authController.openCookieSettings(); }
    private void openCookieLogin() { authController.openCookieLogin(); }
    private void userAgentSettings() { settingsController.openUserAgentSettings(); }
    private void openCheckinSettings() { settingsController.openCheckinSettings(); }
    protected PrivilegeCheckinStatus.Snapshot fetchPrivilegeCheckinStatus() throws Exception { return PrivilegeCheckinStatus.fetch(); }
    private void checkPrivilegeStatusOnStartup() {
        if(!CheckinSettings.privileged(prefs)) return;
        loadPrivilegeCheckinStatus(true,true,null);
    }
    private void loadPrivilegeCheckinStatus(boolean force,boolean alertIfUnavailable,java.util.function.Consumer<PrivilegeCheckinStatus.Snapshot> onResult) {
        PrivilegeCheckinStatus.Snapshot existing=PrivilegeCheckinStatus.cached();
        if(!force&&existing!=null&&existing.isFresh(System.currentTimeMillis())) {
            if(onResult!=null) onResult.accept(existing);
            return;
        }
        workers.execute(() -> {
            PrivilegeCheckinStatus.Snapshot snap;
            try { snap=fetchPrivilegeCheckinStatus(); } catch(Exception ignored) { snap=PrivilegeCheckinStatus.errorSnapshot(); }
            if(snap==null) snap=PrivilegeCheckinStatus.errorSnapshot();
            final PrivilegeCheckinStatus.Snapshot result=snap;
            ui.post(() -> {
                if(isDestroyed()||isFinishing()) return;
                boolean wasPrivileged=CheckinSettings.privileged(prefs);
                if(result.isTask1Unavailable()&&wasPrivileged) {
                    CheckinSettings.setPrivileged(prefs,false);
                    if(api!=null&&!api.isClosed()) api.setCheckinSource(CheckinSettings.effectiveSource(prefs));
                }
                if(onResult!=null) onResult.accept(result);
                if(alertIfUnavailable&&wasPrivileged&&result.isTask1Unavailable()) {
                    showPrivilegeUnavailableAlert();
                }
            });
        });
    }
    private void showPrivilegeUnavailableAlert() {
        toast(PrivilegeCheckinStatus.UNAVAILABLE_ALERT);
        UiKit.Sheet sheet=createSheet(PrivilegeCheckinStatus.UNAVAILABLE_ALERT,"特权入口一当前不可用，已自动关闭特权签到。",false);
        sheet.panel.addView(button("前往签到设置",true,() -> { sheet.dialog.dismiss(); openCheckinSettings(); }));
        gap(sheet.panel,8);
        sheet.panel.addView(button("知道了",false,() -> sheet.dialog.dismiss()));
        showSheet(sheet);
    }
    private void openDownloadSettings() { settingsController.openDownloadSettings(); }
    private void guideRow(LinearLayout parent,String number,String title,String description) { if(parent.getChildCount()>0) gap(parent,12); LinearLayout r=row(); r.setGravity(Gravity.TOP); r.addView(pill(number,GREEN,PALE)); LinearLayout details=column(); details.setPadding(dp(12),0,0,0); details.addView(text(title,13,INK,true)); gap(details,4); details.addView(text(description,11,MUTED,false)); r.addView(details,new LinearLayout.LayoutParams(0,-2,1)); parent.addView(r); }
    private void logout() {
        if(user==null) return;
        UiKit.Sheet sheet=createSheet("退出当前账号？","退出后需重新登录，Cookie 将清除，课堂凭证和已下载课件会保留。");
        LinearLayout account=card(); account.addView(text(user.optString("name","当前账号"),18,INK,true)); gap(account,8); account.addView(text(RainApi.SERVICES[prefs.getInt("service",0)],12,MUTED,false)); sheet.panel.addView(account); gap(sheet.panel,22);
        Button confirm=button("退出登录",true,() -> { sheet.dialog.dismiss(); resetAccount(); }); confirm.setBackground(bg(0xff9b5048,12,0)); sheet.panel.addView(confirm);  showSheet(sheet);
    }
    private void retire(RainApi client) {
        if(client==null) return; client.cancel();
        if(!workers.isShutdown()) workers.execute(client::close);
    }
    private void resetAccount() { resetAccount(true); }
    private void resetAccount(boolean explicitLogout) {
        scanningLesson=false; resolvingLessonScan=false; scanOwner=null;
        if(accountManagerController!=null) accountManagerController.cancelBatchCheckin();
        if(dynamicCredentialLookup!=null) dynamicCredentialLookup.set(true);
        if(explicitLogout) { if(accountManagerController!=null) accountManagerController.clearAddingAccountFrom(); else addingAccountFrom=null; cookieSettings.clear(); try { if(user!=null) accounts.remove(AccountStore.key(prefs.getInt("service",0),user.optString("user_id"))); } catch(Exception e) { toast("无法移除保存账号，请在账号管理中重试"); } accounts.active(""); }
        if(cancelEntryLookup!=null) cancelEntryLookup.run();
        // Invalidate callbacks and persisted authentication before waiting for any background cleanup.
        if(aiSettingsDialog!=null) { aiSettingsDialog.close(); aiSettingsDialog=null; } stopClassroomRetry(); classroomFinished=false; classroomConnectionRevision++; closeQuiz(); lessonQuiz=null; accountEpoch++; loginEpoch++; lessonEpoch++; entryRevision++; checkingCredentials=false; busyCount=0;
        RainApi previous=api; api=null; vault.clear(); lessonCache.revoke(); activityStore.revoke(); feedIo.execute(activityStore::purgeRevoked); ui.removeCallbacks(saveActivityCache); activitySession=null; activityScope=""; activityCacheLoaded=false; activityTimeline=null; waitingActivityReport=null; reportAt.clear(); deckAt.clear(); historyDecks.clear(); clearFeedViews();
        user=null; presentation=null; catalog=null; selectedCourse=null; if(courseDetailController!=null) courseDetailController.clear(); activityFeed=null; activityCourseFilter=""; activityTypeFilter=0; feedVisibleLimit=10; selectedActivity=null; selectedReport=null; historyPresentation=null; historySummary=null; reports.clear(); attendanceLoading.clear(); activityRevision++; reportTickets.clear(); historyRevision++; activityUpdated=0; activityError=null; historyError=null; dynamicView=FEED; loadingActivities=false; loadingReport=false; loadingHistory=false; loadingMore=false; pageError=null; activeDownload=null; courseError=null; courseUpdated=0; currentCourse=""; connection="等待课堂连接";
        fetchingPpt=false; joining=false; loadingCourses=false; locationSubmitting=false; downloading=false; onlyLive=false; page=0; tab=0;
        batchSelectMode=false; batchSelectedLessons.clear(); if(exportController!=null) exportController.cancelAndReset();
        bitmaps.evictAll(); if(slideReaderController!=null) slideReaderController.clearPrefetching();
        cancelLocationFlow();
        for(Dialog dialog:new ArrayList<>(dialogs)) if(dialog.isShowing()) dialog.dismiss(); dialogs.clear();
        if(slideReaderController!=null) slideReaderController.resetViews();
        retire(previous);
        try { api=configureApi(new RainApi(prefs.getInt("service",0),vault.session())); } catch(Exception e) { toast("已退出，请重新打开登录窗口"); }
        render(); showLoading(); if(explicitLogout) toast("已退出登录"); showPendingUpdate();
    }
    private boolean startupSessionRestored;
    private void restoreStartupSession() {
        if(startupSessionRestored||isFinishing()) return;
        startupSessionRestored=true;
        if(api!=null&&api.hasCookies()&&user==null) { RainApi a=api; work(a::profile,p -> { rememberAccount(p,a); user=p; render(); loadCourses(); if(tab==1&&dynamicView==FEED) loadActivities(); if(a.storageWarning()!=null) toast(a.storageWarning()); },e -> toast("会话恢复失败："+error(e))); }
    }
    private void openWeb(String url) {
        if(url==null||url.isEmpty()) { toast("链接暂未配置"); return; }
        try { startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse(url)).addCategory(Intent.CATEGORY_BROWSABLE)); } catch(Exception e) { toast("无法打开链接，请安装浏览器后重试"); }
    }

    private UpdateInfo pendingUpdate;
    private Dialog updateDialog;
    private boolean checkingUpdate,exitingForUpdate;
    protected UpdateChecker createUpdateChecker() { return new UpdateChecker(); }
    protected void checkForUpdates(boolean manual) { updateController.checkForUpdates(manual); }
    private void showPendingUpdate() { updateController.showPendingUpdate(); }
    private UiKit.Sheet createSheet(String title,String description) { return UiKit.createSheet(this,title,description,false); }
    private UiKit.Sheet createSheet(String title,String description,boolean centered) { return UiKit.createSheet(this,title,description,centered); }
    private void showSheet(UiKit.Sheet sheet) { showUiSheet(sheet); }
    private void openLogin() { authController.openLogin(); }
    protected Dialog showHumanVerification(RainApi client,HumanVerification.Callback callback) {
        if(humanVerificationDialog!=null) humanVerificationDialog.dismiss();
        humanVerificationDialog=HumanVerification.show(this,client.host(),UserAgent.current(prefs),callback);
        return humanVerificationDialog;
    }
    private android.widget.EditText loginField(String hint,boolean secret) { return UiKit.loginField(this,hint,secret); }
    private void openAccountLogin(boolean smsFirst) { authController.openAccountLogin(smsFirst); }

    private RainApi configureApi(RainApi client) { client.configure(lessonCache.session()); client.setUserAgent(UserAgent.current(prefs)); client.setDeviceInfo(UserAgent.deviceBrand(),UserAgent.deviceVersion()); client.setCheckinSource(CheckinSettings.effectiveSource(prefs)); return client; }
    protected RainApi createLoginClient(int service,RainApi.CookieStorage storage) throws Exception { return new RainApi(service,storage); }

    private void rememberAccount(JSONObject profile,RainApi client) throws Exception {
        String key=accounts.remember(prefs.getInt("service",0),profile,client.cookieSnapshot()); client.promoteSession(accounts.mirror(vault.session(),key)); client.rememberLogin(); accounts.active(key); if(accountManagerController!=null) accountManagerController.clearAddingAccountFrom(); else addingAccountFrom=null;
    }
    private void loginSuccess(JSONObject profile,RainApi a) { try { a.rememberLogin(); rememberAccount(profile,a); } catch(Exception e) { retire(a); toast(error(e)); return; } api=a; user=profile; loginEpoch++; if(loginDialog!=null) loginDialog.dismiss(); tab=0; catalog=null; selectedCourse=null; if(courseDetailController!=null) courseDetailController.clear(); onlyLive=false; courseError=null; courseUpdated=0; render(); loadCourses(); if(a.storageWarning()!=null) toast(a.storageWarning()); else toast("登录成功，欢迎回来"); }
    private boolean checkingLocation;
    private Dialog locationDialog;
    private MultiAccountLocations locationSyncJob;
    private void stopLocationSync() { if(locationController!=null) locationController.stopLocationSync(); }
    private void cancelLocationFlow() { if(locationController!=null) locationController.cancelLocationFlow(); }
    private void checkLocation() { locationController.checkLocation(); }
    private SingleImageFile pendingImage;
    private Object activeDownload;
    private String currentDownloadFolderName() {
        JSONObject p=readerPresentation();
        String deckTitle=p==null?"":p.optString("title","").trim();
        String course=dynamicView==HISTORY_READER&&selectedActivity!=null?selectedActivity.course():currentCourse==null?"":currentCourse.trim();
        if(!course.isEmpty()&&!deckTitle.isEmpty()&&!deckTitle.contains(course)) return course+"-"+deckTitle;
        if(!deckTitle.isEmpty()) return deckTitle;
        if(!course.isEmpty()) return course;
        return "雨课堂课件";
    }
    private void downloadOptions() { exportController.openPresentationDownloadOptions(readerPresentation(),currentDownloadFolderName()); }
    private void imageOptions() {
        if(slideImage==null||slideImage.getDrawable()==null) { toast("图片加载中，请稍候"); return; }
        exportController.openImageSaveOptions(readerPresentation(),readerIndex());
    }
    private void toggleBatchSelectMode() {
        batchSelectMode=!batchSelectMode;
        if(!batchSelectMode) batchSelectedLessons.clear();
        bindFeed();
    }
    private void toggleSelectAllFeedLessons() {
        List<ActivityFeed.Entry> displayed=displayedActivities();
        List<String> ids=new ArrayList<>();
        for(ActivityFeed.Entry item:displayed) if(!item.lessonId().isEmpty()) ids.add(item.lessonId());
        if(ids.isEmpty()) return;
        boolean allSelected=true;
        for(String id:ids) if(!batchSelectedLessons.contains(id)) { allSelected=false; break; }
        if(allSelected) batchSelectedLessons.removeAll(ids);
        else batchSelectedLessons.addAll(ids);
        bindFeed();
    }
    private List<BatchSlideExporter.LessonItem> selectedBatchLessons() {
        List<BatchSlideExporter.LessonItem> items=new ArrayList<>();
        if(activityFeed==null||batchSelectedLessons.isEmpty()) return items;
        java.util.Set<String> seen=new java.util.HashSet<>();
        for(ActivityFeed.Entry entry:activityFeed.entries) {
            String id=entry.lessonId();
            if(!id.isEmpty()&&batchSelectedLessons.contains(id)&&seen.add(id)) items.add(BatchSlideExporter.LessonItem.from(entry));
        }
        return items;
    }
    private void openBatchExportOptions() { exportController.openBatchExportOptions(selectedBatchLessons()); }
    @Override protected void onActivityResult(int request,int result,Intent data) {
        super.onActivityResult(request,result,data);
        if(request==PICK_QUIZ_IMAGES){java.util.function.Consumer<List<Uri>> done=pendingQuizImages;pendingQuizImages=null;if(done!=null&&result==RESULT_OK&&data!=null){java.util.LinkedHashSet<Uri> unique=new java.util.LinkedHashSet<>();if(data.getData()!=null)unique.add(data.getData());if(data.getClipData()!=null)for(int i=0;i<data.getClipData().getItemCount()&&unique.size()<=AnswerImage.MAX_COUNT;i++)unique.add(data.getClipData().getItemAt(i).getUri());done.accept(new ArrayList<>(unique));}return;}
        if(request==PICK_DOWNLOAD_DIR) { settingsController.handleDownloadDirResult(result,data); return; }
        if(request==PICK_BATCH_DIR) { exportController.handleBatchDirResult(result,data); return; }
        if(request==PICK_SINGLE_IMAGE_DIR) { exportController.handleSingleImagesDirResult(result,data); return; }
        if(request==SCAN_LESSON) { scannedLessonResult(result,data); return; }
        if(request==SAVE_IMAGE) { exportController.handleSaveImageResult(result,data); return; }
        if(request==SAVE) { exportController.handleSaveResult(result,data); }
    }

    @Override public void onBackPressed() { if(exitingForUpdate) return; if(pendingUpdate!=null&&pendingUpdate.required(BuildConfig.VERSION_CODE)) { showPendingUpdate(); return; } if(checkingCredentials&&cancelEntryLookup!=null) { cancelEntryLookup.run(); return; } if(tab==1&&dynamicView==HISTORY_READER) { dynamicView=DETAIL; render(); } else if(tab==1&&dynamicView!=FEED) showFeed(); else if(tab==1&&batchSelectMode) { batchSelectMode=false; batchSelectedLessons.clear(); bindFeed(); } else if(tab==0&&selectedCourse!=null) { selectedCourse=null; if(courseDetailController!=null) courseDetailController.clear(); render(); } else if(tab!=0) { tab=0; render(); } else super.onBackPressed(); }
    @Override protected void onStart() { super.onStart(); foreground=true; if(quizDialog!=null&&quizDialog.showing()) cancelBackgroundAutoSubmits(); updateClassroomRetry(); updateAutoSubmitKeepAlive(null); if(quizDialog!=null) quizDialog.foreground(true); checkForUpdates(false); }
    @Override protected void onStop() { foreground=false; stopLocationSync(); if(quizDialog!=null) quizDialog.foreground(false); if(lessonQuiz!=null) scheduleBackgroundAutoSubmit(lessonQuiz); updateClassroomRetry(); updateAutoSubmitKeepAlive(null); flushActivityCache(); super.onStop(); }
    @Override protected void onDestroy() { if(aiSettingsDialog!=null) aiSettingsDialog.close(); foreground=false; stopClassroomRetry(); classroomConnectionRevision++; closeQuiz(); lessonQuiz=null; if(accountManagerController!=null) accountManagerController.cancelBatchCheckin(); if(dynamicCredentialLookup!=null) dynamicCredentialLookup.set(true); if(humanVerificationDialog!=null) humanVerificationDialog.dismiss(); if(authController!=null) authController.closeAll(); if(updateController!=null) updateController.close(); if(cancelEntryLookup!=null) cancelEntryLookup.run(); flushActivityCache(); feedIo.shutdown(); loginEpoch++; accountEpoch++; cancelLocationFlow(); if(fullDialog!=null) fullDialog.dismiss(); if(exportController!=null) exportController.cancelAndReset(); if(api!=null) api.cancel(); if(slideReaderController!=null) slideReaderController.clearPrefetching(); ioPools.shutdownNow(); ui.removeCallbacksAndMessages(null); super.onDestroy(); }
    private static View Icon(android.content.Context c,int kind,int color) { return new UiKit.StrokeIcon(c,kind,color); }
}
