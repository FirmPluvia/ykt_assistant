package com.ykt.assistant;

import android.app.Activity;
import android.text.Editable;
import android.text.TextWatcher;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import okhttp3.HttpUrl;

/** Permission is tied to a single feature and HTTP origin, including the port. */
final class ServiceHttpConsent {
    private String approved;
    private CardDialog prompt;

    static String origin(String address) {
        HttpUrl url=HttpUrl.parse(address==null?"":address.trim());
        if(url==null||url.isHttps()||!url.username().isEmpty()||!url.password().isEmpty()
            ||url.query()!=null||url.fragment()!=null)return "";
        return url.newBuilder().encodedPath("/").build().toString();
    }

    static boolean allows(HttpUrl url,String approved) {
        return url.isHttps()||(!approved.isEmpty()&&approved.equals(origin(url.toString())));
    }

    ServiceHttpConsent(Activity activity,EditText endpoint,CheckBox toggle,String saved,String service,String data,Runnable revoke) {
        approved=saved==null?"":saved;
        toggle.setChecked(!approved.isEmpty()&&approved.equals(origin(endpoint.getText().toString())));
        toggle.setOnClickListener(view->{
            if(!toggle.isChecked()){approved="";revoke.run();return;}
            toggle.setChecked(false);
            String target=origin(endpoint.getText().toString());
            if(target.isEmpty()){
                android.widget.Toast.makeText(activity,"请先填写有效的 HTTP 服务地址",android.widget.Toast.LENGTH_SHORT).show();
                return;
            }
            if(prompt!=null&&prompt.isShowing())return;
            prompt=new CardDialog(activity);
            CardDialog dialog=prompt;
            float density=activity.getResources().getDisplayMetrics().density;
            LinearLayout card=new LinearLayout(activity);
            card.setOrientation(LinearLayout.VERTICAL);
            int padding=Math.round(20*density);
            card.setPadding(padding,padding,padding,padding);
            LinearLayout heading=new LinearLayout(activity);
            heading.setGravity(android.view.Gravity.CENTER_VERTICAL);
            TextView title=new TextView(activity);
            title.setText("允许 "+service+" 使用 HTTP？");
            title.setTextSize(19);
            title.setTextColor(0xff263d32);
            heading.addView(title,new LinearLayout.LayoutParams(0,-2,1));
            int closeSize=Math.round(44*density);
            heading.addView(CardDialog.closeButton(activity,dialog,"允许 HTTP"),new LinearLayout.LayoutParams(closeSize,closeSize));
            card.addView(heading);
            TextView explanation=new TextView(activity);
            explanation.setText("目标地址 "+target+"\n\n"+data+"将以明文传输，网络中的其他设备可能读取或修改。仅在你信任的网络和服务器上使用。");
            explanation.setTextSize(13);
            explanation.setTextColor(0xff526558);
            LinearLayout.LayoutParams note=new LinearLayout.LayoutParams(-1,-2);
            note.topMargin=Math.round(10*density);
            note.bottomMargin=Math.round(18*density);
            card.addView(explanation,note);
            FlatButton confirm=new FlatButton(activity);
            confirm.setText("确认使用 HTTP");
            confirm.setTextColor(0xffffffff);
            android.graphics.drawable.GradientDrawable color=new android.graphics.drawable.GradientDrawable();
            color.setColor(0xff2c5846);
            color.setCornerRadius(Math.round(12*density));
            confirm.setBackground(color);
            confirm.setOnClickListener(v->{
                if(target.equals(origin(endpoint.getText().toString()))){
                    approved=target;
                    toggle.setChecked(true);
                }
                dialog.dismiss();
            });
            card.addView(confirm,new LinearLayout.LayoutParams(-1,Math.round(46*density)));
            dialog.setContentView(card);
            dialog.show();
        });
        endpoint.addTextChangedListener(new TextWatcher(){
            @Override public void beforeTextChanged(CharSequence text,int start,int count,int after){}
            @Override public void onTextChanged(CharSequence text,int start,int before,int count){
                if(!approved.isEmpty()&&!approved.equals(origin(text.toString()))){
                    approved="";
                    toggle.setChecked(false);
                }
            }
            @Override public void afterTextChanged(Editable text){}
        });
    }

    String approval(){return approved;}
    void close(){if(prompt!=null)prompt.dismiss();}
}
