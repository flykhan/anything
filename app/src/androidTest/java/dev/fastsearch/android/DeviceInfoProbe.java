package dev.fastsearch.android;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Intent;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.KeyEvent;
import android.view.View;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.ViewGroup;
import android.widget.Switch;
import android.widget.ImageButton;
import android.widget.TextView;

import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;

/** UI/lifecycle probe only: does not simulate current or assert OEM sensor presence. */
public final class DeviceInfoProbe extends Instrumentation {
    private int checks;
    private Activity start, active;
    @Override public void onCreate(Bundle args){super.onCreate(args);start();}
    @Override public void onStart(){
        Bundle out=new Bundle();boolean success=false;
        try{
            start=startActivitySync(new Intent(getTargetContext(),MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            ActivityMonitor opened=addMonitor(DeviceInfoActivity.class.getName(),null,false);
            ToolsEntryActions.open(getUiAutomation(),getTargetContext().getPackageName(),"Device info");
            active=waitForMonitorWithTimeout(opened,8_000);
            require(active instanceof DeviceInfoActivity,"device info reached from the sidebar launcher");
            View decor=active.getWindow().getDecorView();
            await(()->find(decor,"Sampled ",true)!=null&&active.hasWindowFocus(),"initial snapshot shown");
            AtomicReference<Switch> live=new AtomicReference<>();
            runOnMainSync(()->{
                require(find(decor,"Device info",false)!=null&&find(decor,"Net battery current",false)!=null,"native battery screen");
                require(find(decor,"Positive current enters",true)!=null,"net current rather than charger power documented");
                Switch check=(Switch)find(decor,"Live battery samples (every 2 s)",false);
                require(check!=null&&!check.isChecked(),"manual sampling default");live.set(check);
                BatteryTrendView graph=findGraph(decor);
                require(graph!=null&&!graph.isShown(),"no reading chart before explicit live consent");
                View refresh=decor.findViewWithTag("device-refresh");
                require(refresh instanceof ImageButton&&"Refresh".contentEquals(refresh.getContentDescription())
                        &&refresh.isEnabled()&&refresh.performClick(),"accessible icon refresh button");
                require(check.getTrackDrawable()!=null&&check.getThumbDrawable()!=null,"Anything-themed toggle surfaces");
                require(find(decor,"Android battery usage",false)!=null&&find(decor,"Est. time to full",false)!=null,
                        "official battery usage handoff and Android estimate reachable");
                Intent usage=DeviceInfoActivity.batteryUsageIntent(active.getPackageManager());
                require(usage==null||(usage.getComponent()!=null&&Intent.ACTION_POWER_USAGE_SUMMARY.equals(usage.getAction())
                        &&usage.getData()==null&&usage.getExtras()==null&&usage.getFlags()==0),"battery handoff has no data, extras or grants");
                require(find(decor,"Battery and charging",false)!=null&&find(decor,"Memory and storage",false)!=null
                        &&find(decor,"Thermal",false)!=null,"system readings remain grouped by subject");
            });
            await(()->decor.findViewWithTag("device-refresh").isEnabled(),"manual refresh finished");
            AtomicReference<String> time=new AtomicReference<>();
            runOnMainSync(()->{
                live.get().setChecked(true);time.set(((TextView)find(decor,"Sampled ",true)).getText().toString());
            });
            await(()->!time.get().contentEquals(((TextView)find(decor,"Sampled ",true)).getText()),"visible live sampling updates");
            await(()->findGraph(decor).isShown()&&(find(decor,"Live current: ",true)!=null
                    ||find(decor,"Android has not reported a current reading in this session",false)!=null),
                    "only actual supported current or a clear missing-reading message");
            runOnMainSync(()->live.get().setChecked(false));
            await(()->!findGraph(decor).isShown()&&find(decor,"Waiting for live current readings",false)!=null,
                    "unchecking erases and hides the session chart");
            runOnMainSync(()->{
                live.get().setChecked(true);
                View storage=find(decor,"Open storage overview",false);
                require(storage!=null&&storage.performClick(),"device screen's native storage navigation");
            });
            await(()->!live.get().isChecked(),"pause clears live consent and stops the timer");
            awaitWindow("Storage overview",true,"Device-origin overview opens");
            ActivityMonitor back=watchDeviceInfo();
            sendKeyDownUpSync(KeyEvent.KEYCODE_BACK);
            active=waitForMonitorWithTimeout(back,8_000);
            require(active instanceof DeviceInfoActivity,"system Back returns to Device info");
            assertLiveOffAndOpenOverview();

            ActivityMonitor close=watchDeviceInfo();
            ToolsEntryActions.click(getUiAutomation(),getTargetContext().getPackageName(),"Close");
            active=waitForMonitorWithTimeout(close,8_000);
            require(active instanceof DeviceInfoActivity,"header Close returns to Device info");
            assertLiveOffAndOpenOverview();

            ActivityMonitor volumeReturn=watchDeviceInfo();
            awaitVolumeClick();
            awaitWindow("Storage overview",false,"explicit volume choice exits the overview");
            require(waitForMonitorWithTimeout(volumeReturn,1_250)==null,"explicit volume choice does not reopen Device info");

            ToolsEntryActions.openSidebarItem(getUiAutomation(),getTargetContext().getPackageName(),"Storage overview");
            awaitWindow("Storage overview",true,"ordinary sidebar overview opens");
            ActivityMonitor sidebarReturn=watchDeviceInfo();
            sendKeyDownUpSync(KeyEvent.KEYCODE_BACK);
            awaitWindow("Storage overview",false,"ordinary overview dismisses");
            require(waitForMonitorWithTimeout(sidebarReturn,1_250)==null,"ordinary overview never opens Device info on Back");
            out.putString("stream","PASS "+checks+" Device info UI/lifecycle assertions. Sensor values depend on the device.\n");success=true;
        }catch(Throwable failure){
            java.io.StringWriter trace=new java.io.StringWriter();failure.printStackTrace(new java.io.PrintWriter(trace));
            out.putString("stream","FAIL after "+checks+" Device info checks.\n"+trace);
        }finally{if(active!=null)runOnMainSync(active::finish);if(start!=null)runOnMainSync(start::finish);}
        finish(success?Activity.RESULT_OK:Activity.RESULT_CANCELED,out);
    }
    private ActivityMonitor watchDeviceInfo(){return addMonitor(DeviceInfoActivity.class.getName(),null,false);}
    private void assertLiveOffAndOpenOverview(){
        final View decor=active.getWindow().getDecorView();
        await(()->active.hasWindowFocus(),"returned Device info is in foreground");
        runOnMainSync(()->{
            Switch live=(Switch)find(decor,"Live battery samples (every 2 s)",false);
            require(live!=null&&!live.isChecked(),"returning does not re-enable live battery observations");
            View storage=find(decor,"Open storage overview",false);
            require(storage!=null&&storage.performClick(),"reopen Device-origin overview");
        });
        awaitWindow("Storage overview",true,"reopened overview appears");
    }
    private void awaitWindow(String label,boolean visible,String message){
        long until=SystemClock.uptimeMillis()+6_500;
        do{
            if(overviewNode(label,false)==visible){require(true,message);return;}
            SystemClock.sleep(75);
        }while(SystemClock.uptimeMillis()<until);
        require(false,message);
    }
    private void awaitVolumeClick(){
        long until=SystemClock.uptimeMillis()+6_500;
        do{
            if(overviewNode("Internal storage",true)){require(true,"activate the actual volume card");return;}
            SystemClock.sleep(75);
        }while(SystemClock.uptimeMillis()<until);
        require(false,"activate the actual volume card");
    }
    private boolean overviewNode(String label,boolean clickParent){
        AccessibilityNodeInfo root=getUiAutomation().getRootInActiveWindow();
        if(root==null)return false;
        boolean result=false;
        try{
            if(!getTargetContext().getPackageName().contentEquals(String.valueOf(root.getPackageName())))return false;
            java.util.List<AccessibilityNodeInfo> hits=root.findAccessibilityNodeInfosByText(label);
            if(hits!=null)for(AccessibilityNodeInfo hit:hits)try{
                if(!hit.isVisibleToUser()||!label.contentEquals(String.valueOf(hit.getText())))continue;
                if(!clickParent){result=true;continue;}
                if(result)continue;
                AccessibilityNodeInfo parent=hit.getParent();
                if(parent!=null)try{result=parent.isClickable()&&parent.performAction(AccessibilityNodeInfo.ACTION_CLICK);}
                finally{parent.recycle();}
            }finally{hit.recycle();}
        }finally{root.recycle();}
        return result;
    }
    private void await(BooleanSupplier condition,String title){
        long deadline=SystemClock.uptimeMillis()+6500;
        AtomicBoolean met=new AtomicBoolean();
        do{
            runOnMainSync(()->met.set(condition.getAsBoolean()));
            if(met.get())break;
            SystemClock.sleep(55);
        }while(SystemClock.uptimeMillis()<deadline);
        require(met.get(),title);
    }
    private void require(boolean passed,String label){if(!passed)throw new AssertionError(label);checks++;}
    private static BatteryTrendView findGraph(View node){
        if(node instanceof BatteryTrendView)return (BatteryTrendView)node;
        if(node instanceof ViewGroup){
            ViewGroup group=(ViewGroup)node;
            for(int i=0;i<group.getChildCount();i++){
                BatteryTrendView graph=findGraph(group.getChildAt(i));
                if(graph!=null)return graph;
            }
        }
        return null;
    }
    private static View find(View node,String word,boolean prefix){
        if(node instanceof TextView){
            String value=((TextView)node).getText().toString();
            if(prefix?value.startsWith(word):value.equals(word))return node;
        }
        if(node instanceof ViewGroup){
            ViewGroup group=(ViewGroup)node;
            for(int i=0;i<group.getChildCount();i++){View found=find(group.getChildAt(i),word,prefix);if(found!=null)return found;}
        }
        return null;
    }
}
