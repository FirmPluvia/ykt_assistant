package com.ykt.assistant;

import android.app.Activity;
import android.content.res.ColorStateList;
import android.graphics.drawable.RippleDrawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.LinearLayout;
import android.widget.TextView;
import org.json.JSONArray;
import org.json.JSONObject;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;

/**
 * Renders dynamic activity feed cards and classroom activity detail pages.
 */
final class FeedViewRenderer {
    interface FeedCardHost {
        Activity activity();
        boolean isBatchSelectMode();
        Set<String> batchSelectedLessons();
        Map<String,LessonReport> reports();
        CourseCatalog catalog();
        String formatTime(long millis);
        void toast(String message);
        void onSelectionChanged();
        void openActivity(ActivityFeed.Entry entry);
    }

    interface DetailHost {
        Activity activity();
        CourseCatalog catalog();
        String formatTime(long millis);
        CourseCatalog.Entry liveActivityEntry(ActivityFeed.Entry entry);
        void addBackLink(String label,Runnable action);
        void addSection(String title,String actionLabel,Runnable action);
        void addCard(LinearLayout card);
        void addEmptyCard(String title,String subtitle,String actionLabel,Runnable action);
        void onShowFeed();
        void onRefreshReport();
        void onOpenHistoryExercises();
        void onConfirmCheckin(CourseCatalog.Entry live);
        void onOpenPresentation(JSONObject summary);
    }

    static String activityAttendance(CourseCatalog catalog,String lessonId,LessonReport report) {
        if(catalog!=null&&(report==null||!report.ended())) {
            for(CourseCatalog.Entry course:catalog.entries(false)) {
                if(course.live!=null&&lessonId.equals(course.live.optString("lessonId"))) return "待确认";
            }
        }
        return report==null?"查询中":report.attendanceLabel();
    }

    static int attendanceColor(String status) {
        if("已签到".equals(status)) return UiKit.GREEN;
        return "缺勤".equals(status)?UiKit.ATTENDANCE_WARNING:UiKit.MUTED;
    }

    static void setLabel(TextView view,String value) {
        if(!view.getText().toString().equals(value)) view.setText(value);
    }

    static final class FeedCard {
        private final FeedCardHost host;
        ActivityFeed.Entry entry;
        final LinearLayout view,status;
        final CheckBox selector;
        final TextView course,title,metadata,attendance;
        final View signedIcon,absentIcon,pendingIcon;

        FeedCard(FeedCardHost host,ActivityFeed.Entry entry) {
            this.host=host;
            Activity a=host.activity();
            view=UiKit.compactCard(a);
            view.setOrientation(LinearLayout.HORIZONTAL);
            view.setGravity(Gravity.CENTER_VERTICAL);
            view.setPadding(UiKit.dp(a,14),UiKit.dp(a,11),UiKit.dp(a,14),UiKit.dp(a,11));
            view.setMinimumHeight(UiKit.dp(a,76));
            view.setTag("feed-card");

            LinearLayout summary=UiKit.column(a);
            course=UiKit.text(a,"",15,UiKit.INK,true);
            course.setMaxLines(2);
            course.setEllipsize(TextUtils.TruncateAt.END);
            summary.addView(course);
            title=UiKit.text(a,"",12,UiKit.INK,false);
            title.setMaxLines(2);
            title.setEllipsize(TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams titleSpace=UiKit.lp(a,-1,-2);
            titleSpace.topMargin=UiKit.dp(a,4);
            summary.addView(title,titleSpace);
            metadata=UiKit.text(a,"",11,UiKit.MUTED,false);
            metadata.setMaxLines(2);
            metadata.setEllipsize(TextUtils.TruncateAt.END);
            UiKit.gap(a,summary,5);
            summary.addView(metadata);
            view.addView(summary,new LinearLayout.LayoutParams(0,-2,1));

            status=UiKit.column(a);
            status.setGravity(Gravity.CENTER);
            status.setTag("feed-attendance");
            signedIcon=new UiKit.StrokeIcon(a,UiKit.ATTENDANCE_CHECK,UiKit.GREEN);
            absentIcon=new UiKit.StrokeIcon(a,UiKit.ATTENDANCE_CROSS,UiKit.ATTENDANCE_WARNING);
            pendingIcon=new UiKit.StrokeIcon(a,UiKit.ATTENDANCE_PENDING,UiKit.MUTED);
            pendingIcon.setTag("attendance-pending");
            signedIcon.setTag("attendance-check");
            absentIcon.setTag("attendance-cross");
            status.addView(signedIcon,UiKit.lp(a,22,22));
            status.addView(absentIcon,UiKit.lp(a,22,22));
            status.addView(pendingIcon,UiKit.lp(a,22,22));
            attendance=UiKit.text(a,"",11,UiKit.MUTED,true);
            attendance.setGravity(Gravity.CENTER);
            LinearLayout.LayoutParams statusText=UiKit.lp(a,-1,-2);
            statusText.topMargin=UiKit.dp(a,3);
            status.addView(attendance,statusText);
            LinearLayout.LayoutParams statusSpace=UiKit.lp(a,64,-2);
            statusSpace.leftMargin=UiKit.dp(a,8);
            statusSpace.gravity=Gravity.CENTER_VERTICAL;
            view.addView(status,statusSpace);

            selector=new CheckBox(a);
            selector.setButtonTintList(ColorStateList.valueOf(UiKit.GREEN));
            selector.setClickable(false);
            selector.setFocusable(false);
            selector.setVisibility(View.GONE);
            selector.setTag("feed-card-check");
            LinearLayout.LayoutParams checkLp=UiKit.lp(a,-2,-2);
            checkLp.leftMargin=UiKit.dp(a,6);
            view.addView(selector,checkLp);

            view.setFocusable(true);
            view.setOnClickListener(v -> {
                if(host.isBatchSelectMode()) {
                    String id=this.entry.lessonId();
                    if(id.isEmpty()) { host.toast("仅支持批量导出课堂记录中的课件"); return; }
                    if(!host.batchSelectedLessons().remove(id)) host.batchSelectedLessons().add(id);
                    host.onSelectionChanged();
                } else {
                    host.openActivity(this.entry);
                }
            });
            bind(entry);
        }

        void bind(ActivityFeed.Entry entry) {
            this.entry=entry;
            Activity a=host.activity();
            boolean batchSelectMode=host.isBatchSelectMode();
            boolean classroom=!entry.lessonId().isEmpty();
            boolean selected=batchSelectMode&&classroom&&host.batchSelectedLessons().contains(entry.lessonId());
            selector.setVisibility(batchSelectMode&&classroom?View.VISIBLE:View.GONE);
            selector.setChecked(selected);
            view.setAlpha(batchSelectMode&&!classroom?0.45f:1f);
            view.setBackground(new RippleDrawable(ColorStateList.valueOf(0x142c5846),UiKit.bg(a,selected?UiKit.PALE:UiKit.WHITE,16,selected?0:UiKit.LINE),UiKit.bg(a,UiKit.WHITE,16,0)));
            LessonReport report=classroom?host.reports().get(entry.lessonId()):null;
            setLabel(course,entry.course());
            setLabel(title,entry.title());
            title.setVisibility(entry.course().equals(entry.title())?View.GONE:View.VISIBLE);
            String stamp=host.formatTime(report!=null&&report.start()>0?report.start():entry.created());
            String teacher=ActivityFeed.label(entry.raw,"teacher","");
            setLabel(metadata,entry.kind()+" · "+stamp+(teacher.isEmpty()?"":" · "+teacher));
            status.setVisibility(classroom?View.VISIBLE:View.GONE);
            String label=classroom?activityAttendance(host.catalog(),entry.lessonId(),report):"";
            signedIcon.setVisibility("已签到".equals(label)?View.VISIBLE:View.GONE);
            absentIcon.setVisibility("缺勤".equals(label)?View.VISIBLE:View.GONE);
            pendingIcon.setVisibility("待确认".equals(label)?View.VISIBLE:View.GONE);
            setLabel(attendance,label);
            attendance.setTextColor(attendanceColor(label));
        }
    }

    static void renderDetailPage(DetailHost host,LinearLayout body,ActivityFeed.Entry entry,LessonReport report,boolean loadingReport,boolean loadingHistory,JSONObject historySummary,String historyError) {
        Activity a=host.activity();
        host.addBackLink("返回动态",host::onShowFeed);
        JSONObject info=report==null?null:report.info;
        String course=ActivityFeed.label(info,"courseName",entry.course());
        String lesson=ActivityFeed.label(info,"lessonName",entry.title());
        body.addView(UiKit.text(a,course,24,UiKit.INK,true));
        if(!lesson.trim().isEmpty()&&!lesson.equals(course)) {
            UiKit.gap(a,body,6);
            body.addView(UiKit.text(a,lesson,13,UiKit.MUTED,false));
        }
        UiKit.gap(a,body,16);
        host.addSection("课堂信息",loadingReport?"更新中…":"刷新记录",() -> { if(!loadingReport) host.onRefreshReport(); });
        LinearLayout details=UiKit.compactCard(a);
        UiKit.detailLine(a,details,"任课教师",ActivityFeed.label(info,"teacherName",entry.teacher()));
        UiKit.detailLine(a,details,"上课时间",report!=null&&report.start()>0?host.formatTime(report.start()):"尚未取得课堂时间");
        UiKit.detailLine(a,details,"下课时间",report!=null&&report.end()>0?host.formatTime(report.end()):"未提供");
        if(report!=null&&report.infoError!=null) details.addView(UiKit.text(a,"课堂信息暂未更新："+report.infoError,11,UiKit.MUTED,false));
        host.addCard(details);
        renderAttendanceCard(host,entry.lessonId(),report);
        if(report!=null&&report.ended()) {
            body.addView(UiKit.button(a,"查看课堂习题",false,host::onOpenHistoryExercises));
            UiKit.gap(a,body,12);
        }
        CourseCatalog.Entry live=host.liveActivityEntry(entry);
        if(live!=null) {
            body.addView(UiKit.button(a,"进入实时课堂",true,() -> host.onConfirmCheckin(live)));
            UiKit.gap(a,body,10);
        }
        host.addSection("课堂课件",null,null);
        JSONArray decks=report==null?new JSONArray():report.presentations();
        if(decks.length()==0) {
            host.addEmptyCard(
                loadingReport?"正在读取课件信息":"暂未取得可查看的课件",
                loadingReport?"正在获取这堂课的课堂报告。":"可刷新记录；部分课堂可能没有展示课件。",
                loadingReport?null:"刷新记录",
                host::onRefreshReport
            );
        }
        for(int i=0;i<decks.length();i++) {
            JSONObject summary=decks.optJSONObject(i);
            if(summary==null) continue;
            LinearLayout deck=UiKit.card(a);
            deck.addView(UiKit.text(a,ActivityFeed.label(summary,"title","课堂课件"),17,UiKit.INK,true));
            UiKit.gap(a,deck,10);
            deck.addView(UiKit.text(a,summary.optInt("totalCount",0)+" 页",12,UiKit.MUTED,false));
            UiKit.gap(a,deck,18);
            Button open=UiKit.button(a,loadingHistory&&historySummary==summary?"正在加载课件…":"查看原版课件",true,() -> host.onOpenPresentation(summary));
            open.setEnabled(!loadingHistory);
            deck.addView(open);
            host.addCard(deck);
        }
        if(historyError!=null) {
            body.addView(UiKit.text(a,"课件加载失败："+historyError,12,0xffa35445,false));
            UiKit.gap(a,body,16);
        }
    }

    private static void renderAttendanceCard(DetailHost host,String lessonId,LessonReport report) {
        Activity a=host.activity();
        LinearLayout check=UiKit.column(a);
        check.setPadding(UiKit.dp(a,16),UiKit.dp(a,14),UiKit.dp(a,16),UiKit.dp(a,14));
        check.setBackground(UiKit.bg(a,UiKit.WHITE,16,UiKit.LINE));
        LinearLayout top=UiKit.row(a);
        top.addView(UiKit.text(a,"签到记录",14,UiKit.INK,true),new LinearLayout.LayoutParams(0,-2,1));
        String status=activityAttendance(host.catalog(),lessonId,report);
        boolean signed="已签到".equals(status),absent="缺勤".equals(status),pending="待确认".equals(status);
        if(signed||absent||pending) {
            int color=attendanceColor(status);
            LinearLayout badge=UiKit.row(a);
            badge.setPadding(UiKit.dp(a,9),UiKit.dp(a,4),UiKit.dp(a,9),UiKit.dp(a,4));
            badge.setBackground(UiKit.bg(a,signed?UiKit.PALE:absent?0xfffaf0eb:UiKit.BG,20,0));
            badge.addView(new UiKit.StrokeIcon(a,signed?UiKit.ATTENDANCE_CHECK:absent?UiKit.ATTENDANCE_CROSS:UiKit.ATTENDANCE_PENDING,color),UiKit.lp(a,16,16));
            TextView label=UiKit.text(a,status,11,color,true);
            LinearLayout.LayoutParams stamp=UiKit.lp(a,-2,-2);
            stamp.leftMargin=UiKit.dp(a,4);
            badge.addView(label,stamp);
            top.addView(badge);
        } else {
            top.addView(UiKit.pill(a,status,UiKit.MUTED,UiKit.BG));
        }
        check.addView(top);
        if(signed) {
            UiKit.gap(a,check,10);
            check.addView(UiKit.text(a,host.formatTime(report.checkinTime()),13,UiKit.INK,true));
            JSONObject attendance=report.attendance();
            String method=ActivityFeed.label(attendance,"checkInName","");
            String channel=ActivityFeed.label(attendance,"checkInChannel","");
            String meta=method.isEmpty()?channel:channel.isEmpty()?method:method+" · "+channel;
            if(!meta.isEmpty()) {
                UiKit.gap(a,check,6);
                check.addView(UiKit.text(a,meta,11,UiKit.MUTED,false));
            }
        } else if(report!=null&&report.detailError!=null) {
            UiKit.gap(a,check,8);
            check.addView(UiKit.text(a,report.detailError,11,UiKit.MUTED,false));
        }
        host.addCard(check);
    }
}
