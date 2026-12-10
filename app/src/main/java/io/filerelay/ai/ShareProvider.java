package io.filerelay.ai;

import android.content.*;
import android.database.*;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;
import java.io.FileNotFoundException;
import java.util.List;

public class ShareProvider extends ContentProvider {
    @Override public boolean onCreate() { return true; }
    private RelayStore.Entry find(Uri uri) {
        List<String> parts = uri.getPathSegments();
        if (parts.size() != 2) return null;
        RelayStore.Entry e = new RelayStore(getContext()).get(parts.get(0));
        return e != null && e.name.equals(parts.get(1)) ? e : null;
    }
    @Override public Cursor query(Uri uri, String[] cols, String selection, String[] args, String sort) {
        if (cols == null) cols = new String[]{OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE};
        MatrixCursor cursor = new MatrixCursor(cols);
        RelayStore.Entry e = find(uri);
        if (e != null) {
            MatrixCursor.RowBuilder row = cursor.newRow();
            for (String c : cols) row.add(OpenableColumns.DISPLAY_NAME.equals(c) ? e.name :
                    OpenableColumns.SIZE.equals(c) ? e.size() : null);
        }
        return cursor;
    }
    @Override public String getType(Uri u) { RelayStore.Entry e = find(u); return e == null ? null : e.mime; }
    @Override public ParcelFileDescriptor openFile(Uri u, String mode) throws FileNotFoundException {
        RelayStore.Entry e = find(u);
        if (e == null || !"r".equals(mode)) throw new FileNotFoundException();
        return e.open();
    }
    @Override public Uri insert(Uri u, ContentValues v) { throw new UnsupportedOperationException(); }
    @Override public int update(Uri u, ContentValues v, String s, String[] a) { throw new UnsupportedOperationException(); }
    @Override public int delete(Uri u, String s, String[] a) { throw new UnsupportedOperationException(); }
}
