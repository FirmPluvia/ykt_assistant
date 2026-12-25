package com.ykt.assistant;

import android.app.Activity;
import android.app.Dialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.Typeface;
import android.graphics.drawable.RippleDrawable;
import android.os.Build;
import android.os.Handler;
import android.os.PersistableBundle;
import android.os.SystemClock;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import org.json.JSONObject;
import java.util.HashMap;
import java.util.Map;
import java.util.function.IntConsumer;

/** Encapsulates QR login, password/SMS credential login, Cookie login, Cookie viewer, and service picker UI. */
final class AuthController {
    interface Task<T> { T get() throws Exception; }
    interface Done<T> { void accept(T value) throws Exception; }
    interface Fail { void accept(Exception error); }

    interface Host {
        Activity activity();
        Handler ui();
        SharedPreferences prefs();
        SessionVault vault();
        LessonCache lessonCache();
        RainApi api();
        void setApi(RainApi api);
        JSONObject user();
        boolean isBlockedForLogin();
        boolean isBlockedForCookieLogin();
        boolean isBlockedForAccountLogin();
        int nextLoginEpoch();
        int loginEpoch();
        void bumpAccountEpochAndResetBusy();
        RainApi configureApi(RainApi client);
        RainApi createLoginClient(int service,RainApi.CookieStorage storage) throws Exception;
        Dialog showHumanVerification(RainApi client,HumanVerification.Callback callback);
        void retire(RainApi client);
        void resetAccount(boolean explicitLogout);
        void loginSuccess(JSONObject profile,RainApi client);
        void maybeRestoreAddedAccount();
        void showSheet(UiKit.Sheet sheet);
        void toast(String message);
        String error(Exception error);
        <T> void runWork(Task<T> task,Done<T> done,Fail fail);
        void syncAuthState(Dialog loginDialog,Dialog cookieDialog,QrLoginController qrController);
    }

    private final Host host;
    private Dialog loginDialog;
    private Dialog cookieDialog;
    private QrLoginController qrController;

    AuthController(Host host) {
        this.host=host;
    }

    private void publishState() {
        host.syncAuthState(loginDialog,cookieDialog,qrController);
    }

    boolean hasOpenAuthDialog() {
        return loginDialog!=null||cookieDialog!=null;
    }

    void closeAll() {
        if(qrController!=null) { qrController.close(); qrController=null; }
        if(cookieDialog!=null) { cookieDialog.dismiss(); cookieDialog=null; }
        if(loginDialog!=null) { loginDialog.dismiss(); loginDialog=null; }
        publishState();
    }

    private ImageButton cardHeader(Activity a,LinearLayout panel,String title,Dialog dialog,int size) {
        LinearLayout header=UiKit.row(a);
        header.setGravity(Gravity.TOP);
        TextView heading=UiKit.text(a,title,size,UiKit.INK,true);
        heading.setMinHeight(UiKit.dp(a,44));
        heading.setGravity(Gravity.CENTER_VERTICAL);
        header.addView(heading,new LinearLayout.LayoutParams(0,-2,1));
        ImageButton close=CardDialog.closeButton(a,dialog,title);
        LinearLayout.LayoutParams params=UiKit.lp(a,44,44);
        params.leftMargin=UiKit.dp(a,10);
        header.addView(close,params);
        panel.addView(header,UiKit.lp(a,-1,-2));
        return close;
    }

    private EditText loginField(Activity a,String hint,boolean secret) {
        EditText input=new EditText(a);
        input.setHint(hint);
        input.setContentDescription(hint);
        input.setTextSize(14);
        input.setTextColor(UiKit.INK);
        input.setHintTextColor(UiKit.MUTED);
        input.setSingleLine(true);
        input.setPadding(UiKit.dp(a,14),UiKit.dp(a,12),UiKit.dp(a,14),UiKit.dp(a,12));
        input.setBackground(UiKit.bg(a,UiKit.WHITE,12,UiKit.LINE));
        input.setSaveEnabled(false);
        input.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS);
        input.setInputType(secret
            ?InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD
            :InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS);
        return input;
    }

    private TextView pill(Activity a,String value,int color,int background) {
        TextView t=UiKit.text(a,value,11,color,true);
        t.setPadding(UiKit.dp(a,10),UiKit.dp(a,5),UiKit.dp(a,10),UiKit.dp(a,5));
        t.setBackground(UiKit.bg(a,background,20,0));
        t.setGravity(Gravity.CENTER);
        return t;
    }

    Dialog chooseService(int current,IntConsumer selected) {
        Activity a=host.activity();
        UiKit.Sheet card=UiKit.createSheet(a,"选择雨课堂版本","请选择与你的官方账号一致的版本",false);
        Dialog picker=card.dialog;
        LinearLayout sheet=card.panel;
        String[] descriptions={"标准版课堂服务","荷塘版课堂服务","长江版课堂服务","黄河版课堂服务"};
        for(int i=0;i<RainApi.SERVICES.length;i++) {
            final int index=i;
            boolean active=i==current;
            LinearLayout option=UiKit.row(a);
            option.setPadding(UiKit.dp(a,16),UiKit.dp(a,14),UiKit.dp(a,16),UiKit.dp(a,14));
            option.setSelected(active);
            option.setFocusable(true);
            option.setBackground(new RippleDrawable(ColorStateList.valueOf(0x142c5846),UiKit.bg(a,active?UiKit.PALE:UiKit.WHITE,16,active?0:UiKit.LINE),UiKit.bg(a,UiKit.WHITE,16,0)));
            LinearLayout names=UiKit.column(a);
            names.addView(UiKit.text(a,RainApi.SERVICES[i],15,active?UiKit.GREEN:UiKit.INK,true));
            UiKit.gap(a,names,7);
            names.addView(UiKit.text(a,descriptions[i],11,UiKit.MUTED,false));
            option.addView(names,new LinearLayout.LayoutParams(0,-2,1));
            option.addView(new UiKit.StrokeIcon(a,active?5:6,active?UiKit.GREEN:0xffbdcbb6),UiKit.lp(a,24,24));
            option.setContentDescription(RainApi.SERVICES[i]+(active?"，已选择":""));
            option.setOnClickListener(v->{ selected.accept(index); picker.dismiss(); });
            option.setMinimumHeight(UiKit.dp(a,72));
            sheet.addView(option,UiKit.lp(a,-1,-2));
            UiKit.gap(a,sheet,10);
        }
        host.showSheet(card);
        return picker;
    }

    private void addLoginAlternatives(Activity a,LinearLayout form,Button... choices) {
        UiKit.gap(a,form,16);
        form.addView(UiKit.text(a,"使用其他方式登录",11,UiKit.MUTED,false));
        UiKit.gap(a,form,8);
        LinearLayout alternatives=UiKit.row(a);
        for(Button choice:choices) {
            choice.setTextSize(11);
            choice.setPadding(UiKit.dp(a,5),0,UiKit.dp(a,5),0);
            LinearLayout.LayoutParams params=new LinearLayout.LayoutParams(0,UiKit.dp(a,44),1);
            if(alternatives.getChildCount()>0) params.leftMargin=UiKit.dp(a,6);
            alternatives.addView(choice,params);
        }
        form.addView(alternatives);
    }

    void openCookieSettings() {
        if(cookieDialog!=null&&cookieDialog.isShowing()) return;
        RainApi api=host.api();
        if(host.user()==null||api==null||api.isClosed()) { host.toast("请先登录账号，再管理 Cookie"); return; }
        Activity a=host.activity();
        UiKit.Sheet sheet=UiKit.createSheet(a,"管理 Cookie","当前账号的登录 Cookie，仅供查看和复制。",false);
        cookieDialog=sheet.dialog;
        publishState();
        sheet.panel.addView(pill(a,RainApi.SERVICES[host.prefs().getInt("service",0)],UiKit.GREEN,UiKit.PALE));
        UiKit.gap(a,sheet.panel,14);
        EditText input=loginField(a,"当前 Cookie",false);
        input.setSingleLine(false);
        input.setMinLines(3);
        input.setMaxLines(6);
        input.setGravity(Gravity.TOP);
        input.setTextSize(12);
        input.setTypeface(Typeface.MONOSPACE);
        input.setKeyListener(null);
        input.setTextIsSelectable(true);
        input.setText(api.loginCookieHeader());
        sheet.panel.addView(input,UiKit.lp(a,-1,-2));
        UiKit.gap(a,sheet.panel,14);
        TextView status=UiKit.text(a,"",12,UiKit.MUTED,false);
        sheet.panel.addView(status);
        UiKit.gap(a,sheet.panel,10);
        sheet.panel.addView(UiKit.button(a,"复制 Cookie",true,()->{
            if(input.getText().length()==0) { status.setText("当前没有可复制的 Cookie"); return; }
            ClipboardManager clipboard=(ClipboardManager)a.getSystemService(Context.CLIPBOARD_SERVICE);
            if(clipboard==null) { status.setText("无法访问剪贴板"); return; }
            ClipData data=ClipData.newPlainText("雨课堂 Cookie",input.getText().toString());
            if(Build.VERSION.SDK_INT>=33) {
                PersistableBundle extras=new PersistableBundle();
                extras.putBoolean("android.content.extra.IS_SENSITIVE",true);
                data.getDescription().setExtras(extras);
            }
            clipboard.setPrimaryClip(data);
            status.setText("Cookie 已复制");
        }));
        sheet.dialog.setOnDismissListener(d->{
            input.setText("");
            if(cookieDialog==sheet.dialog) { cookieDialog=null; publishState(); }
        });
        host.showSheet(sheet);
    }

    void openCookieLogin() {
        if(cookieDialog!=null&&cookieDialog.isShowing()) return;
        if(host.isBlockedForCookieLogin()) { host.toast("请先完成当前任务"); return; }
        SharedPreferences prefs=host.prefs();
        final int[] service={prefs.getInt("service",0)};
        if(host.user()!=null) { host.toast("请先在账号管理中添加账号，或退出当前账号"); return; }
        Activity a=host.activity();
        UiKit.Sheet sheet=UiKit.createSheet(a,"Cookie 登录","选择雨课堂版本，粘贴 Cookie 后登录。",false);
        cookieDialog=sheet.dialog;
        publishState();
        Button server=UiKit.button(a,RainApi.SERVICES[service[0]],false,()->{});
        server.setContentDescription("Cookie 登录服务器");
        sheet.panel.addView(server);
        UiKit.gap(a,sheet.panel,14);
        EditText input=loginField(a,"Cookie 内容",false);
        input.setSingleLine(false);
        input.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_MULTI_LINE|InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        input.setMinLines(4);
        input.setMaxLines(7);
        input.setGravity(Gravity.TOP);
        input.setTypeface(Typeface.MONOSPACE);
        input.setTextSize(12);
        sheet.panel.addView(input,UiKit.lp(a,-1,-2));
        UiKit.gap(a,sheet.panel,10);
        TextView status=UiKit.text(a,"",12,UiKit.MUTED,false);
        sheet.panel.addView(status);
        UiKit.gap(a,sheet.panel,14);
        Button use=UiKit.button(a,"使用 Cookie 登录",true,()->{});
        use.setTag("cookie-login-action");
        sheet.panel.addView(use);
        class CookieFlow {
            boolean closed,busy,transferring;
            RainApi client;
            Dialog picker;
            void load() { input.setText(""); status.setText(""); }
            void enabled(boolean value) { busy=!value; input.setEnabled(value); server.setEnabled(value); use.setEnabled(value); }
            String value() {
                try { return LoginCookies.normalize(input.getText().toString()); }
                catch(IllegalArgumentException e) { status.setText(e.getMessage()); return null; }
            }
            void login() {
                if(busy||closed) return;
                if(host.user()!=null) { use.setVisibility(View.GONE); return; }
                String value=value();
                if(value==null) return;
                try {
                    client=host.configureApi(host.createLoginClient(service[0],new LoginCookies.Memory()));
                    client.importLoginCookies(value);
                } catch(Exception e) {
                    host.retire(client);
                    status.setText("无法创建 Cookie 登录会话，请检查内容后重试");
                    return;
                }
                RainApi candidate=client;
                int selected=service[0];
                enabled(false);
                status.setText("正在校验 Cookie…");
                host.runWork(()->{
                    JSONObject profile=candidate.profile();
                    if(!candidate.hasCookies()) throw new RainApi.Failure("Cookie 已失效，请重新获取后登录",401);
                    return profile;
                },profile->{
                    if(closed||client!=candidate||!sheet.dialog.isShowing()) { host.retire(candidate); return; }
                    transferring=true;
                    prefs.edit().putInt("service",selected).apply();
                    host.resetAccount(false);
                    host.retire(host.api());
                    try {
                        candidate.configure(host.lessonCache().session());
                        candidate.promoteSession(host.vault().session());
                        host.loginSuccess(profile,candidate);
                    } catch(Exception e) {
                        host.retire(candidate);
                        host.toast("无法保存登录会话，请重试 Cookie 登录");
                    }
                },e->{
                    host.retire(candidate);
                    if(!closed&&sheet.dialog.isShowing()) {
                        enabled(true);
                        status.setText("Cookie 校验失败："+host.error(e));
                    }
                });
            }
            void close() {
                closed=true;
                if(picker!=null) picker.dismiss();
                if(!transferring) host.retire(client);
                input.setText("");
                if(cookieDialog==sheet.dialog) { cookieDialog=null; publishState(); }
                host.maybeRestoreAddedAccount();
            }
        }
        CookieFlow flow=new CookieFlow();
        flow.load();
        use.setOnClickListener(v->flow.login());
        server.setOnClickListener(v->{
            if(flow.busy) return;
            flow.picker=chooseService(service[0],selected->{
                if(flow.closed||selected==service[0]) return;
                service[0]=selected;
                server.setText(RainApi.SERVICES[selected]);
                flow.load();
            });
        });
        sheet.dialog.setOnDismissListener(d->flow.close());
        host.showSheet(sheet);
        if(sheet.dialog.getWindow()!=null) sheet.dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
    }

    void openLogin() {
        if(host.isBlockedForLogin()) { host.toast("请先完成当前任务"); return; }
        if(host.user()!=null) { host.toast("请先退出当前账号"); return; }
        if(loginDialog!=null&&loginDialog.isShowing()) return;
        Activity a=host.activity();
        SharedPreferences prefs=host.prefs();
        final Dialog dialog=new CardDialog(a,460);
        loginDialog=dialog;
        publishState();
        ScrollView scroll=new ScrollView(a);
        LinearLayout form=UiKit.column(a);
        form.setPadding(UiKit.dp(a,24),UiKit.dp(a,28),UiKit.dp(a,24),UiKit.dp(a,18));
        form.setBackground(UiKit.bg(a,UiKit.BG,26,0));
        scroll.addView(form);
        dialog.setContentView(scroll);
        cardHeader(a,form,"扫码连接课堂",dialog,23);
        UiKit.gap(a,form,8);
        form.addView(UiKit.text(a,"使用微信扫描当前二维码，失效后会自动重新获取。",12,UiKit.MUTED,false));
        UiKit.gap(a,form,18);
        final int[] service={prefs.getInt("service",0)};
        form.addView(UiKit.text(a,"雨课堂版本",12,UiKit.MUTED,true));
        UiKit.gap(a,form,9);
        Button servicePicker=UiKit.button(a,RainApi.SERVICES[service[0]],false,()->{});
        servicePicker.setContentDescription("雨课堂版本："+RainApi.SERVICES[service[0]]+"，点击切换");
        form.addView(servicePicker);
        UiKit.gap(a,form,18);
        FrameLayout qrFrame=new FrameLayout(a);
        qrFrame.setBackground(UiKit.bg(a,UiKit.WHITE,18,UiKit.LINE));
        ImageView qrImage=new ImageView(a);
        qrImage.setScaleType(ImageView.ScaleType.FIT_CENTER);
        qrImage.setPadding(UiKit.dp(a,16),UiKit.dp(a,16),UiKit.dp(a,16),UiKit.dp(a,16));
        qrImage.setContentDescription("雨课堂官方登录二维码");
        qrFrame.addView(qrImage,new FrameLayout.LayoutParams(-1,-1));
        TextView placeholder=UiKit.text(a,"正在获取新的登录二维码…",13,UiKit.MUTED,false);
        placeholder.setGravity(Gravity.CENTER);
        placeholder.setPadding(UiKit.dp(a,18),0,UiKit.dp(a,18),0);
        qrFrame.addView(placeholder,new FrameLayout.LayoutParams(-1,-1));
        form.addView(qrFrame,UiKit.lp(a,-1,224));
        UiKit.gap(a,form,14);
        TextView hint=UiKit.text(a,"正在连接官方登录服务…",12,UiKit.MUTED,false);
        hint.setGravity(Gravity.CENTER);
        form.addView(hint);
        UiKit.gap(a,form,18);
        Button qrButton=UiKit.button(a,"正在获取二维码…",true,()->{});
        qrButton.setEnabled(false);
        form.addView(qrButton);
        addLoginAlternatives(a,form,
            UiKit.button(a,"账号密码登录",false,()->{ dialog.dismiss(); openAccountLogin(false); }),
            UiKit.button(a,"验证码登录",false,()->{ dialog.dismiss(); openAccountLogin(true); }),
            UiKit.button(a,"Cookie 登录",false,()->{ dialog.dismiss(); openCookieLogin(); }));
        host.bumpAccountEpochAndResetBusy();
        host.retire(host.api());
        final QrLoginController.State[] state={QrLoginController.State.FETCHING};
        final Dialog[] picker={null},confirmation={null};
        QrLoginController controller=new QrLoginController(selected->{
            host.vault().clear();
            prefs.edit().putInt("service",selected).apply();
            return host.configureApi(host.createLoginClient(selected,host.vault().session()));
        },new QrLoginController.Listener() {
            @Override public void state(QrLoginController.State next,Bitmap image,String message,RainApi owner) {
                if(loginDialog!=dialog||!dialog.isShowing()||host.user()!=null) return;
                state[0]=next;
                if(owner!=null) host.setApi(owner);
                boolean ready=next==QrLoginController.State.READY;
                qrImage.setImageBitmap(ready?image:null);
                qrImage.setVisibility(ready?View.VISIBLE:View.INVISIBLE);
                placeholder.setVisibility(ready?View.GONE:View.VISIBLE);
                placeholder.setText(next==QrLoginController.State.FETCHING?"正在获取新二维码…"
                    :next==QrLoginController.State.AUTHORIZED||next==QrLoginController.State.PROFILE_RETRY||next==QrLoginController.State.PROFILE_FAILED?"扫码已授权"
                    :next==QrLoginController.State.FAILED?"暂无可用二维码":"二维码已失效");
                hint.setText(message);
                boolean profileFailed=next==QrLoginController.State.PROFILE_FAILED;
                qrButton.setText(profileFailed?"重试获取账号信息":next==QrLoginController.State.FETCHING?"正在获取二维码…":"刷新二维码");
                qrButton.setEnabled(next==QrLoginController.State.READY||next==QrLoginController.State.FAILED||next==QrLoginController.State.EXPIRED||next==QrLoginController.State.BACKOFF||profileFailed);
            }
            @Override public void signedIn(RainApi owner,JSONObject profile) {
                if(loginDialog!=dialog||!dialog.isShowing()||host.user()!=null) { owner.cancel(); return; }
                if(picker[0]!=null) picker[0].dismiss();
                if(confirmation[0]!=null) confirmation[0].dismiss();
                host.loginSuccess(profile,owner);
            }
        });
        qrController=controller;
        publishState();
        qrButton.setOnClickListener(v->{
            if(state[0]==QrLoginController.State.PROFILE_FAILED) { controller.retryProfile(); return; }
            if(confirmation[0]!=null&&confirmation[0].isShowing()) return;
            UiKit.Sheet sheet=UiKit.createSheet(a,"刷新登录二维码？","确认后将停用当前二维码，获取新码并重新等待扫码。",false);
            confirmation[0]=sheet.dialog;
            sheet.panel.addView(UiKit.button(a,"确认刷新",true,()->{ sheet.dialog.dismiss(); controller.start(service[0]); }));
            host.showSheet(sheet);
        });
        servicePicker.setOnClickListener(v->{
            if(picker[0]!=null&&picker[0].isShowing()) return;
            picker[0]=chooseService(service[0],index->{
                if(loginDialog!=dialog||!dialog.isShowing()||host.user()!=null||index==service[0]) return;
                service[0]=index;
                servicePicker.setText(RainApi.SERVICES[index]);
                servicePicker.setContentDescription("雨课堂版本："+RainApi.SERVICES[index]+"，点击切换");
                controller.start(index);
            });
        });
        dialog.setOnDismissListener(d->{
            controller.close();
            if(qrController==controller) qrController=null;
            if(picker[0]!=null) picker[0].dismiss();
            if(confirmation[0]!=null) confirmation[0].dismiss();
            if(loginDialog!=dialog) { publishState(); return; }
            loginDialog=null;
            publishState();
            host.nextLoginEpoch();
            host.maybeRestoreAddedAccount();
            if(host.user()==null) {
                host.vault().clear();
                if(!a.isDestroyed()&&!a.isFinishing()) {
                    try { host.setApi(host.configureApi(new RainApi(prefs.getInt("service",0),host.vault().session()))); }
                    catch(Exception ignored) {}
                }
            }
        });
        dialog.show();
        controller.start(service[0]);
    }

    void openAccountLogin(boolean smsFirst) {
        if(host.user()!=null||host.isBlockedForAccountLogin()||(loginDialog!=null&&loginDialog.isShowing())) return;
        Activity a=host.activity();
        SharedPreferences prefs=host.prefs();
        final Dialog dialog=new CardDialog(a,460);
        loginDialog=dialog;
        publishState();
        host.bumpAccountEpochAndResetBusy();
        LinearLayout form=UiKit.column(a);
        form.setPadding(UiKit.dp(a,24),UiKit.dp(a,26),UiKit.dp(a,24),UiKit.dp(a,20));
        form.setBackground(UiKit.bg(a,UiKit.BG,24,0));
        ScrollView scroll=new ScrollView(a);
        scroll.addView(form);
        dialog.setContentView(scroll);
        cardHeader(a,form,"登录雨课堂",dialog,25);
        UiKit.gap(a,form,10);
        form.addView(UiKit.text(a,"账号仅提交到所选雨课堂；密码不在本地保存。",12,UiKit.MUTED,false));
        UiKit.gap(a,form,18);
        Button server=UiKit.button(a,RainApi.SERVICES[prefs.getInt("service",0)],false,()->{});
        form.addView(server);
        UiKit.gap(a,form,14);
        EditText identity=loginField(a,"手机号或邮箱",false),secret=loginField(a,"密码",true);
        form.addView(identity,UiKit.lp(a,-1,50));
        UiKit.gap(a,form,12);
        form.addView(secret,UiKit.lp(a,-1,50));
        UiKit.gap(a,form,12);
        Button send=UiKit.button(a,"获取验证码",false,()->{});
        form.addView(send);
        UiKit.gap(a,form,10);
        TextView message=UiKit.text(a,"",12,UiKit.DANGER,false);
        message.setTextIsSelectable(true);
        form.addView(message);
        UiKit.gap(a,form,10);
        Button submit=UiKit.button(a,"登录",true,()->{});
        form.addView(submit);
        Runnable[] nextLogin={null};
        Button qr=UiKit.button(a,"二维码登录",false,()->{ nextLogin[0]=this::openLogin; dialog.dismiss(); });
        Button alternative=UiKit.button(a,"",false,()->{});
        Button cookie=UiKit.button(a,"Cookie 登录",false,()->{ nextLogin[0]=this::openCookieLogin; dialog.dismiss(); });
        addLoginAlternatives(a,form,qr,alternative,cookie);
        class CredentialFlow {
            boolean sms=smsFirst,busy,disposed;
            int service=prefs.getInt("service",0),run;
            RainApi client;
            Dialog challenge,picker;
            String sentPhone="";
            HumanVerification.Proof sentProof;
            final Map<String,Long> cooldown=new HashMap<>();
            final Runnable tick=new Runnable() {
                @Override public void run() {
                    if(disposed||!dialog.isShowing()) return;
                    labels();
                    host.ui().postDelayed(this,1000);
                }
            };
            boolean active(int epoch,RainApi owner) {
                return !disposed&&dialog.isShowing()&&loginDialog==dialog&&run==epoch&&host.loginEpoch()==epoch
                    &&client==owner&&host.api()==owner&&!owner.isClosed()&&host.user()==null;
            }
            void fields() {
                identity.setHint(sms?"手机号":"手机号或邮箱");
                identity.setContentDescription(sms?"手机号":"手机号或邮箱");
                identity.setInputType(sms?InputType.TYPE_CLASS_PHONE:InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS);
                secret.setHint(sms?"短信验证码":"密码");
                secret.setContentDescription(sms?"短信验证码":"密码");
                secret.setInputType(sms?InputType.TYPE_CLASS_NUMBER:InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD);
            }
            void labels() {
                alternative.setText(sms?"账号密码登录":"验证码登录");
                send.setVisibility(sms?View.VISIBLE:View.GONE);
                long remaining=cooldown.getOrDefault(service+"|"+identity.getText().toString().trim(),0L)-SystemClock.elapsedRealtime();
                long seconds=Math.max(0,(remaining+999)/1000);
                send.setText(seconds>0?seconds+" 秒后重试":"获取验证码");
                send.setEnabled(!busy&&seconds==0&&client!=null);
                submit.setEnabled(!busy&&client!=null);
                submit.setText(busy?"处理中…":"登录");
                identity.setEnabled(!busy);
                secret.setEnabled(!busy);
                qr.setEnabled(!busy);
                cookie.setEnabled(!busy);
            }
            void start() {
                if(disposed) return;
                run=host.nextLoginEpoch();
                busy=false;
                sentPhone="";
                sentProof=null;
                secret.setText("");
                message.setText("");
                fields();
                if(challenge!=null) challenge.dismiss();
                challenge=null;
                host.retire(client==null?host.api():client);
                host.vault().clear();
                try {
                    prefs.edit().putInt("service",service).apply();
                    client=host.configureApi(host.createLoginClient(service,host.vault().session()));
                    host.setApi(client);
                } catch(Exception e) {
                    client=null;
                    message.setText("登录服务无法连接，请重新选择版本");
                }
                server.setText(RainApi.SERVICES[service]);
                labels();
            }
            void fail(int epoch,RainApi owner,String reason) {
                if(!active(epoch,owner)) return;
                busy=false;
                message.setText(reason);
                labels();
            }
            void sendCode() {
                if(busy||client==null) return;
                final String phone;
                try { phone=LoginInput.phone(identity.getText().toString()); }
                catch(Exception e) { message.setText(e.getMessage()); return; }
                if(cooldown.getOrDefault(service+"|"+phone,0L)>SystemClock.elapsedRealtime()) return;
                final int epoch=run,selectedService=service;
                final RainApi owner=client;
                busy=true;
                message.setText("");
                labels();
                challenge=host.showHumanVerification(owner,new HumanVerification.Callback() {
                    @Override public void verified(HumanVerification.Proof proof) {
                        if(!active(epoch,owner)) return;
                        host.runWork(()->owner.sendLoginCode(phone,proof.ticket,proof.rand),ok->{
                            if(!active(epoch,owner)) return;
                            sentPhone=phone;
                            sentProof=proof;
                            cooldown.put(selectedService+"|"+phone,SystemClock.elapsedRealtime()+60_000);
                            busy=false;
                            message.setText("验证码已发送，请查看短信");
                            labels();
                            secret.requestFocus();
                        },e->fail(epoch,owner,"验证码发送失败："+host.error(e)));
                    }
                    @Override public void cancelled(String reason) { fail(epoch,owner,reason); }
                });
            }
            void login() {
                if(busy||client==null) return;
                final String account,value;
                try {
                    account=sms?LoginInput.phone(identity.getText().toString()):LoginInput.account(identity.getText().toString());
                    value=sms?LoginInput.code(secret.getText().toString()):LoginInput.password(secret.getText().toString());
                } catch(Exception e) {
                    message.setText(e.getMessage());
                    return;
                }
                if(sms&&(sentProof==null||!account.equals(sentPhone))) {
                    message.setText("请先为当前手机号获取验证码");
                    return;
                }
                final int epoch=run;
                final RainApi owner=client;
                final boolean useSms=sms;
                busy=true;
                message.setText("");
                labels();
                HumanVerification.Callback action=new HumanVerification.Callback() {
                    @Override public void verified(HumanVerification.Proof proof) {
                        if(!active(epoch,owner)) return;
                        host.runWork(()->useSms?owner.smsLogin(account,value,proof.ticket,proof.rand):owner.passwordLogin(account,value,proof.ticket,proof.rand),profile->{
                            if(!active(epoch,owner)) return;
                            secret.setText("");
                            sentProof=null;
                            if(picker!=null) picker.dismiss();
                            host.loginSuccess(profile,owner);
                        },e->fail(epoch,owner,"登录失败："+host.error(e)));
                    }
                    @Override public void cancelled(String reason) { fail(epoch,owner,reason); }
                };
                if(useSms) action.verified(sentProof);
                else challenge=host.showHumanVerification(owner,action);
            }
            void dispose() {
                disposed=true;
                host.ui().removeCallbacks(tick);
                secret.setText("");
                sentProof=null;
                if(challenge!=null) challenge.dismiss();
                if(picker!=null) picker.dismiss();
                if(loginDialog!=dialog) return;
                loginDialog=null;
                publishState();
                host.nextLoginEpoch();
                host.maybeRestoreAddedAccount();
                if(host.user()==null) {
                    host.vault().clear();
                    host.retire(client);
                    if(!a.isDestroyed()&&!a.isFinishing()) {
                        try { host.setApi(host.configureApi(new RainApi(prefs.getInt("service",0),host.vault().session()))); }
                        catch(Exception ignored) {}
                    }
                }
            }
        }
        CredentialFlow flow=new CredentialFlow();
        alternative.setOnClickListener(v->{ flow.sms=!flow.sms; flow.start(); });
        server.setOnClickListener(v->{
            if(flow.picker!=null&&flow.picker.isShowing()) return;
            flow.picker=chooseService(flow.service,index->{
                if(flow.disposed||index==flow.service) return;
                flow.service=index;
                flow.start();
            });
        });
        submit.setOnClickListener(v->flow.login());
        send.setOnClickListener(v->flow.sendCode());
        dialog.setOnDismissListener(d->{
            flow.dispose();
            if(nextLogin[0]!=null&&!a.isDestroyed()&&!a.isFinishing()&&host.user()==null) nextLogin[0].run();
        });
        dialog.show();
        flow.start();
        host.ui().post(flow.tick);
    }
}
