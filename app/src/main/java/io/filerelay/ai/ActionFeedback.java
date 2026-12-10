package io.filerelay.ai;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.view.PointerIcon;
import android.view.View;
import android.widget.Button;
import android.widget.ProgressBar;
import android.widget.TextView;

/** Shared button feedback for touch, mouse, stylus and keyboard input. */
final class ActionFeedback {
    private static final int[][] STATES={
            {-android.R.attr.state_enabled}, {android.R.attr.state_pressed},
            {android.R.attr.state_hovered}, {android.R.attr.state_focused}, {}
    };

    static void style(View v,int fill,int ink,int outline,int radius){
        int hover=blend(fill,ink,14),pressed=blend(fill,ink,28);
        GradientDrawable shape=new GradientDrawable();
        shape.setCornerRadius(radius);
        shape.setColor(new ColorStateList(STATES,new int[]{fill,pressed,hover,hover,fill}));
        if(outline!=0)shape.setStroke(Math.max(1,dp(v.getContext(),1)),outline);
        v.setBackground(new RippleDrawable(ColorStateList.valueOf((ink & 0xffffff)|0x28000000),shape,null));
        v.setPointerIcon(PointerIcon.getSystemIcon(v.getContext(),PointerIcon.TYPE_HAND));
        if(v instanceof TextView)((TextView)v).setTextColor(new ColorStateList(STATES,
                new int[]{blend(fill,ink,43),ink,ink,ink,ink}));
    }
    static void panelControl(View v,int surface,int ink){
        int[][] states={{android.R.attr.state_activated},{-android.R.attr.state_enabled},
                {android.R.attr.state_pressed},{android.R.attr.state_hovered},{android.R.attr.state_focused},{}};
        int color=ink & 0xffffff;
        GradientDrawable tint=new GradientDrawable();
        tint.setColor(new ColorStateList(states,new int[]{color|0x3a000000,0,color|0x30000000,
                color|0x20000000,color|0x20000000,0}));
        v.setStateListAnimator(null);
        v.setBackgroundTintList(null);
        v.setBackground(new RippleDrawable(ColorStateList.valueOf(color|0x28000000),tint,new ColorDrawable(Color.WHITE)));
        v.setPointerIcon(PointerIcon.getSystemIcon(v.getContext(),PointerIcon.TYPE_HAND));
        if(v instanceof TextView)((TextView)v).setTextColor(new ColorStateList(states,
                new int[]{ink,blend(surface,ink,43),ink,ink,ink,ink}));
    }
    private static int blend(int a,int b,int percent){
        return Color.rgb((Color.red(a)*(100-percent)+Color.red(b)*percent)/100,
                (Color.green(a)*(100-percent)+Color.green(b)*percent)/100,
                (Color.blue(a)*(100-percent)+Color.blue(b)*percent)/100);
    }
    static ProgressBar spinner(Context context,int ink){
        ProgressBar bar=new ProgressBar(context,null,android.R.attr.progressBarStyleSmall);
        bar.setIndeterminateDrawable(context.getDrawable(R.drawable.busy_ring));
        bar.setIndeterminate(true);
        bar.setIndeterminateTintList(ColorStateList.valueOf(ink));
        bar.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        return bar;
    }
    static void busyButton(Button button){
        button.setActivated(true);
        button.setEnabled(false);
    }
    static void readyButton(Button button){
        button.setActivated(false);
        button.setEnabled(true);
    }
    private static int dp(Context c,int n){return Math.round(c.getResources().getDisplayMetrics().density*n);}
    private ActionFeedback(){}
}
