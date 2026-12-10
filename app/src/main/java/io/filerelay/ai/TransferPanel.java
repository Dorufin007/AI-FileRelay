package io.filerelay.ai;

import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.graphics.PixelFormat;
import android.graphics.drawable.GradientDrawable;
import android.os.SystemClock;
import android.util.DisplayMetrics;
import android.view.*;
import android.widget.*;
import java.util.function.IntConsumer;

final class TransferPanel {
    private final PlusService service;
    private final Runnable onWindowChange;
    private long addedAt;
    private String attachError="";
    private boolean lostWindow;
    private final WindowManager wm;
    private final android.os.Handler main=new android.os.Handler(android.os.Looper.getMainLooper());
    private final SharedPreferences prefs;
    private LinearLayout view;
    private String current="",section="";
    private boolean onLeft,details,more,geometryDirty=true,dragging,pressed,actionsAbove;
    private float heightFraction;
    private int top,bottom,width,ink,surface,slop;
    private boolean displayedBusy;
    private long gestureUntil,measuredAt,lastPanelTouch;
    TransferPanel(PlusService service,Runnable onWindowChange){
        this.onWindowChange=onWindowChange;
        this.service=service;wm=service.getSystemService(WindowManager.class);
        prefs=service.getSharedPreferences("floating_position",0);
        onLeft=prefs.getBoolean("left",false);
        heightFraction=prefs.getInt("heightPermille",310)/1000f;
        slop=ViewConfiguration.get(service).getScaledTouchSlop();
    }
    private int dp(int value){return Math.round(value*service.getResources().getDisplayMetrics().density);}
    void windowsChanged(){geometryDirty=true;}
    void clearTouchPath(int x,int y,int duration){
        if(view==null || !view.isAttachedToWindow())return;
        int[] at=new int[2];view.getLocationOnScreen(at);
        if(x>=at[0] && x<at[0]+view.getWidth() && y>=at[1] && y<at[1]+view.getHeight()){
            gestureUntil=SystemClock.uptimeMillis()+duration+80;hide();
        }
    }
    private void measure(){
        if(!geometryDirty && SystemClock.uptimeMillis()-measuredAt<1300)return;
        geometryDirty=false;measuredAt=SystemClock.uptimeMillis();
        DisplayMetrics dm=new DisplayMetrics();wm.getDefaultDisplay().getRealMetrics(dm);
        width=dm.widthPixels;top=dp(30);bottom=dm.heightPixels-dp(28);
    }
    void expandSources(){
        if(section.equals("sources") && !details){
            details=true;current="";
        }
        lastPanelTouch=SystemClock.uptimeMillis();
    }
    private void position(WindowManager.LayoutParams lp,int h){
        lp.gravity=Gravity.TOP|(onLeft?Gravity.LEFT:Gravity.RIGHT);
        lp.x=0;lp.y=PanelPosition.panelTop(top,bottom,dp(44),h,heightFraction,actionsAbove);
    }
    private void draggable(View handle,Runnable redraw){
        handle.setOnTouchListener(new View.OnTouchListener(){
            float downX,downY,startFraction;
            public boolean onTouch(View v,android.view.MotionEvent e){
                switch(e.getActionMasked()){
                case MotionEvent.ACTION_DOWN:
                    downX=e.getRawX();downY=e.getRawY();startFraction=heightFraction;
                    dragging=false;v.drawableHotspotChanged(e.getX(),e.getY());v.setPressed(true);return true;
                case MotionEvent.ACTION_MOVE:
                    if(!dragging && Math.hypot(e.getRawX()-downX,e.getRawY()-downY)<slop)return true;
                    dragging=true;v.setPressed(false);
                    if(view!=null && view.isAttachedToWindow()){
                        onLeft=e.getRawX()<width*.5f;
                        heightFraction=Math.max(0f,Math.min(1f,startFraction+(e.getRawY()-downY)/Math.max(1,bottom-top-dp(44))));
                        WindowManager.LayoutParams lp=(WindowManager.LayoutParams)view.getLayoutParams();
                        position(lp,view.getHeight());wm.updateViewLayout(view,lp);
                    }
                    return true;
                case MotionEvent.ACTION_UP:
                    v.setPressed(false);
                    if(dragging){
                        prefs.edit().putBoolean("left",onLeft).putInt("heightPermille",Math.round(1000*heightFraction)).apply();
                        dragging=false;
                        if(actionsAbove!=(heightFraction>.5f))redraw.run();
                    }else v.performClick();
                    dragging=false;return true;
                case MotionEvent.ACTION_CANCEL:v.setPressed(false);dragging=false;return true;
                default:return false;
                }
            }
        });
    }
    boolean show(String key,String[] labels,IntConsumer select){return show(key,null,labels,select);}
    boolean show(String key,String message,String[] labels,IntConsumer select){return show(key,message,labels,false,select);}
    boolean show(String key,String message,String[] labels,boolean busy,IntConsumer select){
        if(SystemClock.uptimeMillis()<gestureUntil)return false;
        // addView attaches on the next traversal. Allow it to complete before
        // treating a cached view without a window as lost.
        if(view!=null && !view.isAttachedToWindow() && (lostWindow || SystemClock.uptimeMillis()-addedAt>=350))hide();
        if(dragging && view!=null && key.equals(current))return visible();
        measure();
        boolean entry=labels.length==1 && labels[0].equals("聊天附件");
        boolean chat=key.startsWith("chat-actions-");
        boolean progress=key.startsWith("export-") || key.startsWith("return-picker-group-") ||
                key.startsWith("launch-") || key.equals("select-document") || key.equals("confirm-document");
        String next=entry?"entry":chat?"chat":progress?"progress":key;
        boolean layoutChanged=!next.equals(section);
        long time=SystemClock.uptimeMillis();
        if(layoutChanged){
            section=next;details=!entry && !progress;
            more=false;lastPanelTouch=time;
        }else if(details && !pressed && (chat || key.equals("sources")) &&
                PanelPosition.shouldCollapse(time-lastPanelTouch,PlusSettings.collapseSeconds(service))){
            details=false;more=false;layoutChanged=true;
        }
        if(key.equals(current) && view!=null && !layoutChanged && displayedBusy==busy){
            WindowManager.LayoutParams lp=(WindowManager.LayoutParams)view.getLayoutParams();
            if(lp!=null && view.getMeasuredHeight()>0){
                int old=lp.y;position(lp,view.getMeasuredHeight());
                if(lp.y!=old)try{wm.updateViewLayout(view,lp);}catch(IllegalArgumentException ex){hide();return false;}
            }
            return visible();
        }
        boolean attached=view!=null;
        LinearLayout box=attached?view:new LinearLayout(service){
            @Override public boolean dispatchTouchEvent(MotionEvent e){
                int action=e.getActionMasked();
                pressed=action!=MotionEvent.ACTION_UP && action!=MotionEvent.ACTION_CANCEL;
                lastPanelTouch=SystemClock.uptimeMillis();
                return super.dispatchTouchEvent(e);
            }
        };
        if(!attached)box.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener(){
            public void onViewAttachedToWindow(View v){
                if(v==view){lostWindow=false;onWindowChange.run();}
            }
            public void onViewDetachedFromWindow(View v){
                if(v==view){lostWindow=true;onWindowChange.run();}
            }
        });
        actionsAbove=heightFraction>.5f;
        box.setMinimumWidth(details?dp(128):0);
        box.removeAllViews();box.setOrientation(LinearLayout.VERTICAL);box.setGravity(Gravity.CENTER_HORIZONTAL);
        boolean dark=(service.getResources().getConfiguration().uiMode&Configuration.UI_MODE_NIGHT_MASK)==Configuration.UI_MODE_NIGHT_YES;
        ink=dark?0xffeffcf7:0xff164a38;
        surface=dark?0xff193d32:0xffedf8f2;
        GradientDrawable bg=new GradientDrawable();bg.setColor(surface);
        bg.setCornerRadius(dp(12));box.setBackground(bg);box.setClipToOutline(true);
        box.setElevation(dp(2));
        Runnable redraw=()->{current="";show(key,message,labels,busy,select);};
        View handle;
        if(!details && !progress && !busy){
            ImageButton clip=new ImageButton(service);
            clip.setBackgroundColor(0);clip.setImageResource(R.drawable.ic_attachment_tab);clip.setColorFilter(ink);
            clip.setPadding(dp(4),dp(6),dp(4),dp(6));clip.setContentDescription(entry?"聊天附件":"展开附件操作");
            box.addView(clip,dp(32),dp(44));handle=clip;
        }else{
            TextView title=new TextView(service);
            boolean report=key.startsWith("batch-result-");
            String caption=message==null?"聊天附件":message;
            title.setText(report?caption.split("\n",2)[0]:caption);
            title.setTextColor(ink);title.setTextSize(12);title.setGravity(Gravity.CENTER);
            // Let the actual message and system font scale determine the height. Keep
            // the original compact width for short statuses and wrap longer messages.
            int maxWidth=Math.min(dp(196),width-dp(12));
            title.setMaxWidth(Math.max(dp(36),maxWidth-dp(busy?40:24)));
            LinearLayout header=new LinearLayout(service);
            header.setGravity(Gravity.CENTER);header.setOrientation(LinearLayout.HORIZONTAL);
            header.setMinimumHeight(dp(details?44:32));header.setPadding(dp(8),dp(4),dp(8),dp(4));
            header.setContentDescription(caption+(details?"，点按收起":"，点按展开"));
            if(message!=null)header.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
            title.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            if(busy){
                LinearLayout.LayoutParams ringSize=new LinearLayout.LayoutParams(dp(16),dp(16));
                ringSize.setMarginEnd(dp(5));
                header.addView(ActionFeedback.spinner(service,ink),ringSize);
            }
            header.addView(title);
            if(details && caption.equals("聊天附件")){
                ImageView arrow=new ImageView(service);
                arrow.setImageResource(R.drawable.ic_collapse);arrow.setColorFilter(ink);
                arrow.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
                LinearLayout.LayoutParams iconSize=new LinearLayout.LayoutParams(dp(18),dp(18));
                iconSize.setMarginStart(dp(5));header.addView(arrow,iconSize);
            }
            box.addView(header,details?-1:-2,-2);handle=header;
            if(report && details && caption.contains("\n")){
                ScrollView scroll=new ScrollView(service);
                TextView list=new TextView(service);list.setText(caption.substring(caption.indexOf('\n')+1));
                list.setTextColor(ink);list.setTextSize(13);list.setPadding(dp(8),0,dp(8),0);scroll.addView(list);
                list.measure(View.MeasureSpec.makeMeasureSpec(dp(176),View.MeasureSpec.EXACTLY),View.MeasureSpec.UNSPECIFIED);
                box.addView(scroll,dp(176),Math.min(list.getMeasuredHeight(),Math.max(dp(44),(bottom-top)/3)));
            }
        }
        ActionFeedback.panelControl(handle,surface,ink);
        handle.setOnClickListener(v->{
            if(!key.equals(current))return;
            if(entry){select.accept(0);return;}
            details=!details;lastPanelTouch=SystemClock.uptimeMillis();redraw.run();
        });
        draggable(handle,redraw);
        if(details && !entry){
            for(int i=0;i<labels.length;i++){
                if(chat && !more && labels[i].equals("取消选择"))continue;
                final int index=i;
                Button b=button(labels[i]);
                if(labels[i].equals("完成（0）"))b.setEnabled(false);
                b.setOnClickListener(v->{
                    if(!key.equals(current) || v.getParent()!=view || !b.isEnabled())return;
                    if(!startsWork(labels[index])){select.accept(index);return;}
                    ActionFeedback.busyButton(b);
                    // Give the pressed button one drawing frame before a remote accessibility
                    // tree read can occupy the service's UI thread.
                    Choreographer.getInstance().postFrameCallback(frameTime->main.post(()->{
                        try{
                            if(key.equals(current) && v.getParent()==view)select.accept(index);
                        }finally{ActionFeedback.readyButton(b);}
                    }));
                });
                box.addView(b,-1,dp(48));
            }
            if(chat){
                Button b=button(more?"收起更多":"更多");b.setOnClickListener(v->{more=!more;redraw.run();});
                box.addView(b,-1,dp(48));
            }
        }
        if(actionsAbove && box.getChildCount()>1){box.removeView(handle);box.addView(handle);}
        box.measure(View.MeasureSpec.makeMeasureSpec(width,View.MeasureSpec.AT_MOST),View.MeasureSpec.UNSPECIFIED);
        WindowManager.LayoutParams lp=new WindowManager.LayoutParams(-2,-2,WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE|WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL|WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT);
        lp.softInputMode=WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING;position(lp,box.getMeasuredHeight());lp.setTitle("聊天附件快捷键");
        try{
            if(attached)wm.updateViewLayout(box,lp);
            else{addedAt=SystemClock.uptimeMillis();wm.addView(box,lp);}
            view=box;current=key;displayedBusy=busy;attachError="";return visible();
        }catch(RuntimeException ex){attachError=ex.getClass().getSimpleName();hide();return false;}
    }
    private static boolean startsWork(String label){
        return label.equals("微信") || label.equals("QQ") || label.startsWith("添加") ||
                label.startsWith("完成（") || label.startsWith("重试") || label.equals("截取当前画面") ||
                label.equals("重新附加") || label.equals("返回原对话") || label.equals("继续选择");
    }
    private Button button(String label){
        Button b=new Button(service,null,android.R.attr.borderlessButtonStyle);b.setAllCaps(false);
        ActionFeedback.panelControl(b,surface,ink);b.setText(label);b.setTextSize(16);b.setMinWidth(dp(128));b.setMinimumWidth(dp(128));
        b.setMinHeight(0);b.setMinimumHeight(0);b.setPadding(dp(10),0,dp(10),0);return b;
    }
    private boolean visible(){
        return view!=null && view.isAttachedToWindow() && view.getWindowVisibility()==View.VISIBLE && view.isShown();
    }
    String windowStatus(){
        if(!attachError.isEmpty())return "挂载失败 "+attachError;
        if(lostWindow)return "浮窗已脱离窗口";
        if(view==null || !view.isAttachedToWindow())return "等待挂载";
        if(!visible())return "窗口暂不可见";
        return details?"操作面板可见":"贴边入口可见";
    }
    void hide(){
        LinearLayout old=view;
        view=null;current="";dragging=false;pressed=false;lostWindow=false;
        if(old!=null)try{wm.removeViewImmediate(old);}catch(IllegalArgumentException ignored){}
    }
}
