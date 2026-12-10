package io.filerelay.ai;

import static org.junit.Assert.*;
import android.content.*;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.provider.DocumentsContract.Document;
import android.provider.OpenableColumns;
import java.io.*;
import java.util.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=33)
public class AttachmentContractTest {
    private RelayStore store;
    @Before public void setUp() { store = new RelayStore(RuntimeEnvironment.getApplication()); }
    private RelayStore.Entry file(String name, String mime) throws IOException {
        File root = new File(RuntimeEnvironment.getApplication().getFilesDir(),"received");
        String id = UUID.randomUUID().toString();
        File dir = new File(root,id); assertTrue(dir.mkdir());
        try(DataOutputStream meta = new DataOutputStream(new FileOutputStream(new File(dir,"meta")))) {
            meta.writeUTF(name); meta.writeUTF(mime);
        }
        try(FileOutputStream data = new FileOutputStream(new File(dir,"payload"))) { data.write(42); }
        return store.get(id);
    }
    @Test public void preservesOfficeImagePdfAndTextMetadata() throws Exception {
        String[][] formats = {
            {"讲义.PDF","application/pdf"},{"草案.doc","application/msword"},
            {"报告.docx","application/vnd.openxmlformats-officedocument.wordprocessingml.document"},
            {"答辩.ppt","application/vnd.ms-powerpoint"},
            {"展示.pptx","application/vnd.openxmlformats-officedocument.presentationml.presentation"},
            {"清单.xls","application/vnd.ms-excel"},
            {"统计.xlsx","application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"},
            {"照片.png","image/png"},{"笔记.txt","text/plain"}
        };
        ShareProvider share = Robolectric.setupContentProvider(ShareProvider.class,RelayStore.SHARE);
        ChatDocuments docs = new ChatDocuments();
        Context context = RuntimeEnvironment.getApplication();
        docs.attachInfo(context,context.getPackageManager().resolveContentProvider(RelayStore.DOCS,0));
        RelayStore.IO.submit(() -> {}).get();
        for (String[] format : formats) {
            assertEquals(format[1],RelayStore.typeFor(format[0],format[1]));
            RelayStore.Entry entry = file(format[0],format[1]);
            assertEquals(format[1],share.getType(entry.shareUri()));
            try(Cursor c=share.query(entry.shareUri(),new String[]{OpenableColumns.DISPLAY_NAME,OpenableColumns.SIZE},null,null,null)) {
                assertTrue(c.moveToFirst()); assertEquals(format[0],c.getString(0)); assertEquals(1,c.getLong(1));
            }
            try(Cursor c=docs.queryDocument(entry.id,new String[]{Document.COLUMN_MIME_TYPE,Document.COLUMN_DISPLAY_NAME})) {
                assertTrue(c.moveToFirst()); assertEquals(format[1],c.getString(0)); assertEquals(format[0],c.getString(1));
            }
        }
    }
    @Test public void sharesFilesInOrderWithReadOnlyGrants() throws Exception {
        RelayStore.Entry png=file("一.png","image/png"), jpg=file("二.jpg","image/jpeg"), txt=file("说明.txt","text/plain");
        List<RelayStore.Entry> selection=Arrays.asList(png,jpg);
        Intent share=Routing.attachments(selection,false);
        assertEquals("image/*",share.getType());
        assertEquals(Intent.ACTION_SEND_MULTIPLE,share.getAction());
        assertEquals(Arrays.asList(png.shareUri(),jpg.shareUri()),share.getParcelableArrayListExtra(Intent.EXTRA_STREAM));
        assertEquals(jpg.shareUri(),share.getClipData().getItemAt(1).getUri());
        assertEquals(Intent.FLAG_GRANT_READ_URI_PERMISSION,share.getFlags());
        assertEquals("*/*",Routing.commonType(Arrays.asList(png,txt,jpg)));
        Intent result=Routing.attachments(Collections.singletonList(txt),true);
        assertEquals(txt.shareUri(),result.getData());assertEquals("text/plain",result.getType());
    }
    @Test public void sameIncomingUriInClipAndExtrasIsImportedOnce() {
        Uri u=Uri.parse("content://example/document/1");
        Intent send=new Intent(Intent.ACTION_SEND).setType("application/pdf").putExtra(Intent.EXTRA_STREAM,u);
        send.setClipData(ClipData.newRawUri("file",u));
        Bundle job=ImportSession.job(send,false);
        assertEquals(Collections.singletonList(u.toString()),job.getStringArrayList("uris"));
    }
    private static android.view.View find(android.view.View view, String label) {
        if (view instanceof android.widget.TextView && label.contentEquals(((android.widget.TextView)view).getText())) return view;
        if (view instanceof android.view.ViewGroup) {
            android.view.ViewGroup group = (android.view.ViewGroup)view;
            for (int i=0; i<group.getChildCount(); i++) {
                android.view.View result = find(group.getChildAt(i),label);
                if (result != null) return result;
            }
        }
        return null;
    }
    @Test public void multiSelectIsOffByDefaultAndIndependentOfMultiTarget(){
        MainActivity activity=Robolectric.buildActivity(MainActivity.class,new Intent(Intent.ACTION_MAIN)).setup().get();
        android.widget.Switch group=(android.widget.Switch)find(activity.getWindow().getDecorView(),"多选附件");
        assertFalse(group.isChecked());
        group.performClick();
        assertTrue(PlusService.multiSelect(activity));
        assertFalse(PlusService.multiTarget(activity));
        android.widget.Switch targets=(android.widget.Switch)find(activity.getWindow().getDecorView(),"多 AI 转发");
        targets.performClick();
        assertTrue(PlusService.multiTarget(activity));
        assertTrue(((android.widget.Switch)find(activity.getWindow().getDecorView(),"多选附件")).isChecked());
    }
    @Test public void recentSelectionShowsAllThreeDestinationsAndForwardsAttachment() throws Exception {
        RelayStore.Entry entry = file("检查资料.pdf","application/pdf");
        MainActivity activity = Robolectric.buildActivity(MainActivity.class,new Intent(Intent.ACTION_MAIN)).setup().get();
        android.view.View root=activity.getWindow().getDecorView();
        ((android.widget.CheckBox)find(root,"检查资料.pdf")).setChecked(true);
        for(String target:Routing.NAMES)assertNull(find(root,target));
        android.widget.Switch mode=(android.widget.Switch)find(root,"多 AI 转发");
        assertFalse(mode.isChecked());mode.setChecked(true);
        for (String target:Routing.NAMES) assertNotNull(find(root,target));
        find(root,"ChatGPT").performClick();
        Intent sent=org.robolectric.Shadows.shadowOf(activity).getNextStartedActivity();
        assertEquals("com.openai.chatgpt",sent.getPackage());
        assertEquals(entry.shareUri(),sent.getParcelableExtra(Intent.EXTRA_STREAM));
        activity.render();
        assertNotNull(find(root,"ChatGPT   ·   上次使用"));
    }
    @Test public void externalPickerHonorsMimeFilterAndReturnsReadAccess() throws Exception {
        RelayStore.Entry pdf=file("可选.pdf","application/pdf");
        file("隐藏.txt","text/plain");
        Intent request=new Intent(Intent.ACTION_GET_CONTENT).addCategory(Intent.CATEGORY_OPENABLE).setType("application/pdf");
        ChatPicker activity=Robolectric.buildActivity(ChatPicker.class,request).setup().get();
        android.view.View root=activity.getWindow().getDecorView();
        assertNull(find(root,"隐藏.txt")); find(root,"可选.pdf").performClick();
        assertEquals(android.app.Activity.RESULT_OK,org.robolectric.Shadows.shadowOf(activity).getResultCode());
        Intent result=org.robolectric.Shadows.shadowOf(activity).getResultIntent();
        assertEquals(pdf.shareUri(),result.getData());
        assertEquals(Intent.FLAG_GRANT_READ_URI_PERMISSION,result.getFlags());
    }
    @Test @Config(sdk=33,qualifiers="night")
    public void systemNightModeUsesDarkBackgroundAndLightReadableText() {
        MainActivity activity=Robolectric.buildActivity(MainActivity.class,new Intent(Intent.ACTION_MAIN)).setup().get();
        android.graphics.drawable.ColorDrawable background=(android.graphics.drawable.ColorDrawable)activity.scroll.getBackground();
        android.widget.TextView title=(android.widget.TextView)find(activity.getWindow().getDecorView(),"AI 文件快传");
        assertEquals(0xff101a17,background.getColor());assertEquals(0xffedf5ef,title.getCurrentTextColor());
    }
    @Test public void cleanupLeavesRecentAndDeletesExpiredOrPartialCopies() throws Exception {
        RelayStore.Entry old=file("旧.txt","text/plain"), current=file("新.txt","text/plain");
        assertTrue(old.file.setLastModified(System.currentTimeMillis()-RelayStore.WEEK-10000));
        File partial=new File(current.file.getParentFile().getParentFile(),".incoming-test");
        assertTrue(partial.mkdir());store.prune();
        assertFalse(partial.exists());assertNull(store.get(old.id));assertNotNull(store.get(current.id));
        store.clear();assertTrue(store.list().isEmpty());
    }
}
