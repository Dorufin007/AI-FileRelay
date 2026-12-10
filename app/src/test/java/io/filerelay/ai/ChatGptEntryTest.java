package io.filerelay.ai;

import android.content.*;
import android.content.pm.ActivityInfo;
import android.graphics.Rect;
import android.os.Looper;
import android.view.*;
import android.view.accessibility.*;
import android.widget.*;
import java.time.Duration;
import java.util.*;
import org.junit.*;
import static org.junit.Assert.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.Config;
import org.robolectric.shadow.api.Shadow;
import org.robolectric.shadows.ShadowWindowManagerImpl;
import org.robolectric.shadows.ShadowPackageManager;
import org.robolectric.shadows.ShadowAccessibilityWindowInfo;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=34)
public class ChatGptEntryTest {
    public static class Host extends PlusService {
        AccessibilityNodeInfo active;
        int lastCapture=-1;
        @Override public void takeScreenshotOfWindow(int id,java.util.concurrent.Executor executor,
                android.accessibilityservice.AccessibilityService.TakeScreenshotCallback callback) { lastCapture=id; }
        List<AccessibilityWindowInfo> windows=Collections.emptyList();
        @Override public AccessibilityNodeInfo getRootInActiveWindow(){return active;}
        @Override public List<AccessibilityWindowInfo> getWindows(){return windows;}
    }
    // Represents a window's Android text-search index. There is no traversable child in the
    // activity root, as can happen when the controls are exposed only by a popup window.
    static class IndexedRoot extends AccessibilityNodeInfo {
        final List<AccessibilityNodeInfo> rows = new ArrayList<>();
        IndexedRoot(String... labels){
            for(String label:labels){
                AccessibilityNodeInfo row=AccessibilityNodeInfo.obtain();
                row.setContentDescription(label);row.setVisibleToUser(true);rows.add(row);
            }
        }
        @Override public List<AccessibilityNodeInfo> findAccessibilityNodeInfosByText(String part){
            List<AccessibilityNodeInfo> found=new ArrayList<>();
            for(AccessibilityNodeInfo n:rows)if(n.getContentDescription().toString().contains(part))found.add(n);
            return found;
        }
    }
    @Test public void productionMenuCanBelongToSeparateWindow(){
        IndexedRoot popup=new IndexedRoot("拍照，按钮","照片，按钮","文件，按钮","插件，按钮");
        List<AccessibilityNodeInfo> windows=Arrays.asList(popup,new IndexedRoot("对话"));
        assertTrue(EntryWindows.hasSourceMenu(windows));
        assertEquals("文件，按钮",EntryWindows.fileAction(windows).getContentDescription());
        assertFalse(EntryWindows.hasSourceMenu(Collections.singletonList(new IndexedRoot("消息中提到文件和照片"))));
    }
    @Test public void coldUploadActionWinsOverIndexedHeading(){
        AccessibilityNodeInfo upload=AccessibilityNodeInfo.obtain();
        upload.setContentDescription("上传文件，按钮");upload.setVisibleToUser(true);
        IndexedRoot sheet=new IndexedRoot("添加文件","最近"){
            @Override public int getChildCount(){return 1;}
            @Override public AccessibilityNodeInfo getChild(int index){return index==0?upload:null;}
        };
        assertSame(upload,EntryWindows.fileAction(Collections.singletonList(sheet)));
    }
    @Test public void uploadPageAlsoShowsBothSources(){
        IndexedRoot page=new IndexedRoot("添加文件","上传文件","最近");
        assertTrue(EntryWindows.hasSourceMenu(Collections.singletonList(page)));
        assertEquals("上传文件",EntryWindows.fileAction(Collections.singletonList(page)).getContentDescription());
    }
    @Test public void unlabelledComposerHitIsLimitedToItsRegion(){
        Rect app=new Rect(0,0,710,1460);
        assertTrue(EntryWindows.insideComposer(new Rect(42,1255,104,1316), app,2f));
        assertFalse(EntryWindows.insideComposer(new Rect(594,1255,665,1316),app,2f));
        assertFalse(EntryWindows.insideComposer(new Rect(42,1400,104,1459),app,2f));
    }
    private static void window(ConversationTransfer transfer,String pkg){
        AccessibilityEvent e=AccessibilityEvent.obtain(AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED);
        e.setPackageName(pkg);e.setClassName(pkg+".MainActivity");transfer.event(e);
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(460));
    }
    private Button button(Host host,String label){
        ShadowWindowManagerImpl wm=Shadow.extract(host.getSystemService(WindowManager.class));
        for(View v:wm.getViews()) if(v instanceof LinearLayout){
            LinearLayout box=(LinearLayout)v;
            for(int n=0;n<box.getChildCount();n++){
                View row=box.getChildAt(n);
                if(row instanceof Button && label.contentEquals(((Button)row).getText()))return (Button)row;
            }
        }
        return null;
    }
    private void chooseFile(Host host){
        button(host,"添加附件").performClick();
        Button explicit=button(host,"添加文件");
        if(explicit!=null)explicit.performClick();
    }
    private void installLauncher(Host host,String pkg) {
        ShadowPackageManager pm=Shadows.shadowOf(host.getPackageManager());
        ComponentName id=new ComponentName(pkg,pkg+".Launcher");
        ActivityInfo activity=pm.addActivityIfNotPresent(id);
        activity.exported=true;
        IntentFilter filter=new IntentFilter(Intent.ACTION_MAIN);filter.addCategory(Intent.CATEGORY_LAUNCHER);
        pm.addIntentFilterForActivity(id,filter);
    }
    @Test public void entryAndSourceMenuShareOneRegisteredWindowBeforeFirstDraw(){
        Host host=Robolectric.buildService(Host.class).create().get();
        TransferPanel panel=new TransferPanel(host,()->{});
        ShadowWindowManagerImpl manager=Shadow.extract(host.getSystemService(WindowManager.class));
        int initial=manager.getViews().size();
        panel.show("verify-entry-deep",new String[]{"聊天附件"},i->{});
        View added=manager.getViews().get(initial);
        panel.show("sources",new String[]{"微信","QQ"},i->{});
        assertEquals(initial+1,manager.getViews().size());
        assertSame(added,button(host,"QQ").getRootView());
        panel.hide();assertEquals(initial,manager.getViews().size());
    }
    @Test public void matchingFocusedWindowEventWorksBeforeGptOrQqPublishesItsRoot(){
        Host host=Robolectric.buildService(Host.class).create().get();
        AccessibilityNodeInfo old=AccessibilityNodeInfo.obtain();
        old.setPackageName("test.previous");
        AccessibilityWindowInfo previous=AccessibilityWindowInfo.obtain(),focused=AccessibilityWindowInfo.obtain();
        ShadowAccessibilityWindowInfo p=Shadow.extract(previous),f=Shadow.extract(focused);
        p.setType(AccessibilityWindowInfo.TYPE_APPLICATION);p.setId(4);p.setRoot(old);
        Shadows.shadowOf(old).setAccessibilityWindowInfo(previous);
        f.setType(AccessibilityWindowInfo.TYPE_APPLICATION);f.setId(5);f.setFocused(true);
        host.windows=Arrays.asList(focused,previous);
        for(String pkg:Arrays.asList(Routing.PACKAGES[0],PlusService.QQ)){
            assertEquals(pkg,EntryWindows.entryForeground(host,old,"test.previous",pkg,5));
            assertEquals("",EntryWindows.entryForeground(host,old,"test.previous",pkg,6));
        }
    }
    @Test public void lostQqOverlayRecreatesBothPrimaryActions(){
        Host host=Robolectric.buildService(Host.class).create().get();
        WindowManager windows=host.getSystemService(WindowManager.class);
        ShadowWindowManagerImpl manager=Shadow.extract(windows);
        TransferPanel panel=new TransferPanel(host,()->{});
        String key="chat-actions-"+PlusService.QQ;
        String[] actions={"添加附件","截取当前画面","取消选择"};
        panel.show(key,"QQ 附件",actions,i->{});
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(450));
        View first=button(host,"截取当前画面").getRootView();
        windows.removeViewImmediate(first);
        panel.show(key,"QQ 附件",actions,i->{});
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(450));
        assertFalse(manager.getViews().contains(first));
        assertNotNull(button(host,"添加附件"));assertNotNull(button(host,"截取当前画面"));
        assertNull(button(host,"取消选择"));
        panel.hide();
    }
    @Test public void switchingAiInvalidatesThePendingExportBeforeAnotherClick(){
        Host host=Robolectric.buildService(Host.class).create().get();
        installLauncher(host,PlusService.WECHAT);installLauncher(host,PlusService.QQ);
        ConversationTransfer transfer=new ConversationTransfer(host);
        window(transfer,Routing.PACKAGES[1]);
        button(host,"聊天附件").performClick();button(host,"微信").performClick();
        window(transfer,PlusService.WECHAT);chooseFile(host);
        String pending=transfer.pendingExport();assertNotNull(pending);
        window(transfer,Routing.PACKAGES[2]);assertNotNull(button(host,"聊天附件"));
        assertNull(transfer.pendingExport());
        button(host,"聊天附件").performClick();button(host,"QQ").performClick();
        assertNull(transfer.pendingExport());
        window(transfer,PlusService.QQ);chooseFile(host);
        assertNotEquals(pending,transfer.pendingExport());
        window(transfer,Routing.PACKAGES[1]);assertNotNull(button(host,"聊天附件"));
        transfer.close();transfer.detach();
    }
    @Test public void silentSwitchAfterInstallerShowsEveryAiEntryAndBothSources(){
        for(String ai:Routing.PACKAGES)for(String source:Arrays.asList(PlusService.WECHAT,PlusService.QQ)){
            Host host=Robolectric.buildService(Host.class).create().get();
            installLauncher(host,source);
            AccessibilityNodeInfo installer=AccessibilityNodeInfo.obtain();
            installer.setPackageName("com.android.packageinstaller");
            host.active=installer;
            ConversationTransfer transfer=new ConversationTransfer(host);
            transfer.reconnect();
            Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(45));
            assertNull(button(host,"聊天附件"));
            AccessibilityNodeInfo chat=AccessibilityNodeInfo.obtain();chat.setPackageName(ai);
            host.active=chat;
            Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(1500));
            assertNotNull(ai,button(host,"聊天附件"));
            button(host,"聊天附件").performClick();
            button(host,source.equals(PlusService.QQ)?"QQ":"微信").performClick();
            Intent request=Shadows.shadowOf((android.app.Application)host.getApplication()).getNextStartedActivity();
            assertNotNull(request);assertEquals(source,request.getComponent().getPackageName());
            transfer.close();transfer.detach();
        }
    }
    @Test public void sourceTapsLaunchSelectedPackageImmediatelyWithoutAnyFilePicker() {
        for(String pkg:Arrays.asList(PlusService.WECHAT,PlusService.QQ)){
            Host host=Robolectric.buildService(Host.class).create().get();
            installLauncher(host,pkg);
            ConversationTransfer transfer=new ConversationTransfer(host);
            window(transfer,"com.openai.chatgpt");
            Button entry=button(host,"聊天附件");Object existingWindow=entry.getRootView();
            entry.performClick();
            Button source=button(host,pkg.equals(PlusService.WECHAT)?"微信":"QQ");
            assertSame(existingWindow,source.getRootView());
            source.performClick();
            Intent request=Shadows.shadowOf((android.app.Application)host.getApplication()).getNextStartedActivity();
            assertNotNull("No launch Intent after pressing "+pkg,request);
            assertEquals(pkg,request.getComponent().getPackageName());
            // If the OEM accepts the request but keeps the user on GPT, they can retry or dismiss.
            Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(2500));
            assertNotNull(button(host,pkg.equals(PlusService.WECHAT)?"重试打开微信":"重试打开QQ"));
            button(host,"取消").performClick();
            Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(180));
            assertNotNull(button(host,"聊天附件"));
            transfer.close();
        }
    }
    @Test public void keyboardFocusKeepsSourceChoicesOnChatGpt() {
        Host host=Robolectric.buildService(Host.class).create().get();
        ConversationTransfer transfer=new ConversationTransfer(host);
        window(transfer,"com.openai.chatgpt");button(host,"聊天附件").performClick();
        AccessibilityNodeInfo gpt=AccessibilityNodeInfo.obtain();gpt.setPackageName("com.openai.chatgpt");
        AccessibilityNodeInfo ime=AccessibilityNodeInfo.obtain();ime.setPackageName("test.keyboard");
        AccessibilityWindowInfo app=AccessibilityWindowInfo.obtain(), keyboard=AccessibilityWindowInfo.obtain();
        ShadowAccessibilityWindowInfo a=Shadow.extract(app), k=Shadow.extract(keyboard);
        a.setType(AccessibilityWindowInfo.TYPE_APPLICATION);a.setId(1);a.setRoot(gpt);a.setFocused(true);
        k.setType(AccessibilityWindowInfo.TYPE_INPUT_METHOD);k.setId(2);k.setRoot(ime);
        Shadows.shadowOf(ime).setAccessibilityWindowInfo(keyboard);
        host.windows=Arrays.asList(keyboard,app);host.active=ime;
        window(transfer,"test.keyboard");
        assertNotNull(button(host,"微信"));assertNotNull(button(host,"QQ"));
        transfer.close();
    }
    @Test public void unclaimedFileFromTheSameChatAppDoesNotReturnToTheAi() throws Exception {
        Host host=Robolectric.buildService(Host.class).create().get();
        installLauncher(host,PlusService.WECHAT);installLauncher(host,"com.openai.chatgpt");
        ConversationTransfer transfer=new ConversationTransfer(host);
        window(transfer,"com.openai.chatgpt");
        button(host,"聊天附件").performClick();button(host,"微信").performClick();
        assertEquals(PlusService.WECHAT,Shadows.shadowOf(host.getApplication()).getNextStartedActivity().getComponent().getPackageName());
        window(transfer,PlusService.WECHAT);
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(500));
        chooseFile(host);
        RelayStore.Entry original=new RelayStore(host).saveScreenshot(android.graphics.Bitmap.createBitmap(24,24,android.graphics.Bitmap.Config.ARGB_8888));
        MainActivity receiver=Robolectric.buildActivity(MainActivity.class).create().get();
        assertFalse(transfer.deliver(receiver,Collections.singletonList(original),Collections.singleton(PlusService.WECHAT)));
        assertNull(Shadows.shadowOf(host.getApplication()).getNextStartedActivity());
        transfer.close();
    }
    @Test public void returningToChatGptBeforeExportRestoresEntryAndDropsStaleRequest() {
        Host host=Robolectric.buildService(Host.class).create().get();
        installLauncher(host,PlusService.WECHAT);
        ConversationTransfer transfer=new ConversationTransfer(host);
        window(transfer,Routing.PACKAGES[0]);button(host,"聊天附件").performClick();
        button(host,"微信").performClick();window(transfer,PlusService.WECHAT);
        chooseFile(host);
        assertNotNull(button(host,"重试"));
        String first=transfer.pendingExport();assertNotNull(first);
        button(host,"重试").performClick();
        assertNotEquals(first,transfer.pendingExport());
        assertNotEquals(first,transfer.pendingExport());
        window(transfer,Routing.PACKAGES[0]);
        assertNotNull(button(host,"聊天附件"));
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(3));
        assertNull(transfer.pendingExport());
        transfer.close();
    }
    @Test public void accountChooserAndServiceRebindPreserveTheChatChoice(){
        Host host=Robolectric.buildService(Host.class).create().get();
        installLauncher(host,PlusService.WECHAT);
        ConversationTransfer t=new ConversationTransfer(host);
        window(t,Routing.PACKAGES[0]);button(host,"聊天附件").performClick();button(host,"微信").performClick();
        assertNull(button(host,"截取当前画面"));
        window(t,"android");
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(32));
        assertNull(button(host,"添加附件"));assertEquals(-1,host.lastCapture);
        window(t,PlusService.WECHAT);window(t,Routing.PACKAGES[0]);window(t,PlusService.WECHAT);
        assertNotNull(button(host,"添加附件"));
        t.detach();t=new ConversationTransfer(host);t.reconnect();window(t,PlusService.WECHAT);
        assertNull(button(host,"添加附件"));assertEquals(-1,host.lastCapture);
        button(host,"取消").performClick();
        assertNull(host.getSharedPreferences("active_chat_choice",0).getString("chat",null));
        t.close();
    }
    @Test public void captureUsesTheChatWindowWhenTheKeyboardIsActiveEvenWithoutAFile(){
        Host host=Robolectric.buildService(Host.class).create().get();
        installLauncher(host,PlusService.WECHAT);
        ConversationTransfer t=new ConversationTransfer(host);
        window(t,Routing.PACKAGES[0]);button(host,"聊天附件").performClick();button(host,"微信").performClick();
        AccessibilityNodeInfo wx=AccessibilityNodeInfo.obtain(),ime=AccessibilityNodeInfo.obtain();
        wx.setPackageName(PlusService.WECHAT);wx.setText("一条聊天消息");ime.setPackageName("test.keyboard");
        AccessibilityWindowInfo app=AccessibilityWindowInfo.obtain(), keyboard=AccessibilityWindowInfo.obtain();
        ShadowAccessibilityWindowInfo a=Shadow.extract(app), k=Shadow.extract(keyboard);
        a.setType(AccessibilityWindowInfo.TYPE_APPLICATION);a.setId(11);a.setRoot(wx);a.setFocused(true);
        k.setType(AccessibilityWindowInfo.TYPE_INPUT_METHOD);k.setId(12);k.setRoot(ime);
        Shadows.shadowOf(wx).setAccessibilityWindowInfo(app);Shadows.shadowOf(ime).setAccessibilityWindowInfo(keyboard);
        host.windows=Arrays.asList(keyboard,app);host.active=ime;window(t,"test.keyboard");
        assertEquals(-1,host.lastCapture);
        button(host,"截取当前画面").performClick();assertEquals(11,host.lastCapture);t.close();
    }
    @Test public void missingChatKeepsTheSourceMenuAvailable() {
        Host host=Robolectric.buildService(Host.class).create().get();
        ConversationTransfer transfer=new ConversationTransfer(host);
        window(transfer,"com.openai.chatgpt");button(host,"聊天附件").performClick();
        button(host,"微信").performClick();
        assertNotNull(button(host,"QQ"));assertNotNull(button(host,"微信"));
        transfer.close();
    }
    @Test public void nativePlusOpensBothSourcesWithoutReadableMenuLabels(){
        Host host=Robolectric.buildService(Host.class).create().get();
        ConversationTransfer transfer=new ConversationTransfer(host);
        window(transfer,"com.openai.chatgpt");
        AccessibilityEvent click=AccessibilityEvent.obtain(AccessibilityEvent.TYPE_VIEW_CLICKED);
        click.setPackageName("com.openai.chatgpt");click.getText().add("＋");transfer.event(click);
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(450));
        assertNotNull(button(host,"微信"));assertNotNull(button(host,"QQ"));
        transfer.close();
    }
    @Test public void sideEntryShowsBothSourcesEvenWhenNoNodesOrClickEventsAreExposed(){
        Host host=Robolectric.buildService(Host.class).create().get();
        ConversationTransfer transfer=new ConversationTransfer(host);
        window(transfer,"com.openai.chatgpt");
        assertNotNull(button(host,"聊天附件"));
        button(host,"聊天附件").performClick();
        assertNotNull(button(host,"微信"));assertNotNull(button(host,"QQ"));
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(5));
        assertNotNull(button(host,"微信"));
        window(transfer,"example.other");assertNull(button(host,"微信"));
        transfer.close();
    }
}
