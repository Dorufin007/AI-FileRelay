package io.filerelay.ai;

import android.graphics.Rect;
import android.content.ComponentName;
import android.provider.Settings;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityWindowInfo;
import java.util.ArrayList;
import java.util.List;

/** Only use windows belonging to the foreground app. A Compose popup can have its own window. */
final class EntryWindows {
    static List<AccessibilityNodeInfo> roots(PlusService service, String host, AccessibilityNodeInfo active) {
        List<AccessibilityNodeInfo> roots = new ArrayList<>();
        for (AccessibilityWindowInfo w : service.getWindows()) {
            if (w.getType() != AccessibilityWindowInfo.TYPE_APPLICATION) continue;
            AccessibilityNodeInfo node = w.getRoot();
            if (node == null || !host.contentEquals(node.getPackageName() == null ? "" : node.getPackageName())) continue;
            if (active != null && node.getWindowId() == active.getWindowId()) continue;
            roots.add(node);
        }
        if (active != null && host.equals(String.valueOf(active.getPackageName()))) roots.add(active);
        return roots;
    }
    static String foreground(PlusService service, AccessibilityNodeInfo active, String eventHost) {
        String activePackage = active == null || active.getPackageName() == null ? "" : active.getPackageName().toString();
        String focused = "", visible = "";
        int activeType = -1;
        Rect activeBounds = new Rect();
        for (AccessibilityWindowInfo w : service.getWindows()) {
            if (active != null && w.getId() == active.getWindowId()) {
                activeType = w.getType();
                w.getBoundsInScreen(activeBounds);
            }
            if (w.getType() != AccessibilityWindowInfo.TYPE_APPLICATION) continue;
            AccessibilityNodeInfo node = active!=null && active.getWindowId()==w.getId() ? active : w.getRoot();
            if (node == null || node.getPackageName() == null) continue;
            String pkg = node.getPackageName().toString();
            if (w.isFocused() && active!=null && active.getWindowId()==w.getId())return pkg;
            if (w.isFocused() && focused.isEmpty()) focused = pkg;
            if (w.isActive() || visible.isEmpty()) visible = pkg;
        }
        if (activeType == AccessibilityWindowInfo.TYPE_SYSTEM && !activePackage.isEmpty()) {
            // A small system status/navigation window can be active above the focused app.
            // A full chooser or notification shade must continue to own its input.
            float dp=service.getResources().getDisplayMetrics().density;
            if (focused.isEmpty() || activeBounds.isEmpty() || activeBounds.height()>80*dp) return activePackage;
        }
        if (!focused.isEmpty()) return focused;
        boolean accessory = activeType == AccessibilityWindowInfo.TYPE_INPUT_METHOD ||
            activeType == AccessibilityWindowInfo.TYPE_ACCESSIBILITY_OVERLAY ||
            activeType < 0 && !activePackage.equals(eventHost) && isDefaultKeyboard(service,activePackage);
        if (!accessory && !activePackage.isEmpty() && !service.getPackageName().equals(activePackage)) return activePackage;
        if (!visible.isEmpty()) return visible;
        return eventHost;
    }
    // During an app switch the active root can still describe the previous activity
    // even though Android already focused the new window and delivered its package.
    // This lookup is for showing the entry UI. File gestures still verify their own roots.
    static String entryForeground(PlusService service,AccessibilityNodeInfo active,String fallback,
                                  String eventOwner,int eventId){
        AccessibilityWindowInfo focused=null,activeApp=null;
        int activeId=active==null?-1:active.getWindowId();
        for(AccessibilityWindowInfo w:service.getWindows()){
            if(w.getType()==AccessibilityWindowInfo.TYPE_SYSTEM && (w.isFocused() || active!=null && w.getId()==activeId)){
                Rect r=new Rect();w.getBoundsInScreen(r);
                if(r.isEmpty() || r.height()>80*service.getResources().getDisplayMetrics().density){
                    AccessibilityNodeInfo system=w.getId()==activeId?active:w.getRoot();
                    return system==null || system.getPackageName()==null?"":system.getPackageName().toString();
                }
            }
            if(w.getType()!=AccessibilityWindowInfo.TYPE_APPLICATION)continue;
            if(focused==null && w.isFocused())focused=w;
            if(activeApp==null && w.isActive())activeApp=w;
        }
        AccessibilityWindowInfo top=focused!=null?focused:activeApp;
        if(top==null)return foreground(service,active,fallback);
        boolean witnessed=top.getId()==eventId && !eventOwner.isEmpty();
        String current=active!=null && active.getPackageName()!=null?active.getPackageName().toString():"";
        if(top.getId()==activeId && !current.isEmpty() && (!witnessed || current.equals(eventOwner)))return current;
        AccessibilityNodeInfo fresh=top.getRoot();
        if(fresh!=null && fresh.getPackageName()!=null)return fresh.getPackageName().toString();
        return witnessed?eventOwner:"";
    }
    // Only the top app window owns a file-menu click. Do not activate the PDF behind a dialog.
    static AccessibilityWindowInfo exportWindow(PlusService service,String host,AccessibilityNodeInfo active) {
        for(AccessibilityWindowInfo w:service.getWindows()){
            if(w.getType()!=AccessibilityWindowInfo.TYPE_APPLICATION && w.getType()!=AccessibilityWindowInfo.TYPE_SYSTEM)continue;
            AccessibilityNodeInfo r=w.getRoot();
            if(r!=null && host.equals(String.valueOf(r.getPackageName())))return w;
            if(r==null && active!=null && w.getId()==active.getWindowId() && host.equals(String.valueOf(active.getPackageName())))return w;
        }
        return null;
    }
    // Some QQ readers expose the narrow page counter as a separate window above the
    // application. Keep the bounds reported for the same app on the same display.
    static Rect previewBounds(PlusService svc,String owner,AccessibilityWindowInfo top,AccessibilityNodeInfo root,Rect reported){
        float dp=svc.getResources().getDisplayMetrics().density;
        if(FileExport.readerFrame(reported,dp))return reported;
        Rect candidate=new Rect();
        if(root!=null && owner.equals(String.valueOf(root.getPackageName()))){
            root.getBoundsInScreen(candidate);
            if(FileExport.readerFrame(candidate,dp) && (reported.isEmpty() || candidate.contains(reported)))return candidate;
        }
        if(top==null)return reported;
        for(AccessibilityWindowInfo w:svc.getWindows()){
            if(w.getType()!=AccessibilityWindowInfo.TYPE_APPLICATION)continue;
            if(android.os.Build.VERSION.SDK_INT>=33 && w.getDisplayId()!=top.getDisplayId())continue;
            w.getBoundsInScreen(candidate);
            if(!FileExport.readerFrame(candidate,dp) || !reported.isEmpty() && !candidate.contains(reported))continue;
            AccessibilityNodeInfo r=w.getId()==top.getId()?root:w.getRoot();
            // Stop at the first containing application; never reach through another task.
            if(r==null || !owner.equals(String.valueOf(r.getPackageName())))return reported;
            return candidate;
        }
        return reported;
    }
    static boolean keyboardVisible(PlusService service){return keyboardAbove(service,null);}
    static boolean keyboardAbove(PlusService service,AccessibilityWindowInfo app) {
        for(AccessibilityWindowInfo w:service.getWindows()){
            if(app!=null && w.getId()==app.getId())return false;
            if(w.getType()!=AccessibilityWindowInfo.TYPE_INPUT_METHOD)continue;
            Rect bounds=new Rect();w.getBoundsInScreen(bounds);
            if(bounds.height()>70*service.getResources().getDisplayMetrics().density)return true;
        }
        return false;
    }
    static int chatWindowId(PlusService service,String chat,AccessibilityNodeInfo active,String eventHost) {
        if (!chat.equals(foreground(service,active,eventHost))) return -1;
        int activeApp=-1;
        for (AccessibilityWindowInfo w:service.getWindows()) {
            if (w.getType()!=AccessibilityWindowInfo.TYPE_APPLICATION) continue;
            AccessibilityNodeInfo root=w.getRoot();
            if (root==null || !chat.equals(String.valueOf(root.getPackageName()))) continue;
            if(w.isFocused()) return w.getId();
            if(w.isActive() || active!=null && w.getId()==active.getWindowId()) activeApp=w.getId();
        }
        if(activeApp>=0) return activeApp;
        return active!=null && chat.equals(String.valueOf(active.getPackageName())) ? active.getWindowId() : -1;
    }
    private static boolean isDefaultKeyboard(PlusService service,String pkg) {
        if (pkg.isEmpty()) return false;
        String ime = Settings.Secure.getString(service.getContentResolver(),Settings.Secure.DEFAULT_INPUT_METHOD);
        ComponentName id = ime==null?null:ComponentName.unflattenFromString(ime);
        return id!=null && pkg.equals(id.getPackageName());
    }
    static boolean currentAppEvent(PlusService service,int id){
        if(id<0)return false;
        for(AccessibilityWindowInfo w:service.getWindows())if(w.getId()==id)
            return w.getType()==AccessibilityWindowInfo.TYPE_APPLICATION && (w.isFocused() || w.isActive());
        return false;
    }
    static boolean appWindowEvent(PlusService service, int windowId, String pkg) {
        for (AccessibilityWindowInfo w : service.getWindows()) {
            if (w.getId() == windowId) {
                AccessibilityNodeInfo root=w.getRoot();
                return w.getType()==AccessibilityWindowInfo.TYPE_APPLICATION &&
                        (root==null || pkg.contentEquals(String.valueOf(root.getPackageName())));
            }
        }
        return !isDefaultKeyboard(service,pkg);
    }
    static boolean insideComposer(Rect control, Rect app, float density) {
        if (app.isEmpty() || control.isEmpty() || !app.contains(control.centerX(), control.centerY())) return false;
        float size = Math.max(control.width(), control.height()) / density;
        float bottomGap = (app.bottom-control.centerY()) / density;
        return size >= 15 && size <= 80 && control.centerX()-app.left < app.width()*.22f &&
            bottomGap >= 62 && bottomGap <= 175 && control.width() < app.width()*.23f;
    }
    static boolean unnamedComposerClick(PlusService service, AccessibilityNodeInfo src) {
        if (src==null || src.isEditable() || !src.isEnabled() || (src.getText()!=null && src.getText().length()>0) ||
            (src.getContentDescription()!=null && src.getContentDescription().length()>0)) return false;
        Rect button=new Rect(), app=new Rect();
        src.getBoundsInScreen(button);
        int imeTop=Integer.MAX_VALUE;
        for (AccessibilityWindowInfo w : service.getWindows()) {
            if (w.getType()==AccessibilityWindowInfo.TYPE_INPUT_METHOD) {
                Rect ime=new Rect();w.getBoundsInScreen(ime);if(!ime.isEmpty())imeTop=Math.min(imeTop,ime.top);
            }
            if (w.getId()==src.getWindowId() && w.getType()==AccessibilityWindowInfo.TYPE_APPLICATION) w.getBoundsInScreen(app);
        }
        float density=service.getResources().getDisplayMetrics().density;
        if (insideComposer(button,app,density)) return true;
        if (imeTop<app.bottom && imeTop>app.top && button.centerY()<imeTop) {
            float gap=(imeTop-button.centerY())/density;
            return !button.isEmpty() && app.contains(button.centerX(),button.centerY()) && gap<72 &&
                    button.centerX()-app.left<app.width()*.22f && button.width()>=14*density &&
                    button.height()>=14*density && button.width()<80*density && button.height()<80*density;
        }
        return false;
    }
    static boolean hasSourceMenu(List<AccessibilityNodeInfo> roots) {
        for (AccessibilityNodeInfo root : roots) {
            if (AttachmentControls.isMenu(root)) return true;
        }
        return false;
    }
    static boolean hostedGemini(PlusService service,String activity,AccessibilityNodeInfo active) {
        String name=activity.toLowerCase(java.util.Locale.ROOT);
        if(active!=null && PlusService.GOOGLE_HOST.contentEquals(String.valueOf(active.getPackageName())) &&
                AttachmentControls.indexed(active,"活动记录","Activity")!=null &&
                AttachmentControls.indexed(active,"首页","Home")!=null &&
                AttachmentControls.indexed(active,"搜索","Search")!=null)return false;
        if(name.contains("gemini") || name.contains("bard") || name.contains("assistant"))return true;
        for(AccessibilityWindowInfo w:service.getWindows()){
            if(w.getType()!=AccessibilityWindowInfo.TYPE_APPLICATION || !(w.isActive() || w.isFocused()))continue;
            if(AttachmentControls.equalsLabel(w.getTitle(),"Gemini","Google Gemini")){
                AccessibilityNodeInfo n=w.getRoot();
                if(n!=null && PlusService.GOOGLE_HOST.contentEquals(String.valueOf(n.getPackageName())))return true;
            }
        }
        for(AccessibilityNodeInfo r:roots(service,PlusService.GOOGLE_HOST,active)){
            AccessibilityNodeInfo editor=r.findFocus(AccessibilityNodeInfo.FOCUS_INPUT);
            if(editor!=null && editor.isEditable() && editor.getHintText()!=null &&
                    editor.getHintText().toString().toLowerCase(java.util.Locale.ROOT).contains("gemini"))return true;
            // A cold Google-hosted activity can have a generic class, an unfocused
            // composer and a truncated model selector such as "Gemini …".
            Rect frame=new Rect();r.getBoundsInScreen(frame);
            if(frame.isEmpty()){
                AccessibilityWindowInfo window=r.getWindow();
                if(window!=null)window.getBoundsInScreen(frame);
            }
            boolean topBrand=false;
            for(AccessibilityNodeInfo n:r.findAccessibilityNodeInfosByText("Gemini")){
                String t=String.valueOf(n.getText()), d=String.valueOf(n.getContentDescription());
                if(!n.isVisibleToUser())continue;
                if(composerHint(t) || composerHint(d))return true;
                if(brandHeader(n,t,d,frame))topBrand=true;
            }
            if(!topBrand && !frame.isEmpty())topBrand=visibleGeminiHeader(r,frame,new int[]{70});
            if(topBrand && (AttachmentControls.indexed(r,"升级","Upgrade","临时对话","Temporary chat")!=null ||
                AttachmentControls.find(r,"升级","Upgrade","临时对话","Temporary chat")!=null))return true;
        }
        return false;
    }
    private static boolean composerHint(String text){
        return text.matches("(?i)(?:问问|向|与)\\s*Gemini(?:\\s*(?:提问|对话|[0-9].{0,12}))?|(?:Ask|Message) Gemini(?: [0-9].{0,12})?");
    }
    private static boolean brandHeader(AccessibilityNodeInfo n,String text,String desc,Rect frame){
        if(frame.isEmpty())return false;
        Rect pos=new Rect();n.getBoundsInScreen(pos);
        if(pos.isEmpty() || !frame.contains(pos.centerX(),pos.centerY()) ||
                pos.centerY()>frame.top+frame.height()*.21f)return false;
        String pattern="(?i)Gemini(?:[\\s.…⋯0-9-].{0,36})?";
        return text.trim().matches(pattern) || desc.trim().matches(pattern);
    }
    private static boolean visibleGeminiHeader(AccessibilityNodeInfo n,Rect frame,int[] budget){
        if(n==null || budget[0]--<=0)return false;
        if(n.isVisibleToUser() && brandHeader(n,String.valueOf(n.getText()),String.valueOf(n.getContentDescription()),frame))return true;
        for(int i=0;i<n.getChildCount() && budget[0]>0;i++)if(visibleGeminiHeader(n.getChild(i),frame,budget))return true;
        return false;
    }
    // An unlabeled plus is usable only when its own bounds are distinct from the model control.
    static AccessibilityNodeInfo keyboardPlus(PlusService service,AccessibilityNodeInfo root,float dp){
        Rect frame=new Rect(),ime=new Rect();
        for(AccessibilityWindowInfo w:service.getWindows()){
            if(w.getType()==AccessibilityWindowInfo.TYPE_INPUT_METHOD){w.getBoundsInScreen(ime);if(ime.height()>70*dp)break;}
        }
        root.getBoundsInScreen(frame);
        if(ime.height()<=70*dp || frame.isEmpty() || ime.width()<frame.width()*.75f)return null;
        AccessibilityNodeInfo editor=root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT);
        if(editor==null || !editor.isEditable())
            editor=AttachmentControls.action(root,"与 ChatGPT 一起工作","询问 ChatGPT","Ask ChatGPT","Message ChatGPT");
        if(editor==null || !editor.isVisibleToUser())return null;
        Rect field=new Rect();editor.getBoundsInScreen(field);
        if(field.isEmpty() || field.bottom<ime.top-155*dp || field.top>=ime.top)return null;
        List<AccessibilityNodeInfo> controls=new ArrayList<>();
        keyboardRow(root,ime.top,frame,dp,controls,new int[]{900});
        Rect model=new Rect();
        AccessibilityNodeInfo candidate=null;
        for(AccessibilityNodeInfo node:controls){
            Rect r=new Rect();node.getBoundsInScreen(r);
            if(modelLabel(node) && r.left<frame.centerX())model.set(r);
            if(r.centerX()>=frame.left+frame.width()*.16f || r.width()<16*dp || r.width()>54*dp ||
                    r.height()<16*dp || r.height()>54*dp || !node.isClickable() || node.isEditable() ||
                    !blank(node.getText()) || !blank(node.getContentDescription()) || otherComposerControl(node))continue;
            if(candidate!=null && !candidate.equals(node))return null;
            candidate=node;
        }
        if(candidate==null)return null;
        Rect icon=new Rect();candidate.getBoundsInScreen(icon);
        if(!model.isEmpty())
            return icon.right<=model.left && Math.abs(icon.centerY()-model.centerY())<16*dp?candidate:null;
        return icon.centerY()>=field.bottom-4*dp && icon.centerY()<=field.bottom+48*dp?candidate:null;
    }
    private static boolean modelLabel(AccessibilityNodeInfo node){
        String label=String.valueOf(node.getText())+" "+String.valueOf(node.getContentDescription())+" "+String.valueOf(node.getViewIdResourceName());
        return label.matches("(?is).*(?:[0-9]+[.][0-9]+|GPT[- ]?[0-9]|Astra|Thinking|Instant|推理强度|模型|model).*");
    }
    static boolean otherComposerControl(AccessibilityNodeInfo node){
        return otherComposerControl(node,new int[]{40});
    }
    private static boolean otherComposerControl(AccessibilityNodeInfo node,int[] budget){
        if(node==null || !node.isVisibleToUser())return false;
        if(--budget[0]<0)return true;
        if(modelLabel(node) || AttachmentControls.named(node,"发送","发送消息","语音","听写","Send","Send message","Voice","Dictate"))return true;
        for(int i=0;i<node.getChildCount();i++)
            if(otherComposerControl(node.getChild(i),budget))return true;
        return false;
    }
    static boolean modelSheet(List<AccessibilityNodeInfo> roots){
        for(AccessibilityNodeInfo root:roots){
            if(hasSlider(root,new int[]{420}))return true;
            for(AccessibilityNodeInfo text:root.findAccessibilityNodeInfosByText("额度消耗"))
                if(text.isVisibleToUser() && String.valueOf(text.getText()).length()<65)return true;
        }
        return false;
    }
    private static boolean hasSlider(AccessibilityNodeInfo node,int[] budget){
        if(node==null || --budget[0]<0)return false;
        if(node.isVisibleToUser() && String.valueOf(node.getClassName()).matches(".*(?:SeekBar|Slider)"))return true;
        for(int i=0;i<node.getChildCount() && budget[0]>0;i++)
            if(hasSlider(node.getChild(i),budget))return true;
        return false;
    }
    static boolean insideComposerSymbol(AccessibilityNodeInfo root,AccessibilityNodeInfo node,float dp){
        Rect r=new Rect(),frame=new Rect();node.getBoundsInScreen(r);root.getBoundsInScreen(frame);
        return frame.contains(r.centerX(),r.centerY()) && r.centerX()<=frame.left+frame.width()*.20f &&
                frame.bottom-r.centerY()<125*dp;
    }
    private static boolean blank(CharSequence value){return value==null || value.length()==0;}
    private static void keyboardRow(AccessibilityNodeInfo n,int imeTop,Rect frame,float dp,List<AccessibilityNodeInfo> list,int[] budget){
        if(n==null || --budget[0]<0)return;
        Rect r=new Rect();n.getBoundsInScreen(r);
        if(n.isVisibleToUser() && n.isEnabled() && r.centerY()>=imeTop-62*dp &&
                r.centerY()<=imeTop-12*dp && r.height()<=64*dp && frame.contains(r.centerX(),r.centerY()))list.add(n);
        for(int i=n.getChildCount()-1;i>=0 && budget[0]>0;i--)keyboardRow(n.getChild(i),imeTop,frame,dp,list,budget);
    }
    // With an attachment in ChatGPT the editor, plus and model can occupy different
    // rows. Use the current editor and the model control below it as two anchors.
    private static boolean toolbarModel(AccessibilityNodeInfo n){
        String id=String.valueOf(n.getViewIdResourceName()).toLowerCase(java.util.Locale.ROOT);
        if(id.endsWith("/model_selector") || id.endsWith("/model_switcher"))return true;
        for(CharSequence raw:new CharSequence[]{n.getText(),n.getContentDescription()}){
            if(raw==null || raw.length()>65)continue;
            String name=raw.toString().trim().replaceFirst("(?i)[，,]\\s*(?:按钮|button)$","").replaceFirst("^(?:当前模型|选择模型)[：:，, ]+","");
            if(name.matches("(?i)(?:GPT[ -]?[0-9]+(?:[.][0-9]+)?|[0-9]+[.][0-9]+|o[1-9])(?:\\s*[-·,，]?\\s*(?:Astra|Thinking|Instant|Pro|Auto|极高|高|标准|推理|High|Extra high))*") ||
                    AttachmentControls.equalsLabel(name,"模型","选择模型","切换模型","Select model","Model selector"))return true;
        }
        return false;
    }
    static AccessibilityNodeInfo chatGptToolbar(AccessibilityNodeInfo root,float dp,Rect hit){
        Rect frame=new Rect();root.getBoundsInScreen(frame);
        if(frame.isEmpty() || dp<=0)return null;
        AccessibilityNodeInfo editor=root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT);
        if(editor==null || !editor.isEditable())editor=AttachmentControls.indexed(root,
                "与 ChatGPT 一起工作","询问 ChatGPT","Ask ChatGPT","Message ChatGPT");
        if(editor==null || !editor.isVisibleToUser()){
            List<AccessibilityNodeInfo> editors=new ArrayList<>();
            composerFields(root,frame,editors,new int[]{850});
            if(editors.size()!=1)return null;
            editor=editors.get(0);
        }
        Rect field=new Rect();editor.getBoundsInScreen(field);
        if(field.isEmpty() || !frame.contains(field.centerX(),field.centerY()) ||
                field.top<frame.top+frame.height()*.38f || field.width()<45*dp)return null;
        List<AccessibilityNodeInfo> row=new ArrayList<>();
        toolbarRow(root,field,frame,dp,row,new int[]{900});
        Rect model=new Rect();
        for(AccessibilityNodeInfo n:row){
            Rect r=new Rect();n.getBoundsInScreen(r);
            if(!toolbarModel(n) || n.isEditable() || r.left<frame.left+48*dp ||
                    r.left>frame.left+frame.width()*.38f || r.width()>195*dp)continue;
            if(!model.isEmpty() && Math.abs(r.centerY()-model.centerY())>12*dp)return null;
            if(model.isEmpty() || r.left<model.left)model.set(r);
        }
        if(model.isEmpty())return null;
        // A virtual Compose toolbar may expose the model text and editor but omit the plus.
        // Its leading slot must be alone to the left of the model in this same native row.
        int x=(frame.left+model.left)/2,y=model.centerY();
        if(x-frame.left<20*dp || x-frame.left>54*dp || model.left-x<17*dp)return null;
        AccessibilityNodeInfo candidate=null;
        for(AccessibilityNodeInfo n:row){
            if(n.isEditable())continue;
            Rect r=new Rect();n.getBoundsInScreen(r);
            if(r.isEmpty() || r.width()>86*dp || r.height()>66*dp ||
                    Math.abs(r.centerY()-y)>13*dp || r.left>=model.left)continue;
            boolean plus=AttachmentControls.named(n,"+","＋","添加附件","Add attachment");
            if(!plus && (!blank(n.getText()) || !blank(n.getContentDescription()) || otherComposerControl(n))){
                if(r.contains(x,y) || r.centerX()<model.left && n.isClickable())return null;
                continue;
            }
            if((plus || n.isClickable()) && r.centerX()<model.left && r.right<=model.left+3*dp &&
                    Math.abs(r.centerX()-x)<19*dp && r.width()>=14*dp && r.height()>=14*dp){
                if(candidate!=null){
                    Rect old=new Rect();candidate.getBoundsInScreen(old);
                    if(Math.abs(old.centerX()-r.centerX())>6*dp)return null;
                }
                candidate=n;
            }
        }
        if(candidate==null)hit.set(x-1,y-1,x+1,y+1);
        return candidate;
    }
    private static void toolbarRow(AccessibilityNodeInfo n,Rect field,Rect frame,float dp,
                                   List<AccessibilityNodeInfo> row,int[] budget){
        if(n==null || --budget[0]<0)return;
        Rect r=new Rect();n.getBoundsInScreen(r);
        if(n.isVisibleToUser() && n.isEnabled() && !r.isEmpty() && frame.contains(r.centerX(),r.centerY()) &&
                r.height()<=76*dp && r.centerY()>=field.bottom-32*dp && r.centerY()<=field.bottom+78*dp &&
                r.centerX()<frame.centerX())row.add(n);
        for(int i=n.getChildCount()-1;i>=0 && budget[0]>0;i--)toolbarRow(n.getChild(i),field,frame,dp,row,budget);
    }
    static AccessibilityNodeInfo composerPlus(AccessibilityNodeInfo root, float density) {
        AccessibilityNodeInfo editor=root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT);
        if(editor==null || !editor.isEditable())
            editor=AttachmentControls.indexed(root,"与 ChatGPT 一起工作","询问 ChatGPT","Ask ChatGPT","Message ChatGPT","问问 Gemini","向 Gemini 提问","Ask Gemini","Message Gemini","给 DeepSeek 发送消息","发消息或按住说话","Message DeepSeek");
        Rect anchor=new Rect(), window=new Rect();
        root.getBoundsInScreen(window);
        if(editor==null && !window.isEmpty()){
            List<AccessibilityNodeInfo> fields=new ArrayList<>();
            composerFields(root,window,fields,new int[]{240});
            if(fields.size()==1)editor=fields.get(0);
        }
        if(editor==null || !editor.isVisibleToUser())return null;
        editor.getBoundsInScreen(anchor);
        if(anchor.isEmpty() || anchor.top<window.top+window.height()*.38) return null;
        List<AccessibilityNodeInfo> matches=new ArrayList<>();
        composerButtons(root,anchor,window,density,matches,new int[]{480});
        return matches.size()==1 ? matches.get(0) : null;
    }
    private static void composerFields(AccessibilityNodeInfo node,Rect window,List<AccessibilityNodeInfo> fields,int[] budget){
        if(node==null || --budget[0]<0 || fields.size()>1)return;
        if(node.isVisibleToUser() && node.isEditable() && node.isEnabled()){
            Rect r=new Rect();node.getBoundsInScreen(r);
            if(window.contains(r) && r.top>=window.top+window.height()*.38 && r.width()>=window.width()*.25)
                fields.add(node);
        }
        for(int i=0;i<node.getChildCount() && budget[0]>0;i++)composerFields(node.getChild(i),window,fields,budget);
    }
    private static void composerButtons(AccessibilityNodeInfo n,Rect anchor,Rect window,float dp,
        List<AccessibilityNodeInfo> matches,int[] budget) {
        if(n==null || --budget[0]<0 || matches.size()>1) return;
        Rect r=new Rect(); n.getBoundsInScreen(r);
        if(n.isVisibleToUser() && n.isClickable() && n.isEnabled() && !n.isEditable() &&
                (n.getText()==null || n.getText().length()==0) &&
                (n.getContentDescription()==null || n.getContentDescription().length()==0) &&
                r.width()>=15*dp && r.width()<=65*dp && r.height()>=15*dp && r.height()<=65*dp &&
                r.centerX()>window.left && r.centerX()<window.left+window.width()*.19 &&
                r.centerX()<=anchor.left+24*dp && r.centerY()>=anchor.top-4*dp &&
                r.centerY()<=anchor.bottom+47*dp && !r.intersect(anchor) && !otherComposerControl(n)) matches.add(n);
        for(int i=0;i<n.getChildCount() && budget[0]>0;i++)
            composerButtons(n.getChild(i),anchor,window,dp,matches,budget);
    }
    static AccessibilityNodeInfo action(List<AccessibilityNodeInfo> roots,String... names){
        for(AccessibilityNodeInfo root:roots){
            AccessibilityNodeInfo hit=AttachmentControls.action(root,names);
            if(hit!=null)return hit;
        }
        return null;
    }
    static final class DraftState {
        boolean editor, busy, send, disabledSend, failed;
        int named, remove;
        boolean empty(){return editor && disabledSend && !busy && !send && named==0 && remove==0;}
    }
    static DraftState draftState(List<AccessibilityNodeInfo> roots,String filename,float dp){
        DraftState state=new DraftState();
        for(AccessibilityNodeInfo root:roots){
            AccessibilityNodeInfo field=root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT);
            if(field==null || !field.isEditable())field=AttachmentControls.action(root,"与 ChatGPT 一起工作","询问 ChatGPT",
                    "Ask ChatGPT","Message ChatGPT","问问 Gemini","向 Gemini 提问","问 Gemini","Ask Gemini","Message Gemini",
                    "发消息或按住说话","发送消息或按住说话","发消息","Message DeepSeek","Message or hold to talk");
            if(field==null){
                List<AccessibilityNodeInfo> fields=new ArrayList<>();
                Rect frame=new Rect();root.getBoundsInScreen(frame);
                composerFields(root,frame,fields,new int[]{280});
                if(fields.size()==1)field=fields.get(0);
            }
            if(field==null || !field.isVisibleToUser())continue;
            Rect area=new Rect();field.getBoundsInScreen(area);
            if(area.isEmpty())continue;
            state.editor=true;
            area.top-=Math.round(150*dp);area.bottom+=Math.round(65*dp);
            readDraft(root,area,filename,state,new int[]{430});
        }
        return state;
    }
    private static void readDraft(AccessibilityNodeInfo node,Rect band,String filename,DraftState state,int[] budget){
        if(node==null || --budget[0]<0)return;
        Rect bounds=new Rect();node.getBoundsInScreen(bounds);
        if(node.isVisibleToUser() && !bounds.isEmpty() && bounds.centerY()>=band.top && bounds.centerY()<=band.bottom){
            boolean matches=false;
            for(CharSequence raw:new CharSequence[]{node.getText(),node.getContentDescription()}){
                if(raw==null || raw.length()>300)continue;
                for(String part:raw.toString().split("[，,\n]")){
                    String label=part.trim();
                    String prefix=label.replaceFirst("(?:…|[.]{3})+$","").trim();
                    matches|=filename.equals(label) || prefix.length()>=5 && !prefix.equals(label) && filename.startsWith(prefix);
                    if(label.matches("(?i)(?:移除|删除|取消)(?:附件|文件|图片).*|(?:Remove|Clear) (?:attachment|file|image).*"))state.remove++;
                    if(AttachmentControls.equalsLabel(label,"上传失败","Upload failed","Failed to upload"))state.failed=true;
                    if(label.matches("(?i)(?:上传中|正在上传|Uploading)[. …。]*"))state.busy=true;
                    if(AttachmentControls.equalsLabel(label,"发送","发送消息","Send","Send message")){
                        if(node.isEnabled())state.send=true;else state.disabledSend=true;
                    }
                }
            }
            if(matches)state.named++;
        }
        for(int i=0;i<node.getChildCount() && budget[0]>0;i++)readDraft(node.getChild(i),band,filename,state,budget);
    }
    static AccessibilityNodeInfo deepSeekLocal(List<AccessibilityNodeInfo> roots){
        AccessibilityNodeInfo local=action(roots,"本地文件","Local files","Local file");
        if(local==null)return null;
        return (action(roots,"微信文件","WeChat files")!=null || hasSourceMenu(roots)) ? local : null;
    }
    static AccessibilityNodeInfo fileAction(List<AccessibilityNodeInfo> roots) {
        // A sheet's heading can be indexed before the actual upload action. Check
        // every representation of the action before considering generic file labels.
        AccessibilityNodeInfo upload=action(roots,AttachmentControls.UPLOAD);
        for(AccessibilityNodeInfo root:roots){
            if(!AttachmentControls.isMenu(root))continue;
            AccessibilityNodeInfo primary=AttachmentControls.action(root,AttachmentControls.UPLOAD);
            if(primary!=null)return primary;
            AccessibilityNodeInfo file=AttachmentControls.action(root,"文件","Files","File","Attach file","文档","Document","Attach files");
            if(file!=null)return file;
            file=AttachmentControls.action(root,AttachmentControls.FILE);
            if(file!=null)return file;
        }
        return upload;
    }
    private EntryWindows() {}
}
