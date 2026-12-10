package io.filerelay.ai;

import android.graphics.Rect;
import android.view.accessibility.AccessibilityNodeInfo;
import java.util.ArrayList;
import java.util.List;
import java.util.TreeSet;

/** The Honor image chooser pages horizontally and has no "just once" footer. */
final class ShareGrid {
    private int window=-1, moves, unchanged, firstRowY;
    private String owner="", previous="";
    private long lastMove=-1;
    private boolean stopped;
    boolean finished(){return stopped;}
    String hint(){return stopped?"应用列表里未找到快传":"正在翻页找 AI 文件快传";}

    static final class Tiles {
        final List<AccessibilityNodeInfo> labels=new ArrayList<>();
        final TreeSet<String> names=new TreeSet<>();
        AccessibilityNodeInfo relay,anchor;
        int familiar;
        boolean relayRow;
        boolean twoRows;
        final int rowTolerance;
        String owner;
        int window;

        Tiles(AccessibilityNodeInfo root,Rect frame,float dp){
            owner=String.valueOf(root.getPackageName());window=root.getWindowId();rowTolerance=Math.round(36*dp);
            collect(root,frame,dp,new int[]{400});
            // The final page can have four tiles above one, or just the target tile.
            if(relay!=null){
                Rect target=bounds(relay);
                for(AccessibilityNodeInfo peer:labels){
                    Rect r=bounds(peer);
                    if(Math.abs(r.centerX()-target.centerX())>48*dp && Math.abs(r.centerY()-target.centerY())<22*dp){
                        relayRow=true;break;
                    }
                }
            }
            // Match two columns on both rows. Chat bubbles and single-column resolvers do not form this grid.
            for(AccessibilityNodeInfo a:labels){
                Rect x=bounds(a);
                if(!hasTileBelow(x,dp))continue;
                for(AccessibilityNodeInfo b:labels){
                    Rect y=bounds(b);
                    if(Math.abs(x.centerX()-y.centerX())>48*dp && Math.abs(x.centerY()-y.centerY())<22*dp &&
                            hasTileBelow(y,dp)){
                        twoRows=true;anchor=a;return;
                    }
                }
            }
        }
        private boolean hasTileBelow(Rect upper,float dp){
            for(AccessibilityNodeInfo n:labels){
                Rect lower=bounds(n);
                int gap=lower.centerY()-upper.centerY();
                if(Math.abs(lower.centerX()-upper.centerX())<28*dp && gap>48*dp && gap<180*dp)return true;
            }
            return false;
        }
        private void collect(AccessibilityNodeInfo n,Rect frame,float dp,int[] budget){
            if(n==null || --budget[0]<0)return;
            if(n.isVisibleToUser()){
                Rect r=bounds(n);
                String label=label(n);
                if(!label.isEmpty() && !r.isEmpty() && frame.contains(r.centerX(),r.centerY()) &&
                    r.width()<=frame.width()*.34f && r.height()<=112*dp && r.centerY()>frame.top+frame.height()*.32f){
                    labels.add(n);
                    if(names.add(label) && AttachmentControls.equalsLabel(label,"发送给好友","发送给朋友","通过邮件发送",
                            "保存到网盘","使用荣耀文档查看","图库","问问Kimi","音乐","隔空传送","加入知识库","问问ima"))familiar++;
                    if(label.equals("AI文件快传"))relay=n;
                }
            }
            for(int i=0;i<n.getChildCount() && budget[0]>0;i++)collect(n.getChild(i),frame,dp,budget);
        }
        private static String label(AccessibilityNodeInfo n){
            CharSequence s=n.getText();if(s==null || s.length()==0)s=n.getContentDescription();
            if(s==null || s.length()>65)return "";
            return s.toString().replaceAll("[\\s\\p{Z}]+","").replaceFirst("[,，]按钮$","");
        }
        private static Rect bounds(AccessibilityNodeInfo n){Rect r=new Rect();n.getBoundsInScreen(r);return r;}
    }
    // Honor publishes the first row before the rest of the sheet on some devices.
    // Use the named target only when two distinct share actions align with it.
    static AccessibilityNodeInfo firstRowRelay(AccessibilityNodeInfo root,Rect frame,float dp){
        if(root==null || frame.isEmpty())return null;
        FirstRow row=new FirstRow(root,frame,dp);
        row.read(root);
        return row.verified?row.relay:null;
    }
    private static final class FirstRow {
        final Rect frame;
        final int window;
        final String owner;
        final float dp;
        final Rect[] peers=new Rect[3];
        AccessibilityNodeInfo relay;
        Rect target;
        int remaining=140;
        boolean verified;
        FirstRow(AccessibilityNodeInfo root,Rect frame,float dp){
            this.frame=frame;this.dp=dp;window=root.getWindowId();owner=String.valueOf(root.getPackageName());
        }
        void read(AccessibilityNodeInfo n){
            if(n==null || --remaining<0 || verified)return;
            if(n.isVisibleToUser() && n.isEnabled() && n.getWindowId()==window){
                String label=Tiles.label(n);
                int slot;
                switch(label){
                    case "AI文件快传":slot=3;break;
                    case "发送给好友":case "发送给朋友":slot=0;break;
                    case "通过邮件发送":slot=1;break;
                    case "保存到网盘":slot=2;break;
                    default:slot=-1;
                }
                if(slot>=0 && owner.contentEquals(String.valueOf(n.getPackageName()))){
                    Rect r=Tiles.bounds(n);
                    if(!r.isEmpty() && frame.contains(r) && r.width()<=frame.width()*.34f &&
                            r.height()<=112*dp && r.width()>=14*dp){
                        if(slot==3){relay=n;target=r;}else peers[slot]=r;
                        if(target!=null){
                            for(int i=0;i<peers.length;i++)for(int j=i+1;j<peers.length;j++){
                                if(onRow(peers[i]) && onRow(peers[j]) &&
                                        Math.abs(peers[i].centerX()-peers[j].centerX())>40*dp){verified=true;return;}
                            }
                        }
                    }
                }
            }
            for(int i=0;i<n.getChildCount() && remaining>0 && !verified;i++)read(n.getChild(i));
        }
        boolean onRow(Rect peer){
            return peer!=null && Math.abs(peer.centerX()-target.centerX())>40*dp &&
                    Math.abs(peer.centerY()-target.centerY())<22*dp;
        }
    }
    boolean matches(Tiles t){
        boolean same=window==t.window && owner.equals(t.owner);
        if(t.relay!=null && (t.relayRow && t.familiar>=2 ||
                same && (t.relayRow || Math.abs(firstRowY-Tiles.bounds(t.relay).centerY())<=t.rowTolerance)))return true;
        return t.twoRows && t.names.size()>=3 && (t.familiar>=2 ||
                same && Math.abs(firstRowY-Tiles.bounds(t.anchor).centerY())<=t.rowTolerance);
    }
    void visit(Tiles t,long time,FileExport.Press press){
        if(t.relay!=null)return;
        firstRowY=Tiles.bounds(t.anchor).centerY();window=t.window;owner=t.owner;
        String signature=t.names.toString();
        if(stopped || lastMove>=0 && time-lastMove<(signature.equals(previous)?850:320))return;
        unchanged=signature.equals(previous)?unchanged+1:0;
        if(unchanged>=2 || moves>=12){stopped=true;return;}
        previous=signature;lastMove=time;moves++;
        press.reveal(t.anchor);
    }
}
