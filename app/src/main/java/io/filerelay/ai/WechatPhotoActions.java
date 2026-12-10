package io.filerelay.ai;

import android.graphics.Rect;
import android.view.accessibility.AccessibilityNodeInfo;
import java.util.ArrayList;
import java.util.List;

/** Actions in the gallery sheet, where WeChat can split one caption across several virtual views. */
final class WechatPhotoActions {
    private static final String[] PREFIX={"发送给朋友","AI处理","收藏","搜一搜"};

    private static String clean(CharSequence raw){
        return raw==null?"":raw.toString().replaceAll("[\\s\\p{Z}\\p{Cf}，,、|｜。:：;；“”「」]+","")
                .replace("按钮","").replace("转发给朋友","发送给朋友").replace("使用AI文件快传打开","用AI文件快传打开");
    }
    private static String caption(AccessibilityNodeInfo node){
        String text=clean(node.getText());
        return text.isEmpty()?clean(node.getContentDescription()):text;
    }
    private static Rect bounds(AccessibilityNodeInfo n){Rect r=new Rect();n.getBoundsInScreen(r);return r;}

    private static String joinedCaption(AccessibilityNodeInfo node,int[] budget){
        if(node==null || !node.isVisibleToUser() || --budget[0]<0)return "";
        String own=caption(node);
        if(!own.isEmpty())return own;
        StringBuilder result=new StringBuilder();
        for(int i=0;i<node.getChildCount() && budget[0]>0;i++){
            result.append(joinedCaption(node.getChild(i),budget));
            if(result.length()>40)break;
        }
        return result.toString();
    }

    private static boolean aboveTools(Rect first,List<AccessibilityNodeInfo> nodes,float dp){
        for(AccessibilityNodeInfo n:nodes){
            if(!AttachmentControls.named(n,"保存图片","定位到聊天位置","此聊天的全部图片与视频","查看此次聊天的全部图片和视频"))continue;
            Rect r=bounds(n);
            if(r.isEmpty() || r.width()>130*dp || r.height()>125*dp)continue;
            int gap=r.centerY()-first.centerY();
            if(gap>=55*dp && gap<=140*dp)return true;
        }
        return false;
    }

    static AccessibilityNodeInfo find(List<AccessibilityNodeInfo> nodes,Rect frame,float dp,boolean direct){
        if(frame==null || frame.isEmpty())return null;
        String wanted=direct?"用AI文件快传打开":"更多打开方式";
        for(AccessibilityNodeInfo n:nodes){
            Rect r=bounds(n);
            if(n.getChildCount()==0 || r.isEmpty() || r.width()>130*dp || r.height()>125*dp ||
                    !frame.contains(r.centerX(),r.centerY()))continue;
            if(joinedCaption(n,new int[]{20}).equals(wanted))return n;
        }
        // Some galleries publish the two lines as peers, with no tile parent.
        for(AccessibilityNodeInfo first:nodes){
            String prefix=caption(first);
            if(prefix.length()<2 || prefix.equals(wanted) || !wanted.startsWith(prefix))continue;
            Rect a=bounds(first);
            if(a.isEmpty() || a.width()>120*dp || a.height()>34*dp || !frame.contains(a.centerX(),a.centerY()))continue;
            for(AccessibilityNodeInfo second:nodes){
                if(second.getWindowId()!=first.getWindowId() || !wanted.substring(prefix.length()).equals(caption(second)))continue;
                Rect b=bounds(second);
                if(!b.isEmpty() && b.width()<=120*dp && b.height()<=34*dp &&
                        Math.abs(a.centerX()-b.centerX())<=13*dp && b.centerY()>a.centerY() &&
                        b.top>=a.bottom-4*dp && b.top<=a.bottom+8*dp && frame.contains(b.centerX(),b.centerY()))return first;
            }
        }
        // A Compose/accessibility bridge can merge the captions into the enclosing sheet
        // while retaining the physical bounds on two separate native rows.
        String prefix="发送给朋友AI处理收藏搜一搜";
        String withRelay=prefix+"用AI文件快传打开更多打开方式";
        String onlyMore=prefix+"更多打开方式";
        int declaredCount=0;
        for(AccessibilityNodeInfo n:nodes){
            String text=clean(n.getContentDescription())+clean(n.getText());
            if(text.contains(withRelay)){declaredCount=6;break;}
            if(text.contains(onlyMore))declaredCount=5;
        }
        for(AccessibilityNodeInfo row:nodes){
            Rect area=bounds(row);
            if(area.width()<frame.width()*.65f || area.height()<32*dp || area.height()>155*dp)continue;
            int count=row.getChildCount();
            if(count!=5 && count!=6)continue;
            List<AccessibilityNodeInfo> cells=new ArrayList<>();
            for(int i=0;i<count;i++){
                AccessibilityNodeInfo cell=row.getChild(i);
                if(cell==null || !cell.isVisibleToUser())break;
                Rect r=bounds(cell);
                if(r.width()<20*dp || r.width()>120*dp || r.height()<20*dp || r.height()>135*dp ||
                        !area.contains(r.centerX(),r.centerY()) || !frame.contains(r.centerX(),r.centerY()))break;
                cells.add(cell);
            }
            if(cells.size()!=count)continue;
            cells.sort((a,b)->Integer.compare(bounds(a).centerX(),bounds(b).centerX()));
            Rect first=bounds(cells.get(0)),last=bounds(cells.get(count-1));
            float pitch=(last.centerX()-first.centerX())/(float)(count-1);
            if(pitch<34*dp || pitch>116*dp)continue;
            boolean aligned=true;
            for(int i=1;i<count;i++){
                Rect r=bounds(cells.get(i));
                if(Math.abs(r.centerY()-first.centerY())>9*dp || Math.abs(r.centerX()-first.centerX()-i*pitch)>9*dp)aligned=false;
            }
            if(!aligned)continue;
            String rowText=clean(row.getContentDescription())+clean(row.getText());
            String ordered=count==6?withRelay:onlyMore;
            boolean declared=rowText.contains(ordered);
            if(!declared && declaredCount==count && aboveTools(first,nodes,dp)){
                declared=true;
                for(int i=0;i<count;i++){
                    String name=joinedCaption(cells.get(i),new int[]{16});
                    String expected=i<4?PREFIX[i]:i==count-1?"更多打开方式":"用AI文件快传打开";
                    if(!name.isEmpty() && !name.equals(expected)){declared=false;break;}
                }
            }
            if(direct && (!declared || count!=6))continue;
            // When WeChat omits the caption for its overflow cell, identify that cell
            // only in the complete known row, with the preceding actions individually verified.
            if(!declared){
                boolean verified=last.right>=frame.right-pitch*.65f;
                for(int i=0;i<PREFIX.length;i++){
                    if(!joinedCaption(cells.get(i),new int[]{16}).equals(PREFIX[i]))verified=false;
                }
                if(count==6 && !joinedCaption(cells.get(4),new int[]{16}).equals("用AI文件快传打开"))verified=false;
                String tail=joinedCaption(cells.get(count-1),new int[]{16});
                if(!verified || !(tail.isEmpty() || tail.equals("更多") || tail.equals("…") || tail.equals("更多打开方式")))continue;
            }
            return cells.get(direct?4:count-1);
        }
        return null;
    }

    static final class OverflowPoint {
        final int x,y,window;
        OverflowPoint(int x,int y,int window){this.x=x;this.y=y;this.window=window;}
    }
    // Native gallery anchors, all from the same foreground sheet. The saved-original
    // footer is optional. Without it, require both the forwarding title and the image tools.
    static OverflowPoint opaqueOverflow(Rect frame,float dp,AccessibilityNodeInfo saved,
                                       AccessibilityNodeInfo cancel,AccessibilityNodeInfo heading,AccessibilityNodeInfo saveTool){
        if(frame==null || cancel==null)return null;
        int window=cancel.getWindowId();
        Rect bottom=bounds(cancel);
        if(bottom.isEmpty() || !frame.contains(bottom.centerX(),bottom.centerY()) || bottom.height()>82*dp ||
                Math.abs(bottom.centerX()-frame.centerX())>frame.width()*.12f)return null;
        Rect title=heading==null?null:bounds(heading);
        if(title!=null && (heading.getWindowId()!=window || title.height()>82*dp))return null;
        int y;
        float unit;
        Rect footer=saved==null?null:bounds(saved);
        if(footer!=null && !footer.isEmpty()){
            if(saved.getWindowId()!=window || !frame.contains(footer.centerX(),footer.centerY()) ||
                    footer.height()>82*dp || footer.bottom>bottom.top+4*dp)return null;
            unit=bottom.centerY()-footer.centerY();
            y=footer.centerY()-Math.round(3.85f*unit);
            if(title!=null && !title.isEmpty()){
                int span=footer.centerY()-title.centerY();
                if(span<6.1f*unit || span>7.7f*unit)return null;
                y=title.centerY()+Math.round(.44f*span);
            }
        }else{
            if(title==null || title.isEmpty() || saveTool==null || saveTool.getWindowId()!=window)return null;
            Rect tool=bounds(saveTool);
            if(tool.isEmpty() || tool.width()>125*dp || tool.height()>105*dp ||
                    tool.centerX()>frame.left+frame.width()*.25f || !frame.contains(tool.centerX(),tool.centerY()))return null;
            int span=tool.centerY()-title.centerY(),gap=bottom.centerY()-tool.centerY();
            if(gap<45*dp || gap>155*dp)return null;
            unit=span/5.55f;
            y=title.centerY()+Math.round(.54f*span);
        }
        if(unit<42*dp || unit>78*dp || frame.width()<5.1f*unit || frame.width()>7.25f*unit ||
                frame.bottom-bottom.centerY()>unit*1.85f || y-frame.top<unit*2.5f)return null;
        int x=frame.right-Math.round(.68f*unit);
        return frame.contains(x,y)?new OverflowPoint(x,y,window):null;
    }

    // This link is unique to WeChat's saved-original picture sheet. Its baseline
    // and the action icons move together with the panel, including during inset changes.
    static OverflowPoint fromSavedFooter(Rect frame,float dp,AccessibilityNodeInfo saved){
        if(saved==null || frame==null || dp<=0)return null;
        Rect link=bounds(saved);
        if(link.isEmpty() || !frame.contains(link) || link.height()>64*dp ||
                link.left>frame.left+32*dp || frame.width()<320*dp || frame.width()>440*dp ||
                frame.height()<=frame.width() || link.centerY()<frame.centerY())return null;
        float bottomGap=(frame.bottom-link.centerY())/dp;
        if(bottomGap<55 || bottomGap>128)return null;
        int y=link.centerY()-Math.round(210*dp),x=frame.right-Math.round(36*dp);
        return frame.contains(x,y)?new OverflowPoint(x,y,saved.getWindowId()):null;
    }

    static boolean conflictingCell(List<AccessibilityNodeInfo> nodes,OverflowPoint point,float dp){
        for(AccessibilityNodeInfo n:nodes){
            Rect r=bounds(n);
            if(r.isEmpty() || r.width()>125*dp || r.height()>128*dp || !r.contains(point.x,point.y))continue;
            String label=caption(n);
            if(!label.isEmpty() && !label.equals("更多") && !label.equals("…") && !label.equals("更多打开方式"))return true;
        }
        return false;
    }

    private WechatPhotoActions(){}
}
