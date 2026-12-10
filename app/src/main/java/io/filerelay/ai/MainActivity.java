package io.filerelay.ai;

import android.app.*;
import android.content.*;
import android.os.Bundle;
import android.widget.*;
import java.util.*;

public class MainActivity extends Screen {
    private static final int PICK = 31;
    private ImportSession session;
    private RelayStore store;
    private int last;
    private long waitSince;
    private final Runnable waitForService=()->{if(!isFinishing() && !isDestroyed())render();};
    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        store = new RelayStore(this);
        last = getPreferences(0).getInt("last",-1);
        session = (ImportSession)getLastNonConfigurationInstance();
        if (session == null) {
            session = new ImportSession(this);
            RelayStore.IO.execute(store::prune);
            if (state != null) {
                ArrayList<String> selected = state.getStringArrayList("selected");
                if (selected != null) session.selected.addAll(selected);
                session.exportId=state.getString("export");session.pickerRequest=state.getString("pickerRequest");
                session.autoDeliver=state.getBoolean("autoDeliver",false);
                ArrayList<String> providers=state.getStringArrayList("providers");
                if(providers!=null)session.providerPackages.addAll(providers);
                ArrayList<Bundle> work = state.getParcelableArrayList("pending");
                if (work != null) for (Bundle b : work) session.enqueue(b);
            } else {
                receive(getIntent(),false,verifiedCaller(false));
            }
        }
        session.owner = this;
    }
    @Override public Object onRetainNonConfigurationInstance() { return session; }
    @Override protected void onDestroy() {
        if (session.owner == this) session.owner = null;
        super.onDestroy();
    }
    @Override protected void onResume() { super.onResume(); render(); }
    @Override protected void onNewIntent(Intent i) {
        super.onNewIntent(i);setIntent(i);
        // A reused receiver must use the caller of this intent, not its initial launcher.
        receive(i,false,verifiedCaller(true));render();
    }
    private String verifiedCaller(boolean newIntent){
        try{
            if(!newIntent)return android.os.Build.VERSION.SDK_INT>=34?getLaunchedFromPackage():getCallingPackage();
            if(android.os.Build.VERSION.SDK_INT>=35){
                android.app.ComponentCaller current=getCurrentCaller();
                return current==null?null:current.getPackage();
            }
        }catch(SecurityException | IllegalStateException unavailable){/* Provider identity is checked on receipt. */}
        return null;
    }
    @Override protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        out.putStringArrayList("selected",new ArrayList<>(session.selected));
        out.putString("export",session.exportId);out.putString("pickerRequest",session.pickerRequest);out.putBoolean("autoDeliver",session.autoDeliver);
        out.putStringArrayList("providers",new ArrayList<>(session.providerPackages));
        out.putParcelableArrayList("pending",new ArrayList<>(session.pending));
    }
    static void showGroup(Context c,Collection<String> ids){
        String token=UUID.randomUUID().toString();
        c.getSharedPreferences("group_choice",0).edit().putString("token",token).apply();
        c.startActivity(new Intent(c,MainActivity.class).setAction("io.filerelay.ai.GROUP")
            .putExtra("token",token).putStringArrayListExtra("items",new ArrayList<>(ids)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
    }
    private void receive(Intent i, boolean picked,String caller) {
        if (i == null || (!picked && Intent.ACTION_MAIN.equals(i.getAction()))) return;
        if("io.filerelay.ai.GROUP".equals(i.getAction())){
            String token=getSharedPreferences("group_choice",0).getString("token","");
            if(!token.isEmpty() && token.equals(i.getStringExtra("token"))){
                getSharedPreferences("group_choice",0).edit().clear().apply();
                session.autoDeliver=false;session.exportId=null;session.selected.clear();
                ArrayList<String> ids=i.getStringArrayListExtra("items");
                if(ids!=null)session.selected.addAll(ids);
            }
            return;
        }
        try {
            Bundle b = ImportSession.job(i,picked);
            if (b != null) {
                if(PlusService.isChat(caller))b.putString("chatCaller",caller);
                if(!picked){
                    List<String> uris=b.getStringArrayList("uris");
                    String source=session.sourceOf(android.net.Uri.parse(uris.get(0)),caller);
                    String ticket=PlusService.claimIncoming(this,source);
                    if(ticket==null && uris.size()>1 && Intent.ACTION_SEND_MULTIPLE.equals(i.getAction()))
                        ticket=PlusService.claimGroup(source);
                    b.putString("export",ticket);
                    b.putString("pickerRequest",ChatPicker.requestFor(source));
                }
                session.enqueue(b);
            }
            else session.notice = "没有收到附件。请先在聊天中打开文件，再选择快传。";
        } catch (RuntimeException e) { session.notice = "文件信息不完整，请重新分享"; }
    }
    @Override protected void onActivityResult(int request, int code, Intent data) {
        super.onActivityResult(request,code,data);
        if (request == PICK && code == RESULT_OK && data != null) { receive(data,true,null); render(); }
    }
    void render() {
        layout("AI 文件快传");
        if (!session.pending.isEmpty()) {
            add(text("正在接收原文件",17,ink),10);
            ProgressBar bar = new ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal);
            bar.setIndeterminate(true); add(bar,12); return;
        }
        if(!session.notice.isEmpty() && PlusService.failedImport(this,session.exportId,session.notice))return;
        if (!session.notice.isEmpty()) add(text(session.notice,14,muted),12);
        List<RelayStore.Entry> chosen = new ArrayList<>();
        for(String id:session.selected){
            RelayStore.Entry e=store.get(id);
            if(e!=null && System.currentTimeMillis()-e.time()<=RelayStore.WEEK)chosen.add(e);
        }
        if (session.autoDeliver && !chosen.isEmpty()) {
            if(!PlusService.running() && PlusService.awaitingReconnect(this,session.exportId)){
                if(waitSince==0)waitSince=android.os.SystemClock.elapsedRealtime();
                if(android.os.SystemClock.elapsedRealtime()-waitSince<4000){
                    add(text("正在连接原对话",16,ink),10);
                    page.removeCallbacks(waitForService);page.postDelayed(waitForService,200);return;
                }
            }
            session.autoDeliver = false;
            waitSince=0;
            ChatPicker waiting=ChatPicker.waiting();
            if(session.exportId==null && !PlusService.multiTarget(this) && waiting!=null &&
                    waiting.expects(session.pickerRequest,session.providerPackages) && waiting.acceptsAll(chosen)){
                waiting.returnFromChat(this,chosen);return;
            }
            if (PlusService.deliver(this, chosen, session.providerPackages, session.exportId)) return;
            // A late receipt for an expired request must not offer to forward it elsewhere.
            if (session.exportId != null) { finish(); return; }
            if(!PlusService.multiTarget(this)){
                message("未找到发起选取的对话，请从该 AI 的「聊天附件」重选");
                finish();return;
            }
        }
        Switch mode=new Switch(this);
        mode.setText("多 AI 转发"); mode.setTextColor(ink);mode.setMinHeight(dp(46));
        boolean multiple=PlusService.multiTarget(this);
        mode.setChecked(multiple);add(mode,8);
        mode.setOnCheckedChangeListener((v,on)->{
            getSharedPreferences("routing",MODE_PRIVATE).edit().putBoolean("choose_targets",on).apply();
            render();
        });
        Switch group=new Switch(this);
        group.setText("多选附件");group.setTextColor(ink);group.setMinHeight(dp(46));
        group.setChecked(PlusService.multiSelect(this));add(group,4);
        group.setOnCheckedChangeListener((v,on)->getSharedPreferences("routing",MODE_PRIVATE).edit()
                .putBoolean("multiple_attachments",on).apply());
        if (chosen.isEmpty()) plusSettings();
        if (!chosen.isEmpty()) {
            TextView summary = text(chosen.size() == 1 ? chosen.get(0).name : chosen.get(0).name + " 等 " + chosen.size() + " 份文件",17,ink);
            add(summary,4);
            if(multiple){
                section("发送至");
                int first = last;
                if (first >= 0 && first < 3) target(first,true,chosen);
                for (int j = 0; j < 3; j++) if (j != first) target(j,false,chosen);
                action("附件没带过去？",false,() -> fallback(-1));
            }else add(text("请在要接收文件的 AI 对话中点「聊天附件」，再选微信或 QQ。",14,muted),8);
        }
        section("最近文件");
        List<RelayStore.Entry> recent=store.list();
        recent.removeIf(e -> System.currentTimeMillis()-e.time()>RelayStore.WEEK);
        if (recent.isEmpty()) add(text("在微信或 QQ 打开附件，选择「其他应用打开」或「分享」→「AI 文件快传」。",15,muted),14);
        for (RelayStore.Entry e : recent) {
            CheckBox cb = check(e.name,session.selected.contains(e.id));
            cb.setOnCheckedChangeListener((v,on) -> {
                if (on) session.selected.add(e.id); else session.selected.remove(e.id);
                session.notice = "";
                int y = scroll.getScrollY(); render(); scroll.post(() -> scroll.scrollTo(0,y));
            });
        }
        action("从手机文件中选择",false,() -> {
            Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("*/*").addCategory(Intent.CATEGORY_OPENABLE)
                .putExtra(Intent.EXTRA_ALLOW_MULTIPLE,true);
            try { startActivityForResult(i,PICK); } catch (ActivityNotFoundException e) { message("系统文件选择器不可用"); }
        });
        if (!recent.isEmpty()) {
            Button clear = action("清空中转副本",false,() -> new AlertDialog.Builder(this)
                .setTitle("清空所有中转副本？").setMessage("请先等 AI 读完附件。微信和 QQ 中的原文件会保留。")
                .setNegativeButton("取消",null).setPositiveButton("清空",(d,w) -> {
                    RelayStore.IO.execute(() -> {
                        store.clear(); runOnUiThread(() -> { if (!isDestroyed()) { session.selected.clear(); render(); } });
                    });
                }).show());
            clear.setTextColor(muted);
        }
        if (!chosen.isEmpty()) plusSettings();
    }
    private void plusSettings() {
        action(PlusService.enabledInSettings(this) ? "聊天附件快捷键 · 已开启" : "启用聊天附件快捷键",true,() -> startActivity(new Intent(this,PlusSettings.class)));
    }
    void rememberTarget(int index) { last = index; getPreferences(0).edit().putInt("last", index).apply(); }
    private void target(int index, boolean preferred, List<RelayStore.Entry> chosen) {
        String suffix=preferred ? "   ·   上次使用" : "";
        action(Routing.NAMES[index] + suffix, preferred,() -> {
            if (Routing.forward(this,chosen,index)) {
                rememberTarget(index);
            } else fallback(index);
        });
    }
    private void fallback(int target) {
        String title = target < 0 ? "从当前对话添加" : Routing.NAMES[target] + " 未接收此分享";
        AlertDialog.Builder d = new AlertDialog.Builder(this).setTitle(title)
            .setMessage("在 AI 对话点「＋」→「文件」或「浏览」，打开系统文件选择器的侧栏，选择「聊天文件」。")
            .setNegativeButton("知道了",null);
        if (target >= 0) {
            Intent open = getPackageManager().getLaunchIntentForPackage(Routing.PACKAGES[target]);
            if (open != null) d.setPositiveButton("打开 " + Routing.NAMES[target],(v,w) -> Routing.launch(this,open));
        }
        d.show();
    }
}
