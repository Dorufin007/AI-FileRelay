package io.filerelay.ai;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.AccessibilityServiceInfo;
import android.content.*;
import android.view.accessibility.*;
import java.util.List;

public class PlusService extends AccessibilityService {
    static final String WECHAT = "com.tencent.mm", QQ = "com.tencent.mobileqq";
    static final String GOOGLE_HOST = "com.google.android.googlequicksearchbox";
    private static PlusService current;
    private ConversationTransfer transfer;
    private boolean watchingScreen;
    private final BroadcastReceiver screenOn=new BroadcastReceiver(){
        @Override public void onReceive(Context context,Intent intent){
            if(transfer!=null)transfer.refresh();
        }
    };

    static int ai(String pkg) {
        if (GOOGLE_HOST.equals(pkg)) return 1;
        for (int i = 0; i < Routing.PACKAGES.length; i++) if (Routing.PACKAGES[i].equals(pkg)) return i;
        return -1;
    }
    static boolean isChat(String pkg) { return WECHAT.equals(pkg) || QQ.equals(pkg); }

    static boolean multiSelect(Context c){
        return c.getSharedPreferences("routing",MODE_PRIVATE).getBoolean("multiple_attachments",false);
    }
    static String claimGroup(String source){
        return running()?current.transfer.claimGroup(source):null;
    }
    static boolean multiTarget(Context c) {
        return c.getSharedPreferences("routing",MODE_PRIVATE).getBoolean("choose_targets",false);
    }
    static SharedPreferences handoff(Context c){
        return c.getSharedPreferences("active_chat_choice",MODE_PRIVATE);
    }
    static boolean awaitingReconnect(Context c,String id){
        SharedPreferences p=handoff(c);
        return id!=null && id.equals(p.getString("request","")) && p.getLong("requestUntil",0)>System.currentTimeMillis();
    }
    static String claimIncoming(Context c,String source){
        if(running())return current.transfer.claimReceipt(source);
        // Activity and service callbacks run on the main thread, including after process recreation.
        SharedPreferences p=handoff(c);
        String id=p.getString("request","");
        if(id.isEmpty() || !awaitingReconnect(c,id) || p.getBoolean("claimed",false))return null;
        String chat=p.getString("chat","");
        if(isChat(source) ? !source.equals(chat) : !p.getBoolean("armed",false))return null;
        p.edit().putBoolean("claimed",true).putLong("requestUntil",System.currentTimeMillis()+120000).apply();
        return id;
    }
    static void documentRead(String id){
        new android.os.Handler(android.os.Looper.getMainLooper()).post(()->{
            if(running())current.transfer.onDocumentRead(id);
        });
    }
    static boolean running() { return current != null && current.transfer != null; }
    static void note(Context c, String status) {
        android.content.SharedPreferences p = c.getSharedPreferences("gpt_entry", MODE_PRIVATE);
        if (!status.equals(p.getString("status", ""))) p.edit().putString("status", status).apply();
    }
    static void selectionNote(Context c,String status) {
        SharedPreferences p=c.getSharedPreferences("gpt_entry",MODE_PRIVATE);
        if(!status.equals(p.getString("selection","")))p.edit().putString("selection",status).apply();
    }
    static boolean enabledInSettings(Context c) {
        ComponentName component = new ComponentName(c, PlusService.class);
        try{
            String enabled=android.provider.Settings.Secure.getString(c.getContentResolver(),
                    android.provider.Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
            if(enabled!=null){
                for(String id:enabled.split(":"))if(component.equals(ComponentName.unflattenFromString(id)))return true;
                return false;
            }
        }catch(SecurityException ignored){}

        AccessibilityManager manager = c.getSystemService(AccessibilityManager.class);
        if (manager == null) return false;
        for (AccessibilityServiceInfo service : manager.getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK))
            if (component.equals(ComponentName.unflattenFromString(service.getId()))) return true;
        return false;
    }
    @Override protected void onServiceConnected() {
        if (current != null && current != this) current.release();
        release();
        current = this;
        transfer = new ConversationTransfer(this);
        getSharedPreferences("gpt_entry",MODE_PRIVATE).edit()
                .putLong("lastServiceConnection",System.currentTimeMillis()).apply();
        note(this, "服务已连接，等待打开 ChatGPT");
        if(!watchingScreen){
            IntentFilter wake=new IntentFilter(Intent.ACTION_SCREEN_ON);
            wake.addAction(Intent.ACTION_USER_PRESENT);
            registerReceiver(screenOn,wake);
            watchingScreen=true;
        }
        transfer.reconnect();
    }
    @Override public void onAccessibilityEvent(AccessibilityEvent e) {
        if (transfer != null && e != null) transfer.event(e);
    }
    @Override public void onInterrupt() { if (transfer != null) transfer.refresh(); }
    private void release() {
        if (transfer != null) { transfer.detach(); transfer = null; }
        if(watchingScreen){unregisterReceiver(screenOn);watchingScreen=false;}
    }
    @Override public void onDestroy() {
        release();
        if (current == this) current = null;
        super.onDestroy();
    }
    static String pendingExport(){
        return running() ? current.transfer.pendingExport() : null;
    }
    static String claimReceipt(){return running()?current.transfer.claimReceipt():null;}
    static boolean failedImport(MainActivity a,String id,String message){
        return running() && current.transfer.failedImport(a,id,message);
    }
    static boolean deliver(MainActivity a, List<RelayStore.Entry> files, java.util.Set<String> from,String id) {
        return id!=null && id.equals(pendingExport()) && current.transfer.deliver(a, files, from);
    }
}
