package dev.fastsearch.android;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

/** Safe isolated UI probe; deliberately never requests/starts a shell or su. */
public final class LocalTerminalProbe extends Instrumentation {
    @Override public void onCreate(Bundle args){super.onCreate(args);start();}
    @Override public void onStart(){
        Bundle out=new Bundle();boolean passed=false;Activity panel=null;
        try{
            panel=startActivitySync(new Intent().setClassName(getTargetContext(),"dev.fastsearch.android.LocalTerminalActivity")
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            final Activity live=panel;
            runOnMainSync(()->{
                View root=live.getWindow().getDecorView();
                require(find(root,"Local terminal · lab")!=null,"debug console opens");
                require(find(root,"Open app shell")!=null,"explicit app-shell action");
                require(find(root,"Root diagnostics")!=null,"separate root diagnostics entry");
                View send=find(root,"Send"),stop=find(root,"End session");
                require(send!=null&&!send.isEnabled()&&stop!=null&&!stop.isEnabled(),"no process or input before permission");
                require((live.getWindow().getAttributes().flags&android.view.WindowManager.LayoutParams.FLAG_SECURE)!=0,
                        "private terminal window screen-capture guard");
            });
            out.putString("stream","PASS terminal entry and no default startup. No process or root was requested.\n");passed=true;
        }catch(Throwable failure){
            java.io.StringWriter trace=new java.io.StringWriter();failure.printStackTrace(new java.io.PrintWriter(trace));
            out.putString("stream","FAIL terminal UI probe.\n"+trace);
        }finally{if(panel!=null){Activity close=panel;runOnMainSync(close::finish);}}
        finish(passed?Activity.RESULT_OK:Activity.RESULT_CANCELED,out);
    }
    private static void require(boolean condition,String issue){if(!condition)throw new AssertionError(issue);}
    private static View find(View view,String text){
        if(view instanceof TextView&&text.contentEquals(((TextView)view).getText()))return view;
        if(view instanceof ViewGroup){
            ViewGroup group=(ViewGroup)view;
            for(int i=0;i<group.getChildCount();i++){View found=find(group.getChildAt(i),text);if(found!=null)return found;}
        }
        return null;
    }
}
