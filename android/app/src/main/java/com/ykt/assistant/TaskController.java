package com.ykt.assistant;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.Gravity;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.TimePicker;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.IOException;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Encapsulates remote ykt-tasks server connection, scheduled check-in list, detail, editor, and credential refresh. */
final class TaskController {
    private static final boolean TASK_DEMO=false;
    private static final String[] TASK_DAYS={"周一","周二","周三","周四","周五","周六","周日"};

    interface Task<T> { T get() throws Exception; }
    interface Done<T> { void accept(T value) throws Exception; }
    interface Fail { void accept(Exception error); }

    interface Host {
        Activity activity();
        SharedPreferences prefs();
        AccountStore accounts();
        boolean isLoggedIn();
        int accountEpoch();
        SyncSettings syncSettings();
        RainApi createSavedAccountClient(AccountStore.Account account) throws Exception;
        void showSheet(UiKit.Sheet sheet);
        void toast(String message);
        String error(Exception error);
        String formatTime(long millis);
        <T> void runWork(Task<T> task,Done<T> done,Fail fail);
    }

    private final Host host;
    private final Map<String,JSONObject> demoTasks=new LinkedHashMap<>();

    TaskController(Host host) {
        this.host=host;
    }

    void openTaskSettings() {
        Activity a=host.activity();
        SharedPreferences prefs=host.prefs();
        YktTasks.Settings settings=new YktTasks.Settings(a);
        UiKit.Sheet sheet=UiKit.createSheet(a,"定时签到",TASK_DEMO?"离线演示。连接和任务均在本机模拟":"连接你部署的 ykt-tasks 服务器",false);
        EditText address=UiKit.loginField(a,"服务器 HTTPS 地址",false);
        String previousAddress=TASK_DEMO?prefs.getString("demo_task_server","https://tasks.example.invalid"):settings.address();
        address.setText(previousAddress);
        address.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_URI);
        sheet.panel.addView(address);
        UiKit.gap(a,sheet.panel,8);
        EditText token=UiKit.loginField(a,"访问令牌",true);
        token.setSaveEnabled(false);
        String tokenHint=TASK_DEMO?"访问令牌（演示可留空）":"访问令牌";
        Runnable updateHint=()->token.setHint(!TASK_DEMO&&settings.hasTokenFor(address.getText().toString())
            ?"已保存访问令牌，留空继续使用":tokenHint);
        updateHint.run();
        address.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence value,int start,int count,int after) {}
            @Override public void onTextChanged(CharSequence value,int start,int before,int count) { updateHint.run(); }
            @Override public void afterTextChanged(Editable value) {}
        });
        sheet.panel.addView(token);
        UiKit.gap(a,sheet.panel,10);
        TextView status=UiKit.text(a,"",12,UiKit.MUTED,false);
        sheet.panel.addView(status);
        Button connect=UiKit.button(a,"连接服务器",true,()->{});
        connect.setOnClickListener(v->{
            String endpoint=address.getText().toString(),secret=token.getText().toString().trim();
            taskBusy(sheet,connect,true);
            address.setEnabled(false);
            token.setEnabled(false);
            status.setText("正在验证服务器…");
            host.runWork(()->{
                YktTasks configured=TASK_DEMO?new YktTasks(endpoint,secret.isEmpty()?"offline-demo-token-0000000000000":secret)
                    :settings.client(endpoint,secret);
                YktTasks client=TASK_DEMO?YktTasks.offline(demoTasks):configured;
                JSONObject config=client.config();
                JSONArray items=client.list();
                if(TASK_DEMO) prefs.edit().putString("demo_task_server",configured.label()).apply();
                else settings.save(configured);
                return new Object[]{client,config,items};
            },result->{
                if(!sheet.dialog.isShowing()) return;
                token.setText("");
                sheet.dialog.dismiss();
                showTasks((YktTasks)result[0],(JSONObject)result[1],(JSONArray)result[2]);
            },failure->{
                if(sheet.dialog.isShowing()) {
                    taskBusy(sheet,connect,false);
                    address.setEnabled(true);
                    token.setEnabled(true);
                    status.setText(host.error(failure));
                }
            });
        });
        sheet.dialog.setOnDismissListener(d->token.setText(""));
        sheet.panel.addView(connect);
        host.showSheet(sheet);
    }

    private void loadTasks(YktTasks client) {
        host.runWork(()->new Object[]{client.config(),client.list()},
            result->showTasks(client,(JSONObject)result[0],(JSONArray)result[1]),
            e->host.toast(host.error(e)));
    }

    private void showTasks(YktTasks client,JSONObject config,JSONArray items) {
        Activity a=host.activity();
        UiKit.Sheet sheet=UiKit.createSheet(a,"定时签到任务",client.label()+" · 北京时间",false);
        sheet.panel.addView(UiKit.button(a,"新建定时签到",true,()->{
            if(!host.isLoggedIn()) { host.toast("请先登录雨课堂"); return; }
            sheet.dialog.dismiss();
            chooseTaskAccounts(client,config);
        }));
        UiKit.gap(a,sheet.panel,8);
        sheet.panel.addView(UiKit.button(a,"刷新任务",false,()->{ sheet.dialog.dismiss(); loadTasks(client); }));
        if(items.length()==0) {
            UiKit.gap(a,sheet.panel,10);
            sheet.panel.addView(UiKit.text(a,"暂无定时签到任务",13,UiKit.MUTED,false));
        }
        for(int i=0;i<items.length();i++) {
            JSONObject task=items.optJSONObject(i);
            if(task==null) continue;
            LinearLayout card=UiKit.compactCard(a);
            card.addView(UiKit.text(a,task.optString("name","定时签到"),14,UiKit.INK,true));
            UiKit.gap(a,card,6);
            String status="paused".equals(task.optString("status"))?"凭证失效 · 已暂停":"等待执行";
            JSONArray nodes=task.optJSONArray("nodes");
            card.addView(UiKit.text(a,status+" · "+task.optInt("accountCount")+" 个账号 · "+(nodes==null?0:nodes.length())+" 个时段",12,UiKit.MUTED,false));
            UiKit.gap(a,card,8);
            card.addView(UiKit.button(a,"查看任务",false,()->{ sheet.dialog.dismiss(); showTaskDetail(client,config,task); }));
            UiKit.gap(a,sheet.panel,10);
            sheet.panel.addView(card);
        }
        host.showSheet(sheet);
    }

    private void showTaskDetail(YktTasks client,JSONObject config,JSONObject task) {
        Activity a=host.activity();
        UiKit.Sheet sheet=UiKit.createSheet(a,task.optString("name","定时签到"),client.label()+" · 北京时间",false);
        JSONArray nodes=task.optJSONArray("nodes"),results=task.optJSONArray("results");
        if(nodes!=null) for(int i=0;i<nodes.length();i++) {
            JSONObject node=nodes.optJSONObject(i);
            if(node==null) continue;
            int day=node.optInt("weekday");
            JSONArray courses=node.optJSONArray("courseIds");
            if(day>=1&&day<=7&&courses!=null) {
                sheet.panel.addView(UiKit.text(a,TASK_DAYS[day-1]+" "+node.optString("time")+" · "+courses.length()+" 门课",13,UiKit.INK,false));
                UiKit.gap(a,sheet.panel,6);
            }
        }
        if(results!=null) for(int i=results.length()-1;i>=0;i--) {
            JSONObject result=results.optJSONObject(i);
            if(result==null) continue;
            String state;
            switch(result.optString("state")) {
                case "submitted": state="已提交"; break;
                case "pending_confirmation": state="提交结果待确认"; break;
                case "authorization_required": state="凭证已失效"; break;
                case "rejected": state="雨课堂拒绝签到"; break;
                default: state="雨课堂请求失败";
            }
            sheet.panel.addView(UiKit.text(a,host.formatTime(result.optLong("at"))+" · "+state,12,UiKit.MUTED,false));
            UiKit.gap(a,sheet.panel,4);
        }
        if(!TASK_DEMO&&host.isLoggedIn()&&task.optJSONArray("accountKeys")!=null) {
            sheet.panel.addView(UiKit.button(a,"更新账号凭证",false,()->{
                sheet.dialog.dismiss();
                refreshTaskCredentials(client,config,task);
            }));
            UiKit.gap(a,sheet.panel,8);
        }
        sheet.panel.addView(UiKit.button(a,"取消任务",false,()->{
            UiKit.Sheet confirmation=UiKit.createSheet(a,"取消定时签到",task.optString("name","定时签到"),false);
            Button confirm=UiKit.button(a,"确认取消任务",true,()->{});
            confirm.setOnClickListener(v->{
                taskBusy(confirmation,confirm,true);
                host.runWork(()->{ client.cancel(task.optString("id")); return true; },ignored->{
                    confirmation.dialog.dismiss(); sheet.dialog.dismiss(); loadTasks(client);
                },failure->{ taskBusy(confirmation,confirm,false); host.toast(host.error(failure)); });
            });
            confirmation.panel.addView(confirm);
            host.showSheet(confirmation);
        }));
        UiKit.gap(a,sheet.panel,8);
        sheet.panel.addView(UiKit.button(a,"返回任务列表",true,()->{ sheet.dialog.dismiss(); loadTasks(client); }));
        host.showSheet(sheet);
    }

    private void refreshTaskCredentials(YktTasks client,JSONObject config,JSONObject task) {
        Activity a=host.activity();
        JSONArray keys=task.optJSONArray("accountKeys");
        if(keys==null||keys.length()==0) return;
        List<AccountStore.Account> current=host.accounts().list(),selected=new ArrayList<>();
        for(int i=0;i<keys.length();i++) {
            String key=keys.optString(i);
            for(AccountStore.Account account:current)
                if(key.equals(account.service+":"+account.uid)) { selected.add(account); break; }
        }
        if(selected.size()!=keys.length()) {
            host.toast("请先在账号管理中重新登录任务使用的全部账号");
            loadTasks(client);
            return;
        }
        UiKit.Sheet sheet=UiKit.createSheet(a,"更新账号凭证","将所列雨课堂账号的最新 Cookie 发送至 "+client.label(),false);
        for(AccountStore.Account account:selected) {
            sheet.panel.addView(UiKit.text(a,taskAccountLabel(account),13,UiKit.INK,false));
            UiKit.gap(a,sheet.panel,6);
        }
        Button confirm=UiKit.button(a,"确认更新",true,()->{});
        confirm.setOnClickListener(v->submitTask(sheet,confirm,null,client,task,selected));
        sheet.panel.addView(confirm);
        host.showSheet(sheet);
    }

    static String taskAccountLabel(AccountStore.Account account) {
        return account.name+" · "+RainApi.SERVICES[account.service];
    }

    private CheckBox taskChoice(Context c,String label,boolean checked) {
        CheckBox choice=new CheckBox(c);
        choice.setText(label);
        choice.setTextColor(UiKit.INK);
        choice.setButtonTintList(ColorStateList.valueOf(UiKit.GREEN));
        choice.setMinHeight(UiKit.dp(c,44));
        choice.setChecked(checked);
        return choice;
    }

    private void chooseTaskAccounts(YktTasks client,JSONObject config) {
        Activity a=host.activity();
        SyncSettings sync=host.syncSettings();
        AccountStore.Account current=sync==null?null:host.accounts().get(sync.active);
        if(current==null) { host.toast("请先登录雨课堂"); return; }
        UiKit.Sheet sheet=UiKit.createSheet(a,"同步请求","",false);
        LinearLayout accountCard=UiKit.compactCard(a);
        accountCard.addView(UiKit.text(a,taskAccountLabel(current),13,UiKit.INK,true));
        sheet.panel.addView(accountCard);
        SyncControls controls=sync.eligible().isEmpty()?null:new SyncControls(a,sync,SyncSettings.CHECKIN,null);
        if(controls!=null) {
            UiKit.gap(a,sheet.panel,8);
            sheet.panel.addView(controls);
        }
        UiKit.gap(a,sheet.panel,10);
        Button next=UiKit.button(a,"继续设置签到",true,()->{});
        next.setOnClickListener(v->{
            List<AccountStore.Account> selected=new ArrayList<>();
            selected.add(current);
            if(sync.enabled(SyncSettings.CHECKIN)) selected.addAll(sync.selected(SyncSettings.CHECKIN));
            int max=config.optJSONObject("limits").optInt("accountsPerTask");
            if(selected.isEmpty()||selected.size()>max) { host.toast("请选择 1～"+max+" 个账号"); return; }
            taskBusy(sheet,next,true);
            if(controls!=null) controls.setEnabled(false);
            host.runWork(()->{
                Map<String,String> courses=new LinkedHashMap<>();
                for(AccountStore.Account account:selected) {
                    try(RainApi api=host.createSavedAccountClient(account)) {
                        JSONArray data=TASK_DEMO?api.courses().getJSONArray("courses"):api.learningCourses();
                        for(int i=0;i<data.length();i++) {
                            JSONObject course=data.optJSONObject(i);
                            if(course==null) continue;
                            String id=course.optString("course_id");
                            if(TASK_DEMO||id.matches("[0-9]{1,30}")) courses.putIfAbsent(id,course.optString("course_name","课程 "+id));
                        }
                    }
                }
                return courses;
            },courses->{
                if(!sheet.dialog.isShowing()) return;
                taskBusy(sheet,next,false);
                if(controls!=null) controls.setEnabled(true);
                if(courses.isEmpty()) { host.toast("所选账号没有可用课程"); return; }
                sheet.dialog.dismiss();
                showTaskEditor(client,config,selected,courses);
            },failure->{
                if(sheet.dialog.isShowing()) {
                    taskBusy(sheet,next,false);
                    if(controls!=null) controls.setEnabled(true);
                    host.toast("无法读取所选账号的课程，请重新登录后再试");
                }
            });
        });
        sheet.panel.addView(next);
        host.showSheet(sheet);
    }

    private void taskBusy(UiKit.Sheet sheet,Button action,boolean busy) {
        action.setEnabled(!busy);
        sheet.close.setEnabled(!busy);
        sheet.dialog.setCancelable(!busy);
    }

    private EditText taskField(Activity a,LinearLayout parent,String label,String value,int type) {
        UiKit.gap(a,parent,8);
        if(!label.isEmpty()) parent.addView(UiKit.text(a,label,12,UiKit.MUTED,false));
        EditText input=UiKit.loginField(a,label,false);
        input.setInputType(type);
        input.setText(value);
        parent.addView(input);
        return input;
    }

    private final class TaskNode {
        int weekday=1;
        String time="";
        final Set<String> courses=new LinkedHashSet<>();

        TaskNode(Activity a,LinearLayout panel) {
            Button day=UiKit.button(a,TASK_DAYS[0],false,()->{});
            day.setContentDescription("选择星期："+TASK_DAYS[0]);
            day.setOnClickListener(v->{
                UiKit.Sheet picker=UiKit.createSheet(a,"选择星期","",true);
                for(int i=0;i<TASK_DAYS.length;i++) {
                    final int number=i+1;
                    Button option=UiKit.button(a,TASK_DAYS[i],number==weekday,()->{
                        weekday=number;
                        day.setText(TASK_DAYS[number-1]);
                        day.setContentDescription("选择星期："+TASK_DAYS[number-1]);
                        picker.dialog.dismiss();
                    });
                    option.setSelected(number==weekday);
                    picker.panel.addView(option);
                    if(i<TASK_DAYS.length-1) UiKit.gap(a,picker.panel,6);
                }
                host.showSheet(picker);
            });
            panel.addView(day);
            UiKit.gap(a,panel,8);
            Button timeButton=UiKit.button(a,"选择时间",false,()->{});
            timeButton.setContentDescription("选择北京时间");
            timeButton.setOnClickListener(v->{
                UiKit.Sheet picker=UiKit.createSheet(a,"选择时间","北京时间",true);
                TimePicker clock=new TimePicker(a);
                clock.setIs24HourView(true);
                LocalTime selected=time.isEmpty()?LocalTime.of(8,0):LocalTime.parse(time);
                clock.setHour(selected.getHour());
                clock.setMinute(selected.getMinute());
                picker.panel.addView(clock,UiKit.lp(a,-1,-2));
                UiKit.gap(a,picker.panel,8);
                picker.panel.addView(UiKit.button(a,"使用所选时间",true,()->{
                    clock.clearFocus();
                    time=String.format(Locale.ROOT,"%02d:%02d",clock.getHour(),clock.getMinute());
                    timeButton.setText(time);
                    timeButton.setContentDescription("选择北京时间："+time);
                    picker.dialog.dismiss();
                }));
                host.showSheet(picker);
            });
            panel.addView(timeButton);
        }
    }

    private void showTaskEditor(YktTasks client,JSONObject config,List<AccountStore.Account> selected,Map<String,String> courses) {
        Activity a=host.activity();
        JSONObject limits=config.optJSONObject("limits");
        int nodeLimit=limits.optInt("nodes"),courseLimit=limits.optInt("coursesPerNode");
        UiKit.Sheet sheet=UiKit.createSheet(a,"新建定时签到","",true);
        for(AccountStore.Account account:selected) sheet.panel.addView(UiKit.text(a,taskAccountLabel(account),13,UiKit.INK,false));
        EditText name=taskField(a,sheet.panel,"","定时签到",InputType.TYPE_CLASS_TEXT);
        name.setContentDescription("任务名称");
        LinearLayout nodes=UiKit.column(a);
        UiKit.gap(a,sheet.panel,10);
        sheet.panel.addView(nodes);
        List<TaskNode> entries=new ArrayList<>();
        Button add=UiKit.button(a,"添加时段",false,()->{});
        add.setOnClickListener(v->{ if(entries.size()<nodeLimit) addTaskNode(a,nodes,entries,courses,courseLimit,nodeLimit,add); });
        addTaskNode(a,nodes,entries,courses,courseLimit,nodeLimit,add);
        sheet.panel.addView(add);
        UiKit.gap(a,sheet.panel,16);
        sheet.panel.addView(UiKit.text(a,"轮询设置",15,UiKit.INK,true));
        LinearLayout timing=UiKit.row(a),window=UiKit.row(a);
        timing.setGravity(Gravity.TOP);
        window.setGravity(Gravity.TOP);
        sheet.panel.addView(timing,UiKit.lp(a,-1,-2));
        sheet.panel.addView(window,UiKit.lp(a,-1,-2));
        EditText interval=taskPollField(a,timing,"轮询间隔（秒）","30");
        EditText wait=taskPollField(a,timing,"发现后等待（秒）","0");
        EditText before=taskPollField(a,window,"提前开启（分钟）","5");
        EditText after=taskPollField(a,window,"延后结束（分钟）","5");
        UiKit.gap(a,sheet.panel,8);
        TextView status=UiKit.text(a,"",12,UiKit.ATTENDANCE_WARNING,false);
        sheet.panel.addView(status);
        sheet.panel.addView(UiKit.text(a,TASK_DEMO?"任务使用离线模拟数据":
            "点击创建会将上方所选账号的雨课堂 Cookie 发送至 "+client.label(),12,UiKit.MUTED,false));
        UiKit.gap(a,sheet.panel,8);
        Button save=UiKit.button(a,"创建定时签到",true,()->{});
        String[] previous={null,null};
        save.setOnClickListener(v->{
            try {
                String title=name.getText().toString().trim();
                if(title.isEmpty()||title.length()>80) throw new IllegalArgumentException("任务名称须为 1～80 字符");
                int seconds=taskNumber(interval,limits.optInt("maxIntervalSeconds"),"轮询间隔");
                if(seconds==0) throw new IllegalArgumentException("轮询间隔至少为 1 秒");
                JSONObject poll=RainApi.object("intervalSeconds",seconds,
                    "waitSeconds",taskNumber(wait,limits.optInt("maxWaitSeconds"),"等待秒数"),
                    "beforeMinutes",taskNumber(before,limits.optInt("minutesBeforeOrAfter"),"提前分钟数"),
                    "afterMinutes",taskNumber(after,limits.optInt("minutesBeforeOrAfter"),"延后分钟数"));
                JSONArray schedule=new JSONArray();
                Set<String> timeSlots=new HashSet<>();
                for(TaskNode node:entries) {
                    int weekday=node.weekday;
                    String time=node.time;
                    if(time.isEmpty()||node.courses.isEmpty())
                        throw new IllegalArgumentException("每个时段须选择时间和课程");
                    if(!timeSlots.add(weekday+":"+time)) throw new IllegalArgumentException("相同星期和时间请合并");
                    schedule.put(RainApi.object("weekday",weekday,"time",time,"courseIds",new JSONArray(node.courses)));
                }
                JSONObject task=RainApi.object("name",title,"nodes",schedule,"poll",poll);
                String signature=task.toString();
                if(!signature.equals(previous[0])) { previous[0]=signature; previous[1]=UUID.randomUUID().toString(); }
                task.put("id",previous[1]);
                submitTask(sheet,save,status,client,task,selected);
            } catch(IllegalArgumentException failure) {
                status.setText(failure.getMessage());
            } catch(Exception failure) {
                status.setText("无法读取定时签到设置");
            }
        });
        sheet.panel.addView(save);
        host.showSheet(sheet);
    }

    private EditText taskPollField(Activity a,LinearLayout row,String label,String value) {
        LinearLayout field=UiKit.column(a);
        LinearLayout.LayoutParams params=new LinearLayout.LayoutParams(0,-2,1);
        if(row.getChildCount()>0) params.leftMargin=UiKit.dp(a,10);
        row.addView(field,params);
        return taskField(a,field,label,value,InputType.TYPE_CLASS_NUMBER);
    }

    static int taskNumber(EditText field,int max,String label) {
        try {
            int value=Integer.parseInt(field.getText().toString().trim());
            if(value>=0&&value<=max) return value;
        } catch(NumberFormatException ignored) {}
        throw new IllegalArgumentException(label+"须为 0～"+max+" 的整数");
    }

    private void addTaskNode(Activity a,LinearLayout list,List<TaskNode> entries,Map<String,String> courses,int courseLimit,int nodeLimit,Button add) {
        LinearLayout card=UiKit.compactCard(a);
        TaskNode node=new TaskNode(a,card);
        entries.add(node);
        UiKit.gap(a,card,8);
        Button select=UiKit.button(a,"选择课程",false,()->{});
        select.setOnClickListener(v->{
            UiKit.Sheet picker=UiKit.createSheet(a,"选择课程","每个时段最多 "+courseLimit+" 门课",false);
            Set<String> choices=new LinkedHashSet<>(node.courses);
            courses.forEach((id,label)->{
                CheckBox option=taskChoice(a,label,choices.contains(id));
                option.setOnCheckedChangeListener((view,checked)->{
                    if(!checked) choices.remove(id);
                    else if(choices.size()>=courseLimit) { option.setChecked(false); host.toast("已达到每个时段的课程上限"); }
                    else choices.add(id);
                });
                picker.panel.addView(option);
            });
            UiKit.gap(a,picker.panel,10);
            picker.panel.addView(UiKit.button(a,"使用所选课程",true,()->{
                node.courses.clear();
                node.courses.addAll(choices);
                select.setText(choices.isEmpty()?"选择课程":"已选 "+choices.size()+" 门课程");
                picker.dialog.dismiss();
            }));
            host.showSheet(picker);
        });
        card.addView(select);
        UiKit.gap(a,card,8);
        card.addView(UiKit.button(a,"移除时段",false,()->{
            if(entries.size()==1) { host.toast("请保留至少一个时段"); return; }
            entries.remove(node); list.removeView(card); add.setEnabled(true);
        }));
        LinearLayout.LayoutParams margin=UiKit.lp(a,-1,-2);
        margin.bottomMargin=UiKit.dp(a,10);
        list.addView(card,margin);
        add.setEnabled(entries.size()<nodeLimit);
    }

    private void submitTask(UiKit.Sheet sheet,Button save,TextView status,YktTasks client,JSONObject task,List<AccountStore.Account> selected) {
        taskBusy(sheet,save,true);
        if(status!=null) status.setText("正在保存任务…");
        int epoch=host.accountEpoch();
        host.runWork(()->{
            JSONArray credentials=new JSONArray();
            for(AccountStore.Account account:selected) {
                String cookie="";
                if(!TASK_DEMO) try(RainApi source=host.createSavedAccountClient(account)) { cookie=source.loginCookieHeader(); }
                credentials.put(RainApi.object("service",account.service,"userId",account.uid,"cookie",cookie));
            }
            if(epoch!=host.accountEpoch()) throw new IOException("账号已切换，请重新选择");
            client.save(RainApi.object("id",task.getString("id"),"name",task.getString("name"),"nodes",task.getJSONArray("nodes"),
                "poll",task.getJSONObject("poll"),"accounts",credentials));
            return true;
        },ignored->{
            if(sheet.dialog.isShowing()) { sheet.dialog.dismiss(); loadTasks(client); }
        },failure->{
            if(sheet.dialog.isShowing()) {
                taskBusy(sheet,save,false);
                if(status==null) host.toast(host.error(failure));
                else status.setText(host.error(failure));
            }
        });
    }
}
