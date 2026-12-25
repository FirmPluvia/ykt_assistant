package com.ykt.assistant;

import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Shared UI design tokens, component factories, and sheet chrome for MainActivity and feature controllers. */
final class UiKit {
    static final int GREEN=0xff2c5846;
    static final int INK=0xff263d32;
    static final int MUTED=0xff7e8d81;
    static final int BG=0xfff7f9f5;
    static final int LINE=0xffe3e9df;
    static final int PALE=0xffedf3e9;
    static final int WHITE=0xffffffff;
    static final int DANGER=0xffa35445;
    static final int ATTENDANCE_WARNING=0xffa23332;
    static final int ATTENDANCE_CHECK=7,ATTENDANCE_CROSS=8,ATTENDANCE_PENDING=9;

    static final class Sheet {
        final Dialog dialog;
        final LinearLayout panel;
        final ImageButton close;
        Sheet(Dialog dialog,LinearLayout panel,ImageButton close) {
            this.dialog=dialog;
            this.panel=panel;
            this.close=close;
        }
    }

    private UiKit() {}

    static int dp(Context c,float n) {
        return Math.round(n*c.getResources().getDisplayMetrics().density);
    }

    static GradientDrawable bg(Context c,int color,float radius,int stroke) {
        GradientDrawable d=new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(c,radius));
        if(stroke!=0) d.setStroke(dp(c,1),stroke);
        return d;
    }

    static LinearLayout column(Context c) {
        LinearLayout l=new LinearLayout(c);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    static LinearLayout row(Context c) {
        LinearLayout l=new LinearLayout(c);
        l.setOrientation(LinearLayout.HORIZONTAL);
        l.setGravity(Gravity.CENTER_VERTICAL);
        return l;
    }

    static LinearLayout.LayoutParams lp(Context c,int width,int height) {
        return new LinearLayout.LayoutParams(width<0?width:dp(c,width),height<0?height:dp(c,height));
    }

    static void gap(Context c,LinearLayout layout,int height) {
        View v=new View(c);
        layout.addView(v,lp(c,1,height));
    }

    static TextView text(Context c,String value,int size,int color,boolean bold) {
        TextView t=new TextView(c);
        t.setText(value);
        t.setTextSize(size);
        t.setTextColor(color);
        t.setIncludeFontPadding(false);
        t.setLineSpacing(dp(c,3),1);
        if(bold) t.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));
        return t;
    }

    static Button button(Context c,String label,boolean primary,Runnable action) {
        Button b=new FlatButton(c);
        b.setAllCaps(false);
        b.setText(label);
        b.setTextSize(13);
        b.setTextColor(primary?WHITE:GREEN);
        b.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));
        b.setIncludeFontPadding(false);
        b.setMinHeight(0);
        b.setMinimumHeight(0);
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        b.setPadding(dp(c,16),0,dp(c,16),0);
        b.setBackground(bg(c,primary?GREEN:WHITE,12,primary?0:LINE));
        b.setStateListAnimator(null);
        b.setOnClickListener(v -> action.run());
        b.setLayoutParams(lp(c,-1,48));
        return b;
    }

    static CheckBox checkBox(Context c,String label,boolean checked,String tag) {
        CheckBox box=new CheckBox(c);
        box.setText(label);
        box.setTextColor(INK);
        box.setTextSize(13);
        box.setButtonTintList(ColorStateList.valueOf(GREEN));
        box.setMinHeight(dp(c,44));
        if(tag!=null) box.setTag(tag);
        box.setChecked(checked);
        return box;
    }

    static TextView accountAction(Context c,String label,Runnable action) {
        TextView view=text(c,label,12,GREEN,true);
        view.setGravity(Gravity.CENTER);
        view.setMinHeight(dp(c,44));
        view.setPadding(dp(c,8),0,dp(c,8),0);
        view.setFocusable(true);
        view.setBackground(new RippleDrawable(ColorStateList.valueOf(0x142c5846),bg(c,PALE,10,0),bg(c,WHITE,10,0)));
        view.setOnClickListener(v -> action.run());
        return view;
    }

    static LinearLayout card(Context c) {
        LinearLayout card=column(c);
        card.setPadding(dp(c,18),dp(c,18),dp(c,18),dp(c,18));
        card.setBackground(bg(c,WHITE,20,LINE));
        return card;
    }

    static LinearLayout compactCard(Context c) {
        LinearLayout card=column(c);
        card.setPadding(dp(c,16),dp(c,12),dp(c,16),dp(c,12));
        card.setBackground(bg(c,WHITE,16,LINE));
        return card;
    }

    static TextView pill(Context c,String value,int color,int background) {
        TextView t=text(c,value,11,color,true);
        t.setPadding(dp(c,10),dp(c,5),dp(c,10),dp(c,5));
        t.setBackground(bg(c,background,20,0));
        t.setGravity(Gravity.CENTER);
        return t;
    }

    static void detailLine(Context c,LinearLayout parent,String label,String value) {
        LinearLayout r=row(c);
        r.addView(text(c,label,12,MUTED,false),new LinearLayout.LayoutParams(0,-2,1));
        r.addView(text(c,value,12,INK,true));
        parent.addView(r,lp(c,-1,-2));
        gap(c,parent,8);
    }

    static EditText loginField(Context c,String hint,boolean password) {
        EditText field=new EditText(c);
        field.setHint(hint);
        field.setHintTextColor(MUTED);
        field.setTextColor(INK);
        field.setTextSize(14);
        field.setSingleLine(true);
        field.setPadding(dp(c,14),dp(c,12),dp(c,14),dp(c,12));
        field.setBackground(bg(c,WHITE,12,LINE));
        field.setInputType(password?(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD):InputType.TYPE_CLASS_TEXT);
        return field;
    }

    static Sheet createSheet(Activity activity,String title,String description,boolean centered) {
        Dialog dialog=new CardDialog(activity,460,centered);
        LinearLayout panel=column(activity);
        panel.setPadding(dp(activity,22),dp(activity,18),dp(activity,22),dp(activity,22));
        panel.setBackground(bg(activity,BG,26,0));
        LinearLayout header=row(activity);
        header.setGravity(Gravity.TOP);
        TextView heading=text(activity,title,22,INK,true);
        heading.setMinHeight(dp(activity,44));
        heading.setGravity(Gravity.CENTER_VERTICAL);
        header.addView(heading,new LinearLayout.LayoutParams(0,-2,1));
        ImageButton close=CardDialog.closeButton(activity,dialog,title);
        LinearLayout.LayoutParams params=lp(activity,44,44);
        params.leftMargin=dp(activity,10);
        header.addView(close,params);
        panel.addView(header,lp(activity,-1,-2));
        gap(activity,panel,8);
        if(!description.isEmpty()) {
            panel.addView(text(activity,description,12,MUTED,false));
            gap(activity,panel,20);
        }
        return new Sheet(dialog,panel,close);
    }

    static void updateFormatRows(Context c,LinearLayout[] rows,FrameLayout[] radios,int selected) {
        for(int i=0;i<rows.length;i++) {
            boolean active=i==selected;
            rows[i].setSelected(active);
            rows[i].setBackground(new RippleDrawable(ColorStateList.valueOf(0x142c5846),bg(c,active?PALE:WHITE,16,active?0:LINE),bg(c,WHITE,16,0)));
            radios[i].removeAllViews();
            radios[i].addView(new StrokeIcon(c,active?5:6,active?GREEN:0xffbdcbb6),new FrameLayout.LayoutParams(-1,-1));
        }
    }

    /** Consistent stroke icons, no font-dependent emoji or mismatched symbol baselines. */
    static final class StrokeIcon extends View {
        final int kind,color;
        final Paint paint=new Paint(3);
        final RectF rect=new RectF();

        StrokeIcon(Context c,int kind,int color) {
            super(c);
            this.kind=kind;
            this.color=color;
            setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        }

        @Override protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            canvas.save();
            canvas.scale(getWidth()/24f,getHeight()/24f);
            paint.setColor(color);
            paint.setStrokeWidth(1.7f);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeJoin(Paint.Join.ROUND);
            paint.setStyle(Paint.Style.STROKE);
            if(kind==0) {
                for(int y=3;y<=14;y+=11) for(int x=3;x<=14;x+=11) { rect.set(x,y,x+7,y+7); canvas.drawRoundRect(rect,1.5f,1.5f,paint); }
            } else if(kind==1) {
                canvas.drawLine(5,6,5,18,paint);
                for(int y=5;y<=19;y+=7) { canvas.drawCircle(5,y,1.8f,paint); canvas.drawLine(11,y,20,y,paint); }
            } else if(kind==2) {
                canvas.drawCircle(12,8,3.5f,paint);
                rect.set(5,13,19,26);
                canvas.drawArc(rect,185,170,false,paint);
            } else if(kind==ATTENDANCE_CHECK||kind==ATTENDANCE_CROSS||kind==ATTENDANCE_PENDING) {
                canvas.drawCircle(12,12,9,paint);
                if(kind==ATTENDANCE_CHECK) {
                    canvas.drawLine(8,12,10.7f,14.7f,paint);
                    canvas.drawLine(10.7f,14.7f,16,9.4f,paint);
                } else if(kind==ATTENDANCE_CROSS) {
                    canvas.drawLine(9,9,15,15,paint);
                    canvas.drawLine(15,9,9,15,paint);
                } else {
                    android.graphics.Path question=new android.graphics.Path();
                    question.moveTo(9.5f,9);
                    question.cubicTo(9.8f,6.4f,15.2f,6.4f,14.7f,10);
                    question.cubicTo(14.4f,11.4f,12,11.6f,12,13.6f);
                    canvas.drawPath(question,paint);
                    paint.setStyle(Paint.Style.FILL);
                    canvas.drawCircle(12,16.5f,0.9f,paint);
                }
            } else if(kind==5||kind==6) {
                canvas.drawCircle(12,12,8,paint);
                if(kind==5) { paint.setStyle(Paint.Style.FILL); canvas.drawCircle(12,12,4,paint); }
            } else {
                for(int i=0;i<8;i++) { canvas.save(); canvas.rotate(i*45,12,12); canvas.drawLine(12,3,12,9,paint); canvas.restore(); }
                canvas.drawCircle(12,12,2,paint);
            }
            canvas.restore();
        }
    }
}
