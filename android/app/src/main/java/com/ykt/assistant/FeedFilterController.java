package com.ykt.assistant;

import android.app.Activity;
import android.app.Dialog;
import android.view.View;
import android.widget.Button;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.Consumer;

/** Encapsulates dynamic feed type and course filter dialogs. */
final class FeedFilterController {
    interface Host {
        Activity activity();
        int accountEpoch();
        List<ActivityFeed.Entry> cachedActivities();
        void showSheet(UiKit.Sheet sheet);
        void applyFilter(String course,int type);
    }

    private final Host host;

    FeedFilterController(Host host) {
        this.host=host;
    }

    void open(String currentCourse,int currentType) {
        Activity a=host.activity();
        int epoch=host.accountEpoch();
        UiKit.Sheet sheet=UiKit.createSheet(a,"筛选动态","筛选本机已加载或缓存的记录。",false);
        RadioGroup types=new RadioGroup(a);
        String[] labels={"全部类型","作业","课堂"};
        int[] values={0,5,14};
        for(int i=0;i<labels.length;i++) {
            int id=addOption(a,types,labels[i],values[i]).getId();
            if(values[i]==currentType) types.check(id);
        }
        sheet.panel.addView(types);
        UiKit.gap(a,sheet.panel,12);

        List<ActivityFeed.Entry> cached=host.cachedActivities();
        String[] selectedCourse={currentCourse==null?"":currentCourse};
        Dialog[] coursePicker={null};
        Button courseButton=UiKit.button(a,courseLabel(selectedCourse[0]),false,()->{});
        courseButton.setMinimumHeight(UiKit.dp(a,44));
        sheet.panel.addView(courseButton,UiKit.lp(a,-1,-2));
        courseButton.setOnClickListener(v->{
            if(epoch!=host.accountEpoch()||(coursePicker[0]!=null&&coursePicker[0].isShowing())) return;
            View option=types.findViewById(types.getCheckedRadioButtonId());
            int type=option==null?0:(Integer)option.getTag();
            coursePicker[0]=showCoursePicker(courseNames(cached,type),selectedCourse[0],name->{
                if(epoch!=host.accountEpoch()||!sheet.dialog.isShowing()) return;
                selectedCourse[0]=name;
                courseButton.setText(courseLabel(name));
            });
        });
        types.setOnCheckedChangeListener((group,id)->{
            View option=group.findViewById(id);
            if(option==null) return;
            if(!courseNames(cached,(Integer)option.getTag()).containsKey(selectedCourse[0])) {
                selectedCourse[0]="";
                courseButton.setText(courseLabel(""));
            }
        });
        sheet.dialog.setOnDismissListener(dialog->{
            if(coursePicker[0]!=null) coursePicker[0].dismiss();
        });
        UiKit.gap(a,sheet.panel,12);
        sheet.panel.addView(UiKit.button(a,"应用筛选",true,()->{
            View option=types.findViewById(types.getCheckedRadioButtonId());
            int type=option==null?0:(Integer)option.getTag();
            sheet.dialog.dismiss();
            if(epoch==host.accountEpoch()) host.applyFilter(selectedCourse[0],type);
        }));
        UiKit.gap(a,sheet.panel,8);
        sheet.panel.addView(UiKit.button(a,"清除筛选",false,()->{
            sheet.dialog.dismiss();
            if(epoch==host.accountEpoch()) host.applyFilter("",0);
        }));
        host.showSheet(sheet);
    }

    private RadioButton addOption(Activity a,RadioGroup group,String label,int value) {
        RadioButton option=new RadioButton(a);
        option.setId(View.generateViewId());
        option.setTag(value);
        option.setText(label);
        option.setMinHeight(UiKit.dp(a,44));
        option.setTextColor(UiKit.INK);
        group.addView(option);
        return option;
    }

    static String courseLabel(String name) {
        return "选择课程 · "+(name==null||name.isEmpty()?"全部课程":name);
    }

    static Map<String,String> courseNames(List<ActivityFeed.Entry> cached,int type) {
        Map<String,String> names=new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        if(cached==null) return names;
        for(ActivityFeed.Entry entry:cached) {
            if(type!=0&&entry.type()!=type) continue;
            String name=ActivityFeed.label(entry.raw,"courseName","");
            if(!name.isEmpty()) names.putIfAbsent(name,name);
        }
        return names;
    }

    private Dialog showCoursePicker(Map<String,String> names,String selected,Consumer<String> choose) {
        Activity a=host.activity();
        UiKit.Sheet picker=UiKit.createSheet(a,"选择课程",names.isEmpty()?"本机暂无可选课程":"选择后返回筛选卡片。",false);
        List<String> options=new ArrayList<>();
        options.add("");
        options.addAll(names.values());
        for(String name:options) {
            String label=name.isEmpty()?"全部课程":name;
            boolean checked=name.equalsIgnoreCase(selected);
            Button option=UiKit.button(a,label,checked,()->{
                picker.dialog.dismiss();
                choose.accept(name);
            });
            option.setMinimumHeight(UiKit.dp(a,44));
            option.setSelected(checked);
            if(checked) option.setContentDescription(label+"，已选中");
            picker.panel.addView(option,UiKit.lp(a,-1,-2));
            UiKit.gap(a,picker.panel,8);
        }
        host.showSheet(picker);
        return picker.dialog;
    }
}
