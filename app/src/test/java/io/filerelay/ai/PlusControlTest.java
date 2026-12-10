package io.filerelay.ai;

import static org.junit.Assert.*;
import android.content.*;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.provider.DocumentsContract;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=34)
public class PlusControlTest {
    @Test public void labelsNeverSelectChatRecipientOrSend(){
        assertTrue(AttachmentControls.equalsLabel(" 上传文件 ",AttachmentControls.UPLOAD));
        assertFalse(AttachmentControls.equalsLabel("发送",AttachmentControls.OPEN_WITH));
        assertFalse(AttachmentControls.equalsLabel("转发给朋友",AttachmentControls.OPEN_WITH));
        assertFalse(AttachmentControls.equalsLabel("发给好友",AttachmentControls.FILE));
        assertEquals(-1,PlusService.ai("example.app"));
    }
    @Test public void currentRootContainsOnlySelectedFileAndExpires() throws Exception {
        Context c=RuntimeEnvironment.getApplication();
        ChatDocuments d=new ChatDocuments();
        d.attachInfo(c,c.getPackageManager().resolveContentProvider(RelayStore.DOCS,0));
        RelayStore.IO.submit(()->{}).get();
        RelayStore store=new RelayStore(c);
        Bitmap page=Bitmap.createBitmap(32,32,Bitmap.Config.ARGB_8888);
        RelayStore.Entry a=store.saveScreenshot(page), b=store.saveScreenshot(page);
        assertNotEquals(a.id,b.id);
        String draft=ChatDocuments.publish(c,b,Routing.PACKAGES[2]);
        assertTrue(draft.endsWith(".png"));
        assertEquals(b.id,DraftDocument.parse(draft).entry);
        assertTrue(DraftDocument.parse(draft).accepts(Routing.PACKAGES[2]));
        assertFalse(DraftDocument.parse(draft).accepts(Routing.PACKAGES[1]));
        assertNotEquals(draft,DraftDocument.issue(b.id,Routing.PACKAGES[2],b.name));
        String legacy="draft:2:"+java.util.UUID.randomUUID()+":"+b.id;
        assertEquals(b.id,DraftDocument.parse(legacy).entry);
        assertTrue(DraftDocument.parse(legacy).accepts(Routing.PACKAGES[2]));
        try(Cursor cur=d.queryChildDocuments(ChatDocuments.LIVE,new String[]{DocumentsContract.Document.COLUMN_DOCUMENT_ID},(String)null)){
            assertEquals(1,cur.getCount());assertTrue(cur.moveToFirst());assertEquals(draft,cur.getString(0));
        }
        assertTrue(d.isChildDocument(ChatDocuments.LIVE,draft));assertFalse(d.isChildDocument(ChatDocuments.LIVE,a.id));
        ChatDocuments.publish(c,a,Routing.PACKAGES[0]);
        try(Cursor old=d.queryDocument(draft,new String[]{android.provider.OpenableColumns.DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_MIME_TYPE,android.provider.OpenableColumns.SIZE})){
            assertTrue(old.moveToFirst());assertEquals(b.name,old.getString(0));
            assertEquals("image/png",old.getString(1));assertEquals(b.size(),old.getLong(2));
        }
        ChatDocuments.publish(c,null,"");
        assertFalse(d.isChildDocument(ChatDocuments.LIVE,draft));assertNotNull(store.get(b.id));
    }
}
