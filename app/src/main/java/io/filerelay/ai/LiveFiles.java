package io.filerelay.ai;

import android.content.Context;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.ParcelFileDescriptor;
import android.os.ProxyFileDescriptorCallback;
import android.os.SystemClock;
import android.os.storage.StorageManager;
import android.system.ErrnoException;
import android.system.Os;
import android.system.OsConstants;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InterruptedIOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;

/** Process-local, read-only handles. No payload or source URI is persisted. */
final class LiveFiles {
    private static final LinkedHashMap<String,LiveEntry> entries=new LinkedHashMap<>();
    private static Handler worker;

    static synchronized RelayStore.Entry add(Context app,String id,String name,String mime,
            ParcelFileDescriptor source,long bytes) throws IOException {
        if(entries.size()>=RelayStore.MAX_COUNT)throw new IOException("临时文件句柄已满，请稍后再试");
        if(worker==null){
            HandlerThread thread=new HandlerThread("relay-file-reads");thread.start();
            worker=new Handler(thread.getLooper());
        }
        LiveEntry entry=new LiveEntry(app,id,name,mime,source,bytes);
        entries.put(id,entry);
        worker.postDelayed(entry.expire,RelayStore.GRACE);
        return entry;
    }
    static synchronized RelayStore.Entry get(String id){return entries.get(id);}
    static synchronized List<RelayStore.Entry> list(){return new ArrayList<>(entries.values());}
    static synchronized void clear(){
        for(LiveEntry e:entries.values()){
            worker.removeCallbacks(e.expire);
            close(e.source);
        }
        entries.clear();
    }
    private static void close(ParcelFileDescriptor fd){try{fd.close();}catch(IOException ignored){}}

    private static final class LiveEntry extends RelayStore.Entry {
        final Context app;
        final ParcelFileDescriptor source;
        final long bytes;
        volatile long touched=System.currentTimeMillis();
        private long lastUse=SystemClock.elapsedRealtime();
        final Runnable expire=this::expire;
        LiveEntry(Context app,String id,String name,String mime,ParcelFileDescriptor source,long bytes){
            super(id,name,mime,null);
            this.app=app;this.source=source;this.bytes=bytes;
        }
        private void expire(){
            synchronized(LiveFiles.class){
                if(entries.get(id)!=this)return;
                long left=RelayStore.GRACE-(SystemClock.elapsedRealtime()-lastUse);
                if(left>0){worker.postDelayed(expire,left);return;}
                entries.remove(id);close(source);
            }
        }
        @Override void touch(){
            synchronized(LiveFiles.class){touched=System.currentTimeMillis();lastUse=SystemClock.elapsedRealtime();}
        }
        @Override long time(){return touched;}
        @Override long size(){return bytes;}
        @Override ParcelFileDescriptor open() throws FileNotFoundException {
            try {
                final ParcelFileDescriptor reader;
                synchronized(LiveFiles.class){
                    if(entries.get(id)!=this)throw new FileNotFoundException("原文件读取会话已结束");
                    touch();reader=ParcelFileDescriptor.dup(source.getFileDescriptor());
                }
                try {
                    return app.getSystemService(StorageManager.class).openProxyFileDescriptor(
                        ParcelFileDescriptor.MODE_READ_ONLY,new ProxyFileDescriptorCallback(){
                            @Override public long onGetSize(){return bytes;}
                            @Override public int onRead(long offset,int size,byte[] data) throws ErrnoException {
                                if(offset<0)throw new ErrnoException("pread",OsConstants.EINVAL);
                                if(offset>=bytes)return 0;
                                int want=(int)Math.min((long)size,bytes-offset);
                                try {
                                    int got=0;
                                    while(got<want){
                                        int n=Os.pread(reader.getFileDescriptor(),data,got,want-got,offset+got);
                                        if(n==0)break;
                                        got+=n;
                                    }
                                    return got;
                                } catch(InterruptedIOException ex){throw new ErrnoException("pread",OsConstants.EINTR,ex);}
                            }
                            @Override public void onRelease(){close(reader);}
                        },worker);
                } catch(IOException | RuntimeException ex){close(reader);throw ex;}
            } catch(IOException | RuntimeException ex){
                FileNotFoundException problem=new FileNotFoundException("原文件暂不可读，请在聊天应用重新选择");
                problem.initCause(ex);throw problem;
            }
        }
    }
    private LiveFiles(){}
}
