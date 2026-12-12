package io.github.ive52.jingyu;

import android.app.Activity;
import android.app.Dialog;
import android.content.DialogInterface;
import android.content.res.ColorStateList;
import android.graphics.*;
import android.graphics.drawable.*;
import android.os.Build;
import android.view.*;
import android.widget.*;
import java.util.LinkedHashMap;
import java.util.Map;

/** Rounded, scrollable in-app panels. No platform alert layout or fixed-height text. */
final class WhaleDialog extends Dialog {
    private final Map<Integer,Button> buttons = new LinkedHashMap<>();
    private final Activity owner;
    private final boolean night;
    private final int ink, muted, tint;
    private static int dp(Activity a,int n){return Math.round(n*a.getResources().getDisplayMetrics().density);}
    static GradientDrawable surface(Activity a,int color,int radius,int border){
        GradientDrawable d=new GradientDrawable();d.setColor(color);d.setCornerRadius(dp(a,radius));
        if(border!=0)d.setStroke(dp(a,1),border);return d;
    }
    private int px(int n){return dp(owner,n);}
    static boolean dark(Activity a){return a.getSharedPreferences("connection",0).getBoolean("dark_system_bars",false);}
    static Button action(Activity a,CharSequence text,boolean primary){
        boolean dark=dark(a);
        int background=primary?(dark?0xff91def0:0xff126883):(dark?0xff253f4c:0xffe4f0f4);
        Button b=new Button(a);b.setAllCaps(false);b.setText(text);b.setTextSize(15);
        b.setTextColor(primary?(dark?0xff102832:Color.WHITE):(dark?0xffbbe6f2:0xff185d72));
        b.setMinimumWidth(0);b.setMinWidth(0);b.setMinimumHeight(0);b.setMinHeight(dp(a,46));
        b.setPadding(dp(a,10),dp(a,8),dp(a,10),dp(a,8));b.setStateListAnimator(null);
        b.setBackgroundTintList(null);b.setBackground(new RippleDrawable(ColorStateList.valueOf(0x3382cbdc),surface(a,background,24,0),null));
        return b;
    }
    static void notice(Activity a,CharSequence text){
        if(a==null || a.isFinishing() || a.isDestroyed())return;
        a.runOnUiThread(()->{
            if(a.isFinishing()||a.isDestroyed())return;
            ViewGroup root=a.findViewById(android.R.id.content);
            if(root==null)return;
            View old=root.findViewWithTag("whale-notice");
            if(old!=null)root.removeView(old);
            TextView label=new TextView(a);label.setTag("whale-notice");label.setText(text);
            label.setTextColor(0xfff3fbff);label.setTextSize(14);label.setMaxWidth(Math.min(dp(a,420),a.getResources().getDisplayMetrics().widthPixels-dp(a,44)));
            label.setPadding(dp(a,18),dp(a,11),dp(a,18),dp(a,11));label.setGravity(Gravity.CENTER);
            label.setBackground(surface(a,0xf4224352,21,0x558fdef4));label.setElevation(dp(a,10));
            label.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
            FrameLayout.LayoutParams p=new FrameLayout.LayoutParams(-2,-2,Gravity.TOP|Gravity.CENTER_HORIZONTAL);
            p.topMargin=dp(a,72);root.addView(label,p);label.setOnClickListener(v->root.removeView(label));
            label.postDelayed(()->{if(label.getParent()==root)root.removeView(label);},3600);
        });
    }
    private WhaleDialog(Builder spec){
        super(spec.host);owner=spec.host;night=dark(owner);
        ink=night?0xffedf9ff:0xff153745; muted=night?0xffb8ced8:0xff456673;tint=night?0xff92deee:0xff126883;
        requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout card=new LinearLayout(owner);card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(px(19),px(19),px(19),px(17));
        GradientDrawable panel=new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                night?new int[]{0xff203e4d,0xff122a36}:new int[]{0xfffcfeff,0xffeff8fb});
        panel.setCornerRadius(px(27));panel.setStroke(px(1),night?0xff395767:0xffd8e9f1);card.setBackground(panel);
        if(spec.title!=null){
            TextView head=new TextView(owner);head.setText(spec.title);head.setTextSize(20);head.setTextColor(ink);
            head.setTypeface(Typeface.DEFAULT,Typeface.BOLD);head.setPadding(px(2),0,px(2),px(14));
            if(Build.VERSION.SDK_INT>=28)head.setAccessibilityHeading(true);
            card.addView(head);
        }
        LinearLayout content=new LinearLayout(owner);content.setOrientation(LinearLayout.VERTICAL);
        if(spec.message!=null){
            TextView label=new TextView(owner);label.setText(spec.message);label.setTextSize(16);label.setTextColor(muted);
            label.setTextIsSelectable(true);label.setLineSpacing(px(4),1);label.setPadding(px(2),px(2),px(2),px(6));content.addView(label);
        }
        if(spec.view!=null)content.addView(spec.view,new LinearLayout.LayoutParams(-1,-2));
        ScrollView scroll=new ScrollView(owner);scroll.setOverScrollMode(View.OVER_SCROLL_IF_CONTENT_SCROLLS);scroll.addView(content);
        card.addView(scroll,new LinearLayout.LayoutParams(-1,-2,1));
        LinearLayout actions=new LinearLayout(owner);boolean stack=spec.labels.size()>2 || owner.getResources().getConfiguration().fontScale>1.3f;
        actions.setOrientation(stack?LinearLayout.VERTICAL:LinearLayout.HORIZONTAL);actions.setPadding(0,px(12),0,0);
        for(int id:new int[]{BUTTON_NEGATIVE,BUTTON_NEUTRAL,BUTTON_POSITIVE}){
            CharSequence label=spec.labels.get(id);if(label==null)continue;
            Button button=action(owner,label,id==BUTTON_POSITIVE);buttons.put(id,button);
            button.setOnClickListener(v->{dismiss();OnClickListener listener=spec.callbacks.get(id);if(listener!=null)listener.onClick(this,id);});
            LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(stack?-1:0,-2,stack?0:1);
            if(actions.getChildCount()>0){if(stack)p.topMargin=px(8);else p.setMarginStart(px(9));}
            actions.addView(button,p);
        }
        card.addView(actions);setContentView(card);setCanceledOnTouchOutside(true);
        Window window=getWindow();
        if(window!=null){window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));window.setDimAmount(.45f);
            window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);}
    }
    @Override public void show(){
        if(owner.isDestroyed()||owner.isFinishing())return;
        super.show();Window w=getWindow();
        if(w!=null)w.setLayout(Math.min(px(430),owner.getResources().getDisplayMetrics().widthPixels-px(34)),-2);
    }
    Button getButton(int id){return buttons.get(id);}
    static final class Builder {
        final Activity host;CharSequence title,message;View view;
        final Map<Integer,CharSequence> labels=new LinkedHashMap<>();
        final Map<Integer,DialogInterface.OnClickListener> callbacks=new LinkedHashMap<>();
        Builder(Activity a){host=a;}
        Builder setTitle(CharSequence text){title=text;return this;}
        Builder setMessage(CharSequence text){message=text;return this;}
        Builder setView(View v){view=v;return this;}
        private Builder add(int id,CharSequence text,DialogInterface.OnClickListener listener){labels.put(id,text);callbacks.put(id,listener);return this;}
        Builder setPositiveButton(CharSequence text,DialogInterface.OnClickListener listener){return add(BUTTON_POSITIVE,text,listener);}
        Builder setNegativeButton(CharSequence text,DialogInterface.OnClickListener listener){return add(BUTTON_NEGATIVE,text,listener);}
        Builder setNeutralButton(CharSequence text,DialogInterface.OnClickListener listener){return add(BUTTON_NEUTRAL,text,listener);}
        WhaleDialog create(){return new WhaleDialog(this);}
        WhaleDialog show(){WhaleDialog d=create();d.show();return d;}
    }
}
