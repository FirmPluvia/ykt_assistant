package com.ykt.assistant;

import android.app.Activity;
import android.app.Dialog;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;
import okhttp3.HttpUrl;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;

/** Editable provider configuration. The stored secret is represented only by a hint. */
final class AiSettingsDialog {
    private static final int GREEN=0xff2c5846,INK=0xff263d32,MUTED=0xff7e8d81,BG=0xfff7f9f5;
    private final Activity activity;private final AiSettings settings;private final ExecutorService workers;private final Runnable saved;private final Handler ui=new Handler(Looper.getMainLooper());
    private AiClient.ModelClientFactory modelFactory=AiClient::new;
    private volatile AiClient activeFetch;
    private Dialog dialog,child;
    AiSettingsDialog(Activity activity,AiSettings settings,ExecutorService workers,Runnable saved){this.activity=activity;this.settings=settings;this.workers=workers;this.saved=saved;}
    void setModelClientFactory(AiClient.ModelClientFactory factory){modelFactory=factory;}
    private int dp(int n){return Math.round(n*activity.getResources().getDisplayMetrics().density);}
    private LinearLayout column(){LinearLayout v=new LinearLayout(activity);v.setOrientation(LinearLayout.VERTICAL);return v;}
    private LinearLayout row(){LinearLayout v=new LinearLayout(activity);v.setOrientation(LinearLayout.HORIZONTAL);v.setGravity(Gravity.CENTER_VERTICAL);return v;}
    private GradientDrawable bg(int color){GradientDrawable d=new GradientDrawable();d.setColor(color);d.setCornerRadius(dp(14));return d;}
    private TextView text(String value,int size){TextView v=new TextView(activity);v.setText(value);v.setTextSize(size);v.setTextColor(size>=16?INK:MUTED);v.setIncludeFontPadding(false);return v;}
    private void gap(LinearLayout v,int n){v.addView(new View(activity),new LinearLayout.LayoutParams(1,dp(n)));}
    private Button button(String label,boolean primary,Runnable action){Button b=new FlatButton(activity);b.setText(label);b.setTextSize(13);b.setAllCaps(false);b.setTextColor(primary?0xffffffff:GREEN);b.setMinHeight(0);b.setMinimumHeight(0);b.setBackground(bg(primary?GREEN:0xffedf3e9));b.setOnClickListener(v->action.run());b.setLayoutParams(new LinearLayout.LayoutParams(-1,dp(46)));return b;}
    private void header(LinearLayout panel,String title,Dialog owner){LinearLayout row=new LinearLayout(activity);row.setGravity(Gravity.CENTER_VERTICAL);TextView t=text(title,21);t.setTypeface(null,Typeface.BOLD);row.addView(t,new LinearLayout.LayoutParams(0,dp(44),1));row.addView(CardDialog.closeButton(activity,owner,title),new LinearLayout.LayoutParams(dp(44),dp(44)));panel.addView(row);}
    private void show(Dialog owner,LinearLayout panel) {
        owner.setContentView(panel);
        owner.show();
    }
    private LinearLayout panel(){LinearLayout v=column();v.setPadding(dp(20),dp(16),dp(20),dp(20));v.setBackground(bg(BG));return v;}
    private EditText field(LinearLayout parent,String label,String value,boolean secret){parent.addView(text(label,12));gap(parent,6);EditText v=new EditText(activity);v.setContentDescription(label);v.setTextSize(13);v.setTextColor(INK);v.setHintTextColor(MUTED);v.setSingleLine(true);v.setBackground(bg(0xffffffff));v.setPadding(dp(12),dp(10),dp(12),dp(10));v.setSaveEnabled(false);v.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS);v.setInputType(android.text.InputType.TYPE_CLASS_TEXT|(secret?android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD:android.text.InputType.TYPE_TEXT_VARIATION_URI));if(!secret)v.setText(value);parent.addView(v,new LinearLayout.LayoutParams(-1,dp(48)));gap(parent,12);return v;}
    private CheckBox check(LinearLayout parent,String label,boolean checked){CheckBox v=new CheckBox(activity);v.setText(label);v.setTextSize(12);v.setTextColor(INK);v.setButtonTintList(android.content.res.ColorStateList.valueOf(GREEN));v.setChecked(checked);v.setMinHeight(dp(44));parent.addView(v);return v;}
    private String presetButtonLabel(){int count=settings.presets().size();return count==0?"预设管理":"预设管理（"+count+"）";}
    void show(){
        AiSettings.Preview state=settings.preview();dialog=new CardDialog(activity);LinearLayout root=panel();header(root,"AI 答题设置",dialog);gap(root,10);root.addView(text("支持 OpenAI、Responses、Anthropic、Gemini 与 Ollama 协议",12));gap(root,14);
        final String[] selectedProtocol={state.protocol};
        root.addView(text("接口协议",12));gap(root,6);
        Button protocolBtn=button(AiConfig.protocolLabel(selectedProtocol[0]),false,()->{});protocolBtn.setTag("ai-protocol");protocolBtn.setGravity(Gravity.CENTER_VERTICAL|Gravity.START);protocolBtn.setPadding(dp(14),0,dp(14),0);
        root.addView(protocolBtn);gap(root,12);
        EditText endpoint=field(root,"接口地址",state.endpoint,false);endpoint.setTag("ai-endpoint");endpoint.setHint(AiConfig.protocolHint(selectedProtocol[0]));
        protocolBtn.setOnClickListener(v->showProtocolPicker(selectedProtocol,protocolBtn,endpoint));
        root.addView(text("模型名称",12));gap(root,6);
        LinearLayout modelRow=row();
        EditText model=new EditText(activity);model.setContentDescription("模型名称");model.setTextSize(13);model.setTextColor(INK);model.setHintTextColor(MUTED);model.setSingleLine(true);model.setBackground(bg(0xffffffff));model.setPadding(dp(12),dp(10),dp(12),dp(10));model.setSaveEnabled(false);model.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS);model.setInputType(android.text.InputType.TYPE_CLASS_TEXT|android.text.InputType.TYPE_TEXT_VARIATION_URI);model.setText(state.model);model.setTag("ai-model");model.setHint("例如 deepseek");
        modelRow.addView(model,new LinearLayout.LayoutParams(0,dp(48),1));
        Button fetchModels=button("拉取模型",false,()->{});fetchModels.setTag("ai-fetch-models");
        LinearLayout.LayoutParams fetchParams=new LinearLayout.LayoutParams(dp(96),dp(48));fetchParams.leftMargin=dp(8);modelRow.addView(fetchModels,fetchParams);
        root.addView(modelRow);gap(root,12);
        EditText key=field(root,"API Key","",true);key.setTag("ai-key");key.setHint(state.hasKey?"已保存 Key，留空保持原值":"Key 仅用于所选 AI 服务");
        CheckBox http=check(root,"允许 HTTP",false);
        ServiceHttpConsent httpConsent=new ServiceHttpConsent(activity,endpoint,http,state.httpApproval,"AI 答题","AI Key、题目与所附图片",settings::revokeHttp);
        CheckBox image=check(root,"附带当前课件图片（需要视觉模型）",state.includeImage),auto=check(root,"分析完成后自动填入答案（不自动提交）",state.autoFill);
        CheckBox autoSubmit=check(root,"开放后自动提交（支持提前分析/填答）",state.autoSubmit);autoSubmit.setTag("ai-auto-submit");
        final String[] delayMode={state.autoSubmitMode};
        LinearLayout delayBox=column();delayBox.setPadding(dp(12),dp(10),dp(12),dp(10));delayBox.setBackground(bg(0xffedf3e9));
        LinearLayout modeRow=row();
        Button fixedBtn=button("固定延迟",AiSettings.AUTO_DELAY_FIXED.equals(delayMode[0]),()->{});fixedBtn.setTag("ai-delay-fixed");
        Button ratioBtn=button("按时限比例",AiSettings.AUTO_DELAY_RATIO.equals(delayMode[0]),()->{});ratioBtn.setTag("ai-delay-ratio");
        LinearLayout.LayoutParams lpModeL=new LinearLayout.LayoutParams(0,dp(38),1);lpModeL.rightMargin=dp(6);modeRow.addView(fixedBtn,lpModeL);
        LinearLayout.LayoutParams lpModeR=new LinearLayout.LayoutParams(0,dp(38),1);lpModeR.leftMargin=dp(6);modeRow.addView(ratioBtn,lpModeR);
        delayBox.addView(modeRow);gap(delayBox,8);
        LinearLayout fixedPane=column();
        EditText delaySeconds=field(fixedPane,"固定延迟（秒，0 表示开放后立即提交）",String.valueOf(state.autoSubmitSeconds),false);
        delaySeconds.setTag("ai-delay-seconds");delaySeconds.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);delaySeconds.setHint("0～600");
        delayBox.addView(fixedPane);
        LinearLayout ratioPane=column();
        LinearLayout ratioChips=row();
        int[] presetPcts={25,33,50,67};String[] presetLabels={"1/4","1/3","1/2","2/3"};
        EditText delayPercent=new EditText(activity);
        for(int i=0;i<presetPcts.length;i++){
            final int pct=presetPcts[i];
            Button chip=button(presetLabels[i],false,()->delayPercent.setText(String.valueOf(pct)));
            chip.setTag("ai-delay-ratio-"+pct);
            LinearLayout.LayoutParams lpChip=new LinearLayout.LayoutParams(0,dp(36),1);
            if(i>0)lpChip.leftMargin=dp(4);
            ratioChips.addView(chip,lpChip);
        }
        ratioPane.addView(ratioChips);gap(ratioPane,8);
        ratioPane.addView(text("自定义老师设定时限比例（1～95%）",12));gap(ratioPane,6);
        delayPercent.setContentDescription("延迟比例百分比");delayPercent.setTextSize(13);delayPercent.setTextColor(INK);delayPercent.setHintTextColor(MUTED);delayPercent.setSingleLine(true);delayPercent.setBackground(bg(0xffffffff));delayPercent.setPadding(dp(12),dp(10),dp(12),dp(10));delayPercent.setSaveEnabled(false);delayPercent.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);delayPercent.setText(String.valueOf(state.autoSubmitPercent));delayPercent.setTag("ai-delay-percent");delayPercent.setHint("例如 50 表示 1/2 时限");
        ratioPane.addView(delayPercent,new LinearLayout.LayoutParams(-1,dp(44)));gap(ratioPane,6);
        ratioPane.addView(text("按老师设定时限自动取值（无时限时按固定延迟），并限制在截止前 2 秒内提交。",11));
        delayBox.addView(ratioPane);
        Runnable syncDelayUi=()->{
            delayBox.setVisibility(autoSubmit.isChecked()?View.VISIBLE:View.GONE);
            boolean isRatio=AiSettings.AUTO_DELAY_RATIO.equals(delayMode[0]);
            fixedPane.setVisibility(isRatio?View.GONE:View.VISIBLE);
            ratioPane.setVisibility(isRatio?View.VISIBLE:View.GONE);
            fixedBtn.setBackground(bg(!isRatio?GREEN:0xffffffff));fixedBtn.setTextColor(!isRatio?0xffffffff:GREEN);
            ratioBtn.setBackground(bg(isRatio?GREEN:0xffffffff));ratioBtn.setTextColor(isRatio?0xffffffff:GREEN);
        };
        fixedBtn.setOnClickListener(v->{delayMode[0]=AiSettings.AUTO_DELAY_FIXED;syncDelayUi.run();});
        ratioBtn.setOnClickListener(v->{delayMode[0]=AiSettings.AUTO_DELAY_RATIO;syncDelayUi.run();});
        autoSubmit.setOnCheckedChangeListener((v,c)->syncDelayUi.run());
        syncDelayUi.run();
        root.addView(delayBox);gap(root,12);TextView error=text("",12);error.setTextColor(0xffa35445);root.addView(error);gap(root,8);
        LinearLayout presetRow=row();
        Button managePresets=button(presetButtonLabel(),false,()->{});managePresets.setTag("ai-presets");
        LinearLayout.LayoutParams leftPreset=new LinearLayout.LayoutParams(0,dp(44),1);leftPreset.rightMargin=dp(6);presetRow.addView(managePresets,leftPreset);
        Button savePreset=button("保存为预设",false,()->{});savePreset.setTag("ai-save-preset");
        LinearLayout.LayoutParams rightPreset=new LinearLayout.LayoutParams(0,dp(44),1);rightPreset.leftMargin=dp(6);presetRow.addView(savePreset,rightPreset);
        root.addView(presetRow);gap(root,10);
        Button save=button("保存 AI 配置",true,()->{});root.addView(save);gap(root,10);root.addView(button("清除 AI 配置",false,this::confirmClear));
        fetchModels.setOnClickListener(v->{
            String proto=selectedProtocol[0],address=endpoint.getText().toString(),secret=key.getText().toString(),approved=httpConsent.approval();
            HttpUrl modelsUrl;
            try{modelsUrl=AiConfig.modelsEndpoint(proto,address,approved);AiConfig.validateKey(secret);}catch(IllegalArgumentException e){error.setText(e.getMessage());return;}
            cancelFetch();fetchModels.setEnabled(false);error.setText("正在拉取模型列表…");
            String ua=UserAgent.current(activity.getSharedPreferences("native_preferences",0));
            workers.execute(()->{
                List<String> models=null;String failure=null;AiClient client=null;
                try{
                    String effectiveKey=secret.trim().isEmpty()?settings.readKey():secret.trim();
                    client=modelFactory.open(ua);activeFetch=client;
                    models=client.listModels(proto,modelsUrl,effectiveKey);
                }catch(Exception e){failure=e.getMessage()==null?"拉取模型失败":e.getMessage();}
                finally{if(client!=null)client.close();if(activeFetch==client)activeFetch=null;}
                List<String> found=models;String problem=failure;
                ui.post(()->{
                    if(!dialog.isShowing()||activity.isDestroyed())return;
                    fetchModels.setEnabled(true);
                    if(problem!=null){error.setText(problem);return;}
                    error.setText("");showModelPicker(found,model);
                });
            });
        });
        savePreset.setOnClickListener(v->{
            String proto=selectedProtocol[0],address=endpoint.getText().toString(),name=model.getText().toString(),secret=key.getText().toString(),approved=httpConsent.approval();
            boolean attach=image.isChecked(),fill=auto.isChecked();
            try{new AiConfig(proto,address,name,secret,true,attach,fill,approved);}catch(IllegalArgumentException e){error.setText(e.getMessage());return;}
            error.setText("");openSavePresetDialog(proto,address,name,secret,attach,fill,approved,managePresets);
        });
        managePresets.setOnClickListener(v->{error.setText("");openPresetsDialog(managePresets);});
        save.setOnClickListener(v->{String proto=selectedProtocol[0],address=endpoint.getText().toString(),name=model.getText().toString(),secret=key.getText().toString();boolean clearKey=false,jsonMode=true,attach=image.isChecked(),fill=auto.isChecked(),autoSub=autoSubmit.isChecked();String dMode=delayMode[0],approved=httpConsent.approval();int dSec,dPct;try{dSec=AiSettings.parseFixedSeconds(delaySeconds.getText().toString());dPct=AiSettings.parsePercent(delayPercent.getText().toString());new AiConfig(proto,address,name,secret,jsonMode,attach,fill,approved);}catch(IllegalArgumentException e){error.setText(e.getMessage());return;}dialog.setCancelable(false);save.setEnabled(false);http.setEnabled(false);endpoint.setEnabled(false);fetchModels.setEnabled(false);protocolBtn.setEnabled(false);error.setText("正在加密保存…");workers.execute(()->{String failure=null;try{settings.save(proto,address,name,secret,clearKey,jsonMode,attach,fill,approved,()->activity.isDestroyed()||activity.isFinishing());settings.saveAutoSubmit(autoSub,dMode,dSec,dPct);}catch(Exception e){failure=e.getMessage();}String result=failure;ui.post(()->{if(!dialog.isShowing()||activity.isDestroyed())return;dialog.setCancelable(true);save.setEnabled(true);http.setEnabled(true);endpoint.setEnabled(true);fetchModels.setEnabled(true);protocolBtn.setEnabled(true);if(result==null){dialog.dismiss();saved.run();}else error.setText(result);});});});
        dialog.setOnDismissListener(d->{cancelFetch();httpConsent.close();key.setText("");if(child!=null)child.dismiss();});show(dialog,root);
    }
    private void showProtocolPicker(String[] selectedProtocol,Button protocolBtn,EditText endpoint){
        if(child!=null)child.dismiss();
        child=new CardDialog(activity);Dialog owner=child;LinearLayout root=panel();header(root,"选择接口协议",owner);gap(root,12);
        for(String p:AiConfig.PROTOCOLS){
            boolean current=p.equals(selectedProtocol[0]);
            Button b=button(AiConfig.protocolLabel(p),current,()->{
                selectedProtocol[0]=p;
                protocolBtn.setText(AiConfig.protocolLabel(p));
                endpoint.setHint(AiConfig.protocolHint(p));
                owner.dismiss();
            });
            b.setTag("ai-protocol-option:"+p);
            b.setGravity(Gravity.CENTER_VERTICAL|Gravity.START);b.setPadding(dp(14),0,dp(14),0);
            root.addView(b);gap(root,8);
        }
        show(owner,root);
    }
    private void showModelPicker(List<String> models,EditText target){
        if(child!=null)child.dismiss();
        child=new CardDialog(activity);Dialog owner=child;LinearLayout root=panel();header(root,"选择模型（"+models.size()+"）",owner);gap(root,10);
        EditText filter=new EditText(activity);filter.setTag("ai-model-search");filter.setHint("搜索模型名称");filter.setTextSize(13);filter.setTextColor(INK);filter.setHintTextColor(MUTED);filter.setSingleLine(true);filter.setBackground(bg(0xffffffff));filter.setPadding(dp(12),dp(10),dp(12),dp(10));filter.setSaveEnabled(false);
        root.addView(filter,new LinearLayout.LayoutParams(-1,dp(44)));gap(root,10);
        LinearLayout list=column();root.addView(list);
        Runnable renderList=()->{
            list.removeAllViews();String query=filter.getText().toString().trim().toLowerCase(Locale.ROOT);int shown=0;
            for(String item:models){
                if(!query.isEmpty()&&!item.toLowerCase(Locale.ROOT).contains(query))continue;
                Button b=button(item,false,()->{target.setText(item);owner.dismiss();});
                b.setGravity(Gravity.CENTER_VERTICAL|Gravity.START);b.setPadding(dp(14),0,dp(14),0);
                list.addView(b);gap(list,8);shown++;
                if(shown>=100)break;
            }
            if(shown==0)list.addView(text("没有匹配的模型",12));
            else if(models.size()>shown&&query.isEmpty())list.addView(text("已显示前 "+shown+" 个模型，可输入关键词筛选",11));
        };
        filter.addTextChangedListener(new TextWatcher(){@Override public void beforeTextChanged(CharSequence s,int st,int c,int a){}@Override public void onTextChanged(CharSequence s,int st,int b,int c){renderList.run();}@Override public void afterTextChanged(Editable s){}});
        renderList.run();show(owner,root);
    }
    private void openSavePresetDialog(String protocol,String address,String modelName,String secret,boolean includeImage,boolean autoFill,String approved,Button managePresets){
        if(child!=null)child.dismiss();
        child=new CardDialog(activity);Dialog owner=child;LinearLayout root=panel();header(root,"保存为预设",owner);gap(root,10);
        root.addView(text("同名预设将被覆盖；若 API Key 留空则沿用当前已保存的 Key。",12));gap(root,12);
        EditText nameInput=field(root,"预设名称",modelName,false);nameInput.setTag("ai-preset-name");nameInput.setHint("例如 DeepSeek / Claude / Gemini");
        TextView err=text("",12);err.setTextColor(0xffa35445);root.addView(err);gap(root,10);
        Button confirm=button("确认保存预设",true,()->{});root.addView(confirm);
        confirm.setOnClickListener(v->{
            String presetName=nameInput.getText().toString().trim();
            if(presetName.isEmpty()||presetName.length()>64){err.setText("请输入有效的预设名称，最多 64 个字符");return;}
            confirm.setEnabled(false);err.setText("正在保存预设…");
            workers.execute(()->{
                String failure=null;
                try{settings.savePreset(presetName,protocol,address,modelName,secret,includeImage,autoFill,approved,()->activity.isDestroyed()||activity.isFinishing());}catch(Exception e){failure=e.getMessage();}
                String problem=failure;
                ui.post(()->{
                    if(!owner.isShowing()||activity.isDestroyed())return;
                    confirm.setEnabled(true);
                    if(problem!=null){err.setText(problem);return;}
                    owner.dismiss();managePresets.setText(presetButtonLabel());
                    Toast.makeText(activity,"预设已保存",Toast.LENGTH_SHORT).show();
                });
            });
        });
        show(owner,root);
    }
    private void openPresetsDialog(Button managePresets){
        if(child!=null)child.dismiss();
        child=new CardDialog(activity);Dialog owner=child;LinearLayout root=panel();header(root,"已保存预设",owner);gap(root,10);
        List<AiSettings.Preset> presets=settings.presets();
        if(presets.isEmpty()){
            root.addView(text("暂无预设。可先填写接口与模型后点击“保存为预设”。",12));
        }else{
            for(AiSettings.Preset preset:presets){
                LinearLayout card=column();card.setPadding(dp(12),dp(10),dp(12),dp(10));card.setBackground(bg(0xffffffff));
                TextView title=text(preset.name,15);title.setTextColor(INK);title.setTypeface(null,Typeface.BOLD);card.addView(title);gap(card,4);
                card.addView(text(preset.summary()+(preset.hasKey?" · 已保存 Key":" · 无 Key"),11));gap(card,10);
                LinearLayout actions=row();
                Button apply=button("应用",true,()->{
                    workers.execute(()->{
                        AiSettings.Preset applied=null;String failure=null;
                        try{applied=settings.applyPreset(preset.id,()->activity.isDestroyed()||activity.isFinishing());}catch(Exception e){failure=e.getMessage();}
                        AiSettings.Preset done=applied;String problem=failure;
                        ui.post(()->{
                            if(activity.isDestroyed())return;
                            if(problem!=null){Toast.makeText(activity,problem,Toast.LENGTH_LONG).show();return;}
                            owner.dismiss();if(dialog!=null)dialog.dismiss();saved.run();show();
                            Toast.makeText(activity,"已应用预设："+(done==null?preset.name:done.name),Toast.LENGTH_SHORT).show();
                        });
                    });
                });
                apply.setTag("ai-preset-apply:"+preset.name);
                LinearLayout.LayoutParams lpApply=new LinearLayout.LayoutParams(0,dp(38),1);lpApply.rightMargin=dp(6);actions.addView(apply,lpApply);
                Button delete=button("删除",false,()->{
                    try{settings.deletePreset(preset.id);managePresets.setText(presetButtonLabel());openPresetsDialog(managePresets);}catch(Exception e){Toast.makeText(activity,e.getMessage(),Toast.LENGTH_LONG).show();}
                });
                delete.setTag("ai-preset-delete:"+preset.name);
                LinearLayout.LayoutParams lpDel=new LinearLayout.LayoutParams(dp(76),dp(38));lpDel.leftMargin=dp(6);actions.addView(delete,lpDel);
                card.addView(actions);root.addView(card);gap(root,10);
            }
        }
        show(owner,root);
    }
    private void cancelFetch(){AiClient c=activeFetch;activeFetch=null;if(c!=null)c.close();}
    private void confirmClear(){child=new CardDialog(activity);LinearLayout root=panel();header(root,"清除 AI 配置？",child);gap(root,12);root.addView(text("将删除当前配置、已保存预设及本机保存的 API Key。",12));gap(root,18);root.addView(button("确认清除",true,()->{try{settings.clear();child.dismiss();dialog.dismiss();saved.run();}catch(Exception e){Toast.makeText(activity,e.getMessage(),Toast.LENGTH_LONG).show();}}));show(child,root);}
    void close(){cancelFetch();if(child!=null)child.dismiss();if(dialog!=null)dialog.dismiss();}
}
