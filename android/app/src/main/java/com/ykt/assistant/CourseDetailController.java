package com.ykt.assistant;

import android.app.Activity;
import android.content.res.ColorStateList;
import android.text.format.DateFormat;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import org.json.JSONObject;

/**
 * Second-level full-page course detail controller (no popup sheet, no card boxes).
 * Renders flat sections with clean hairline dividers for overview, progress, todos,
 * recent classroom activities, and complete chapters/units.
 */
final class CourseDetailController {
    interface Task<T> { T get() throws Exception; }
    interface Done<T> { void accept(T value); }
    interface Fail { void accept(Exception e); }

    interface Host {
        Activity activity();
        RainApi api();
        int accountEpoch();
        void addBackLink(String label,Runnable action);
        void onOpenCourseDetail(CourseCatalog.Entry entry);
        void onCloseCourseDetail();
        void onCourseDetailUpdated();
        void onEnterLiveClass(CourseCatalog.Entry entry);
        void toast(String message);
        String error(Exception e);
        <T> void runBackground(Task<T> task,Done<T> done,Fail fail);
    }

    private final Host host;
    private CourseCatalog.Entry currentEntry;
    private CourseDetailModels.Summary summary;
    private boolean loading;
    private String errorMessage;
    private int requestRevision;

    CourseDetailController(Host host) {
        this.host=host;
    }

    void open(CourseCatalog.Entry entry) {
        if(entry==null||entry.course==null) return;
        RainApi owner=host.api();
        if(owner==null||owner.isClosed()) { host.toast("请先登录雨课堂账号"); return; }
        currentEntry=entry;
        summary=null;
        errorMessage=null;
        loading=true;
        host.onOpenCourseDetail(entry);
        fetch(entry);
    }

    void clear() {
        requestRevision++;
        currentEntry=null;
        summary=null;
        loading=false;
        errorMessage=null;
    }

    private void fetch(CourseCatalog.Entry entry) {
        Activity a=host.activity();
        RainApi owner=host.api();
        if(owner==null||owner.isClosed()) { loading=false; errorMessage="请先登录雨课堂账号"; host.onCourseDetailUpdated(); return; }
        int account=host.accountEpoch();
        int revision=++requestRevision;
        loading=true;
        errorMessage=null;
        host.onCourseDetailUpdated();
        host.runBackground(() -> owner.courseDetail(entry.course,entry.live!=null),result -> {
            if(a.isDestroyed()||revision!=requestRevision||account!=host.accountEpoch()||host.api()!=owner||currentEntry!=entry) return;
            loading=false;
            summary=result;
            errorMessage=null;
            host.onCourseDetailUpdated();
        },e -> {
            if(a.isDestroyed()||revision!=requestRevision||account!=host.accountEpoch()||host.api()!=owner||currentEntry!=entry) return;
            loading=false;
            errorMessage=host.error(e);
            host.onCourseDetailUpdated();
        });
    }

    void renderPage(LinearLayout body) {
        CourseCatalog.Entry entry=currentEntry;
        if(entry==null||entry.course==null) { host.onCloseCourseDetail(); return; }
        renderPage(body,entry,summary,loading,errorMessage);
    }

    void renderPage(LinearLayout body,CourseCatalog.Entry entry,CourseDetailModels.Summary s,boolean isLoading,String err) {
        Activity a=host.activity();
        host.addBackLink("返回课堂",host::onCloseCourseDetail);

        JSONObject raw=entry==null?null:entry.course;
        String courseName=s!=null?s.courseName:CourseDetailModels.optId(raw,"course_name","name");
        if(courseName.isEmpty()) courseName="未命名课程";
        String classroomName=s!=null?s.classroomName:CourseDetailModels.resolveClassroomName(raw,null,courseName);
        boolean onLesson=s!=null?s.onLesson:(entry!=null&&entry.live!=null);

        LinearLayout titleRow=UiKit.row(a);
        titleRow.setGravity(Gravity.CENTER_VERTICAL);
        TextView title=UiKit.text(a,courseName,24,UiKit.INK,true);
        titleRow.addView(title,new LinearLayout.LayoutParams(0,-2,1));
        TextView statePill=UiKit.pill(a,onLesson?"正在上课":"暂未上课",onLesson?UiKit.GREEN:UiKit.MUTED,onLesson?UiKit.PALE:UiKit.BG);
        LinearLayout.LayoutParams sp=UiKit.lp(a,-2,-2);
        sp.leftMargin=UiKit.dp(a,10);
        titleRow.addView(statePill,sp);
        body.addView(titleRow);

        if(!classroomName.isEmpty()&&!classroomName.equals(courseName)) {
            UiKit.gap(a,body,6);
            body.addView(UiKit.text(a,classroomName,13,UiKit.MUTED,false));
        }
        UiKit.gap(a,body,14);

        if(onLesson&&entry!=null&&entry.live!=null) {
            body.addView(UiKit.button(a,"进入实时课堂",true,() -> host.onEnterLiveClass(entry)),UiKit.lp(a,-1,-2));
            UiKit.gap(a,body,14);
        }

        // Section 1: Course metadata (flat, no card)
        addSectionHeader(body,"课程概况",isLoading?"更新中…":"刷新详情",isLoading||entry==null?null:() -> fetch(entry));
        LinearLayout infoList=UiKit.column(a);
        String teacherName=s!=null?s.teacherName:(raw!=null&&raw.optJSONObject("teacher")!=null?CourseDetailModels.optId(raw.optJSONObject("teacher"),"name"):"");
        UiKit.detailLine(a,infoList,"任课教师",teacherName.isEmpty()?"教师待更新":teacherName);
        if(!classroomName.isEmpty()) UiKit.detailLine(a,infoList,"所属班级",classroomName);
        if(s!=null&&s.studentsCount>0) UiKit.detailLine(a,infoList,"选课人数",s.studentsCount+" 人");
        if(s!=null&&!s.classEndText.isEmpty()) UiKit.detailLine(a,infoList,"结课时间",s.classEndText);
        String cid=s!=null?s.classroomId:CourseDetailModels.optId(raw,"classroom_id","classroomId");
        if(!cid.isEmpty()) UiKit.detailLine(a,infoList,"班级 ID",cid);
        body.addView(infoList);

        if(s!=null) {
            int pct=s.progressPercent();
            if(pct>=0||s.totalUnits>0) {
                UiKit.gap(a,body,12);
                LinearLayout progRow=UiKit.row(a);
                progRow.addView(UiKit.text(a,"学习进度",12,UiKit.MUTED,false),new LinearLayout.LayoutParams(0,-2,1));
                String progText=(pct>=0?pct+"%":"")+(s.totalUnits>0?(pct>=0?" · ":"")+s.doneUnits+"/"+s.totalUnits+" 单元":"");
                progRow.addView(UiKit.text(a,progText,12,UiKit.GREEN,true));
                body.addView(progRow);
                UiKit.gap(a,body,6);
                ProgressBar bar=new ProgressBar(a,null,android.R.attr.progressBarStyleHorizontal);
                bar.setMax(100);
                bar.setProgress(Math.max(0,pct));
                bar.setProgressTintList(ColorStateList.valueOf(UiKit.GREEN));
                bar.setProgressBackgroundTintList(ColorStateList.valueOf(UiKit.PALE));
                body.addView(bar,UiKit.lp(a,-1,8));
            }
        }

        if(isLoading&&s==null) {
            UiKit.gap(a,body,18);
            LinearLayout loadingBox=UiKit.row(a);
            loadingBox.setGravity(Gravity.CENTER_VERTICAL);
            ProgressBar bar=new ProgressBar(a);
            bar.setIndeterminateTintList(ColorStateList.valueOf(UiKit.GREEN));
            loadingBox.addView(bar,UiKit.lp(a,20,20));
            TextView hint=UiKit.text(a,"正在同步课程概况、待办与全部章节进度…",12,UiKit.MUTED,false);
            LinearLayout.LayoutParams hp=UiKit.lp(a,-2,-2);
            hp.leftMargin=UiKit.dp(a,10);
            loadingBox.addView(hint,hp);
            body.addView(loadingBox);
            return;
        }

        if(err!=null&&s==null) {
            addDivider(body);
            body.addView(UiKit.text(a,"课程详情加载失败",14,0xff8c6844,true));
            UiKit.gap(a,body,6);
            body.addView(UiKit.text(a,err,12,UiKit.MUTED,false));
            UiKit.gap(a,body,12);
            if(entry!=null) body.addView(UiKit.button(a,"重新加载",false,() -> fetch(entry)),UiKit.lp(a,-1,-2));
            return;
        }

        if(s==null) return;

        // Section 2: Todos (all items, flat list)
        if(!s.todos.isEmpty()) {
            addDivider(body);
            addSectionHeader(body,"待办任务（"+s.todos.size()+"）",null,null);
            for(int i=0;i<s.todos.size();i++) {
                CourseDetailModels.TodoItem item=s.todos.get(i);
                LinearLayout rowBox=UiKit.column(a);
                rowBox.setPadding(0,UiKit.dp(a,8),0,UiKit.dp(a,8));
                LinearLayout header=UiKit.row(a);
                header.addView(UiKit.text(a,item.name,14,UiKit.INK,true),new LinearLayout.LayoutParams(0,-2,1));
                String badgeText=item.expired?"已截止":(!item.deadlineLeft.isEmpty()?item.deadlineLeft:item.typeLabel());
                header.addView(UiKit.pill(a,badgeText,item.expired?UiKit.ATTENDANCE_WARNING:UiKit.GREEN,item.expired?0xfffaf0eb:UiKit.PALE));
                rowBox.addView(header);
                String meta=item.typeLabel()+(item.deadlineText.isEmpty()?"":" · 截止 "+item.deadlineText);
                UiKit.gap(a,rowBox,4);
                rowBox.addView(UiKit.text(a,meta,11,UiKit.MUTED,false));
                body.addView(rowBox);
                if(i+1<s.todos.size()) addThinLine(body);
            }
        }

        // Section 3: Recent activities (all items, flat list)
        if(!s.activities.isEmpty()) {
            addDivider(body);
            addSectionHeader(body,"最近课堂活动（"+s.activities.size()+"）",null,null);
            for(int i=0;i<s.activities.size();i++) {
                CourseDetailModels.ActivityItem item=s.activities.get(i);
                LinearLayout rowBox=UiKit.column(a);
                rowBox.setPadding(0,UiKit.dp(a,8),0,UiKit.dp(a,8));
                LinearLayout header=UiKit.row(a);
                header.addView(UiKit.text(a,item.title,14,UiKit.INK,true),new LinearLayout.LayoutParams(0,-2,1));
                header.addView(UiKit.pill(a,item.typeLabel(),UiKit.GREEN,UiKit.PALE));
                rowBox.addView(header);
                if(item.createTimeMs>0) {
                    UiKit.gap(a,rowBox,4);
                    rowBox.addView(UiKit.text(a,DateFormat.format("yyyy年MM月dd日 HH:mm",item.createTimeMs).toString(),11,UiKit.MUTED,false));
                }
                body.addView(rowBox);
                if(i+1<s.activities.size()) addThinLine(body);
            }
        }

        // Section 4: Complete Chapters & Units (NO truncation, flat list)
        addDivider(body);
        int totalLeafCount=0;
        for(CourseDetailModels.ChapterItem ch:s.chapters) totalLeafCount+=ch.leaves.size();
        addSectionHeader(body,s.chapters.isEmpty()?"课程章节":"课程章节（"+s.chapters.size()+" 章 · "+totalLeafCount+" 单元）",null,null);
        if(s.chapters.isEmpty()) {
            body.addView(UiKit.text(a,"暂无可展示的课程章节",12,UiKit.MUTED,false));
        } else {
            for(int i=0;i<s.chapters.size();i++) {
                CourseDetailModels.ChapterItem ch=s.chapters.get(i);
                LinearLayout chBox=UiKit.column(a);
                chBox.setPadding(0,UiKit.dp(a,8),0,UiKit.dp(a,10));
                chBox.addView(UiKit.text(a,ch.name,15,UiKit.INK,true));
                if(ch.leaves.isEmpty()) {
                    UiKit.gap(a,chBox,4);
                    chBox.addView(UiKit.text(a,"暂无学习单元",12,UiKit.MUTED,false));
                } else {
                    for(int j=0;j<ch.leaves.size();j++) {
                        CourseDetailModels.LeafItem leaf=ch.leaves.get(j);
                        UiKit.gap(a,chBox,8);
                        LinearLayout leafRow=UiKit.row(a);
                        leafRow.setGravity(Gravity.CENTER_VERTICAL);
                        leafRow.addView(UiKit.text(a,leaf.typeLabel()+" · "+leaf.name,13,UiKit.INK,false),new LinearLayout.LayoutParams(0,-2,1));
                        TextView prog=UiKit.text(a,leaf.progressText,11,leaf.completed?UiKit.GREEN:UiKit.MUTED,leaf.completed);
                        LinearLayout.LayoutParams pp=UiKit.lp(a,-2,-2);
                        pp.leftMargin=UiKit.dp(a,10);
                        leafRow.addView(prog,pp);
                        chBox.addView(leafRow);
                    }
                }
                body.addView(chBox);
                if(i+1<s.chapters.size()) addThinLine(body);
            }
        }

        if(!s.warnings.isEmpty()) {
            addDivider(body);
            StringBuilder note=new StringBuilder("部分数据未返回：");
            for(int i=0;i<s.warnings.size();i++) {
                if(i>0) note.append("；");
                note.append(s.warnings.get(i));
            }
            body.addView(UiKit.text(a,note.toString(),11,UiKit.MUTED,false));
        }
        UiKit.gap(a,body,20);
    }

    private void addSectionHeader(LinearLayout parent,String title,String actionLabel,Runnable action) {
        Activity a=host.activity();
        LinearLayout row=UiKit.row(a);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.addView(UiKit.text(a,title,16,UiKit.INK,true),new LinearLayout.LayoutParams(0,-2,1));
        if(actionLabel!=null&&action!=null) {
            TextView btn=UiKit.text(a,actionLabel,12,UiKit.GREEN,true);
            btn.setPadding(UiKit.dp(a,10),UiKit.dp(a,6),0,UiKit.dp(a,6));
            btn.setOnClickListener(v -> action.run());
            row.addView(btn);
        }
        parent.addView(row);
        UiKit.gap(a,parent,8);
    }

    private void addDivider(LinearLayout parent) {
        Activity a=host.activity();
        UiKit.gap(a,parent,16);
        addThinLine(parent);
        UiKit.gap(a,parent,16);
    }

    private void addThinLine(LinearLayout parent) {
        Activity a=host.activity();
        View line=new View(a);
        line.setBackgroundColor(UiKit.LINE);
        parent.addView(line,new LinearLayout.LayoutParams(-1,Math.max(1,UiKit.dp(a,1))));
    }
}
