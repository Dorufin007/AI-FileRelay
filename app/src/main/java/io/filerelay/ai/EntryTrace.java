package io.filerelay.ai;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.SystemClock;
import java.text.DateFormat;
import java.util.ArrayList;
import java.util.Date;

/** A bounded local timeline. Call sites pass fixed descriptions and numeric window IDs only. */
final class EntryTrace {
    static final String LAUNCH="source_launch_trace", PPT="presentation_entry_trace", WINDOWS="chat_reader_windows", OVERLAY="chat_overlay_trace";
    private final SharedPreferences prefs;
    private final String key,title;
    private final long start=SystemClock.elapsedRealtime();
    private final ArrayList<String> lines=new ArrayList<>();
    private String lastWindow="",lastState="";

    EntryTrace(Context context,String key,String title){
        prefs=context.getSharedPreferences("gpt_entry",Context.MODE_PRIVATE);
        this.key=key;
        if(LAUNCH.equals(key) || OVERLAY.equals(key)){
            String previous=prefs.getString(key,"");
            if(!previous.isEmpty())prefs.edit().putString(key+"_previous",previous).apply();
        }
        this.title=title+" · 1.2.31 · "+DateFormat.getTimeInstance().format(new Date());
    }
    long age(){return SystemClock.elapsedRealtime()-start;}
    void window(String detail){
        if(detail.equals(lastWindow))return;
        lastWindow=detail;add(detail);
    }
    void state(String detail){
        if(detail.equals(lastState))return;
        lastState=detail;add(detail);
    }
    void add(String detail){
        if(lines.size()>=32)lines.remove(1);
        lines.add("+"+age()+" ms  "+detail);
        prefs.edit().putString(key,title+"\n"+String.join("\n",lines)).apply();
    }
}
