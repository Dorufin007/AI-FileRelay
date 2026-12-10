package io.filerelay.ai;

import android.graphics.Rect;
import android.os.Build;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityWindowInfo;
import java.util.ArrayDeque;

/** Recover the current WeChat picture sheet when its normal window read is empty. */
final class WechatPhotoWindow {
    private static final long EVENT_LIFETIME=1600;
    private static final class Sample {
        final AccessibilityNodeInfo source;
        final long at;
        Sample(AccessibilityNodeInfo n,long time){source=AccessibilityNodeInfo.obtain(n);at=time;}
    }
    private final ArrayDeque<Sample> samples=new ArrayDeque<>();
    private int window=-1,reads;
    private long lastRead;
    private String result="";

    void clear(){
        while(!samples.isEmpty())samples.removeLast().source.recycle();
        window=-1;reads=0;lastRead=0;result="";
    }
    void remember(AccessibilityNodeInfo n,long time){
        if(n==null || n.getWindowId()<0 || !PlusService.WECHAT.contentEquals(String.valueOf(n.getPackageName())))return;
        for(java.util.Iterator<Sample> it=samples.iterator();it.hasNext();){
            Sample old=it.next();
            if(old.source.equals(n)){it.remove();old.source.recycle();break;}
        }
        while(!samples.isEmpty() && (time-samples.peekLast().at>EVENT_LIFETIME || samples.size()>=5))
            samples.removeLast().source.recycle();
        samples.addFirst(new Sample(n,time));
    }
    AccessibilityWindowInfo eventOwner(PlusService svc,AccessibilityWindowInfo chosen,int verifiedMenu,long time){
        for(AccessibilityWindowInfo w:svc.getWindows()){
            if(chosen!=null && w.getId()==chosen.getId())break;
            if(w.getType()!=AccessibilityWindowInfo.TYPE_APPLICATION && w.getType()!=AccessibilityWindowInfo.TYPE_SYSTEM)continue;
            if(chosen!=null && Build.VERSION.SDK_INT>=33 && w.getDisplayId()!=chosen.getDisplayId())continue;
            AccessibilityNodeInfo root=w.getRoot();
            if(root!=null && !PlusService.WECHAT.contentEquals(String.valueOf(root.getPackageName()))){
                if(w.getType()==AccessibilityWindowInfo.TYPE_APPLICATION || w.isActive() || w.isFocused())break;
                continue;
            }
            if(w.isActive() || w.isFocused()){
                if(w.getId()==verifiedMenu)return w;
                for(Sample sample:samples){
                    if(time-sample.at>EVENT_LIFETIME)break;
                    if(sample.source.getWindowId()==w.getId())return w;
                }
            }
            if(w.getType()==AccessibilityWindowInfo.TYPE_APPLICATION || w.isActive() || w.isFocused())break;
        }
        return chosen;
    }
    static AccessibilityWindowInfo chooseLayer(java.util.List<AccessibilityWindowInfo> candidates,
                                               AccessibilityWindowInfo first,float dp){
        if(candidates.size()>1){
            AccessibilityWindowInfo firstMenu=null;
            for(AccessibilityWindowInfo w:candidates){
                AccessibilityNodeInfo node=w.getRoot();
                Rect frame=new Rect();w.getBoundsInScreen(frame);
                FileExport.PhotoSurface surface=FileExport.photoSurface(node);
                if(surface==FileExport.PhotoSurface.CONTACT || surface==FileExport.PhotoSurface.CONFIRMATION ||
                        surface==FileExport.PhotoSurface.CHOOSER)return w;
                if(FileExport.photoActionWindow(node,frame,dp))return w;
                if(surface==FileExport.PhotoSurface.BARRIER)break;
                if(surface==FileExport.PhotoSurface.MENU && firstMenu==null)firstMenu=w;
            }
            if(firstMenu!=null)return firstMenu;
        }
        return first;
    }
    String diagnostic(){
        return result.isEmpty()?"":" · 菜单重读 "+reads+" 次 · "+result;
    }
    private static boolean sameWindow(AccessibilityNodeInfo n,int id){
        return n!=null && id==n.getWindowId() && PlusService.WECHAT.contentEquals(String.valueOf(n.getPackageName()));
    }
    private static boolean readable(AccessibilityNodeInfo n,int id,Rect frame,float dp){
        return sameWindow(n,id) && (FileExport.readablePhotoTree(n) || FileExport.photoActionWindow(n,frame,dp));
    }
    private AccessibilityNodeInfo fromEvent(int id,Rect frame,float dp,long time){
        AccessibilityNodeInfo best=null;
        for(Sample sample:samples){
            if(time-sample.at>EVENT_LIFETIME)break;
            AccessibilityNodeInfo n=sample.source;
            if(!sameWindow(n,id) || !n.refresh())continue;
            for(int depth=0;depth<6 && sameWindow(n,id);depth++,n=n.getParent()){
                if(!n.isVisibleToUser())continue;
                FileExport.PhotoSurface surface=FileExport.photoSurface(n);
                if(surface==FileExport.PhotoSurface.CHOOSER || surface==FileExport.PhotoSurface.CONFIRMATION){
                    // An event may come from the list heading or the prompt text alone.
                    // Walk up to the container that includes the row or the Allow button.
                    if(AttachmentControls.action(n,"AI 文件快传","AI文件快传","允许")!=null)return n;
                    best=n;continue;
                }
                if(surface==FileExport.PhotoSurface.CONTACT || surface==FileExport.PhotoSurface.BARRIER)return n;
                if(FileExport.photoActionWindow(n,frame,dp) || FileExport.resolverSheet(n))return n;
                if(surface==FileExport.PhotoSurface.MENU)best=n;
            }
        }
        return best;
    }
    AccessibilityNodeInfo read(PlusService service,AccessibilityWindowInfo owner,AccessibilityNodeInfo initial,
                               Rect frame,float dp,long time){
        if(owner==null)return initial;
        int id=owner.getId();
        if(window!=id){window=id;reads=0;lastRead=0;result="";}
        if(readable(initial,id,frame,dp)){
            // A valid tree may describe only the gallery underneath the new chooser.
            if(!samples.isEmpty() && FileExport.photoSurface(initial)==FileExport.PhotoSurface.PREVIEW &&
                    !FileExport.photoActionWindow(initial,frame,dp)){
                AccessibilityNodeInfo event=fromEvent(id,frame,dp,time);
                if(event!=null){result="同一窗口事件提供了前台控件";return event;}
            }
            return initial;
        }
        if(reads==0 || time-lastRead>=(reads<3?450:1500)){
            lastRead=time;reads++;
            if(Build.VERSION.SDK_INT>=33)service.clearCache();
            // Reacquire the actual window after invalidating our service's cache.
            // A different window (even another WeChat window) cannot supply this control.
            for(AccessibilityWindowInfo w:service.getWindows())if(w.getId()==id){
                AccessibilityNodeInfo fresh=Build.VERSION.SDK_INT>=33?w.getRoot(0):w.getRoot();
                if(fresh!=null && Build.VERSION.SDK_INT<33)fresh.refresh();
                if(readable(fresh,id,frame,dp)){result="已重取窗口控件";return fresh;}
                break;
            }
            AccessibilityNodeInfo active=Build.VERSION.SDK_INT>=33?service.getRootInActiveWindow(0):service.getRootInActiveWindow();
            if(readable(active,id,frame,dp)){result="已重取活动窗口控件";return active;}
        }
        AccessibilityNodeInfo event=fromEvent(id,frame,dp,time);
        if(event!=null){result="已从当前窗口事件取回菜单";return event;}
        result=initial==null?"窗口没有返回控件树":"窗口没有返回可用控件";
        return initial;
    }
}
