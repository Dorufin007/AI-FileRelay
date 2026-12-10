package io.filerelay.ai;

import android.content.*;
import android.net.Uri;
import android.os.*;
import java.util.*;

final class ImportSession {
    final LinkedHashSet<String> selected = new LinkedHashSet<>();
    final ArrayList<Bundle> pending = new ArrayList<>();
    private final RelayStore store;
    private final Handler main = new Handler(Looper.getMainLooper());
    final Context app;
    boolean autoDeliver;
    String exportId,pickerRequest;
    final Set<String> providerPackages = new HashSet<>();
    MainActivity owner;
    String notice = "";
    ImportSession(Context c) { app = c.getApplicationContext(); store = new RelayStore(c); }
    static Bundle job(Intent i, boolean picked) {
        LinkedHashSet<Uri> all = new LinkedHashSet<>();
        if (i.getData() != null) all.add(i.getData());
        if (i.getClipData() != null) for (int j=0; j<i.getClipData().getItemCount(); j++)
            all.add(i.getClipData().getItemAt(j).getUri());
        if (i.getExtras() != null) {
            Object x = i.getExtras().get(Intent.EXTRA_STREAM);
            if (x instanceof Uri) all.add((Uri)x);
            if (x instanceof List<?>) for (Object u : (List<?>) x) if (u instanceof Uri) all.add((Uri)u);
        }
        all.remove(null);
        if (all.isEmpty()) return null;
        Bundle b = new Bundle();
        ArrayList<String> uris = new ArrayList<>(), ids = new ArrayList<>();
        for (Uri u : all) {
            if (uris.size() == RelayStore.MAX_COUNT) break;
            uris.add(u.toString()); ids.add(UUID.randomUUID().toString());
        }
        b.putStringArrayList("uris",uris); b.putStringArrayList("ids",ids);
        b.putBoolean("picked",picked); b.putString("mime",i.getType());
        b.putInt("omitted", all.size() - uris.size());
        return b;
    }
    String sourceOf(Uri uri,String caller){
        if(PlusService.isChat(caller))return caller;
        String authority=uri.getAuthority();
        if(authority==null)return "";
        // A profile-qualified grant retains its original URI for all file I/O.
        // PackageManager resolves the provider by the authority without the numeric user prefix.
        String lookup=authority.replaceFirst("^[0-9]+@","");
        android.content.pm.ProviderInfo provider=app.getPackageManager().resolveContentProvider(lookup,0);
        return provider==null?"":provider.packageName;
    }
    void enqueue(Bundle b) {
        pending.add(b);
        if (pending.size() == 1) start(b);
    }
    private void start(Bundle b) {
        RelayStore.IO.execute(() -> {
            ArrayList<String> uris = b.getStringArrayList("uris"), ids = b.getStringArrayList("ids");
            LinkedHashSet<String> good = new LinkedHashSet<>();
            ArrayList<String> errors = new ArrayList<>();
            Set<String> sources = new HashSet<>();
            store.prune();
            for (int j = 0; j < uris.size(); j++) {
                try {
                    RelayStore.Entry e = store.copy(Uri.parse(uris.get(j)), ids.get(j), b.getString("mime"), good, b.getBoolean("picked"));
                    good.add(e.id);
                    sources.add(sourceOf(Uri.parse(uris.get(j)),b.getString("chatCaller")));
                } catch (Exception ex) { errors.add(ex.getMessage() == null ? "无法读取文件" : ex.getMessage()); }
            }
            if (b.getInt("omitted") > 0) errors.add("每次最多接收 100 份，超出的文件请分次分享。");
            store.notifyPicker();
            main.post(() -> {
                providerPackages.clear(); providerPackages.addAll(sources);
                pickerRequest=errors.isEmpty()?b.getString("pickerRequest"):null;
                exportId=b.getString("export");
                autoDeliver = errors.isEmpty() && !b.getBoolean("picked");
                pending.remove(b); selected.clear(); selected.addAll(good);
                notice = errors.isEmpty() ? "" : (good.isEmpty() ? "未能接收附件\n" : "部分文件未接收\n")
                        + android.text.TextUtils.join("\n", errors);
                if (!pending.isEmpty()) start(pending.get(0));
                if (owner != null) owner.render();
            });
        });
    }
}
