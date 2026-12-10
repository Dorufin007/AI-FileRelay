package io.filerelay.ai;

import android.graphics.Rect;
import android.view.accessibility.AccessibilityNodeInfo;

/** Locates the attachment button on the right of DeepSeek's mode chips. */
final class DeepSeekComposer {
    static boolean inLowerPart(AccessibilityNodeInfo node,AccessibilityNodeInfo root){
        Rect area=bounds(node), frame=bounds(root);
        return frame.isEmpty() || (!area.isEmpty() && frame.contains(area.centerX(),area.centerY()) &&
                area.centerY()>frame.top+frame.height()*.44f);
    }
    private static Rect bounds(AccessibilityNodeInfo node){
        Rect r=new Rect();if(node!=null)node.getBoundsInScreen(r);return r;
    }
    // A draft file sits just above the editor, with its size in the same card.
    // Match two independent labels so an earlier message mentioning the filename is ignored.
    private static final String[] HINTS={"发消息","发消息或按住说话","发送消息或按住说话","Message","Message or hold to talk"};
    private static AccessibilityNodeInfo draftEditor(AccessibilityNodeInfo n,Rect chip,float dp,int[] budget){
        if(n==null || --budget[0]<0)return null;
        Rect r=bounds(n);
        if(n.isVisibleToUser() && n.isEnabled() && n.isEditable() && !r.isEmpty() &&
                r.centerX()<chip.right+100*dp && r.top<chip.centerY() &&
                r.bottom>=chip.top-100*dp && r.bottom<=chip.bottom+12*dp)return n;
        for(int i=n.getChildCount()-1;i>=0 && budget[0]>0;i--){
            AccessibilityNodeInfo field=draftEditor(n.getChild(i),chip,dp,budget);
            if(field!=null)return field;
        }
        return null;
    }
    static boolean hasDraft(java.util.List<AccessibilityNodeInfo> roots,String name){
        for(AccessibilityNodeInfo root:roots){
            Rect editor=bounds(AttachmentControls.action(root,HINTS));
            if(!editor.isEmpty() && draftCard(root,editor,name,new int[]{500}))return true;
        }
        return false;
    }
    private static boolean draftCard(AccessibilityNodeInfo node,Rect editor,String name,int[] budget){
        if(node==null || --budget[0]<0)return false;
        Rect area=bounds(node);
        if(node.isVisibleToUser() && !area.isEmpty() && area.bottom<=editor.top &&
                editor.top-area.bottom<Math.max(1,editor.height())*7 &&
                area.height()<editor.height()*6 && area.height()>0){
            boolean[] labels={false,false};
            cardLabels(node,name,labels,new int[]{20});
            if(labels[0] && labels[1])return true;
        }
        for(int i=0;i<node.getChildCount() && budget[0]>0;i++)
            if(draftCard(node.getChild(i),editor,name,budget))return true;
        return false;
    }
    private static void cardLabels(AccessibilityNodeInfo n,String name,boolean[] labels,int[] budget){
        if(n==null || --budget[0]<0 || !n.isVisibleToUser())return;
        for(CharSequence value:new CharSequence[]{n.getText(),n.getContentDescription()}){
            if(value==null || value.length()>320)continue;
            for(String part:value.toString().split("[，,\\n]")){
                String text=part.trim();
                String prefix=text.replaceFirst("(?:…|\\.{3})+$","").trim();
                if(name==null){
                    if(text.matches("(?i).+\\.[a-z][a-z0-9]{0,7}") || prefix.length()>=4 && !prefix.equals(text))labels[0]=true;
                }else if(name.equalsIgnoreCase(text) || (prefix.length()>=6 && !prefix.equals(text) && name.startsWith(prefix)))labels[0]=true;
                if(text.matches("(?i)[0-9]+(?:[.,][0-9]+)?\\s*(?:[kmgt]i?)?b"))labels[1]=true;
            }
        }
        for(int i=0;i<n.getChildCount() && budget[0]>0 && !(labels[0] && labels[1]);i++)cardLabels(n.getChild(i),name,labels,budget);
    }
    static AccessibilityNodeInfo locate(AccessibilityNodeInfo root,Rect frame,float density,Rect point){
        point.set(0,0,0,0);
        if(frame.isEmpty())return null;
        AccessibilityNodeInfo search=AttachmentControls.action(root,"智能搜索","联网搜索","网络搜索","Search","Web search");
        AccessibilityNodeInfo reason=AttachmentControls.action(root,"深度思考","深度思考 (R1)","深度思考（R1）","DeepThink","DeepThink (R1)");
        Rect rightChip=bounds(search),leftChip=bounds(reason);
        if(rightChip.isEmpty() || leftChip.isEmpty() || !frame.contains(rightChip) || !frame.contains(leftChip) ||
                Math.abs(leftChip.centerY()-rightChip.centerY())>12*density || leftChip.centerX()>=rightChip.left ||
                rightChip.centerY()<frame.top+frame.height()*.44f)return null;
        int y=rightChip.centerY();
        AccessibilityNodeInfo editor=draftEditor(root,rightChip,density,new int[]{500});
        if(editor==null)editor=AttachmentControls.action(root,HINTS);
        Rect input=bounds(editor);
        boolean typed=editor!=null && editor.isEditable() && !empty(editor.getText()) &&
                !AttachmentControls.equalsLabel(editor.getText(),HINTS);
        Rect send=bounds(AttachmentControls.action(root,"发送","发送消息","Send","Send message"));
        boolean sendAtEnd=!send.isEmpty() && send.centerX()>frame.right-frame.width()*.18f &&
                Math.abs(send.centerY()-y)<20*density;
        Rect voice=bounds(AttachmentControls.action(root,"语音","语音输入","语音模式","Voice","Voice input"));
        boolean micOnRow=!voice.isEmpty() && Math.abs(voice.centerY()-y)<20*density && voice.centerX()>rightChip.right;
        boolean compact=(sendAtEnd || (!input.isEmpty() && draftCard(root,input,null,new int[]{500}))) &&
                (!typed || micOnRow);
        // With a first attachment DeepSeek inserts Send at the right edge. Its
        // plus moves left when the mic is present. Typing hides that mic and restores the regular slot.
        int x=frame.left+Math.round(frame.width()*(compact?.64f:.762f));
        AccessibilityNodeInfo candidate=button(root,rightChip,frame,x,y,density,new int[]{500});
        if(candidate!=null){
            Rect actual=bounds(candidate);
            if(voice.contains(actual.centerX(),actual.centerY()) || send.contains(actual.centerX(),actual.centerY()))return null;
            return candidate;
        }
        // Only use a point for the two anchored portrait layouts. A named mic or
        // send control at that position excludes it even when the geometry matches.
        if(voice.contains(x,y) || send.contains(x,y))return null;
        if(frame.height()>frame.width() && !input.isEmpty() && input.top<y && input.bottom>=y-95*density &&
                leftChip.centerX()-frame.left<frame.width()*.31f &&
                rightChip.centerX()-frame.left>frame.width()*.40f && rightChip.centerX()-frame.left<frame.width()*.59f &&
                (compact ? rightChip.centerX()+16*density<x : rightChip.right+4*density<x) && x<frame.right-frame.width()*.18f)
            point.set(x-1,y-1,x+1,y+1);
        return null;
    }
    private static AccessibilityNodeInfo button(AccessibilityNodeInfo node,Rect chip,Rect frame,
            int x,int y,float dp,int[] budget){
        if(node==null || --budget[0]<0)return null;
        Rect r=bounds(node);
        boolean named=AttachmentControls.named(node,"＋","+","加号","添加","附件","更多功能","添加附件","Add","Add attachments");
        boolean anonymous=empty(node.getText()) && empty(node.getContentDescription());
        if(node.isVisibleToUser() && node.isEnabled() && !node.isEditable() && (named || (anonymous && node.isClickable())) &&
                r.centerX()>chip.centerX()+16*dp && r.centerX()<frame.right-frame.width()*.16f &&
                Math.abs(r.centerY()-y)<=16*dp && r.width()>=13*dp && r.width()<=72*dp &&
                r.height()>=13*dp && r.height()<=72*dp && (named || Math.abs(r.centerX()-x)<frame.width()*.047f))
            return node;
        for(int i=0;i<node.getChildCount() && budget[0]>0;i++){
            AccessibilityNodeInfo hit=button(node.getChild(i),chip,frame,x,y,dp,budget);
            if(hit!=null)return hit;
        }
        return null;
    }
    private static boolean empty(CharSequence s){return s==null || s.length()==0;}
    private DeepSeekComposer(){}
}
