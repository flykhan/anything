package dev.fastsearch.android;

import android.app.Activity;
import android.app.Instrumentation;
import android.app.UiAutomation;
import android.content.ComponentName;
import android.content.Intent;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.EditText;
import android.widget.TextView;

import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;

/** Does not invoke Termux or any subprocess. Uses a pinned disposable package. */
public final class TerminalWorkbenchProbe extends Instrumentation {
    private static final String APP="com.callcraftstudio.anything.terminal.fresh";
    private static final String MARKER="ANY_WORKBENCH_SYNTHETIC";
    private Activity panel;
    private int checks;
    @Override public void onCreate(Bundle args){super.onCreate(args);start();}
    @Override public void onStart(){
        Bundle report=new Bundle();boolean pass=false;
        try{
            require(APP.equals(getTargetContext().getPackageName())&&(APP+".test").equals(getContext().getPackageName()),
                    "disposable test package required");
            ComponentName known=new ComponentName("com.termux","com.termux.ProbeLauncher");
            Intent outgoing=TerminalHandoff.launchIntent(known);
            require(known.equals(outgoing.getComponent())&&Intent.ACTION_MAIN.equals(outgoing.getAction())
                    &&outgoing.hasCategory(Intent.CATEGORY_LAUNCHER),"fresh explicit normal launcher");
            require(outgoing.getExtras()==null&&outgoing.getData()==null&&outgoing.getType()==null
                    &&outgoing.getClipData()==null&&outgoing.getSelector()==null
                    &&outgoing.getFlags()==(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED),
                    "no contents, grants, pending result or runnable payload");
            require(TerminalHandoff.launchIntent(new ComponentName("other.package","other.package.Trap"))==null,
                    "different package refused");
            panel=startActivitySync(new Intent(getTargetContext(),TerminalWorkbenchActivity.class)
                    .putExtra("command","printf SHOULD_NOT_RUN")
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            awaitMain(()->panel.hasWindowFocus()&&view("Nothing has run.")!=null,"empty inert incoming draft");
            onMain(()->{
                EditText typed=input(decor());
                require(typed!=null&&typed.length()==0,"inbound extras never auto-populate");
                require(view("Open Termux")!=null,"separate installed terminal button visible");
                typed.setText("echo a | echo b");
                require(view("Review commands").performClick(),"request safe parser review");
                require(viewPrefix("Not run. Line")!=null,"shell operator refused, not reinterpreted");
                typed.setText("printf '"+MARKER+"'");
                require(view(MARKER)==null&&view("Review commands").performClick(),"entered text does not run until confirmed");
            });
            requireMain(()->view(MARKER)==null,"awaiting explicit consent");
            await(()->clickApproval(),5500,"positive built-ins consent only");
            awaitMain(()->view(MARKER)!=null&&view("Finished · Exit 0")!=null,"exact reviewed built-in executed");
            report.putString("stream","PASS "+checks+" workbench checks, no external terminal or subprocess launched.\n");pass=true;
        }catch(Throwable failed){
            report.putString("stream","FAIL after "+checks+" workbench assertions: "
                    +(failed instanceof AssertionError?failed.getMessage():failed.getClass().getSimpleName())+"\n");
        }finally{if(panel!=null)onMain(panel::finish);}
        finish(pass?Activity.RESULT_OK:Activity.RESULT_CANCELED,report);
    }
    private boolean clickApproval(){
        AccessibilityNodeInfo root=getUiAutomation(UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES).getRootInActiveWindow();
        if(root==null)return false;
        try{
            if(!APP.contentEquals(string(root.getPackageName()))||!nodes(root,"Review built-ins",false))return false;
            return nodes(root,"Run reviewed commands",true);
        }finally{root.recycle();}
    }
    private static boolean nodes(AccessibilityNodeInfo root,String label,boolean click){
        List<AccessibilityNodeInfo> copies=root.findAccessibilityNodeInfosByText(label);
        try{
            for(AccessibilityNodeInfo node:copies)if(APP.contentEquals(string(node.getPackageName()))
                    &&label.equalsIgnoreCase(string(node.getText()))
                    &&(!click||node.isEnabled()&&node.isClickable()&&node.performAction(AccessibilityNodeInfo.ACTION_CLICK)))return true;
            return false;
        }finally{for(AccessibilityNodeInfo node:copies)node.recycle();}
    }
    private static String string(CharSequence value){return value==null?"":value.toString();}
    private void onMain(Runnable operation){runOnMainSync(operation);}
    private void awaitMain(BooleanSupplier check,String reason){
        await(()->{AtomicBoolean ok=new AtomicBoolean();onMain(()->ok.set(check.getAsBoolean()));return ok.get();},5500,reason);
    }
    private void requireMain(BooleanSupplier check,String reason){
        AtomicBoolean ok=new AtomicBoolean();onMain(()->ok.set(check.getAsBoolean()));require(ok.get(),reason);
    }
    private void await(BooleanSupplier check,long limit,String reason){
        long end=SystemClock.uptimeMillis()+limit;
        do{if(check.getAsBoolean()){checks++;return;}SystemClock.sleep(40);}while(SystemClock.uptimeMillis()<end);
        throw new AssertionError(reason);
    }
    private void require(boolean condition,String why){if(!condition)throw new AssertionError(why);checks++;}
    private View decor(){return panel.getWindow().getDecorView();}
    private View view(String text){return find(decor(),text,false);}
    private View viewPrefix(String text){return find(decor(),text,true);}
    private static EditText input(View v){
        if(v instanceof EditText)return (EditText)v;
        if(v instanceof ViewGroup){ViewGroup group=(ViewGroup)v;for(int i=0;i<group.getChildCount();i++){
            EditText candidate=input(group.getChildAt(i));if(candidate!=null)return candidate;
        }}
        return null;
    }
    private static View find(View v,String text,boolean prefix){
        if(v instanceof TextView && !(v instanceof EditText)){
            String value=((TextView)v).getText().toString();
            if(prefix?value.startsWith(text):value.equals(text))return v;
        }
        if(v instanceof ViewGroup){ViewGroup group=(ViewGroup)v;for(int i=0;i<group.getChildCount();i++){
            View candidate=find(group.getChildAt(i),text,prefix);if(candidate!=null)return candidate;
        }}
        return null;
    }
}
