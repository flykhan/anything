package dev.fastsearch.android;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.EditText;
import android.widget.TextView;

import java.lang.reflect.Field;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;

/** Pinned disposable-debug-only probe. All shell inputs are fixed, local and read-only. */
public final class LocalTerminalAcceptanceProbe extends Instrumentation {
    private static final String APP="com.callcraftstudio.anything.terminal.fresh";
    private static final String PTY_APP="com.callcraftstudio.anything.terminal.pty.fresh";
    private static final String PTY_IMAGE="Android/sdk_phone64_x86_64/emu64x:15/AE3A.240806.019/12368160:userdebug/test-keys";
    private static final String TTY_TEST="test -t 0 && test -t 1 && test -t 2 && printf 'ANY_PRIVATE_REAL_TTY\\n'";
    private static final String AUTH_ARG="allowLocalTerminalAcceptance";
    private static final String AUTH_VALUE="confirmed-disposable-terminal-guest";
    private static final String ACTIVITY="dev.fastsearch.android.LocalTerminalActivity";
    private static final String APP_CONFIRM="Open a local app shell?", ROOT_CONFIRM="Open root diagnostics?";
    private static final String PRINT_MARKER="ANY_TERMINAL_ACCEPTED";
    private static final String BOUND_MARKER="ANY_TERMINAL_BOUND_END";
    private static final String OVERLAY_TITLE="Disposable probe focus overlay";
    private boolean confirmed,pty;
    private String expectedApp;
    private Activity panel;
    private AlertDialog overlay;
    private int checks;

    @Override public void onCreate(Bundle args){
        super.onCreate(args);
        pty=args!=null&&"confirmed-disposable-pty-guest".equals(args.getString("allowLocalPtyAcceptance"));
        expectedApp=pty?PTY_APP:APP;
        confirmed=pty||(args!=null&&AUTH_VALUE.equals(args.getString(AUTH_ARG)));start();
    }
    @Override public void onStart(){
        Bundle out=new Bundle();boolean pass=false;
        try{
            Context target=getTargetContext();
            ApplicationInfo info=target.getApplicationInfo();
            require(confirmed&&expectedApp.equals(target.getPackageName())&&(expectedApp+".test").equals(getContext().getPackageName())
                    &&(info.flags&ApplicationInfo.FLAG_DEBUGGABLE)!=0&&info.uid>0&&info.uid==android.os.Process.myUid()
                    &&(!pty||("ranchu".equals(android.os.Build.HARDWARE)&&PTY_IMAGE.equals(android.os.Build.FINGERPRINT))),
                    "disposable debug package, explicit opt-in and non-root process UID required");
            panel=startActivitySync(new Intent().setClassName(target,ACTIVITY).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            String open=pty?"Open local PTY":"Open app shell";
            awaitMain(()->panel.hasWindowFocus()&&button(open)!=null,"terminal is visible and focused");
            requireMain(()->!enabled("Send")&&!enabled("End session")&&session()==null,"no initial shell");

            if(pty)requireMain(()->button("Root diagnostics")==null,"PTY lab does not expose root");
            else{
                // Only the cancellation handler is ever chosen in the root dialog.
                clickPanel("Root diagnostics");
                await(()->dialogHas(ROOT_CONFIRM),5500,"root approval warning shown");
                clickDialog(ROOT_CONFIRM,"Cancel");
                awaitMain(()->panel.hasWindowFocus()&&session()==null&&!enabled("Send"),"root canceled with no session");
            }

            clickPanel(open);
            await(()->dialogHas(APP_CONFIRM),5500,"app shell confirmation shown");
            requireMain(()->session()==null&&!enabled("Send"),"shell not started before positive confirmation");
            clickDialog(APP_CONFIRM,"Open local shell"); // The sole positive action in this probe.
            awaitMain(()->panel.hasWindowFocus()&&enabled("Send")&&hasText("APP UID "+info.uid+(pty?" · local PTY, plain text":" · local pipe shell")),
                    "hot shell verified the target application UID");
            final Process subprocess=childProcess();
            require(subprocess!=null&&subprocess.isAlive(),"real app-UID subprocess is running");
            if(pty){
                submit(TTY_TEST);
                awaitMain(()->transcript().contains("ANY_PRIVATE_REAL_TTY\n"),
                        "all three real child file descriptors are terminal devices");
            }

            // Exercise the Editable insertion/filter path; no ClipboardManager or external paste state.
            pasteEquivalent("printf 'ANY_TERMINAL_BLOCKED_ONE\\n'\nprintf 'ANY_TERMINAL_BLOCKED_TWO\\n'");
            requireMain(()->input().length()==0,"multiline insertion rejected as a unit");
            pasteEquivalent("printf '"+PRINT_MARKER+"\\n'");
            requireMain(()->input().getText().toString().contains(PRINT_MARKER),"one line remains as a draft");
            assertNotExecuted(PRINT_MARKER);
            clickPanel("Send");
            awaitMain(()->transcript().contains(PRINT_MARKER+"\n")&&!transcript().contains("ANY_TERMINAL_BLOCKED"),
                    "fixed printf runs only after Send; rejected multiline text never executes");
            submit("/system/bin/id -u");
            awaitMain(()->transcript().contains("\n"+info.uid+"\n"),"actual shell UID matches non-root app UID");

            submit("printf 'BEGIN%52000s"+BOUND_MARKER+"\\n' 'x'");
            awaitMain(()->transcript().contains(BOUND_MARKER+"\n")&&transcript().startsWith("[Older output was dropped.]\n"),
                    "bounded transcript has clipping notice and last marker");
            requireMain(()->transcript().length()<=48_000+"[Older output was dropped.]\n".length()
                    &&!transcript().contains(PRINT_MARKER),"older text dropped instead of storing more output");

            // A real test-owned modal window removes Activity window focus without invoking su or changing Android settings.
            runOnMainSync(()->{
                overlay=new AlertDialog.Builder(panel).setTitle(OVERLAY_TITLE)
                        .setMessage("Testing console focus loss.").setPositiveButton("Done",null).show();
            });
            awaitMain(()->!panel.hasWindowFocus()&&session()==null&&!enabled("Send"),
                    "focus loss closes session instead of only hiding the input");
            await(()->!subprocess.isAlive(),5500,"managed actual subprocess terminates");
            requireMain(()->input().length()==0&&transcript().isEmpty(),"focus loss clears command and output");
            runOnMainSync(()->{overlay.dismiss();overlay=null;});
            awaitMain(()->panel.hasWindowFocus()&&!enabled("Send")&&session()==null,"focus return does not restart the shell");
            pass=true;
            out.putString("stream","PASS "+checks+" isolated terminal checks; positive app approval only, no su or root command requested.\n");
        }catch(Throwable failure){
            // Generic probe failures do not dump live command text, paths, root output or system data.
            out.putString("stream","FAIL after "+checks+" terminal assertions: "+failure.getClass().getSimpleName()
                    +": "+(failure instanceof AssertionError?failure.getMessage():"probe error")+".\n");
        }finally{
            if(panel!=null)runOnMainSync(()->{if(overlay!=null)overlay.dismiss();panel.finish();});
        }
        finish(pass?Activity.RESULT_OK:Activity.RESULT_CANCELED,out);
    }

    private void submit(String oneReadOnlyCommand){
        if(!"/system/bin/id -u".equals(oneReadOnlyCommand) && !(pty&&TTY_TEST.equals(oneReadOnlyCommand))
                &&!("printf 'BEGIN%52000s"+BOUND_MARKER+"\\n' 'x'").equals(oneReadOnlyCommand))
            throw new AssertionError("unexpected test command");
        pasteEquivalent(oneReadOnlyCommand);clickPanel("Send");
    }
    private void pasteEquivalent(String inserted){
        runOnMainSync(()->input().getText().replace(0,input().length(),inserted));
    }
    private void assertNotExecuted(String marker){
        long end=SystemClock.uptimeMillis()+650;
        do{
            AtomicBoolean present=new AtomicBoolean();
            runOnMainSync(()->present.set(transcript().contains(marker)));
            if(present.get())throw new AssertionError("insertion unexpectedly dispatched a command");
            SystemClock.sleep(50);
        }while(SystemClock.uptimeMillis()<end);
        checks++;
    }
    private void clickPanel(String label){
        if(!label.equals("Send")&&!(pty?label.equals("Open local PTY"):
                (label.equals("Root diagnostics")||label.equals("Open app shell"))))
            throw new AssertionError("unexpected panel action");
        requireMain(()->{View v=button(label);return panel.hasWindowFocus()&&v!=null&&v.isEnabled()&&v.performClick();},
                "visible action "+label);
    }
    private void clickDialog(String title,String action){
        boolean permitted=(!pty&&ROOT_CONFIRM.equals(title)&&"Cancel".equals(action))
                ||(APP_CONFIRM.equals(title)&&"Open local shell".equals(action));
        if(!permitted)throw new AssertionError("unapproved dialog action");
        await(()->{
            AccessibilityNodeInfo root=getUiAutomation(android.app.UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES).getRootInActiveWindow();
            if(root==null)return false;
            try{
                if(!expectedApp.contentEquals(text(root.getPackageName()))||!nodeHas(root,title,false))return false;
                return nodeHas(root,action,true);
            }finally{root.recycle();}
        },5500,"dialog action "+action);
    }
    private boolean dialogHas(String title){
        AccessibilityNodeInfo node=getUiAutomation(android.app.UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES).getRootInActiveWindow();
        if(node==null)return false;
        try{return expectedApp.contentEquals(text(node.getPackageName()))&&nodeHas(node,title,false);}
        finally{node.recycle();}
    }
    private boolean nodeHas(AccessibilityNodeInfo root,String label,boolean click){
        List<AccessibilityNodeInfo> found=root.findAccessibilityNodeInfosByText(label);
        try{
            for(AccessibilityNodeInfo n:found)if(expectedApp.contentEquals(text(n.getPackageName()))&&label.equalsIgnoreCase(text(n.getText()))
                    &&(!click||(n.isEnabled()&&n.isClickable()&&n.performAction(AccessibilityNodeInfo.ACTION_CLICK))))return true;
            return false;
        }finally{for(AccessibilityNodeInfo n:found)n.recycle();}
    }
    private static String text(CharSequence value){return value==null?"":value.toString();}
    private void awaitMain(BooleanSupplier test,String label){
        await(()->{AtomicBoolean okay=new AtomicBoolean();runOnMainSync(()->okay.set(test.getAsBoolean()));return okay.get();},
                10_500,label);
    }
    private void await(BooleanSupplier test,long milliseconds,String label){
        long by=SystemClock.uptimeMillis()+milliseconds;
        do{
            if(test.getAsBoolean()){checks++;return;}
            SystemClock.sleep(45);
        }while(SystemClock.uptimeMillis()<by);
        throw new AssertionError(label);
    }
    private void requireMain(BooleanSupplier test,String label){
        AtomicBoolean okay=new AtomicBoolean();runOnMainSync(()->okay.set(test.getAsBoolean()));require(okay.get(),label);
    }
    private void require(boolean good,String label){if(!good)throw new AssertionError(label);checks++;}
    private EditText input(){return (EditText)getField(panel,"input");}
    private String transcript(){return ((TextView)getField(panel,"transcript")).getText().toString();}
    private Object session(){return getField(panel,"session");}
    private Process childProcess(){
        AtomicReference<Process> process=new AtomicReference<>();
        runOnMainSync(()->{
            Object active=session();
            if(active!=null)synchronized(active){process.set((Process)getField(active,"process"));}
        });
        return process.get();
    }
    private static Object getField(Object object,String name){
        try{Field field=object.getClass().getDeclaredField(name);field.setAccessible(true);return field.get(object);}
        catch(ReflectiveOperationException denied){throw new AssertionError("terminal probe could not inspect "+name);}
    }
    private boolean enabled(String label){View v=button(label);return v!=null&&v.isEnabled();}
    private boolean hasText(String text){return button(text)!=null;}
    private View button(String text){return find(panel.getWindow().getDecorView(),text);}
    private static View find(View view,String wanted){
        if(view instanceof TextView&&wanted.contentEquals(((TextView)view).getText()))return view;
        if(view instanceof ViewGroup){
            ViewGroup group=(ViewGroup)view;
            for(int i=0;i<group.getChildCount();i++){View choice=find(group.getChildAt(i),wanted);if(choice!=null)return choice;}
        }
        return null;
    }
}
