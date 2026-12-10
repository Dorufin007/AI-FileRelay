package io.filerelay.ai;

/** Keep the attachment handle at a point on the physical display, including while the IME is open. */
final class PanelPosition {
    static int panelTop(int top,int bottom,int handleHeight,int panelHeight,float fraction,boolean actionsAbove){
        float position=Math.max(0f,Math.min(1f,fraction));
        int anchor=top+Math.round(Math.max(0,bottom-top-handleHeight)*position);
        int y=actionsAbove ? anchor+handleHeight-panelHeight : anchor;
        return Math.max(top,Math.min(y,bottom-panelHeight));
    }
    static boolean shouldCollapse(long idleMillis,int seconds){
        return seconds>0 && idleMillis>=seconds*1000L;
    }
    private PanelPosition(){}
}
