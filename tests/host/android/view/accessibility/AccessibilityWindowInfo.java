package android.view.accessibility;

/** The normal cached root and an explicitly re-requested root may differ. */
public class AccessibilityWindowInfo {
    public static final int TYPE_APPLICATION=1,TYPE_SYSTEM=3;
    public final int id;
    public AccessibilityNodeInfo root,fresh;
    public boolean focused;
    public AccessibilityWindowInfo(int id){this.id=id;}
    public void getBoundsInScreen(android.graphics.Rect r){r.set(0,0,1083,2346);}
    public int getId(){return id;}
    public int getType(){return TYPE_APPLICATION;}
    public int getDisplayId(){return 0;}
    public boolean isActive(){return focused;}
    public boolean isFocused(){return focused;}
    public AccessibilityNodeInfo getRoot(){return root;}
    public AccessibilityNodeInfo getRoot(int flags){return fresh;}
}
