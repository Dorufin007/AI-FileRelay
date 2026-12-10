package io.filerelay.ai;

import android.graphics.Rect;
import android.view.accessibility.AccessibilityNodeInfo;
import java.util.*;

public class ExportChecks implements FileExport.Press {
    final FileExport flow;
    final List<String> clicks=new ArrayList<>();
    long time;
    final Rect frame=new Rect();
    ExportChecks(){this(false);}
    ExportChecks(boolean photo){flow=new FileExport(photo);frame.set(0,64,710,1460);}
    public boolean node(AccessibilityNodeInfo n,String key,boolean touch){clicks.add(touch ? key+"-touch" : key);return true;}
    public boolean reveal(AccessibilityNodeInfo n){clicks.add("reveal");return true;}
    public boolean hold(int x,int y){clicks.add("hold "+x+","+y);return true;}
    public boolean point(int x,int y){clicks.add(x+","+y);return true;}
    public boolean scrollApps(AccessibilityNodeInfo row,AccessibilityNodeInfo once){clicks.add("scroll-apps");return true;}
    public boolean back(){clicks.add("back");return true;}
    static AccessibilityNodeInfo row(String text,AccessibilityNodeInfo... children){
        AccessibilityNodeInfo n=new AccessibilityNodeInfo();n.text=text;
        for(AccessibilityNodeInfo c:children){n.children.add(c);c.parent=n;}return n;
    }
    static AccessibilityNodeInfo pdf(){
        AccessibilityNodeInfo title=row("");title.desc="Lost Love Piano Midnight_演奏谱_v2.…";
        title.bounds.set(72,99,606,141);return row("",title);
    }
    static AccessibilityNodeInfo apps(){
        return row("更多打开方式",row("选择手机中的应用"),row("QQ浏览器"),row("元宝"),row("Gemini"),row("AI 文件快传"),row("百度网盘"));
    }
    void step(AccessibilityNodeInfo root){advance(root,false,true,false);}
    void resolver(AccessibilityNodeInfo root){advance(root,true,false,false);}
    void advance(AccessibilityNodeInfo root,boolean resolver,boolean wx,boolean ime){
        time+=200;
        flow.advance(Collections.singletonList(root),resolver,wx,false,false,frame,ime,2f,70,time,this);
    }
    void qq(AccessibilityNodeInfo root){
        time+=200;flow.advance(Collections.singletonList(root),false,false,true,false,frame,false,2f,70,time,this);
    }
    void expected(String... actions){
        if(!clicks.equals(Arrays.asList(actions)))throw new AssertionError(clicks+" != "+Arrays.toString(actions));
    }
    // The only input from the test user is starting export on the PDF.
    // The synthetic phone changes screens only in response to the expected tap.
    static void collapsed(boolean wechat){
        ExportChecks phone=new ExportChecks();
        AccessibilityNodeInfo counter=row("2/2");
        counter.bounds.set(38,215,133,276);
        AccessibilityNodeInfo page=row("",counter);
        for(int i=0;i<16;i++)phone.flow.advance(Collections.singletonList(page),false,wechat,!wechat,false,
                phone.frame,false,2f,70,200L*i,phone);
        phone.expected("99,706","99,706");
        if(!phone.flow.status(3300).contains("未能展开文件工具栏"))throw new AssertionError("no actionable failure");
        phone.flow.advance(Collections.singletonList(row("",row("返回"),row("更多"),counter)),false,wechat,!wechat,false,
                phone.frame,false,2f,70,3500,phone);
        phone.expected("99,706","99,706","more");
        ExportChecks list=new ExportChecks();
        list.qq(row("",counter,row("群文件"),row("下载文件")));list.expected();
    }
    static void firstRevealIgnored(){
        class Reader extends ExportChecks{
            int surface,reveals;
            final AccessibilityNodeInfo badge=row("2/2");
            Reader(){badge.bounds.set(38,215,133,276);}
            @Override public boolean point(int x,int y){
                if(surface!=0 || x>frame.centerX() || y<frame.top+300)throw new AssertionError("unexpected document tap");
                if(++reveals==2)surface=1;
                return true;
            }
            @Override public boolean node(AccessibilityNodeInfo n,String key,boolean touch){
                String expected=surface==1?"more":surface==2?"open-with":"relay";
                if(!key.equals(expected))throw new AssertionError(key+" != "+expected);
                surface++;return true;
            }
            void tick(){
                AccessibilityNodeInfo root=surface==0?row("",badge):surface==1?row("",row("返回"),row("更多"),badge):
                    surface==2?row("分享至",row("我的电脑"),row("其他应用打开")):apps();
                qq(root);
            }
        }
        Reader r=new Reader();
        for(int i=0;i<30 && !r.flow.choseRelay();i++)r.tick();
        if(r.reveals!=2 || r.surface!=4 || !r.flow.choseRelay())throw new AssertionError("manual retry required");
    }
    static void singleUserAction(){
        class Phone extends ExportChecks {
            int screen;
            final AccessibilityNodeInfo[] surfaces={
                pdf(), row("",row("转发给朋友"),row("在电脑上打开"),row("更多打开方式")),
                apps(), row("",row("即将离开微信，打开“AI 文件快传”"),row("确认"))
            };
            @Override public boolean point(int x,int y){
                if(screen!=0 || x!=662 || y!=120)throw new AssertionError("unexpected preview tap");
                screen++;return true;
            }
            @Override public boolean node(AccessibilityNodeInfo n,String key,boolean touch){
                String[] expected={"", "更多打开方式", "AI 文件快传", "确认"};
                if(screen==0 || !expected[screen].contentEquals(n.getText()))throw new AssertionError("wrong control "+key);
                // The phone reports that the first request succeeded but stays on the sheet.
                if(touch)screen++;
                return true;
            }
        }
        Phone phone=new Phone();
        for(int tick=0;tick<80 && phone.screen<phone.surfaces.length;tick++)phone.step(phone.surfaces[phone.screen]);
        if(phone.screen!=phone.surfaces.length)throw new AssertionError("requires another user tap");
    }
    static void wechatPdfAfterImageUpdate(){
        ExportChecks phone=new ExportChecks();
        phone.flow.initialWindow=17; // The known PDF acquires another window after its menu closes.
        phone.step(pdf());
        phone.expected("662,120");
        ExportChecks narrow=new ExportChecks();
        narrow.flow.initialWindow=17;
        AccessibilityNodeInfo fullName=row("Lost Love Piano Midnight_演奏谱_v2.pdf");
        fullName.bounds.set(30,90,340,140);
        AccessibilityNodeInfo root=row("",fullName);
        root.bounds.set(0,64,710,1460);narrow.step(root);narrow.expected("662,115");
        AccessibilityNodeInfo caption=row("用 AI 文件快传\n打开"), peer=row("在电脑上打开");
        caption.bounds.set(375,1030,489,1080);peer.bounds.set(250,1030,360,1058);
        AccessibilityNodeInfo sheet=row("转发给",peer,caption,row("用百度网盘打开"),row("用 Gemini 打开"));
        phone.step(sheet);phone.time+=1400;phone.step(sheet);
        phone.expected("662,120","direct-relay","432,970");
        if(!phone.flow.choseRelay())throw new AssertionError("failed to arm document receipt");
        ExportChecks clipped=new ExportChecks();
        AccessibilityNodeInfo off=row("更多打开方式");off.bounds.set(740,1030,850,1080);
        clipped.step(row("转发给",peer,off));clipped.expected("reveal");
        off.bounds.set(510,1030,650,1080);
        clipped.step(row("转发给",peer,off));clipped.expected("reveal","open-with");
    }
    public static void main(String[] args){
        wechatPdfAfterImageUpdate();
        ExportChecks favorite=new ExportChecks();
        favorite.qq(row("",row("我的收藏"),row("1/9"),row("全屏"),row("转为图片")));
        favorite.qq(row("",row("用其他方式打开")));
        favorite.qq(row("",row("AI 文件快传")));
        favorite.qq(row("",row("即将离开QQ，打开“AI 文件快传”"),row("取消"),row("确认")));
        favorite.expected("670,120","open-with","relay","qq-confirm");
        ExportChecks conversation=new ExportChecks();
        conversation.qq(row("",row("我的收藏"),row("发送")));
        conversation.expected();
        ExportChecks direct=new ExportChecks();
        AccessibilityNodeInfo shortcut=row("");shortcut.desc="用 AI 文件快传\n打开，按钮";
        AccessibilityNodeInfo share=row("",row("转发给朋友"),row("在电脑上打开"),shortcut,
                row("用百度网盘打开"),row("用 Gemini 打开"),row("更多打开方式"));
        direct.step(share);direct.time+=1350;direct.step(share);
        direct.step(row("",row("即将离开微信，打开其他应用"),row("确认")));
        direct.expected("direct-relay","direct-relay-touch","wechat-confirm");
        ExportChecks split=new ExportChecks();
        AccessibilityNodeInfo tile=row("",row("用 AI 文件快传"),row("打开"));
        tile.bounds.set(380,955,482,1119);
        split.step(row("",row("转发给朋友"),row("在电脑上打开"),tile));
        split.expected("direct-relay");
        ExportChecks otherApps=new ExportChecks();
        otherApps.step(row("",row("在电脑上打开"),row("用百度网盘打开"),row("用 Gemini 打开"),row("更多打开方式")));
        otherApps.expected("open-with");
        ExportChecks qqSheet=new ExportChecks();
        qqSheet.qq(row("分享至",row("QQ好友"),row("我的电脑"),row("微信好友"),row("用腾讯文档协作")));
        qqSheet.qq(row("分享至",row("QQ好友"),row("我的电脑"),row("其他应用\n打开")));
        qqSheet.expected("reveal","open-with");
        ExportChecks leaving=new ExportChecks();
        leaving.qq(row("",row("群文件"),row("下载文件")));
        if(!leaving.flow.leftDocument() || leaving.flow.choseRelay())
            throw new AssertionError("QQ chat navigation kept an attachment request alive");
        // The first page defaults to QQ browser, and fast transfer only appears after scrolling.
        AccessibilityNodeInfo clippedName=row("Lost Love Piano Midnight_演奏谱_v2…");
        clippedName.bounds.set(80,90,610,149);
        String prefix=AttachmentControls.sourceName(clippedName,180,new int[]{20});
        String exact="Lost Love Piano Midnight_演奏谱_v2.pdf";
        if(!AttachmentControls.agrees(prefix,exact) || AttachmentControls.agrees(prefix,"另一份文档.pdf") ||
                !exact.equals(AttachmentControls.stronger(prefix,exact)) ||
                !exact.equals(AttachmentControls.stronger("",exact)))throw new AssertionError("unstable document title");
        ExportChecks honor=new ExportChecks();
        AccessibilityNodeInfo browser=row("QQ浏览器"), once=row("仅此一次"), always=row("总是");
        browser.bounds.set(120,420,680,520);browser.selected=true;
        once.bounds.set(360,1330,680,1420);always.bounds.set(30,1330,345,1420);
        honor.qq(row("",browser,once,always));honor.expected("scroll-apps");
        AccessibilityNodeInfo target=row("AI 文件快传"), mark=row("已勾选"), targetRow=row("",target,mark);
        target.bounds.set(130,700,550,760);targetRow.bounds.set(20,685,688,787);
        honor.qq(row("",browser,targetRow,once,always));honor.expected("scroll-apps","system-relay");
        browser.selected=false;mark.desc="已勾选";
        honor.qq(row("",browser,targetRow,once,always));honor.expected("scroll-apps","system-relay","once");
        if(!honor.flow.choseRelay())throw new AssertionError("verified resolver receipt not armed");
        ExportChecks glyph=new ExportChecks();
        AccessibilityNodeInfo label=row("AI 文件快传"), tick=row("");
        label.bounds.set(133,1230,344,1291);tick.className="android.widget.ImageView";tick.bounds.set(643,1250,676,1277);
        glyph.qq(row("",label,tick,always,once));glyph.qq(row("",label,tick,always,once));
        glyph.expected("system-relay","once");
        glyph.qq(row("",row("即将离开QQ"),row("打开其他应用"),row("取消"),row("允许")));
        glyph.expected("system-relay","once","qq-confirm");
        ExportChecks selectionEvent=new ExportChecks();
        browser.selected=true;
        selectionEvent.qq(row("",browser,label,always,once));
        selectionEvent.flow.resolverEvent(1,"com.tencent.mobileqq",label,"AI 文件快传",selectionEvent.time);
        selectionEvent.qq(row("",browser,label,always,once));selectionEvent.expected("system-relay");
        browser.selected=false;
        selectionEvent.qq(row("",browser,label,always,once));selectionEvent.expected("system-relay","once");
        ExportChecks leaveWeChat=new ExportChecks();leaveWeChat.step(apps());
        leaveWeChat.step(row("",row("即将离开微信"),row("前往其他应用"),row("取消"),row("允许")));
        leaveWeChat.expected("relay","wechat-confirm");
        ExportChecks unrelated=new ExportChecks();
        unrelated.qq(row("",row("即将离开QQ"),row("打开其他应用"),row("取消"),row("允许")));
        unrelated.expected();
        ExportChecks missing=new ExportChecks();
        missing.qq(row("",browser,once,always));missing.time+=1200;missing.qq(row("",browser,once,always));
        missing.expected("scroll-apps");
        if(!missing.flow.status(missing.time).contains("未找到快传"))throw new AssertionError("silent resolver stall");
        collapsed(true);collapsed(false);firstRevealIgnored();singleUserAction();
        ExportChecks run=new ExportChecks();run.step(pdf());run.step(pdf());run.expected("662,120");
        AccessibilityNodeInfo indexed=row("");indexed.indexed.add(row("更多打开方式，按钮"));
        run.step(indexed);run.step(apps());run.step(apps());
        AccessibilityNodeInfo confirm=row("",row("即将离开微信，打开“AI 文件快传”"),row("取消"),row("确认"));
        run.step(confirm);run.step(confirm);run.expected("662,120","open-with","relay","wechat-confirm");
        if(!run.flow.status(run.time+4000).equals("还没收到原文件"))throw new AssertionError("receipt implied");

        ExportChecks canvas=new ExportChecks();
        AccessibilityNodeInfo blank=row("");blank.bounds.set(0,64,710,1460);
        for(int i=0;i<32;i++)canvas.qq(blank);
        canvas.expected("670,120","99,706","670,120","99,706","670,120");
        ExportChecks bare=new ExportChecks();bare.step(row(""));bare.step(row(""));bare.expected("662,120");
        ExportChecks mislabeled=new ExportChecks();AccessibilityNodeInfo labeled=pdf();labeled.children.add(row("更多"));
        mislabeled.step(labeled);mislabeled.step(labeled);mislabeled.expected("more");mislabeled.time+=1300;
        mislabeled.step(labeled);mislabeled.step(labeled);mislabeled.expected("more","662,120");
        ExportChecks safe=new ExportChecks();safe.step(row("聊天名字"));safe.step(row("",row("发送")));
        safe.advance(row(""),false,true,true);safe.advance(pdf(),false,false,false);safe.expected();

        ExportChecks wrong=new ExportChecks();wrong.step(apps());AccessibilityNodeInfo baidu=row("使用以下方式打开",row("保存到网盘"),row("PDF转Excel"),row("导出长图"),row("仅此一次"),row("始终"));
        wrong.resolver(baidu);wrong.resolver(baidu);wrong.resolver(row("使用以下方式打开",row("PDF阅读器"),row("仅此一次")));
        wrong.expected("relay","back");wrong.step(apps());wrong.step(confirm);
        wrong.expected("relay","back","relay","wechat-confirm");
        ExportChecks uncertain=new ExportChecks();
        uncertain.step(row("",row("即将离开微信，打开其他应用"),row("确定")));uncertain.expected();
        uncertain.step(apps());uncertain.step(row("",row("即将离开微信，打开百度网盘"),row("确认"),row("取消")));
        uncertain.expected("relay","wrong-target-cancel");
        ExportChecks delayed=new ExportChecks();delayed.step(row("更多打开方式",row("选择手机中的应用")));delayed.expected();
        delayed.step(apps());delayed.expected("relay");
        ExportChecks system=new ExportChecks();system.step(row("选择手机中的应用"));system.time+=600;system.step(row("选择手机中的应用"));
        AccessibilityNodeInfo relay=row("AI 文件快传");
        AccessibilityNodeInfo choices=row("使用以下方式打开",relay,row("仅此一次"),row("始终"));
        system.resolver(choices);system.resolver(choices);system.expected("device","system-relay");
        relay.selected=true;system.resolver(choices);system.resolver(choices);
        system.expected("device","system-relay","once");
        // Simulate the phone ignoring the accessibility click at every stage.
        // Only an actual change of foreground tree permits the next action.
        ExportChecks stuck=new ExportChecks();
        stuck.step(labeled);stuck.time+=1300;stuck.step(labeled);
        AccessibilityNodeInfo sheet=row("",row("转发给朋友"),row("在电脑上打开"),row("更多打开方式"));
        stuck.step(sheet);stuck.step(sheet);stuck.time+=1300;stuck.step(sheet);
        stuck.expected("more","662,120","open-with","open-with-touch");
        if(stuck.flow.stage()!=FileExport.Stage.MENU)throw new AssertionError("assumed app list opened");
        stuck.step(apps());stuck.time+=1300;stuck.step(apps());
        stuck.time+=4000;stuck.step(apps());
        if(!stuck.flow.status(stuck.time).equals("仍在快传列表"))throw new AssertionError("assumed file receipt");
        stuck.step(confirm);stuck.time+=1300;stuck.step(confirm);
        stuck.expected("more","662,120","open-with","open-with-touch","relay","relay-touch","wechat-confirm","wechat-confirm-touch");

        ExportChecks clipped=new ExportChecks();
        clipped.step(row("",row("转发给朋友"),row("在电脑上打开")));
        clipped.step(row("",row("转发给朋友"),row("在电脑上打开")));
        clipped.step(row("",row("转发给朋友"),row("在电脑上打开"),row("更多打开方…")));
        clipped.expected("reveal","open-with");
        ExportChecks unknown=new ExportChecks();
        unknown.step(row("",row("即将离开微信，打开其他应用"),row("确认")));
        unknown.time+=3000;unknown.step(row("",row("即将离开微信，打开其他应用"),row("确认")));
        unknown.expected();
        System.out.println("PASS preview, clipped action row, unchanged menus and chooser, bounded touch retry, confirmation validation, manual progress, no false receipt.");
    }
}
