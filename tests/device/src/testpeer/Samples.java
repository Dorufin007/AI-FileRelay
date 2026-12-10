package testpeer;
import android.content.*;
import android.database.*;
import android.net.Uri;
import android.os.*;
import android.provider.OpenableColumns;
import java.io.*;
import java.nio.charset.StandardCharsets;

public class Samples extends ContentProvider {
    static final String[] NAMES={"测试 课件.pdf","练习.txt"};
    static byte[] bytes(String name) { return (name.endsWith(".pdf") ? "%PDF-1.4\nrelay-test\n%%EOF" : "测试附件\nbyte-for-byte").getBytes(StandardCharsets.UTF_8); }
    @Override public boolean onCreate() { return true; }
    @Override public String getType(Uri u) { return u.getLastPathSegment().endsWith(".pdf") && !"offset.pdf".equals(u.getLastPathSegment()) ? "application/pdf" : "text/plain"; }
    @Override public Cursor query(Uri u,String[] p,String s,String[] a,String sort) {
        if(p==null) p=new String[]{OpenableColumns.DISPLAY_NAME,OpenableColumns.SIZE};
        MatrixCursor c=new MatrixCursor(p); MatrixCursor.RowBuilder row=c.newRow();
        for(String col:p) row.add(col.equals(OpenableColumns.DISPLAY_NAME) ? u.getLastPathSegment() : ("sparse.bin".equals(u.getLastPathSegment()) ? 2147483657L : bytes(u.getLastPathSegment()).length));
        return c;
    }
    @Override public ParcelFileDescriptor openFile(Uri u,String mode) throws FileNotFoundException {
        try {
            if ("sparse.bin".equals(u.getLastPathSegment())) {
                File sparse=new File(getContext().getCacheDir(),"sparse");
                try (RandomAccessFile raf=new RandomAccessFile(sparse,"rw")) {
                    raf.setLength(2147483657L); raf.write(19); raf.seek(2147483656L); raf.write(42);
                }
                return ParcelFileDescriptor.open(sparse,ParcelFileDescriptor.MODE_READ_ONLY);
            }
            File f=new File(getContext().getCacheDir(), u.getLastPathSegment().endsWith(".pdf")?"pdf":"txt");
            try(FileOutputStream out=new FileOutputStream(f)){out.write(bytes(u.getLastPathSegment()));}
            ParcelFileDescriptor out=ParcelFileDescriptor.open(f,ParcelFileDescriptor.MODE_READ_ONLY);
            if("offset.pdf".equals(u.getLastPathSegment()))try {
                android.system.Os.lseek(out.getFileDescriptor(),0,android.system.OsConstants.SEEK_END);
            }catch(android.system.ErrnoException ex){out.close();throw new IOException(ex);}
            return out;
        } catch(IOException e){ throw new FileNotFoundException(e.toString()); }
    }
    @Override public Uri insert(Uri u, ContentValues v){throw new UnsupportedOperationException();}
    @Override public int delete(Uri u,String s,String[]a){throw new UnsupportedOperationException();}
    @Override public int update(Uri u,ContentValues v,String s,String[]a){throw new UnsupportedOperationException();}
}
