package com.ykt.assistant;

import android.app.Activity;
import android.app.Dialog;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.os.Handler;
import android.util.LruCache;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import org.json.JSONArray;
import org.json.JSONObject;
import java.util.Collections;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.RejectedExecutionException;

/**
 * Manages live and historical slide deck reading, adjacent-page preloading,
 * thumbnail strip scrolling, and full-screen zoomable slide viewing.
 */
final class SlideReaderController {
    interface Host {
        Activity activity();
        SharedPreferences prefs();
        Handler ui();
        ExecutorService realtimePool();
        ExecutorService backgroundPool();
        LruCache<String,Bitmap> bitmaps();
        RainApi api();
        int accountEpoch();
        int tab();
        boolean isHistoricalReader();
        boolean hasLesson();
        String courseName();
        String connectionText();
        String historyError();
        JSONObject readerPresentation();
        int readerIndex();
        void setReaderIndex(boolean historical,int index);
        int nextImageEpoch();
        int currentImageEpoch();
        void syncReaderViews(ImageView slideImage,TextView slideNumber,LinearLayout thumbStrip,CheckBox follow,TextView connectionLabel,Button quizEntry);
        void syncFullScreenViews(Dialog fullDialog,ZoomImageView fullImage);
        void addCard(LinearLayout card);
        void addEmptyCard(String title,String subtitle,String actionLabel,Runnable action);
        void onGoToCourses();
        void onConnectClass();
        void onRefreshDeck(boolean historical);
        void onOpenDownloadOptions();
        void onOpenImageOptions();
        void onOpenClassroomQuiz();
        void onUpdateQuizEntry();
        void onCheckLocation();
        void addSyncControlsIfAvailable(LinearLayout body);
        void toast(String message);
        String error(Exception e);
    }

    private final Host host;
    private final Set<String> prefetchingSlides=Collections.newSetFromMap(new ConcurrentHashMap<>());
    private ImageView slideImage;
    private TextView slideNumber;
    private LinearLayout thumbStrip;
    private HorizontalScrollView thumbScroll;
    private CheckBox follow;
    private Dialog fullDialog;
    private ZoomImageView fullImage;

    SlideReaderController(Host host) {
        this.host=host;
    }

    static String slideCacheKey(JSONObject deck,int index) {
        return deck.optString("id")+":"+deck.optString("version")+":"+index;
    }

    void clearPrefetching() {
        prefetchingSlides.clear();
    }

    void resetViews() {
        if(fullDialog!=null) fullDialog.dismiss();
        fullDialog=null;
        fullImage=null;
        slideImage=null;
        slideNumber=null;
        thumbStrip=null;
        thumbScroll=null;
        follow=null;
        prefetchingSlides.clear();
        host.syncFullScreenViews(null,null);
        host.syncReaderViews(null,null,null,null,null,null);
    }

    void renderReaderPage(LinearLayout body) {
        Activity a=host.activity();
        boolean historical=host.isHistoricalReader();
        JSONObject shown=host.readerPresentation();
        body.addView(UiKit.text(a,"课堂课件",24,UiKit.INK,true));
        String course=host.courseName();
        if(course!=null&&!course.trim().isEmpty()) {
            UiKit.gap(a,body,6);
            body.addView(UiKit.text(a,course,13,UiKit.MUTED,false));
        }
        UiKit.gap(a,body,16);
        if(!historical&&!host.hasLesson()) {
            host.addEmptyCard("下一页知识，等你开启","先选择正在上课的课程，确认签到入课。","查看我的课堂",host::onGoToCourses);
            return;
        }
        TextView connectionLabel=null;
        if(!historical) {
            LinearLayout connect=UiKit.row(a);
            connectionLabel=UiKit.text(a,host.connectionText(),11,UiKit.MUTED,false);
            connect.addView(connectionLabel,new LinearLayout.LayoutParams(0,-2,1));
            TextView reconnect=UiKit.text(a,"重新连接",12,UiKit.GREEN,true);
            reconnect.setPadding(UiKit.dp(a,12),UiKit.dp(a,12),0,UiKit.dp(a,12));
            reconnect.setMinHeight(UiKit.dp(a,44));
            reconnect.setOnClickListener(v -> host.onConnectClass());
            connect.addView(reconnect);
            body.addView(connect);
            UiKit.gap(a,body,8);
        }

        LinearLayout reader=UiKit.card(a);
        reader.addView(UiKit.text(a,shown==null?"等待老师展示课件":shown.optString("title","未命名课件"),18,UiKit.INK,true));
        UiKit.gap(a,reader,16);

        LinearLayout opts=UiKit.row(a);
        follow=null;
        if(!historical) {
            follow=new CheckBox(a);
            follow.setText("跟随教师翻页");
            follow.setTextSize(12);
            follow.setTextColor(UiKit.MUTED);
            follow.setButtonTintList(ColorStateList.valueOf(UiKit.GREEN));
            follow.setChecked(host.prefs().getBoolean("follow",true));
            follow.setPadding(0,0,0,0);
            follow.setMinHeight(UiKit.dp(a,44));
            follow.setOnCheckedChangeListener((b,value) -> {
                host.prefs().edit().putBoolean("follow",value).apply();
                RainApi api=host.api();
                if(value&&api!=null) {
                    if(api.isClassroomConnected()) showPage(api.livePage()-1,false);
                    else host.onConnectClass();
                }
            });
            opts.addView(follow,new LinearLayout.LayoutParams(0,UiKit.dp(a,44),1));
        } else {
            TextView count=UiKit.text(a,shown==null?"原版课件":shown.optJSONArray("slides").length()+" 页 · 原版课件",11,UiKit.MUTED,false);
            opts.addView(count,new LinearLayout.LayoutParams(0,-2,1));
        }
        TextView refresh=UiKit.text(a,"刷新课件",12,UiKit.GREEN,true);
        refresh.setGravity(Gravity.CENTER);
        refresh.setMinHeight(UiKit.dp(a,44));
        refresh.setPadding(UiKit.dp(a,12),0,0,0);
        refresh.setOnClickListener(v -> host.onRefreshDeck(historical));
        opts.addView(refresh);
        reader.addView(opts);
        UiKit.gap(a,reader,8);

        FrameLayout imageFrame=new FrameLayout(a);
        imageFrame.setBackground(UiKit.bg(a,UiKit.PALE,12,0));
        slideImage=new ImageView(a);
        slideImage.setScaleType(ImageView.ScaleType.FIT_CENTER);
        slideImage.setContentDescription("课件页面，点击全屏查看");
        imageFrame.addView(slideImage,new FrameLayout.LayoutParams(-1,-1));
        int available=Math.min(a.getResources().getDisplayMetrics().widthPixels,UiKit.dp(a,720))-UiKit.dp(a,80);
        reader.addView(imageFrame,UiKit.lp(a,-1,Math.max(130,Math.round(available/a.getResources().getDisplayMetrics().density*9/16))));
        slideImage.setOnClickListener(v -> openFullscreen());
        slideImage.setOnLongClickListener(v -> { host.onOpenImageOptions(); return true; });
        if(shown==null) {
            TextView waiting=UiKit.text(a,"正在等待课件\n请确认老师已开始展示",12,UiKit.MUTED,false);
            waiting.setGravity(Gravity.CENTER);
            imageFrame.addView(waiting,new FrameLayout.LayoutParams(-1,-1));
        }

        UiKit.gap(a,reader,16);
        LinearLayout controls=UiKit.row(a);
        Button prev=UiKit.button(a,"上一页",false,() -> showPage(host.readerIndex()-1,true));
        Button next=UiKit.button(a,"下一页",false,() -> showPage(host.readerIndex()+1,true));
        controls.addView(prev,UiKit.lp(a,78,42));
        slideNumber=UiKit.text(a,"0 / 0",13,UiKit.MUTED,true);
        slideNumber.setGravity(Gravity.CENTER);
        controls.addView(slideNumber,new LinearLayout.LayoutParams(0,UiKit.dp(a,42),1));
        controls.addView(next,UiKit.lp(a,78,42));
        reader.addView(controls);
        UiKit.gap(a,reader,16);

        thumbScroll=new HorizontalScrollView(a);
        thumbScroll.setHorizontalScrollBarEnabled(false);
        thumbStrip=UiKit.row(a);
        thumbScroll.addView(thumbStrip);
        reader.addView(thumbScroll,UiKit.lp(a,-1,42));
        UiKit.gap(a,reader,18);
        UiKit.gap(a,reader,16);
        reader.addView(UiKit.button(a,"下载课件",true,host::onOpenDownloadOptions));
        host.addCard(reader);

        Button quizEntry=null;
        if(!historical) {
            quizEntry=UiKit.button(a,"课堂答题",true,host::onOpenClassroomQuiz);
        }
        host.syncReaderViews(slideImage,slideNumber,thumbStrip,follow,connectionLabel,quizEntry);

        if(shown!=null) showPage(host.readerIndex(),false);
        if(historical) {
            String err=host.historyError();
            if(err!=null) body.addView(UiKit.text(a,err,12,0xffa35445,false));
            return;
        }
        body.addView(quizEntry);
        host.onUpdateQuizEntry();
        UiKit.gap(a,body,10);
        body.addView(UiKit.button(a,"查看位置签到状态",false,host::onCheckLocation));
        UiKit.gap(a,body,16);
        host.addSyncControlsIfAvailable(body);
    }

    void showPage(int target,boolean manual) {
        Activity a=host.activity();
        JSONObject displayed=host.readerPresentation();
        JSONArray slides=displayed==null?null:displayed.optJSONArray("slides");
        if(slides==null||slides.length()==0) return;
        boolean historical=host.isHistoricalReader();
        int index=Math.max(0,Math.min(target,slides.length()-1));
        host.setReaderIndex(historical,index);
        if(manual&&!historical) {
            host.prefs().edit().putBoolean("follow",false).apply();
            if(follow!=null) follow.setChecked(false);
        }
        if(slideNumber!=null) slideNumber.setText(a.getString(R.string.page_number,index+1,slides.length()));
        if(thumbStrip!=null) {
            thumbStrip.removeAllViews();
            for(int i=0;i<slides.length();i++) {
                final int destination=i;
                TextView t=UiKit.text(a,String.valueOf(i+1),12,i==index?UiKit.WHITE:UiKit.GREEN,true);
                t.setGravity(Gravity.CENTER);
                t.setBackground(UiKit.bg(a,i==index?UiKit.GREEN:UiKit.PALE,9,0));
                LinearLayout.LayoutParams p=UiKit.lp(a,40,38);
                p.setMargins(0,0,UiKit.dp(a,8),0);
                thumbStrip.addView(t,p);
                t.setOnClickListener(v -> showPage(destination,true));
            }
            if(thumbScroll!=null) {
                final HorizontalScrollView scroller=thumbScroll;
                final int activeIdx=index;
                scroller.post(() -> {
                    if(thumbStrip==null||activeIdx>=thumbStrip.getChildCount()) return;
                    View chip=thumbStrip.getChildAt(activeIdx);
                    int scrollX=Math.max(0,chip.getLeft()-(scroller.getWidth()-chip.getWidth())/2);
                    scroller.smoothScrollTo(scrollX,0);
                });
            }
        }
        int epoch=host.nextImageEpoch(),account=host.accountEpoch();
        JSONObject p=displayed,s=slides.optJSONObject(index);
        String key=slideCacheKey(p,index);
        RainApi api=host.api();
        Bitmap cached=host.bitmaps().get(key);
        if(cached!=null) {
            displayBitmap(cached);
            prefetchAdjacentSlides(p,slides,index,account,api);
            return;
        }
        if(slideImage!=null) slideImage.setImageDrawable(null);
        if(fullImage!=null) fullImage.setImageDrawable(null);
        host.realtimePool().execute(() -> {
            try {
                Bitmap bmp=SlideExporter.decode(api.slideImage(s),2048);
                host.ui().post(() -> {
                    if(a.isDestroyed()||account!=host.accountEpoch()) return;
                    host.bitmaps().put(key,bmp);
                    if(epoch==host.currentImageEpoch()) {
                        displayBitmap(bmp);
                        prefetchAdjacentSlides(p,slides,index,account,api);
                    }
                });
            } catch(Exception e) {
                host.ui().post(() -> { if(!a.isDestroyed()&&epoch==host.currentImageEpoch()) host.toast("本页图片加载失败："+host.error(e)); });
            }
        });
    }

    void prefetchAdjacentSlides(JSONObject deck,JSONArray slides,int index,int account,RainApi owner) {
        Activity a=host.activity();
        if(deck==null||slides==null||slides.length()<=1||owner==null||owner.isClosed()||a.isDestroyed()||account!=host.accountEpoch()) return;
        int[] candidates={index+1,index-1};
        for(int neighbor:candidates) {
            if(neighbor<0||neighbor>=slides.length()) continue;
            final String neighborKey=slideCacheKey(deck,neighbor);
            if(host.bitmaps().get(neighborKey)!=null) continue;
            final JSONObject slide=slides.optJSONObject(neighbor);
            if(slide==null||!prefetchingSlides.add(neighborKey)) continue;
            try {
                host.backgroundPool().execute(() -> {
                    try {
                        if(a.isDestroyed()||account!=host.accountEpoch()||owner.isClosed()) return;
                        Bitmap bmp=SlideExporter.decode(owner.slideImage(slide),2048);
                        if(bmp==null) return;
                        host.ui().post(() -> { if(!a.isDestroyed()&&account==host.accountEpoch()) host.bitmaps().put(neighborKey,bmp); });
                    } catch(Exception ignored) {
                    } finally {
                        prefetchingSlides.remove(neighborKey);
                    }
                });
            } catch(RejectedExecutionException ignored) {
                prefetchingSlides.remove(neighborKey);
            }
        }
    }

    private void displayBitmap(Bitmap bmp) {
        if(slideImage!=null&&host.tab()==1) slideImage.setImageBitmap(bmp);
        if(fullImage!=null&&fullDialog!=null&&fullDialog.isShowing()) fullImage.setImageBitmap(bmp);
    }

    void openFullscreen() {
        Activity a=host.activity();
        if(host.readerPresentation()==null||(fullDialog!=null&&fullDialog.isShowing())) return;
        fullDialog=new Dialog(a,android.R.style.Theme_Material_Light_NoActionBar_Fullscreen);
        LinearLayout screen=UiKit.column(a);
        screen.setBackgroundColor(0xff192a21);
        fullImage=new ZoomImageView(a);
        fullImage.setOnPageSwipeListener(this::swipePage);
        fullImage.setOnLongClickListener(v -> { host.onOpenImageOptions(); return true; });
        if(slideImage!=null) fullImage.setImageDrawable(slideImage.getDrawable());
        screen.addView(fullImage,new LinearLayout.LayoutParams(-1,0,1));
        LinearLayout controls=UiKit.row(a);
        controls.setPadding(UiKit.dp(a,16),UiKit.dp(a,12),UiKit.dp(a,16),UiKit.dp(a,12));
        Button previous=UiKit.button(a,"上一页",false,() -> showPage(host.readerIndex()-1,true));
        Button close=UiKit.button(a,"关闭全屏",false,() -> fullDialog.dismiss());
        Button next=UiKit.button(a,"下一页",false,() -> showPage(host.readerIndex()+1,true));
        for(Button b:new Button[]{previous,close,next}) {
            LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(0,UiKit.dp(a,46),1);
            p.setMargins(UiKit.dp(a,4),0,UiKit.dp(a,4),0);
            controls.addView(b,p);
        }
        screen.addView(controls);
        fullDialog.setContentView(screen);
        final Dialog viewer=fullDialog;
        final ZoomImageView image=fullImage;
        host.syncFullScreenViews(viewer,image);
        viewer.setOnDismissListener(d -> {
            image.setImageDrawable(null);
            if(fullDialog==viewer) {
                fullImage=null;
                fullDialog=null;
                host.syncFullScreenViews(null,null);
            }
        });
        viewer.show();
    }

    void swipePage(int direction) {
        JSONObject shown=host.readerPresentation();
        JSONArray slides=shown==null?null:shown.optJSONArray("slides");
        int next=host.readerIndex()+direction;
        if(slides!=null&&next>=0&&next<slides.length()) showPage(next,true);
    }
}
