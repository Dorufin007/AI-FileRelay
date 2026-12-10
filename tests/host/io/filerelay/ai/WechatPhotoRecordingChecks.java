package io.filerelay.ai;

import android.view.accessibility.AccessibilityNodeInfo;
import java.util.Collections;

/** Menu and chooser layouts from the Honor recordings. No test tap advances a screen. */
public class WechatPhotoRecordingChecks {
    static void check(boolean yes,String message){if(!yes)throw new AssertionError(message);}
    static AccessibilityNodeInfo widget(String name,int id,int x,int y,boolean visible){
        AccessibilityNodeInfo n=ExportChecks.row(name);n.owner="com.tencent.mm";n.windowId=id;n.visible=visible;
        n.bounds.set(x-18,y-10,x+18,y+10);return n;
    }
    static AccessibilityNodeInfo panel(int id,AccessibilityNodeInfo... nodes){
        AccessibilityNodeInfo root=ExportChecks.row("",nodes);root.windowId=id;root.visible=false;
        root.owner="com.tencent.mm";return root;
    }
    static class Recording extends ExportChecks{
        int screen,opened,selected,allowed,scrolls;
        final boolean direct;
        Recording(boolean direct){super(true);this.direct=direct;frame.set(0,0,361,744);flow.initialWindow=10;flow.knownGallery=true;}
        AccessibilityNodeInfo tree(){
            if(screen==0)return panel(10);
            if(screen==1)return panel(11,widget("查看已保存的原图",11,64,666,false),
                    widget(direct?"用 AI 文件快传打开":"更多打开方式",11,direct?263:325,455,false));
            if(screen==2)return panel(12,widget("选择手机中的应用",12,140,280,false),
                    widget("AI 文件快传",12,100,350,false),widget("爱奇艺",12,100,399,false));
            return panel(13,widget("即将离开微信，打开“AI 文件快传”",13,155,335,false),
                    widget("允许",13,250,420,false));
        }
        @Override public boolean hold(int x,int y){return true;} // No response to the first attempt.
        @Override public boolean point(int x,int y){
            if(screen==0 && x==333 && y==715){screen=1;opened++;return true;}
            if(screen==1 && y==455 && x==(direct?263:325)){screen=direct?3:2;selected++;return true;}
            if(screen==2 && x==100 && y==350){screen=3;selected++;return true;}
            if(screen==3 && x==250 && y==420){screen=4;allowed++;return true;}
            throw new AssertionError("unexpected tap "+x+","+y+" on screen "+screen);
        }
        void tick(){
            time+=100;AccessibilityNodeInfo tree=tree();
            flow.photoOwner(tree.getWindowId(),true);
            flow.advance(Collections.singletonList(tree),false,true,false,false,frame,false,1,0,time,this);
        }
    }
    static void automatic(boolean direct){
        Recording r=new Recording(direct);
        for(int i=0;i<32 && r.screen<4;i++)r.tick();
        check(r.opened==1 && r.selected==(direct?1:2) && r.allowed==1 && r.flow.choseRelay(),
                "flow stalled or wrong destination at "+r.screen);
    }
    static void emptyAfterMeasurement(){
        for(boolean replaced:new boolean[]{false,true}){
            ExportChecks p=new ExportChecks(true){
                @Override public boolean revealPhotoRow(int y){clicks.add("scroll "+y);return true;}
            };
            p.frame.set(0,0,361,744);
            p.flow.photoOwner(9,true);
            AccessibilityNodeInfo link=widget("查看已保存的原图",9,42,666,true);
            for(int i=0;i<12;i++){
                int window=replaced && i>=1?18:9;p.flow.photoOwner(window,true);
                p.flow.advance(i==0?Collections.singletonList(panel(9,link)):Collections.emptyList(),
                        false,true,false,false,p.frame,false,1f,0,i*130,p);
            }
            if(replaced)p.expected();else p.expected("scroll 456","325,456");
            check(!p.flow.choseRelay(),"More was treated as delivery");
        }
    }
    static void wrongAndUnmeasured(){
        ExportChecks p=new ExportChecks(true);
        p.step(ExportChecks.row("",ExportChecks.row("即将离开微信，打开“爱奇艺”"),ExportChecks.row("取消"),ExportChecks.row("允许")));
        p.expected("wrong-photo-app-cancel");check(!p.flow.stopReason.isEmpty(),"wrong app kept retrying");
        ExportChecks empty=new ExportChecks(true);
        for(int i=0;i<10;i++)empty.flow.advance(Collections.emptyList(),false,true,false,false,empty.frame,false,1,0,i*100,empty);
        check(empty.clicks.stream().noneMatch(x->x.contains(",")),"unknown window received a gesture");
        empty.flow.checkPhotoDeadline(500);
        check(!empty.flow.checkPhotoDeadline(3699) && empty.flow.checkPhotoDeadline(3700),"no 3.2s stall bound");
    }
    public static void main(String[] args){
        automatic(false);automatic(true);emptyAfterMeasurement();wrongAndUnmeasured();
        System.out.println("PASS two WeChat image routes through invisible measured controls and real target confirmation; cached menu loses every node, window replacement, wrong app, bounded deadline");
    }
}
