package io.filerelay.ai;

import android.graphics.Rect;
import android.view.accessibility.AccessibilityNodeInfo;
import java.util.Locale;

final class AttachmentControls {
    static final String[] FILE = {"文件", "添加文件", "上传文件", "从设备上传", "从设备中选择", "浏览文件", "本地文件", "从设备选择", "上传文档", "文档", "Attach file", "Upload document", "Files", "File", "Add files", "Upload files", "Upload file", "Attach files", "Browse files", "Upload from device"};
    static final String[] MEDIA = {"拍照", "相机", "照片", "图库", "从相册选择", "从相册中选择", "图片", "相册", "Camera", "Photos", "Gallery", "Take photo", "Take a photo", "Add photos"};
    static final String[] UPLOAD = {"上传文件", "从设备上传", "从设备中选择", "浏览文件", "Upload files", "Upload file", "Upload from device", "Browse files"};
    static final String[] MORE = {"更多", "更多操作", "更多选项", "更多功能", "More", "More options", "More actions", "菜单", "…", "⋯", "···", "•••", "..."};
    static final String[] OPEN_WITH = {"更多打开方式", "更多应用打开", "用其他方式打开", "用其它应用打开", "使用其他方式打开", "其他应用打开此文件", "其他应用打开文件", "用其他应用打开此文件", "选择其他打开方式", "其他应用打开", "用其他应用打开", "使用其他应用打开", "其他打开方式", "用其他应用打开文件", "Open with", "Open in another app"};
    static final String[] DRAWER = {"Show roots", "Open navigation drawer", "Show navigation drawer", "显示根目录", "显示根路径", "显示根文件夹", "打开导航抽屉", "显示位置", "显示存储位置", "打开导航栏"};
    static boolean equalsLabel(CharSequence value, String... choices) {
        if (value == null) return false;
        String s = value.toString().trim();
        for (String x : choices) if (x.equalsIgnoreCase(s)) return true;
        return false;
    }
    static AccessibilityNodeInfo find(AccessibilityNodeInfo root, String... names) {
        return find(root, names, null, new int[]{270});
    }
    static AccessibilityNodeInfo id(AccessibilityNodeInfo root, String id) {
        return find(root, null, id, new int[]{270});
    }
    private static AccessibilityNodeInfo find(AccessibilityNodeInfo node, String[] labels, String id, int[] budget) {
        if (node == null || --budget[0] < 0) return null;
        String nodeId = node.getViewIdResourceName();
        if (node.isVisibleToUser() && (id != null ? nodeId != null && nodeId.endsWith("/"+id) :
            equalsLabel(node.getText(), labels) || equalsLabel(node.getContentDescription(), labels))) return node;
        for (int i=0; i<node.getChildCount() && budget[0]>0; i++) {
            AccessibilityNodeInfo child = find(node.getChild(i), labels, id, budget);
            if (child != null) return child;
        }
        return null;
    }
    static boolean actionLabel(CharSequence value, String... labels) {
        if (value == null || value.length() > 100) return false;
        if (equalsLabel(value, labels)) return true;
        String raw=value.toString();
        if(raw.indexOf('，')<0 && raw.indexOf(',')<0 && raw.indexOf('、')<0 && raw.indexOf('。')<0 &&
                raw.indexOf('\n')<0 && raw.indexOf('｜')<0 && raw.indexOf('|')<0)return false;
        for (String part : raw.split("[，,、。\\n｜|]"))
            if (equalsLabel(part, labels)) return true;
        return false;
    }
    static AccessibilityNodeInfo indexed(AccessibilityNodeInfo root, String... labels) {
        if (root == null) return null;
        for (String label : labels) {
            for (AccessibilityNodeInfo node : root.findAccessibilityNodeInfosByText(label)) {
                if (node.isVisibleToUser() && (actionLabel(node.getText(), labels) ||
                    actionLabel(node.getContentDescription(), labels))) return node;
            }
        }
        return null;
    }
    static boolean named(AccessibilityNodeInfo node,String... labels){
        return node!=null && (actionLabel(node.getText(),labels) || actionLabel(node.getContentDescription(),labels));
    }
    static AccessibilityNodeInfo action(AccessibilityNodeInfo root,String... labels){
        AccessibilityNodeInfo hit=walkActions(root,labels,new int[]{550});
        return hit!=null?hit:indexed(root,labels);
    }
    private static AccessibilityNodeInfo walkActions(AccessibilityNodeInfo node,String[] labels,int[] budget){
        if(node==null || --budget[0]<0)return null;
        if(node.isVisibleToUser() && named(node,labels))return node;
        for(int i=0;i<node.getChildCount() && budget[0]>0;i++){
            AccessibilityNodeInfo hit=walkActions(node.getChild(i),labels,budget);
            if(hit!=null)return hit;
        }
        return null;
    }
    static boolean plus(AccessibilityNodeInfo src, CharSequence eventDesc, CharSequence eventText) {
        String[] labels = {"+","＋","加号","更多附件","附件","Attach","Attachments","Add","添加",
            "Add attachments","Add attachment","添加附件","打开附件菜单","添加照片和文件",
            "Open attachment menu","Add files and more","Add photos and files"};
        if (actionLabel(eventDesc,labels) || actionLabel(eventText,labels)) return true;
        if (src == null) return false;
        String id = src.getViewIdResourceName();
        return actionLabel(src.getContentDescription(),labels) || actionLabel(src.getText(),labels) ||
            id != null && id.toLowerCase(Locale.ROOT).matches(".*/(composer_plus(_button)?|composer_attachment(_button)?|attachment_menu_button|open_attachments_button)");
    }
    // Compose sheets can provide visible children even when their platform text index is empty.
    private static final class MenuLabels {
        boolean file, media, upload, heading;
        int remaining=100;
        boolean complete(){return (file && media) || (upload && heading);}
        void read(CharSequence text){
            if(text==null || text.length()==0 || text.length()>100)return;
            String label=text.toString();
            for(String part:label.split("[，,、。\\n｜|]")){
                file |= equalsLabel(part,FILE);
                media |= equalsLabel(part,MEDIA);
                upload |= equalsLabel(part,UPLOAD);
                heading |= equalsLabel(part,"添加文件","最近","Add files","Recent");
            }
        }
        void labels(AccessibilityNodeInfo n){
            if(n==null || !n.isVisibleToUser())return;
            read(n.getText());read(n.getContentDescription());
        }
        void walk(AccessibilityNodeInfo n){
            if(n==null || remaining--<=0 || complete())return;
            labels(n);
            for(int i=0;i<n.getChildCount() && remaining>0 && !complete();i++)walk(n.getChild(i));
        }
    }
    static boolean isMenu(AccessibilityNodeInfo root){
        if(root==null)return false;
        MenuLabels labels=new MenuLabels();
        labels.walk(root);
        if(labels.complete())return true;
        // Long conversations can place a short native menu beyond the traversal budget.
        if(!labels.file && !labels.upload){
            AccessibilityNodeInfo file=indexed(root,FILE);
            labels.labels(file);
        }
        if(labels.file && indexed(root,MEDIA)!=null)return true;
        if(!labels.upload)labels.upload=action(root,UPLOAD)!=null;
        return labels.upload && (labels.heading || indexed(root,"添加文件","最近","Add files","Recent")!=null);
    }
    static String fileCardAncestor(AccessibilityNodeInfo source,float dp){
        if(source==null)return "";
        Rect hit=new Rect();source.getBoundsInScreen(hit);
        if(hit.isEmpty())return "";
        AccessibilityNodeInfo card=source;
        for(int i=0;i<4 && (card=card.getParent())!=null;i++){
            Rect r=new Rect();card.getBoundsInScreen(r);
            if(r.isEmpty() || r.height()>144*dp || !r.contains(hit.centerX(),hit.centerY()) || card.getWindowId()!=source.getWindowId())break;
            String name=sourceName(card,Integer.MAX_VALUE,new int[]{28});
            if(!name.isEmpty())return name;
        }
        return "";
    }
    static String clickedDocument(java.util.List<CharSequence> texts,CharSequence description){
        java.util.List<CharSequence> parts=new java.util.ArrayList<>(texts);
        parts.add(description);
        for(CharSequence part:parts){
            if(part==null || part.length()>320)continue;
            for(String line:part.toString().split("[，,、｜|\\r\\n]")){
                String title=line.trim();
                if(title.matches("(?i)[^/\\\\]{1,205}\\.(?:pptx?|pdf|docx?|xlsx?|txt)"))return title;
            }
        }
        return "";
    }
    static boolean previewName(String name) {
        String s = name.toLowerCase(Locale.ROOT);
        return s.contains("filepreview") || s.contains("filereader") || s.contains("qbreader") || s.contains("tbsreader") || s.contains("filebrowseactivity") || s.contains("fileviewer") || s.contains("filebrowseractivity") || s.contains("appattachdownload") || s.contains("filedocument") || s.contains("qbfileview") || s.contains("filepreviewactivity") || s.contains("troopfiledetail") || s.contains("filemanageractivity");
    }
    static boolean hasFileTitle(AccessibilityNodeInfo root) {
        if (root == null) return false;
        Rect window = new Rect(); root.getBoundsInScreen(window);
        return hasTitle(root, window.top + window.height()/5, new int[]{180});
    }
    private static boolean hasTitle(AccessibilityNodeInfo n, int bottom, int[] budget) {
        if (n == null || --budget[0] < 0) return false;
        Rect r = new Rect(); n.getBoundsInScreen(r);
        if (r.top > bottom) return false;
        CharSequence s = n.getText();
        if (s != null && n.isVisibleToUser() && r.bottom <= bottom && s.length() <= 230 &&
            s.toString().toLowerCase(Locale.ROOT).matches(".*\\.(pdf|docx?|xlsx?|pptx?|txt|png|jpe?g|webp)(\\s|[.…])*")) return true;
        for(int i=0;i<n.getChildCount() && budget[0]>0;i++) if(hasTitle(n.getChild(i), bottom, budget)) return true;
        return false;
    }
    // A toolbar may expose a complete name later, or clip it to a stable prefix.
    // Store an ellipsis explicitly so that a partial title never compares as a full name.
    static boolean partialTitle(String value){return value.endsWith("…");}
    static boolean agrees(String first,String second){
        if(first.isEmpty() || second.isEmpty())return false;
        if(first.equals(second))return true;
        // A reader title may collapse spaces in the original name, e.g. “4  指令系统.ppt”.
        first=first.replaceAll("[\\s\\p{Z}]+"," ").trim();
        second=second.replaceAll("[\\s\\p{Z}]+"," ").trim();
        if(first.equals(second))return true;
        return partialTitle(first) && second.startsWith(first.substring(0,first.length()-1))
            || partialTitle(second) && first.startsWith(second.substring(0,second.length()-1));
    }
    static String stronger(String first,String second){
        if(first.isEmpty())return second;
        if(second.isEmpty() || !agrees(first,second))return first;
        if(!partialTitle(first))return first;
        return !partialTitle(second) || second.length()>first.length()?second:first;
    }
    static String sourceName(AccessibilityNodeInfo node,int bottom,int[] budget){
        if(node==null || budget[0]--<=0)return "";
        Rect r=new Rect();node.getBoundsInScreen(r);
        if(bottom!=Integer.MAX_VALUE && r.top>bottom)return "";
        String clipped="";
        if(node.isVisibleToUser() && (bottom==Integer.MAX_VALUE || (r.height()>0 && r.bottom<=bottom))){
            for(CharSequence raw:new CharSequence[]{node.getText(),node.getContentDescription()}){
                if(raw==null || raw.length()>240)continue;
                String name=raw.toString().trim();
                if(name.matches("(?i)[^/\\\\\\n\\r…⋯]{1,205}\\.[a-z][a-z0-9]{0,7}") && !name.contains("..."))return name;
                if(bottom!=Integer.MAX_VALUE && name.matches(".+(?:\\.{3,}|…|⋯)+")){
                    String prefix=name.replaceFirst("[.⋯…]+$","").trim();
                    if(prefix.length()>=10 && !prefix.matches(".*[/\\\\\\n\\r…⋯].*"))clipped=prefix+"…";
                }
            }
        }
        for(int i=0;i<node.getChildCount() && budget[0]>0;i++){
            String child=sourceName(node.getChild(i),bottom,budget);
            if(!child.isEmpty() && !partialTitle(child))return child;
            if(clipped.isEmpty())clipped=child;
        }
        return clipped;
    }
    private AttachmentControls() {}
}
