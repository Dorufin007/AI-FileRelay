package io.filerelay.ai;

import android.app.ActivityManager;
import android.content.*;
import android.os.Bundle;
import android.widget.*;
import java.lang.ref.WeakReference;
import java.util.*;

public class ChatPicker extends Screen {
    private static WeakReference<ChatPicker> active = new WeakReference<>(null);
    private final LinkedHashSet<String> selected = new LinkedHashSet<>();
    private boolean waiting, multi,launchPending;
    private long since;
    private RelayStore store;
    private String source="",request="";
    @Override public void onCreate(Bundle b) {
        super.onCreate(b);
        store = new RelayStore(this);
        multi = getIntent().getBooleanExtra(Intent.EXTRA_ALLOW_MULTIPLE, false);
        if (b != null) {
            source=b.getString("source","");request=b.getString("request","");waiting = b.getBoolean("waiting"); since = b.getLong("since");
            selected.addAll(b.getStringArrayList("ids"));
            if (waiting) active = new WeakReference<>(this);
        }
    }
    @Override public void onSaveInstanceState(Bundle b) {
        super.onSaveInstanceState(b); b.putString("source",source);b.putString("request",request);b.putBoolean("waiting",waiting); b.putLong("since",since);
        b.putStringArrayList("ids",new ArrayList<>(selected));
    }
    @Override protected void onResume() { super.onResume(); launchPending=false;render(); }
    @Override protected void onDestroy() {
        if (active.get() == this) active.clear();
        super.onDestroy();
    }
    static ChatPicker waiting() {
        ChatPicker p = active.get();
        return p != null && !p.isFinishing() && !p.isDestroyed() && p.waiting &&
            System.currentTimeMillis() - p.since < 20 * 60 * 1000L ? p : null;
    }
    boolean accepts(RelayStore.Entry entry) {
        String type = getIntent().getType();
        if (!ClipDescription.compareMimeTypes(entry.mime, type == null ? "*/*" : type)) return false;
        String[] options = getIntent().getStringArrayExtra(Intent.EXTRA_MIME_TYPES);
        if (options == null || options.length == 0) return true;
        for (String option : options) if (option != null && ClipDescription.compareMimeTypes(entry.mime,option)) return true;
        return false;
    }
    boolean acceptsAll(List<RelayStore.Entry> files) {
        if (files.isEmpty() || (!multi && files.size() != 1)) return false;
        for (RelayStore.Entry e : files) if (!accepts(e)) return false;
        return true;
    }
    static String requestFor(String source) {
        ChatPicker picker=waiting();
        return picker!=null && PlusService.isChat(source) && source.equals(picker.source) ? picker.request : null;
    }
    static void endWaiting(){
        ChatPicker picker=active.get();
        if(picker!=null)picker.waiting=false;
        active.clear();
    }
    static void onAiForeground(String pkg){
        ChatPicker picker=active.get();
        if(picker!=null && PlusService.ai(pkg)>=0 && PlusService.ai(pkg)!=PlusService.ai(picker.getCallingPackage()))endWaiting();
    }
    boolean expects(String id,Set<String> providers){
        return !request.isEmpty() && request.equals(id) && providers.size()==1 && providers.contains(source);
    }
    void complete(List<RelayStore.Entry> files) {
        if (!acceptsAll(files)) return;
        setResult(RESULT_OK, Routing.attachments(files,true)); waiting = false; active.clear(); finish();
    }
    void returnFromChat(MainActivity sender, List<RelayStore.Entry> files) {
        if (this != waiting() || !acceptsAll(files)) { sender.render(); return; }
        int task = getTaskId();
        complete(files);
        try {
            sender.getSystemService(ActivityManager.class).moveTaskToFront(task,0);
        } catch (RuntimeException e) { sender.message("附件已交回，请切回刚才的对话"); }
        sender.finish();
    }
    private void launchChat(String pkg) {
        if(launchPending)return;
        Intent i = getPackageManager().getLaunchIntentForPackage(pkg);
        if (i == null) { message("未找到该聊天应用"); return; }
        source=pkg;request=UUID.randomUUID().toString();waiting = true; since = System.currentTimeMillis(); active = new WeakReference<>(this);
        launchPending=true;
        EntryTrace trace=new EntryTrace(this,EntryTrace.LAUNCH,"打开"+(PlusService.WECHAT.equals(pkg)?"微信":"QQ"));
        trace.add("系统文件选择器选择来源 · 发起启动请求 1 次");
        if (Routing.launch(this,i))trace.add("系统已接受启动请求");
        else{launchPending=false;active.clear();waiting=false;trace.add("系统未接受启动请求");message("无法打开聊天应用");}
    }
    private void render() {
        layout("从聊天选文件");
        action("打开微信",false,() -> launchChat("com.tencent.mm"));
        action("打开 QQ",false,() -> launchChat("com.tencent.mobileqq"));
        add(text("在聊天中打开附件，选择「其他应用打开」或「分享」→「AI 文件快传」。",14,muted),6);
        section("最近文件");
        List<RelayStore.Entry> compatible = new ArrayList<>();
        for (RelayStore.Entry e : store.list()) if (accepts(e) && System.currentTimeMillis()-e.time() <= RelayStore.WEEK) compatible.add(e);
        if (compatible.isEmpty()) add(text("暂无可选文件",15,muted),6);
        List<RelayStore.Entry> chosen = new ArrayList<>();
        for (RelayStore.Entry e : compatible) if (selected.contains(e.id)) chosen.add(e);
        if (multi && !chosen.isEmpty()) action("添加所选文件（" + chosen.size() + "）",true,() -> complete(chosen));
        for (RelayStore.Entry e : compatible) {
            if (!multi) action(e.name,false,() -> complete(Collections.singletonList(e)));
            else {
                CheckBox cb = check(e.name,selected.contains(e.id));
                cb.setOnCheckedChangeListener((v,on) -> {
                    if (on) selected.add(e.id); else selected.remove(e.id);
                    int y = scroll.getScrollY(); render(); scroll.post(() -> scroll.scrollTo(0,y));
                });
            }
        }
    }
}
