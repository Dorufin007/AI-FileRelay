package io.filerelay.ai;

import android.accessibilityservice.*;
import android.app.*;
import android.content.*;
import android.content.pm.*;
import android.graphics.*;
import android.os.*;
import android.view.accessibility.*;
import android.widget.Toast;
import java.util.*;

final class ConversationTransfer {
    private enum Phase { IDLE, SOURCE, LAUNCH, CHAT, EXPORT, CAPTURE, RETURN, SELECT, CONFIRM, VERIFY, TARGET }
    private final PlusService svc;
    private final TransferPanel panel;
    private final Handler clock = new Handler(Looper.getMainLooper());
    private final RelayStore store;
    private static final long CHOOSE_TIME=12*60*1000L;
    private final SharedPreferences handoff;
    private String chatNotice="";
    private Phase phase = Phase.IDLE;
    private String aiPkg="", chat="", picker="", lastScreen="", lastClass="", hostClass="", lastAction="";
    private int target=-1, generation;
    private long until, lastAt, plusAt;
    private boolean manualSource;
    private long startedAt, probeUntil, backAtAi;
    private String idleHost="",plusHost="",menuHost="",directOrigin="";
    private long directOriginUntil;
    private boolean menuDirty=true,cachedMenu;
    private long lastMenuScan;
    private boolean idleContentChanged=true,entryVisible;
    private RelayStore.Entry attachment;
    private FileExport export;
    private PhotoTrace photoLog;
    private final PresentationWatch presentations;
    private EntryTrace sourceTrace,overlayTrace;
    private String entryEventHost="";
    private int entryEventWindow=-1;
    private long fastEntryUntil;
    private boolean tracingEntryFront;
    private boolean entryPhase(){return phase==Phase.IDLE || phase==Phase.SOURCE || phase==Phase.LAUNCH || phase==Phase.CHAT;}
    private String entryHost(AccessibilityNodeInfo active){
        return EntryWindows.entryForeground(svc,active,lastScreen,entryEventHost,entryEventWindow);
    }
    private EntryTrace overlayTrace(){
        if(overlayTrace==null)overlayTrace=new EntryTrace(svc,EntryTrace.OVERLAY,"聊天浮窗");
        return overlayTrace;
    }
    private static String hostLabel(String pkg){
        int ai=PlusService.ai(pkg);
        return ai>=0?Routing.NAMES[ai]:PlusService.QQ.equals(pkg)?"QQ":PlusService.WECHAT.equals(pkg)?"微信":
                pkg.isEmpty()?"待识别":"其他应用";
    }
    private void panelWindowChanged(){
        if(detached)return;
        if(overlayTrace!=null && entryPhase())overlayTrace.state(panel.windowStatus());
        schedule(0);
    }
    private void noteEntryEvent(String host,int id){
        if(id<0 || host.equals(entryEventHost) && id==entryEventWindow)return;
        entryEventHost=host;entryEventWindow=id;
        if(!entryPhase() || !PlusService.isChat(host) && PlusService.ai(host)<0)return;
        fastEntryUntil=now()+1500;
        overlayTrace().add("收到"+hostLabel(host)+"窗口事件 · 窗口 "+id);
        schedule(0);
    }
    private void endPhotoLog(String reason,boolean failed){
        if(photoLog!=null){photoLog.end(reason,failed);photoLog=null;}
    }
    private final WechatPhotoWindow photoReader=new WechatPhotoWindow();
    private final FileExport.ToolbarPosition qqToolbar=new FileExport.ToolbarPosition();
    private boolean collecting,groupReceipt;
    private final LinkedHashMap<String,RelayStore.Entry> chosen=new LinkedHashMap<>();
    private final ArrayDeque<RelayStore.Entry> remaining=new ArrayDeque<>();
    private int groupTotal;
    private String exportId,expectedName="",clickedName="";
    private long clickedNameAt,lastPlusTry;
    private int plusAttempts;
    private long plusSearchAt;
    private boolean closedComposerKeyboard;
    private boolean retriedClick, retriedRow, pickerReopened, reportedFailure;
    private long aiReturnSince,pickedAt;

    private boolean receiptClaimed, detached, reopenedDeepMenu, inspectedDraft, hadDraft;
    private long pickerRequestAt;
    private int chosenPickerWindow=-1;
    private String draftId="";
    private int previewWindow=-1,choiceWindow=-1;
    private int viewerWindow=-1, lastAppWindow=-1;
    private boolean confirmingDiscard, choosingKind;
    private int observedWindow=-1;
    private long observedAt, chatWindowEventAt=-1;
    private FileExport.Kind observedKind=FileExport.Kind.UNKNOWN;
    private boolean dismissedModel, refreshedFolder, sawCurrentDraft;
    private int priorNamed=-1, priorRemovals=-1;
    private FileExport.Kind clickedKind=FileExport.Kind.UNKNOWN;
    private String viewerHost="";
    private FileExport.Kind viewerKind=FileExport.Kind.UNKNOWN;
    private boolean rootChosen, sawChat, restoredChoice;
    private long scheduledAt = Long.MAX_VALUE;
    private final Runnable tickTask=()->{scheduledAt=Long.MAX_VALUE;tick();};
    ConversationTransfer(PlusService svc) { this.svc=svc; store=new RelayStore(svc); panel=new TransferPanel(svc,this::panelWindowChanged);
        presentations=new PresentationWatch(svc);handoff=PlusService.handoff(svc); }
    private long now(){return SystemClock.elapsedRealtime();}
    private void toast(String s){Toast.makeText(svc,s,Toast.LENGTH_LONG).show();}
    private void step(Phase p,long ms){
        if(android.util.Log.isLoggable("FileRelayFlow",android.util.Log.DEBUG)) android.util.Log.d("FileRelayFlow",phase+" -> "+p);
        if(phase==Phase.EXPORT && p!=Phase.EXPORT){
            endPhotoLog("已退出选取流程",false);presentations.leaveExport();
        }
        if(phase==Phase.EXPORT || p==Phase.EXPORT)photoReader.clear();
        entryVisible=false;phase=p;startedAt=now();until=startedAt+ms;lastAction="";lastAt=0;retriedClick=false;
        if(attachment!=null &&
                (p==Phase.RETURN || p==Phase.SELECT || p==Phase.CONFIRM || p==Phase.VERIFY))saveReturn(p);
        if(p!=Phase.SOURCE && p!=Phase.LAUNCH && p!=Phase.CHAT && p!=Phase.EXPORT) panel.hide();
        schedule(0);}
    void refresh(){idleContentChanged=true;schedule(0);}
    private void schedule(long ms) {
        if(detached)return;
        long when=SystemClock.uptimeMillis()+ms;
        if(when>=scheduledAt)return;
        clock.removeCallbacks(tickTask);
        scheduledAt=when;
        clock.postAtTime(tickTask,when);
    }
    void detach(){
        if(overlayTrace!=null)overlayTrace.add("无障碍服务连接结束");
        endPhotoLog("服务连接中断",true);
        photoReader.clear();
        detached=true;generation++;panel.hide();clock.removeCallbacksAndMessages(null);scheduledAt=Long.MAX_VALUE;
    }
    void close(){close(true);}
    private void close(boolean clearSelection){
        endPhotoLog("选取流程结束",false);
        photoReader.clear();
        boolean discard=attachment!=null && clearSelection;
        choosingKind=false;confirmingDiscard=false;observedWindow=-1;chatWindowEventAt=-1;
        collecting=false;groupReceipt=false;groupTotal=0;chosen.clear();remaining.clear();
        directOrigin="";menuHost="";menuDirty=true;idleHost="";idleContentChanged=true;entryVisible=false;handoff.edit().clear().apply();chatNotice="";generation++;phase=Phase.IDLE;aiPkg="";chat="";picker="";target=-1;attachment=null;rootChosen=false;sawChat=false;restoredChoice=false;
        clickedKind=FileExport.Kind.UNKNOWN;export=null;exportId=null;expectedName="";clickedName="";receiptClaimed=false;previewWindow=-1;plusAt=0;plusHost="";manualSource=false;panel.hide();clock.removeCallbacksAndMessages(null);scheduledAt=Long.MAX_VALUE;if(discard)ChatDocuments.publish(svc,null,"");}
    // Keep a draft per receiving app. Losing foreground or one picker request only
    // closes the active automation; the original app can resume its ordered tail.
    private SharedPreferences batch(String host){
        return svc.getSharedPreferences("attachment_batch_"+PlusService.ai(host),Context.MODE_PRIVATE);
    }
    private void saveBatch(Collection<String> ids,int total){
        if(ids.isEmpty() || PlusService.ai(aiPkg)<0)return;
        SharedPreferences.Editor edit=batch(aiPkg).edit();
        if(total==0)edit.clear();
        else{
            edit.putString("name_"+attachment.id,attachment.name);
            for(RelayStore.Entry item:remaining)edit.putString("name_"+item.id,item.name);
        }
        edit.putString("ids",String.join(",",ids)).putString("chat",chat)
                .putString("name",total>0?attachment.name:"").putInt("total",total)
                .putString("draft",total>0?draftId:"").putInt("before",priorNamed)
                .putBoolean("picked",total>0 && chosenPickerWindow>=0).putBoolean("failed",reportedFailure)
                .putLong("saved",System.currentTimeMillis()).apply();
    }
    private void forgetBatch(){
        if(PlusService.ai(aiPkg)>=0)batch(aiPkg).edit().clear().apply();
    }
    private void saveChoice() {
        if(collecting)saveBatch(chosen.keySet(),0);
        handoff.edit().clear().putString("ai",aiPkg).putString("chat",chat).putString("picker",picker)
            .putBoolean("collecting",collecting).putString("items",String.join(",",chosen.keySet()))
            .putLong("expires",System.currentTimeMillis()+CHOOSE_TIME).apply();
    }
    private void saveReturn(Phase next){
        List<String> tail=new ArrayList<>();
        for(RelayStore.Entry e:remaining)tail.add(e.id);
        if(groupTotal>0){
            List<String> ids=new ArrayList<>();ids.add(attachment.id);ids.addAll(tail);
            saveBatch(ids,groupTotal);
        }
        handoff.edit().clear().putString("ai",aiPkg).putString("chat",chat).putString("picker",picker)
                .putLong("expires",System.currentTimeMillis()+CHOOSE_TIME)
                .putString("groupPhase",next.name()).putInt("total",groupTotal).putString("item",attachment.id)
                .putString("draft",draftId).putString("tail",String.join(",",tail))
                .putInt("priorNamed",priorNamed).putInt("priorRemovals",priorRemovals).putBoolean("reopened",pickerReopened)
                .putInt("pickedWindow",chosenPickerWindow).putBoolean("failed",reportedFailure).putLong("asked",pickerRequestAt).apply();
    }
    private boolean restoreReturn(){
        String status=handoff.getString("groupPhase","");
        if(status.isEmpty())return false;
        attachment=store.get(handoff.getString("item",""));
        groupTotal=handoff.getInt("total",0);draftId=handoff.getString("draft","");
        String tail=handoff.getString("tail","");
        boolean valid=groupTotal>=0 && groupTotal<=RelayStore.MAX_COUNT && attachment!=null && !draftId.isEmpty();
        if(!tail.isEmpty())for(String id:tail.split(",")){
            RelayStore.Entry e=store.get(id);
            if(e==null){valid=false;break;}
            remaining.add(e);
        }
        if(!valid){resetEntry();toast("有附件已失效，可在原 AI 继续其余附件");return true;}
        reportedFailure=handoff.getBoolean("failed",false);
        priorNamed=handoff.getInt("priorNamed",-1);priorRemovals=handoff.getInt("priorRemovals",-1);
        pickerReopened=handoff.getBoolean("reopened",false);
        chosenPickerWindow=handoff.getInt("pickedWindow",-1);
        if(status.equals("CONFIRM") || status.equals("VERIFY")){
            rootChosen=true;pickedAt=now();
            step(Phase.CONFIRM,45000);
        }else if(status.equals("SELECT") && !picker.isEmpty()){
            step(Phase.SELECT,45000);
        }else{
            // Reuse the issued draft URI; the AI may be opening it during reconnection.
            pickerRequestAt=handoff.getLong("asked",0);
            step(Phase.RETURN,75000);
        }
        return true;
    }
    void reconnect() {
        overlayTrace().add("无障碍服务已连接");
        probeUntil=now()+10000;
        String a=handoff.getString("ai",""), c=handoff.getString("chat","");
        long remaining=handoff.getLong("expires",0)-System.currentTimeMillis();
        if(PlusService.ai(a)>=0 && PlusService.isChat(c) && remaining>0 && remaining<=CHOOSE_TIME) {
            aiPkg=a;chat=c;picker=handoff.getString("picker","");restoredChoice=true;
            if(restoreReturn()){refresh();return;}
            collecting=handoff.getBoolean("collecting",false);
            if(collecting){
                String ids=handoff.getString("items","");
                if(!ids.isEmpty())for(String id:ids.split(",")){
                    RelayStore.Entry e=store.get(id);
                    if(e==null){toast("有一项附件已失效");continue;}
                    chosen.put(id,e);
                }
            }
            String request=handoff.getString("request","");
            long requestTime=handoff.getLong("requestUntil",0)-System.currentTimeMillis();
            boolean oldUndecided=handoff.getBoolean("awaitingKind",false) &&
                    !handoff.getBoolean("armed",false) && !handoff.getBoolean("claimed",false);
            if(oldUndecided){saveChoice();step(Phase.LAUNCH,remaining);}
            else if(!request.isEmpty() && requestTime>0 && requestTime<=120000){
                exportId=request;expectedName=handoff.getString("expected","");export=new FileExport(handoff.getBoolean("photo",false));
                if(PlusService.QQ.equals(chat) && !export.photo){export.confirmDocument();export.reuseToolbar(qqToolbar);}
                groupReceipt=handoff.getBoolean("groupReceipt",false);
                receiptClaimed=handoff.getBoolean("claimed",false);
                if(handoff.getBoolean("armed",false) || receiptClaimed)export.resumeReceipt();
                step(Phase.EXPORT,requestTime);
            }else step(Phase.LAUNCH,remaining);
            PlusService.selectionNote(svc,"已恢复刚才的"+chatName()+"选择");
        } else handoff.edit().clear().apply();
        refresh();
    }
    private String chatName(){return PlusService.WECHAT.equals(chat)?"微信":"QQ";}
    private void resetEntry(){close(groupTotal==0);refresh();}
    private void fail(String why){
        if(groupTotal>0 && attachment!=null){
            int index=groupTotal-remaining.size();
            batch(aiPkg).edit().putString("reason",why).apply();
            why="第 "+index+"/"+groupTotal+" 项（"+attachment.name+"）未完成。"+why+" 待添加的 "+(remaining.size()+1)+" 项已保留。";
        }
        PlusService.selectionNote(svc,why);resetEntry();toast(why);
    }
    private boolean pendingPanel(String host){
        SharedPreferences saved=batch(host);
        String list=saved.getString("ids","");
        if(list.isEmpty())return false;
        if(System.currentTimeMillis()-saved.getLong("saved",0)>RelayStore.WEEK){
            saved.edit().clear().apply();return false;
        }
        int count=list.split(",").length, total=saved.getInt("total",0);
        String key="paused-"+host+list+total+confirmingDiscard;
        String message=total==0?"已选 "+count+" 项":("第 "+(total-count+1)+"/"+total+" 项待添加 · "+saved.getString("name",""));
        String[] actions=confirmingDiscard?new String[]{"保留","确认放弃"}:
                total==0?new String[]{"继续选择","完成（"+count+"）","放弃这组"}:
                new String[]{"重试本项","跳过本项"};
        panel.show(key,confirmingDiscard?"放弃这 "+count+" 项？":message,actions,i->{
            AccessibilityNodeInfo active=svc.getRootInActiveWindow();
            if(phase!=Phase.IDLE || !origin(EntryWindows.foreground(svc,active,lastScreen),active) ||
                    !list.equals(saved.getString("ids","")))return;
            if(confirmingDiscard){
                confirmingDiscard=false;if(i==1)forgetBatch();refresh();return;
            }
            if(total==0 && i==actions.length-1){confirmingDiscard=true;refresh();return;}
            restoreBatch(host,saved,list,total,i==1,active);
        });
        return true;
    }
    private void restoreBatch(String host,SharedPreferences saved,String list,int total,boolean secondAction,AccessibilityNodeInfo active){
        String source=saved.getString("chat","");
        List<RelayStore.Entry> entries=new ArrayList<>();
        String[] ids=list.split(",");
        for(String id:ids){
            RelayStore.Entry item=store.get(id);
            if(item!=null)entries.add(item);
            else if(total>0)recordSkipped(saved,id,saved.getString("name_"+id,"已失效的附件"),"附件已失效");
        }
        if(entries.size()!=ids.length)toast((ids.length-entries.size())+" 项已失效");
        if(entries.isEmpty() || !PlusService.isChat(source)){
            if(total>0 && entries.isEmpty()){groupTotal=total;finishBatch();return;}
            saved.edit().clear().apply();refresh();return;
        }
        close(false);aiPkg=host;chat=source;sawChat=true;
        if(total==0){
            collecting=true;for(RelayStore.Entry entry:entries)chosen.put(entry.id,entry);
            saveChoice();
            if(secondAction)finishGroup();else openChatImmediately();
            return;
        }
        groupTotal=total;
        attachment=entries.get(0);remaining.addAll(entries.subList(1,entries.size()));
        draftId=saved.getString("draft","");
        int before=saved.getInt("before",-1);
        boolean same=attachment.id.equals(ids[0]) && !saved.getBoolean("failed",false);
        boolean alreadyRead=same && readByOrigin();
        boolean checkChip=same && before>=0 && saved.getBoolean("picked",false);
        if(alreadyRead || checkChip && EntryWindows.draftState(EntryWindows.roots(svc,host,active),
                attachment.name,svc.getResources().getDisplayMetrics().density).named>before)completeGroupItem();
        else if(saved.getBoolean("skipped_"+attachment.id,false) || secondAction && attachment.id.equals(ids[0])){
            recordSkipped(saved,attachment.id,attachment.name,saved.getString("reason","本项未确认交回"));
            completeGroupItem();
        }else restartPicker();
    }
    private void recordSkipped(SharedPreferences saved,String id,String name,String reason){
        if(saved.getBoolean("skipped_"+id,false))return;
        String entry=name.replace('\n',' ')+" · "+reason;
        String list=saved.getString("skipNames","");
        saved.edit().putBoolean("skipped_"+id,true).putInt("skips",saved.getInt("skips",0)+1)
                .putString("skipNames",list.isEmpty()?entry:list+"\n"+entry).apply();
    }
    private void finishBatch(){
        SharedPreferences saved=batch(aiPkg);
        int skipped=saved.getInt("skips",0);
        String summary="已交回 "+(groupTotal-skipped)+"/"+groupTotal+" 项";
        if(skipped>0){
            summary+="，跳过 "+skipped+" 项\n"+saved.getString("skipNames","");
            svc.getSharedPreferences("batch_results",0).edit().putString(String.valueOf(PlusService.ai(aiPkg)),summary).apply();
        }
        if(skipped==0)toast(summary);
        PlusService.selectionNote(svc,summary);forgetBatch();close(false);refresh();
    }
    private boolean showBatchResult(String host){
        SharedPreferences results=svc.getSharedPreferences("batch_results",0);
        String key=String.valueOf(PlusService.ai(host));
        String summary=results.getString(key,"");
        if(summary.isEmpty())return false;
        panel.show("batch-result-"+host+summary,summary,new String[]{"知道了"},i->{
            results.edit().remove(key).apply();refresh();
        });
        return true;
    }
    private boolean launchOrigin(Context foreground,String host) {
        String entry=PlusService.GOOGLE_HOST.equals(host)?Routing.PACKAGES[1]:host;
        // Bringing back the launcher task normally restores its top Activity (the open document request).
        return launch(foreground,entry);
    }
    private boolean docs(String pkg) {
        if (!pkg.endsWith(".documentsui")) return false;
        try {return (svc.getPackageManager().getApplicationInfo(pkg,0).flags & (ApplicationInfo.FLAG_SYSTEM|ApplicationInfo.FLAG_UPDATED_SYSTEM_APP))!=0;}
        catch(PackageManager.NameNotFoundException ex){return false;}
    }
    void event(AccessibilityEvent e) {
        String pkg=e.getPackageName()==null?"":e.getPackageName().toString();
        int type=e.getEventType();
        if(phase==Phase.EXPORT && export!=null && export.photo && PlusService.WECHAT.equals(chat) && pkg.equals(chat) &&
                (type==AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED || type==AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED)){
            AccessibilityNodeInfo n=e.getSource();
            if(type==AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED){
                export.photoWindowChanged();
                if(photoLog!=null){
                    String cls=String.valueOf(e.getClassName());
                    String widget=cls.matches("[A-Za-z0-9_.$]{1,140}")?cls:"未提供";
                    photoLog.event("窗口事件 id="+e.getWindowId()+" 类="+widget+" 有事件控件="+(n!=null));
                }
            }
            if(n!=null)try{if(n.getWindowId()==e.getWindowId())photoReader.remember(n,now());}finally{n.recycle();}
        }
        if(phase!=Phase.IDLE && !aiPkg.isEmpty() && type==AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED &&
                PlusService.ai(pkg)>=0 && PlusService.ai(pkg)!=PlusService.ai(aiPkg) &&
                pkg.equals(EntryWindows.foreground(svc,svc.getRootInActiveWindow(),lastScreen))){
            resetEntry();return;
        }
        if(type==AccessibilityEvent.TYPE_VIEW_CLICKED && PlusService.ai(pkg)>=0 &&
                PlusService.ai(pkg)==PlusService.ai(aiPkg) && (phase==Phase.RETURN || phase==Phase.SELECT ||
                phase==Phase.CONFIRM || phase==Phase.VERIFY)){
            CharSequence text=e.getText().size()==1?e.getText().get(0):e.getContentDescription();
            if(AttachmentControls.named(e.getSource(),"发送","发送消息","Send","Send message") ||
                    AttachmentControls.equalsLabel(text,"发送","发送消息","Send","Send message")){
                close(false);refresh();return;
            }
        }
        if(phase==Phase.EXPORT && export!=null &&
                (type==AccessibilityEvent.TYPE_VIEW_CLICKED || type==AccessibilityEvent.TYPE_VIEW_SELECTED)){
            CharSequence label=e.getText().size()==1?e.getText().get(0):e.getContentDescription();
            export.resolverEvent(e.getWindowId(),pkg,e.getSource(),label,now());
        }
        if(phase==Phase.IDLE && PlusService.isChat(pkg) && type==AccessibilityEvent.TYPE_VIEW_CLICKED){
            String name=AttachmentControls.clickedDocument(e.getText(),e.getContentDescription());
            if(name.isEmpty()){
                AccessibilityNodeInfo hit=e.getSource();
                try{
                    name=AttachmentControls.sourceName(hit,Integer.MAX_VALUE,new int[]{24});
                    if(name.isEmpty())name=AttachmentControls.fileCardAncestor(hit,svc.getResources().getDisplayMetrics().density);
                }finally{if(hit!=null)hit.recycle();}
            }
            presentations.card(pkg,e.getWindowId(),name);
        }
        if(pkg.equals(chat) && type==AccessibilityEvent.TYPE_VIEW_CLICKED && (phase==Phase.CHAT || phase==Phase.EXPORT)){
            AccessibilityNodeInfo source=e.getSource();
            String name=AttachmentControls.sourceName(source,Integer.MAX_VALUE,new int[]{40});
            if(name.isEmpty())name=AttachmentControls.clickedDocument(e.getText(),e.getContentDescription());
            if(name.isEmpty() && phase==Phase.CHAT && PlusService.QQ.equals(pkg))
                name=AttachmentControls.fileCardAncestor(source,svc.getResources().getDisplayMetrics().density);
            boolean fetching=phase==Phase.EXPORT && export!=null && export.preparingOriginal();
            boolean left=AttachmentControls.named(source,"返回") || AttachmentControls.equalsLabel(e.getContentDescription(),"返回") ||
                    !fetching && (AttachmentControls.actionLabel(e.getContentDescription(),"下载文件","下载原文件") ||
                    AttachmentControls.named(source,"下载","重新下载","下载文件","下载原文件"));
            if(phase==Phase.CHAT){
                if(left || !name.isEmpty()){observedWindow=-1;choosingKind=false;}
                if(!left)presentations.card(pkg,e.getWindowId(),name);
                clickedName=left?"":name;
                clickedKind=left?FileExport.Kind.UNKNOWN:!name.isEmpty()?FileExport.Kind.DOCUMENT:
                        AttachmentControls.named(source,"图片","查看图片","查看大图","照片","Image","Photo") ||
                        AttachmentControls.actionLabel(e.getContentDescription(),"图片","查看图片","照片")
                                ?FileExport.Kind.PHOTO:FileExport.Kind.UNKNOWN;
                clickedNameAt=now();
            } else if(left || !name.isEmpty() && (isFileCardClick(source) ||
                    (export.stage()==FileExport.Stage.PREVIEW && !expectedName.isEmpty() && !AttachmentControls.agrees(expectedName,name)))){
                abandonFile("已离开刚才的文件，请重新选择");return;
            }
        }
        if(type==AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED && PlusService.isChat(pkg)){
            String cls=String.valueOf(e.getClassName());
            boolean ppt=PresentationWatch.readerClass(cls) || PresentationWatch.ppt(e.getContentDescription());
            if(!ppt)for(CharSequence text:e.getText())if(PresentationWatch.ppt(text)){ppt=true;break;}
            presentations.windowEvent(pkg,e.getWindowId(),cls,ppt);
            // WeChat also reports LauncherUI while its photo action sheet is animating in.
            // Read the foreground sheet before deciding that the user returned to chat.
            if(pkg.equals(chat) && cls.startsWith(pkg+".")){
                boolean chatWindow=FileExport.wechatChatOrSettings(cls);
                chatWindowEventAt=chatWindow && phase==Phase.EXPORT?now():-1;
                if(chatWindow)observedWindow=-1;
            }
            FileExport.Kind kind=FileExport.windowKind(cls,e.getContentDescription());
            if(kind==FileExport.Kind.UNKNOWN)for(CharSequence label:e.getText()){
                kind=FileExport.windowKind(cls,label);
                if(kind!=FileExport.Kind.UNKNOWN)break;
            }
            if(kind!=FileExport.Kind.UNKNOWN){
                viewerHost=pkg;viewerWindow=e.getWindowId();viewerKind=kind;
            }else if(cls.startsWith(pkg+".") && !cls.toLowerCase(Locale.ROOT).contains("dialog")){
                viewerHost="";viewerWindow=-1;viewerKind=FileExport.Kind.UNKNOWN;
            }
        }
        if(PlusService.isChat(pkg)){
            idleContentChanged=true;
            if(type==AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED && !pkg.equals(chat) &&
                    (phase==Phase.SOURCE || phase==Phase.CHAT || phase==Phase.LAUNCH || phase==Phase.EXPORT))
                panel.hide();
        }
        if(PlusService.ai(pkg)>=0 || type==AccessibilityEvent.TYPE_WINDOWS_CHANGED)menuDirty=true;
        if(type==AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED && !pkg.isEmpty() && EntryWindows.appWindowEvent(svc,e.getWindowId(),pkg) && (!pkg.equals(svc.getPackageName()) || String.valueOf(e.getClassName()).startsWith(pkg+"."))) {
            lastScreen=pkg;lastAppWindow=e.getWindowId();lastClass=String.valueOf(e.getClassName());
            noteEntryEvent(pkg,e.getWindowId());
            if(PlusService.GOOGLE_HOST.equals(pkg) && lastClass.startsWith("com.google.")) hostClass=lastClass;
        }
        if(entryPhase() && (type==AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED || type==AccessibilityEvent.TYPE_VIEW_FOCUSED) &&
                (PlusService.isChat(pkg) || PlusService.ai(pkg)>=0) &&
                (entryEventWindow!=e.getWindowId() || !entryEventHost.equals(pkg)) &&
                EntryWindows.currentAppEvent(svc,e.getWindowId()))noteEntryEvent(pkg,e.getWindowId());
        if(phase==Phase.IDLE && PlusService.ai(pkg)>=0 && type!=AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED &&
                (type==AccessibilityEvent.TYPE_VIEW_FOCUSED || type==AccessibilityEvent.TYPE_VIEW_CLICKED) &&
                EntryWindows.appWindowEvent(svc,e.getWindowId(),pkg))lastScreen=pkg;
        if(type==AccessibilityEvent.TYPE_VIEW_CLICKED && PlusService.ai(pkg)>=0 &&
                (phase==Phase.IDLE || phase==Phase.SOURCE || phase==Phase.VERIFY || PlusService.ai(pkg)!=PlusService.ai(aiPkg))) {
            AccessibilityNodeInfo src=e.getSource();
            CharSequence label=e.getText().size()==1 ? e.getText().get(0) : null;
            if(AttachmentControls.plus(src,e.getContentDescription(),label) || (Routing.PACKAGES[0].equals(pkg) && EntryWindows.unnamedComposerClick(svc,src))) {
                plusAt=now();plusHost=pkg;
                if(phase==Phase.SOURCE && aiPkg.equals(pkg) && AttachmentControls.plus(src,e.getContentDescription(),label))panel.expandSources();
            }
        }
        boolean windowChange=type==AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED || type==AccessibilityEvent.TYPE_WINDOWS_CHANGED;
        if(windowChange)panel.windowsChanged();
        if(windowChange || type==AccessibilityEvent.TYPE_VIEW_FOCUSED)probeUntil=now()+4500;
        if(phase!=Phase.IDLE || PlusService.ai(pkg)>=0 || PlusService.isChat(pkg) ||
           type==AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED || type==AccessibilityEvent.TYPE_WINDOWS_CHANGED) schedule(windowChange || type==AccessibilityEvent.TYPE_VIEW_FOCUSED || type==AccessibilityEvent.TYPE_VIEW_CLICKED ? 0 : 28);
    }
    private String pkg(AccessibilityNodeInfo root){return root==null?"":String.valueOf(root.getPackageName());}
    private boolean launch(String pkg) {
        return launch(svc,pkg);
    }
    private boolean launch(Context context,String pkg) {
        Intent i=context.getPackageManager().getLaunchIntentForPackage(pkg);
        if(i==null)return false;
        i.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {context.startActivity(i);return true;}catch(RuntimeException ex){return false;}
    }
    private void tick() {
        if(phase==Phase.EXPORT && !receiptClaimed && export!=null && export.photo && PlusService.WECHAT.equals(chat) &&
                (export.checkPhotoDeadline(now()) || now()-startedAt>=9500 || !export.stopReason.isEmpty())){
            String why=export.stopReason.isEmpty()?export.stage().hint+"未完成，已停止本项":export.stopReason;
            recordMenuWait(why);abandonFile(why);return;
        }
        if(phase!=Phase.IDLE && phase!=Phase.SOURCE && now()>until) {
            if(phase==Phase.VERIFY){if(groupTotal>0)fail("本次附件未收到回执，已停止添加后续项");else{close(false);refresh();}return;}
            if(phase==Phase.EXPORT){
                String why=export.status(now());
                abandonFile(why.contains("工具栏")?"当前文件工具栏未能展开":"这次未收到原文件，可重新选择");
            }
            else if(phase==Phase.RETURN || phase==Phase.SELECT || phase==Phase.CONFIRM)
                fail("未能在原对话的文件选择器中完成添加。");
            else if(phase==Phase.CAPTURE) captureProblem("系统未交回聊天画面，可点截取重试。");
            else if(phase==Phase.LAUNCH) fail("打开聊天应用超时，可从「聊天附件」重试。");
            else resetEntry();
            return;
        }
        if(phase==Phase.IDLE && !svc.getSystemService(PowerManager.class).isInteractive()){
            entryVisible=false;idleHost="";panel.hide();return;
        }
        AccessibilityNodeInfo root=svc.getRootInActiveWindow();
        String pkg=entryPhase()?entryHost(root):EntryWindows.foreground(svc,root,lastScreen);
        int frontId=root==null?-1:root.getWindowId();
        presentations.foreground(pkg,frontId);
        boolean cloneChooser=(phase==Phase.SOURCE || phase==Phase.LAUNCH || phase==Phase.CHAT || phase==Phase.IDLE && PlusService.ai(pkg)>=0)
                && accountChooserVisible();
        if(sourceTrace!=null){
            if(sourceTrace.age()>30000)sourceTrace=null;
            else sourceTrace.window((cloneChooser?"分身选择框":PlusService.ai(pkg)>=0?"AI 窗口":
                    PlusService.isChat(pkg)?(pkg.equals(PlusService.WECHAT)?"微信窗口":"QQ 窗口"):
                    pkg.isEmpty()?"未读到前台":"其他窗口")+" · 活动窗口 "+frontId);
        }
        boolean watchEntry=entryPhase() && (PlusService.ai(pkg)>=0 || phase==Phase.LAUNCH || phase==Phase.CHAT);
        if(watchEntry || tracingEntryFront){
            overlayTrace().window("前台 "+hostLabel(pkg)+" · 活动根 "+frontId+" · "+phase.name()+
                    (cloneChooser?" · 分身选择框":""));
        }
        tracingEntryFront=watchEntry;
        if(cloneChooser){
            panel.hide();entryVisible=false;
            schedule(300);return;
        }
        if(PlusService.ai(pkg)>=0)ChatPicker.onAiForeground(pkg);
        if(phase!=Phase.IDLE){
            schedule(entryPhase() && now()<fastEntryUntil?80:phase==Phase.CHAT || phase==Phase.SOURCE ? 500 : 180);
            if(PlusService.isChat(pkg) && !chat.isEmpty() && !chat.equals(pkg)){
                if(phase==Phase.EXPORT)resetEntry();
                else panel.hide();
                return;
            }
            if(!aiPkg.isEmpty() && PlusService.ai(pkg)>=0 && PlusService.ai(pkg)!=PlusService.ai(aiPkg)){
                // Another AI can open the very same DocumentsUI package. Drop our request
                // as soon as that host takes the foreground, before inspecting any picker.
                resetEntry();
                return;
            }
        }
        if(phase==Phase.IDLE) {
            schedule(now()<fastEntryUntil?80:now()<probeUntil?180:550);
            boolean changed=!pkg.equals(idleHost);
            if(changed){
                confirmingDiscard=false;
                entryVisible=false;
                if(PlusService.isChat(pkg) && PlusService.ai(idleHost)>=0 && idleHost.equals(aiPkg)){
                    directOrigin=aiPkg;directOriginUntil=now()+CHOOSE_TIME;
                }else directOrigin="";
            }
            idleHost=pkg;
            if(PlusService.ai(pkg)>=0) {
                if(!recognizedAi(pkg,root)){
                    aiPkg="";entryVisible=false;panel.hide();return;
                }
                boolean recent=recentPlus(pkg);
                aiPkg=pkg;
                schedule(650);
                if(pendingPanel(pkg))return;
                if(!recent && showBatchResult(pkg))return;
                boolean shown=panel.show("ai-entry-"+pkg,new String[]{"聊天附件"},i->openSources(pkg,true));
                boolean first=shown && !entryVisible;
                entryVisible=shown;
                String name=Routing.NAMES[PlusService.ai(pkg)];
                PlusService.note(svc,shown ? "已显示 "+name+" 的「聊天附件」" : "已识别 "+name+"，等待挂上按钮");
                if(Routing.PACKAGES[0].equals(pkg))overlayTrace().state("ChatGPT 入口 · "+panel.windowStatus());
                if(!shown){schedule(now()<fastEntryUntil?80:350);return;}
                if(first && !recent){menuDirty=true;schedule(32);return;}
                if(recent || aiMenu(pkg,root)) openSources(pkg,recent);
            } else if(PlusService.isChat(pkg)){
                boolean pending=presentations.pending(pkg);
                if(pending)schedule(presentations.nextCheck());
                boolean inspect=changed || idleContentChanged || now()<probeUntil || pending;
                boolean reader=lastScreen.equals(pkg) && (root==null || lastAppWindow==frontId) && AttachmentControls.previewName(lastClass);
                String evidence=presentations.evidence(pkg,root,inspect);
                if(evidence.isEmpty() && !inspect)return;
                if(evidence.isEmpty() && !reader && (presentations.stillOnCard(pkg,frontId) || !AttachmentControls.hasFileTitle(root))){
                    panel.hide();idleContentChanged=false;return;
                }
                boolean attached=panel.show("quick"+pkg,new String[]{"发给 AI"}, i->{
                    chat=pkg;
                    if(PlusService.multiTarget(svc)){aiPkg="";step(Phase.TARGET,30000);}
                    else if(!directOrigin.isEmpty() && now()<directOriginUntil){
                        aiPkg=directOrigin;target=-1;saveChoice();beginExport(false);
                    }else toast("请先从要接收文件的 AI 对话点「聊天附件」");
                });
                if(!evidence.isEmpty() || pending)presentations.shown(pkg,frontId,
                        evidence.isEmpty()?(reader?"文件预览窗口":"预览标题"):evidence,attached);
            } else panel.hide();
            idleContentChanged=false;
            return;
        }
        switch(phase) {
        case SOURCE:
            if(!origin(pkg,root)){
                if(pkg.isEmpty() && now()-startedAt<1500) return;
                resetEntry();return;
            }
            if(!manualSource && now()-plusAt>3500 && !EntryWindows.hasSourceMenu(EntryWindows.roots(svc,pkg,root))) {
                close();schedule(100);return;
            }
            sourcePanel(); break;
        case TARGET:
            if(!pkg.equals(chat)){resetEntry();return;}
            panel.show("targets", new String[]{"ChatGPT","Gemini","DeepSeek","取消"}, i->{
                if(i==3){resetEntry();return;} target=i;beginExport(false);
            });break;
        case LAUNCH:
            if(pkg.equals(chat)) {
                sawChat=true;chatNotice="";
                step(Phase.CHAT,CHOOSE_TIME);
                showChatPanel("",pkg,root);
                rememberChatBounds(root);
            } else if(restoredChoice && origin(pkg,root)){
                resumeEntry();
            } else if(origin(pkg,root) && now()-startedAt>1800) {
                // startActivity already accepted this selection. A stale AI window is
                // common underneath the clone chooser and cannot authorize a new launch.
                showChatPanel("等待"+chatName()+"打开");
            } else if(inTransit(pkg,root)) {
                showChatPanel("选好"+chatName()+"后打开会话");
            } else panel.hide();
            break;
        case CHAT:
            if(pkg.equals(chat)) {
                if(lastChatBounds.isEmpty() || chatOrientation!=svc.getResources().getConfiguration().orientation)rememberChatBounds(root);
                sawChat=true;
                showChatPanel("",pkg,root);
            } else if(sawChat && origin(pkg,root)) {
                // The AI can briefly regain focus underneath the system's two-WeChat chooser.
                // Keep the request until a new source is explicitly chosen.
                resumeEntry();
            } else if(inTransit(pkg,root)) {
                showChatPanel("选好"+chatName()+"后打开会话");
            } else panel.hide();
            break;
        case EXPORT:
            if(receiptClaimed){panel.hide();break;}
            if(export.seekingQqPhotoApp() && useVisibleQqPhotoApp(root)){showExport();break;}
            AccessibilityWindowInfo chooser=coveringResolver(pkg);
            if(chooser!=null){
                AccessibilityNodeInfo sheet=chooser.getRoot();
                if(sheet!=null){
                    chooser.getBoundsInScreen(exportBounds);
                    export.advance(Collections.singletonList(sheet),true,false,false,false,exportBounds,false,
                            svc.getResources().getDisplayMetrics().density,statusBarBottom(),now(),exportPress);
                    showExport();break;
                }
            }
            if(target<0 && !aiPkg.isEmpty() && origin(pkg,root)) {
                // The resolver can expose its underlying AI task for a frame before delivery.
                if(backAtAi==0)backAtAi=now();
                if(now()-backAtAi>2500){resetEntry();return;}
                if(collecting && !chosen.isEmpty()){panel.hide();return;}
                resumeEntry();
                return;
            }
            backAtAi=0;
            boolean resolver = isResolver(pkg) || systemOpenWith(pkg,root) || shareGridWindow(pkg,root);
            if(pkg.equals(chat) || resolver) {
                AccessibilityWindowInfo window=pkg.equals(chat)?sourceWindow(root):EntryWindows.exportWindow(svc,pkg,root);
                if(PlusService.WECHAT.equals(pkg) && export.photo && !resolver)
                    window=photoWindow(photoReader.eventOwner(svc,window,export.photoMenuWindow(),now()),root);
                AccessibilityNodeInfo top=window==null?null:window.getRoot();
                if(top==null && root!=null && pkg.equals(pkg(root)) && (window==null || root.getWindowId()==window.getId()))top=root;
                if(top==null && window==null){
                    if(photoLog!=null)photoLog.window("未取得前台微信窗口");
                    showExport();break;
                }
                Rect bounds=new Rect();
                if(window!=null)window.getBoundsInScreen(bounds);
                if(bounds.isEmpty() && top!=null)top.getBoundsInScreen(bounds);
                if(!resolver && export.photo && PlusService.WECHAT.equals(pkg) && window!=null)
                    top=photoReader.read(svc,window,top,bounds,svc.getResources().getDisplayMetrics().density,now());
                if(!resolver && pkg.equals(chat) && export.stage()==FileExport.Stage.PREVIEW)
                    bounds=readerBounds(window,top,bounds);
                if(!resolver && export.photo && PlusService.WECHAT.equals(pkg)){
                    boolean owner=window!=null && (window.isActive() || window.isFocused()) &&
                            (top==null || pkg.equals(pkg(top)));
                    export.photoOwner(window==null?-1:window.getId(),owner);
                    if(export.stage()==FileExport.Stage.PREVIEW)clipGalleryNavigation(bounds,window);
                    if(photoLog!=null)photoLog.window("取窗 id="+(window==null?-1:window.getId())+" 前台="+owner+
                            " 范围="+bounds.toShortString()+" 根="+(top!=null)+photoReader.diagnostic());
                }else if(!resolver && export.photo && export.stage()==FileExport.Stage.PREVIEW && Build.VERSION.SDK_INT>=30){
                    // A gallery can draw behind the three-button navigation bar. Its toolbar sits above it.
                    try{
                        android.view.WindowMetrics m=svc.getSystemService(android.view.WindowManager.class).getCurrentWindowMetrics();
                        int nav=m.getWindowInsets().getInsets(android.view.WindowInsets.Type.navigationBars()).bottom;
                        if(nav>0)bounds.bottom=Math.min(bounds.bottom,m.getBounds().bottom-nav);
                    }catch(RuntimeException ignored){}
                }
                exportBounds.set(bounds);
                // A menu or resolver gets a different accessibility window and can repeat
                // the PDF title. Compare document identities only in the preview itself.
                if(!resolver && top!=null && !export.photo && export.stage()==FileExport.Stage.PREVIEW){
                    String title=previewName(top);
                    if(!title.isEmpty() && FileExport.actionSheet(top))title="";
                    boolean sameWindow=top.getWindowId()==previewWindow;
                    if(!title.isEmpty() && !expectedName.isEmpty() && !AttachmentControls.agrees(expectedName,title)){
                        abandonFile("当前文件名与所选文件不同，请重新选择");return;
                    }
                    if((sameWindow && (!expectedName.isEmpty() || now()-startedAt<=2500)) || AttachmentControls.agrees(expectedName,title))
                        expectedName=AttachmentControls.stronger(expectedName,title);
                }
                if(!resolver && top!=null && chatWindowEventAt>=0 && !export.choseRelay() &&
                        export.stage()==FileExport.Stage.PREVIEW){
                    if(!FileExport.canContinueFromMenu(top)){
                        if(now()-chatWindowEventAt<700){showExport();break;}
                        if(FileExport.chatSurface(top)){
                            abandonFile("已返回微信会话，可继续选择附件");return;
                        }
                    }
                    chatWindowEventAt=-1;
                }
                boolean wx=PlusService.WECHAT.equals(pkg);
                if(export.photo && wx && top!=null && viewerHost.equals(chat) && viewerWindow==top.getWindowId() &&
                        viewerKind==FileExport.Kind.PHOTO)export.knownGallery=true;
                export.expectTitle(expectedName);
                export.advance(top==null ? Collections.emptyList() : Collections.singletonList(top),
                    resolver,wx,PlusService.QQ.equals(pkg),(!export.photo && top!=null && top.getWindowId()==previewWindow) || pkg.equals(lastScreen) && AttachmentControls.previewName(lastClass) ||
                    !expectedName.isEmpty() && top!=null && top.getWindowId()==previewWindow,bounds,
                    !resolver && EntryWindows.keyboardAbove(svc,window),svc.getResources().getDisplayMetrics().density,
                    statusBarBottom(),now(),exportPress);
                if(export.preparingOriginal() && until<startedAt+120000){
                    until=startedAt+120000;
                    if(target<0)handoff.edit().putLong("requestUntil",System.currentTimeMillis()+Math.max(0,until-now())).apply();
                }
                if(export.leftDocument()){abandonFile("已返回聊天，请对当前文件重新选择");return;}
                showExport();
            } else if(!pkg.isEmpty() && !inTransit(pkg,root) && !pkg.equals(svc.getPackageName())){
                if(export.awaitingApps(now()) && systemPackage(pkg)){showExport();break;}
                abandonFile("已离开文件窗口，请重新选择");
            } else panel.hide();
            break;
        case RETURN:
            if(docs(pkg) && !pickerExpected()) {
                // A picker opened outside this request must never consume the pending item.
                panel.hide();
                if(now()-startedAt>5000)resetEntry();
                return;
            }
            if(docs(pkg) && (picker.isEmpty() || pkg.equals(picker))) {
                picker=pkg;step(Phase.SELECT,45000);chooseDocument(pickerRoot(root));
            } else if(origin(pkg,root)) {
                if(readByOrigin()){
                    step(Phase.VERIFY,15000);verifyReceipt(pkg,root);return;
                }
                openReturnPicker(pkg,root);
            } else if(pkg.equals(chat) || svc.getPackageName().equals(pkg)) {
                panel.show("return-retry","已收到文件，正在返回原对话",new String[]{"返回原对话","取消"},true,i->{
                    if(i==0)launchOrigin(svc,aiPkg); else resetEntry();
                });
            } else if(!pkg.isEmpty() && !inTransit(pkg,root) && now()-startedAt>5000)resetEntry();
            else panel.hide();
            break;
        case SELECT:
            if(pkg.equals(picker)) {
                aiReturnSince=0;
                panel.show("select-document","正在选取刚才的附件",new String[]{"取消"},true,i->resetEntry());
                chooseDocument(pickerRoot(root));
            } else if(origin(pkg,root)){
                if(readByOrigin() || Routing.PACKAGES[2].equals(pkg) && !hadDraft &&
                        DeepSeekComposer.hasDraft(EntryWindows.roots(svc,pkg,root),attachment.name)){
                    step(Phase.VERIFY,15000);verifyReceipt(pkg,root);return;
                }
                nextEntry();
                // The AI may show through for a frame while DocumentsUI creates its next window.
                if(aiReturnSince==0)aiReturnSince=now();
                if(now()-aiReturnSince>1800 && !pickerReopened){
                    pickerReopened=true;restartPicker();
                }
            } else if(!pkg.isEmpty() && !inTransit(pkg,root)) resetEntry();
            else panel.hide();
            break;
        case CONFIRM:
            if(origin(pkg,root)){
                step(Phase.VERIFY,15000);verifyReceipt(pkg,root);return;
            }
            if(pkg.equals(picker)) {
                AccessibilityNodeInfo doc=pickerRoot(root);
                if(doc==null || (doc.getWindowId()!=chosenPickerWindow && documentRow(doc)==null)){panel.hide();break;}
                panel.show("confirm-document","正在确认所选附件",new String[]{"取消"},true,i->resetEntry());
                AccessibilityNodeInfo ok=AttachmentControls.action(doc,"Open","打开","Done","完成","确定","选择");
                if(ok!=null && ok.isEnabled())click(ok,"confirm");
                else if(!retriedRow && now()-pickedAt>1700 && inCurrentFolder(doc)){
                    AccessibilityNodeInfo row=documentRow(doc);
                    if(row!=null && !row.isSelected() && !row.isChecked()){
                        retriedRow=true;tapNode(row);
                    }
                }
            } else panel.hide();
            break;
        case VERIFY:
            if(origin(pkg,root))verifyReceipt(pkg,root);
            else if(pkg.equals(picker) && now()-startedAt<1400 && pickerRoot(root)!=null &&
                    pickerRoot(root).getWindowId()==chosenPickerWindow){
                // A transient AI window between picker frames is not a completed hand-off.
                step(Phase.CONFIRM,45000);
            } else {close(false);refresh();}
            break;
        default: break;
        }
    }
    private boolean pickerExpected(){
        return pickerRequestAt>0 && now()-pickerRequestAt<=12000;
    }
    private boolean readByOrigin(){
        SharedPreferences read=svc.getSharedPreferences("last_ai_read",0);
        return !draftId.isEmpty() && draftId.equals(read.getString("id","")) &&
                PlusService.ai(aiPkg)==PlusService.ai(read.getString("caller",""));
    }
    private void groupProgress(String action){
        String hint=action+" · 第 "+(groupTotal-remaining.size())+"/"+groupTotal+" 项";
        panel.show("return-picker-group-"+hint,hint,new String[]{"取消"},true,i->resetEntry());
    }
    private void nextEntry(){
        if(groupTotal>0){groupProgress("正在添加");return;}
        String host=aiPkg;
        panel.show("next-entry-"+host,new String[]{"聊天附件"},i->{
            close(false);openSources(host,true);
        });
    }
    private void verifyReceipt(String pkg,AccessibilityNodeInfo root){
        String ai=Routing.NAMES[PlusService.ai(aiPkg)];
        boolean opened=readByOrigin();
        if(groupTotal==0 && !reportedFailure && !recentPlus(pkg))nextEntry();
        List<AccessibilityNodeInfo> roots=EntryWindows.roots(svc,pkg,root);
        EntryWindows.DraftState draft=EntryWindows.draftState(roots,attachment.name,svc.getResources().getDisplayMetrics().density);
        boolean added=draft.named>Math.max(0,priorNamed) || priorRemovals>=0 && draft.remove>priorRemovals;
        if(added || opened || draft.busy)sawCurrentDraft=true;
        boolean error=draft.failed && (added || draft.named>0);
        for(AccessibilityNodeInfo window:roots){
            if(AttachmentControls.indexed(window,"无法上传此文件","无法上传文件","文件上传失败","附件上传失败","添加附件失败","File upload failed","Couldn't upload this file","Can't upload this file")!=null ||
                    AttachmentControls.find(window,"无法上传此文件","无法上传文件","文件上传失败","附件上传失败","添加附件失败","File upload failed","Couldn't upload this file","Can't upload this file")!=null){error=true;break;}
        }
        // Only retry a visibly empty, settled editor. A client may defer reading an existing chip.
        if(!error && !reportedFailure && !sawCurrentDraft && !pickerReopened && chosenPickerWindow>=0 && draft.empty() &&
                now()-startedAt>=4500 && !EntryWindows.hasSourceMenu(roots)){
            pickerReopened=true;restartPicker();return;
        }
        if(error && !reportedFailure){
            reportedFailure=true;
            if(groupTotal>0){saveReturn(Phase.VERIFY);fail("原 AI 报告附件上传失败");return;}
            until=now()+45000;saveReturn(Phase.VERIFY);
        }
        String state=opened?ai+" 已请求读取附件":("尚未观察到 "+ai+" 读取附件");
        PlusService.selectionNote(svc,reportedFailure ? state+" · 上传失败" : state);
        if(reportedFailure){
            if(groupTotal>0){fail("原 AI 报告附件上传失败");return;}
            panel.show("upload-error-"+opened,opened?"AI 已请求读取，上传失败":"上传失败，尚未观察到读取",new String[]{"重新附加","取消"},i->{
                if(i==0){reportedFailure=false;restartPicker();}else{close(false);refresh();}
            });
        }else if(groupTotal>0){
            // DocumentsUI has returned the chosen row to the original app. A few clients
            // defer reading until send; wait for the picker transition to settle in that case.
            boolean returned=chosenPickerWindow>=0 && added && !draft.busy;
            if(opened || returned){
                completeGroupItem();
            }else groupProgress("等待接收");
        }else if(recentPlus(pkg)){
            String host=aiPkg;close(false);openSources(host,true);
        }else{
            nextEntry();
        }
    }
    private void completeGroupItem(){
        if(remaining.isEmpty()){
            finishBatch();
        }else{
            attachment=remaining.removeFirst();pickerReopened=false;restartPicker();
        }
    }
    void onDocumentRead(String id){
        if(id.equals(draftId) && (phase==Phase.RETURN || phase==Phase.SELECT || phase==Phase.CONFIRM || phase==Phase.VERIFY))refresh();
    }
    private void restartPicker(){
        reportedFailure=false;
        if(groupTotal>0)batch(aiPkg).edit().remove("reason").apply();
        rootChosen=false;retriedRow=false;plusAttempts=0;lastPlusTry=0;plusSearchAt=0;closedComposerKeyboard=false;aiReturnSince=0;chosenPickerWindow=-1;
        reopenedDeepMenu=false;inspectedDraft=false;hadDraft=false;priorNamed=-1;priorRemovals=-1;pickerRequestAt=0;dismissedModel=false;refreshedFolder=false;sawCurrentDraft=false;
        draftId=ChatDocuments.publish(svc,attachment,aiPkg);step(Phase.RETURN,75000);refresh();
    }
    private boolean aiMenu(String host,AccessibilityNodeInfo active){
        long time=now();
        if(host.equals(menuHost) && time-lastMenuScan<(menuDirty?130:3000))return cachedMenu;
        menuHost=host;lastMenuScan=time;menuDirty=false;
        cachedMenu=EntryWindows.hasSourceMenu(EntryWindows.roots(svc,host,active));
        return cachedMenu;
    }
    private boolean recognizedAi(String pkg,AccessibilityNodeInfo root){
        return !PlusService.GOOGLE_HOST.equals(pkg) || EntryWindows.hostedGemini(svc,hostClass,root);
    }
    private boolean recentPlus(String pkg){
        return pkg.equals(plusHost) && plusAt>0 && now()-plusAt<3000;
    }
    private boolean origin(String pkg,AccessibilityNodeInfo root){
        if(aiPkg.isEmpty())return false;
        if(PlusService.GOOGLE_HOST.equals(pkg))
            return PlusService.ai(aiPkg)==1 && (EntryWindows.hostedGemini(svc,hostClass,root) ||
                    (phase==Phase.RETURN && EntryWindows.hasSourceMenu(EntryWindows.roots(svc,pkg,root))));
        return pkg.equals(aiPkg) || (PlusService.ai(aiPkg)==1 && Routing.PACKAGES[1].equals(pkg));
    }
    private void resumeEntry(){
        if(collecting && !chosen.isEmpty()){
            String done="完成（"+chosen.size()+"）";
            panel.show("resume-chosen-"+aiPkg+done,"已选 "+chosen.size()+" 项",new String[]{done,"继续选择"},i->{
                AccessibilityNodeInfo root=svc.getRootInActiveWindow();
                if(!origin(EntryWindows.foreground(svc,root,lastScreen),root))return;
                if(i==0)finishGroup();else openChatImmediately();
            });
            return;
        }
        String host=aiPkg;
        panel.show("resume-entry-"+host,new String[]{"聊天附件"},i->{close();openSources(host,true);});
    }
    private void openSources(String host,boolean manual) {
        aiPkg=host; manualSource=manual; plusAt=now();
        step(Phase.SOURCE,0);panel.expandSources();sourcePanel();
    }
    private void sourcePanel(){
        boolean shown=panel.show("sources",new String[]{"微信","QQ"}, i->{
            if(phase!=Phase.SOURCE)return;
            AccessibilityNodeInfo active=svc.getRootInActiveWindow();
            if(!origin(entryHost(active),active) || accountChooserVisible()){refresh();return;}
            selectSource(i);
        });
        PlusService.note(svc,shown ? "已显示「微信 / QQ」两项" : "已识别来源菜单，系统未显示两项");
    }
    private void selectSource(int index){
        ChatPicker.endWaiting();
        menuHost="";
        chat=index==0?PlusService.WECHAT:PlusService.QQ;
        clickedKind=FileExport.Kind.UNKNOWN;clickedName="";clickedNameAt=0;
        sawChat=false;chatNotice="";observedWindow=-1;chatWindowEventAt=-1;confirmingDiscard=false;
        lastChatBounds.setEmpty();choosingKind=false;collecting=PlusService.multiSelect(svc);chosen.clear();
        target=-1;openChatImmediately();
    }
    private void openChatImmediately() {
        restoredChoice=false;
        String label=chat.equals(PlusService.WECHAT)?"微信":"QQ";
        chatNotice="";
        step(Phase.LAUNCH,CHOOSE_TIME);
        saveChoice();
        panel.hide();
        sourceTrace=new EntryTrace(svc,EntryTrace.LAUNCH,"打开"+label);
        fastEntryUntil=now()+1500;
        overlayTrace().add("已选择"+label+" · 等待来源窗口");
        sourceTrace.add("悬浮窗选择来源 · 发起启动请求 1 次");
        if(!launch(chat)) {
            sourceTrace.add("系统未接受启动请求");
            if(collecting && !chosen.isEmpty())resetEntry();
            else{handoff.edit().clear().apply();openSources(aiPkg,true);}
            toast("系统未能打开"+label+"，请确认手机上已安装。");
        } else {
            sourceTrace.add("系统已接受启动请求");
            PlusService.note(svc,"已请求打开"+label);
        }
    }
    private boolean accountChooserVisible(){
        for(AccessibilityWindowInfo w:svc.getWindows()){
            if(w.getType()!=AccessibilityWindowInfo.TYPE_APPLICATION && w.getType()!=AccessibilityWindowInfo.TYPE_SYSTEM)continue;
            Rect area=new Rect();w.getBoundsInScreen(area);
            if(area.height()<120*svc.getResources().getDisplayMetrics().density)continue;
            AccessibilityNodeInfo r=w.getRoot();
            // Do not find an old clone chooser underneath an opaque foreground app.
            if(r==null){if(w.isFocused() || w.isActive())return false;continue;}
            String owner=pkg(r);
            if(PlusService.isChat(owner) || PlusService.ai(owner)>=0 || owner.equals(svc.getPackageName()))return false;
            if(!"android".equals(owner) && !systemPackage(owner))return false;
            return AttachmentControls.action(r,"使用以下方式打开","Open with")!=null &&
                    AttachmentControls.action(r,"微信","QQ","QQ2","微信分身","QQ分身","WeChat")!=null &&
                    AttachmentControls.action(r,"仅此一次","Just once","始终","Always")==null;
        }
        return false;
    }
    private boolean inTransit(String pkg,AccessibilityNodeInfo root) {
        if(PlusService.isChat(pkg))return false;
        if(pkg.isEmpty() || pkg.equals(aiPkg) || "android".equals(pkg) ||
            "com.android.systemui".equals(pkg) || isResolver(pkg))return true;
        // OEMs can host the dual-app picker in their own package. Only display our
        // controls here. Account selection stays with the user.
        return root!=null && AttachmentControls.indexed(root,"使用以下方式打开","Open with")!=null &&
            AttachmentControls.indexed(root,chatName())!=null;
    }
    private void showChatPanel(String transition) {
        AccessibilityNodeInfo active=svc.getRootInActiveWindow();
        showChatPanel(transition,entryHost(active),active);
    }
    private void showChatPanel(String transition,String front,AccessibilityNodeInfo active){
        String owner=chat;
        if(PlusService.isChat(front) && !owner.equals(front)){panel.hide();return;}
        if(phase==Phase.LAUNCH || !owner.equals(front)){
            if(front.isEmpty() || !origin(front,active) && inTransit(front,active)){panel.hide();return;}
            if(collecting && !chosen.isEmpty()){panel.hide();return;}
            String message=transition.isEmpty()?"正在打开"+chatName():transition;
            boolean stalled=phase==Phase.LAUNCH && now()-startedAt>=6000 && origin(front,active);
            String[] actions=stalled?new String[]{"重试打开"+chatName(),"取消"}:new String[]{"取消"};
            panel.show("launch-"+owner+"-"+message+stalled,message,actions,phase==Phase.LAUNCH && !stalled,i->{
                if(!owner.equals(chat) || phase!=Phase.LAUNCH && phase!=Phase.CHAT)return;
                if(stalled && i==0){
                    AccessibilityNodeInfo current=svc.getRootInActiveWindow();
                    if(phase==Phase.LAUNCH && !accountChooserVisible() &&
                            origin(EntryWindows.foreground(svc,current,lastScreen),current))openChatImmediately();
                    return;
                }
                String host=aiPkg;resetEntry();if(!host.isEmpty())launchOrigin(svc,host);
            });
            return;
        }
        if(confirmingDiscard && collecting && !chosen.isEmpty()){
            panel.show("discard-"+owner+"-"+chosen.size(),"放弃已选的 "+chosen.size()+" 项？",new String[]{"继续选择","确认放弃"},i->{
                if(phase!=Phase.CHAT || !owner.equals(chat) || !confirmingDiscard)return;
                confirmingDiscard=false;
                if(i==0)showChatPanel("");else leaveSelection();
            });
            return;
        }
        String hint=chatNotice.isEmpty()?transition:chatNotice;
        if(choosingKind){
            int window=EntryWindows.chatWindowId(svc,owner,active,lastScreen);
            if(choiceWindow>=0 && window>=0 && window!=choiceWindow){choosingKind=false;showChatPanel("");return;}
            panel.show("choose-kind-"+owner,"这个预览未提供类型",new String[]{"添加图片","添加文件","返回"},i->{
                if(phase!=Phase.CHAT || !owner.equals(chat))return;
                choosingKind=false;
                if(i==2){showChatPanel("");return;}
                AccessibilityNodeInfo root=svc.getRootInActiveWindow();
                if(!owner.equals(EntryWindows.foreground(svc,root,lastScreen))){refresh();return;}
                startExport(i==0?FileExport.Kind.PHOTO:FileExport.Kind.DOCUMENT);
            });
            return;
        }
        String done="完成（"+chosen.size()+"）";
        String[] actions=collecting ? new String[]{"添加附件","截取当前画面",done,"取消选择"}
                : new String[]{"添加附件","截取当前画面","取消选择"};
        if(collecting && hint.isEmpty())hint=chosen.isEmpty()?"多选附件":"已选 "+chosen.size()+" 项";
        String caption=hint.isEmpty()?chatName()+"附件":chatName()+" · "+hint;
        boolean attached=panel.show("chat-actions-"+owner+"-"+caption+collecting+done,caption,actions,i->{
            if(phase!=Phase.CHAT || !owner.equals(chat))return;
            AccessibilityNodeInfo foreground=svc.getRootInActiveWindow();
            if(!owner.equals(entryHost(foreground)) || accountChooserVisible()){refresh();return;}
            if(i==0){
                chatNotice="";
                FileExport.Kind kind=attachmentKind();
                if(kind==FileExport.Kind.UNKNOWN){
                    choosingKind=true;choiceWindow=EntryWindows.chatWindowId(svc,owner,foreground,lastScreen);
                    showChatPanel("");
                }
                else startExport(kind);
            }else if(i==1)capture();
            else if(collecting && i==2)finishGroup();
            else if(collecting && !chosen.isEmpty()){confirmingDiscard=true;showChatPanel("");}
            else leaveSelection();
        });
        if(presentations.pending(owner)){
            schedule(presentations.nextCheck());
            String proof=presentations.evidence(owner,active,true);
            if(proof.isEmpty() && lastScreen.equals(owner) && active!=null && lastAppWindow==active.getWindowId()
                    && AttachmentControls.previewName(lastClass))proof="文件预览窗口";
            if(!proof.isEmpty())presentations.shown(owner,active.getWindowId(),proof,attached);
        }
        overlayTrace().state(chatName()+"选取面板 · "+panel.windowStatus());
        if(!attached)schedule(now()<fastEntryUntil?80:350);
        String state=transition.isEmpty()?"已识别"+chatName():"正在切换至"+chatName();
        PlusService.selectionNote(svc,!attached ? state+" · 系统未挂上按钮" :
            !chatNotice.isEmpty()?chatNotice : state+" · 已挂上选取按钮");
    }
    private void leaveSelection(){
        String host=target<0?aiPkg:"";
        if(collecting)forgetBatch();
        resetEntry();
        if(!host.isEmpty() && !launchOrigin(svc,host))toast("请切回刚才的 AI 对话");
    }
    private void cancelCurrent(){
        if(!collecting){leaveSelection();return;}
        boolean closeSheet=false;
        if(phase==Phase.EXPORT && export!=null){
            AccessibilityNodeInfo root=svc.getRootInActiveWindow();
            String owner=EntryWindows.foreground(svc,root,lastScreen);
            closeSheet=coveringResolver(owner)!=null || systemOpenWith(owner,root) ||
                    chat.equals(owner) && FileExport.canContinueFromMenu(sourceRoot());
        }
        generation++;
        abandonFile(chosen.isEmpty()?"已取消本项":"已取消本项，保留 "+chosen.size()+" 项");
        if(closeSheet)svc.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK);
    }
    private void captureProblem(String message) {
        chatNotice=message;
        step(Phase.CHAT,CHOOSE_TIME);
        showChatPanel("");
        PlusService.selectionNote(svc,message);
    }
    private void openReturnPicker(String pkg,AccessibilityNodeInfo active) {
        List<AccessibilityNodeInfo> roots=EntryWindows.roots(svc,pkg,active);
        boolean deep=Routing.PACKAGES[2].equals(pkg);
        boolean gpt=Routing.PACKAGES[0].equals(pkg);
        if(priorNamed<0){
            EntryWindows.DraftState old=EntryWindows.draftState(roots,attachment.name,svc.getResources().getDisplayMetrics().density);
            if(old.editor){priorNamed=old.named;priorRemovals=old.remove;}
        }
        if(gpt && (plusAttempts>0 || dismissedModel) && EntryWindows.modelSheet(roots)){
            if(!dismissedModel){
                dismissedModel=true;plusAttempts=0;
                svc.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK);
                lastPlusTry=now();
            }
            if(now()-lastPlusTry>3200){fail("未能退出模型设置，已保留刚才的附件");return;}
            panel.show("return-picker-model","正在退出模型设置",new String[]{"取消"},true,i->resetEntry());
            return;
        }
        if(deep){
            boolean visible=DeepSeekComposer.hasDraft(roots,attachment.name);
            if(!inspectedDraft){
                hadDraft=visible;inspectedDraft=true;
            }else if(!hadDraft && visible && pickerRequestAt>0){
                step(Phase.VERIFY,15000);verifyReceipt(pkg,active);return;
            }
        }
        AccessibilityNodeInfo local=deep ? EntryWindows.deepSeekLocal(roots) : null;
        if(deep && local==null && lastAction.startsWith("return-file-"))
            local=EntryWindows.action(roots,"本地文件","Local file","Local files");
        AccessibilityNodeInfo uploadStep=gpt && lastAction.startsWith("return-file-") ?
                EntryWindows.action(roots,AttachmentControls.UPLOAD) : null;
        boolean menu=local!=null || uploadStep!=null || EntryWindows.hasSourceMenu(roots);
        AccessibilityNodeInfo file=uploadStep!=null?uploadStep:local;
        if(file==null && menu)file=EntryWindows.fileAction(roots);
        if(file==null && !deep && !gpt && lastAction.startsWith("return-file-"))
            file=EntryWindows.action(roots,AttachmentControls.UPLOAD);
        String hint;
        if(file!=null){
            boolean upload=AttachmentControls.named(file,AttachmentControls.UPLOAD);
            String stage=local!=null?"local":upload?"upload":"file";
            // Compose may expose only contentDescription for every button in the same window.
            // The next distinct step must be available even if the last one needed a retry.
            if(click(file,"return-"+stage+"-"+file.getWindowId()) && (local!=null || upload || !deep)){
                pickerRequestAt=now();
                handoff.edit().putLong("asked",pickerRequestAt).apply();
            }
            hint=local!=null?"正在打开本地文件":upload?"正在打开上传文件":"正在打开文件菜单";
        }else if(deep && !menu && lastAction.startsWith("return-local-") &&
                now()-lastAt>3500){
            // Some QQ returns close the local-file menu without opening DocumentsUI.
            // Retry once only if the empty DeepSeek composer is still on screen.
            if(EntryWindows.action(roots,"发消息或按住说话","发送消息或按住说话","Message or hold to talk")!=null &&
                    !DeepSeekComposer.hasDraft(roots,attachment.name)){
                if(reopenedDeepMenu){
                    if(groupTotal>0){fail("本地文件菜单未打开");return;}
                    panel.show("return-picker-deep-retry","本地文件未打开",new String[]{"重试","取消"},i->{
                        if(i==0)restartPicker();else resetEntry();
                    });
                    return;
                }
                reopenedDeepMenu=true;plusAttempts=0;lastAction="";lastAt=0;
            }
            hint="正在检查 DeepSeek 附件入口";
        }else if(dismissedModel && now()-lastPlusTry<450){return;
        }else if(!menu && !lastAction.startsWith("return-upload-") && !lastAction.startsWith("return-local-")){
            if(plusSearchAt==0)plusSearchAt=now();
            if(plusAttempts<2 && (plusAttempts==0 || now()-lastPlusTry>=1800)){
                float density=svc.getResources().getDisplayMetrics().density;
                for(AccessibilityNodeInfo root:roots){
                    Rect point=new Rect();
                    AccessibilityNodeInfo plus=null;
                    if(deep){
                        Rect frame=new Rect();root.getBoundsInScreen(frame);
                        if(frame.isEmpty())for(AccessibilityWindowInfo w:svc.getWindows()){
                            if(w.getId()==root.getWindowId() && w.getType()==AccessibilityWindowInfo.TYPE_APPLICATION){
                                w.getBoundsInScreen(frame);break;
                            }
                        }
                        plus=DeepSeekComposer.locate(root,frame,density,point);
                    }
                    if(plus==null && point.isEmpty()){
                        plus=AttachmentControls.action(root,"添加附件","打开附件菜单","添加照片和文件",
                            "添加文件和照片","添加文件或照片","添加文件和其他内容","更多附件","添加媒体和文件",
                            "Add files and photos","Add files or photos","Open upload menu","Add attachments","Add attachment",
                            "Add files and more","Add photos and files","Open attachment menu");
                        if(deep && plus!=null && !plus.isClickable() && !DeepSeekComposer.inLowerPart(plus,root))plus=null;
                    }
                    if(gpt && (plus==null || plusAttempts>0)){
                        Rect slot=new Rect();
                        AccessibilityNodeInfo neighbor=EntryWindows.chatGptToolbar(root,density,slot);
                        if(neighbor!=null || !slot.isEmpty()){plus=neighbor;point.set(slot);}
                    }
                    if(plus==null && point.isEmpty() && gpt){
                        for(String id:new String[]{"composer_plus_button","composer_attachment_button","attachment_menu_button","open_attachments_button"}){
                            plus=AttachmentControls.id(root,id);
                            if(plus!=null)break;
                        }
                        if(plus==null)plus=EntryWindows.keyboardPlus(svc,root,density);
                    }
                    if(plus==null && !deep && point.isEmpty()){
                        plus=EntryWindows.composerPlus(root,density);
                        if(plus==null){
                            AccessibilityNodeInfo symbol=AttachmentControls.action(root,"＋","+");
                            if(symbol!=null && DeepSeekComposer.inLowerPart(symbol,root) &&
                               (!Routing.PACKAGES[0].equals(pkg) || EntryWindows.insideComposerSymbol(root,symbol,density)))plus=symbol;
                        }
                    }
                    boolean activated;
                    if(plus!=null && !plus.isEditable())
                        activated=gpt ? activatePlus(plus,density) :
                                plusAttempts==0 ? click(plus,"return-plus") : tapNode(plus);
                    else if(!point.isEmpty())activated=tap(point.centerX(),point.centerY());
                    else continue;
                    if(activated){plusAttempts++;lastPlusTry=now();break;}
                }
            }
            long waiting=now()-plusSearchAt;
            if((plusAttempts==0 || dismissedModel) && waiting>=1900 && !closedComposerKeyboard &&
                    Routing.PACKAGES[0].equals(pkg) && EntryWindows.keyboardVisible(svc) &&
                    EntryWindows.action(roots,"与 ChatGPT 一起工作","询问 ChatGPT","Ask ChatGPT","Message ChatGPT")!=null){
                // On an opaque keyboard layout, dismiss the IME once and resolve the contracted composer afresh.
                closedComposerKeyboard=true;svc.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK);
            }
            if(plusAttempts>=2 && now()-lastPlusTry>3500 || plusAttempts==0 && waiting>9500){
                fail(groupTotal>0?"附件菜单未打开":"附件菜单未打开，原文件保留在最近文件中");return;
            }
            hint=plusAttempts>=2 || waiting>1800?"正在重试打开附件菜单":"正在打开附件菜单";
        }else hint=menu ? "正在定位文件入口" : "等待系统文件选择器";
        if(groupTotal>0){groupProgress(hint);return;}
        panel.show("return-picker-"+hint,hint,new String[]{"聊天附件","取消"},true,i->{
            if(i==0){String host=aiPkg;close(false);openSources(host,true);}
            else resetEntry();
        });
    }
    private int statusBarBottom() {
        if(Build.VERSION.SDK_INT>=30) try {
            android.view.WindowMetrics metrics=svc.getSystemService(android.view.WindowManager.class).getCurrentWindowMetrics();
            int top=metrics.getWindowInsets().getInsetsIgnoringVisibility(android.view.WindowInsets.Type.statusBars()).top;
            if(top>0)return metrics.getBounds().top+top;
        } catch(RuntimeException unavailable) { /* Some service contexts have no window insets. */ }
        int id=svc.getResources().getIdentifier("status_bar_height","dimen","android");
        return id==0?Math.round(24*svc.getResources().getDisplayMetrics().density):svc.getResources().getDimensionPixelSize(id);
    }
    private boolean useVisibleQqPhotoApp(AccessibilityNodeInfo active){
        float dp=svc.getResources().getDisplayMetrics().density;
        for(AccessibilityWindowInfo w:svc.getWindows()){
            if(w.getType()==AccessibilityWindowInfo.TYPE_ACCESSIBILITY_OVERLAY)continue;
            Rect frame=new Rect();w.getBoundsInScreen(frame);
            if(w.getType()==AccessibilityWindowInfo.TYPE_SYSTEM && frame.height()<120*dp)continue;
            if(w.getType()!=AccessibilityWindowInfo.TYPE_APPLICATION && w.getType()!=AccessibilityWindowInfo.TYPE_SYSTEM)return false;
            AccessibilityNodeInfo r=active!=null && active.getWindowId()==w.getId()?active:w.getRoot();
            if(r==null)continue;
            String owner=pkg(r);
            if(!(PlusService.QQ.equals(owner) || systemPackage(owner)))return false;
            exportBounds.set(frame);
            return export.useVisibleQqPhotoApp(r,frame,dp,now(),exportPress);
        }
        return false;
    }
    private AccessibilityWindowInfo coveringResolver(String foreground){
        // Some Honor sheets sit above QQ but report QQ as the focused application.
        for(AccessibilityWindowInfo w:svc.getWindows()){
            if(w.getType()!=AccessibilityWindowInfo.TYPE_APPLICATION && w.getType()!=AccessibilityWindowInfo.TYPE_SYSTEM)continue;
            Rect bounds=new Rect();w.getBoundsInScreen(bounds);
            if(bounds.height()<120*svc.getResources().getDisplayMetrics().density)continue;
            AccessibilityNodeInfo r=w.getRoot();
            if(r==null)return null;
            String owner=pkg(r);
            if(shareGridWindow(owner,r) || !owner.equals(foreground) &&
                    (isResolver(owner) && FileExport.resolverSheet(r) || systemOpenWith(owner,r)))return w;
            return null;
        }
        return null;
    }
    private boolean systemOpenWith(String pkg,AccessibilityNodeInfo root){
        if(root==null || pkg.isEmpty() || !pkg.equals(pkg(root)))return false;
        if(PlusService.isChat(pkg))return false; // The chat app can also host a resolver inside its own window.
        try {
            if((svc.getPackageManager().getApplicationInfo(pkg,0).flags &
                    (ApplicationInfo.FLAG_SYSTEM|ApplicationInfo.FLAG_UPDATED_SYSTEM_APP))==0)return false;
        } catch(PackageManager.NameNotFoundException e){return false;}
        return FileExport.resolverSheet(root);
    }
    private boolean shareGridWindow(String owner,AccessibilityNodeInfo node){
        if(export==null || !export.expectsApps() || node==null || !owner.equals(pkg(node)) || PlusService.isChat(owner))return false;
        if(!systemPackage(owner))return false;
        Rect frame=new Rect();node.getBoundsInScreen(frame);
        return export.isShareGrid(node,frame,svc.getResources().getDisplayMetrics().density) || FileExport.moreAppsSheet(node);
    }
    private boolean systemPackage(String owner){
        try{
            return (svc.getPackageManager().getApplicationInfo(owner,0).flags &
                    (ApplicationInfo.FLAG_SYSTEM | ApplicationInfo.FLAG_UPDATED_SYSTEM_APP))!=0;
        }catch(PackageManager.NameNotFoundException e){return false;}
    }
    private boolean isResolver(String pkg) {
        if ("android".equals(pkg) || "com.android.intentresolver".equals(pkg)) return true;
        if (!pkg.equals(lastScreen) || !lastClass.toLowerCase(Locale.ROOT).matches(".*(resolver|chooser|openwith|appselect).*")) return false;
        try {
            return (svc.getPackageManager().getApplicationInfo(pkg,0).flags &
                (ApplicationInfo.FLAG_SYSTEM | ApplicationInfo.FLAG_UPDATED_SYSTEM_APP))!=0;
        } catch(PackageManager.NameNotFoundException ex) { return false; }
    }
    private final Rect lastChatBounds=new Rect();
    private int chatDisplay=-1, chatOrientation;
    private void rememberChatBounds(AccessibilityNodeInfo active){
        if(active==null || !chat.equals(pkg(active)))return;
        Rect r=new Rect();active.getBoundsInScreen(r);
        float dp=svc.getResources().getDisplayMetrics().density;
        if(!FileExport.readerFrame(r,dp))return;
        for(AccessibilityWindowInfo w:svc.getWindows()){
            if(w.getId()!=active.getWindowId() || w.getType()!=AccessibilityWindowInfo.TYPE_APPLICATION)continue;
            Rect win=new Rect();w.getBoundsInScreen(win);
            if(!FileExport.readerFrame(win,dp))return;
            lastChatBounds.set(win);chatOrientation=svc.getResources().getConfiguration().orientation;
            chatDisplay=Build.VERSION.SDK_INT>=33?w.getDisplayId():0;
            return;
        }
    }
    private Rect readerBounds(AccessibilityWindowInfo window,AccessibilityNodeInfo top,Rect reported){
        Rect measured=EntryWindows.previewBounds(svc,chat,window,top,reported);
        if(FileExport.readerFrame(measured,svc.getResources().getDisplayMetrics().density) ||
                window==null || lastChatBounds.isEmpty() || chatOrientation!=svc.getResources().getConfiguration().orientation ||
                (Build.VERSION.SDK_INT>=33 && (window.getDisplayId()!=chatDisplay || window.isInPictureInPictureMode())) ||
                !measured.isEmpty() && !lastChatBounds.contains(measured))return measured;
        // A narrow native title strip is sufficient on its own. Only the embedded document
        // renderer / gallery can inherit a previous source window, never a chooser or dialog.
        boolean reader=PlusService.QQ.equals(chat) && !export.photo && (!expectedName.isEmpty() ||
                    AttachmentControls.previewName(lastClass) || top!=null && top.getWindowId()==previewWindow) || export.photo && chat.equals(viewerHost) && viewerKind==FileExport.Kind.PHOTO;
        if(!reader || !window.isActive() && !window.isFocused())return measured;
        for(AccessibilityWindowInfo w:svc.getWindows()){
            if(w.getType()!=AccessibilityWindowInfo.TYPE_APPLICATION || w.getId()==window.getId() ||
                    Build.VERSION.SDK_INT>=33 && w.getDisplayId()!=chatDisplay)continue;
            AccessibilityNodeInfo r=w.getRoot();
            if(r==null || !chat.equals(pkg(r)))return measured;
        }
        return new Rect(lastChatBounds);
    }
    private void clipGalleryNavigation(Rect frame,AccessibilityWindowInfo window){
        if(window==null || frame.isEmpty())return;
        for(AccessibilityWindowInfo bar:svc.getWindows()){
            if(bar.getType()!=AccessibilityWindowInfo.TYPE_SYSTEM || Build.VERSION.SDK_INT>=33 &&
                    bar.getDisplayId()!=window.getDisplayId())continue;
            if(!AttachmentControls.equalsLabel(bar.getTitle(),"NavigationBar","NavigationBar0","导航栏"))continue;
            Rect r=new Rect();bar.getBoundsInScreen(r);
            if(!r.isEmpty() && r.width()>=frame.width()*.9f && r.height()<85*svc.getResources().getDisplayMetrics().density &&
                    r.left<=frame.centerX() && r.right>=frame.centerX() && r.top>frame.centerY() && r.bottom>=frame.bottom){
                frame.bottom=Math.min(frame.bottom,r.top);return;
            }
        }
        if(Build.VERSION.SDK_INT>=30)try{
            android.view.Display display=svc.getSystemService(android.hardware.display.DisplayManager.class)
                    .getDisplay(Build.VERSION.SDK_INT>=33?window.getDisplayId():android.view.Display.DEFAULT_DISPLAY);
            if(display==null)return;
            Context visual=svc.createDisplayContext(display).createWindowContext(android.view.WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,null);
            android.view.WindowMetrics m=visual.getSystemService(android.view.WindowManager.class).getCurrentWindowMetrics();
            int nav=m.getWindowInsets().getInsets(android.view.WindowInsets.Type.navigationBars()).bottom;
            int limit=m.getBounds().bottom-nav;
            if(nav>0 && limit>frame.centerY())frame.bottom=Math.min(frame.bottom,limit);
        }catch(RuntimeException ignored){}
    }
    private final Rect exportBounds=new Rect();
    private final FileExport.Press exportPress = new FileExport.Press() {
        public boolean node(AccessibilityNodeInfo n,String key,boolean touch) {
            boolean result=clickExportControl(n,key,touch);
            if(photoLog!=null){
                Rect r=new Rect();n.getBoundsInScreen(r);
                photoLog.add("控件 "+key+" id="+n.getWindowId()+" 范围="+r.toShortString()+
                        " 补点="+touch+" 请求="+(result?"已受理":"未受理"));
            }
            return result;
        }
        private boolean clickExportControl(AccessibilityNodeInfo n,String key,boolean touch){
            if(!n.isVisibleToUser() || !n.isEnabled())return false;
            Rect visible=new Rect();n.getBoundsInScreen(visible);
            Rect frame=exportBounds;
            boolean namedTile=key.equals("direct-relay") || key.equals("open-with");
            if(visible.isEmpty() && !touch && (namedTile || key.equals("more") || key.equals("photo-menu"))){
                if(n.performAction(AccessibilityNodeInfo.ACTION_CLICK))return true;
                AccessibilityNodeInfo parent=n.getParent();
                if(parent==null)return false;
                parent.getBoundsInScreen(visible);
                if(visible.width()>110*svc.getResources().getDisplayMetrics().density)return false;
                n=parent;
            }
            if(!visible.intersect(frame)){
                return visible.isEmpty() && photoLog!=null && key.equals("relay") && !touch && n.isClickable() &&
                        n.performAction(AccessibilityNodeInfo.ACTION_CLICK);
            }
            float density=svc.getResources().getDisplayMetrics().density;
            if(visible.height()>100*density || visible.width()<6*density || visible.height()<5*density)return false;

            if(!touch){
                // A TextView in WeChat often has its click listener on the containing row.
                // Stop before a list or another large ancestor can consume the action.
                for(AccessibilityNodeInfo item=n;item!=null;item=item.getParent()){
                    Rect area=new Rect();item.getBoundsInScreen(area);
                    if(area.height()>100*density || !area.contains(visible.centerX(),visible.centerY()) ||
                            namedTile && item!=n && area.width()>120*density)break;
                    if(item.isEnabled() && item.isClickable() && item.performAction(AccessibilityNodeInfo.ACTION_CLICK))return true;
                }
            }
            if(namedTile){
                AccessibilityNodeInfo icon=FileExport.shortcutIcon(n,density);
                Rect r=new Rect();icon.getBoundsInScreen(r);
                if(icon!=n && r.intersect(frame))return tap(r.centerX(),r.centerY());
            }
            return tap(visible.centerX(),visible.centerY());
        }
        public boolean reveal(AccessibilityNodeInfo neighbor) {
            Rect label=new Rect();neighbor.getBoundsInScreen(label);

            for(AccessibilityNodeInfo item=neighbor;item!=null;item=item.getParent()){
                Rect r=new Rect();item.getBoundsInScreen(r);
                String cls=String.valueOf(item.getClassName());
                if(cls.endsWith("HorizontalScrollView") && item.isScrollable() &&
                        item.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD))return true;
                if(r.height()>140*svc.getResources().getDisplayMetrics().density)break;
                if(item.isScrollable() && r.width()>2*r.height() &&
                        item.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD))return true;
            }
            if(!label.intersect(exportBounds))return false;
            // The action icons and their captions can have different touch areas.
            Rect icon=new Rect();FileExport.shortcutIcon(neighbor,svc.getResources().getDisplayMetrics().density).getBoundsInScreen(icon);
            return revealPhotoRow(icon.intersect(exportBounds)?icon.centerY():label.centerY());
        }
        public boolean revealPhotoRow(int y){
            if(!exportBounds.contains(exportBounds.centerX(),y))return false;
            int width=exportBounds.width();
            panel.clearTouchPath(exportBounds.left+Math.round(width*.83f),y,185);
            Path path=new Path();
            path.moveTo(exportBounds.left+width*.83f,y);
            path.lineTo(exportBounds.left+width*.22f,y);
            return dispatchPhotoGesture(path,185,"横滑操作行 y="+y);
        }
        public boolean revealRelay(AccessibilityNodeInfo target){
            return target.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SHOW_ON_SCREEN.getId());
        }
        private AccessibilityNodeInfo collection(AccessibilityNodeInfo child){
            for(AccessibilityNodeInfo n=child;n!=null;n=n.getParent()){
                if(n.isScrollable() && n.getCollectionInfo()!=null && n.getActionList().contains(
                        AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_TO_POSITION))return n;
            }
            return null;
        }
        private String listKey(AccessibilityNodeInfo list){
            return chat+"|"+list.getPackageName()+"|"+list.getClassName()+"|"+list.getViewIdResourceName();
        }
        public void rememberRelay(AccessibilityNodeInfo relay){
            AccessibilityNodeInfo list=collection(relay);
            if(list==null)return;
            for(AccessibilityNodeInfo n=relay;n!=null && !n.equals(list);n=n.getParent()){
                AccessibilityNodeInfo.CollectionItemInfo item=n.getCollectionItemInfo();
                if(item==null)continue;
                int index=item.getRowIndex();
                if(index>0){
                    SharedPreferences saved=svc.getSharedPreferences("resolver_rows",0);
                    String key=listKey(list);
                    if(saved.getInt(key,-1)!=index)saved.edit().putInt(key,index).apply();
                }
                return;
            }
        }
        public boolean jumpToKnownRow(AccessibilityNodeInfo anchor,boolean reset){
            AccessibilityNodeInfo list=collection(anchor);
            if(list==null)return false;
            int row=reset?0:svc.getSharedPreferences("resolver_rows",0).getInt(listKey(list),-1);
            if(row<0 || row>=list.getCollectionInfo().getRowCount())return false;
            Bundle args=new Bundle();args.putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_ROW_INT,row);
            args.putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_COLUMN_INT,0);
            return list.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_TO_POSITION.getId(),args);
        }
        public boolean scrollApps(AccessibilityNodeInfo row,AccessibilityNodeInfo once){
            if(row.getWindowId()!=once.getWindowId())return false;
            AccessibilityNodeInfo active=svc.getRootInActiveWindow();
            AccessibilityWindowInfo list=null;
            for(AccessibilityWindowInfo w:svc.getWindows())if(w.getId()==once.getWindowId()){list=w;break;}
            if(list==null)return false;
            AccessibilityNodeInfo root=list.getRoot();
            if(root==null && active!=null && active.getWindowId()==list.getId())root=active;
            if(!FileExport.resolverSheet(root))return false;
            for(AccessibilityNodeInfo n=row;n!=null;n=n.getParent())
                if(n.isScrollable() && n.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD))return true;
            Rect footer=new Rect(),anchor=new Rect();once.getBoundsInScreen(footer);row.getBoundsInScreen(anchor);
            if(!footer.intersect(exportBounds) || !anchor.intersect(exportBounds))return false;
            float dp=svc.getResources().getDisplayMetrics().density;
            int bottom=Math.min(footer.top-Math.round(12*dp),anchor.centerY());
            int top=bottom-Math.round((bottom-Math.max(exportBounds.top+Math.round(58*dp),anchor.top))*0.78f);
            // A text row is short. Use the enclosing list viewport when the provider exposes it.
            for(AccessibilityNodeInfo n=row.getParent();n!=null;n=n.getParent()){
                Rect r=new Rect();n.getBoundsInScreen(r);
                if(r.height()<150*dp || r.top>=bottom || r.width()<exportBounds.width()*.65f)continue;
                top=bottom-Math.round((bottom-Math.max(exportBounds.top+Math.round(48*dp),r.top))*0.78f);
                break;
            }
            if(bottom-top<90*dp)top=Math.max(exportBounds.top+Math.round(60*dp),bottom-Math.round(250*dp));
            if(bottom-top<55*dp)return false;
            Path path=new Path();int x=exportBounds.centerX();
            path.moveTo(x,bottom);path.lineTo(x,top);
            return svc.dispatchGesture(new GestureDescription.Builder().addStroke(
                new GestureDescription.StrokeDescription(path,0,185)).build(),null,null);
        }
        public boolean back(){return svc.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK);}
        public boolean point(int x,int y) { return tap(x,y); }
        public boolean hold(int x,int y){
            if(!exportBounds.contains(x,y))return false;
            Path path=new Path();path.moveTo(x,y);
            int duration=android.view.ViewConfiguration.getLongPressTimeout()+100;
            panel.clearTouchPath(x,y,duration);
            return dispatchPhotoGesture(path,duration,"长按 ("+x+","+y+")");
        }

    };
    private boolean isFileCardClick(AccessibilityNodeInfo node){
        if(node==null)return false;
        Rect area=new Rect();node.getBoundsInScreen(area);
        // An action on a toolbar or on a sheet can report an ancestor containing the
        // same document title. A newly clicked file card in the conversation is distinct.
        return area.top>statusBarBottom()+Math.round(64*svc.getResources().getDisplayMetrics().density) &&
                !AttachmentControls.sourceName(node,Integer.MAX_VALUE,new int[]{1}).isEmpty();
    }
    private String previewName(AccessibilityNodeInfo root){
        return AttachmentControls.sourceName(root,statusBarBottom()+Math.round(64*svc.getResources().getDisplayMetrics().density),new int[]{110});
    }
    private void recordMenuWait(String hint){
        String report=chatName()+" · "+(export.photo?"图片":"文件")+" · "+hint+"\n"+export.diagnostic()+
                (export.photo && PlusService.WECHAT.equals(chat)?photoReader.diagnostic():"");
        SharedPreferences prefs=svc.getSharedPreferences("gpt_entry",Context.MODE_PRIVATE);
        if(!report.equals(prefs.getString("lastExportWait","")))prefs.edit().putString("lastExportWait",report).apply();
    }
    private void abandonFile(String hint){
        if(photoLog!=null){
            boolean cancelled=hint.startsWith("已取消");
            photoLog.state(export.photoTraceState());
            endPhotoLog((cancelled?"取消本项":"选取未完成")+" · 阶段="+export.stage().name()+" · 保留已选 "+chosen.size()+" 项",!cancelled);
        }
        exportId=null;export=null;receiptClaimed=false;groupReceipt=false;
        expectedName="";clickedName="";previewWindow=-1;clickedKind=FileExport.Kind.UNKNOWN;clickedNameAt=0;
        if(target>=0){resetEntry();return;}
        saveChoice();chatNotice=hint;step(Phase.CHAT,CHOOSE_TIME);panel.hide();refresh();
    }
    private AccessibilityWindowInfo sourceWindow(AccessibilityNodeInfo active){
        AccessibilityWindowInfo current=EntryWindows.exportWindow(svc,chat,active);
        if(current!=null || !chat.equals(lastScreen) || lastAppWindow<0)return current;
        // A reader can temporarily withhold its node tree while rendering slides.
        // Only reuse the foremost application window previously reported by this same chat.
        for(AccessibilityWindowInfo w:svc.getWindows()){
            if(w.getType()!=AccessibilityWindowInfo.TYPE_APPLICATION)continue;
            return w.getId()==lastAppWindow && (w.isActive() || w.isFocused()) && w.getRoot()==null?w:null;
        }
        return null;
    }
    private AccessibilityWindowInfo photoWindow(AccessibilityWindowInfo first,AccessibilityNodeInfo active){
        if(first==null)return null;
        // The normal single-window case only walks the tree once, in FileExport.
        List<AccessibilityWindowInfo> candidates=new ArrayList<>();
        boolean inside=false;
        for(AccessibilityWindowInfo w:svc.getWindows()){
            if(w.getId()==first.getId())inside=true;
            if(!inside || w.getType()!=AccessibilityWindowInfo.TYPE_APPLICATION &&
                    w.getType()!=AccessibilityWindowInfo.TYPE_SYSTEM)continue;
            if(Build.VERSION.SDK_INT>=33 && w.getDisplayId()!=first.getDisplayId())continue;
            AccessibilityNodeInfo node=active!=null && active.getWindowId()==w.getId()?active:w.getRoot();
            if(node==null || !chat.equals(pkg(node)))break;
            candidates.add(w);
        }
        return WechatPhotoWindow.chooseLayer(candidates,first,svc.getResources().getDisplayMetrics().density);
    }
    private AccessibilityNodeInfo sourceRoot(){
        AccessibilityNodeInfo active=svc.getRootInActiveWindow();
        AccessibilityWindowInfo window=sourceWindow(active);
        AccessibilityNodeInfo top=window==null?null:window.getRoot();
        if(top!=null && chat.equals(pkg(top)))return top;
        return active!=null && chat.equals(pkg(active))?active:null;
    }
    private FileExport.Kind attachmentKind(){
        AccessibilityNodeInfo active=svc.getRootInActiveWindow();
        AccessibilityWindowInfo w=sourceWindow(active);
        AccessibilityNodeInfo source=w==null?null:w.getRoot();
        if(source==null && active!=null && chat.equals(pkg(active)) && (w==null || w.getId()==active.getWindowId()))source=active;
        int windowId=w!=null?w.getId():(source==null?-1:source.getWindowId());
        FileExport.Kind activity=windowId>=0 && chat.equals(viewerHost) && windowId==viewerWindow ?
                viewerKind : FileExport.Kind.UNKNOWN;
        Rect frame=new Rect();
        if(w!=null){
            w.getBoundsInScreen(frame);
            if(PlusService.WECHAT.equals(chat)){
                frame=EntryWindows.previewBounds(svc,chat,w,source,frame);
                if(!FileExport.readerFrame(frame,svc.getResources().getDisplayMetrics().density) &&
                        chat.equals(viewerHost) && viewerKind==FileExport.Kind.PHOTO && w.getId()==viewerWindow)
                    activity=FileExport.Kind.PHOTO;
            }
            FileExport.Kind titleKind=FileExport.windowKind("",w.getTitle());
            if(titleKind!=FileExport.Kind.UNKNOWN)activity=titleKind;
        }
        if(frame.isEmpty() && source!=null)source.getBoundsInScreen(frame);
        float dp=svc.getResources().getDisplayMetrics().density;
        if(source!=null && !chat.equals(pkg(source)))return FileExport.Kind.UNKNOWN;
        if(activity==FileExport.Kind.UNKNOWN && chat.equals(lastScreen))
            activity=FileExport.windowKind(lastClass,"");
        if(activity==FileExport.Kind.UNKNOWN && now()-clickedNameAt<20000)activity=clickedKind;
        boolean usingRememberedKind=activity==FileExport.Kind.UNKNOWN && windowId>=0 &&
                windowId==observedWindow && now()-observedAt<12000 && chatWindowEventAt<0;
        if(usingRememberedKind)activity=observedKind;
        FileExport.Kind kind=FileExport.previewKind(source,PlusService.WECHAT.equals(chat),frame,dp,
                statusBarBottom()+Math.round(64*dp),activity,now()-clickedNameAt<20000?clickedName:"");
        if(kind!=FileExport.Kind.UNKNOWN && windowId>=0 && source!=null){
            if(!usingRememberedKind || kind!=observedKind)observedAt=now();
            observedKind=kind;observedWindow=windowId;
        }else if(source!=null)observedWindow=-1;
        return kind;
    }
    private void beginExport(boolean photo) {
        startExport(photo?FileExport.Kind.PHOTO:FileExport.Kind.DOCUMENT);
    }
    private void startExport(FileExport.Kind kind) {
        boolean photo=kind==FileExport.Kind.PHOTO;
        chatWindowEventAt=-1;
        AccessibilityNodeInfo source=sourceRoot();
        String header=previewName(source);
        String recent=now()-clickedNameAt<20000?clickedName:"";
        expectedName=photo?"":header.isEmpty()?recent:AttachmentControls.stronger(header,recent);
        previewWindow=source==null?-1:source.getWindowId();
        presentations.beginExport(chat,!photo && (PresentationWatch.ppt(header) || PresentationWatch.ppt(expectedName)),previewWindow);
        receiptClaimed=false;
        endPhotoLog("重新发起选取",true);
        if(photo && PlusService.WECHAT.equals(chat))photoLog=new PhotoTrace(svc);
        backAtAi=0;export=new FileExport(photo);groupReceipt=false;
        if(photo && PlusService.WECHAT.equals(chat) && source!=null && !FileExport.chatSurface(source))
            export.knownGallery=true;
        if(!photo && PlusService.QQ.equals(chat)){export.confirmDocument();export.reuseToolbar(qqToolbar);}
        export.initialWindow=previewWindow;
        exportId=UUID.randomUUID().toString();
        step(Phase.EXPORT,30000);
        if(target<0)handoff.edit().putString("request",exportId).putString("expected",expectedName)
            .putBoolean("armed",false).putBoolean("claimed",false).putBoolean("photo",photo).putBoolean("groupReceipt",false)
            .putLong("requestUntil",System.currentTimeMillis()+30000).apply();
        showExport();
        refresh();
    }
    private void showExport() {
        if(export.seekingQqPhotoApp() && !export.choseRelay() && export.awaitingApps(now()))schedule(90);
        if(target<0 && (export.photo!=handoff.getBoolean("photo",false) || export.choseRelay()!=handoff.getBoolean("armed",false) ||
                !expectedName.equals(handoff.getString("expected",""))))
            handoff.edit().putBoolean("armed",export.choseRelay()).putBoolean("photo",export.photo).putString("expected",expectedName).apply();
        FileExport.Stage stage=export.stage();
        String cancel=collecting?"取消本项":"取消";
        String request=exportId;
        String status=export.status(now());
        boolean waitingForFile=status.equals("还没收到原文件") || status.equals("微信还没交回文件");
        String hint=waitingForFile?"正在等"+chatName()+"交回"+(export.photo?"原图":"原文件"):status;
        if(photoLog!=null)photoLog.state(export.photoTraceState());
        if(presentations.exporting()){
            presentations.exportState(export.diagnostic());
            if(stage==FileExport.Stage.APPS || stage==FileExport.Stage.SYSTEM)schedule(90);
        }
        if(now()-startedAt>=4500 && (stage==FileExport.Stage.PREVIEW || stage==FileExport.Stage.MENU))recordMenuWait(hint);
        panel.show("export-"+request+"-"+stage+"-"+hint,hint,new String[]{"重试",cancel},export.isWorking(),i->{
            if(phase!=Phase.EXPORT)return;
            if(i==0){
                if(!chat.equals(EntryWindows.foreground(svc,svc.getRootInActiveWindow(),lastScreen))){
                    abandonFile("请回到要选择的文件");return;
                }
                if(PlusService.WECHAT.equals(chat) && stage==FileExport.Stage.MENU && FileExport.canContinueFromMenu(sourceRoot())){
                    export.retryMore();refresh();return;
                }
                startExport(export.photo?FileExport.Kind.PHOTO:FileExport.Kind.DOCUMENT);
            }
            else cancelCurrent();
        });
    }
    private AccessibilityNodeInfo pickerRoot(AccessibilityNodeInfo active){
        AccessibilityWindowInfo top=EntryWindows.exportWindow(svc,picker,active);
        if(top!=null){
            AccessibilityNodeInfo root=top.getRoot();
            if(root!=null)return root;
        }
        return active!=null && picker.equals(String.valueOf(active.getPackageName()))?active:null;
    }
    private boolean recentOrDrawer(AccessibilityNodeInfo root){
        return AttachmentControls.action(root,"浏览其他应用中的文件","近期的文件","最近的文件","最近","Browse files in other apps",
                "Recent files","Recent","Recents","聊天文件")!=null;
    }
    private boolean currentBreadcrumb(AccessibilityNodeInfo root){
        AccessibilityNodeInfo crumb=AttachmentControls.id(root,"breadcrumb_text");
        if(crumb!=null && AttachmentControls.named(crumb,ChatDocuments.LIVE_TITLE))return true;
        AccessibilityNodeInfo toolbar=AttachmentControls.id(root,"toolbar");
        return toolbar!=null && AttachmentControls.action(toolbar,ChatDocuments.LIVE_TITLE)!=null;
    }
    private AccessibilityNodeInfo documentRow(AccessibilityNodeInfo root){
        return AttachmentControls.action(root,attachment.name);
    }
    private void chooseDocument(AccessibilityNodeInfo root) {
        if(attachment==null || root==null)return;
        AccessibilityNodeInfo title=AttachmentControls.action(root,ChatDocuments.LIVE_TITLE);
        boolean recent=recentOrDrawer(root);
        boolean current=title!=null && !recent && (currentBreadcrumb(root) || rootChosen ||
                AttachmentControls.action(root,"无任何文件","没有文件","此文件夹为空","No items","No files","Folder is empty")!=null);
        if(current)rootChosen=true;
        if(rootChosen && title!=null && !recent && (currentBreadcrumb(root) || now()-lastAt>220)){
            AccessibilityNodeInfo file=documentRow(root);
            if(file!=null && clickFileRow(file)){chosenPickerWindow=root.getWindowId();pickedAt=now();retriedRow=false;step(Phase.CONFIRM,45000);return;}
        }
        if(current && !refreshedFolder && now()-startedAt>=1200 && documentRow(root)==null){
            refreshedFolder=true;
            svc.getContentResolver().notifyChange(android.provider.DocumentsContract.buildChildDocumentsUri(
                    RelayStore.DOCS,ChatDocuments.LIVE),null);
            AccessibilityNodeInfo drawer=AttachmentControls.action(root,AttachmentControls.DRAWER);
            if(drawer==null)drawer=AttachmentControls.id(root,"roots_button");
            if(click(drawer,"refresh-live-root"))rootChosen=false;
            return;
        }
        if(title!=null){
            if(!current && (!rootChosen || recent || now()-lastAt>=1700) && click(title,"live-root"))rootChosen=true;
            return;
        }
        if(!rootChosen || now()-lastAt>1500){
            AccessibilityNodeInfo drawer=AttachmentControls.action(root,AttachmentControls.DRAWER);
            if(drawer==null)drawer=AttachmentControls.id(root,"roots_button");
            if(click(drawer,"drawer"))rootChosen=false;
        }
    }
    private boolean inCurrentFolder(AccessibilityNodeInfo root){
        return root!=null && rootChosen && AttachmentControls.action(root,ChatDocuments.LIVE_TITLE)!=null && !recentOrDrawer(root);
    }
    private boolean activatePlus(AccessibilityNodeInfo node,float dp){
        if(!node.isEnabled() || !node.isVisibleToUser() || EntryWindows.otherComposerControl(node))return false;
        Rect bounds=new Rect();node.getBoundsInScreen(bounds);
        // A labeled virtual button can expose an accessibility action without physical bounds.
        if(plusAttempts==0 && node.isClickable() && node.performAction(AccessibilityNodeInfo.ACTION_CLICK))return true;
        if(bounds.isEmpty() || bounds.width()>90*dp || bounds.height()>80*dp)
            return node.isClickable() && node.performAction(AccessibilityNodeInfo.ACTION_CLICK);
        return tapNode(node);
    }
    private boolean tapNode(AccessibilityNodeInfo node){
        if(!node.isVisibleToUser() || !node.isEnabled())return false;
        Rect r=new Rect();node.getBoundsInScreen(r);return !r.isEmpty() && tap(r.centerX(),r.centerY());
    }
    private boolean clickFileRow(AccessibilityNodeInfo file) {
        // The document item is selectable; the icon or overflow button can have a different action.
        for(AccessibilityNodeInfo n=file;n!=null;n=n.getParent()){
            String id=n.getViewIdResourceName();
            if(id!=null && (id.endsWith("/item_root") || id.endsWith("/dir_list_item"))) return click(n,"result-file");
        }
        return click(file,"result-file");
    }
    private boolean click(AccessibilityNodeInfo node,String key) {
        if(node==null || !node.isVisibleToUser() || !node.isEnabled())return false;
        if(key.startsWith("return-")){
            Rect item=new Rect();node.getBoundsInScreen(item);
            if(EntryWindows.otherComposerControl(node) || item.height()>160*svc.getResources().getDisplayMetrics().density)return false;
        }
        if(key.equals(lastAction)){
            if(retriedClick || now()-lastAt<1700)return false;
            retriedClick=true;lastAt=now();return tapNode(node);
        }
        retriedClick=false;
        AccessibilityNodeInfo button=node;
        for(int i=0;i<5 && button!=null;i++,button=button.getParent()) {
            if(key.startsWith("return-") && EntryWindows.otherComposerControl(button))break;
            if(button.isEnabled() && button.isClickable() && button.performAction(AccessibilityNodeInfo.ACTION_CLICK)){
                lastAction=key;lastAt=now();return true;
            }
        }
        Rect r=new Rect();node.getBoundsInScreen(r);
        if(r.isEmpty() || !node.isVisibleToUser() || !node.isEnabled())return false;
        boolean ok=tap(r.centerX(),r.centerY());
        if(ok){lastAction=key;lastAt=now();}return ok;
    }
    private boolean tap(int x,int y) {
        panel.clearTouchPath(x,y,75);
        Path path=new Path();path.moveTo(x,y);
        return dispatchPhotoGesture(path,75,"点击 ("+x+","+y+")");
    }
    private boolean dispatchPhotoGesture(Path path,int duration,String label){
        PhotoTrace trace=photoLog;
        AccessibilityService.GestureResultCallback callback=trace==null?null:new AccessibilityService.GestureResultCallback(){
            @Override public void onCompleted(GestureDescription gesture){trace.add(label+" 系统已执行");}
            @Override public void onCancelled(GestureDescription gesture){trace.add(label+" 系统已取消");}
        };
        boolean ok=svc.dispatchGesture(new GestureDescription.Builder().addStroke(
                new GestureDescription.StrokeDescription(path,0,duration)).build(),callback,null);
        if(trace!=null)trace.add(label+(ok?" 已提交":" 系统已拒绝"));
        return ok;
    }
    String pendingExport(){ return phase==Phase.EXPORT ? exportId : null; }
    String claimGroup(String source){
        if(!collecting || phase!=Phase.CHAT || !chat.equals(source) || now()>until)return null;
        receiptClaimed=true;groupReceipt=true;expectedName="";export=new FileExport();export.resumeReceipt();
        exportId=UUID.randomUUID().toString();step(Phase.EXPORT,120000);
        handoff.edit().putString("request",exportId).putString("expected","").putBoolean("photo",false)
                .putBoolean("claimed",true).putBoolean("groupReceipt",true).putLong("requestUntil",System.currentTimeMillis()+120000).apply();
        return exportId;
    }
    String claimReceipt(){return claimReceipt(null);}
    String claimReceipt(String source){
        if(phase!=Phase.EXPORT || now()>until || receiptClaimed)return null;
        // A fast manual/remembered "Open with" can launch the receiver before the
        // service observes the relay row. A verified source still owns this one request.
        boolean observed=export.choseRelay();
        boolean namedExport=source!=null && !source.isEmpty() && !expectedName.isEmpty() &&
                export.stage()!=FileExport.Stage.PREVIEW;
        if(PlusService.isChat(source) ? !source.equals(chat) : !observed && !namedExport)return null;
        if(photoLog!=null)photoLog.add("接收入口已收到文件请求");
        presentations.exportState("快传接收入口已收到原文件请求");
        receiptClaimed=true;until=now()+120000;
        if(target<0)handoff.edit().putBoolean("claimed",true).putLong("requestUntil",System.currentTimeMillis()+120000).apply();
        return exportId;
    }
    boolean failedImport(MainActivity receiver,String id,String message){
        if(id==null || !id.equals(pendingExport()))return false;
        String reason=message.replace('\n',' ');
        abandonFile(reason);toast(reason);receiver.finish();return true;
    }
    boolean wrongName(String id,RelayStore.Entry entry){
        return id!=null && id.equals(pendingExport()) && (export.photo && !entry.mime.startsWith("image/") ||
                !expectedName.isEmpty() && !AttachmentControls.agrees(expectedName,entry.name));
    }
    void rejectChanged(MainActivity receiver){
        abandonFile("收到的文件与所选文件不同，请重新选择");
        toast("文件已变化，本次没有添加附件");receiver.finish();
    }
    boolean deliver(MainActivity receiver,List<RelayStore.Entry> items,Set<String> from){
        if(phase!=Phase.EXPORT || !receiptClaimed || items.isEmpty() || (items.size()!=1 && !groupReceipt) || now()>until)return false;
        AccessibilityNodeInfo active=svc.getRootInActiveWindow();
        String foreground=EntryWindows.foreground(svc,active,lastScreen);
        if(!aiPkg.isEmpty() && PlusService.ai(foreground)>=0 && PlusService.ai(foreground)!=PlusService.ai(aiPkg)){
            resetEntry();receiver.finish();return true;
        }
        if(wrongName(exportId,items.get(0))){rejectChanged(receiver);return true;}
        // A chat viewer may delegate the URI to a document provider. This receipt
        // already belongs to one user-selected export. The AI draft is its review UI.
        if(from.contains(PlusService.QQ.equals(chat)?PlusService.WECHAT:PlusService.QQ)){
            rejectChanged(receiver);return true;
        }
        if(!groupReceipt)endPhotoLog("已接收并校验附件 "+items.size()+" 项",false);
        if(collecting){
            if(groupReceipt && (from.size()!=1 || !from.contains(chat))){rejectChanged(receiver);return true;}
            collect(items);
            receiver.finish();return true;
        }
        if(target<0 && PlusService.multiTarget(receiver)){
            resetEntry();receiver.render();return true;
        }
        if(target>=0){
            boolean ok=Routing.forward(receiver,items,target);
            if(ok) receiver.rememberTarget(target);
            if(ok){resetEntry();receiver.finish();}
            else fail("目标 AI 没有接收这个文件格式。");
            return ok;
        }
        // The incoming file Activity is still foreground when it brings back the AI task.
        returnAttachment(items.get(0),receiver);
        receiver.finish();
        return true;
    }
    private void collect(List<RelayStore.Entry> items){
        LinkedHashMap<String,RelayStore.Entry> merged=new LinkedHashMap<>(chosen);
        for(RelayStore.Entry item:items)merged.put(item.id,item);
        if(merged.size()>RelayStore.MAX_COUNT){abandonFile("每组最多 100 项，请先完成这组");return;}
        boolean duplicate=merged.size()==chosen.size();
        chosen.putAll(merged);
        for(RelayStore.Entry item:chosen.values())item.touch();
        export=null;exportId=null;groupReceipt=false;receiptClaimed=false;expectedName="";clickedName="";
        chatNotice=duplicate?"这项已选，可继续添加或点完成":"";
        
        saveChoice();step(Phase.CHAT,CHOOSE_TIME);showChatPanel("");refresh();
    }
    private void finishGroup(){
        if(!collecting || chosen.isEmpty())return;
        if(PlusService.multiTarget(svc)){
            MainActivity.showGroup(svc,chosen.keySet());forgetBatch();resetEntry();return;
        }
        collecting=false;groupTotal=chosen.size();
        remaining.addAll(chosen.values());chosen.clear();
        returnAttachment(remaining.removeFirst(),svc);
    }
    private void returnAttachment(RelayStore.Entry e,Context foreground){
        attachment=e;pickerReopened=false;reportedFailure=false;restartPicker();
        AccessibilityNodeInfo root=svc.getRootInActiveWindow();
        if(foreground==svc && origin(EntryWindows.foreground(svc,root,lastScreen),root))return;
        if(!launchOrigin(foreground,aiPkg)) toast("已收到文件。请切回刚才的 AI 对话，继续添加。");
    }
    private void capture(){
        AccessibilityNodeInfo root=svc.getRootInActiveWindow();
        int window=EntryWindows.chatWindowId(svc,chat,root,lastScreen);
        if(window<0 && chat.equals(entryEventHost) && chat.equals(entryHost(root)) && !accountChooserVisible()){
            // The user tapped capture while the foreground chat root was still loading.
            // Only the exact focused application window that reported this chat is eligible.
            for(AccessibilityWindowInfo w:svc.getWindows()){
                if(w.getId()==entryEventWindow && w.getType()==AccessibilityWindowInfo.TYPE_APPLICATION && w.isFocused()){
                    AccessibilityNodeInfo owner=w.getRoot();
                    if(owner==null || chat.equals(pkg(owner)))window=w.getId();
                    break;
                }
            }
        }
        if(window<0){
            chatNotice="未识别到"+chatName()+"窗口，进入会话后再点截取";
            showChatPanel("等待聊天窗口");
            return;
        }
        if(Build.VERSION.SDK_INT<34){captureProblem("截取聊天窗口需要 Android 14 或以上。");return;}
        chatNotice="";
        int token=++generation;
        step(Phase.CAPTURE,20000);
        panel.show("capturing","正在截取聊天画面",new String[]{collecting?"取消本项":"取消"},true,i->cancelCurrent());
        PlusService.selectionNote(svc,"正在截取"+chatName()+"窗口");
        try { svc.takeScreenshotOfWindow(window,svc.getMainExecutor(),new AccessibilityService.TakeScreenshotCallback(){
            @Override public void onFailure(int error){
                if(token==generation && phase==Phase.CAPTURE)
                    captureProblem(error==AccessibilityService.ERROR_TAKE_SCREENSHOT_SECURE_WINDOW ?
                        "当前窗口限制截图，可返回会话重试。" : "未能取得聊天画面，可点截取重试（"+error+"）。");
            }
            @Override public void onSuccess(AccessibilityService.ScreenshotResult result){
                android.hardware.HardwareBuffer buf=result.getHardwareBuffer();
                if(token!=generation || phase!=Phase.CAPTURE){buf.close();return;}
                RelayStore.IO.execute(()->{
                    RelayStore.Entry saved=null;
                    try {
                        Bitmap hw=Bitmap.wrapHardwareBuffer(buf,result.getColorSpace());
                        if(hw!=null)try {
                            Bitmap pixels=hw.copy(Bitmap.Config.ARGB_8888,false);
                            if(pixels!=null)try {store.prune();saved=store.saveScreenshot(pixels);}finally{pixels.recycle();}
                        }finally{hw.recycle();}
                    }catch(Exception ignored){}finally{buf.close();}
                    RelayStore.Entry file=saved;
                    clock.post(()->{if(token==generation && phase==Phase.CAPTURE){
                        if(file==null)captureProblem("没有保存聊天画面，可重试。");
                        else if(collecting)collect(Collections.singletonList(file));
                        else returnAttachment(file,svc);
                    }});
                });
            }
        }); } catch(RuntimeException error) {
            if(token==generation && phase==Phase.CAPTURE)captureProblem("当前窗口无法截图，可返回聊天后重试。");
        }
    }
}
