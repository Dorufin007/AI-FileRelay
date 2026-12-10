package io.filerelay.ai;

public class PanelPositionChecks {
    public static void main(String[] args){
        for(float dp:new float[]{1f,1.8f,3f}){
            int top=Math.round(30*dp),bottom=Math.round(820*dp),h=Math.round(44*dp);
            for(float fraction:new float[]{0f,.31f,.5f,.81f,1f}){
                boolean above=fraction>.5f;
                int tab=PanelPosition.panelTop(top,bottom,h,h,fraction,above);
                for(int rows:new int[]{2,3,5}){
                    int height=h+Math.round(rows*48*dp);
                    int y=PanelPosition.panelTop(top,bottom,h,height,fraction,above);
                    if(y<top || y+height>bottom || (above?y+height-h:y)!=tab)
                        throw new AssertionError("handle moved while resizing on density "+dp);
                }
            }
        }
        for(int seconds:new int[]{3,15,45,120}){
            if(PanelPosition.shouldCollapse(seconds*1000-1,seconds) || !PanelPosition.shouldCollapse(seconds*1000,seconds))
                throw new AssertionError("incorrect collapse deadline");
        }
        if(PanelPosition.shouldCollapse(Long.MAX_VALUE,0))throw new AssertionError("disabled timer fired");
        System.out.println("PASS stable handle while resizing at three densities, edges and configurable collapse deadline");
    }
}
