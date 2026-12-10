package io.filerelay.ai;

import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityWindowInfo;
import java.util.List;

/** Only the system calls made by WechatPhotoWindow in the desktop test. */
class PlusService {
    static final String WECHAT="com.tencent.mm";
    List<AccessibilityWindowInfo> windows;
    AccessibilityNodeInfo active;
    int clears;
    boolean clearCache(){clears++;return true;}
    List<AccessibilityWindowInfo> getWindows(){return windows;}
    AccessibilityNodeInfo getRootInActiveWindow(){return active;}
    AccessibilityNodeInfo getRootInActiveWindow(int flags){return active;}
}
