package io.filerelay.ai;

import android.graphics.Rect;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityWindowInfo;
import java.util.List;
import java.util.Locale;

/** Observe a presentation opening inside a chat app without activating any control. */
final class PresentationWatch {
    private final PlusService service;
    private String host="";
    private int cardWindow=-1,eventWindow=-1,shownWindow=-1;
    private boolean probing,exporting;
    private EntryTrace log,windowsLog;
    PresentationWatch(PlusService service){this.service=service;}
    static boolean ppt(CharSequence label){
        if(label==null || label.length()>260)return false;
        String name=label.toString().trim().toLowerCase(Locale.ROOT);
        return name.endsWith(".ppt") || name.endsWith(".pptx");
    }
    static boolean readerClass(String cls){
        String s=cls.toLowerCase(Locale.ROOT);
        return s.endsWith("pptpreviewactivity") || s.endsWith("pptreaderactivity") ||
                s.endsWith("presentationvieweractivity") || s.endsWith("pptvieweractivity");
    }
    void start(String pkg,int window,String reason){
        host=pkg;cardWindow=window;eventWindow=-1;shownWindow=-1;exporting=false;probing=true;
        log=new EntryTrace(service,EntryTrace.PPT,"PPT 入口 · "+(PlusService.WECHAT.equals(pkg)?"微信":"QQ"));
        log.add(reason+" · 窗口 "+window);
    }
    void card(String pkg,int id,String name){
        if(ppt(name))start(pkg,id,"点开 PPT 文件卡片");
        else if(!name.isEmpty() && pending(pkg)){
            finish("已点开其他文件");eventWindow=-1;shownWindow=-1;
        }
    }
    void windowEvent(String pkg,int id,String cls,boolean presentation){
        // Save evidence even when neither the card nor the reader identified itself as PPT.
        if(windowsLog==null)windowsLog=new EntryTrace(service,EntryTrace.WINDOWS,"近期聊天窗口");
        String kind=cls.startsWith(pkg+".") && cls.matches("[a-zA-Z0-9_.$]{1,150}")?
                cls.substring(cls.lastIndexOf('.')+1):"未提供阅读器类名";
        windowsLog.window((PlusService.WECHAT.equals(pkg)?"微信":"QQ")+" · 窗口 "+id+" · "+kind+
                (presentation?" · 已提供 PPT 标识":""));
        if(presentation){
            if(!pkg.equals(host) || log==null || !probing && shownWindow!=id)start(pkg,-1,"收到 PPT 预览事件");
            eventWindow=id;
        }else if(pkg.equals(host) && (id!=eventWindow || cls.startsWith(pkg+".")))eventWindow=-1;
    }
    boolean pending(String pkg){return probing && pkg.equals(host);}
    long nextCheck(){return log!=null && log.age()<1200?90:350;}
    private void finish(String reason){
        if(probing && log!=null)log.add(reason);
        probing=false;
    }
    void foreground(String pkg,int window){
        if(!probing)return;
        if(pkg.equals(host))log.window("前台为来源应用 · 窗口 "+window);
        else if(!pkg.isEmpty())log.window("前台为"+(PlusService.isChat(pkg)?"其他聊天应用":PlusService.ai(pkg)>=0?"AI 应用":"其他应用")+" · 窗口 "+window);
        if(log.age()>=12000)finish("12 秒观察结束，未确认预览入口");
    }
    // A filename inside the conversation is insufficient. Inspect only this foreground
    // window's title or an actual top toolbar, never an underlying window or chat card.
    String evidence(String pkg,AccessibilityNodeInfo root,boolean searchToolbar){
        if(root==null || !pkg.contentEquals(String.valueOf(root.getPackageName())))return "";
        int id=root.getWindowId();
        if(pkg.equals(host) && eventWindow>=0 && id==eventWindow)return "预览窗口事件";
        List<AccessibilityWindowInfo> windows=service.getWindows();
        AccessibilityWindowInfo top=null;
        for(AccessibilityWindowInfo w:windows){
            if(w.getId()==id && w.getType()==AccessibilityWindowInfo.TYPE_APPLICATION){
                top=w;
                if(ppt(w.getTitle()))return "窗口标题";
                break;
            }
        }
        String hit=toolbar(root,searchToolbar);
        if(!hit.isEmpty() || top==null)return hit;
        // The QQ slide reader can focus a separate, tiny page counter while its
        // document title belongs to the full reader immediately underneath.
        Rect badge=new Rect();top.getBoundsInScreen(badge);
        float dp=service.getResources().getDisplayMetrics().density;
        if(!PlusService.QQ.equals(pkg) || badge.isEmpty() || badge.width()>165*dp || badge.height()>80*dp)return "";
        boolean below=false;
        for(AccessibilityWindowInfo w:windows){
            if(w.getId()==id){below=true;continue;}
            if(!below || w.getType()!=AccessibilityWindowInfo.TYPE_APPLICATION &&
                    w.getType()!=AccessibilityWindowInfo.TYPE_SYSTEM)continue;
            if(android.os.Build.VERSION.SDK_INT>=33 && w.getDisplayId()!=top.getDisplayId())continue;
            Rect area=new Rect();w.getBoundsInScreen(area);
            if(!area.contains(badge) || !FileExport.readerFrame(area,dp))continue;
            AccessibilityNodeInfo body=w.getRoot();
            if(w.getType()!=AccessibilityWindowInfo.TYPE_APPLICATION || body==null ||
                    !pkg.contentEquals(String.valueOf(body.getPackageName())))return "";
            if(ppt(w.getTitle()) || !toolbar(body,searchToolbar).isEmpty())return "页码浮层下的 PPT 标题";
            return "";
        }
        return "";
    }
    private String toolbar(AccessibilityNodeInfo root,boolean searchToolbar){
        int id=root.getWindowId();
        if(!searchToolbar)return "";
        Rect frame=new Rect();root.getBoundsInScreen(frame);
        if(frame.isEmpty())return "";
        int barBottom=frame.top+Math.min(frame.height()/5,Math.round(100*service.getResources().getDisplayMetrics().density));
        List<AccessibilityNodeInfo> hits=root.findAccessibilityNodeInfosByText(".ppt");
        if(hits!=null)for(AccessibilityNodeInfo n:hits){
            if(n==null || n.getWindowId()!=id || !n.isVisibleToUser() || !ppt(n.getText()) && !ppt(n.getContentDescription()))continue;
            Rect bounds=new Rect();n.getBoundsInScreen(bounds);
            if(!bounds.isEmpty() && frame.contains(bounds) && bounds.bottom<=barBottom && !FileExport.chatSurface(root))return "标题栏控件";
        }
        return "";
    }
    boolean stillOnCard(String pkg,int id){return pending(pkg) && cardWindow>=0 && cardWindow==id && eventWindow!=id;}
    void shown(String pkg,int id,String reason,boolean attached){
        if(!pkg.equals(host) || log==null || !probing && shownWindow!=id)start(pkg,-1,"发现 PPT 预览");
        log.state(reason+(attached?" · 浮窗已挂上":" · 正在等待挂上浮窗")+" · 窗口 "+id);
        if(attached){shownWindow=id;probing=false;}
    }
    void beginExport(String pkg,boolean isPpt,int id){
        exporting=false;
        if(!isPpt)return;
        if(log==null || !host.equals(pkg) || shownWindow!=id && !probing)start(pkg,-1,"识别到 PPT 文件");
        probing=false;exporting=true;log.add("开始请求原文件 · 窗口 "+id);
    }
    void exportState(String detail){if(exporting)log.state(detail);}
    boolean exporting(){return exporting;}
    void leaveExport(){exporting=false;}
}
