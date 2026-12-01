package dev.fastsearch.android;

import android.app.Activity;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.InputType;
import android.view.View;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.widget.Button;
import android.widget.EditText;
import android.widget.TextView;

import java.io.IOException;
import java.io.InterruptedIOException;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.Callable;
import java.util.concurrent.Future;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/** Standalone opt-in lab panel: intentionally not attached to FileViewerActivity or production playback. */
final class SubdlSubtitleLabPanel implements AutoCloseable {
    private static final ThreadPoolExecutor REQUESTS=new ThreadPoolExecutor(1,1,20,TimeUnit.SECONDS,
            new ArrayBlockingQueue<>(1),task->{Thread t=new Thread(task,"subdl-opt-in");t.setDaemon(true);return t;},
            new ThreadPoolExecutor.AbortPolicy());
    static{REQUESTS.allowCoreThreadTimeOut(true);}
    private static final SubdlSubtitleProvider.RateGate QUOTAS=new SubdlSubtitleProvider.RateGate();
    private final Activity owner;
    private final Consumer<Selection> selected;
    private final Handler main=new Handler(Looper.getMainLooper());
    private final AppSheet sheet;
    private final EditText key,title,language;
    private final TextView notice;
    private final List<View> transientRows=new ArrayList<>();
    private Button search;
    private SubdlSubtitleProvider session;
    private Future<?> work;
    private int generation;
    private boolean closed;

    static SubdlSubtitleLabPanel open(Activity activity,Consumer<Selection> callback){
        SubdlSubtitleLabPanel panel=new SubdlSubtitleLabPanel(activity,callback);
        panel.sheet.show();return panel;
    }
    private SubdlSubtitleLabPanel(Activity owner,Consumer<Selection> selected){
        this.owner=owner;this.selected=selected;
        sheet=new AppSheet(owner,"Find subtitles on SubDL");
        if(sheet.getWindow()!=null)sheet.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        sheet.setOnDismissListener(dialog->close());
        sheet.content.addView(sheet.text("Optional. Search sends the title and language you type, and your own API key, to SubDL. "
                +"It does not send the video, local path or filename. Search and download count toward your account limits.",13,sheet.theme.muted));
        key=entry("Your SubDL API key, not your password",InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD);
        key.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS);
        title=entry("Type a title",InputType.TYPE_CLASS_TEXT);
        language=entry("Language code, e.g. en or bn",InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        notice=sheet.text("",13,sheet.theme.muted);
        notice.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);sheet.content.addView(notice);
        search=button("Search SubDL",this::search);sheet.content.addView(search);
        sheet.action("Close",false,false,null);
    }
    private EditText entry(String hint,int type){
        EditText value=new EditText(owner);value.setHint(hint);value.setSingleLine();value.setInputType(type);
        value.setTextColor(sheet.theme.ink);value.setHintTextColor(sheet.theme.muted);value.setSaveEnabled(false);
        value.setImeOptions(EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING);
        value.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(160)});
        sheet.content.addView(value,new android.widget.LinearLayout.LayoutParams(-1,-2));return value;
    }
    private Button button(String text,Runnable command){
        Button value=new Button(owner);value.setText(text);value.setAllCaps(false);value.setTextColor(sheet.theme.ink);
        value.setMinHeight(sheet.dp(48));value.setMaxLines(2);
        value.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
        value.setOnClickListener(view->command.run());
        return value;
    }
    private void search(){
        if(closed||work!=null)return;
        SubdlSubtitleProvider.Criteria criteria;
        try{criteria=new SubdlSubtitleProvider.Criteria(title.getText().toString(),language.getText().toString());}
        catch(IllegalArgumentException invalid){notice.setText(invalid.getMessage());return;}
        if(key.length()>0){
            Editable editor=key.getText();
            char[] entered=new char[editor.length()];
            editor.getChars(0,entered.length,entered,0);editor.clear();
            try{
                SubdlSubtitleProvider replacement=new SubdlSubtitleProvider(new SubdlHttpsTransport(),QUOTAS,entered);
                if(session!=null)session.close();
                session=replacement;
            }catch(IllegalArgumentException invalid){notice.setText(invalid.getMessage());return;}
            finally{Arrays.fill(entered,'\0');}
        }
        SubdlSubtitleProvider api=session;
        if(api==null){notice.setText(I18n.t(I18n.t("Enter an API key from your own SubDL account.")));return;}
        clearResults();
        long until=System.nanoTime()+TimeUnit.SECONDS.toNanos(22);
        notice.setText(I18n.t(I18n.t("Searching SubDL…")));
        submit(()->api.search(criteria,()->allow(until)),this::showMatches);
    }
    private void showMatches(List<SubdlSubtitleProvider.Candidate> matches){
        clearResults();
        notice.setText(matches.isEmpty()?I18n.t(I18n.t("No confirmed single-file SRT matches. Subtitle packs are not downloaded."))
                :I18n.t(I18n.t("Choose a release. Timing may differ from your video. Selecting one sends one download request.")));
        for(SubdlSubtitleProvider.Candidate match:matches){
            Button candidate=button(match.label+" · "+match.language.toUpperCase(java.util.Locale.ROOT),()->download(match));
            transientRows.add(candidate);sheet.content.addView(candidate);
        }
    }
    private void download(SubdlSubtitleProvider.Candidate candidate){
        if(closed||work!=null||session==null)return;
        SubdlSubtitleProvider api=session;
        long until=System.nanoTime()+TimeUnit.SECONDS.toNanos(22);
        notice.setText(I18n.t(I18n.t("Getting the selected plain-text subtitle…")));
        submit(()->api.fetch(candidate,()->allow(until)),track->{
            Selection match=new Selection("SubDL · "+candidate.label,track);
            sheet.dismiss();
            selected.accept(match);
        });
    }
    private static void allow(long deadline)throws IOException{
        if(Thread.currentThread().isInterrupted()||System.nanoTime()-deadline>=0)
            throw new InterruptedIOException("The SubDL request was stopped.");
    }
    private <T> void submit(Callable<T> invoke,Consumer<T> result){
        int expected=++generation;
        WeakReference<SubdlSubtitleLabPanel> reference=new WeakReference<>(this);
        Handler loop=main;
        search.setEnabled(false);for(View row:transientRows)row.setEnabled(false);
        try{work=REQUESTS.submit(()->{
            T value=null;String error=null;
            try{value=invoke.call();}catch(IOException problem){error=problem.getMessage();}
            catch(Exception problem){error="The SubDL request couldn’t be finished.";}
            T delivered=value;String failed=error;
            loop.post(()->{
                SubdlSubtitleLabPanel panel=reference.get();
                if(panel==null||panel.closed||expected!=panel.generation||panel.owner.isFinishing()||panel.owner.isDestroyed())return;
                panel.work=null;panel.search.setEnabled(true);for(View row:panel.transientRows)row.setEnabled(true);
                if(delivered==null)panel.notice.setText(failed==null?I18n.t(I18n.t("The SubDL request couldn’t be finished.")):failed);
                else result.accept(delivered);
            });
        });}catch(RejectedExecutionException busy){
            search.setEnabled(true);for(View row:transientRows)row.setEnabled(true);
            notice.setText(I18n.t(I18n.t("A SubDL request is still finishing. Try again.")));
        }
    }
    private void clearResults(){for(View row:transientRows)sheet.content.removeView(row);transientRows.clear();}
    @Override public void close(){
        if(closed)return;
        closed=true;generation++;key.getText().clear();
        if(work!=null){work.cancel(true);work=null;REQUESTS.purge();}
        if(session!=null){session.close();session=null;}
        if(sheet.isShowing())sheet.dismiss();
    }
    static final class Selection {
        final String label;
        final LocalSubtitleTrack track;
        Selection(String label,LocalSubtitleTrack track){this.label=label;this.track=track;}
    }
}
