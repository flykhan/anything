package dev.fastsearch.android;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.res.Configuration;
import android.os.Bundle;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

/** Measures the production frame with synthetic viewport/inset inputs; no storage or external picker. */
public final class ToolInputPickerGeometryProbe extends Instrumentation {
    private boolean confirmed;
    private int checks;
    @Override public void onCreate(Bundle args){
        super.onCreate(args);
        confirmed=args!=null&&"synthetic-picker-geometry".equals(args.getString("guard"));
        start();
    }
    @Override public void onStart(){
        Bundle out=new Bundle();
        Context app=getTargetContext();
        String name=app.getPackageName();
        AtomicReference<Throwable> failure=new AtomicReference<>();
        try{
            check(confirmed&&BuildConfig.DEBUG&&(name.equals("com.callcraftstudio.anything.stockfiles.fresh")
                    ||name.equals("com.callcraftstudio.anything.nativeqa.fresh")
                    ||name.equals("com.callcraftstudio.anything.scannerpicker.fresh"))
                    &&(name+".test").equals(getContext().getPackageName()),"exact debug lab package");
            runOnMainSync(()->{
                try{
                    geometry(app,"portrait/gesture",390,810,0,29,0,24,1f,true,false);
                    geometry(app,"compact/cutout",320,340,12,22,16,28,1f,true,false);
                    geometry(app,"docked keyboard",360,640,0,25,0,365,1f,true,false);
                    geometry(app,"narrow/200% text",280,368,12,26,12,27,2f,true,false);
                    geometry(app,"large text and short keyboard viewport",320,300,8,25,8,122,2f,true,false);
                    geometry(app,"RTL/large text",320,390,16,24,12,30,2f,true,true);
                    geometry(app,"no provider fallback",360,260,0,24,0,28,1f,false,false);
                }catch(Throwable error){failure.set(error);}
            });
            if(failure.get()!=null)throw new AssertionError("Picker geometry",failure.get());
            out.putString("stream","PASS "+checks+" production-layout geometry assertions using synthetic insets\n");
            finish(Activity.RESULT_OK,out);
        }catch(Throwable error){
            java.io.StringWriter trace=new java.io.StringWriter();
            error.printStackTrace(new java.io.PrintWriter(trace));
            out.putString("stream","FAIL after "+checks+" geometry assertions\n"+trace);
            finish(Activity.RESULT_CANCELED,out);
        }
    }

    private void geometry(Context app,String kind,int width,int height,int left,int top,int right,int bottom,
                          float fontScale,boolean fallback,boolean rtl){
        Configuration adjusted=new Configuration(app.getResources().getConfiguration());
        adjusted.fontScale=fontScale;
        Context theme=app.createConfigurationContext(adjusted);
        ToolInputPickerLayout frame=new ToolInputPickerLayout(theme);
        if(rtl)frame.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        frame.setPadding(dp(theme,left),dp(theme,top),dp(theme,right),dp(theme,bottom));
        for(int i=0;i<4;i++){
            TextView fake=new TextView(theme);fake.setText("Synthetic search controls "+i);fake.setTextSize(16);
            frame.controls.addView(fake,new LinearLayout.LayoutParams(-1,dp(theme,54)));
        }
        View results=new View(theme);
        frame.body.addView(results,new LinearLayout.LayoutParams(-1,0,1f));
        TextView notice=new TextView(theme);notice.setMaxLines(2);notice.setTextSize(13);
        notice.setText("No matching files. Try the trusted system chooser in the action bar.");
        frame.body.addView(notice,new LinearLayout.LayoutParams(-1,-2));
        AtomicInteger commits=new AtomicInteger(),opens=new AtomicInteger();
        Button primary=new Button(theme); primary.setTextSize(13);primary.setAllCaps(false);
        primary.setText("Use 32 files");primary.setOnClickListener(v->commits.incrementAndGet());
        Button stock=fallback?new Button(theme):null;
        if(stock!=null){
            stock.setTextSize(13);stock.setAllCaps(false);stock.setText("Android Files");
            stock.setOnClickListener(v->opens.incrementAndGet());
        }
        LinearLayout actions=frame.addActions(primary,stock,0xff000000);
        int widthPx=dp(theme,width),heightPx=dp(theme,height);
        frame.measure(View.MeasureSpec.makeMeasureSpec(widthPx,View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(heightPx,View.MeasureSpec.EXACTLY));
        frame.layout(0,0,widthPx,heightPx);
        check(frame.body.getBottom()<=actions.getTop(),kind+": browsing area cannot cover actions");
        check(frame.controlScroll.getHeight()<=frame.body.getHeight(),kind+": controls bound to browsing height");
        check(actions.getBottom()==heightPx-dp(theme,bottom),kind+": respects bottom navigation/IME inset");
        check(actions.getLeft()>=dp(theme,left)&&actions.getRight()<=widthPx-dp(theme,right),kind+": respects side insets");
        within(theme,actions,primary,kind+": Use selection");
        check(primary.performClick()&&commits.get()==1&&opens.get()==0,kind+": Use selection independent click");
        if(stock!=null){
            within(theme,actions,stock,kind+": Android Files");
            check(primary.getRight()<=stock.getLeft()||stock.getRight()<=primary.getLeft(),kind+": both buttons fully distinct");
            check(stock.performClick()&&opens.get()==1&&commits.get()==1,kind+": Android Files independent click");
        }else check(actions.getChildCount()==1&&primary.getWidth()==actions.getWidth()
                -actions.getPaddingLeft()-actions.getPaddingRight(),kind+": no hidden gap without fallback");
    }

    private void within(Context app,LinearLayout row,Button button,String name){
        check(button.getLeft()>=row.getPaddingLeft()&&button.getRight()<=row.getWidth()-row.getPaddingRight(),
                name+" fully contained horizontally");
        check(button.getTop()>=0&&button.getBottom()<=row.getHeight(),name+" fully contained vertically");
        check(button.getWidth()>=dp(app,48)&&button.getHeight()>=dp(app,48),name+" has at least a 48dp tap target");
        check(button.getLineCount()>0&&button.getLineCount()<=2,name+" label fits a bounded number of lines");
    }

    private static int dp(Context context,int value){return Math.round(value*context.getResources().getDisplayMetrics().density);}
    private void check(boolean result,String detail){if(!result)throw new AssertionError(detail);checks++;}
}
