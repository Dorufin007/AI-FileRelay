package io.filerelay.ai;

import android.database.*;
import android.os.*;
import android.provider.*;
import android.provider.DocumentsContract.Document;
import android.provider.DocumentsContract.Root;
import java.io.FileNotFoundException;

public class ChatDocuments extends DocumentsProvider {
    static final String ROOT = "chat";
    static final String LIVE = "current", LIVE_TITLE = "本次聊天附件";
    private String currentDocument() {
        android.content.SharedPreferences p=getContext().getSharedPreferences("selection",0);
        return p.getLong("until",0)>=System.currentTimeMillis() ? p.getString("document","") : "";
    }
    static synchronized String publish(android.content.Context c, RelayStore.Entry e, String host) {
        String document=e==null?"":DraftDocument.issue(e.id,host,e.name);
        android.content.SharedPreferences.Editor edit=c.getSharedPreferences("selection",0).edit().clear();
        if(e!=null)edit.putString("document",document).putLong("until",System.currentTimeMillis()+120000);
        edit.apply();
        c.getContentResolver().notifyChange(DocumentsContract.buildChildDocumentsUri(RelayStore.DOCS,LIVE),null);
        return document;
    }
    private static synchronized void noteRead(android.content.Context context,String id,String caller){
        if(!id.equals(context.getSharedPreferences("selection",0).getString("document","")))return;
        context.getSharedPreferences("last_ai_read",0).edit().putString("id",id)
                .putString("caller",caller).putLong("time",System.currentTimeMillis()).apply();
    }
    private static final String[] ROOT_COLS = { Root.COLUMN_ROOT_ID, Root.COLUMN_DOCUMENT_ID, Root.COLUMN_TITLE,
        Root.COLUMN_FLAGS, Root.COLUMN_ICON, Root.COLUMN_MIME_TYPES };
    private static final String[] FILE_COLS = { Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME,
        Document.COLUMN_MIME_TYPE, Document.COLUMN_FLAGS, Document.COLUMN_SIZE, Document.COLUMN_LAST_MODIFIED };
    private RelayStore store;
    @Override public boolean onCreate() {
        store = new RelayStore(getContext());
        RelayStore.IO.execute(store::prune);
        return true;
    }
    @Override public Cursor queryRoots(String[] projection) {
        MatrixCursor c = new MatrixCursor(projection == null ? ROOT_COLS : projection);
        c.newRow().add(Root.COLUMN_ROOT_ID, ROOT).add(Root.COLUMN_DOCUMENT_ID, ROOT)
          .add(Root.COLUMN_TITLE, "聊天文件").add(Root.COLUMN_MIME_TYPES, "*/*")
          .add(Root.COLUMN_FLAGS, Root.FLAG_LOCAL_ONLY | Root.FLAG_SUPPORTS_RECENTS | Root.FLAG_SUPPORTS_IS_CHILD)
          .add(Root.COLUMN_ICON, R.drawable.ic_relay);
        c.newRow().add(Root.COLUMN_ROOT_ID, LIVE).add(Root.COLUMN_DOCUMENT_ID, LIVE)
          .add(Root.COLUMN_TITLE, LIVE_TITLE).add(Root.COLUMN_MIME_TYPES, "*/*")
          .add(Root.COLUMN_FLAGS, Root.FLAG_LOCAL_ONLY | Root.FLAG_SUPPORTS_IS_CHILD).add(Root.COLUMN_ICON, R.drawable.ic_relay);
        return c;
    }
    private MatrixCursor files(String[] p) { return new MatrixCursor(p == null ? FILE_COLS : p); }
    private void add(MatrixCursor c, RelayStore.Entry e,String document) {
        c.newRow().add(Document.COLUMN_DOCUMENT_ID, document).add(Document.COLUMN_DISPLAY_NAME, e.name)
            .add(Document.COLUMN_MIME_TYPE, e.mime).add(Document.COLUMN_SIZE, e.size())
            .add(Document.COLUMN_LAST_MODIFIED, e.time()).add(Document.COLUMN_FLAGS, 0);
    }
    @Override public Cursor queryDocument(String id, String[] p) throws FileNotFoundException {
        MatrixCursor c = files(p);
        if (ROOT.equals(id) || LIVE.equals(id)) {
            c.newRow().add(Document.COLUMN_DOCUMENT_ID, id).add(Document.COLUMN_DISPLAY_NAME, LIVE.equals(id) ? LIVE_TITLE : "聊天文件")
             .add(Document.COLUMN_MIME_TYPE, Document.MIME_TYPE_DIR).add(Document.COLUMN_FLAGS, 0);
        } else { add(c, require(id),id); }
        return c;
    }
    @Override public Cursor queryChildDocuments(String parent, String[] p, String sort) throws FileNotFoundException {
        if (LIVE.equals(parent)) {
            MatrixCursor c = files(p);
            DraftDocument current=DraftDocument.parse(currentDocument());
            RelayStore.Entry entry=current==null?null:store.get(current.entry);
            if(entry!=null)add(c,entry,current.id);
            c.setNotificationUri(getContext().getContentResolver(), DocumentsContract.buildChildDocumentsUri(RelayStore.DOCS, LIVE));
            return c;
        }
        if (!ROOT.equals(parent)) throw new FileNotFoundException();
        MatrixCursor c = files(p);
        for (RelayStore.Entry e : store.list()) if (System.currentTimeMillis() - e.time() <= RelayStore.WEEK) add(c,e,e.id);
        c.setNotificationUri(getContext().getContentResolver(), DocumentsContract.buildChildDocumentsUri(RelayStore.DOCS, ROOT));
        return c;
    }
    @Override public Cursor queryRecentDocuments(String root, String[] p) throws FileNotFoundException {
        return queryChildDocuments(root, p, (String)null);
    }
    @Override public boolean isChildDocument(String parent, String child) {
        if (LIVE.equals(parent))return child!=null && !child.isEmpty() && child.equals(currentDocument());
        return ROOT.equals(parent) && store.get(child) != null;
    }
    private RelayStore.Entry require(String id) throws FileNotFoundException {
        DraftDocument draft=DraftDocument.parse(id);
        RelayStore.Entry e=store.get(draft==null?id:draft.entry);
        if (e == null || System.currentTimeMillis() - e.time() > RelayStore.WEEK) throw new FileNotFoundException();
        return e;
    }
    @Override public ParcelFileDescriptor openDocument(String id, String mode, CancellationSignal cancel) throws FileNotFoundException {
        if (!"r".equals(mode)) throw new FileNotFoundException();
        String caller;
        try{caller=getCallingPackage();}catch(SecurityException unavailable){caller=null;}
        DraftDocument draft=DraftDocument.parse(id);
        if(draft!=null && caller==null){
            String[] packages=getContext().getPackageManager().getPackagesForUid(android.os.Binder.getCallingUid());
            if(packages!=null)for(String candidate:packages){
                if(draft.accepts(candidate)){caller=candidate;break;}
            }
        }
        if(draft!=null && !draft.accepts(caller)){
            // DocumentsUI may open a preview before returning the URI. Only the system
            // document manager and the bound AI can read this particular draft.
            if(PlusService.ai(caller)>=0 || getContext().checkCallingOrSelfPermission("android.permission.MANAGE_DOCUMENTS")
                    !=android.content.pm.PackageManager.PERMISSION_GRANTED)throw new FileNotFoundException("附件属于另一对话应用");
        }
        ParcelFileDescriptor reader=require(id).open();
        if(draft!=null && draft.accepts(caller)){
            noteRead(getContext(),id,caller);
            PlusService.documentRead(id);
        }
        return reader;
    }
}
