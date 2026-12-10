package testpeer;

import android.app.*;
import android.content.*;
import android.os.*;
import android.view.accessibility.*;
import java.util.*;

/** Instruments only a disposable AI fixture. Keeps the service enabled while inspecting overlays. */
public class PlusRoundTrip extends Instrumentation {
    private Bundle options;
    @Override public void onCreate(Bundle args){super.onCreate(args);options=args==null?new Bundle():args;start();}
    private AccessibilityNodeInfo exact(AccessibilityNodeInfo n,String text){
        if(n==null)return null;
        if(text.contentEquals(n.getText()==null?"":n.getText()) && n.isVisibleToUser() && n.isClickable())return n;
        for(int i=0;i<n.getChildCount();i++){AccessibilityNodeInfo hit=exact(n.getChild(i),text);if(hit!=null)return hit;}
        return null;
    }
    private void press(UiAutomation ui,String label) throws Exception {
        long end=SystemClock.elapsedRealtime()+85000;
        while(SystemClock.elapsedRealtime()<end){
            for(AccessibilityWindowInfo w:ui.getWindows()){
                if(w.getType()!=AccessibilityWindowInfo.TYPE_ACCESSIBILITY_OVERLAY)continue;
                AccessibilityNodeInfo root=w.getRoot();
                AccessibilityNodeInfo node=exact(root,label);
                if(node!=null && node.performAction(AccessibilityNodeInfo.ACTION_CLICK))return;
            }
            SystemClock.sleep(350);
        }
        throw new AssertionError("Missing overlay "+label);
    }
    @Override public void onStart(){
        Bundle report=new Bundle();
        try{
            UiAutomation ui=getUiAutomation(UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES);
            android.accessibilityservice.AccessibilityServiceInfo info=ui.getServiceInfo();
            info.flags|=android.accessibilityservice.AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS;
            ui.setServiceInfo(info);
            Context c=getTargetContext();
            Peer p=(Peer)startActivitySync(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
                .setClass(c,Peer.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_CLEAR_TASK));
            String chat=options.getString("chat","微信");boolean screenshot=options.getBoolean("capture",false) || "yes".equals(options.getString("screen"));
            runOnMainSync(()->p.plus.performClick());
            press(ui,chat);press(ui,screenshot?"截取当前画面":"添加附件");
            long end=SystemClock.elapsedRealtime()+85000;
            String want=screenshot?"result screenshot":"result 1";
            while(!want.equals(Peer.receipt) && SystemClock.elapsedRealtime()<end)SystemClock.sleep(350);
            if(!want.equals(Peer.receipt)||p.isDestroyed()||Peer.owner!=p) throw new AssertionError("Original activity receipt: "+Peer.receipt);
            report.putString("stream","PASS existing conversation instance: "+chat+" / "+want+"\n");finish(Activity.RESULT_OK,report);
        }catch(Throwable e){report.putString("stream",android.util.Log.getStackTraceString(e));finish(Activity.RESULT_CANCELED,report);}
    }
}
