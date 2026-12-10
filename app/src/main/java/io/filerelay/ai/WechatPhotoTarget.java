package io.filerelay.ai;

import android.graphics.Rect;
import android.view.accessibility.AccessibilityNodeInfo;

/** Some windows index layout children but mark all of them invisible to accessibility.
 * Require two matching controls in one focused window and remeasure the target before tapping. */
final class WechatPhotoTarget {
    private final Rect previous=new Rect();
    private String previousKey="";
    private int owner=-1;
    private long since;
    private boolean sent;
    void clear(){owner=-1;previousKey="";sent=false;}
    static final class Controls{
        AccessibilityNodeInfo relay,more,shortcut,device,tools,footer,allow,message,foreign;
        String summary(){
            StringBuilder detail=new StringBuilder();
            mark(detail,"原图",footer);mark(detail,"快传格",shortcut);mark(detail,"更多",more);
            mark(detail,"应用列表",device);mark(detail,"快传行",relay);mark(detail,"允许",allow);
            if(foreign!=null)detail.append(" 离开提示未指明快传");
            return detail.toString();
        }
        private void mark(StringBuilder detail,String name,AccessibilityNodeInfo n){
            if(n!=null)detail.append(' ').append(name).append(n.isVisibleToUser()?"可见":"有布局");
        }
        void consider(AccessibilityNodeInfo n){
            String text=clean(n.getText()),desc=clean(n.getContentDescription());
            if(text.isEmpty())text=desc;
            switch(text){
                case "AI文件快传":relay=n;break;
                case "用AI文件快传打开":case "使用AI文件快传打开":shortcut=n;break;
                case "更多打开方式":more=n;break;
                case "选择手机中的应用":case "选择手机里的应用":device=n;break;
                case "保存图片":case "转发给":tools=n;break;
                case "查看已保存的原图":footer=n;break;
                case "允许":allow=n;break;
                default:
                    if(text.startsWith("即将离开微信")){
                        if(text.matches("即将离开微信[,，]?打开[“「\"]?AI文件快传[”」\"]?[。.！!？?]?"))message=n;
                        else foreign=n;
                    }
            }
        }
        private static String clean(CharSequence raw){
            if(raw==null || raw.length()>60)return "";
            return raw.toString().replaceAll("[\\s\\p{Z}]","").replaceFirst("[，,]按钮$","").replaceFirst("[›＞>]$","");
        }
    }
    String advance(Controls c,Rect frame,int window,float dp,long time,FileExport.Press press){
        AccessibilityNodeInfo target,proof;
        String key;
        if(c.foreign!=null){clear();return "";}
        if(c.allow!=null && c.message!=null){target=c.allow;proof=c.message;key="wechat-confirm";}
        else if(c.device!=null && c.relay!=null){target=c.relay;proof=c.device;key="relay";}
        else if(c.device==null && c.allow==null && (c.footer!=null || c.tools!=null) &&
                (c.shortcut!=null || c.more!=null)){
            proof=c.footer==null?c.tools:c.footer;
            target=c.shortcut!=null?c.shortcut:c.more;key=c.shortcut!=null?"direct-relay":"open-with";
        }else{clear();return "";}
        // Visible targets take the ordinary semantic click path.
        if(target.isVisibleToUser() || target.getWindowId()!=window || proof.getWindowId()!=window ||
                !target.isEnabled() || frame==null || !"com.tencent.mm".contentEquals(String.valueOf(target.getPackageName())) ||
                !"com.tencent.mm".contentEquals(String.valueOf(proof.getPackageName()))){clear();return "";}
        Rect r=new Rect(),anchor=new Rect();target.getBoundsInScreen(r);proof.getBoundsInScreen(anchor);
        boolean row=key.equals("relay");
        boolean below=row || key.equals("wechat-confirm") || proof==c.tools && c.footer==null &&
                AttachmentControls.named(proof,"转发给");
        boolean separated=below?r.centerY()>anchor.centerY()+8*dp:r.centerY()<anchor.centerY()-8*dp;
        if(!frame.contains(r) || !frame.contains(anchor) || !separated || r.height()<6*dp || r.height()>85*dp ||
                r.width()<16*dp || !row && r.width()>frame.width()*.52f || anchor.isEmpty()){
            clear();return "";
        }
        if(window!=owner || !key.equals(previousKey) || Math.abs(previous.centerX()-r.centerX())>3*dp ||
                Math.abs(previous.centerY()-r.centerY())>3*dp){
            previous.set(r.left,r.top,r.right,r.bottom);owner=window;previousKey=key;since=time;sent=false;
        }
        if(!sent && time-since>=180){
            sent=true;
            if(press.point(r.centerX(),r.centerY()))return key;
        }
        return "measuring-"+key;
    }
}
