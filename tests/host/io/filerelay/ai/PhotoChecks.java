package io.filerelay.ai;

import android.view.accessibility.AccessibilityNodeInfo;
import static io.filerelay.ai.ExportChecks.row;

public class PhotoChecks {
    static AccessibilityNodeInfo tile(String label,int x,int y){
        AccessibilityNodeInfo tile=row(label);
        tile.bounds.set(x-26,y-26,x+26,y+26);return tile;
    }
    static void gallery(boolean wx){
        class Phone extends ExportChecks {
            int stage,swipes;
            final AccessibilityNodeInfo action=tile("",wx?653:649,wx?1405:1350);
            final AccessibilityNodeInfo open=tile(wx?"更多打开方式":"其他应用\n打开",636,1150);
            final AccessibilityNodeInfo neighbor=tile("微信好友",535,1150);
            final AccessibilityNodeInfo image=row("");
            Phone(){super(true);image.className="android.widget.ImageView";image.bounds.set(0,509,710,1029);}
            AccessibilityNodeInfo screen(){
                if(stage==0)return row("",image,tile(wx?"AI处理":"下载",wx?302:478,wx?1405:1350),
                        tile("",wx?575:563,wx?1405:1350),wx?tile("",497,1405):image,action);
                if(stage==1){
                    if(wx)return row("转发给",row("发送给朋友"),row("保存图片"),open);
                    if(swipes<2)open.bounds.set(810,1100,882,1185);
                    else open.bounds.set(600,1100,678,1185);
                    return row("分享至",row("保存到手机"),neighbor,open);
                }
                return apps();
            }
            @Override public boolean node(AccessibilityNodeInfo n,String key,boolean touch){
                if(stage==0 && n==action || stage==1 && n==open && (wx || swipes==2) ||
                   stage==2 && "AI 文件快传".contentEquals(n.getText())){stage++;return true;}
                throw new AssertionError("unexpected photo action "+key);
            }
            @Override public boolean reveal(AccessibilityNodeInfo n){
                if(wx || stage!=1 || n!=neighbor)throw new AssertionError("wrong share row");swipes++;return true;
            }
        }
        Phone phone=new Phone();
        if(FileExport.previewKind(phone.screen(),wx,phone.frame,2f,185,FileExport.Kind.UNKNOWN,"")!=FileExport.Kind.PHOTO)throw new AssertionError("unrecognized image");
        for(int i=0;i<35 && phone.stage<3;i++){
            if(wx)phone.step(phone.screen());else phone.qq(phone.screen());
        }
        if(phone.stage!=3 || !phone.flow.choseRelay())throw new AssertionError("original image never reached receiver");
        if(FileExport.previewKind(row("发送",phone.screen()),wx,phone.frame,2f,185,FileExport.Kind.UNKNOWN,"")==FileExport.Kind.PHOTO)throw new AssertionError("chat mistaken for gallery");
    }
    static void wechatMusicImage(){
        if(FileExport.windowKind("android.widget.FrameLayout","课程.pdf")!=FileExport.Kind.DOCUMENT ||
                FileExport.windowKind("android.widget.FrameLayout","图片预览")!=FileExport.Kind.PHOTO ||
                FileExport.windowKind("android.widget.FrameLayout","微信")!=FileExport.Kind.UNKNOWN)
            throw new AssertionError("incorrect route from window metadata");
        ExportChecks p=new ExportChecks(true);
        p.flow.initialWindow=1;
        AccessibilityNodeInfo opaque=row("");
        if(FileExport.previewKind(opaque,true,p.frame,2f,185,FileExport.Kind.UNKNOWN,"")!=FileExport.Kind.UNKNOWN)
            throw new AssertionError("blank tree assigned a type");
        p.step(opaque);p.expected("hold 355,762");  // Hidden photo controls, hold inside the viewer.
        p.step(row("聊天信息",row("设置当前聊天背景"),row("更多")));
        if(!p.flow.leftDocument())throw new AssertionError("kept tapping after leaving the viewer");
        p.expected("hold 355,762");
        ExportChecks labeled=new ExportChecks(true);
        labeled.step(row("",tile("AI 处理",230,1340)));labeled.expected("654,1340");

        ExportChecks file=new ExportChecks();
        file.step(opaque);file.expected("662,120"); // Same empty tree, explicit document command: old PDF overflow.
        AccessibilityNodeInfo title=ExportChecks.pdf();
        if(FileExport.previewKind(title,true,p.frame,2f,185,FileExport.Kind.UNKNOWN,"")!=FileExport.Kind.DOCUMENT)
            throw new AssertionError("clipped PDF title");
        AccessibilityNodeInfo viewer=row("",title,tile("1/2",70,328));
        if(FileExport.previewKind(viewer,true,p.frame,2f,185,FileExport.Kind.UNKNOWN,"")!=FileExport.Kind.DOCUMENT)
            throw new AssertionError("PDF page counter");
        AccessibilityNodeInfo picture=row("",tile("查看原图 0K",90,1330),tile("AI处理",280,1330));
        if(FileExport.previewKind(picture,true,p.frame,2f,185,FileExport.Kind.UNKNOWN,"")!=FileExport.Kind.PHOTO)
            throw new AssertionError("WeChat picture toolbar");
        ExportChecks resumed=new ExportChecks();
        resumed.step(viewer);
        resumed.step(row("",tile("AI处理",280,1330))); // A transient widget must not switch an ongoing file request.
        if(resumed.flow.photo)throw new AssertionError("document changed to photo after selection");
    }
    static AccessibilityNodeInfo grid(String... names){
        AccessibilityNodeInfo root=row("");
        for(int i=0;i<names.length;i++){
            AccessibilityNodeInfo t=tile(names[i],75+155*(i%4),995+155*(i/4));
            root.children.add(t);t.parent=root;
        }
        return root;
    }
    static void honorPages(){
        ExportChecks p=new ExportChecks();
        AccessibilityNodeInfo first=grid("发送给好友","发送给朋友","通过邮件发送","保存到网盘","音乐","使用荣耀文档查看","图库","问问 Kimi");
        p.resolver(first);
        if(!p.clicks.isEmpty())throw new AssertionError("paged before QQ requested external apps");
        p.qq(row("分享至",row("QQ好友"),row("其他应用打开")));
        if(!p.flow.expectsApps())throw new AssertionError("lost QQ chooser transition");
        for(int i=0;i<6;i++){
            AccessibilityNodeInfo page=i==0?first:grid("A"+i,"B"+i,"C"+i,"D"+i,"E"+i,"F"+i);
            p.time+=900;p.resolver(page);
        }
        p.time+=900;p.resolver(grid("WPS Office","ima","问问ima","加入知识库","隔空传送","ChatGPT","AI 文件快传"));
        p.expected("open-with","reveal","reveal","reveal","reveal","reveal","reveal","grid-relay");
        if(!p.flow.choseRelay())throw new AssertionError("relay receipt not armed");
        ExportChecks stuck=new ExportChecks();
        stuck.qq(row("分享至",row("QQ好友"),row("其他应用打开")));
        for(int i=0;i<15;i++){stuck.time+=900;stuck.resolver(first);}
        stuck.expected("open-with","reveal","reveal");
        if(!stuck.flow.status(stuck.time).contains("未找到") || stuck.flow.choseRelay())
            throw new AssertionError("flat grid did not stop on repeated page");
    }
    static void sharedPreviewRoutes(){
        ExportChecks p=new ExportChecks();
        AccessibilityNodeInfo title=row("4 指令系统.ppt");
        title.bounds.set(242,82,480,158);
        AccessibilityNodeInfo ppt=row("",title,tile("1/63",70,215));
        if(FileExport.previewKind(ppt,false,p.frame,2f,185,FileExport.Kind.PHOTO,"")!=FileExport.Kind.DOCUMENT)
            throw new AssertionError("old image activity overrides the current presentation");
        p.qq(ppt);p.expected("670,120");
        ExportChecks qq=new ExportChecks();
        qq.qq(row("转发给朋友",row("在电脑上打开"),row("用 AI 文件快传打开")));
        qq.expected();
        if(qq.flow.stage()==FileExport.Stage.MENU)throw new AssertionError("selected WeChat-only shortcut in QQ");
        ExportChecks left=new ExportChecks();
        left.step(row("聊天信息",row("设置当前聊天背景"),row("更多")));
        left.expected();if(!left.flow.leftDocument())throw new AssertionError("file request stayed in chat settings");
        AccessibilityNodeInfo photo=row("",tile("AI处理",240,1340));
        if(FileExport.previewKind(photo,true,p.frame,2f,185,FileExport.Kind.DOCUMENT,"旧文件.pdf")!=FileExport.Kind.PHOTO)
            throw new AssertionError("old file state overrides the gallery");
    }
    static void sparseFinalPage(){
        ExportChecks p=new ExportChecks(true);
        p.qq(row("分享至",row("QQ好友"),row("其他应用打开")));
        p.resolver(grid("发送给朋友","通过邮件发送","保存到网盘","音乐","图库","WPS Office"));
        p.time+=1000;
        p.resolver(grid("QQ音乐","隔空传送","AI 文件快传","发送给朋友","发送到朋友圈"));
        p.expected("open-with","reveal","grid-relay");
        if(!p.flow.choseRelay())throw new AssertionError("visible relay on sparse page was ignored");
        ExportChecks single=new ExportChecks(true);
        single.qq(row("分享至",row("QQ好友"),row("其他应用打开")));
        single.resolver(grid("图库","音乐","QQ音乐","发送给朋友","微信","隔空传送"));
        single.time+=900;single.resolver(grid("AI 文件快传"));
        single.expected("open-with","reveal","grid-relay");
        ExportChecks stray=new ExportChecks(true);
        stray.qq(row("分享至",row("QQ好友"),row("其他应用打开")));
        if(stray.flow.isShareGrid(grid("AI 文件快传"),p.frame,2f))throw new AssertionError("unrelated single tile");
    }
    static void nativePhotoSheet(){
        AccessibilityNodeInfo shortcut=tile("用 AI 文件快传\n打开",520,1040);
        AccessibilityNodeInfo chat=row("发送");chat.editable=true;
        AccessibilityNodeInfo sheet=row("",chat,row("发送给朋友"),row("查看已保存的原图"),row("收藏"),shortcut);
        ExportChecks p=new ExportChecks(true);
        if(!FileExport.canContinueFromMenu(sheet) ||
            FileExport.previewKind(sheet,true,p.frame,2f,185,FileExport.Kind.UNKNOWN,"")!=FileExport.Kind.PHOTO)
            throw new AssertionError("native photo sheet mistaken for the chat underneath");
        p.step(sheet);p.expected("direct-relay");
        if(p.flow.leftDocument() || !p.flow.choseRelay())throw new AssertionError("discarded photo sheet");
        AccessibilityNodeInfo wrapped=row("",row("用 AI 文件"),row("快传打开"));
        wrapped.bounds.set(320,940,460,1100);
        ExportChecks split=new ExportChecks(true);
        split.step(row("转发给",row("保存图片"),wrapped));split.expected("direct-relay");
    }
    static void longPresentation(){
        ExportChecks p=new ExportChecks();
        AccessibilityNodeInfo root=row("");
        for(int i=0;i<460;i++)root.children.add(row("幻灯片内容"));
        AccessibilityNodeInfo badge=tile("1/63",78,232);root.indexed.add(badge);
        if(FileExport.previewKind(root,false,p.frame,2f,185,FileExport.Kind.UNKNOWN,"")!=FileExport.Kind.DOCUMENT)
            throw new AssertionError("page counter beyond slide contents");
        root.indexed.clear();
        AccessibilityNodeInfo title=tile("4 指令系统.ppt",330,120);root.indexed.add(title);
        if(FileExport.previewKind(root,false,p.frame,2f,185,FileExport.Kind.UNKNOWN,"")!=FileExport.Kind.DOCUMENT)
            throw new AssertionError("indexed title of long presentation");
    }
    static void wechatVisibleActions(){
        ExportChecks p=new ExportChecks(true);
        AccessibilityNodeInfo old=tile("用 AI 文件快传打开",900,1030);
        AccessibilityNodeInfo direct=tile("按钮，用 AI 文件快传打开，第五项",535,1030);
        AccessibilityNodeInfo more=tile("更多打\n开方式",720,1030);
        AccessibilityNodeInfo sheet=row("转发给",row("保存图片"),old,direct,more);
        sheet.desc="转发给，按钮，用 AI 文件快传打开，更多打开方式";
        sheet.bounds.set(0,550,710,1460);
        p.step(sheet);p.time+=1300;p.step(sheet);p.time+=1300;p.step(sheet);
        p.expected("direct-relay","direct-relay-touch","open-with");
        ExportChecks retry=new ExportChecks(true);
        retry.step(sheet);retry.flow.retryMore();retry.step(sheet);
        retry.expected("direct-relay","open-with");
        ExportChecks recovery=new ExportChecks(true);
        recovery.flow.initialWindow=1;recovery.step(sheet);
        AccessibilityNodeInfo gallery=row("",tile("AI处理",282,1350));
        recovery.time+=900;recovery.step(gallery);recovery.time+=1200;recovery.step(gallery);
        recovery.step(sheet);recovery.expected("direct-relay","654,1350","open-with");
        ExportChecks changed=new ExportChecks(true);changed.flow.initialWindow=7;changed.step(sheet);
        changed.time+=900;changed.step(gallery);changed.time+=1200;changed.step(gallery);
        changed.step(sheet);changed.expected("direct-relay","654,1350","open-with");
    }
    static void qqCloudFileAndDeck(){
        ExportChecks q=new ExportChecks();q.flow.initialWindow=1;
        AccessibilityNodeInfo cloud=row("文件未下载到本地，预览不占手机空间",row("下载原文件"));
        q.qq(cloud);
        if(!q.flow.preparingOriginal() || q.flow.leftDocument())throw new AssertionError("download discarded current file");
        q.qq(cloud);q.expected("download-original");
        q.qq(row("分享至",row("QQ好友"),row("其他应用打开")));
        q.resolver(row("使用以下方式打开",row("总是"),row("仅此一次"),row("打印助手")));
        AccessibilityNodeInfo pdf=tile("静电场2.pdf",324,120);
        q.time+=900;q.qq(row("",pdf));q.time+=1250;q.qq(row("",pdf));
        if(q.flow.preparingOriginal() || q.flow.stage()!=FileExport.Stage.PREVIEW)
            throw new AssertionError("stuck in resolver after QQ returned to original preview");
        ExportChecks ppt=new ExportChecks();ppt.flow.confirmDocument();
        android.graphics.Rect frame=new android.graphics.Rect();frame.set(45,70,468,820);
        ppt.flow.advance(java.util.Collections.emptyList(),false,false,true,false,frame,false,2f,72,100,ppt);
        ppt.expected("428,122");
        if(!"4  指令系统.ppt".equals(AttachmentControls.clickedDocument(
                java.util.Arrays.asList("文件，4  指令系统.ppt，6.03MB / 已下载"),null)))
            throw new AssertionError("lost filename on QQ chat card");
        ExportChecks list=new ExportChecks();list.flow.confirmDocument();
        list.qq(row("群文件",row("下载原文件")));list.expected();
    }
    static void mergedWechatRow(){
        AccessibilityNodeInfo[] cells=new AccessibilityNodeInfo[6];
        for(int i=0;i<6;i++)cells[i]=tile("",54+i*115,1000);
        AccessibilityNodeInfo strip=row("",cells);
        strip.desc="发送给朋友，AI 处理，收藏，搜一搜，用 AI 文件快传打开，更多打开方式";
        strip.bounds.set(0,936,710,1100);
        AccessibilityNodeInfo sheet=row("",strip);
        class Phone extends ExportChecks {
            Phone(){super(true);}
            @Override public boolean node(AccessibilityNodeInfo n,String key,boolean touch){
                if(n!=(key.equals("direct-relay")?cells[4]:cells[5]))throw new AssertionError("incorrect action tile "+key);
                return super.node(n,key,touch);
            }
        }
        Phone p=new Phone();p.step(sheet);p.time+=1300;p.step(sheet);p.time+=1300;p.step(sheet);
        p.expected("direct-relay","514,1000","open-with");
        strip.children.remove(0);
        Phone clipped=new Phone();clipped.step(sheet);clipped.expected("reveal");
    }
    static void sharedQqOverflow(){
        FileExport.ToolbarPosition profile=new FileExport.ToolbarPosition();
        ExportChecks pdf=new ExportChecks();pdf.flow.confirmDocument();pdf.flow.reuseToolbar(profile);
        AccessibilityNodeInfo dot=tile("更多",650,136);pdf.qq(row("",dot));
        pdf.qq(row("分享至",row("QQ好友"),row("其他应用打开")));
        ExportChecks ppt=new ExportChecks();ppt.flow.confirmDocument();ppt.flow.reuseToolbar(profile);
        ppt.flow.advance(java.util.Collections.singletonList(row("取消")),false,false,true,true,ppt.frame,false,2f,70,500,ppt);
        ppt.expected("650,136");
        ExportChecks modal=new ExportChecks();modal.flow.confirmDocument();modal.flow.reuseToolbar(profile);
        modal.qq(row("取消",row("确定")));modal.expected();
    }
    static void recordedGalleryAndFileMenu(){
        if(!AttachmentControls.agrees("4 指令系统.ppt","4  指令系统.ppt") ||
                AttachmentControls.agrees("4 指令系统.ppt","4 指令系统 2.ppt"))throw new AssertionError("QQ reader title normalization");
        ExportChecks photo=new ExportChecks(true);photo.flow.initialWindow=1;
        AccessibilityNodeInfo bar=row("",tile("AI 处理",260,1334));
        photo.step(bar);photo.time+=1450;photo.step(bar);
        photo.expected("654,1334","654,1334");
        ExportChecks opaque=new ExportChecks(true);opaque.flow.initialWindow=1;opaque.flow.knownGallery=true;
        opaque.step(row(""));opaque.time+=1460;opaque.step(row(""));
        opaque.expected("hold 355,762"); // A blank gallery must not receive a short tap that can close it.

        AccessibilityNodeInfo icon=tile("",420,975);
        AccessibilityNodeInfo label=row("用 AI 文件快传\n打开");label.bounds.set(362,1012,478,1055);
        AccessibilityNodeInfo sheet=row("",row("转发给朋友"),row("在电脑上打开"),icon,label,row("用百度网盘打开"));
        class Document extends ExportChecks {
            @Override public boolean node(AccessibilityNodeInfo n,String key,boolean touch){
                if(key.equals("direct-relay") && n!=icon)throw new AssertionError("native file icon was missed");
                return super.node(n,key,touch);
            }
        }
        Document doc=new Document();doc.step(sheet);doc.expected("direct-relay");
        AccessibilityNodeInfo[] cells=new AccessibilityNodeInfo[6];
        for(int i=0;i<6;i++)cells[i]=tile("",54+i*115,1000);
        AccessibilityNodeInfo merged=row("",cells);merged.bounds.set(0,936,710,1100);
        merged.desc="转发给朋友，收藏，在电脑上打开，用百度网盘打开，用 AI 文件快传打开，用 Gemini 打开";
        class FileRow extends ExportChecks {
            @Override public boolean node(AccessibilityNodeInfo n,String key,boolean touch){
                if(n!=cells[4])throw new AssertionError("wrong app after shortcut order changed");
                return super.node(n,key,touch);
            }
        }
        FileRow fileRow=new FileRow();fileRow.step(row("",merged));fileRow.expected("direct-relay");
        ExportChecks system=new ExportChecks();
        AccessibilityNodeInfo once=tile("仅此一次",520,1400),always=tile("总是",200,1400);
        AccessibilityNodeInfo offscreen=tile("AI 文件快传",180,1550);
        AccessibilityNodeInfo first=row("",once,always,tile("打印助手",180,400),offscreen);
        system.resolver(first);system.expected("scroll-apps");
        system.time+=150;system.resolver(row("",once,always,tile("问问Kimi",180,400),offscreen));system.expected("scroll-apps","scroll-apps");
        offscreen.bounds.set(80,721,296,765);
        system.resolver(row("",once,always,offscreen));system.expected("scroll-apps","scroll-apps","system-relay");
    }
    static void contactAndPartialSheet(){
        ExportChecks wx=new ExportChecks(true);
        wx.flow.initialWindow=1;
        wx.step(row(""));wx.time+=1700;wx.step(row(""));
        wx.expected("hold 355,762"); // An unstructured frame must not receive a second long-press.
        wx.step(row("移除"));wx.time+=400;wx.step(row("移除"));
        wx.expected("hold 355,762","back");
        AccessibilityNodeInfo title=row("查看已保存的原图 ›");
        AccessibilityNodeInfo shortcut=tile("用 AI 文件快传打开",515,973);
        AccessibilityNodeInfo sparse=row("",row("取消"),shortcut);sparse.indexed.add(title);
        if(FileExport.photoSurface(sparse)!=FileExport.PhotoSurface.MENU)throw new AssertionError("separate photo window missed");
        wx.time+=350;wx.step(sparse);wx.expected("hold 355,762","back","direct-relay");

        AccessibilityNodeInfo strip=row("");
        strip.desc="发送给朋友，AI处理，收藏，搜一搜，用 AI 文件快传打开，更多打开方式";
        strip.bounds.set(0,900,710,1100);
        AccessibilityNodeInfo third=tile("收藏",285,1050),fourth=tile("搜一搜",399,1050);
        AccessibilityNodeInfo target=tile("",513,982);
        strip.children.add(third);strip.children.add(fourth);strip.children.add(target);
        class Partial extends ExportChecks {
            Partial(){super(true);}
            @Override public boolean node(AccessibilityNodeInfo n,String key,boolean touch){
                if(n!=target)throw new AssertionError("wrong unlabelled target after clipping");
                return super.node(n,key,touch);
            }
        }
        Partial p=new Partial();p.step(strip);p.expected("direct-relay");
    }
    static void fiveActionsWithMissingFinalTile(){
        AccessibilityNodeInfo row=row("");
        row.desc="发送给朋友，AI处理，收藏，搜一搜，更多打开方式";
        row.bounds.set(0,850,710,1060);
        row.children.add(tile("收藏",285,1000));row.children.add(tile("搜一搜",399,1000));
        ExportChecks export=new ExportChecks(true);export.step(row);
        export.expected("513,1000");
        if(!export.flow.expectsApps())throw new AssertionError("did not wait for chooser");
    }
    static void splitGalleryLabelsAndMore(){
        AccessibilityNodeInfo direct=row("",row("用 AI 文"),row("件快"),row("传 打开"));
        direct.bounds.set(460,900,575,1040);
        AccessibilityNodeInfo more=row("",row("更"),row("多打"),row("开方式"));
        more.bounds.set(580,900,690,1040);
        AccessibilityNodeInfo sheet=row("",row("转发给"),row("查看已保存的原图"),direct,more);
        ExportChecks phone=new ExportChecks(true);
        phone.step(sheet);phone.expected("direct-relay");
        if(!phone.flow.expectsApps())throw new AssertionError("shortcut cannot hand over to chooser");
        phone.resolver(grid("发送给朋友","通过邮件发送","保存到网盘","图库","音乐","问问Kimi"));
        phone.time+=950;phone.resolver(grid("AI 文件快传"));phone.expected("direct-relay","reveal","grid-relay");
        ExportChecks onlyMore=new ExportChecks(true);sheet.children.remove(direct);
        onlyMore.step(sheet);onlyMore.step(ExportChecks.apps());onlyMore.expected("open-with","relay");
        if(!FileExport.photoActionWindow(more,onlyMore.frame,2f))throw new AssertionError("separate actionable window missed");
    }
    static void chooserExpandsBeforePaging(){
        ExportChecks phone=new ExportChecks(true);
        phone.step(row("转发给",row("保存图片"),tile("更多打开方式",612,964)));
        AccessibilityNodeInfo more=tile("更多应用",600,1001);
        phone.resolver(row("分享到",more));
        phone.resolver(row("分享到",tile("AI 文件快传",450,1001)));
        phone.expected("open-with","expand-grid","system-relay");

        ExportChecks present=new ExportChecks(true);
        present.step(row("转发给",row("保存图片"),tile("更多打开方式",612,964)));
        present.resolver(row("分享到",more,tile("AI 文件快传",450,1001)));
        present.expected("open-with","system-relay");
    }
    static void wholeSheetDescribesSeparateRows(){
        AccessibilityNodeInfo[] actions=new AccessibilityNodeInfo[6],people=new AccessibilityNodeInfo[6];
        for(int i=0;i<6;i++){
            int x=58+i*115;
            people[i]=tile("",x,577);actions[i]=tile("",x,922);
        }
        AccessibilityNodeInfo peopleRow=row("",people);peopleRow.bounds.set(0,490,710,680);
        AccessibilityNodeInfo actionRow=row("",actions);actionRow.bounds.set(0,850,710,1025);
        AccessibilityNodeInfo sheet=row("",peopleRow,actionRow,tile("保存图片",58,1120),row("取消"),row("查看已保存的原图"));
        sheet.bounds.set(0,300,710,1460);
        sheet.desc="转发给，发送给朋友，AI 处理，收藏，搜一搜，用 AI 文件快传打开，更多打开方式，保存图片，编辑";
        class Phone extends ExportChecks {
            Phone(){super(true);}
            public boolean node(AccessibilityNodeInfo n,String key,boolean touch){
                if(n!=actions[key.equals("direct-relay")?4:5])throw new AssertionError("tapped outside photo action row");
                return super.node(n,key,touch);
            }
        }
        Phone phone=new Phone();phone.step(sheet);phone.flow.retryMore();phone.step(sheet);
        phone.expected("direct-relay","open-with");
    }
    static void galleryOverflowWithNoCaption(){
        for(int count:new int[]{5,6}){
            String[] labels={"发送给朋友","AI 处理","收藏","搜一搜","用 AI 文件快传打开",""};
            AccessibilityNodeInfo[] cells=new AccessibilityNodeInfo[count];
            for(int i=0;i<count;i++){
                cells[i]=tile(i==count-1?"":labels[i],(int)((i+.5)*710/count),968);
            }
            AccessibilityNodeInfo strip=row("",cells);strip.bounds.set(0,882,710,1060);
            AccessibilityNodeInfo sheet=row("",row("转发给"),row("查看已保存的原图"),strip);
            class Phone extends ExportChecks {
                Phone(){super(true);}
                public boolean node(AccessibilityNodeInfo n,String key,boolean touch){
                    if(n!=cells[count-1])throw new AssertionError("clicked a different tile");
                    return super.node(n,key,touch);
                }
            }
            Phone phone=new Phone();phone.flow.retryMore();phone.step(sheet);phone.expected("open-with");
            cells[1].text="另一项";Phone reordered=new Phone();reordered.flow.retryMore();reordered.step(sheet);
            if(reordered.clicks.contains("open-with"))throw new AssertionError("guessed unidentified overflow");
        }
    }
    private static AccessibilityNodeInfo anchor(String name,int x,int y,float density){
        AccessibilityNodeInfo n=row(name);
        int w=Math.round(22*density),h=Math.round(8*density);
        n.bounds.set(x-w,y-h,x+w,y+h);return n;
    }
    // Reconstruct only the accessible header/footer, with the image action strip opaque.
    static void savedGalleryFooter(){
        for(float density:new float[]{1f,2f,3.5f}){
            int left=37,top=81;
            int w=Math.round(350*density),h=Math.round(721*density);
            int endX=left+Math.round(315*density),actionY=top+Math.round(442*density);
            class Phone extends ExportChecks{
                int scrolls,taps;
                Phone(){super(true);frame.set(left,top,left+w,top+h);}
                @Override public boolean revealPhotoRow(int y){
                    if(Math.abs(y-actionY)>6*density)throw new AssertionError("swiped another row");
                    scrolls++;return true;
                }
                @Override public boolean point(int x,int y){
                    if(scrolls!=1 || Math.abs(x-endX)>6*density || Math.abs(y-actionY)>6*density)
                        throw new AssertionError("tapped outside gallery overflow: "+x+","+y);
                    taps++;return true;
                }
                void tick(AccessibilityNodeInfo n){
                    time+=200;flow.advance(java.util.Collections.singletonList(n),false,true,false,false,
                        frame,false,density,top,time,this);
                }
            }
            AccessibilityNodeInfo saved=anchor("查看已保存的原图 ›",left+Math.round(72*density),top+Math.round(645*density),density);
            AccessibilityNodeInfo cancel=anchor("取消",left+w/2,top+Math.round(697*density),density);
            AccessibilityNodeInfo heading=anchor("转发给",left+Math.round(41*density),top+Math.round(283*density),density);
            AccessibilityNodeInfo sheet=row("",saved,cancel,heading);
            Phone p=new Phone();
            for(int i=0;i<16;i++)p.tick(sheet);
            if(p.scrolls!=1 || p.taps!=2 || p.flow.choseRelay() || !p.flow.expectsApps())
                throw new AssertionError("unbounded scroll or premature receipt");
            p.step(ExportChecks.apps());p.expected("relay");
            Phone noHeading=new Phone();AccessibilityNodeInfo partial=row("",saved,cancel);
            for(int i=0;i<9;i++)noHeading.tick(partial);
            if(noHeading.taps!=1)throw new AssertionError("footer-only sheet missed");
            Phone inertLabel=new Phone();
            AccessibilityNodeInfo inert=row("",saved,cancel,heading,row("更多打开方式"));
            for(int i=0;i<32;i++)inertLabel.tick(inert);
            if(inertLabel.scrolls!=1 || inertLabel.taps!=2)throw new AssertionError("inert menu label blocked recovery");
            inertLabel.expected("open-with","open-with-touch");
            Phone conflict=new Phone();
            AccessibilityNodeInfo wrong=row("",saved,cancel,heading,anchor("用其他应用打开图片",endX,actionY,density));
            for(int i=0;i<14;i++)conflict.tick(wrong);
            if(conflict.taps!=0)throw new AssertionError("tapped a different named application");
            Phone interrupted=new Phone();for(int i=0;i<4;i++)interrupted.tick(sheet);
            for(int i=0;i<6;i++)interrupted.tick(row("移除"));
            if(interrupted.taps>0)throw new AssertionError("tapped a contact dialog");
            Phone labelsAppear=new Phone();
            for(int i=0;i<4;i++)labelsAppear.tick(sheet);
            labelsAppear.tick(row("",saved,cancel,heading,anchor("用 AI 文件快传打开",endX,actionY,density)));
            if(labelsAppear.taps!=0)throw new AssertionError("ignored the freshly exposed shortcut");
            labelsAppear.expected("direct-relay");
            Phone withoutSaved=new Phone();
            AccessibilityNodeInfo toolsOnly=row("",heading,cancel,anchor("保存图片",left+Math.round(34*density),
                    top+Math.round(575*density),density));
            for(int i=0;i<9;i++)withoutSaved.tick(toolsOnly);
            if(withoutSaved.taps!=1)throw new AssertionError("image tools without saved-original link missed");
            heading.bounds.set(left,top,left+w,top+h);
            Phone other=new Phone();
            for(int i=0;i<12;i++)other.tick(sheet);
            if(other.scrolls+other.taps!=0)throw new AssertionError("unrecognised layout received a gesture");
        }
    }
    static void galleryPeerLabels(){
        AccessibilityNodeInfo first=row("用 AI 文件快"),second=row("传打开");
        first.bounds.set(473,900,574,924);second.bounds.set(485,925,565,949);
        AccessibilityNodeInfo sheet=row("",row("转发给"),row("保存图片"),first,second);
        ExportChecks phone=new ExportChecks(true);phone.step(sheet);phone.expected("direct-relay");
        second.bounds.set(550,925,650,949);ExportChecks other=new ExportChecks(true);
        other.step(sheet);
        if(other.clicks.contains("direct-relay"))throw new AssertionError("joined text from different cells");
    }
    static void sheetBehindHiddenHistory(){
        AccessibilityNodeInfo history=row("");history.visible=false;
        for(int i=0;i<480;i++){AccessibilityNodeInfo item=row("");item.visible=false;history.children.add(item);}
        AccessibilityNodeInfo root=row("",history,row("转发给",tile("更多打开方式",620,910),row("查看已保存的原图")));
        root.visible=false;
        ExportChecks phone=new ExportChecks(true);
        phone.step(root);phone.expected("open-with");
        phone.step(ExportChecks.apps());phone.expected("open-with","relay");
    }
    static void honorQqFirstRow(){
        ExportChecks phone=new ExportChecks(true);
        AccessibilityNodeInfo target=tile("AI 文件快传",100,896);
        AccessibilityNodeInfo friend=tile("发送给好友",230,896);
        AccessibilityNodeInfo email=tile("通过邮件发送",359,896);
        AccessibilityNodeInfo sheet=row("",target,friend,email);
        phone.frame.set(30,765,620,1260);
        if(phone.flow.useVisibleQqPhotoApp(sheet,phone.frame,1.6f,0,phone))
            throw new AssertionError("picked from an unrelated window before the QQ request");
        phone.qq(row("分享至",row("QQ好友"),row("其他应用打开")));
        if(!phone.flow.seekingQqPhotoApp())throw new AssertionError("did not arm shortcut after opening QQ share");
        if(phone.flow.isShareGrid(sheet,phone.frame,1.6f))throw new AssertionError("fixture did not reproduce partial sheet");
        sheet.children.remove(email);
        if(phone.flow.useVisibleQqPhotoApp(sheet,phone.frame,1.6f,201,phone))throw new AssertionError("missing peer accepted");
        sheet.children.add(email);email.windowId++;
        if(phone.flow.useVisibleQqPhotoApp(sheet,phone.frame,1.6f,202,phone))throw new AssertionError("mixed windows accepted");
        email.windowId--;email.bounds.top+=70;email.bounds.bottom+=70;
        if(phone.flow.useVisibleQqPhotoApp(sheet,phone.frame,1.6f,203,phone))throw new AssertionError("mixed rows accepted");
        email.bounds.top-=70;email.bounds.bottom-=70;
        sheet.children.add(row("仅此一次"));
        if(phone.flow.useVisibleQqPhotoApp(sheet,phone.frame,1.6f,204,phone))throw new AssertionError("bypassed confirmation");
        sheet.children.remove(sheet.children.size()-1);
        if(!phone.flow.useVisibleQqPhotoApp(sheet,phone.frame,1.6f,205,phone) || !phone.flow.choseRelay())
            throw new AssertionError("did not click the first ready frame");
        phone.flow.useVisibleQqPhotoApp(sheet,phone.frame,1.6f,250,phone);
        phone.expected("open-with","grid-relay");
    }
    public static void main(String[] args){
        honorQqFirstRow();sheetBehindHiddenHistory();savedGalleryFooter();galleryPeerLabels();
        wholeSheetDescribesSeparateRows();chooserExpandsBeforePaging();splitGalleryLabelsAndMore();galleryOverflowWithNoCaption();fiveActionsWithMissingFinalTile();contactAndPartialSheet();recordedGalleryAndFileMenu();mergedWechatRow();sharedQqOverflow();wechatVisibleActions();qqCloudFileAndDeck();
        sparseFinalPage();nativePhotoSheet();longPresentation();
        gallery(true);gallery(false);wechatMusicImage();honorPages();sharedPreviewRoutes();
        System.out.println("PASS WeChat photo more and QQ share row, opaque WeChat image, settings stop, sparse Honor final page, WeChat native photo sheet, long QQ slide deck and bounded retry");
    }
}
