package com.ykt.assistant;

import android.app.Activity;
import android.text.Html;
import android.text.TextUtils;
import android.view.View;
import android.view.ViewParent;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import org.json.JSONArray;
import org.json.JSONObject;

/** Encapsulates the read-only historical classroom exercises viewer and detail sheet. */
final class HistoryExerciseController {
    interface Task<T> { T get() throws Exception; }
    interface Done<T> { void accept(T value) throws Exception; }
    interface Fail { void accept(Exception error); }

    interface Host {
        Activity activity();
        RainApi api();
        boolean isDetailCurrent(RainApi owner,String lesson,int revision);
        void showSheet(UiKit.Sheet sheet);
        String error(Exception error);
        <T> void runWork(Task<T> task,Done<T> done,Fail fail);
    }

    private final Host host;

    HistoryExerciseController(Host host) {
        this.host=host;
    }

    void open(ActivityFeed.Entry selectedActivity,LessonReport selectedReport,int revision) {
        RainApi owner=host.api();
        if(selectedActivity==null||selectedReport==null||!selectedReport.ended()||owner==null||owner.isClosed()) return;
        Activity a=host.activity();
        String lesson=selectedActivity.lessonId();
        JSONObject detail=selectedReport.detailError==null?selectedReport.detail:null;
        UiKit.Sheet sheet=UiKit.createSheet(a,"课堂习题","查看本次课堂已发布的题目与答题记录",false);
        LinearLayout contents=UiKit.column(a);
        sheet.panel.addView(contents,UiKit.lp(a,-1,-2));
        contents.addView(UiKit.text(a,"正在加载习题…",13,UiKit.MUTED,false));
        host.showSheet(sheet);
        host.runWork(()->owner.historyExercises(lesson,detail),history->{
            if(isCurrent(sheet,owner,lesson,revision)) showList(sheet,contents,owner,history,revision);
        },e->{
            if(!isCurrent(sheet,owner,lesson,revision)) return;
            contents.removeAllViews();
            contents.addView(UiKit.text(a,"习题加载失败："+host.error(e),13,UiKit.MUTED,false));
            UiKit.gap(a,contents,12);
            contents.addView(UiKit.button(a,"重试",false,()->{
                sheet.dialog.dismiss();
                open(selectedActivity,selectedReport,revision);
            }));
        });
    }

    private boolean isCurrent(UiKit.Sheet sheet,RainApi owner,String lesson,int revision) {
        return sheet.dialog.isShowing()&&host.isDetailCurrent(owner,lesson,revision);
    }

    private void showList(UiKit.Sheet sheet,LinearLayout contents,RainApi owner,HistoryExercises history,int revision) {
        Activity a=host.activity();
        contents.removeAllViews();
        if(!history.partialError.isEmpty()) {
            contents.addView(UiKit.text(a,history.partialError,12,UiKit.MUTED,false));
            UiKit.gap(a,contents,8);
        }
        if(history.entries.isEmpty()) {
            contents.addView(UiKit.text(a,"这堂课没有可查看的习题",14,UiKit.MUTED,false));
            return;
        }
        int index=0;
        for(HistoryExercises.Entry question:history.entries) {
            int number=++index;
            Button item=UiKit.button(a,number+"  "+plainText(question.title(number)),false,
                ()->showExercise(sheet,contents,owner,history,question,number,revision));
            item.setMaxLines(2);
            item.setEllipsize(TextUtils.TruncateAt.END);
            contents.addView(item);
            UiKit.gap(a,contents,8);
        }
    }

    private void showExercise(UiKit.Sheet sheet,LinearLayout contents,RainApi owner,HistoryExercises history,
        HistoryExercises.Entry question,int number,int revision) {
        if(!isCurrent(sheet,owner,history.lesson,revision)) return;
        Activity a=host.activity();
        LinearLayout details=UiKit.column(a);
        drawExercise(a,contents,details,question,number,null,"正在读取答题记录…");
        sheet.dialog.findViewById(android.R.id.content).post(()->{
            ScrollView scroll=findScroll(contents);
            if(scroll!=null) scroll.scrollTo(0,0);
        });
        if(history.identity.isEmpty()) {
            drawExercise(a,contents,details,question,number,null,"未取得当前账号的课堂身份信息");
            addBackButton(a,contents,sheet,owner,history,revision);
            return;
        }
        host.runWork(()->owner.historyExercise(history,question),result->{
            if(!isCurrent(sheet,owner,history.lesson,revision)) return;
            drawExercise(a,contents,details,question,number,result,"");
            addImageButton(a,details,sheet,owner,history,revision,result.optJSONObject("content"));
            addBackButton(a,contents,sheet,owner,history,revision);
        },e->{
            if(!isCurrent(sheet,owner,history.lesson,revision)) return;
            drawExercise(a,contents,details,question,number,null,"答题记录暂不可用："+host.error(e));
            addBackButton(a,contents,sheet,owner,history,revision);
        });
    }

    private ScrollView findScroll(View view) {
        for(ViewParent parent=view.getParent();parent!=null;parent=parent.getParent()) {
            if(parent instanceof ScrollView) return (ScrollView)parent;
        }
        return null;
    }

    private void drawExercise(Activity a,LinearLayout contents,LinearLayout details,HistoryExercises.Entry question,
        int number,JSONObject result,String notice) {
        contents.removeAllViews();
        details.removeAllViews();
        contents.addView(details,UiKit.lp(a,-1,-2));
        JSONObject spec=result==null?null:result.optJSONObject("content");
        if(spec==null) spec=question.content;
        String title=plainText(spec.optString("body",question.title(number)));
        details.addView(UiKit.text(a,title.isEmpty()?"第 "+number+" 题":title,17,UiKit.INK,true));
        JSONArray options=spec.optJSONArray("options");
        if(options!=null) for(int i=0;i<options.length();i++) {
            JSONObject option=options.optJSONObject(i);
            if(option==null) continue;
            UiKit.gap(a,details,8);
            details.addView(UiKit.text(a,option.optString("key","")+"  "+plainText(option.optString("value","")),14,UiKit.INK,false));
        }
        if(!notice.isEmpty()) {
            UiKit.gap(a,details,12);
            details.addView(UiKit.text(a,notice,12,UiKit.MUTED,false));
        }
        if(result==null) return;
        JSONObject response=result.optJSONObject("problem");
        LinearLayout record=UiKit.compactCard(a);
        String submitted=response==null?"":plainText(HistoryExercises.answer(response.opt("result")));
        String correct=plainText(HistoryExercises.answer(spec.opt("answer")));
        UiKit.detailLine(a,record,"我的答案",submitted.isEmpty()?"未返回答题记录":submitted);
        if(!correct.isEmpty()) UiKit.detailLine(a,record,"正确答案",correct);
        if(response!=null&&response.opt("score") instanceof Number) UiKit.detailLine(a,record,"得分",response.optString("score"));
        if(response!=null&&response.opt("correct") instanceof Boolean) {
            UiKit.detailLine(a,record,"判定",response.optBoolean("correct")?"正确":"错误");
        }
        String explanation=plainText(spec.optString("remark",""));
        if(!explanation.isEmpty()) UiKit.detailLine(a,record,"解析",explanation);
        UiKit.gap(a,details,14);
        details.addView(record);
    }

    static String plainText(String value) {
        return Html.fromHtml(value==null?"":value,Html.FROM_HTML_MODE_LEGACY).toString().trim();
    }

    private void addBackButton(Activity a,LinearLayout contents,UiKit.Sheet sheet,RainApi owner,HistoryExercises history,int revision) {
        UiKit.gap(a,contents,12);
        contents.addView(UiKit.button(a,"返回习题列表",false,()->showList(sheet,contents,owner,history,revision)));
    }

    private void addImageButton(Activity a,LinearLayout details,UiKit.Sheet sheet,RainApi owner,HistoryExercises history,int revision,JSONObject spec) {
        if(spec==null||spec.optString("cover","").isEmpty()) return;
        UiKit.gap(a,details,8);
        details.addView(UiKit.button(a,"查看题目图片",false,()->{
            UiKit.Sheet imageSheet=UiKit.createSheet(a,"题目图片","可双指缩放查看",false);
            ZoomImageView image=new ZoomImageView(a);
            imageSheet.panel.addView(image,UiKit.lp(a,-1,185));
            TextView message=UiKit.text(a,"正在加载图片…",12,UiKit.MUTED,false);
            imageSheet.panel.addView(message);
            host.showSheet(imageSheet);
            host.runWork(()->SlideExporter.decode(owner.slideImage(spec),2048),bitmap->{
                if(imageSheet.dialog.isShowing()&&isCurrent(sheet,owner,history.lesson,revision)) {
                    image.setImageBitmap(bitmap);
                    message.setVisibility(View.GONE);
                } else {
                    bitmap.recycle();
                }
            },e->{ if(imageSheet.dialog.isShowing()) message.setText(host.error(e)); });
        }));
    }
}
