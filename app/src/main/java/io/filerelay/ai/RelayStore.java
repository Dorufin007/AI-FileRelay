package io.filerelay.ai;

import android.content.ContentResolver;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.DocumentsContract;
import android.provider.OpenableColumns;
import android.webkit.MimeTypeMap;
import java.io.*;
import java.util.*;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Pattern;

final class RelayStore {
    static final String DOCS = "io.filerelay.ai.documents", SHARE = "io.filerelay.ai.share";
    static final long MB = 1024L * 1024, SINGLE = 200 * MB, CAPACITY = 512 * MB;
    static final long WEEK = 7L * 24 * 3600 * 1000, GRACE = 15 * 60 * 1000L;
    static final int MAX_COUNT = 100;
    static final ExecutorService IO = Executors.newSingleThreadExecutor();
    private static final Pattern ID = Pattern.compile("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}");
    private final File root;
    private final Context app;

    RelayStore(Context c) {
        app = c.getApplicationContext();
        root = new File(app.getFilesDir(), "received");
        root.mkdirs();
    }
    static class Entry {
        final String id, name, mime;
        final File file;
        Entry(String id, String name, String mime, File file) {
            this.id = id; this.name = name; this.mime = mime; this.file = file;
        }
        Uri shareUri() {
            return new Uri.Builder().scheme("content").authority(SHARE).appendPath(id).appendPath(name).build();
        }
        long time() { return file.lastModified(); }
        long size() { return file.length(); }
        void touch(){file.setLastModified(System.currentTimeMillis());}
        ParcelFileDescriptor open() throws FileNotFoundException {
            return ParcelFileDescriptor.open(file,ParcelFileDescriptor.MODE_READ_ONLY);
        }
    }
    static String typeFor(String name, String hint) {
        String ext = name.substring(name.lastIndexOf('.') + 1).toLowerCase(Locale.ROOT);
        String mapped = MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext);
        if (hint != null && hint.contains("/") && !hint.contains("*") && !hint.equals("application/octet-stream"))
            return hint.toLowerCase(Locale.ROOT);
        return mapped == null ? "application/octet-stream" : mapped;
    }
    // A few gallery providers export an opaque filename and a generic content type.
    // Inspect the header without decoding the pixels or changing the source bytes.
    static String imageMime(byte[] h,int n){
        if(n>=8 && (h[0]&255)==137 && h[1]=='P' && h[2]=='N' && h[3]=='G' &&
                h[4]==13 && h[5]==10 && h[6]==26 && h[7]==10)return "image/png";
        if(n>=3 && (h[0]&255)==255 && (h[1]&255)==216 && (h[2]&255)==255)return "image/jpeg";
        if(n>=6 && h[0]=='G' && h[1]=='I' && h[2]=='F' && h[3]=='8' && (h[4]=='7'||h[4]=='9') && h[5]=='a')return "image/gif";
        if(n>=12 && h[0]=='R' && h[1]=='I' && h[2]=='F' && h[3]=='F' &&
                h[8]=='W' && h[9]=='E' && h[10]=='B' && h[11]=='P')return "image/webp";
        if(n>=12 && h[4]=='f' && h[5]=='t' && h[6]=='y' && h[7]=='p'){
            String brand=new String(h,8,4,java.nio.charset.StandardCharsets.US_ASCII);
            if(brand.equals("avif") || brand.equals("avis"))return "image/avif";
            if(brand.matches("hei[cxs]|hev[cxs]"))return "image/heic";
        }
        return "";
    }
    private static String imageName(String name,String mime){
        String ext=mime.substring(6);
        String lower=name.toLowerCase(Locale.ROOT);
        if(lower.endsWith("."+ext) || ext.equals("jpeg") && lower.endsWith(".jpg"))return name;
        if(lower.endsWith(".bin") || lower.endsWith(".dat") || lower.endsWith(".image"))name=name.substring(0,name.lastIndexOf('.'));
        return name+"."+(ext.equals("jpeg")?"jpg":ext);
    }
    Entry get(String id) {
        if (id == null || !ID.matcher(id).matches()) return null;
        Entry live=LiveFiles.get(id);
        if(live!=null)return live;
        File dir = new File(root, id), file = new File(dir, "payload");
        if (file.isFile() && new File(dir, "meta").isFile()) {
            try (DataInputStream in = new DataInputStream(new FileInputStream(new File(dir, "meta")))) {
                return new Entry(id, in.readUTF(), in.readUTF(), file);
            } catch (IOException ignored) { return null; }
        }
        File[] old = dir.listFiles();
        if (old != null && old.length == 1 && old[0].isFile() && !old[0].getName().endsWith(".partial"))
            return new Entry(id, old[0].getName(), typeFor(old[0].getName(), null), old[0]);
        return null;
    }
    List<Entry> list() {
        List<Entry> all = LiveFiles.list();
        File[] dirs = root.listFiles();
        if (dirs != null) for (File d : dirs) {
            Entry e = get(d.getName());
            if (e != null) all.add(e);
        }
        all.sort((a,b) -> Long.compare(b.time(), a.time()));
        return all;
    }
    private void remove(File dir) {
        File[] children = dir.listFiles();
        if (children != null) for (File f : children) f.delete();
        dir.delete();
    }
    // All mutations that can remove files run on IO, in publication order.
    void prune() {
        File[] dirs = root.listFiles();
        long now = System.currentTimeMillis();
        if (dirs != null) for (File d : dirs) {
            Entry e = get(d.getName());
            if (e == null || now - e.time() > WEEK) remove(d);
        }
    }
    void clear() {
        LiveFiles.clear();
        File[] dirs = root.listFiles();
        if (dirs != null) for (File d : dirs) remove(d);
        notifyPicker();
    }
    void notifyPicker() {
        ContentResolver r = app.getContentResolver();
        r.notifyChange(DocumentsContract.buildChildDocumentsUri(DOCS, ChatDocuments.ROOT), null);
        r.notifyChange(DocumentsContract.buildRecentDocumentsUri(DOCS, ChatDocuments.ROOT), null);
        r.notifyChange(DocumentsContract.buildRootsUri(DOCS), null);
    }
    private void ensureSpace(long added, Set<String> protect) throws IOException {
        List<Entry> all = list();
        all.removeIf(e->e.file==null);
        long size = added;
        for (Entry e : all) size += e.file.length();
        int count = all.size() + 1;
        Collections.reverse(all);
        List<Entry> evict = new ArrayList<>();
        for (Entry e : all) {
            if (size <= CAPACITY && count <= MAX_COUNT) break;
            if (protect.contains(e.id) || System.currentTimeMillis() - e.time() < GRACE) continue;
            evict.add(e); size -= e.file.length(); count--;
        }
        if (size > CAPACITY || count > MAX_COUNT)
            throw new IOException("中转空间已满。附件导入完成后，可在最近文件中清空副本。");
        for (Entry e : evict) remove(e.file.getParentFile());
    }
    Entry saveScreenshot(android.graphics.Bitmap image) throws IOException {
        String id = UUID.randomUUID().toString();
        String name = "聊天截图-" + id.substring(0, 8) + ".png";
        File stage = new File(root, ".incoming-" + id);
        if (!stage.mkdir()) throw new IOException("无法创建截图");
        File payload = new File(stage, "payload");
        try {
            try (OutputStream out = new FileOutputStream(payload)) {
                if (!image.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, out)) throw new IOException("截图编码失败");
            }
            try (DataOutputStream out = new DataOutputStream(new FileOutputStream(new File(stage, "meta")))) {
                out.writeUTF(name); out.writeUTF("image/png");
            }
            ensureSpace(payload.length(), Collections.emptySet());
            File dest = new File(root, id);
            if (!stage.renameTo(dest)) throw new IOException("截图保存失败");
            return new Entry(id, name, "image/png", new File(dest, "payload"));
        } finally { remove(stage); }
    }
    Entry copy(Uri uri, String id, String hint, Set<String> protect, boolean fromPicker) throws IOException {
        if (!"content".equals(uri.getScheme())) throw new IOException("请从聊天中打开文件后再分享");
        if (DOCS.equals(uri.getAuthority()) || SHARE.equals(uri.getAuthority())) {
            if (fromPicker && DOCS.equals(uri.getAuthority()) && DocumentsContract.isDocumentUri(app, uri)) {
                Entry e = get(DocumentsContract.getDocumentId(uri));
                if (e != null) return e;
            }
            throw new IOException("请从最近文件中选择这份文件");
        }
        Entry already = get(id);
        if (already != null) return already;
        ContentResolver resolver = app.getContentResolver();
        long declaredSize=-1;
        String name = null;
        try (Cursor c = resolver.query(uri, new String[]{OpenableColumns.DISPLAY_NAME,OpenableColumns.SIZE}, null, null, null)) {
            if(c!=null && c.moveToFirst()){
                int label=c.getColumnIndex(OpenableColumns.DISPLAY_NAME), size=c.getColumnIndex(OpenableColumns.SIZE);
                if(label>=0)name=c.getString(label);
                if(size>=0 && !c.isNull(size))declaredSize=c.getLong(size);
            }
        } catch (RuntimeException ignored) {}
        if (name == null || name.trim().isEmpty()) name = "聊天附件";
        name = name.replaceAll("[\\\\/\\p{Cntrl}]", "_").trim();
        if (name.isEmpty() || name.equals(".") || name.equals("..")) name = "聊天附件";
        if (name.length() > 180) name = name.substring(0, 128) + "…" + name.substring(name.length() - 40);
        String reported = null;
        try { reported = resolver.getType(uri); } catch (RuntimeException ignored) {}
        String mime = typeFor(name, reported);
        if ("application/octet-stream".equals(mime)) mime = typeFor(name, hint);
        if (name.indexOf('.') < 0 && !mime.equals("application/octet-stream")) {
            String ext = MimeTypeMap.getSingleton().getExtensionFromMimeType(mime);
            if (ext != null) name += "." + ext;
        }
        ParcelFileDescriptor descriptor=null;
        try {
            try{descriptor=resolver.openFileDescriptor(uri,"r");}
            catch(FileNotFoundException | UnsupportedOperationException unavailable){
                if(declaredSize>SINGLE)throw new IOException("来源未提供可直接读取的大文件",unavailable);
            }
            long length=descriptor==null ? -1 : descriptor.getStatSize();
            if(declaredSize>SINGLE && length<0)throw new IOException("该大文件仅提供数据流，无法免复制传递");
            if(declaredSize>0 && length>=0 && length!=declaredSize)throw new IOException("来源报告的文件大小发生变化，请重新选择");
            if(descriptor!=null && (mime.equals("application/octet-stream") || mime.startsWith("image/"))){
                try{
                    byte[] h=new byte[16];int count=android.system.Os.pread(descriptor.getFileDescriptor(),h,0,h.length,0);
                    String image=imageMime(h,count);
                    if(!image.isEmpty()){mime=image;name=imageName(name,mime);}
                    else if(mime.equals("application/octet-stream") && pdfHeader(h,count)){
                        mime="application/pdf";name=pdfName(name);
                    }
                }catch(android.system.ErrnoException ignored){/* A nonseekable source is inspected while streaming. */}
            }
            boolean pdf=name.toLowerCase(Locale.ROOT).endsWith(".pdf");
            if(pdf)mime="application/pdf";
            if(length>SINGLE){
                // Check the last byte with a positional read. The source must support seeking.
                byte[] probe=new byte[1];
                try {
                    if(pdf){
                        byte[] header=new byte[1024];
                        int count=android.system.Os.pread(descriptor.getFileDescriptor(),header,0,header.length,0);
                        requirePdf(header,count);
                    }
                    if(android.system.Os.pread(descriptor.getFileDescriptor(),probe,0,1,length-1)!=1)
                        throw new IOException("来源没有交出完整的大文件");
                } catch(android.system.ErrnoException ex){throw new IOException("大文件来源不支持按位置读取",ex);}
                Entry live=LiveFiles.add(app,id,name,mime,descriptor,length);
                descriptor=null;return live;
            }
            List<Entry> candidates=new ArrayList<>();
            for(Entry e:list())if(e.file!=null && e.name.equals(name) && e.mime.equals(mime) &&
                    (length<0 || e.size()==length))candidates.add(e);
            try(InputStream in=descriptor==null ? resolver.openInputStream(uri) :
                    new ParcelFileDescriptor.AutoCloseInputStream(descriptor)){
                descriptor=null;
                if(in==null)throw new IOException("文件暂不可读");
                long expected=declaredSize>0 ? declaredSize : length;
                if(length>=0 && in instanceof FileInputStream){
                    // A content provider can hand back a descriptor already positioned away from zero.
                    ((FileInputStream)in).getChannel().position(0);
                    for(Entry e:candidates){
                        if(sameBytes(e.file,in)){if(pdf)checkPdf(e.file);e.touch();return e;}
                        ((FileInputStream)in).getChannel().position(0);
                    }
                    candidates.clear();
                }
                return cache(in,id,name,mime,protect,candidates,expected);
            }
        } catch(IOException | RuntimeException ex){
            throw new IOException(name+"："+(ex instanceof SecurityException?"聊天应用未授予读取权限":
                ex.getMessage()==null?"无法读取文件":ex.getMessage()),ex);
        } finally {if(descriptor!=null)descriptor.close();}
    }
    private Entry cache(InputStream in,String id,String name,String mime,Set<String> protect,List<Entry> candidates,long expected) throws IOException {
        File stage=new File(root,".incoming-"+id);
        remove(stage);
        if(!stage.mkdir())throw new IOException("无法创建中转目录");
        File payload=new File(stage,"payload");
        try {
            try(OutputStream out=new FileOutputStream(payload)){
                byte[] buffer=new byte[65536];long total=0;
                for(int n;(n=in.read(buffer))!=-1;){
                    total+=n;
                    if(total>SINGLE)throw new IOException("该文件仅提供数据流，中转副本上限为 200 MiB");
                    out.write(buffer,0,n);
                }
            }
            if(expected>=0 && expected!=payload.length())throw new IOException("收到的文件长度与来源不符，请重选原文件");
            if(mime.equals("application/octet-stream") || mime.startsWith("image/")){
                byte[] h=new byte[(int)Math.min(16,payload.length())];
                try(DataInputStream header=new DataInputStream(new FileInputStream(payload))){header.readFully(h);}
                String image=imageMime(h,h.length);
                if(image.isEmpty() && mime.equals("application/octet-stream") && pdfHeader(h,h.length)){
                    mime="application/pdf";name=pdfName(name);candidates.clear();
                    for(Entry e:list())if(e.file!=null && e.mime.equals(mime) && e.name.equals(name))candidates.add(e);
                }
                if(!image.isEmpty()){
                    String normalized=imageName(name,image);
                    if(!image.equals(mime) || !normalized.equals(name)){
                        mime=image;name=normalized;candidates.clear();
                        for(Entry e:list())if(e.file!=null && e.mime.equals(mime) && e.name.equals(name))candidates.add(e);
                    }
                }
            }
            if("application/pdf".equals(mime))checkPdf(payload);
            for(Entry e:candidates)if(e.size()==payload.length()){
                try(InputStream saved=new FileInputStream(payload)){
                    if(sameBytes(e.file,saved)){e.touch();return e;}
                }
            }
            try (DataOutputStream out = new DataOutputStream(new FileOutputStream(new File(stage, "meta")))) {
                out.writeUTF(name); out.writeUTF(mime);
            }
            ensureSpace(payload.length(), protect);
            if (!stage.renameTo(new File(root, id))) throw new IOException("保存失败");
            return new Entry(id, name, mime, new File(new File(root, id), "payload"));
        } finally {remove(stage);}
    }
    private static String pdfName(String name){
        return name.toLowerCase(Locale.ROOT).endsWith(".pdf")?name:name.replaceFirst("(?i)[.](?:dat|bin)$","")+".pdf";
    }
    private static boolean pdfHeader(byte[] header,int count){
        for(int i=0;i+5<=count;i++)if(header[i]=='%' && header[i+1]=='P' &&
                header[i+2]=='D' && header[i+3]=='F' && header[i+4]=='-')return true;
        return false;
    }
    private static void requirePdf(byte[] header,int count) throws IOException {
        if(pdfHeader(header,count))return;
        throw new IOException("来源交出的内容缺少 PDF 文件头，请重选原文件");
    }
    private static void checkPdf(File file) throws IOException {
        byte[] header=new byte[(int)Math.min(file.length(),1024L)];
        try(DataInputStream in=new DataInputStream(new FileInputStream(file))){in.readFully(header);}
        requirePdf(header,header.length);
    }
    private static boolean sameBytes(File existing,InputStream source) throws IOException {
        byte[] left=new byte[65536],right=new byte[65536];
        DataInputStream received=new DataInputStream(source);
        try(DataInputStream cached=new DataInputStream(new FileInputStream(existing))){
            for(long rest=existing.length();rest>0;){
                int n=(int)Math.min(left.length,rest);
                cached.readFully(left,0,n);
                try{received.readFully(right,0,n);}catch(EOFException truncated){return false;}
                for(int i=0;i<n;i++)if(left[i]!=right[i])return false;
                rest-=n;
            }
            return received.read()==-1 && cached.read()==-1;
        }
    }
}
