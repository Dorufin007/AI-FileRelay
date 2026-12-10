package io.filerelay.ai;

import android.app.Activity;
import android.content.*;
import android.content.pm.ResolveInfo;
import android.net.Uri;
import java.util.*;

final class Routing {
    static final String[] NAMES = {"ChatGPT","Gemini","DeepSeek"};
    static final String[] PACKAGES = {"com.openai.chatgpt","com.google.android.apps.bard","com.deepseek.chat"};
    static String commonType(List<RelayStore.Entry> items) {
        String type = items.get(0).mime;
        for (RelayStore.Entry e : items) {
            if (type.equals(e.mime)) continue;
            String group = type.substring(0, type.indexOf('/') + 1);
            type = e.mime.startsWith(group) ? group + "*" : "*/*";
        }
        return type;
    }
    static Intent attachments(List<RelayStore.Entry> items, boolean result) {
        boolean single = items.size() == 1;
        String mime = commonType(items);
        Intent i = result ? new Intent() : new Intent(single ? Intent.ACTION_SEND : Intent.ACTION_SEND_MULTIPLE);
        i.setType(mime);
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        ArrayList<Uri> uris = new ArrayList<>();
        for (RelayStore.Entry e : items) {
            uris.add(e.shareUri());
            e.touch();
        }
        ClipData clip = new ClipData("聊天文件", new String[]{mime}, new ClipData.Item(uris.get(0)));
        for (int j = 1; j < uris.size(); j++) clip.addItem(new ClipData.Item(uris.get(j)));
        i.setClipData(clip);
        if (result && single) i.setDataAndType(uris.get(0), mime);
        if (!result && single) i.putExtra(Intent.EXTRA_STREAM, uris.get(0));
        if (!result && !single) i.putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris);
        return i;
    }
    static boolean launch(Activity a, Intent i) {
        try { a.startActivity(i); return true; }
        catch (ActivityNotFoundException | SecurityException e) { return false; }
    }
    private static boolean geminiHost(Activity a, Intent i) {
        String host = "com.google.android.googlequicksearchbox";
        Intent scoped = new Intent(i).setPackage(host);
        for (ResolveInfo r : a.getPackageManager().queryIntentActivities(scoped, android.content.pm.PackageManager.MATCH_DEFAULT_ONLY)) {
            String label = String.valueOf(r.loadLabel(a.getPackageManager())).toLowerCase(Locale.ROOT);
            String name = r.activityInfo.name.toLowerCase(Locale.ROOT);
            if (r.activityInfo.exported && (label.contains("gemini") || name.contains("gemini") || name.contains("bard"))) {
                if (launch(a, new Intent(scoped).setClassName(host,r.activityInfo.name))) return true;
            }
        }
        return false;
    }
    static boolean forward(Activity a, List<RelayStore.Entry> files, int target) {
        Intent share = attachments(files, false);
        ArrayList<Intent> attempts = new ArrayList<>();
        attempts.add(share);
        if (files.size() == 1) {
            Intent view = new Intent(Intent.ACTION_VIEW).setDataAndType(files.get(0).shareUri(), share.getType())
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            view.setClipData(share.getClipData()); attempts.add(view);
        }
        for (Intent i : attempts) if (launch(a, new Intent(i).setPackage(PACKAGES[target]))) return true;
        if (target == 1) for (Intent i : attempts) if (geminiHost(a,i)) return true;
        return false;
    }
}
