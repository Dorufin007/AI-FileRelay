package android.view.accessibility;

import android.graphics.Rect;
import java.util.ArrayList;
import java.util.List;

/** An in-memory window tree for testing the production menu selection logic on a JVM. */
public class AccessibilityNodeInfo {
    public String text="",desc="",id="";
    public boolean visible=true,selected=false,editable=false;
    public String className="android.view.View";
    public AccessibilityNodeInfo parent;
    public CharSequence getClassName(){return className;}
    public boolean isSelected(){return selected;}
    public int windowId=1;
    public String owner="com.tencent.mobileqq";
    public boolean attached=true;
    public static AccessibilityNodeInfo obtain(AccessibilityNodeInfo n){return n;}
    public void recycle(){}
    public boolean refresh(){return attached;}
    public int getWindowId(){return windowId;}
    public CharSequence getPackageName(){return owner;}
    public boolean isChecked(){return false;}
    public AccessibilityNodeInfo getParent(){return parent;}
    public final List<AccessibilityNodeInfo> children=new ArrayList<>(), indexed=new ArrayList<>();
    public final Rect bounds=new Rect();
    public boolean isEnabled(){return true;}
    public boolean isClickable(){return true;}
    public boolean isEditable(){return editable;}
    public boolean isScrollable(){return false;}
    public boolean isVisibleToUser(){return visible;}
    public String getViewIdResourceName(){return id;}
    public CharSequence getText(){return text;}
    public CharSequence getContentDescription(){return desc;}
    public int getChildCount(){return children.size();}
    public AccessibilityNodeInfo getChild(int i){return children.get(i);}
    public void getBoundsInScreen(Rect dest){dest.set(bounds.left,bounds.top,bounds.right,bounds.bottom);}
    public List<AccessibilityNodeInfo> findAccessibilityNodeInfosByText(String text){
        List<AccessibilityNodeInfo> result=new ArrayList<>();
        for(AccessibilityNodeInfo n:indexed) if(n.desc.contains(text)||n.text.contains(text))result.add(n);
        return result;
    }
}
