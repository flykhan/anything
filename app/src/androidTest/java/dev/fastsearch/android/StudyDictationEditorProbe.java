package dev.fastsearch.android;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Instrumentation;
import android.content.Intent;
import android.os.Build;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.Locale;
import java.util.function.BooleanSupplier;

/** Tests the shared real dialog controls with a fake recognizer. Never opens or grants the microphone. */
public final class StudyDictationEditorProbe extends Instrumentation {
    private boolean emulatorShared;
    private Activity host;
    private AlertDialog dialog,cover;
    private StudyVoiceEditor voice;
    private LinearLayout section;
    private EditText front,back;
    private Fake backend;
    private int checks;
    @Override public void onCreate(Bundle args){
        super.onCreate(args);emulatorShared="true".equals(args.getString("emulatorShared"));start();
    }
    @Override public void onStart(){
        Bundle result=new Bundle();Throwable failure=null;
        try{
            check(emulatorShared&&Build.VERSION.SDK_INT==35&&"ranchu".equals(Build.HARDWARE)
                    &&"Android/sdk_phone64_x86_64/emu64x:15/AE3A.240806.019/12368160:userdebug/test-keys".equals(Build.FINGERPRINT)
                    &&StudyVoiceEditor.LAB_PACKAGE.equals(getTargetContext().getPackageName()),
                    "isolated disposable emulator/package only");
            check(getTargetContext().checkSelfPermission(android.Manifest.permission.RECORD_AUDIO)
                    !=android.content.pm.PackageManager.PERMISSION_GRANTED,"probe cannot run if system mic grant exists");
            host=startActivitySync(new Intent().setClassName(getTargetContext(),"dev.fastsearch.android.ProbeActivity")
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            runOnMainSync(()->{
                section=new LinearLayout(host);section.setOrientation(LinearLayout.VERTICAL);
                front=new EditText(host);front.setText("Typed front");section.addView(front);
                back=new EditText(host);back.setText("Typed back");section.addView(back);
                android.widget.ScrollView scroll=new android.widget.ScrollView(host);scroll.addView(section);
                dialog=new AlertDialog.Builder(host).setTitle("Synthetic editor").setView(scroll)
                        .setNegativeButton(android.R.string.cancel,null).create();
                dialog.show();
                backend=new Fake();
                voice=new StudyVoiceEditor(host,dialog,section,front,back,UiTheme.apply(host),()->true,backend);
                dialog.setOnDismissListener(d->voice.close());
            });
            awaitDialogFocus();
            runOnMainSync(()->{
                check(backend.opens==0,"mounting the editor never opens mic or preflight");
                press(R.string.study_voice_back);
                check(backend.opens==1&&backend.last.started==1&&backend.last.locale.toLanguageTag().equals("en-US"),
                        "direct tap opens one default exact-locale session");
                press(R.string.study_voice_allow_mic);
                check(backend.permissionRequests==1&&backend.opens==1&&backend.last.started==1,
                        "permission action does not start another recording or session");
            });
            runOnMainSync(()->{
                press(R.string.study_voice_back);
                FakeSession live=backend.last;
                check(backend.opens==2&&live.started==1&&live.focused.getAsBoolean(),"new press after grant starts foreground session");
                press(R.string.study_voice_done);
                check(live.stopped==1,"visible Stop requests final text");
                live.result("Synthetic transcript");
                EditText review=findField(section,host.getString(R.string.study_voice_review_field));
                check(review!=null&&review.isShown()&&review.getText().toString().equals("Synthetic transcript"),"draft shown for review");
                check(front.getText().toString().equals("Typed front")&&back.getText().toString().equals("Typed back"),
                        "recognition does not edit either side");
                review.setText("Reviewed transcript");
                press(R.string.study_voice_append);
                check(back.getText().toString().equals("Typed back\nReviewed transcript")
                        &&front.getText().toString().equals("Typed front")&&live.closed==1,
                        "explicit Apply only appends to chosen side; running backend is closed");
                press(R.string.study_voice_front);
                FakeSession stale=backend.last;front.append(" edited");stale.result("Do not apply");
                check(stale.closed==1&&!review.isShown()&&front.getText().toString().equals("Typed front edited"),"typing aborts a pending draft");
                press(R.string.study_voice_front);
                cover=new AlertDialog.Builder(host).setMessage("Synthetic focus change").setPositiveButton("Return",null).show();
            });
            awaitAbort();
            runOnMainSync(()->{
                FakeSession unfocused=backend.last;
                check(unfocused.closed==1,"a second window cancels active dictation");
                unfocused.result("Do not show late");
                check(findText(section,host.getString(R.string.study_voice_append))==null,"late callback has no review UI");
                cover.dismiss();
            });
            awaitDialogFocus();
            runOnMainSync(()->{
                press(R.string.study_voice_front);FakeSession dismissed=backend.last;
                dialog.dismiss();voice.close();dismissed.result("No popup could receive this");
                check(dismissed.closed==1,"dialog dismissal releases before any late result");
                check(host.checkSelfPermission(android.Manifest.permission.RECORD_AUDIO)
                        !=android.content.pm.PackageManager.PERMISSION_GRANTED,"test ends without mic access");
            });
        }catch(Throwable error){failure=error;}
        finally{
            if(host!=null)runOnMainSync(()->{
                if(cover!=null)cover.dismiss();
                if(voice!=null)voice.close();
                if(dialog!=null)dialog.dismiss();
                host.finish();
            });
        }
        result.putInt("checks",checks);
        if(failure==null)result.putString("stream","PASS "+checks+" synthetic Study editor UI checks (no mic)\n");
        else{
            java.io.StringWriter details=new java.io.StringWriter();failure.printStackTrace(new java.io.PrintWriter(details));
            result.putString("stream","FAIL after "+checks+" Study editor checks\n"+details);
        }
        finish(failure==null?Activity.RESULT_OK:Activity.RESULT_CANCELED,result);
    }

    private void awaitAbort(){
        long end=SystemClock.uptimeMillis()+5_000;
        java.util.concurrent.atomic.AtomicBoolean ready=new java.util.concurrent.atomic.AtomicBoolean();
        while(SystemClock.uptimeMillis()<end){
            runOnMainSync(()->ready.set(backend.last!=null&&backend.last.closed==1));
            if(ready.get())return;
            SystemClock.sleep(80);
        }
        throw new AssertionError("editor session stayed open while window was covered");
    }

    private void awaitDialogFocus(){
        long end=SystemClock.uptimeMillis()+5_000;
        java.util.concurrent.atomic.AtomicBoolean ready=new java.util.concurrent.atomic.AtomicBoolean();
        while(SystemClock.uptimeMillis()<end){
            runOnMainSync(()->ready.set(dialog!=null&&dialog.isShowing()&&dialog.getWindow().getDecorView().hasWindowFocus()));
            if(ready.get())return;
            SystemClock.sleep(80);
        }
        throw new AssertionError("editor dialog never gained focus");
    }
    private void check(boolean value,String label){if(!value)throw new AssertionError(label);checks++;}
    private void press(int id){
        View target=findText(section,host.getString(id));
        check(target instanceof Button&&target.isEnabled(),host.getString(id)+" is visible and actionable");
        target.performClick();
    }
    private static View findText(View root,String value){
        if(root.getVisibility()!=View.VISIBLE)return null;
        if(root instanceof TextView&&value.contentEquals(((TextView)root).getText()))return root;
        if(root instanceof ViewGroup)for(int i=0;i<((ViewGroup)root).getChildCount();i++){
            View found=findText(((ViewGroup)root).getChildAt(i),value);if(found!=null)return found;
        }
        return null;
    }
    private static EditText findField(View root,String value){
        if(root instanceof EditText&&value.contentEquals(root.getContentDescription()==null?"":root.getContentDescription()))return(EditText)root;
        if(root instanceof ViewGroup)for(int i=0;i<((ViewGroup)root).getChildCount();i++){
            EditText found=findField(((ViewGroup)root).getChildAt(i),value);if(found!=null)return found;
        }
        return null;
    }

    private static final class Fake implements StudyVoiceEditor.Factory {
        int opens,permissionRequests;
        boolean allowed;
        FakeSession last;
        @Override public boolean available(Activity host){return true;}
        @Override public boolean hasPermission(Activity host){return allowed;}
        @Override public void askForPermission(Activity host){permissionRequests++;allowed=true;}
        @Override public StudyVoiceEditor.Session open(Activity host,BooleanSupplier focused,BooleanSupplier idleAudio,
                                                        StudyVoiceEditor.Callback callback){
            opens++;return last=new FakeSession(this,focused,callback);
        }
    }
    private static final class FakeSession implements StudyVoiceEditor.Session {
        final Fake source;final BooleanSupplier focused;final StudyVoiceEditor.Callback callback;
        Locale locale;int started,stopped,closed;
        FakeSession(Fake source,BooleanSupplier focused,StudyVoiceEditor.Callback callback){
            this.source=source;this.focused=focused;this.callback=callback;
        }
        @Override public void start(Locale language){
            started++;locale=language;callback.state(source.allowed?StudyVoiceEditor.State.LISTENING:StudyVoiceEditor.State.NEEDS_PERMISSION);
        }
        @Override public void stop(){stopped++;callback.state(StudyVoiceEditor.State.FINISHING);}
        @Override public void cancel(){callback.state(StudyVoiceEditor.State.IDLE);}
        @Override public void close(){closed++;}
        void result(String text){callback.state(StudyVoiceEditor.State.READY_TO_REVIEW);callback.offer(text);}
    }
}
