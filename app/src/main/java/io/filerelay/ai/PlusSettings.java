package io.filerelay.ai;

import android.content.Intent;
import android.provider.Settings;

public class PlusSettings extends Screen {
    private static final int[] DELAYS={3,5,10,15,30,45,60,120,0};
    private static final String DELAY_KEY="panel_collapse_seconds";

    static int collapseSeconds(android.content.Context context){
        return context.getSharedPreferences("floating_position",MODE_PRIVATE).getInt(DELAY_KEY,45);
    }
    private String delayLabel(int seconds){return seconds==0?"不自动收起":seconds+" 秒";}
    private void chooseDelay(){
        String[] labels=new String[DELAYS.length];
        int selected=-1;
        for(int i=0;i<DELAYS.length;i++){
            labels[i]=delayLabel(DELAYS[i]);
            if(DELAYS[i]==collapseSeconds(this))selected=i;
        }
        new android.app.AlertDialog.Builder(this).setTitle("悬浮窗自动收起")
                .setSingleChoiceItems(labels,selected,(dialog,index)->{
                    getSharedPreferences("floating_position",MODE_PRIVATE).edit().putInt(DELAY_KEY,DELAYS[index]).apply();
                    dialog.dismiss();renderSettings();
                }).setNegativeButton("取消",null).show();
    }
    private final android.content.SharedPreferences.OnSharedPreferenceChangeListener serviceChange=(prefs,key)->{
        if("lastServiceConnection".equals(key) && !isFinishing())getWindow().getDecorView().post(this::renderSettings);
    };
    @Override protected void onStart(){
        super.onStart();
        getSharedPreferences("gpt_entry",MODE_PRIVATE).registerOnSharedPreferenceChangeListener(serviceChange);
    }
    @Override protected void onStop(){
        getSharedPreferences("gpt_entry",MODE_PRIVATE).unregisterOnSharedPreferenceChangeListener(serviceChange);
        super.onStop();
    }
    @Override protected void onResume() {
        super.onResume();
        renderSettings();
    }
    private void renderSettings(){
        layout("聊天附件快捷键");
        boolean on = PlusService.enabledInSettings(this);
        add(text(on ? "系统服务已开启" : "系统服务开关已关闭", 19, ink), 14);
        if (on) {
            String state = PlusService.running() ? getSharedPreferences("gpt_entry", MODE_PRIVATE).getString("status", "服务已连接") : "系统开关已开，正在等待服务连接";
            String selection=getSharedPreferences("gpt_entry",MODE_PRIVATE).getString("selection","");
            add(text("入口状态 · " + state, 14, muted), 10);
            if(!selection.isEmpty())add(text("上次选取 · " + selection,14,muted),10);
            String wait=getSharedPreferences("gpt_entry",MODE_PRIVATE).getString("lastExportWait","");
            if(!wait.isEmpty())add(text("最近一次菜单等待 · "+wait,14,muted),10);
        }
        android.content.SharedPreferences trace=getSharedPreferences("gpt_entry",MODE_PRIVATE);
        String failure=trace.getString(PhotoTrace.FAILURE,"");
        String recent=trace.getString(PhotoTrace.LAST,"");
        if(!recent.isEmpty()){
            action("微信图片排障记录",false,()->{
                String report=failure.isEmpty() || failure.equals(recent)?recent:"最近一次失败\n"+failure+"\n\n最近一次选取\n"+recent;
                new android.app.AlertDialog.Builder(this).setTitle("微信图片排障记录").setMessage(report)
                        .setPositiveButton("复制记录",(dialog,which)->{
                            android.content.ClipboardManager clipboard=getSystemService(android.content.ClipboardManager.class);
                            clipboard.setPrimaryClip(android.content.ClipData.newPlainText("微信图片排障记录",report));
                            message("记录已复制");
                        }).setNegativeButton("关闭",null).show();
            });
        }
        action("入口排障记录",false,()->{
            String launch=trace.getString(EntryTrace.LAUNCH,"");
            String previous=trace.getString(EntryTrace.LAUNCH+"_previous","");
            if(!previous.isEmpty())launch=launch+"\n\n上一次启动\n"+previous;
            String ppt=trace.getString(EntryTrace.PPT,"");
            java.util.List<String> sections=new java.util.ArrayList<>();
            String overlay=trace.getString(EntryTrace.OVERLAY,"");
            if(!overlay.isEmpty())sections.add(overlay);
            String previousOverlay=trace.getString(EntryTrace.OVERLAY+"_previous","");
            if(!previousOverlay.isEmpty())sections.add("上一次服务连接\n"+previousOverlay);
            if(!launch.isEmpty())sections.add(launch);
            if(!ppt.isEmpty())sections.add(ppt);
            String windows=trace.getString(EntryTrace.WINDOWS,"");
            if(!windows.isEmpty())sections.add(windows);
            String report=String.join("\n\n",sections);
            android.app.AlertDialog.Builder dialog=new android.app.AlertDialog.Builder(this)
                    .setTitle("入口排障记录").setMessage(report.isEmpty()?"还没有入口记录":report)
                    .setNegativeButton("关闭",null);
            if(!report.isEmpty())dialog.setPositiveButton("复制记录",(unused,index)->{
                getSystemService(android.content.ClipboardManager.class)
                        .setPrimaryClip(android.content.ClipData.newPlainText("入口排障记录",report));
                message("记录已复制");
            });
            dialog.show();
        });
        long last=getSharedPreferences("gpt_entry",MODE_PRIVATE).getLong("lastServiceConnection",0);
        if(last>0 && (!on || !PlusService.running())){
            String when=java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.SHORT,
                    java.text.DateFormat.SHORT).format(new java.util.Date(last));
            add(text("上次服务连接 · "+when,14,muted),10);
        }
        section("悬浮窗");
        action("自动收起 · "+delayLabel(collapseSeconds(this)),false,this::chooseDelay);
        add(text("微信、QQ 来源和聊天选择面板闲置后收成回形针。点回形针可继续，拖动回形针或标题可调整位置。",14,muted),10);
        section("从 AI 选聊天内容");
        add(text("在 AI 对话点＋，选微信或 QQ。若菜单只显示原来的几项，点屏幕边缘的回形针。回形针可以拖到左边或右边。进入会话后直接点「截取当前画面」，即可带回屏幕上的消息。需要整份附件时，打开附件，点对应的「添加图片」或「添加文件」。", 16, ink), 10);
        section("从聊天发给 AI");
        add(text("在微信或 QQ 打开文件预览，点「发给 AI」后选应用。", 16, ink), 12);
        add(text("服务在本机操作附件菜单。只有你点「截取当前画面」时才截取当前聊天窗口。", 14, muted), 12);
        action(on ? "查看系统服务设置" : "开启「聊天附件快捷键」", true, () -> {
            if (!Routing.launch(this, new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))) message("请在系统设置中搜索「无障碍」");
        });
    }
}
