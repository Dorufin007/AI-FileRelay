package io.filerelay.ai;

import android.graphics.Rect;
import android.view.accessibility.AccessibilityNodeInfo;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Observes the foreground sheet afresh after every action. A click does not imply a file receipt. */
final class FileExport {
    enum Stage {
        PREVIEW("正在打开文件菜单"), MENU("文件操作菜单"), APPS("打开方式列表"),
        SYSTEM("系统应用列表"), CONFIRM("请核对打开的应用"), RECEIVING("等待接收原文件"), WRONG("未找到快传");
        final String hint;
        Stage(String hint) { this.hint = hint; }
    }
    interface Press {
        boolean node(AccessibilityNodeInfo node, String key, boolean touch);
        boolean point(int x, int y);
        boolean hold(int x,int y);
        boolean reveal(AccessibilityNodeInfo neighbor);
        default boolean revealPhotoRow(int y){return false;}
        default boolean revealRelay(AccessibilityNodeInfo target){return false;}
        boolean scrollApps(AccessibilityNodeInfo row,AccessibilityNodeInfo once);
        default void rememberRelay(AccessibilityNodeInfo relay){}
        default boolean jumpToKnownRow(AccessibilityNodeInfo row,boolean reset){return false;}
        boolean back();
    }
    private static final String[] DEVICE = {"选择手机中的应用","选择其他应用","选择手机里的应用"};
    private static final String[] RELAY = {"AI 文件快传","AI文件快传"};
    private static final String[] ONCE = {"仅此一次","仅一次","Just once"};
    private Stage stage = Stage.PREVIEW;
    private boolean triedMoreNode, triedCorner, selectedRow, recovered, revealed, useMoreMenu;
    private int attempts, toolbarTaps, rowSwipes;
    private String blocked="";
    static final class ToolbarPosition {
        float fromRight=20, belowStatus=25;
        void remember(float x,float y){
            if(x>=6 && x<=50 && y>=8 && y<=62){fromRight=x;belowStatus=y;}
        }
    }
    private ToolbarPosition qqToolbar=new ToolbarPosition();
    private long overflowAt=-1;
    private float candidateRight,candidateTop;
    void reuseToolbar(ToolbarPosition measured){qqToolbar=measured;}
    private void recordOverflow(int x,int y,Rect frame,int top,float dp,long time){
        candidateRight=(frame.right-x)/dp;candidateTop=(y-Math.max(frame.top,top))/dp;overflowAt=time;
    }
    private long rowSwipeAt, opaqueRowSeen=-1, opaqueRowSwiped=-1;
    private int opaqueRowWindow=-1, opaqueRowX, opaqueRowY, opaqueMoreTaps;
    private void resetPhotoRow(){
        opaqueRowSeen=opaqueRowSwiped=-1;opaqueRowWindow=-1;opaqueMoreTaps=0;
    }
    private boolean cloudPreview, waitingForOriginal, recoveredSheet, explicitDocument;
    private long lastSheetAt, previewAgainAt=-1;
    boolean preparingOriginal(){return waitingForOriginal;}
    void confirmDocument(){explicitDocument=true;}
    void retryMore(){
        resetPhotoRow();alternateWechatRoute=true;useMoreMenu=true;
        action="";attempts=0;rowSwipes=0;rowSwipeAt=0;
    }
    enum Kind { DOCUMENT, PHOTO, UNKNOWN }
    final boolean photo;
    FileExport(){this(false);}
    FileExport(boolean photo){this.photo=photo;}
    private final ShareGrid grid=new ShareGrid();
    private boolean gridVisible, externalAppsRequested;
    private boolean requestedQqPhotoApps;
    boolean seekingQqPhotoApp(){
        return requestedQqPhotoApps && (stage==Stage.MENU || stage==Stage.APPS);
    }
    boolean useVisibleQqPhotoApp(AccessibilityNodeInfo root,Rect frame,float dp,long time,Press press){
        if(!seekingQqPhotoApp())return false;
        AccessibilityNodeInfo target=ShareGrid.firstRowRelay(root,frame,dp);
        if(target==null)return false;
        // The vertical "just once" resolver has its own selection/confirmation logic.
        if(AttachmentControls.indexed(root,ONCE)!=null || AttachmentControls.find(root,ONCE)!=null)return false;
        observe(Stage.APPS);gridVisible=true;
        if(activate(target,press,"grid-relay",time))selectedRow=true;
        return true;
    }
    boolean expectsApps(){return externalAppsRequested;}
    boolean isShareGrid(AccessibilityNodeInfo root,Rect frame,float dp){
        return expectsApps() && root!=null && grid.matches(new ShareGrid.Tiles(root,frame,dp));
    }
    int initialWindow=-1;
    private int frontWindow=-1;
    private final WechatPhotoTarget hiddenTarget=new WechatPhotoTarget();
    private boolean frontVerified;
    private final Rect anchorFrame=new Rect();
    private WechatPhotoActions.OverflowPoint lastMeasuredMore;
    private long measuredAt;
    void photoOwner(int id,boolean foreground){
        if(frontWindow!=id || !foreground)hiddenTarget.clear();
        frontWindow=id;frontVerified=foreground;
        if(!foreground || lastMeasuredMore!=null && lastMeasuredMore.window!=id)lastMeasuredMore=null;
    }
    void photoWindowChanged(){lastMeasuredMore=null;hiddenTarget.clear();}
    String stopReason="";
    private Stage timedStage;
    private long timedSince;
    boolean checkPhotoDeadline(long time){
        if(stage!=timedStage){timedStage=stage;timedSince=time;}
        return time-timedSince>=3200;
    }
    private boolean windowChanged,heldPhoto,dismissedContact;
    private long dismissedContactAt;
    private int photoMenuWindow=-1;
    int photoMenuWindow(){return stage==Stage.MENU?photoMenuWindow:-1;}
    private long requestedAppsAt=-1;
    boolean awaitingApps(long time){return externalAppsRequested && time-requestedAppsAt<2200;}

    static boolean readerFrame(Rect frame,float dp){
        return frame!=null && frame.width()>=230*dp && frame.height()>=290*dp;
    }
    static boolean wechatChatOrSettings(String name){
        if(name==null || !name.startsWith("com.tencent.mm."))return false;
        String cls=name.substring(name.lastIndexOf('.')+1).toLowerCase(Locale.ROOT);
        return cls.equals("chattingui") || cls.equals("launcherui") || cls.contains("chattingbackground") ||
                cls.contains("chatroominfo") || cls.contains("singlechatinfo") || cls.contains("chattinginfo");
    }
    static boolean photoClass(String name){
        return name!=null && name.toLowerCase(Locale.ROOT).matches(".*(?:imagegallery|imagepreview|imagebrowse|imageviewui|showimageui|galleryui|picturepreview|photoview|photopreview|pictureview|galleryscene|aioimage|aiogallery|troopphotoview).*");
    }
    static Kind windowKind(String className, CharSequence title){
        if(AttachmentControls.previewName(className))return Kind.DOCUMENT;
        if(photoClass(className))return Kind.PHOTO;
        String name=value(title);
        if(AttachmentControls.equalsLabel(name,"文件预览","文档预览","PDF预览") ||
                name.matches("(?i)[^\n\r]{1,220}\\.(?:pdf|docx?|xlsx?|pptx?|txt)(?:…|\\.{3})?"))return Kind.DOCUMENT;
        if(name.matches("(?i)[^/\n\r]{1,220}\\.(?:png|jpe?g|webp|gif|heic|heif|bmp|avif)") ||
                AttachmentControls.equalsLabel(name,"图片预览","查看大图","图片浏览","照片预览"))return Kind.PHOTO;
        return Kind.UNKNOWN;
    }
    static Kind previewKind(AccessibilityNodeInfo root,boolean wx,Rect frame,float dp,int headerBottom,Kind activity,String clickedFile){
        if(root==null)return activity;
        Page page=new Page(java.util.Collections.singletonList(root));
        if(wx && wechatPhotoSheet(page))return Kind.PHOTO;
        if(!wx && page.cloudNotice())return Kind.DOCUMENT;
        if(chatPage(page))return activity==Kind.PHOTO && photoClass(value(root.getClassName()))?Kind.PHOTO:Kind.UNKNOWN;
        String cls=value(root.getClassName());
        String header=AttachmentControls.sourceName(root,headerBottom,new int[]{270});
        if(photoClass(cls) || photoTools(page,frame,dp) || windowKind("",header)==Kind.PHOTO)return Kind.PHOTO;
        if(AttachmentControls.previewName(cls) || (!header.isEmpty() && !AttachmentControls.partialTitle(header)))
            return Kind.DOCUMENT;
        for(AccessibilityNodeInfo n:page.nodes){
            String view=value(n.getClassName()).toLowerCase(Locale.ROOT);
            if(photoClass(view))return Kind.PHOTO;
            if(view.contains("pdf") || view.contains("filereader") || view.contains("fileviewer"))
                return Kind.DOCUMENT;
        }
        if(!frame.isEmpty() && toolbarPhotoButton(page,wx,frame,dp,false)!=null)return Kind.PHOTO;
        if(!header.isEmpty() || (!wx && page.has("全屏","退出全屏") && page.has("转为图片","转成图片")))return Kind.DOCUMENT;
        if(!frame.isEmpty()){
            for(AccessibilityNodeInfo n:page.nodes)
                if(pageBadge(n,frame,dp))return Kind.DOCUMENT;
            // Long slide decks expose the overlay after the slide contents in traversal order.
            if(!wx){
                for(AccessibilityNodeInfo n:root.findAccessibilityNodeInfosByText("/"))
                    if(n.isVisibleToUser() && pageBadge(n,frame,dp))return Kind.DOCUMENT;
                for(AccessibilityNodeInfo n:root.findAccessibilityNodeInfosByText(".ppt"))
                    if(!AttachmentControls.sourceName(n,headerBottom,new int[]{1}).isEmpty())return Kind.DOCUMENT;
            }
        }
        if(activity!=Kind.UNKNOWN)return activity;
        return clickedFile.isEmpty()?Kind.UNKNOWN:Kind.DOCUMENT;
    }
    private static boolean chatPage(Page page){
        return page.editor || page.has("相册") && page.has("拍摄") && page.has("位置","红包","转账","个人名片") ||
                page.has("发送","按住说话","按住 说话","切换到键盘","切换到按住说话",
                "聊天信息","查找聊天记录","设置当前聊天背景","清空聊天记录","选择背景图","清空消息记录");
    }
    static boolean chatSurface(AccessibilityNodeInfo root){
        return chatPage(new Page(java.util.Collections.singletonList(root)));
    }
    private static boolean wechatPhotoSheet(Page p){
        if(p.hasPhotoStrip())return true;
        boolean image=p.has("保存图片","查看已保存的原图","此聊天的全部图片与视频","此聊天的全部图片和视频");
        return image && p.has("发送给朋友","转发给","AI处理","AI 处理","搜一搜","更多打开方式") ||
                p.has("转发给","发送给朋友") && p.has("更多打开方式") && p.has("取消","搜一搜") ||
                p.photoFooter() && (p.indexedIfMissing("取消")!=null || p.indexedIfMissing("转发给")!=null);
    }
    static boolean readablePhotoTree(AccessibilityNodeInfo root){
        if(root==null)return false;
        if(root.isVisibleToUser())return root.getChildCount()>0 ||
                !value(root.getText()).isEmpty() || !value(root.getContentDescription()).isEmpty();
        return !new Page(java.util.Collections.singletonList(root),true).nodes.isEmpty();
    }
    enum PhotoSurface { MENU, CONTACT, CHOOSER, CONFIRMATION, BARRIER, PREVIEW }
    private static boolean leaveMessage(Page page){
        for(AccessibilityNodeInfo n:page.nodes)
            if(value(n.getText()).contains("即将离开微信") || value(n.getContentDescription()).contains("即将离开微信"))return true;
        return false;
    }
    static PhotoSurface photoSurface(AccessibilityNodeInfo root){
        if(root==null)return PhotoSurface.BARRIER;
        Page p=new Page(java.util.Collections.singletonList(root),true);
        if(leaveMessage(p) || p.has("允许") && p.has("取消"))return PhotoSurface.CONFIRMATION;
        if(p.indexedIfMissing(DEVICE)!=null || p.has("更多打开方式") && p.has(RELAY) && !p.has("转发给","保存图片"))
            return PhotoSurface.CHOOSER;
        if(p.has("移除") && !chatPage(p))return PhotoSurface.CONTACT;
        if(wechatPhotoSheet(p))return PhotoSurface.MENU;
        String cls=value(root.getClassName()).toLowerCase(Locale.ROOT);
        return chatPage(p) || cls.contains("dialog") || cls.contains("popup")?PhotoSurface.BARRIER:PhotoSurface.PREVIEW;
    }
    static boolean photoActionWindow(AccessibilityNodeInfo root,Rect frame,float dp){
        if(root==null || frame==null || frame.isEmpty())return false;
        Page page=new Page(java.util.Collections.singletonList(root),true);
        if(chatPage(page) && !wechatPhotoSheet(page))return false;
        return page.explicitPhotoTarget(frame,dp) || page.hasPhotoStrip() &&
                (page.stripIcon(true,frame,dp)!=null || page.stripIcon(false,frame,dp)!=null);
    }
    static boolean canContinueFromMenu(AccessibilityNodeInfo root){
        if(root==null)return false;
        Page p=new Page(java.util.Collections.singletonList(root));
        return wechatPhotoSheet(p) || (!chatPage(p) || actionSheetWithEditor(p)) && (p.find(AttachmentControls.OPEN_WITH)!=null ||
                p.has("分享至","分享到","在电脑上打开","选择手机中的应用"));
    }
    private static boolean photoTools(Page page,Rect frame,float dp){
        for(AccessibilityNodeInfo node:page.nodes){
            Rect r=bounds(node);
            if(r.isEmpty() || !frame.contains(r.centerX(),r.centerY()) || r.centerY()<frame.top+frame.height()*.8f || r.height()>80*dp)continue;
            for(CharSequence v:new CharSequence[]{node.getText(),node.getContentDescription()}){
                String label=value(v).replace(" ","");
                if(label.startsWith("查看原图") || label.matches("[●•·\\s]{0,4}AI处理(?:[，,]按钮)?"))return true;
            }
        }
        return false;
    }
    private static AccessibilityNodeInfo toolbarPhotoButton(Page page,boolean wx,Rect frame,float dp,boolean trusted){
        String[] labels=wx ? AttachmentControls.MORE : new String[]{"分享","转发","分享图片","Share"};
        AccessibilityNodeInfo candidate=null;
        java.util.Set<Integer> positions=new java.util.HashSet<>();
        boolean gallery=false, tools=false;
        for(AccessibilityNodeInfo node:page.nodes){
            Rect r=bounds(node);
            if(r.isEmpty() || !frame.contains(r.centerX(),r.centerY()) ||
                r.centerY()<frame.top+frame.height()*.80f || r.height()>80*dp)continue;
            if(wx && (value(node.getText())+value(node.getContentDescription())).replace(" ","").contains("AI处理"))tools=true;
            if(AttachmentControls.named(node,"AI处理","保存图片","下载","下载图片","查看原图","原图","相册","缩略图","图片列表","全部图片","查看全部图片","查看全部图片和视频","图片和视频"))tools=true;
            String id=value(node.getViewIdResourceName()).toLowerCase(Locale.ROOT);
            if(AttachmentControls.named(node,labels) || id.matches(wx?".*/(?:more|more_btn|btn_more)":".*/(?:share|share_btn|btn_share|forward)")){
                if(r.centerX()>frame.centerX())candidate=node;
            }
            if(r.centerX()>frame.left+.59f*frame.width() && r.width()>=14*dp && r.width()<=60*dp &&
                    r.height()>=14*dp && r.height()<=60*dp && node.isEnabled() && (node.isClickable() || wx))
                positions.add(Math.round((float)r.centerX()/(8*dp)));
        }
        for(AccessibilityNodeInfo n:page.nodes){
            Rect r=bounds(n);
            String cls=value(n.getClassName()).toLowerCase(Locale.ROOT);
            if((cls.contains("image") || cls.contains("photo") || cls.endsWith("viewpager")) &&
                    r.width()>=frame.width()*.65f && r.height()>=frame.height()*.22f){gallery=true;break;}
        }
        boolean recognized=trusted || (!page.hasVisibleLabel && positions.size()>=3) || tools && (gallery || positions.size()>=3) || gallery && positions.size()>=3;
        if(!recognized)return null;
        if(candidate!=null)return candidate;
        // An icon-only gallery uses a trailing more/share button. Require three icons on one toolbar row.
        AccessibilityNodeInfo last=null;
        int x=0;
        for(AccessibilityNodeInfo n:page.nodes){
            Rect r=bounds(n);
            if(r.centerX()<frame.right-frame.width()*.16f || !frame.contains(r.centerX(),r.centerY()) ||
                r.centerY()<frame.top+frame.height()*.80f || r.width()<14*dp || r.width()>60*dp ||
                r.height()<14*dp || r.height()>60*dp || !(n.isClickable() || wx) || !n.isEnabled())continue;
            if(AttachmentControls.named(n,"下载","保存","保存图片","全部图片","相册","关闭"))continue;
            java.util.Set<Integer> peers=new java.util.HashSet<>();
            for(AccessibilityNodeInfo other:page.nodes){
                Rect v=bounds(other);
                if((other.isClickable() || wx) && v.centerX()>=frame.left+frame.width()*.50f &&
                    r.centerX()-v.centerX()>=20*dp && Math.abs(v.centerY()-r.centerY())<=10*dp &&
                    v.height()>=14*dp && v.height()<=60*dp && v.width()>=14*dp && v.width()<=70*dp)
                    peers.add(Math.round((float)v.centerX()/(8*dp)));
            }
            if(peers.size()>=2 && r.centerX()>x){x=r.centerX();last=n;}
        }
        return last;
    }
    private long toolbarAt;
    private boolean toolbarHidden, finalMenuRetry;
    private int opaqueCorners;
    private String action="";
    private long lastAttempt, firstObservation=-1, deviceVisibleSince=-1;
    private int listMoves;
    private long lastListMove,jumpedAt=-1;
    private boolean triedJump;
    private String previousRows="";
    private boolean listFinished, waitingForCheck;
    private long targetedScroll=-1;
    boolean knownGallery;
    private int resolverWindow=-1;
    private String resolverOwner="";
    private Rect relayBounds=new Rect();
    private boolean rowAcknowledged, onceVerified, resolverChoice;
    private long rowEventAt;
    private boolean leftDocument;
    boolean leftDocument(){return leftDocument;}
    boolean choseRelay(){return selectedRow;}
    void resumeReceipt(){selectedRow=true;observe(Stage.RECEIVING);}
    Stage stage() { return stage; }
    private int visibleNodes, frameWidth,frameHeight,peakPhotoMenuNodes;
    private boolean sawShortcut,sawMore;
    private String currentControls="";
    String photoTraceState(){
        return stage.name()+" 可见控件="+visibleNodes+" 快传="+sawShortcut+" 更多="+sawMore+
                " 动作="+(action.isEmpty()?"等待":action)+" 次数="+attempts+(lastMeasuredMore!=null?" 已定位操作行":"")+" "+currentControls;
    }
    String diagnostic(){
        return stage.hint+" · 窗口 "+frameWidth+"×"+frameHeight+" dp · 可见控件 "+visibleNodes+
                (photo && stage==Stage.MENU?"（本次菜单最多 "+peakPhotoMenuNodes+"）":"")+
                " · 快传入口 "+(sawShortcut?"可读":"未读到")+" · 更多打开方式 "+(sawMore?"可读":"未读到")+
                " · 当前动作 "+(action.isEmpty()?(triedCorner?"右上角":"等待"):action)+" ×"+attempts;
    }
    boolean isWorking(){
        return !(windowChanged && stage==Stage.PREVIEW) && stopReason.isEmpty() && stage!=Stage.WRONG && stage!=Stage.CONFIRM &&
                !(stage==Stage.SYSTEM && listFinished) && !(gridVisible && grid.finished());
    }
    String status(long time) {
        if(windowChanged && stage==Stage.PREVIEW)return "请回到刚才的附件预览";
        if(waitingForOriginal)return "QQ 正在准备原文件";
        if(gridVisible && selectedRow)return photo?"已选中快传，正在接收图片":"已选中快传，正在接收文件";
        if(gridVisible)return grid.hint();
        if(requestedQqPhotoApps && stage==Stage.MENU)return "正在 QQ 的分享列表中查找快传";
        if(photo && stage==Stage.PREVIEW)return attempts>=2?"图片分享菜单还没打开":"正在打开图片分享菜单";
        if(stage==Stage.PREVIEW && toolbarHidden){
            if(toolbarTaps>=2 && time-toolbarAt>=1500)return "未能展开文件工具栏";
            return toolbarTaps>=2?"正在重试展开工具栏":"正在展开文件工具栏";
        }
        if(previewAgainAt>=0)return "已回到附件预览，正在恢复";
        if(photo && stage==Stage.MENU && visibleNodes==0)return "正在重新读取图片的打开方式";
        if(stage==Stage.MENU && (useMoreMenu || alternateWechatRoute)){
            if(rowSwipes>=4 && action.isEmpty())return "微信未显示更多打开方式";
            return "正在打开更多方式";
        }
        if(stage==Stage.MENU && opaqueRowSeen>=0 && attempts==0)return "正在定位图片菜单末项";
        if(stage==Stage.SYSTEM && listFinished)return "此列表未找到快传";
        if(stage==Stage.SYSTEM && waitingForCheck)return "等待勾选快传";
        if(stage==Stage.SYSTEM && listMoves>0)return "正在找快传 · 第"+listMoves+"页";
        if (attempts>0 && time-lastAttempt>=1500) {
            if(stage==Stage.APPS && action.equals("relay"))return "仍在快传列表";
            if(stage==Stage.APPS && action.equals("expand-grid"))return "更多应用尚未展开";
            if(stage==Stage.MENU)return action.equals("direct-relay")?"微信还没交回文件":"打开方式没展开";
            if(stage==Stage.SYSTEM)return "仍在系统列表";
            if(stage==Stage.PREVIEW)return finalMenuRetry?"文件菜单仍未展开":"正重新打开菜单";
            if(stage==Stage.RECEIVING)return "还没收到原文件";
        }
        if(stage==Stage.PREVIEW && !blocked.isEmpty())return blocked;
        if(firstObservation>=0 && time-firstObservation>=3500 && attempts==0){
            if(stage==Stage.PREVIEW)return "没找到文件菜单";
            if(stage==Stage.MENU)return "未读到打开方式";
            if(stage==Stage.APPS)return "未读到快传条目";
        }
        switch(stage){
            case MENU: return photo?"正在查找图片的打开方式":"正在查找文件的打开方式";
            case APPS: return "正在打开方式列表中选择快传";
            case SYSTEM: return "正在系统应用列表中选择快传";
            case RECEIVING: return photo?"正在等待接收原图":"正在等待接收原文件";
            default: return stage.hint;
        }
    }
    private void observe(Stage next) {
        if(stage==next)return;
        resetPhotoRow();lastMeasuredMore=null;stage=next;action="";attempts=0;revealed=false;rowSwipes=0;rowSwipeAt=0;useMoreMenu=false;
        resolverWindow=-1;resolverOwner="";rowAcknowledged=false;
        listMoves=0;targetedScroll=-1;previousRows="";lastListMove=0;listFinished=false;waitingForCheck=false;
    }
    // Treat each click as a request. If the same page is still in front after the
    // transition settles, make one physical tap on the freshly resolved control.
    private boolean activate(AccessibilityNodeInfo node, Press press, String key, long time) {
        if(node==null)return false;
        if(!key.equals(action)){action=key;attempts=0;}
        if(attempts>=2 || (attempts>0 && time-lastAttempt<1200))return false;
        boolean touch=attempts>0;
        attempts++;
        lastAttempt=time;
        return press.node(node,key,touch);
    }

    // Read each window once. Repeating a remote tree walk per label used to hold up the UI.
    private static final class Page {
        final List<AccessibilityNodeInfo> nodes=new ArrayList<>();
        final List<AccessibilityNodeInfo> roots;
        int budget=420;
        boolean editor, hasVisibleLabel;
        final WechatPhotoTarget.Controls measuredControls;
        boolean searchedFooter;
        AccessibilityNodeInfo savedFooter;
        Page(List<AccessibilityNodeInfo> roots){this(roots,false);}
        Page(List<AccessibilityNodeInfo> roots,boolean gallery){this(roots,gallery,false);}
        Page(List<AccessibilityNodeInfo> roots,boolean gallery,boolean measure) {
            this.roots=roots;measuredControls=measure?new WechatPhotoTarget.Controls():null;
            for(AccessibilityNodeInfo root:roots)visit(root,false);
            if(gallery && nodes.isEmpty() && budget<=0){
                // A hidden chat-history subtree can consume the entire walk before the
                // newly appended native sheet. Search from the foreground end as well.
                budget=420;
                for(AccessibilityNodeInfo root:roots)visit(root,true);
            }
        }
        void visit(AccessibilityNodeInfo n,boolean reverse) {
            if(n==null || --budget<0)return;
            if(measuredControls!=null)measuredControls.consider(n);
            if(n.isVisibleToUser()){
                nodes.add(n);
                editor|=n.isEditable();
                hasVisibleLabel|=!value(n.getText()).isEmpty() || !value(n.getContentDescription()).isEmpty();
            }
            int count=n.getChildCount();
            for(int i=0;i<count && budget>0;i++)visit(n.getChild(reverse?count-i-1:i),reverse);
        }
        AccessibilityNodeInfo find(String... names) {
            for(AccessibilityNodeInfo n:nodes)
                if(AttachmentControls.actionLabel(n.getText(),names) || AttachmentControls.actionLabel(n.getContentDescription(),names))return n;
            return null;
        }
        AccessibilityNodeInfo indexedIfMissing(String... names){
            AccessibilityNodeInfo n=find(names);
            if(n!=null)return n;
            for(AccessibilityNodeInfo root:roots){
                if(root==null)continue;
                if(names==AttachmentControls.OPEN_WITH){
                    for(String word:new String[]{"打开","Open"}){
                        for(AccessibilityNodeInfo match:root.findAccessibilityNodeInfosByText(word)){
                            if(match.isVisibleToUser() && AttachmentControls.named(match,names))return match;
                        }
                    }
                    continue;
                }
                n=AttachmentControls.indexed(root,names);
                if(n!=null)return n;
            }
            return null;
        }
        boolean has(String... names){return find(names)!=null;}
        AccessibilityNodeInfo relayAppRow(Rect frame,float dp){
            List<AccessibilityNodeInfo> candidates=new ArrayList<>(nodes);
            for(AccessibilityNodeInfo root:roots)if(root!=null)candidates.addAll(root.findAccessibilityNodeInfosByText("快传"));
            AccessibilityNodeInfo best=null;long area=Long.MAX_VALUE;
            for(AccessibilityNodeInfo n:candidates){
                if(!n.isVisibleToUser() || !n.isEnabled())continue;
                // List, sheet and covered gallery can all contain the same two words.
                // Match a single application label, never a merged list or an image tile.
                String name=value(n.getText()).replaceAll("[\\s\\p{Z}]","");
                String desc=value(n.getContentDescription()).replaceAll("[\\s\\p{Z}]","").replaceFirst("[,，]按钮$","");
                if(!name.equals("AI文件快传") && !desc.equals("AI文件快传"))continue;
                Rect r=bounds(n);
                if(!r.isEmpty() && (frame==null || !frame.contains(r.centerX(),r.centerY()) || r.height()>90*dp))continue;
                long size=r.isEmpty()?Long.MAX_VALUE-1:(long)r.width()*r.height();
                if(size<area){area=size;best=n;}
            }
            return best;
        }
        boolean explicitPhotoTarget(Rect frame,float dp){
            if(directRelay(frame,dp)!=null)return true;
            AccessibilityNodeInfo open=indexedIfMissing(AttachmentControls.OPEN_WITH);
            return open!=null && tileSize(open,dp) && visiblePiece(open,frame,dp) ||
                    WechatPhotoActions.find(nodes,frame,dp,false)!=null || WechatPhotoActions.find(nodes,frame,dp,true)!=null;
        }
        AccessibilityNodeInfo directRelay(Rect frame,float dp) {
            for(AccessibilityNodeInfo n:nodes){
                AccessibilityNodeInfo target=shortcutTile(n,dp);
                if(onScreen(target,frame,dp))return target;
            }
            for(AccessibilityNodeInfo r:roots){
                if(r==null)continue;
                for(AccessibilityNodeInfo n:r.findAccessibilityNodeInfosByText("快传")){
                    AccessibilityNodeInfo target=shortcutTile(n,dp);
                    if(onScreen(target,frame,dp))return target;
                }
            }
            return null;
        }
        // WeChat can expose a single accessibility description for the action strip,
        // while the small icon views have bounds but no names or click listeners.
        private static String caption(AccessibilityNodeInfo n){
            String label=value(n.getContentDescription());
            if(label.isEmpty())label=value(n.getText());
            if(label.length()<18 || !label.contains("搜一搜"))return "";
            return label.replace("按钮","").replaceAll("[\\s\\p{Z}，,、|｜。;；“”「」]+","");
        }
        private static String stripActions(AccessibilityNodeInfo n){
            String s=caption(n);
            String prefix="发送给朋友AI处理收藏搜一搜";
            int start=s.indexOf(prefix);
            if(start<0)return "";
            String rest=s.substring(start+prefix.length());
            if(rest.startsWith("用AI文件快传打开更多打开方式"))return "relay-more";
            if(rest.startsWith("更多打开方式"))return "more";
            return "";
        }
        // The document viewer and the gallery expose different native action strips.
        // A document strip can name the whole row while its icon children have no text.
        AccessibilityNodeInfo documentStripTarget(boolean direct,Rect frame,float dp){
            if(frame==null || frame.isEmpty())return null;
            for(AccessibilityNodeInfo strip:nodes){
                Rect row=bounds(strip);
                if(row.width()<frame.width()*.67f || row.height()<36*dp || row.height()>150*dp)continue;
                String raw=value(strip.getContentDescription());
                if(raw.isEmpty())raw=value(strip.getText());
                String[] actions=raw.replaceAll("[\\s\\p{Z}“”「」]+","").split("[，,、|｜]+");
                int target=-1,computer=-1,forward=-1;
                for(int i=0;i<actions.length;i++){
                    if(actions[i].equals("在电脑上打开"))computer=i;
                    if(actions[i].equals("转发给朋友"))forward=i;
                    if(direct ? actions[i].matches("(?:用|使用)AI文件快传打开") : actions[i].equals("更多打开方式"))target=i;
                }
                if(target<0 || forward<0 || computer<0 || actions.length<4)continue;
                java.util.TreeMap<Integer,AccessibilityNodeInfo> icons=new java.util.TreeMap<>();
                for(int i=0;i<strip.getChildCount();i++){
                    AccessibilityNodeInfo cell=strip.getChild(i);
                    if(cell==null || !cell.isVisibleToUser())continue;
                    AccessibilityNodeInfo n=actionIcon(cell,frame,dp,0);
                    if(n!=null && row.contains(bounds(n)))icons.put(bounds(n).centerX(),n);
                }
                java.util.List<AccessibilityNodeInfo> cells=new ArrayList<>(icons.values());
                if(cells.size()<3 || cells.size()>actions.length)continue;
                int pitch=bounds(cells.get(1)).centerX()-bounds(cells.get(0)).centerX();
                if(pitch<40*dp || pitch>115*dp)continue;
                Rect first=bounds(cells.get(0));boolean aligned=true;
                for(int i=1;i<cells.size();i++){
                    Rect r=bounds(cells.get(i));
                    if(Math.abs(r.centerX()-first.centerX()-i*pitch)>7*dp || Math.abs(r.centerY()-first.centerY())>6*dp)aligned=false;
                }
                if(!aligned)continue;
                int offset=0;
                if(cells.size()!=actions.length){
                    // A clipped row needs an individually labelled anchor, or the index is ambiguous.
                    offset=Integer.MIN_VALUE;
                    for(AccessibilityNodeInfo n:nodes){
                        int index=AttachmentControls.equalsLabel(n.getText(),"在电脑上打开") ||
                                AttachmentControls.equalsLabel(n.getContentDescription(),"在电脑上打开")?computer:
                                AttachmentControls.equalsLabel(n.getText(),"转发给朋友") ||
                                AttachmentControls.equalsLabel(n.getContentDescription(),"转发给朋友")?forward:-1;
                        Rect r=bounds(n);
                        if(index<0 || !row.contains(r) || r.isEmpty() || r.width()>115*dp)continue;
                        int col=Math.round((float)(r.centerX()-first.centerX())/pitch);
                        if(col>=0 && col<cells.size() && Math.abs(first.centerX()+col*pitch-r.centerX())<9*dp){offset=index-col;break;}
                    }
                    if(offset<0)continue;
                }
                int visible=target-offset;
                if(visible>=0 && visible<cells.size())return cells.get(visible);
            }
            return null;
        }
        boolean photoFooter(){
            if(searchedFooter)return savedFooter!=null;
            searchedFooter=true;
            for(AccessibilityNodeInfo n:nodes){
                if(savedOriginal(n)){savedFooter=n;return true;}
            }
            for(AccessibilityNodeInfo r:roots)if(r!=null){
                for(AccessibilityNodeInfo n:r.findAccessibilityNodeInfosByText("已保存的原图")){
                    if(n.isVisibleToUser() && savedOriginal(n)){savedFooter=n;return true;}
                }
            }
            return false;
        }
        private static boolean savedOriginal(AccessibilityNodeInfo n){
            for(CharSequence raw:new CharSequence[]{n.getText(),n.getContentDescription()}){
                if(raw!=null && raw.length()<28 && raw.toString().contains("已保存的原图") &&
                        value(raw).replaceAll("[\\s\\p{Z}＞>›〉]+","").equals("查看已保存的原图"))return true;
            }
            return false;
        }
        boolean hasPhotoStrip(){
            for(AccessibilityNodeInfo n:nodes)if(!stripActions(n).isEmpty())return true;
            return false;
        }
        private AccessibilityNodeInfo captionInRow(String name,Rect row,float dp){
            for(AccessibilityNodeInfo n:nodes){
                if(!AttachmentControls.named(n,name))continue;
                Rect r=bounds(n);
                if(!r.isEmpty() && r.width()<=110*dp && row.contains(r.centerX(),r.centerY()))return n;
            }
            return null;
        }
        AccessibilityNodeInfo stripIcon(boolean direct,Rect frame,float dp){
            if(frame==null || frame.isEmpty())return null;
            for(AccessibilityNodeInfo strip:nodes){
                Rect row=bounds(strip);
                if(row.width()<frame.width()*.67f || row.height()<32*dp || row.height()>155*dp)continue;
                String actions=stripActions(strip);
                if(actions.isEmpty() || direct && !actions.equals("relay-more"))continue;
                // Require all named cells in order. A horizontally clipped/virtualized row
                // must not shift an inferred application by one column.
                int count=actions.equals("relay-more")?6:5;
                java.util.TreeMap<Integer,AccessibilityNodeInfo> icons=new java.util.TreeMap<>();
                for(AccessibilityNodeInfo n:nodes){
                    Rect r=bounds(n);
                    if(r.width()<20*dp || r.width()>74*dp || r.height()<20*dp || r.height()>74*dp ||
                            Math.abs(r.width()-r.height())>6*dp || !row.contains(r.centerX(),r.centerY()))continue;
                    Integer key=icons.floorKey(r.centerX()+Math.round(5*dp));
                    if(key!=null && Math.abs(key-r.centerX())<=5*dp)continue;
                    icons.put(r.centerX(),n);
                }
                if(icons.size()!=count){
                    // On a clipped row WeChat sometimes drops the first or last icon.
                    // Two *named* adjacent native actions locate the column even then.
                    String[] names={"发送给朋友","AI处理","收藏","搜一搜"};
                    int target=direct?4:count-1;
                    for(int i=1;i<names.length;i++){
                        AccessibilityNodeInfo prev=captionInRow(names[i-1],row,dp),next=captionInRow(names[i],row,dp);
                        if(prev==null || next==null)continue;
                        Rect left=bounds(prev),right=bounds(next);
                        int pitch=right.centerX()-left.centerX();
                        if(left.isEmpty() || right.isEmpty() || !row.contains(left.centerX(),left.centerY()) ||
                                !row.contains(right.centerX(),right.centerY()) || pitch<36*dp || pitch>120*dp ||
                                Math.abs(left.centerY()-right.centerY())>7*dp)continue;
                        int x=right.centerX()+(target-i)*pitch;
                        for(AccessibilityNodeInfo icon:icons.values()){
                            Rect r=bounds(icon);
                            if(Math.abs(r.centerX()-x)<6*dp && visiblePiece(icon,frame,dp))return icon;
                        }
                    }
                    continue;
                }
                java.util.List<AccessibilityNodeInfo> cells=new ArrayList<>(icons.values());
                Rect first=bounds(cells.get(0)),last=bounds(cells.get(count-1));
                float pitch=(last.centerX()-first.centerX())/(float)(count-1);
                if(pitch<36*dp || pitch>125*dp)continue;
                boolean aligned=true;
                for(int i=1;i<count;i++){
                    Rect r=bounds(cells.get(i));
                    if(Math.abs(r.centerY()-first.centerY())>6*dp ||
                            Math.abs(r.centerX()-first.centerX()-i*pitch)>7*dp){aligned=false;break;}
                }
                AccessibilityNodeInfo target=cells.get(direct?4:count-1);
                if(aligned && visiblePiece(target,frame,dp))return target;
            }
            return null;
        }
        // Virtual rows can expose their entire caption and the first four tiles,
        // but no node for the fifth. Derive its slot from native siblings in this row.
        boolean pressNamedPhotoSlot(Rect frame,float dp,boolean direct,Press press){
            if(frame==null || frame.isEmpty())return false;
            String[] anchors={"发送给朋友","AI处理","收藏","搜一搜"};
            for(AccessibilityNodeInfo strip:nodes){
                String actions=stripActions(strip);
                if(actions.isEmpty() || direct && !actions.equals("relay-more"))continue;
                Rect row=bounds(strip);
                if(row.width()<frame.width()*.65f || row.height()<32*dp || row.height()>150*dp)continue;
                int index=direct?4:actions.equals("relay-more")?5:4;
                for(int i=3;i>=1;i--){
                    AccessibilityNodeInfo a=captionInRow(anchors[i-1],row,dp),b=captionInRow(anchors[i],row,dp);
                    if(a==null || b==null)continue;
                    Rect left=bounds(a),right=bounds(b);
                    int pitch=right.centerX()-left.centerX();
                    if(pitch<38*dp || pitch>110*dp || Math.abs(left.centerY()-right.centerY())>7*dp)continue;
                    int x=right.centerX()+(index-i)*pitch,y=right.centerY();
                    if(!row.contains(x,y) || !frame.contains(x,y) || x>frame.right-12*dp)continue;
                    // Never press a competing named cell in a shifted or reordered row.
                    boolean occupied=false;
                    for(AccessibilityNodeInfo n:nodes){
                        Rect r=bounds(n);
                        if(r.width()>115*dp || !r.contains(x,y))continue;
                        if(!value(n.getText()).isEmpty() || !value(n.getContentDescription()).isEmpty()){occupied=true;break;}
                    }
                    if(!occupied && press.point(x,y))return true;
                }
            }
            return false;
        }
        AccessibilityNodeInfo iconAbove(AccessibilityNodeInfo label,Rect frame,float dp){
            if(label==null)return null;
            Rect text=bounds(label);
            if(text.isEmpty() || text.height()>38*dp)return label;
            AccessibilityNodeInfo nearest=null;int gap=Integer.MAX_VALUE;
            for(AccessibilityNodeInfo n:nodes){
                Rect r=bounds(n);
                int distance=text.top-r.bottom;
                if(r.width()<24*dp || r.width()>68*dp || r.height()<24*dp || r.height()>68*dp ||
                        Math.abs(r.width()-r.height())>6*dp || Math.abs(r.centerX()-text.centerX())>9*dp ||
                        distance< -3*dp || distance>18*dp || !visiblePiece(n,frame,dp))continue;
                if(distance<gap){nearest=n;gap=distance;}
            }
            return nearest==null?label:nearest;
        }
        boolean directIconBetweenNeighbors(AccessibilityNodeInfo target,Rect frame,float dp,Press press){
            if(target==null || frame==null || frame.isEmpty())return false;
            for(AccessibilityNodeInfo tile=target;tile!=null;tile=tile.getParent()){
                AccessibilityNodeInfo row=tile.getParent();
                if(row==null)return false;
                int count=row.getChildCount();
                for(int i=1;i+1<count;i++){
                    if(!tile.equals(row.getChild(i)))continue;
                    AccessibilityNodeInfo before=actionIcon(row.getChild(i-1),frame,dp,0);
                    AccessibilityNodeInfo after=actionIcon(row.getChild(i+1),frame,dp,0);
                    if(before==null || after==null)continue;
                    Rect left=bounds(before),right=bounds(after);
                    if(Math.abs(left.centerY()-right.centerY())>6*dp)continue;
                    int gap=right.centerX()-left.centerX();
                    if(gap<92*dp || gap>220*dp)continue;
                    int x=(left.centerX()+right.centerX())/2,y=(left.centerY()+right.centerY())/2;
                    Rect caption=bounds(target);
                    if(!caption.isEmpty() && Math.abs(caption.centerX()-x)>11*dp)continue;
                    return frame.contains(x,y) && press.point(x,y);
                }
                Rect area=bounds(row);
                if(area.width()>frame.width()*.7f)break;
            }
            return false;
        }
        private AccessibilityNodeInfo actionIcon(AccessibilityNodeInfo tile,Rect frame,float dp,int depth){
            if(tile==null || !tile.isVisibleToUser() || depth>3)return null;
            Rect r=bounds(tile);
            if(r.width()>=26*dp && r.width()<=72*dp && Math.abs(r.width()-r.height())<=5*dp && frame.contains(r))
                return tile;
            if(r.width()>145*dp || tile.getChildCount()>12)return null;
            for(int i=0;i<tile.getChildCount();i++){
                AccessibilityNodeInfo icon=actionIcon(tile.getChild(i),frame,dp,depth+1);
                if(icon!=null)return icon;
            }
            return null;
        }
        AccessibilityNodeInfo wxActionAnchor(Rect frame,float dp){
            String[] labels={"发送给朋友","搜一搜","AI处理","AI 处理","收藏","在电脑上打开","转发给朋友"};
            for(AccessibilityNodeInfo n:nodes)
                if(AttachmentControls.named(n,labels) && onScreen(n,frame,dp) && !bounds(n).isEmpty())return n;
            for(AccessibilityNodeInfo root:roots){
                AccessibilityNodeInfo n=AttachmentControls.indexed(root,labels);
                if(onScreen(n,frame,dp) && !bounds(n).isEmpty())return n;
            }
            return null;
        }
        AccessibilityNodeInfo wechatOpenWith(Rect frame,float dp){
            for(AccessibilityNodeInfo n:nodes){
                AccessibilityNodeInfo t=openTile(n,frame,dp);
                if(t!=null)return t;
            }
            for(AccessibilityNodeInfo root:roots)if(root!=null)
                for(AccessibilityNodeInfo n:root.findAccessibilityNodeInfosByText("更多打开")){
                    AccessibilityNodeInfo t=openTile(n,frame,dp);
                    if(t!=null)return t;
                }
            // A condensed action may expose just “更多” while the rest of its caption is clipped.
            AccessibilityNodeInfo anchor=wxActionAnchor(frame,dp);
            if(anchor!=null)for(AccessibilityNodeInfo n:nodes){
                if(!AttachmentControls.named(n,"更多","更多打开…","更多打开...","更多打开⋯"))continue;
                Rect a=bounds(anchor),b=bounds(n);
                if(!b.isEmpty() && Math.abs(a.centerY()-b.centerY())<=24*dp &&
                        b.centerX()>a.centerX()+24*dp && b.width()<112*dp && visiblePiece(n,frame,dp))return n;
            }
            return null;
        }
        private static AccessibilityNodeInfo openTile(AccessibilityNodeInfo n,Rect frame,float dp){
            if(n==null || !n.isVisibleToUser() || frame==null || !tileSize(n,dp))return null;
            for(CharSequence raw:new CharSequence[]{n.getText(),n.getContentDescription()}){
                String s=value(raw);
                if(s.isEmpty() || s.length()>80)continue;
                for(String part:s.split("[，,、|｜]")){
                    String label=part.replaceAll("[\\s\\p{Z}]+","");
                    boolean match=label.matches("更多打开方(?:式)?[.…⋯]*");
                    if(!match && label.equals("更多打开")){
                        AccessibilityNodeInfo tile=n.getParent();
                        if(tile!=null && bounds(tile).width()<=112*dp && bounds(tile).height()<=112*dp &&
                                AttachmentControls.find(tile,"方式")!=null)match=true;
                    }
                    if(match && visiblePiece(n,frame,dp))return n;
                }
            }
            return null;
        }
        private static boolean tileSize(AccessibilityNodeInfo n,float dp){
            Rect r=bounds(n);
            return r.isEmpty() || r.width()<=145*dp && r.height()<=115*dp;
        }
        private AccessibilityNodeInfo shortcutTile(AccessibilityNodeInfo n,float dp){
            if(n==null || !n.isVisibleToUser() || !tileSize(n,dp))return null;
            for(CharSequence raw:new CharSequence[]{n.getText(),n.getContentDescription()}){
                if(raw==null || raw.length()>80 || !raw.toString().contains("快传"))continue;
                String label=value(raw);
                for(String field:label.split("[，,、|｜]")){
                    if(field.contains("快传")){label=field;break;}
                }
                label=label.replaceAll("[\\s\\p{Z}“”「」]+","").replaceFirst("[,，、|｜]按钮$","");
                AccessibilityNodeInfo tile=n;
                if(!label.equals("用AI文件快传打开") && !label.equals("使用AI文件快传打开")){
                    boolean prefix=label.equals("用AI文件快传") || label.equals("使用AI文件快传") || label.equals("AI文件快传");
                    if(!prefix && !label.endsWith("快传打开") && !label.equals("快传"))continue;
                    for(tile=n.getParent();tile!=null;tile=tile.getParent()){
                        Rect r=bounds(tile);
                        if(r.width()<=0 || r.width()>110*dp || r.height()<=0 || r.height()>110*dp){tile=null;break;}
                        if(prefix && AttachmentControls.find(tile,"打开")!=null)break;
                        StringBuilder caption=new StringBuilder();
                        readCaption(tile,caption,new int[]{18});
                        String exact=caption.toString();
                        if(exact.equals("用AI文件快传打开") || exact.equals("使用AI文件快传打开"))break;
                    }
                    if(tile==null)continue;
                }
                return tile;
            }
            return null;
        }
        private static void readCaption(AccessibilityNodeInfo node,StringBuilder caption,int[] remaining){
            if(node==null || --remaining[0]<0 || caption.length()>24 || !node.isVisibleToUser())return;
            String text=value(node.getText());
            if(text.isEmpty())text=value(node.getContentDescription());
            if(!text.isEmpty()){
                caption.append(text.replaceAll("[\\s\\p{Z}“”「」]+","").replaceFirst("[,，]按钮$",""));
                return;
            }
            for(int i=0;i<node.getChildCount() && remaining[0]>0;i++)readCaption(node.getChild(i),caption,remaining);
        }
        boolean cloudNotice(){
            for(AccessibilityNodeInfo n:nodes){
                for(CharSequence raw:new CharSequence[]{n.getText(),n.getContentDescription()}){
                    String v=value(raw);
                    if(v.length()<90 && (v.contains("文件未下载到本地") || v.contains("预览不占手机空间")))return true;
                }
            }
            return false;
        }
        boolean baiduTools(){
            int groups=0;
            if(has("保存到网盘","使用百度网盘在线查看"))groups++;
            if(has("PDF转Word","PDF转Excel"))groups++;
            if(has("导出长图","PDF提取"))groups++;
            return groups>=2;
        }
    }
    private static boolean actionSheetWithEditor(Page page){
        // Some accessibility trees retain the chat composer underneath the share sheet.
        return wechatPhotoSheet(page) || page.has("分享至","分享到","更多打开方式","选择手机中的应用") ||
                page.has("在电脑上打开") && page.has("转发给朋友");
    }
    static boolean resolverSheet(AccessibilityNodeInfo root){
        if(root==null)return false;
        boolean once=AttachmentControls.indexed(root,ONCE)!=null || AttachmentControls.find(root,ONCE)!=null;
        if(!once)return false;
        String[] headings={"总是","始终","Always","使用以下方式打开","Open with"};
        return AttachmentControls.indexed(root,headings)!=null || AttachmentControls.find(root,headings)!=null;
    }
    static boolean actionSheet(AccessibilityNodeInfo root){
        Page page=new Page(java.util.Collections.singletonList(root));
        return page.has("分享至","分享到","转发给朋友","在电脑上打开","选择手机中的应用","AI 文件快传","仅此一次","确认","确定") ||
                page.find(AttachmentControls.OPEN_WITH)!=null;
    }
    private static final String[] MORE_APPS={"更多应用","显示更多应用","更多应用程序","Show more apps","More apps"};
    private static boolean moreAppsSheet(Page page){
        return page.has(MORE_APPS) && page.has("使用以下方式打开","打开方式","选择应用","选择要使用的应用","分享到","分享至","Open with","Share with");
    }
    static boolean moreAppsSheet(AccessibilityNodeInfo root){
        return root!=null && moreAppsSheet(new Page(java.util.Collections.singletonList(root)));
    }
    private static boolean qqOpenLabel(CharSequence value){
        if(value==null || value.length()>50)return false;
        String label=value.toString().replaceAll("[\\s\\p{Z}]+","").replaceFirst("[，,]按钮$","");
        return AttachmentControls.equalsLabel(label,"其他应用打开","其它应用打开","用其他应用打开","其他方式打开","其他应用","更多打开方式","用其他方式打开");
    }
    private static String value(CharSequence s){return s==null?"":s.toString().trim();}
    private static Rect bounds(AccessibilityNodeInfo n){Rect r=new Rect();n.getBoundsInScreen(r);return r;}
    private static boolean onScreen(AccessibilityNodeInfo n,Rect frame,float dp){
        if(n==null || frame==null || frame.isEmpty())return false;
        Rect r=bounds(n);
        if(r.isEmpty())return true; // Virtual labels can expose an action without useful text bounds.
        return frame.contains(r.centerX(),r.centerY()) && r.centerX()>=frame.left+8*dp && r.centerX()<=frame.right-8*dp;
    }
    private static boolean visiblePiece(AccessibilityNodeInfo n,Rect frame,float dp){
        if(n==null || frame==null || frame.isEmpty())return false;
        Rect r=bounds(n);
        return r.isEmpty() || Math.min(r.right,frame.right)-Math.max(r.left,frame.left)>=8*dp &&
                Math.min(r.bottom,frame.bottom)-Math.max(r.top,frame.top)>=6*dp;
    }
    static AccessibilityNodeInfo shortcutIcon(AccessibilityNodeInfo label,float dp){
        Rect text=bounds(label);
        if(text.isEmpty())return label;
        for(AccessibilityNodeInfo tile=label;tile!=null;tile=tile.getParent()){
            Rect r=bounds(tile);
            if(r.isEmpty() || r.width()>110*dp || r.height()>110*dp)break;
            for(int i=0;i<tile.getChildCount();i++){
                AccessibilityNodeInfo child=tile.getChild(i);
                if(child==null || !child.isVisibleToUser())continue;
                Rect icon=bounds(child);
                if(icon.width()>=20*dp && icon.width()<=65*dp && icon.height()>=20*dp && icon.height()<=65*dp &&
                        Math.abs(icon.width()-icon.height())<=10*dp && Math.abs(icon.centerX()-text.centerX())<=13*dp &&
                        icon.centerY()<text.centerY() && r.contains(icon))return child;
            }
            if(tile!=label && r.height()>=46*dp && r.contains(text) && r.top<=text.top-16*dp)return tile;
        }
        return label;
    }
    private boolean activateShortcut(AccessibilityNodeInfo node,AccessibilityNodeInfo neighbor,Rect frame,float dp,long time,Press press){
        if("direct-relay".equals(action) && attempts==1 && time-lastAttempt>=1200 && neighbor!=null){
            AccessibilityNodeInfo icon=shortcutIcon(node,dp);
            Rect r=bounds(node), peer=bounds(neighbor);
            // Some WeChat builds expose only the wrapped caption. The button is above it in the same tile.
            if(icon==node && !r.isEmpty() && r.height()<=38*dp && !peer.isEmpty() &&
                    Math.abs(r.bottom-peer.bottom)<=26*dp && Math.abs(r.centerX()-peer.centerX())>=30*dp){
                int y=r.top-Math.round(30*dp);
                if(frame.contains(r.centerX(),y)){
                    attempts++;lastAttempt=time;
                    return press.point(r.centerX(),y);
                }
            }
        }
        return activate(node,press,"direct-relay",time);
    }
    private static boolean checkedChild(AccessibilityNodeInfo n,int depth){
        if(n==null || !n.isVisibleToUser())return false;
        if(n.isChecked() || n.isSelected() || AttachmentControls.equalsLabel(n.getContentDescription(),"已选中","已勾选","Selected","Checked"))return true;
        if(depth>0)for(int i=0;i<Math.min(n.getChildCount(),10);i++)if(checkedChild(n.getChild(i),depth-1))return true;
        return false;
    }
    private static boolean selected(AccessibilityNodeInfo label,float dp) {
        Rect row=bounds(label);
        for(int i=0;label!=null && i<4;i++,label=label.getParent()){
            Rect area=bounds(label);
            if(i>0 && (area.isEmpty() || area.height()>90*dp || !area.contains(row.centerX(),row.centerY())))break;
            if(checkedChild(label,2))return true;
        }
        return false;
    }
    void resolverEvent(int window,String owner,AccessibilityNodeInfo source,CharSequence label,long time){
        if(stage!=Stage.SYSTEM || resolverWindow<0 || resolverWindow!=window || !resolverOwner.equals(owner) || !selectedRow)return;
        if(AttachmentControls.named(source,ONCE) || AttachmentControls.actionLabel(label,ONCE)){
            if(rowAcknowledged)onceVerified=true;
            return;
        }
        Rect pos=source==null?new Rect():bounds(source);
        boolean ours=AttachmentControls.named(source,RELAY) || AttachmentControls.actionLabel(label,RELAY);
        if(!ours && source!=null && !pos.isEmpty() && pos.contains(relayBounds.centerX(),relayBounds.centerY()) &&
                pos.height()<=Math.max(relayBounds.height()*3,1) && source.getChildCount()<12)
            ours=AttachmentControls.find(source,RELAY)!=null;
        if(ours && (pos.isEmpty() || Math.abs(pos.centerY()-relayBounds.centerY())<=Math.max(8,relayBounds.height()))){
            rowAcknowledged=true;rowEventAt=time;
        }else if(!pos.isEmpty()){
            rowAcknowledged=false;onceVerified=false;
        }
    }
    private static boolean otherRowSelected(Page page,Rect target,Rect footer){
        for(AccessibilityNodeInfo n:page.nodes){
            if(!n.isSelected() && !n.isChecked())continue;
            Rect r=bounds(n);
            if(!r.isEmpty() && r.bottom<=footer.top && r.height()<=Math.max(4*target.height(),1) &&
                    Math.abs(r.centerY()-target.centerY())>Math.max(target.height(),r.height())*.65f)return true;
        }
        return false;
    }
    // Some Honor resolvers draw a single tick in a separate trailing ImageView.
    // A default mark alongside a different app must veto an inferred row selection.
    private static int trailingMark(Page page,Rect frame,Rect row,Rect footer,float dp){
        int result=0;
        for(AccessibilityNodeInfo n:page.nodes){
            Rect r=bounds(n);
            if(r.isEmpty() || r.bottom>=footer.top || r.centerX()<frame.left+frame.width()*.84f ||
                    r.centerY()<frame.top+48*dp || r.width()<7*dp || r.width()>38*dp ||
                    r.height()<5*dp || r.height()>38*dp)continue;
            String id=value(n.getViewIdResourceName()).toLowerCase(Locale.ROOT);
            boolean known=n.isChecked() || n.isSelected() || AttachmentControls.named(n,"已勾选","已选中","✓","✔","Selected");
            boolean glyph=value(n.getClassName()).endsWith("ImageView") && (id.isEmpty() || id.matches(".*(?:check|chosen|select|tick).*"))
                    && value(n.getText()).isEmpty() && value(n.getContentDescription()).isEmpty();
            if(!known && !glyph)continue;
            if(result!=0)return -1;
            result=Math.abs(r.centerY()-row.centerY())<=Math.max(10*dp,row.height()*.60f)?1:-1;
        }
        return result;
    }
    private void revealApps(Page page,AccessibilityNodeInfo once,float dp,Press press,long time){
        if(once==null || listFinished || listMoves>0 && time-lastListMove<185)return;
        AccessibilityNodeInfo expand=page.find("展开","更多应用","显示更多应用","Show more apps","Expand");
        if(expand!=null && listMoves==0 && activate(expand,press,"expand-apps",time)){
            lastListMove=time;listMoves++;return;
        }
        Rect footer=bounds(once);
        AccessibilityNodeInfo anchor=null;
        StringBuilder labels=new StringBuilder();
        for(AccessibilityNodeInfo n:page.nodes){
            String label=value(n.getText());
            if(label.isEmpty())label=value(n.getContentDescription());
            Rect r=bounds(n);
            if(label.isEmpty() || r.isEmpty() || r.bottom>footer.top || r.height()>80*dp)continue;
            labels.append(label).append('|');
            if(n.isScrollable() || anchor==null || r.bottom>bounds(anchor).bottom)anchor=n;
        }
        String signature=labels.toString();
        if(anchor==null)return;
        if(!triedJump){
            triedJump=true;
            if(press.jumpToKnownRow(anchor,false)){jumpedAt=time;return;}
        }
        if(jumpedAt>=0){
            if(time-jumpedAt<650)return;
            jumpedAt=-1;
            if(press.jumpToKnownRow(anchor,true)){lastListMove=time;return;}
        }
        if(listMoves>0 && signature.equals(previousRows) && time-lastListMove<1050)return;
        if(listMoves>=24 || listMoves>0 && signature.equals(previousRows)){
            listFinished=true;return;
        }
        previousRows=signature;lastListMove=time;listMoves++;
        if(!press.scrollApps(anchor,once))listFinished=true;
    }
    private static boolean allowedDialog(String line,boolean ownRow,String source) {
        String body=line.replaceAll("[\\s，,。.!！?？「」“”《》：:（）()]+","");
        if(body.contains("即将离开"+source) && body.matches(".*(?:打开|前往|使用)(?:应用)?AI文件快传(?:应用|打开文件|查看文件)?$"))return true;
        return ownRow && (body.equals("即将离开"+source+"打开其他应用") || body.equals("即将离开"+source+"打开外部应用") || body.equals("即将离开"+source+"前往其他应用"));
    }
    private void restartSelection() {
        recovered=true;
        resolverChoice=onceVerified=rowAcknowledged=false;selectedRow=false;
        triedMoreNode=triedCorner=toolbarHidden=false;toolbarTaps=0;deviceVisibleSince=-1;
        observe(Stage.PREVIEW);
    }
    private boolean handleDialog(Page page, Press press, long time,String source) {
        for(AccessibilityNodeInfo n:page.nodes) {
            String text=value(n.getText()), desc=value(n.getContentDescription());
            if(!text.replace(" ","").contains("即将离开"+source) && !desc.replace(" ","").contains("即将离开"+source))continue;
            String message=text+" "+desc;
            if(photo && "微信".equals(source) && (message.contains("打开“") || message.contains("打开「") ||
                    message.contains("打开\"")) && !message.replace(" ","").contains("AI文件快传")){
                observe(Stage.WRONG);
                activate(page.find("取消"),press,"wrong-photo-app-cancel",time);
                stopReason="微信提示将打开其他应用，已停止本项";return true;
            }
            if(selectedRow && !recovered && (message.contains("百度网盘") || message.contains("QQ浏览器")) &&
                    activate(page.find("取消"),press,"wrong-target-cancel",time)){
                restartSelection();return true;
            }
            AccessibilityNodeInfo button=page.find("允许","确认","确定","继续打开","打开");
            boolean verified=selectedRow && (!resolverChoice || onceVerified);
            boolean split=verified && page.has("取消") && page.has("即将离开"+source,"即将离开 "+source) &&
                    page.has("打开其他应用","前往其他应用","打开外部应用");
            if(split || allowedDialog(text,verified,source) || allowedDialog(desc,verified,source)) {
                observe(Stage.RECEIVING);
                if(activate(button,press,"QQ".equals(source)?"qq-confirm":"wechat-confirm",time))selectedRow=true;
            } else observe(Stage.CONFIRM);
            return true;
        }
        return false;
    }

    private static String expectedHeader(Page page,Rect frame,int top,float dp){
        if(frame==null || frame.isEmpty())return "";
        for(AccessibilityNodeInfo n:page.nodes){
            Rect r=bounds(n);
            if(r.isEmpty() || !frame.contains(r.centerX(),r.centerY()) ||
                    r.bottom>Math.max(frame.top,top)+64*dp)continue;
            for(CharSequence v:new CharSequence[]{n.getText(),n.getContentDescription()})
                if(windowKind("",v)==Kind.DOCUMENT)return value(v);
        }
        return "";
    }
    private boolean alternateWechatRoute;
    private String originalTitle="";
    void expectTitle(String title){if(!title.isEmpty())originalTitle=title;}
    private static boolean pageBadge(AccessibilityNodeInfo node,Rect frame,float dp){
        Rect r=bounds(node);
        if(r.isEmpty() || !frame.contains(r.centerX(),r.centerY()) ||
                r.centerX()>frame.left+frame.width()*.38f || r.centerY()>frame.top+frame.height()*.45f ||
                r.width()>120*dp || r.height()>56*dp)return false;
        for(CharSequence text:new CharSequence[]{node.getText(),node.getContentDescription()}){
            if(text==null)continue;
            String[] pages=text.toString().trim().split("\\s*/\\s*",-1);
            if(pages.length==2 && pages[0].matches("[1-9][0-9]{0,4}") && pages[1].matches("[1-9][0-9]{0,4}") &&
                    Integer.parseInt(pages[0])<=Integer.parseInt(pages[1]))return true;
        }
        return false;
    }
    private boolean clearPoint(Page page,int x,int y,float dp){
        for(AccessibilityNodeInfo n:page.nodes){
            Rect r=bounds(n);
            if(r.contains(x,y) && r.height()<72*dp && (n.isClickable() || n.isEditable()))return false;
        }
        return true;
    }
    private void revealToolbar(Page page,Rect frame,float dp,long time,Press press){
        toolbarHidden=true;
        if(toolbarTaps>=2 || toolbarTaps>0 && time-toolbarAt<1500)return;
        // The left margin of the document stays clear of the relay controls on the right.
        int x=frame.left+Math.round(frame.width()*.14f),y=frame.top+Math.round(frame.height()*.46f);
        if(!clearPoint(page,x,y,dp)){
            y=frame.top+Math.round(frame.height()*.57f);
            if(!clearPoint(page,x,y,dp))return;
        }
        toolbarTaps++;toolbarAt=time;press.point(x,y);
    }
    private boolean revealOpaquePhotoMenu(Page page,Rect frame,float dp,long time,Press press){
        boolean saved=page.photoFooter();
        AccessibilityNodeInfo cancel=page.indexedIfMissing("取消");
        AccessibilityNodeInfo heading=page.indexedIfMissing("转发给");
        AccessibilityNodeInfo tool=saved?null:page.indexedIfMissing("保存图片");
        WechatPhotoActions.OverflowPoint point=WechatPhotoActions.opaqueOverflow(frame,dp,page.savedFooter,cancel,heading,tool);
        if(point==null && saved && cancel==null && heading==null)
            point=WechatPhotoActions.fromSavedFooter(frame,dp,page.savedFooter);
        if(point!=null){
            measuredAt=time;lastMeasuredMore=point;
            anchorFrame.set(frame.left,frame.top,frame.right,frame.bottom);
        }else{
            // WeChat may withdraw all children between laying out the strip and completing
            // its scroll. Keep only the measured end of this same live sheet.
            if(!page.nodes.isEmpty() || !frontVerified || lastMeasuredMore==null ||
                    frontWindow!=lastMeasuredMore.window || time-measuredAt>1450 || frame==null ||
                    frame.left!=anchorFrame.left || frame.top!=anchorFrame.top ||
                    frame.right!=anchorFrame.right || frame.bottom!=anchorFrame.bottom)return false;
            point=lastMeasuredMore;
        }
        if(opaqueRowSeen<0 || point.window!=opaqueRowWindow ||
                Math.abs(point.y-opaqueRowY)>8*dp || Math.abs(point.x-opaqueRowX)>8*dp){
            resetPhotoRow();opaqueRowSeen=time;opaqueRowWindow=point.window;
            opaqueRowY=point.y;opaqueRowX=point.x;
        }
        // Let the sheet settle, then scroll only the image action strip to its end.
        // On each subsequent pass named controls and the actual chooser have priority.
        if(opaqueRowSwiped<0){
            if(time-opaqueRowSeen>=270 && press.revealPhotoRow(point.y))opaqueRowSwiped=time;
            return true;
        }
        if(time-opaqueRowSwiped<480 || (page.nodes.isEmpty() && opaqueMoreTaps>0) || opaqueMoreTaps>=2 || opaqueMoreTaps>0 && time-lastAttempt<1250)return true;
        if(!WechatPhotoActions.conflictingCell(page.nodes,point,dp) && press.point(point.x,point.y)){
            opaqueMoreTaps++;
            action="photo-overflow";attempts=opaqueMoreTaps;lastAttempt=time;
            externalAppsRequested=true;requestedAppsAt=time;
        }
        return true;
    }

    void advance(List<AccessibilityNodeInfo> roots, boolean resolver, boolean wechat, boolean qq, boolean previewClass,
                 Rect appFrame, boolean keyboard, float dp, int statusTop, long time, Press press) {
        if(firstObservation<0)firstObservation=time;
        Page page=new Page(roots,wechat && photo,wechat && photo && frontVerified && !resolver);
        currentControls=page.measuredControls==null?"":page.measuredControls.summary();
        gridVisible=false;blocked="";
        visibleNodes=page.nodes.size();
        frameWidth=appFrame==null?0:Math.round(appFrame.width()/dp);
        frameHeight=appFrame==null?0:Math.round(appFrame.height()/dp);
        if(qq && !photo && page.cloudNotice())cloudPreview=true;
        if(externalAppsRequested && !roots.isEmpty() && appFrame!=null && !appFrame.isEmpty()){
            ShareGrid.Tiles tiles=new ShareGrid.Tiles(roots.get(0),appFrame,dp);
            boolean pagedGrid=grid.matches(tiles);
            if(resolver && tiles.relay==null && !page.has(ONCE) && (pagedGrid || moreAppsSheet(page))){
                AccessibilityNodeInfo moreApps=page.find(MORE_APPS);
                AccessibilityNodeInfo named=page.indexedIfMissing(RELAY);
                if(visiblePiece(moreApps,appFrame,dp) && !onScreen(named,appFrame,dp)){
                    observe(Stage.APPS);
                    if(!action.equals("expand-grid") || attempts<2 || time-lastAttempt<1200){
                        activate(moreApps,press,"expand-grid",time);return;
                    }
                }
            }
            if(pagedGrid){
                observe(Stage.APPS);gridVisible=true;
                grid.visit(tiles,time,press);
                if(tiles.relay!=null && activate(tiles.relay,press,"grid-relay",time))selectedRow=true;
                return;
            }
        }
        if(wechat && photo && (heldPhoto || attempts>0 || knownGallery) && page.has("移除") &&
                !page.has("移除成员","移出群聊","确认移除") && !chatPage(page)){
            if(!dismissedContact){
                dismissedContact=true;dismissedContactAt=time;press.back();
            }
            return;
        }
        if(dismissedContact && time-dismissedContactAt<300)return;
        if((wechat || qq) && chatPage(page) && !actionSheetWithEditor(page) &&
                !(wechat && photo && page.has("取消","转发给") && page.directRelay(appFrame,dp)!=null)){leftDocument=true;return;}
        if((wechat || qq) && handleDialog(page,press,time,qq ? "QQ" : "微信"))return;
        if(photo && wechat && !resolver && frontVerified && !keyboard && !page.editor && !page.has("移除")){
            String hidden=hiddenTarget.advance(page.measuredControls,appFrame,frontWindow,dp,time,press);
            if(!hidden.isEmpty()){
                String key=hidden.startsWith("measuring-")?hidden.substring(10):hidden;
                Stage next=key.equals("wechat-confirm")?Stage.RECEIVING:key.equals("relay")?Stage.APPS:Stage.MENU;
                observe(next);
                if(!hidden.startsWith("measuring-")){
                    action="measured-"+key;attempts=1;lastAttempt=time;
                    if(key.equals("direct-relay") || key.equals("relay") || key.equals("wechat-confirm"))selectedRow=true;
                    if(next==Stage.MENU){externalAppsRequested=true;requestedAppsAt=time;photoMenuWindow=frontWindow;}
                }
                return;
            }
        }
        if((resolver || wechat) && page.baiduTools() && !page.has(RELAY)){
            if(!recovered && press.back()){
                restartSelection();
            } else observe(Stage.WRONG);
            return;
        }
        AccessibilityNodeInfo once=page.indexedIfMissing(ONCE);
        resolver|=once!=null && page.has("总是","始终","Always","使用以下方式打开","Open with");
        AccessibilityNodeInfo relay=page.indexedIfMissing(RELAY);
        if(resolver && relay!=null && once!=null && appFrame!=null && !appFrame.isEmpty()){
            Rect hit=bounds(relay),footer=bounds(once);
            if(!hit.isEmpty() && (!appFrame.contains(hit.centerX(),hit.centerY()) || !footer.isEmpty() && hit.centerY()>=footer.top))relay=null;
        }
        AccessibilityNodeInfo device=resolver && once!=null?null:page.indexedIfMissing(DEVICE);
        if(device==null)deviceVisibleSince=-1;
        else if(deviceVisibleSince<0)deviceVisibleSince=time;
        AccessibilityNodeInfo open=resolver && once!=null?null:page.indexedIfMissing(AttachmentControls.OPEN_WITH);
        boolean qqShare=qq && page.has("分享至","分享到") && page.has("QQ好友","QQ空间","空间相册","我的电脑","微信好友","朋友圈","小红书","群相册","存储到微云","用腾讯文档协作");
        if(qq && open==null)open=page.find("分享文件","用其他应用分享","分享至其他应用");
        if(qqShare && open==null){
            for(AccessibilityNodeInfo n:page.nodes){
                if(qqOpenLabel(n.getText()) || qqOpenLabel(n.getContentDescription())){open=n;break;}
            }
        }
        AccessibilityNodeInfo neighbor=page.find("在电脑上打开");
        boolean savedLayout=wechat && photo && !resolver && device==null && !chatPage(page) && page.photoFooter() &&
                WechatPhotoActions.fromSavedFooter(appFrame,dp,page.savedFooter)!=null;
        boolean nativePhoto=wechat && (wechatPhotoSheet(page) || savedLayout || photo && stage!=Stage.SYSTEM &&
                !resolver && device==null && !chatPage(page) && !page.has(RELAY) && page.explicitPhotoTarget(appFrame,dp));
        if(nativePhoto)neighbor=page.wxActionAnchor(appFrame,dp);
        if(neighbor==null)neighbor=page.find("转发给朋友","收藏");
        if(qqShare){
            neighbor=null;
            for(AccessibilityNodeInfo n:page.nodes){
                if(!AttachmentControls.named(n,"我的电脑","微信好友","存储到微云","QQ好友","QQ空间","空间相册","腾讯频道","朋友圈","小红书","群相册"))continue;
                Rect r=bounds(n);
                if(appFrame!=null && !r.isEmpty() && !appFrame.contains(r.centerX(),r.centerY()))continue;
                neighbor=n;break;
            }
            if(open!=null && appFrame!=null){
                Rect r=bounds(open);
                if(!r.isEmpty() && !appFrame.contains(r.centerX(),r.centerY()))open=null;
            }
        }
        boolean photoAction=wechat && photo && (page.has("取消","转发给","保存图片") || page.photoFooter()) &&
                (open!=null || page.directRelay(appFrame,dp)!=null);
        boolean menu=qqShare || photoAction || wechat && (nativePhoto || page.has("发送给朋友","转发给") && page.has("保存图片","搜一搜","更多打开方式") || page.has("转发给朋友","在电脑上打开","定位到聊天位置","查看包含该文件的聊天"));
        if(photo && wechat && nativePhoto && !resolver && device==null && !roots.isEmpty() && roots.get(0)!=null){
            photoMenuWindow=roots.get(0).getWindowId();
            peakPhotoMenuNodes=Math.max(peakPhotoMenuNodes,visibleNodes);
        }
        if(menu || resolver || once!=null || device!=null){
            if(!photo && overflowAt>=0 && time-overflowAt<=2400 && (qqShare || resolver || once!=null)){
                qqToolbar.remember(candidateRight,candidateTop);overflowAt=-1;
            }
            lastSheetAt=time;previewAgainAt=-1;waitingForOriginal=false;
        }
        if(wechat && photo && !resolver && device!=null){
            observe(Stage.APPS);
            AccessibilityNodeInfo exact=page.relayAppRow(appFrame,dp);
            if(exact!=null){
                if(activate(exact,press,"relay",time))selectedRow=true;
            }else if(relay==null && time-deviceVisibleSince>=600)activate(device,press,"device",time);
            return;
        }
        if(wechat && !resolver && device==null && menu){
            windowChanged=false;
            observe(Stage.MENU);
            if(!useMoreMenu && !alternateWechatRoute){
                AccessibilityNodeInfo shortcut=page.directRelay(appFrame,dp);
                if(shortcut==null)shortcut=photo || nativePhoto?page.stripIcon(true,appFrame,dp):page.documentStripTarget(true,appFrame,dp);
                if(shortcut==null && photo && nativePhoto)shortcut=WechatPhotoActions.find(page.nodes,appFrame,dp,true);
                // Document captions can also be two lines under a separate, clickable icon.
                shortcut=page.iconAbove(shortcut,appFrame,dp);
                if(onScreen(shortcut,appFrame,dp)){
                    sawShortcut=true;
                    if(!action.equals("direct-relay") || attempts<2 || time-lastAttempt<1200){
                        if(action.equals("direct-relay") && attempts==1 && time-lastAttempt>=1200 &&
                                page.directIconBetweenNeighbors(shortcut,appFrame,dp,press)){
                            attempts++;lastAttempt=time;selectedRow=true;
                        }else if(activateShortcut(shortcut,neighbor,appFrame,dp,time,press))selectedRow=true;
                        if(photo && selectedRow && !externalAppsRequested){externalAppsRequested=true;requestedAppsAt=time;}
                        return;
                    }
                    useMoreMenu=true;selectedRow=false;
                }
            }
            if(open==null || !visiblePiece(open,appFrame,dp) || wechatPhotoSheet(page) && !Page.tileSize(open,dp)){
                open=page.wechatOpenWith(appFrame,dp);
            }
            if(open==null)open=photo || nativePhoto?page.stripIcon(false,appFrame,dp):page.documentStripTarget(false,appFrame,dp);
            if(open==null && photo && nativePhoto)open=WechatPhotoActions.find(page.nodes,appFrame,dp,false);
            open=page.iconAbove(open,appFrame,dp);
            if(open!=null)sawMore=true;
            if(open==null && nativePhoto && (!action.equals("native-photo-slot") || attempts<2 && time-lastAttempt>=850)){
                if(page.pressNamedPhotoSlot(appFrame,dp,false,press)){
                    if(!action.equals("native-photo-slot"))attempts=0;
                    attempts++;action="native-photo-slot";lastAttempt=time;sawMore=true;
                    externalAppsRequested=true;requestedAppsAt=time;return;
                }
            }
        }
        boolean nativeList=device!=null || (relay!=null && (open!=null || stage==Stage.MENU ||
            page.has("百度网盘","Gemini","元宝","QQ浏览器","打开方式","选择应用","分享至","分享到")));
        if(resolver || (nativeList && (!menu || device!=null || qqShare && relay!=null))){
            observe(resolver ? Stage.SYSTEM : Stage.APPS);
            if(resolver && relay!=null && once!=null){
                press.rememberRelay(relay);
                resolverChoice=true;
                Rect row=bounds(relay);
                if(resolverWindow!=relay.getWindowId() || Math.abs(row.centerY()-relayBounds.centerY())>12*dp){
                    rowAcknowledged=false;onceVerified=false;
                }
                resolverWindow=relay.getWindowId();resolverOwner=value(relay.getPackageName());relayBounds=row;
                int mark=appFrame==null?0:trailingMark(page,appFrame,row,bounds(once),dp);
                boolean acknowledged=rowAcknowledged && time-rowEventAt>=200 && time-rowEventAt<=2500 && mark>=0 &&
                        !otherRowSelected(page,row,bounds(once));
                if(selected(relay,dp) || (mark==1 && selectedRow && !otherRowSelected(page,row,bounds(once))) || acknowledged){
                    waitingForCheck=false;onceVerified=true;
                    if(activate(once,press,"once",time))selectedRow=true;
                    return;
                }
            }
            if(relay!=null){
                if(activate(relay,press,resolver?"system-relay":"relay",time))selectedRow=true;
                waitingForCheck=resolver && once!=null && attempts>=2;
            } else if(resolver){
                if(targetedScroll<0 && once!=null){
                    for(AccessibilityNodeInfo r:roots)if(r!=null){
                        for(AccessibilityNodeInfo target:r.findAccessibilityNodeInfosByText("快传")){
                            if(AttachmentControls.named(target,RELAY) && target.getWindowId()==once.getWindowId() &&
                                    press.revealRelay(target)){targetedScroll=time;return;}
                        }
                    }
                }
                if(targetedScroll<0 || time-targetedScroll>=450)revealApps(page,once,dp,press,time);
            } else if(!resolver && device!=null && time-deviceVisibleSince>=600){
                activate(device,press,"device",time);
            }
            return;
        }

        if(menu && open==null){
            // On small displays WeChat may expose only the visible prefix of the last tile.
            for(AccessibilityNodeInfo n:page.nodes){
                String label=(value(n.getText())+" "+value(n.getContentDescription())).replaceAll("\\s+","");
                if(label.matches("更多打开方(?:式)?[.…⋯]*")){open=n;break;}
            }
        }
        if(wechat && menu && !visiblePiece(open,appFrame,dp))open=null;
        boolean staleMore=action.equals("open-with") && attempts>=2 && time-lastAttempt>=1200 ||
                action.equals("photo-overflow") && opaqueMoreTaps>0;
        boolean measuredSheet=wechat && photo && stage==Stage.MENU && lastMeasuredMore!=null && page.nodes.isEmpty();
        if(photo && (nativePhoto || measuredSheet) && (open==null || staleMore) && !resolver && device==null && !keyboard &&
                !page.has("移除") && revealOpaquePhotoMenu(page,appFrame,dp,time,press))return;
        if(menu || open!=null){
            observe(Stage.MENU);
            if(open!=null && activate(open,press,"open-with",time) && (qqShare || wechat || photo)){
                requestedQqPhotoApps=qq && photo;
                externalAppsRequested=true;requestedAppsAt=time;
            }
            if(menu && (qqShare || wechat ? rowSwipes<4 && (rowSwipes==0 || time-rowSwipeAt>=480) : !revealed) && (open==null || (attempts>=2 && time-lastAttempt>=1200))){
                if(neighbor==null)neighbor=page.indexedIfMissing("发送给朋友","搜一搜","收藏","用Gemini打开","用百度网盘打开");
                if(neighbor!=null && press.reveal(neighbor)){
                    revealed=true;rowSwipes++;rowSwipeAt=time;attempts=0;
                }
            }
            return;
        }
        if(wechat && (page.has("聊天信息","设置当前聊天背景","查找聊天记录","清空聊天记录","聊天背景","选择背景图",
                "切换到键盘","切换到按住说话","切换到语音","表情，按钮","按住 说话","按住说话")
                || page.editor && !page.has("更多打开方式"))){
            leftDocument=true;return;
        }
        if(qq && !photo && !resolver && !page.editor && cloudPreview && !page.has("群文件","群聊文件") &&
                (previewClass || page.cloudNotice()) && stage==Stage.PREVIEW){
            AccessibilityNodeInfo download=page.find("下载原文件","下载文件","下载后打开");
            if(download!=null || page.has("正在下载","正在下载原文件","正在加载原文件")){
                waitingForOriginal=true;
                if(download!=null)activate(download,press,"download-original",time);
                return;
            }
            waitingForOriginal=false;
        }
        if((wechat || qq) && (page.editor || page.has("群文件","群聊文件","下载原文件","下载文件","按住 说话","按住说话","发送"))){
            leftDocument=true;return;
        }
        if(keyboard){blocked="键盘挡住了预览";return;}
        if(page.editor || page.has("发送","按住 说话","按住说话","切换到按住说话"))return;
        if(page.has("取消")){
            boolean dialog=page.has("确定","确认","允许","拒绝","稍后","正在下载");
            for(AccessibilityNodeInfo root:roots)if(root!=null){
                String cls=value(root.getClassName()).toLowerCase(Locale.ROOT);
                dialog|=cls.contains("dialog") || cls.contains("popup");
            }
            if(!qq || !explicitDocument || !previewClass || dialog){blocked="等待前台菜单关闭";return;}
        }
        // A blank frame can occur while dismissing a sheet or launching the receiver.
        // Never turn a previous list/confirmation into a blind tap on the preview.
        if(stage!=Stage.PREVIEW && !(stage==Stage.WRONG && recovered && previewClass)){
            boolean same=initialWindow>=0 && !roots.isEmpty() && roots.get(0).getWindowId()==initialWindow;
            String current=qq && !photo?expectedHeader(page,appFrame,statusTop,dp):"";
            if(!current.isEmpty() && !originalTitle.isEmpty() && !AttachmentControls.agrees(originalTitle,current)){
                leftDocument=true;return;
            }
            boolean wxFile=wechat && !photo && !originalTitle.isEmpty() && AttachmentControls.agrees(originalTitle,
                    expectedHeader(page,appFrame,statusTop,dp));
            boolean returned=wxFile || wechat && photo && appFrame!=null && (photoTools(page,appFrame,dp) ||
                    !appFrame.isEmpty() && toolbarPhotoButton(page,true,appFrame,dp,false)!=null) ||
                    qq && !photo && (page.cloudNotice() || !current.isEmpty());
            boolean freshGallery=wechat && photo && appFrame!=null && stage==Stage.MENU && time-lastSheetAt<3500 && !roots.isEmpty() &&
                    roots.get(0)!=null && (photoClass(value(roots.get(0).getClassName())) || photoTools(page,appFrame,dp));
            if(!(same || freshGallery) || !returned || recoveredSheet || resolver || stage==Stage.CONFIRM || stage==Stage.RECEIVING ||
                    !photo && selectedRow && !(wxFile && stage==Stage.MENU) || time-lastSheetAt<550)return;
            if(previewAgainAt<0){previewAgainAt=time;return;}
            if(time-previewAgainAt<1100)return;
            recoveredSheet=true;previewAgainAt=-1;selectedRow=false;
            if(freshGallery)initialWindow=roots.get(0).getWindowId();
            externalAppsRequested=false;triedMoreNode=triedCorner=false;toolbarTaps=opaqueCorners=0;
            observe(Stage.PREVIEW);
            // A disappearing photo shortcut has already had its turn. Try the other route.
            alternateWechatRoute=wechat;
        }
        observe(Stage.PREVIEW);
        if(photo){
            if((!wechat && !qq) || appFrame==null || appFrame.isEmpty())return;
            if(wechat && (page.has("转发给","发送给朋友","移除") || page.photoFooter()))return;
            int observedId=roots.isEmpty() || roots.get(0)==null ? (frontVerified?frontWindow:-1) : roots.get(0).getWindowId();
            if(wechat && observedId<0)return;
            windowChanged=initialWindow>=0 && observedId!=initialWindow;
            if(windowChanged){
                if(roots.isEmpty() || roots.get(0)==null || !photoClass(value(roots.get(0).getClassName())) &&
                        !photoTools(page,appFrame,dp))return;
                initialWindow=roots.get(0).getWindowId();windowChanged=false;action="";attempts=0;
            }
            AccessibilityNodeInfo button=toolbarPhotoButton(page,wechat,appFrame,dp,true);
            boolean menuUnresponsive=action.equals("photo-menu") && attempts>=2 && time-lastAttempt>=1400;
            if(button!=null && (!wechat || !action.equals("photo-hold") && !menuUnresponsive)){
                activate(button,press,"photo-menu",time);return;
            }
            if(wechat && action.equals("photo-menu")){
                if(time-lastAttempt<1400)return;
                attempts=0;action="";
            }
            if(attempts>=2 || attempts>0 && time-lastAttempt<1400)return;
            if(wechat){
                if(attempts==0 || attempts==1 && (action.equals("photo-hold") || action.equals("photo-toolbar-retry"))){
                    for(AccessibilityNodeInfo n:page.nodes){
                        Rect bar=bounds(n);
                        if(!AttachmentControls.named(n,"AI处理","AI 处理","查看原图","原图") ||
                                !appFrame.contains(bar.centerX(),bar.centerY()) || bar.height()>70*dp ||
                                bar.centerY()<appFrame.top+appFrame.height()*.8f)continue;
                        int x=appFrame.right-Math.round(28*dp);
                        if(x<=bar.right || !press.point(x,bar.centerY()))continue;
                        action="photo-toolbar-retry";attempts++;lastAttempt=time;return;
                    }
                }
                // 1.2.26's second toolbar attempt. Only the original confirmed gallery
                // may use it, never a newly opened menu, chat, or a different window.
                if(action.equals("photo-hold") && attempts==1 && knownGallery && frontVerified &&
                        frontWindow==initialWindow && !page.hasVisibleLabel && readerFrame(appFrame,dp) &&
                        !page.editor && !page.has("取消","转发给","移除")){
                    action="photo-toolbar-retry";attempts++;lastAttempt=time;
                    press.point(appFrame.right-Math.round(28*dp),appFrame.bottom-Math.round(29*dp));return;
                }
                // A single tap on a WeChat photo with hidden tools can dismiss the entire gallery.
                // Long-press the picture itself to ask WeChat for the native image actions.
                if(action.equals("photo-toolbar-retry") || heldPhoto || page.has("转发给","发送给朋友","移除","取消") || page.photoFooter())return;
                Rect image=appFrame;
                for(AccessibilityNodeInfo n:page.nodes){
                    Rect r=bounds(n);
                    String cls=value(n.getClassName()).toLowerCase(Locale.ROOT);
                    if((cls.contains("image") || cls.contains("photo")) && appFrame.contains(r) &&
                            r.width()>=appFrame.width()*.55f && r.height()>=appFrame.height()*.15f){
                        image=r;break;
                    }
                }
                action="photo-hold";attempts++;lastAttempt=time;
                heldPhoto=true;press.hold(image.centerX(),image.centerY());return;
            }
            int y=appFrame.bottom-Math.round(56*dp);
            action="photo-menu";attempts++;lastAttempt=time;
            press.point(appFrame.right-Math.round(30*dp),y);
            return;
        }
        // The ordinary file path starts here, including when the reader is an opaque surface.
        AccessibilityNodeInfo more=page.find(AttachmentControls.MORE);
        for(AccessibilityNodeInfo n:page.nodes){
            String id=n.getViewIdResourceName();
            if(id!=null && (id.endsWith("/action_option_icon") || id.endsWith("/action_option_btn") || id.endsWith("/overflow"))){more=n;break;}
        }
        if(qq && !photo && appFrame!=null && !appFrame.isEmpty() && more!=null){
            Rect r=bounds(more);
            if(!r.isEmpty() && (r.centerX()<appFrame.centerX() || r.centerY()>Math.max(appFrame.top,statusTop)+70*dp))more=null;
        }
        toolbarHidden=false;
        if(more!=null && !triedMoreNode && activate(more,press,"more",time)){
            triedMoreNode=true;
            if(qq && appFrame!=null && !bounds(more).isEmpty()){
                Rect b=bounds(more);recordOverflow(b.centerX(),b.centerY(),appFrame,statusTop,dp,time);
            }
            return;
        }
        boolean headerWindow=appFrame!=null && appFrame.height()>=34*dp && appFrame.height()<=106*dp &&
                Math.abs(appFrame.top-statusTop)<=32*dp;
        if(qq && explicitDocument && !triedCorner && appFrame!=null && appFrame.width()>=160*dp &&
                (appFrame.height()>=200*dp || headerWindow) && statusTop>=0 && !keyboard &&
                (attempts==0 || time-lastAttempt>=1000)){
            int top=Math.max(appFrame.top,statusTop);
            int y=top+Math.round(qqToolbar.belowStatus*dp);
            AccessibilityNodeInfo back=page.find("返回","Back");
            if(back!=null){
                Rect r=bounds(back);
                if(r.centerX()<appFrame.left+appFrame.width()*.2f && r.centerY()>=top && r.centerY()<top+58*dp)y=r.centerY();
            }
            triedCorner=true;attempts++;lastAttempt=time;
            int x=appFrame.right-Math.round(qqToolbar.fromRight*dp);
            if(!appFrame.contains(x,y)){blocked="预览工具栏尚未就绪";return;}
            if(press.point(x,y))recordOverflow(x,y,appFrame,statusTop,dp,time);
            else blocked="系统未接收菜单点击";
            return;
        }
        if(roots.isEmpty() || (!wechat && !qq) || appFrame==null || appFrame.width()<230*dp || appFrame.height()<290*dp){
            blocked=roots.isEmpty()?"等待预览窗口的控件":"预览窗口尺寸不足";return;
        }
        if(attempts>0 && time-lastAttempt<1200)return;
        int y=-1;
        boolean full=qq && page.has("全屏","退出全屏");
        boolean convert=qq && page.has("转为图片","转成图片");
        boolean favorite=qq && page.has("我的收藏");
        boolean pageNumber=false,badge=false,pdfSurface=false;
        boolean toolbarControl=full || convert || favorite || page.has("返回","关闭","Back","文件预览");
        boolean viewer=previewClass || !page.hasVisibleLabel || page.has("1/2","1 / 2");
        boolean onlyChrome=true;

        for(AccessibilityNodeInfo n:page.nodes){
            String cls=value(n.getClassName()).toLowerCase(Locale.ROOT);
            if(cls.contains("pdf") || cls.contains("fileviewer") || cls.contains("filereader")){
                viewer=true;
                if(bounds(n).height()>=appFrame.height()*.55f)pdfSurface=true;
            }
            if(pageBadge(n,appFrame,dp))badge=true;
            String label=value(n.getText());if(label.isEmpty())label=value(n.getContentDescription());
            if(qq && label.matches("[1-9][0-9]{0,4}\\s*/\\s*[1-9][0-9]{0,4}"))pageNumber=true;
            if(!label.isEmpty() && !AttachmentControls.equalsLabel(label,"返回","关闭","微信","QQ","我的收藏","文件预览","预览","文档预览","网页","WebView","Back"))onlyChrome=false;
            if(label.matches("(?i).{1,230}\\.(pdf|docx?|xlsx?|pptx?)([.…⋯]*)") && (cls.contains("webview") || cls.contains("document")))viewer=true;
            Rect r=bounds(n);
            if(r.left<appFrame.left || r.centerX()>appFrame.right-30*dp || r.height()<=5*dp || r.height()>60*dp ||
                    !appFrame.contains(r) || r.centerY()>Math.max(appFrame.top,statusTop)+58*dp)continue;
            String title=value(n.getText());if(title.isEmpty())title=value(n.getContentDescription());
            title=title.toLowerCase(Locale.ROOT);
            if(title.matches(".+\\.(pdf|docx?|xlsx?|pptx?|txt|png|jpe?g|webp)") ||
                    (title.length()>=8 && (title.endsWith("…") || title.endsWith("...") || title.endsWith("⋯")) && r.width()>=appFrame.width()*.43)){
                y=r.centerY();break;
            }
        }
        // The ordinary WeChat preview on Honor can be an unnamed, entirely opaque canvas.
        // The caller has checked the active application window after the user's file command.
        boolean opaque=!page.hasVisibleLabel && !roots.isEmpty() && triedCorner && time-firstObservation>=1500;
        if(qq && y<0 && previewClass && !roots.isEmpty() && roots.get(0)!=null){
            AccessibilityNodeInfo root=roots.get(0);
            for(AccessibilityNodeInfo n:root.findAccessibilityNodeInfosByText(".ppt")){
                Rect r=bounds(n);
                if(!r.isEmpty() && appFrame.contains(r.centerX(),r.centerY()) &&
                        !AttachmentControls.sourceName(n,Math.max(appFrame.top,statusTop)+Math.round(64*dp),new int[]{1}).isEmpty()){
                    y=r.centerY();break;
                }
            }
            if(!badge && y<0)for(AccessibilityNodeInfo n:root.findAccessibilityNodeInfosByText("/"))
                if(n.isVisibleToUser() && pageBadge(n,appFrame,dp)){badge=true;break;}
        }
        if(y<0 && more==null && !toolbarControl && (badge || pdfSurface || opaque)){
            // In a fully drawn canvas neither page nor toolbar exposes text. Try the
            // menu corner after each reveal, before another body tap can hide it again.
            if((opaque || qq && badge && previewClass) && opaqueCorners<toolbarTaps && time-toolbarAt>=550){
                opaqueCorners=toolbarTaps;
                press.point(appFrame.right-Math.round((qq?20:24)*dp),Math.max(appFrame.top,statusTop)+Math.round(25*dp));
                return;
            }
            revealToolbar(page,appFrame,dp,time,press);return;
        }
        boolean qqDocument=qq && ((full && convert) || (pageNumber && (favorite || full || convert || toolbarControl)));
        boolean knownPreview=y>=0 || previewClass || qqDocument;
        if(y<0 && qq && knownPreview && toolbarControl){
            AccessibilityNodeInfo back=page.find("返回","关闭","Back");
            if(back!=null){
                Rect bar=bounds(back);
                if(!bar.isEmpty() && bar.centerY()<=Math.max(appFrame.top,statusTop)+60*dp)y=bar.centerY();
            }
        }
        if(triedCorner && (!knownPreview || attempts>=2)){
            if(!finalMenuRetry && knownPreview && time-lastAttempt>=2200){
                finalMenuRetry=true;lastAttempt=time;
                if(more!=null)press.node(more,"more",true);
                else if(y>=appFrame.top)press.point(appFrame.right-Math.round((qq?20:24)*dp),y);
            }
            return;
        }
        if(y<0 && statusTop>=0 && !keyboard && (viewer || qqDocument || onlyChrome || (toolbarTaps>0 && toolbarControl)))
            y=Math.max(appFrame.top,statusTop)+Math.round(25*dp);
        if(y>=appFrame.top && y<appFrame.bottom){
            triedCorner=true;attempts++;lastAttempt=time;
            press.point(appFrame.right-Math.round((qq?20:24)*dp),y);
        }
    }
}
