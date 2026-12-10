package io.filerelay.ai;

import android.graphics.Rect;
import android.view.accessibility.AccessibilityNodeInfo;

/** Layout sampled from the Honor portrait composer; no personal document data is used. */
public class DeepSeekComposerChecks {
    static AccessibilityNodeInfo item(String text,int l,int t,int r,int b){
        AccessibilityNodeInfo n=new AccessibilityNodeInfo();n.text=text;n.bounds.set(l,t,r,b);return n;
    }
    static void require(boolean test){if(!test)throw new AssertionError("unexpected DeepSeek composer target");}
    public static void main(String[] args){
        AccessibilityNodeInfo screen=item("",0,68,710,1460);
        AccessibilityNodeInfo newChat=item("+",628,109,680,161);
        AccessibilityNodeInfo input=item("发消息或按住说话",49,1246,448,1296);
        AccessibilityNodeInfo reason=item("深度思考",49,1335,245,1397);
        AccessibilityNodeInfo search=item("智能搜索",263,1335,453,1397);
        AccessibilityNodeInfo plus=item("",516,1340,566,1392);
        AccessibilityNodeInfo voice=item("",606,1341,652,1391);
        screen.children.add(newChat);screen.children.add(input);screen.children.add(reason);screen.children.add(search);
        screen.children.add(voice);screen.children.add(plus);
        Rect fallback=new Rect();
        require(DeepSeekComposer.locate(screen,screen.bounds,2f,fallback)==plus && fallback.isEmpty());
        screen.children.remove(plus);require(DeepSeekComposer.locate(screen,screen.bounds,2f,fallback)==null);
        require(plus.bounds.contains(fallback.centerX(),fallback.centerY()));
        screen.children.remove(input);require(DeepSeekComposer.locate(screen,screen.bounds,2f,fallback)==null && fallback.isEmpty());
        screen.children.add(input);screen.children.remove(reason);
        require(DeepSeekComposer.locate(screen,screen.bounds,2f,fallback)==null && fallback.isEmpty());
        screen.children.add(reason);
        // DeepSeek with the first draft card still present: the old plus spot is now voice.
        AccessibilityNodeInfo card=item("",42,960,476,1118);
        card.children.add(item("First PDF ...",193,997,414,1050));
        card.children.add(item("78.8KB",193,1053,328,1102));
        screen.children.add(card);
        AccessibilityNodeInfo moved=item("",431,1342,477,1391);
        AccessibilityNodeInfo microphone=item("",517,1340,566,1392);
        screen.children.add(moved);screen.children.add(microphone);
        require(DeepSeekComposer.locate(screen,screen.bounds,2f,fallback)==moved);
        screen.children.remove(moved);require(DeepSeekComposer.locate(screen,screen.bounds,2f,fallback)==null);
        require(moved.bounds.contains(fallback.centerX(),fallback.centerY()));
        // A typed message removes the mic, even with an existing attachment.
        input.text="能传文件，QQ 的";input.editable=true;
        screen.children.remove(microphone);screen.children.add(plus);
        screen.children.remove(voice);
        AccessibilityNodeInfo send=item("发送",608,1338,656,1392);
        screen.children.add(send);
        require(DeepSeekComposer.locate(screen,screen.bounds,2f,fallback)==plus);
        screen.children.remove(plus);
        require(DeepSeekComposer.locate(screen,screen.bounds,2f,fallback)==null &&
                plus.bounds.contains(fallback.centerX(),fallback.centerY()));
        System.out.println("PASS observed right-hand plus, unlabelled composer fallback, no tap on new chat or voice, missing anchors stop.");
    }
}
