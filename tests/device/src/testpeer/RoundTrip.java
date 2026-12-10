package testpeer;
import android.app.*;
import android.content.*;
import android.os.*;
import android.view.accessibility.AccessibilityNodeInfo;
import java.util.*;

public class RoundTrip extends Instrumentation {
    private final ArrayList<String> passes = new ArrayList<>();
    private void passed(String s) {
        passes.add(s); Bundle b=new Bundle(); b.putString("stream","PASS "+s+"\n"); sendStatus(0,b);
    }
    @Override public void onCreate(Bundle b){super.onCreate(b);start();}
    private void click(String... labels) throws Exception {
        long deadline=SystemClock.elapsedRealtime()+100000; String last="";
        do {
            AccessibilityNodeInfo root=getUiAutomation().getRootInActiveWindow();
            if(root!=null) {
                // Slow software-only AVDs can put a system or launcher ANR above DocumentsUI.
                // Keep ANRs from the product or either test peer visible as test failures.
                boolean shellDialog = !root.findAccessibilityNodeInfosByText("Quickstep isn't responding").isEmpty()
                        || !root.findAccessibilityNodeInfosByText("System UI isn't responding").isEmpty();
                boolean slowSystem = !root.findAccessibilityNodeInfosByText("Process system isn't responding").isEmpty();
                if(shellDialog || slowSystem) {
                    String action = shellDialog ? "Close app" : "Wait";
                    for(AccessibilityNodeInfo button:root.findAccessibilityNodeInfosByText(action))
                        if(button.isClickable()) { button.performAction(AccessibilityNodeInfo.ACTION_CLICK); break; }
                    SystemClock.sleep(500);
                    continue;
                }
                ArrayDeque<AccessibilityNodeInfo> nodes=new ArrayDeque<>();nodes.add(root);
                StringBuilder seen=new StringBuilder();
                while(!nodes.isEmpty()) {
                    AccessibilityNodeInfo node=nodes.remove(); CharSequence text=node.getText();
                    if(text!=null) {
                        seen.append(" | ").append(text);
                        for(String label:labels) if(text.toString().startsWith(label)) {
                            AccessibilityNodeInfo p=node;
                            while(p!=null) {
                                if(p.isClickable()&&p.performAction(AccessibilityNodeInfo.ACTION_CLICK))return;
                                p=p.getParent();
                            }
                        }
                    }
                    for(int j=0;j<node.getChildCount();j++){AccessibilityNodeInfo c=node.getChild(j);if(c!=null)nodes.add(c);}
                }
                last=seen.toString();
            }
            SystemClock.sleep(350);
        }while(SystemClock.elapsedRealtime()<deadline);
        throw new AssertionError("No button "+Arrays.toString(labels)+" in "+last);
    }
    private void receipt(String expected) {
        long deadline=SystemClock.elapsedRealtime()+80000;
        while(!expected.equals(Peer.receipt) && !Peer.receipt.startsWith("FAIL") && SystemClock.elapsedRealtime()<deadline)SystemClock.sleep(150);
        if(!expected.equals(Peer.receipt))throw new AssertionError("expected "+expected+" got "+Peer.receipt);
        Peer.receipt="";
    }
    private Peer home(){
        Intent i=new Intent(Intent.ACTION_MAIN).setClass(getTargetContext(),Peer.class).addCategory(Intent.CATEGORY_LAUNCHER).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
        return (Peer)startActivitySync(i);
    }
    @Override public void onStart(){
        Bundle result=new Bundle();
        try {
            io.filerelay.ai.StorageChecks.run(getTargetContext());
            passed("cache capacity, in-flight protection, expiry, cleanup and same-name isolation");
            Peer single=home();runOnMainSync(()->single.send(false));
            click("ChatGPT");receipt("forward 1");passed("VIEW PDF: name, MIME, length, exact bytes and read-only grant in another UID");
            Peer batch=home();runOnMainSync(()->batch.send(true));
            click("ChatGPT   ·   上次使用");receipt("forward 2");passed("SEND_MULTIPLE with mixed MIME and remembered target");
            Peer peer=home();runOnMainSync(()->peer.pick(false));
            click(Samples.NAMES[0]);receipt("result 1");passed("GET_CONTENT returns selected file to original caller");
            runOnMainSync(()->peer.pick(true));
            click(Samples.NAMES[0]);receipt("result 1");passed("system OPEN_DOCUMENT reads Chat DocumentsProvider");
            runOnMainSync(()->peer.pick(false));click("打开 QQ");click("SEND SAMPLE TO RELAY","Send sample to relay");
            click("作为附件返回");receipt("result 1");passed("picker to chat to relay and back to original caller");
            result.putString("stream","PASS all "+passes.size()+" cross-app checks\n");finish(Activity.RESULT_OK,result);
        }catch(Throwable e){
            result.putString("stream",android.util.Log.getStackTraceString(e));finish(Activity.RESULT_CANCELED,result);
        }
    }
}
