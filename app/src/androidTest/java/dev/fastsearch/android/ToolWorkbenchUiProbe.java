package dev.fastsearch.android;

import android.app.Activity;
import android.app.Instrumentation;
import android.app.UiAutomation;
import android.content.ClipData;
import android.content.ClipDescription;
import android.content.ClipboardManager;
import android.content.Intent;
import android.content.res.Configuration;
import android.graphics.Rect;
import android.graphics.drawable.RippleDrawable;
import android.os.Build;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.Button;
import android.widget.TextView;

import java.util.List;
import java.util.function.BooleanSupplier;

/** Actual tool activities, with a Cancel-only native terminal approval check, plus an in-process built-in example. No shell, file or share action. */
public final class ToolWorkbenchUiProbe extends Instrumentation {
    private static final String APP="com.callcraftstudio.anything.terminalstyle.fresh";
    private static final String EMULATOR="Android/sdk_phone64_x86_64/emu64x:15/AE3A.240806.019/12368160:userdebug/test-keys";
    private static final String EXAMPLE="Hello from Anything";
    private boolean authorized;
    private Activity screen;
    private int checks;

    @Override public void onCreate(Bundle args) {
        super.onCreate(args);
        authorized=args!=null && "true".equals(args.getString("emulatorShared"));
        start();
    }

    @Override public void onStart() {
        Bundle result=new Bundle();
        boolean passed=false;
        try {
            require(authorized&&EMULATOR.equals(Build.FINGERPRINT)&&"ranchu".equals(Build.HARDWARE)
                    &&APP.equals(getTargetContext().getPackageName())&&(APP+".test").equals(getContext().getPackageName()),
                    "pinned disposable app and emulator only");
            final Configuration c=getTargetContext().getResources().getConfiguration();
            require(c.screenWidthDp>=350&&c.screenWidthDp<=370,"configure disposable emulator to 360dp portrait");
            open("TerminalWorkbenchActivity");
            requireMain(()->styled("Review commands")&&styled("Load example")&&findText(decor(),"Open Termux")!=null
                    &&findText(decor(),"Nothing has run.")!=null&&hidden("Copy output")
                    &&hidden("Cancel run"),"command pad actions and idle state");
            requireMain(()->findText(decor(),"Load example").performClick()
                    &&findText(decor(),"echo "+EXAMPLE)!=null&&hidden("Copy output")
                    &&!findText(decor(),"Load example").isEnabled(),"loading the sample is editable only, with no output");
            requireMain(()->findText(decor(),"Review commands").performClick(),"request exact sample review");
            await(()->dialog("Review built-ins",false),"review still required for example");
            await(()->dialogAction("Run reviewed commands"),"run the reviewed built-in (no shell)");
            await(()->onMain(()->screen.hasWindowFocus()&&!hidden("Copy output")
                    &&findText(decor(),EXAMPLE+"\n")!=null),"in-process synthetic example result");
            requireMain(()->findText(decor(),"Go to output").performClick(),"jump to the result heading");
            await(()->onMain(()->styled("Copy output")),"visibly reachable copy action");
            requireMain(()->findText(decor(),"Copy output").performClick(),"explicitly copy only the finished example result");
            await(()->onMain(this::readAndClearFixtureClip),"clipboard exact sample and Android sensitive flag");
            closeScreen();

            open("LocalScriptActivity");
            requireMain(()->styled("Choose .sh")&&styled("Run once")&&!findText(decor(),"Run once").isEnabled()
                    &&findText(decor(),"Script preview")!=null&&hidden("Go to source")&&hidden("Copy output"),"script preview is ready but run disabled");
            closeScreen();

            open("LocalTerminalActivity");
            requireMain(()->styled("Open app shell")&&styled("Root diagnostics")&&styled("Send")
                    &&!findText(decor(),"Send").isEnabled()&&styled("End session")&&hidden("Copy output"),"terminal opens inert with clear controls");
            requireMain(()->findText(decor(),"Open app shell").performClick(),"open acknowledgement only");
            await(()->dialog("Open a local app shell?",false),"unchanged disclosure dialog");
            await(()->dialog("Cancel",true),"cancel without launching a shell");
            requireMain(()->!findText(decor(),"Send").isEnabled()&&findText(decor(),"Open app shell").isEnabled(),
                    "cancel leaves terminal and Send inactive");
            result.putString("stream","PASS "+checks+" UI assertions; no file, shell, root, or external app launched.\n");
            passed=true;
        } catch (Throwable failure) {
            result.putString("stream","FAIL after "+checks+" UI checks: "
                    +(failure instanceof AssertionError?failure.getMessage():failure.getClass().getSimpleName())+"\n");
        } finally { closeScreen(); }
        finish(passed?Activity.RESULT_OK:Activity.RESULT_CANCELED,result);
    }

    private void open(String className) {
        screen=startActivitySync(new Intent().setClassName(APP,"dev.fastsearch.android."+className)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        await(()->onMain(()->screen.hasWindowFocus()&&decor().getWidth()>0),"wait for "+className);
        requireMain(()->findDescription(decor(),"Back")!=null
                &&fits(findDescription(decor(),"Back")),"visible accessible header Back");
    }

    private void closeScreen() {
        Activity active=screen;
        screen=null;
        if(active!=null) {
            runOnMainSync(active::finish);
            waitForIdleSync();
        }
    }

    private boolean hidden(String title) {
        View view=findText(decor(),title);
        return view==null||!view.isShown();
    }

    private boolean readAndClearFixtureClip() {
        ClipboardManager clipboard=screen.getSystemService(ClipboardManager.class);
        ClipData clip=clipboard==null?null:clipboard.getPrimaryClip();
        if(clip==null||clip.getItemCount()!=1||!"Anything output".contentEquals(clip.getDescription().getLabel())
                ||!(EXAMPLE+"\n").contentEquals(clip.getItemAt(0).getText()))return false;
        android.os.PersistableBundle metadata=clip.getDescription().getExtras();
        clipboard.clearPrimaryClip();
        return metadata!=null&&metadata.getBoolean(ClipDescription.EXTRA_IS_SENSITIVE,false);
    }

    private View decor(){return screen.getWindow().getDecorView();}

    private boolean styled(String title) {
        View view=findText(decor(),title);
        return view instanceof Button&&view.getBackground() instanceof RippleDrawable&&fits(view)
                && ((Button)view).getLineCount()>=1;
    }

    private boolean fits(View view) {
        float density=view.getResources().getDisplayMetrics().density;
        Rect visible=new Rect();
        return view.getWidth()>=Math.round(48*density)&&view.getHeight()>=Math.round(48*density)
                &&view.getGlobalVisibleRect(visible)&&visible.width()==view.getWidth();
    }

    private static View findText(View view,String title) {
        if(view instanceof TextView&&title.contentEquals(((TextView)view).getText()))return view;
        if(view instanceof ViewGroup) {
            ViewGroup group=(ViewGroup)view;
            for(int i=0;i<group.getChildCount();i++){View match=findText(group.getChildAt(i),title);if(match!=null)return match;}
        }
        return null;
    }

    private static View findDescription(View view,String title) {
        if(view.getContentDescription()!=null&&title.contentEquals(view.getContentDescription()))return view;
        if(view instanceof ViewGroup) {
            ViewGroup group=(ViewGroup)view;
            for(int i=0;i<group.getChildCount();i++){View match=findDescription(group.getChildAt(i),title);if(match!=null)return match;}
        }
        return null;
    }

    private boolean dialogAction(String title){return dialog(title,true);}

    private boolean dialog(String title,boolean click) {
        AccessibilityNodeInfo root=getUiAutomation(UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES).getRootInActiveWindow();
        if(root==null)return false;
        try {
            List<AccessibilityNodeInfo> nodes=root.findAccessibilityNodeInfosByText(title);
            try {
                for(AccessibilityNodeInfo node:nodes)
                    if(APP.equals(String.valueOf(node.getPackageName()))&&title.equalsIgnoreCase(String.valueOf(node.getText()))
                            &&(!click||node.isEnabled()&&node.performAction(AccessibilityNodeInfo.ACTION_CLICK)))return true;
                return false;
            } finally { for(AccessibilityNodeInfo node:nodes)node.recycle(); }
        } finally { root.recycle(); }
    }

    private boolean onMain(BooleanSupplier assertion) {
        boolean[] out={false};
        runOnMainSync(()->out[0]=assertion.getAsBoolean());
        return out[0];
    }
    private void requireMain(BooleanSupplier assertion,String reason){require(onMain(assertion),reason);}
    private void await(BooleanSupplier condition,String reason) {
        long end=SystemClock.uptimeMillis()+5000;
        do { if(condition.getAsBoolean()){checks++;return;} SystemClock.sleep(40); } while(SystemClock.uptimeMillis()<end);
        throw new AssertionError(reason);
    }
    private void require(boolean good,String reason){if(!good)throw new AssertionError(reason);checks++;}
}
