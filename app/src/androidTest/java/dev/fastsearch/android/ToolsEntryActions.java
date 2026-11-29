package dev.fastsearch.android;

import android.app.UiAutomation;
import android.os.SystemClock;
import android.view.accessibility.AccessibilityNodeInfo;

import java.util.function.Predicate;

/** Navigate the real tool launcher; never fall back to invoking an Activity or a private method. */
final class ToolsEntryActions {
    static void open(UiAutomation automation,String pkg,String tool) {
        select(automation,pkg,"Open sidebar",false);
        select(automation,pkg,"Anything tools",true);
        select(automation,pkg,tool,true);
    }

    static void openSidebarItem(UiAutomation automation,String pkg,String title) {
        select(automation,pkg,"Open sidebar",false);
        select(automation,pkg,title,true);
    }

    static void click(UiAutomation automation,String pkg,String title) {
        select(automation,pkg,title,false);
    }

    private static void select(UiAutomation automation,String pkg,String label,boolean scroll) {
        long deadline=SystemClock.uptimeMillis()+8_000;
        long nextScroll=SystemClock.uptimeMillis()+350;
        do{
            AccessibilityNodeInfo root=automation.getRootInActiveWindow();
            if(root!=null)try{
                if(pkg.contentEquals(String.valueOf(root.getPackageName()))){
                    if(walk(root,node->node.isVisibleToUser()&&node.isClickable()&&node.isEnabled()
                            &&matches(node,label)&&node.performAction(AccessibilityNodeInfo.ACTION_CLICK),0))return;
                    if(scroll&&SystemClock.uptimeMillis()>=nextScroll){
                        walk(root,node->node.isVisibleToUser()&&node.isScrollable()
                                &&node.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD),0);
                        nextScroll=SystemClock.uptimeMillis()+450;
                    }
                }
            }finally{root.recycle();}
            SystemClock.sleep(75);
        }while(SystemClock.uptimeMillis()<deadline);
        throw new AssertionError("Missing tappable launcher control: "+label);
    }

    private static boolean matches(AccessibilityNodeInfo node,String label){
        String description=String.valueOf(node.getContentDescription());
        return label.contentEquals(String.valueOf(node.getText()))||description.equals(label)||description.startsWith(label+". ");
    }

    private static boolean walk(AccessibilityNodeInfo node,Predicate<AccessibilityNodeInfo> visit,int depth){
        if(visit.test(node))return true;
        if(depth>=24)return false;
        for(int i=0;i<Math.min(100,node.getChildCount());i++){
            AccessibilityNodeInfo child=node.getChild(i);
            if(child!=null)try{if(walk(child,visit,depth+1))return true;}finally{child.recycle();}
        }
        return false;
    }
    private ToolsEntryActions(){}
}
