package io.filerelay.ai;
import android.content.*;
import android.net.Uri;
import java.io.*;
import java.util.*;

public final class StorageChecks {
    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
    private static void clearFixture(RelayStore store) {
        try { store.clear(); }
        catch (SecurityException foreignAuthority) {
            // This test runs under the peer UID. Only the product owns the DocumentsProvider.
            require(store.list().isEmpty(), "private fixture data not cleared");
        }
    }
    public static void run(Context base) throws Exception {
        File home = new File(base.getCacheDir(), "storage-test-" + UUID.randomUUID());
        Context local = new ContextWrapper(base) {
            @Override public File getFilesDir() { return home; }
            @Override public Context getApplicationContext() { return this; }
        };
        RelayStore store = new RelayStore(local);
        Uri sample = new Uri.Builder().scheme("content").authority(base.getPackageName()+".samples").appendPath("练习.txt").build();
        Set<String> protect = new HashSet<>();
        try {
            Uri offset=sample.buildUpon().path("/offset.pdf").build();
            RelayStore.Entry pdf=store.copy(offset,UUID.randomUUID().toString(),null,protect,false);
            require(pdf.mime.equals("application/pdf") && pdf.size()>5,"offset or delegated MIME damaged PDF");
            try(FileInputStream contents=new FileInputStream(pdf.file)){
                require(contents.read()=='%',"PDF stream did not start at zero");
            }
            clearFixture(store);
            RelayStore.Entry a = store.copy(sample,UUID.randomUUID().toString(),null,protect,false);
            RelayStore.Entry duplicate = store.copy(sample,UUID.randomUUID().toString(),null,protect,false);
            require(a.id.equals(duplicate.id) && store.list().size()==1,"identical attachment copied twice");
            Uri second = sample.buildUpon().path("/测试 课件.pdf").build();
            RelayStore.Entry b = store.copy(second,UUID.randomUUID().toString(),null,protect,false);
            require(!a.id.equals(b.id),"different files merged");
            Uri big = sample.buildUpon().path("/sparse.bin").build();
            RelayStore.Entry live = store.copy(big,UUID.randomUUID().toString(),null,protect,false);
            require(live.file==null && live.size()==2147483657L,"large file staged or truncated");
            try (android.os.ParcelFileDescriptor one=live.open(); android.os.ParcelFileDescriptor two=live.open()) {
                byte[] spot=new byte[1];
                require(android.system.Os.pread(one.getFileDescriptor(),spot,0,1,2147483656L)==1 && spot[0]==42,"large tail");
                require(android.system.Os.pread(two.getFileDescriptor(),spot,0,1,0)==1 && spot[0]==19,"large head");
            }
            LiveFiles.clear();
            require(store.get("../payload") == null, "invalid document ID");
            try (RandomAccessFile sparse = new RandomAccessFile(a.file,"rw")) { sparse.setLength(RelayStore.CAPACITY); }
            try {
                store.copy(sample,UUID.randomUUID().toString(),null,protect,false);
                throw new AssertionError("fresh outgoing file was evicted");
            } catch (IOException expected) { require(store.list().size() == 2,"partially committed import"); }
            a.file.setLastModified(System.currentTimeMillis()-RelayStore.GRACE-60000);
            protect.add(a.id);
            try {
                store.copy(sample,UUID.randomUUID().toString(),null,protect,false);
                throw new AssertionError("active batch was evicted");
            } catch (IOException expected) { require(store.get(a.id)!=null,"protected item lost"); }
            protect.clear();
            RelayStore.Entry c = store.copy(sample,UUID.randomUUID().toString(),null,protect,false);
            require(store.get(a.id) == null && store.get(b.id)!=null && store.get(c.id)!=null,"capacity cleanup");
            File partial = new File(home,"received/.incoming-abandoned");
            require(partial.mkdir(), "failed to create partial fixture");
            c.file.setLastModified(System.currentTimeMillis()-RelayStore.WEEK-60000);
            store.prune();
            require(!partial.exists() && store.get(c.id)==null && store.get(b.id)!=null,"expiry or partial cleanup");
            clearFixture(store);
            require(store.list().isEmpty(),"manual cleanup");
        } finally { clearFixture(store); new File(home,"received").delete(); home.delete(); }
    }
}
