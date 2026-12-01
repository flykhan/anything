package dev.fastsearch.android;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ComponentName;
import android.content.Intent;
import android.graphics.Typeface;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

/** Production-capable manual workbench. Nothing in this UI starts a native shell or a root attempt. */
public final class TerminalWorkbenchActivity extends Activity {
    static final String LABEL="Terminal & command pad";
    private static final int MAX_TYPED=4096;
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private AtomicBoolean pending;
    private boolean foreground,closed;
    private UiTheme theme;
    private ToolWorkbenchUi ui;
    private Button open,review,cancel,example,jump,copy;
    private EditText typed;
    private TextView status,output,outputHeading;
    private LinearLayout outputPanel, outputAnchor;
    private AlertDialog prompt;

    @Override protected void onCreate(Bundle state){
        theme=UiTheme.apply(this);super.onCreate(state);theme.bars(this);
        getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE);
        ui=new ToolWorkbenchUi(this,theme);
        LinearLayout root=ui.page(LABEL,"Two ways to work locally");
        LinearLayout body=ui.scrollingBody(root);
        LinearLayout pad=ui.section(body);
        pad.addView(ui.heading("Local command pad",16));
        ui.add(pad,label("Type or paste a small built-in program. Supports echo, printf, variables, true, false, set, sleep and exit only. No Android shell, root, file access or network.",13,theme.muted),4,8);
        typed=new EditText(this);typed.setHint(I18n.t(I18n.t("Type built-in commands")));typed.setContentDescription(I18n.t(I18n.t("Local command pad source, not executed until reviewed")));
        typed.setSaveEnabled(false);typed.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS);

        typed.setInputType(android.text.InputType.TYPE_CLASS_TEXT|android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE
                |android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        typed.setImeOptions(EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING|EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        ui.styleEditor(typed);
        typed.setGravity(Gravity.TOP|Gravity.START);typed.setMinLines(4);typed.setMaxLines(8);
        // Refuse an oversized insert as a unit; never execute a silently truncated program.
        typed.setFilters(new android.text.InputFilter[]{(incoming,start,end,dest,from,to)->
                dest.length()-(to-from)+(end-start)>MAX_TYPED?"":null});
        pad.addView(typed,new LinearLayout.LayoutParams(-1,-2));
        LinearLayout buttons=ui.row();
        review=ui.action("Review commands",true,this::review);cancel=ui.action("Cancel run",false,this::cancelWork);
        ui.split(buttons,review);ui.split(buttons,cancel);ui.add(pad,buttons,8,0);
        status=label("Nothing has run.",14,theme.muted);status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);ui.add(pad,status,7,0);
        LinearLayout helpers=ui.row();
        example=ui.action("Load example",false,this::fillExample);
        jump=ui.action("Go to output",false,()->ui.reveal(outputAnchor));
        ui.split(helpers,example);ui.split(helpers,jump);ui.add(pad,helpers,8,0);
        outputPanel=ui.section(body);
        outputHeading=ui.heading("Command output",16);
        outputAnchor=ui.column();outputAnchor.addView(outputHeading);
        outputPanel.addView(outputAnchor);
        output=label("",13,theme.ink);output.setTypeface(Typeface.MONOSPACE);output.setTextIsSelectable(true);output.setSaveEnabled(false);
        output.setAutoLinkMask(0);
        copy=ui.action("Copy output",false,()->ui.copyOutput(output,foreground&&pending==null&&prompt==null));
        ui.add(outputAnchor,copy,6,0);ui.add(outputPanel,output,8,0);
        LinearLayout terminal=ui.section(body);
        terminal.addView(ui.heading("Full terminal",16));
        ui.add(terminal,label("Open your installed Termux app for its own terminal. Anything does not send this draft, a file, or a command.",13,theme.muted),4,8);
        open=ui.action(TerminalHandoff.LABEL,false,this::handoff);
        terminal.addView(open);
        typed.addTextChangedListener(new android.text.TextWatcher(){
            @Override public void beforeTextChanged(CharSequence text,int start,int count,int after){}
            @Override public void onTextChanged(CharSequence text,int start,int before,int count){enable();}
            @Override public void afterTextChanged(android.text.Editable text){}
        });
        setContentView(root);showOutput(null);enable();
    }

    private void fillExample(){
        if(!foreground||closed||pending!=null||prompt!=null||typed.length()!=0)return;
        typed.setText("echo Hello from Anything");
        status.setText(I18n.t(I18n.t("Example loaded. Review it before running.")));
    }

    private void handoff(){
        if(!foreground||pending!=null||prompt!=null)return;
        ComponentName pinned=TerminalHandoff.target(this);
        if(pinned==null){status.setText(I18n.t(I18n.t("Termux is not installed or available in this Android profile. No app was opened.")));return;}
        prompt=new AlertDialog.Builder(this).setTitle(I18n.t(I18n.t("Open Termux separately?")))
                .setMessage(I18n.t(I18n.t("Opens Termux in its own task. Anything sends no command, draft, file or permission. Termux controls its own startup and any permissions or root approval.")))
                .setNegativeButton(I18n.t(I18n.t("Cancel")),null).setPositiveButton(I18n.t(I18n.t("Open Termux")),(d,w)->{
                    if(!foreground||closed||isFinishing())return;
                    Intent launch=pinned.equals(TerminalHandoff.target(this))?TerminalHandoff.launchIntent(pinned):null;
                    if(launch==null){status.setText(I18n.t(I18n.t("The Termux launcher changed. Open it again from the button."))I18n.t(I18n.t("The Termux launcher changed. Open it again from the button.")));return;}
                    try{startActivity(launch);}
                    catch(RuntimeException unavailable){status.setText(I18n.t(I18n.t("Android could not open Termux. No command was sent."))I18n.t(I18n.t("Android could not open Termux. No command was sent.")));}
                }).create();
        prompt.setOnDismissListener(d->prompt=null);ui.showConfirmation(prompt);
    }
    private void review(){
        if(!foreground||pending!=null||prompt!=null)return;
        String source=typed.getText().toString().replace("\r\n","\n");
        LocalScript.Program accepted;
        try{accepted=LocalScript.compile(source);}
        catch(LocalScript.Unsupported unsupported){status.setText(I18n.t(I18n.t("Not run. "))+unsupported.getMessage());return;}
        if(accepted.commands()==0){status.setText(I18n.t(I18n.t("Enter at least one supported command.")));return;}
        LinearLayout review=ui.column();review.setPadding(dp(14),dp(4),dp(14),dp(10));
        review.addView(label("Run this exact in-memory draft once? No shell, files, root or network.",14,theme.muted));
        TextView listing=label(source,14,theme.ink);listing.setTypeface(Typeface.MONOSPACE);review.addView(listing);
        ScrollView content=new ScrollView(this);content.addView(review);
        prompt=new AlertDialog.Builder(this).setTitle(I18n.t(I18n.t("Review built-ins"))).setView(content)
                .setNegativeButton(I18n.t(I18n.t("Cancel")),null).setPositiveButton(I18n.t(I18n.t("Run reviewed commands")),(d,w)->{
                    if(foreground&&!closed&&!isFinishing()&&pending==null&&source.equals(typed.getText().toString().replace("\r\n","\n")))
                        run(accepted);
                }).create();
        prompt.setOnDismissListener(d->prompt=null);ui.showConfirmation(prompt);
    }
    private void run(LocalScript.Program accepted){
        AtomicBoolean token=new AtomicBoolean();pending=token;
        showOutput(null);status.setText(I18n.t(I18n.t("Running reviewed built-ins…")));enable();
        worker.execute(()->{
            LocalScript.Result result=accepted.run(token::get);
            runOnUiThread(()->{
                if(closed||pending!=token)return;
                pending=null;
                if(!foreground)return;
                status.setText(token.get()?I18n.t(I18n.t("Run canceled.")):result.status==LocalScript.Status.EXITED?
                        I18n.t(I18n.t("Finished · Exit "))+result.exitCode:result.message);
                showOutput(token.get()?null:result.output);
                enable();
            });
        });
    }
    private void cancelWork(){
        AtomicBoolean active=pending;
        if(active!=null){active.set(true);status.setText(I18n.t(I18n.t("Canceling the run…")));}
        enable();
    }
    private void showOutput(String result){
        output.setText(result==null?"":result.isEmpty()?I18n.t(I18n.t("No output.")):result);
        boolean displayed=result!=null;
        outputPanel.setVisibility(displayed?View.VISIBLE:View.GONE);
        jump.setVisibility(displayed?View.VISIBLE:View.GONE);
        copy.setVisibility(WorkbenchOutputPolicy.copyable(result)?View.VISIBLE:View.GONE);
    }
    private void enable(){
        boolean ready=foreground&&pending==null&&!closed;
        open.setEnabled(ready);review.setEnabled(ready);typed.setEnabled(ready);
        example.setEnabled(ready&&typed.length()==0);copy.setEnabled(ready);jump.setEnabled(ready);
        cancel.setEnabled(foreground&&pending!=null&&!pending.get());
        cancel.setVisibility(pending==null?View.GONE:View.VISIBLE);
    }
    @Override protected void onResume(){super.onResume();foreground=true;enable();}
    @Override protected void onPause(){
        foreground=false;
        if(prompt!=null)prompt.dismiss();
        if(pending!=null){pending.set(true);pending=null;showOutput(null);status.setText(I18n.t(I18n.t("Run canceled when this screen left the foreground.")));}
        enable();super.onPause();
    }
    @Override protected void onDestroy(){closed=true;worker.shutdownNow();super.onDestroy();}
    private TextView label(String value,int size,int color){return ui.text(value,size,color);}
    private int dp(int px){return ui.dp(px);}
}
