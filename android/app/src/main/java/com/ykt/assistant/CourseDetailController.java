package com.ykt.assistant;

import android.app.Activity;
import android.content.res.ColorStateList;
import android.text.format.DateFormat;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import org.json.JSONObject;
import java.util.List;

/**
 * Presents a rich course detail sheet showing classroom metadata, study progress,
 * pending todos, recent classroom activities, and chapter/unit completion.
 */
final class CourseDetailController {
    interface Task<T> { T get() throws Exception; }
    interface Done<T> { void accept(T value); }
    interface Fail { void accept(Exception e); }

    interface Host {
        Activity activity();
        RainApi api();
        int accountEpoch();
        void showSheet(UiKit.Sheet sheet);
        void toast(String message);
        String error(Exception e);
        void onEnterLiveClass(CourseCatalog.Entry entry);
        <T> void runBackground(Task<T> task,Done<T> done,Fail fail);
    }

    private final Host host;
    private int requestRevision;

    CourseDetailController(Host host) {
        this.host=host;
    }

    void open(CourseCatalog.Entry entry) {
        if(entry==null||entry.course==null) return;
        Activity a=host.activity();
        RainApi owner=host.api();
        if(owner==null||owner.isClosed()) { host.toast("请先登录雨课堂账号"); return; }
        JSONObject raw=entry.course;
        String courseName=CourseDetailModels.optId(raw,"course_name","name");
        if(courseName.isEmpty()) courseName="未命名课程";
        String classroomName=CourseDetailModels.optId(raw,"classroom_name","classroomName");
        String subtitle=classroomName.isEmpty()?"课程详情与学习进度":classroomName;
        UiKit.Sheet sheet=UiKit.createSheet(a,courseName,subtitle,false);
        LinearLayout content=UiKit.column(a);
        sheet.panel.addView(content,UiKit.lp(a,-1,-2));
        host.showSheet(sheet);
        loadInto(sheet,content,entry);
    }

    private void loadInto(UiKit.Sheet sheet,LinearLayout content,CourseCatalog.Entry entry) {
        Activity a=host.activity();
        RainApi owner=host.api();
        int account=host.accountEpoch();
        int revision=++requestRevision;
        renderLoading(content,entry);
        host.runBackground(() -> owner.courseDetail(entry.course,entry.live!=null),summary -> {
            if(a.isDestroyed()||!sheet.dialog.isShowing()||revision!=requestRevision||account!=host.accountEpoch()||host.api()!=owner) return;
            renderSummary(sheet,content,entry,summary);
        },e -> {
            if(a.isDestroyed()||!sheet.dialog.isShowing()||revision!=requestRevision||account!=host.accountEpoch()||host.api()!=owner) return;
            renderError(sheet,content,entry,host.error(e));
        });
    }

    private void renderLoading(LinearLayout content,CourseCatalog.Entry entry) {
        Activity a=host.activity();
        content.removeAllViews();
        JSONObject raw=entry.course;
        LinearLayout meta=UiKit.compactCard(a);
        JSONObject teacher=raw.optJSONObject("teacher");
        UiKit.detailLine(a,meta,"任课教师",teacher==null||teacher.optString("name","").isEmpty()?"教师待更新":teacher.optString("name",""));
        String classroomName=CourseDetailModels.optId(raw,"classroom_name","classroomName");
        if(!classroomName.isEmpty()) UiKit.detailLine(a,meta,"所属班级",classroomName);
        UiKit.detailLine(a,meta,"课堂状态",entry.live!=null?"正在上课":"暂未上课");
        content.addView(meta,UiKit.lp(a,-1,-2));
        UiKit.gap(a,content,14);
        LinearLayout loadingBox=UiKit.row(a);
        loadingBox.setGravity(Gravity.CENTER_VERTICAL);
        ProgressBar bar=new ProgressBar(a);
        bar.setIndeterminateTintList(ColorStateList.valueOf(UiKit.GREEN));
        loadingBox.addView(bar,UiKit.lp(a,20,20));
        TextView hint=UiKit.text(a,"正在同步课程概况、待办与章节进度…",12,UiKit.MUTED,false);
        LinearLayout.LayoutParams hp=UiKit.lp(a,-2,-2);
        hp.leftMargin=UiKit.dp(a,10);
        loadingBox.addView(hint,hp);
        content.addView(loadingBox);
    }

    private void renderError(UiKit.Sheet sheet,LinearLayout content,CourseCatalog.Entry entry,String err) {
        Activity a=host.activity();
        content.removeAllViews();
        LinearLayout box=UiKit.compactCard(a);
        box.setBackground(UiKit.bg(a,0xfffaf3eb,16,0xffeee0cd));
        box.addView(UiKit.text(a,"课程详情暂未加载完成",14,0xff8c6844,true));
        UiKit.gap(a,box,6);
        box.addView(UiKit.text(a,err,12,UiKit.MUTED,false));
        UiKit.gap(a,box,14);
        box.addView(UiKit.button(a,"重新加载",false,() -> loadInto(sheet,content,entry)));
        content.addView(box,UiKit.lp(a,-1,-2));
    }

    void renderSummary(UiKit.Sheet sheet,LinearLayout content,CourseCatalog.Entry entry,CourseDetailModels.Summary s) {
        Activity a=host.activity();
        content.removeAllViews();

        // 1. Overview card
        LinearLayout overview=UiKit.compactCard(a);
        LinearLayout top=UiKit.row(a);
        top.addView(UiKit.text(a,"课程概况",14,UiKit.INK,true),new LinearLayout.LayoutParams(0,-2,1));
        top.addView(UiKit.pill(a,s.onLesson?"正在上课":"暂未上课",s.onLesson?UiKit.GREEN:UiKit.MUTED,s.onLesson?UiKit.PALE:UiKit.BG));
        overview.addView(top);
        UiKit.gap(a,overview,10);
        UiKit.detailLine(a,overview,"任课教师",s.teacherName.isEmpty()?"教师待更新":s.teacherName);
        if(!s.classroomName.isEmpty()) UiKit.detailLine(a,overview,"所属班级",s.classroomName);
        if(s.studentsCount>0) UiKit.detailLine(a,overview,"选课人数",s.studentsCount+" 人");
        if(!s.classEndText.isEmpty()) UiKit.detailLine(a,overview,"结课时间",s.classEndText);
        if(!s.classroomId.isEmpty()) UiKit.detailLine(a,overview,"班级 ID",s.classroomId);

        int pct=s.progressPercent();
        if(pct>=0||s.totalUnits>0) {
            UiKit.gap(a,overview,12);
            LinearLayout progRow=UiKit.row(a);
            progRow.addView(UiKit.text(a,"学习进度",12,UiKit.MUTED,false),new LinearLayout.LayoutParams(0,-2,1));
            String progText=(pct>=0?pct+"%":"")+(s.totalUnits>0?(pct>=0?" · ":"")+s.doneUnits+"/"+s.totalUnits+" 单元":"");
            progRow.addView(UiKit.text(a,progText,12,UiKit.GREEN,true));
            overview.addView(progRow);
            UiKit.gap(a,overview,6);
            ProgressBar bar=new ProgressBar(a,null,android.R.attr.progressBarStyleHorizontal);
            bar.setMax(100);
            bar.setProgress(Math.max(0,pct));
            bar.setProgressTintList(ColorStateList.valueOf(UiKit.GREEN));
            bar.setProgressBackgroundTintList(ColorStateList.valueOf(UiKit.PALE));
            overview.addView(bar,UiKit.lp(a,-1,8));
        }

        content.addView(overview,UiKit.lp(a,-1,-2));
        UiKit.gap(a,content,12);

        if(s.onLesson&&entry!=null&&entry.live!=null) {
            Button enter=UiKit.button(a,"进入实时课堂",true,() -> {
                sheet.dialog.dismiss();
                host.onEnterLiveClass(entry);
            });
            content.addView(enter,UiKit.lp(a,-1,-2));
            UiKit.gap(a,content,12);
        }

        // 2. Todos section
        if(!s.todos.isEmpty()) {
            addSectionHeader(content,"待办任务（"+s.todos.size()+"）");
            int limit=Math.min(10,s.todos.size());
            for(int i=0;i<limit;i++) {
                CourseDetailModels.TodoItem item=s.todos.get(i);
                LinearLayout rowCard=UiKit.compactCard(a);
                LinearLayout header=UiKit.row(a);
                TextView name=UiKit.text(a,item.name,13,UiKit.INK,true);
                header.addView(name,new LinearLayout.LayoutParams(0,-2,1));
                String badgeText=item.expired?"已截止":(!item.deadlineLeft.isEmpty()?item.deadlineLeft:item.typeLabel());
                header.addView(UiKit.pill(a,badgeText,item.expired?UiKit.ATTENDANCE_WARNING:UiKit.GREEN,item.expired?0xfffaf0eb:UiKit.PALE));
                rowCard.addView(header);
                String meta=item.typeLabel()+(item.deadlineText.isEmpty()?"":" · 截止 "+item.deadlineText);
                UiKit.gap(a,rowCard,5);
                rowCard.addView(UiKit.text(a,meta,11,UiKit.MUTED,false));
                content.addView(rowCard,UiKit.lp(a,-1,-2));
                UiKit.gap(a,content,8);
            }
            UiKit.gap(a,content,4);
        }

        // 3. Recent activities section
        if(!s.activities.isEmpty()) {
            addSectionHeader(content,"最近课堂活动（"+s.activities.size()+"）");
            int limit=Math.min(8,s.activities.size());
            for(int i=0;i<limit;i++) {
                CourseDetailModels.ActivityItem item=s.activities.get(i);
                LinearLayout rowCard=UiKit.compactCard(a);
                LinearLayout header=UiKit.row(a);
                header.addView(UiKit.text(a,item.title,13,UiKit.INK,true),new LinearLayout.LayoutParams(0,-2,1));
                header.addView(UiKit.pill(a,item.typeLabel(),UiKit.GREEN,UiKit.PALE));
                rowCard.addView(header);
                if(item.createTimeMs>0) {
                    UiKit.gap(a,rowCard,4);
                    rowCard.addView(UiKit.text(a,DateFormat.format("MM月dd日 HH:mm",item.createTimeMs).toString(),11,UiKit.MUTED,false));
                }
                content.addView(rowCard,UiKit.lp(a,-1,-2));
                UiKit.gap(a,content,8);
            }
            UiKit.gap(a,content,4);
        }

        // 4. Chapters & progress section
        if(!s.chapters.isEmpty()) {
            addSectionHeader(content,"课程章节（"+s.chapters.size()+" 章）");
            int chLimit=Math.min(12,s.chapters.size());
            for(int i=0;i<chLimit;i++) {
                CourseDetailModels.ChapterItem ch=s.chapters.get(i);
                LinearLayout chCard=UiKit.compactCard(a);
                chCard.addView(UiKit.text(a,ch.name,13,UiKit.INK,true));
                if(ch.leaves.isEmpty()) {
                    UiKit.gap(a,chCard,4);
                    chCard.addView(UiKit.text(a,"暂无学习单元",11,UiKit.MUTED,false));
                } else {
                    int leafLimit=Math.min(8,ch.leaves.size());
                    for(int j=0;j<leafLimit;j++) {
                        CourseDetailModels.LeafItem leaf=ch.leaves.get(j);
                        UiKit.gap(a,chCard,6);
                        LinearLayout leafRow=UiKit.row(a);
                        leafRow.addView(UiKit.text(a,leaf.typeLabel()+" · "+leaf.name,12,UiKit.INK,false),new LinearLayout.LayoutParams(0,-2,1));
                        TextView prog=UiKit.text(a,leaf.progressText,11,leaf.completed?UiKit.GREEN:UiKit.MUTED,leaf.completed);
                        LinearLayout.LayoutParams pp=UiKit.lp(a,-2,-2);
                        pp.leftMargin=UiKit.dp(a,8);
                        leafRow.addView(prog,pp);
                        chCard.addView(leafRow);
                    }
                    if(ch.leaves.size()>leafLimit) {
                        UiKit.gap(a,chCard,6);
                        chCard.addView(UiKit.text(a,"另有 "+(ch.leaves.size()-leafLimit)+" 个单元…",11,UiKit.MUTED,false));
                    }
                }
                content.addView(chCard,UiKit.lp(a,-1,-2));
                UiKit.gap(a,content,8);
            }
        } else if(s.todos.isEmpty()&&s.activities.isEmpty()) {
            LinearLayout empty=UiKit.compactCard(a);
            empty.addView(UiKit.text(a,"暂无更多章节或待办信息",13,UiKit.MUTED,false));
            content.addView(empty,UiKit.lp(a,-1,-2));
            UiKit.gap(a,content,8);
        }

        if(!s.warnings.isEmpty()) {
            StringBuilder note=new StringBuilder("部分数据未返回：");
            for(int i=0;i<s.warnings.size();i++) {
                if(i>0) note.append("；");
                note.append(s.warnings.get(i));
            }
            content.addView(UiKit.text(a,note.toString(),11,UiKit.MUTED,false));
            UiKit.gap(a,content,10);
        }

        if(entry!=null) {
            content.addView(UiKit.button(a,"刷新课程详情",false,() -> loadInto(sheet,content,entry)),UiKit.lp(a,-1,-2));
        }
    }

    private void addSectionHeader(LinearLayout parent,String title) {
        Activity a=host.activity();
        parent.addView(UiKit.text(a,title,13,UiKit.INK,true));
        UiKit.gap(a,parent,8);
    }
}
