package testpeer;
import android.app.Activity;
import android.content.*;
import android.database.Cursor;
import android.net.Uri;
import android.os.*;
import android.provider.*;
import android.widget.*;
import java.io.*;
import java.util.*;

public class Peer extends Activity {
    static final String RELAY="io.filerelay.ai";
    static volatile Peer owner;
    static volatile String receipt="";
    static final int PICK=4;
    Button plus;
    @Override public void onCreate(Bundle b) {
        super.onCreate(b);
        getPreferences(0).edit().remove("receipt").apply();
        LinearLayout l=new LinearLayout(this); l.setPadding(20,100,20,20); l.setOrientation(1);
        TextView title=new TextView(this); title.setText("Integration peer"); l.addView(title);
        Button share=new Button(this); share.setText("Send sample to relay"); share.setOnClickListener(v->send(false)); l.addView(share);setContentView(l);
        plus=new Button(this);plus.setText("＋");plus.setContentDescription("Add attachments");
        plus.setOnClickListener(v -> {
            Button photos=new Button(this);photos.setText("照片");l.addView(photos);
            Button file=new Button(this);file.setText("文件");l.addView(file);
            file.setOnClickListener(w->{l.removeView(file);l.removeView(photos);
                Button upload=new Button(this);upload.setText("上传文件");l.addView(upload);
                upload.setOnClickListener(z->{l.removeView(upload);startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT)
                    .addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"),PICK);});
            });
        });l.addView(plus);
        if (getPackageName().startsWith("com.tencent.")) {
            l.setPadding(20,0,20,20);
            title.setText(Samples.NAMES[0]);
            Button more=new Button(this);more.setText("更多");l.addView(more);
            more.setOnClickListener(v->{Button other=new Button(this);other.setText("更多打开方式");l.addView(other);
                other.setOnClickListener(w->{Button relay=new Button(this);relay.setText("AI 文件快传");l.addView(relay);
                    relay.setOnClickListener(z->send(false));});});
        }
        if (Intent.ACTION_SEND.equals(getIntent().getAction()) || Intent.ACTION_SEND_MULTIPLE.equals(getIntent().getAction())) {
            read(getIntent(),"forward"); finish();
        } else owner=this;
    }
    @Override public void onResume() {
        super.onResume();
        if (getPackageName().equals("com.tencent.mm") || getPackageName().equals("com.tencent.mobileqq")) {
            for(String ai: new String[]{"com.openai.chatgpt","com.google.android.apps.bard","com.deepseek.chat"})
                sendBroadcast(new Intent("testpeer.CHAT_FOREGROUND").setPackage(ai).putExtra("chat",getPackageName()));
        }
    }
    void send(boolean batch) {
        ArrayList<Uri> uris=new ArrayList<>();
        for(String name:Samples.NAMES) uris.add(new Uri.Builder().scheme("content").authority(getPackageName()+".samples").appendPath(name).build());
        Intent i=new Intent(batch?Intent.ACTION_SEND_MULTIPLE:Intent.ACTION_VIEW).setPackage(RELAY)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        ClipData clip=ClipData.newRawUri("sample",uris.get(0));
        if(batch){
            clip.addItem(new ClipData.Item(uris.get(1)));
            i.setType("*/*").putParcelableArrayListExtra(Intent.EXTRA_STREAM,uris);
        } else if ("com.tencent.mobileqq".equals(getPackageName())) {
            i.setAction(Intent.ACTION_SEND).setType("application/pdf").putExtra(Intent.EXTRA_STREAM,uris.get(0));
        } else i.setDataAndType(uris.get(0),"application/pdf");
        i.setClipData(clip); startActivity(i);
    }
    void pick(boolean docs) {
        Intent i=new Intent(docs?Intent.ACTION_OPEN_DOCUMENT:Intent.ACTION_GET_CONTENT)
                .addCategory(Intent.CATEGORY_OPENABLE).setType("application/pdf");
        if(docs) i.putExtra(DocumentsContract.EXTRA_INITIAL_URI,DocumentsContract.buildRootUri(RELAY+".documents","chat"));
        else i.setPackage(RELAY);
        startActivityForResult(i,PICK);
    }
    @Override public void onActivityResult(int r,int c,Intent d) { super.onActivityResult(r,c,d); if(r==PICK&&c==RESULT_OK)read(d,"result"); }
    private void read(Intent i,String tag) {
        try {
            ArrayList<Uri> uris=new ArrayList<>();
            boolean isShare="forward".equals(tag);
            if(isShare && Intent.ACTION_SEND.equals(i.getAction())) uris.add(i.getParcelableExtra(Intent.EXTRA_STREAM));
            else if(isShare) uris.addAll(i.getParcelableArrayListExtra(Intent.EXTRA_STREAM));
            else if(i.getData()!=null) uris.add(i.getData());
            else for(int j=0;j<i.getClipData().getItemCount();j++) uris.add(i.getClipData().getItemAt(j).getUri());
            if(isShare && (i.getClipData()==null || i.getClipData().getItemCount()!=uris.size())) throw new AssertionError("ClipData mismatch");
            for(Uri u:uris) {
                try(Cursor c=getContentResolver().query(u,new String[]{OpenableColumns.DISPLAY_NAME,OpenableColumns.SIZE},null,null,null);
                    InputStream in=getContentResolver().openInputStream(u)) {
                    if(c==null||!c.moveToFirst())throw new AssertionError("no metadata");
                    String name=c.getString(0), mime=getContentResolver().getType(u);
                    if(name.startsWith("聊天截图-") && name.endsWith(".png")){
                        if(!"image/png".equals(mime) || c.getLong(1)<100)throw new AssertionError("bad screenshot metadata");
                        android.graphics.Bitmap png=android.graphics.BitmapFactory.decodeStream(in);
                        if(png==null || png.getWidth()<100 || png.getHeight()<100)throw new AssertionError("invalid screenshot pixels");
                        png.recycle(); receipt="result screenshot"; getPreferences(0).edit().putString("receipt",receipt).commit();return;
                    }
                    byte[] expected=Samples.bytes(name);
                    if(!Arrays.asList(Samples.NAMES).contains(name) || c.getLong(1)!=expected.length)throw new AssertionError("bad metadata "+name);
                    if(!(name.endsWith(".pdf")?"application/pdf":"text/plain").equals(mime))throw new AssertionError("MIME "+mime);
                    for(byte value:expected)if(in.read()!=(value&255))throw new AssertionError("file bytes");
                    if(in.read()!=-1)throw new AssertionError("trailing bytes");
                    try {
                        android.os.ParcelFileDescriptor write=getContentResolver().openFileDescriptor(u,"rw");
                        if(write!=null)write.close();
                        throw new AssertionError("unexpected write access");
                    } catch(SecurityException | FileNotFoundException denied) {}
                }
            }
            receipt=tag+" "+uris.size();
        } catch(Throwable e){receipt="FAIL "+e;}
        getPreferences(0).edit().putString("receipt",receipt).commit();
    }
}
