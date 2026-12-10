package io.filerelay.ai;

import android.graphics.Rect;
import android.view.accessibility.*;
import java.util.Arrays;

public class WechatPhotoWindowChecks {
    static AccessibilityNodeInfo node(String text,int window){
        AccessibilityNodeInfo n=ExportChecks.row(text);
        n.owner=PlusService.WECHAT;n.windowId=window;
        n.bounds.set(920,1430,1060,1520);return n;
    }
    static void check(boolean condition,String message){
        if(!condition)throw new AssertionError(message);
    }
    public static void main(String[] args){
        PlusService service=new PlusService();
        AccessibilityWindowInfo gallery=new AccessibilityWindowInfo(9),menu=new AccessibilityWindowInfo(14);
        menu.focused=true;gallery.root=node("图片预览",9);service.active=gallery.root;
        service.windows=Arrays.asList(menu,gallery);
        Rect frame=new Rect();frame.set(0,0,1083,2346);
        WechatPhotoWindow reader=new WechatPhotoWindow();
        AccessibilityNodeInfo more=node("更多打开方式",14);
        reader.remember(more,100);
        check(reader.eventOwner(service,gallery,-1,150)==menu,"null root hid the foreground sheet");
        AccessibilityNodeInfo recovered=reader.read(service,menu,null,frame,3f,200);
        check(recovered==more,"event-only action missed");
        ExportChecks export=new ExportChecks(true);export.frame.set(0,0,1083,2346);
        export.step(recovered);export.step(ExportChecks.apps());export.expected("open-with","relay");
        reader.read(service,menu,null,frame,3f,240);check(service.clears==1,"cache retry loop");
        more.attached=false;
        check(reader.read(service,menu,null,frame,3f,300)==null,"used detached action");
        more.attached=true;
        check(reader.read(service,menu,null,frame,3f,2000)==null,"used stale action or another window");
        check(reader.eventOwner(service,gallery,14,2100)==menu,"lost a still-focused, previously verified sheet");
        menu.fresh=more;
        check(reader.read(service,menu,null,frame,3f,2600)==more,"did not recover fresh window root");
        reader.clear();menu.fresh=null;
        check(reader.read(service,menu,null,frame,3f,2800)==null,"reused an earlier export");
        AccessibilityWindowInfo chooser=new AccessibilityWindowInfo(55);
        chooser.root=ExportChecks.row("",node("选择手机中的应用",55),node("AI 文件快传",55),node("爱奇艺",55));
        menu.root=more;
        check(WechatPhotoWindow.chooseLayer(Arrays.asList(chooser,menu),chooser,3f)==chooser,
                "selected the old action row underneath the current list");
        chooser.root=ExportChecks.row("",node("即将离开微信，打开“爱奇艺”",55),node("允许",55));
        check(WechatPhotoWindow.chooseLayer(Arrays.asList(chooser,menu),chooser,3f)==chooser,
                "selected a covered action row during confirmation");
        reader.clear();
        AccessibilityNodeInfo header=node("选择手机中的应用",55),row=node("AI 文件快传",55);
        AccessibilityNodeInfo list=node("",55);list.children.add(header);list.children.add(row);header.parent=list;
        reader.remember(header,4000);
        check(reader.read(service,chooser,null,frame,3f,4100)==list,"used the event heading without its app row");
        System.out.println("PASS zero visible controls at 361x782 dp, fresh menu and event-only More into chooser, expired and detached controls rejected");
    }
}
