package android.graphics;

/** Geometry used by the desktop export regression tests. */
public class Rect {
    public int left,top,right,bottom;
    public void set(int x,int y,int r,int b){left=x;top=y;right=r;bottom=b;}
    public int width(){return right-left;}
    public int height(){return bottom-top;}
    public boolean isEmpty(){return width()<=0 || height()<=0;}
    public int centerX(){return (left+right)/2;}
    public boolean contains(int x,int y){return x>=left && x<right && y>=top && y<bottom;}
    public int centerY(){return (top+bottom)/2;}
    public boolean contains(Rect r){return width()>0 && height()>0 && r.left>=left && r.top>=top && r.right<=right && r.bottom<=bottom;}
}
