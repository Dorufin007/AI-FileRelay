package io.filerelay.ai;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.SystemClock;
import java.util.ArrayDeque;

/** Last local trace and last failed trace. Callers supply control identifiers, never UI text. */
final class PhotoTrace {
    static final String LAST="wechat_photo_trace", FAILURE="wechat_photo_failure";
    private final SharedPreferences prefs;
    private final ArrayDeque<String> lines=new ArrayDeque<>();
    private final long start=SystemClock.elapsedRealtime();
    private String lastWindow="",lastState="",lastEvent="";
    private boolean ended;
    PhotoTrace(Context context){
        prefs=context.getSharedPreferences("gpt_entry",Context.MODE_PRIVATE);
        add("开始选取微信图片");save(false);
    }
    void window(String detail){
        if(!detail.equals(lastWindow)){lastWindow=detail;add(detail);}
    }
    void state(String detail){
        if(!detail.equals(lastState)){lastState=detail;add(detail);save(false);}
    }
    void event(String detail){
        if(!detail.equals(lastEvent)){lastEvent=detail;add(detail);}
    }
    void add(String detail){
        if(ended)return;
        if(lines.size()>=48)lines.removeFirst();
        lines.addLast("+"+(SystemClock.elapsedRealtime()-start)+" ms  "+detail);
    }
    void end(String detail,boolean failed){
        if(ended)return;
        add(detail);save(failed);ended=true;
    }
    private void save(boolean failed){
        if(ended)return;
        String report="微信图片 · 1.2.31\n"+String.join("\n",lines);
        SharedPreferences.Editor writer=prefs.edit().putString(LAST,report);
        if(failed)writer.putString(FAILURE,report);
        writer.apply();
    }
}
