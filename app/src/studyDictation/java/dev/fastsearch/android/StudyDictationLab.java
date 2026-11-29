package dev.fastsearch.android;

import android.Manifest;
import android.annotation.TargetApi;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.speech.RecognitionListener;
import android.speech.RecognitionSupport;
import android.speech.RecognitionSupportCallback;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;

import java.util.ArrayList;
import java.util.Locale;
import java.util.Objects;
import java.util.function.BooleanSupplier;

/** Optional debug-source-only recognizer. Call solely from an explicitly visible Study editor. */
final class StudyDictationLab implements AutoCloseable {
    private static final String LAB_PACKAGE="com.callcraftstudio.anything.studydictation.fresh";

    interface Ui {
        void stateChanged(StudyDictationSession.Status status);
        /** Present for explicit review in a separate UI field. Never directly edit a deck/card. */
        void offerUnsavedDraft(String text);
    }

    private final Handler main=new Handler(Looper.getMainLooper());
    private final Activity activity;
    private final BooleanSupplier editorFocused;
    private final StudyDictationSession session;

    StudyDictationLab(Activity activity,BooleanSupplier editorFocused,BooleanSupplier noCompetingAudio,Ui ui){
        checkMain();
        this.activity=Objects.requireNonNull(activity);
        this.editorFocused=Objects.requireNonNull(editorFocused);
        Objects.requireNonNull(noCompetingAudio);Objects.requireNonNull(ui);
        session=new StudyDictationSession(new StudyDictationSession.Driver(){
            @Override public boolean available(){return platformMayOffer(activity);}
            @Override public boolean visible(){return canSeeEditor();}
            @Override public boolean canUseAudio(){return noCompetingAudio.getAsBoolean();}
            @Override public boolean permission(){return hasPermission();}
            @Override public StudyDictationSession.Handle check(String tag,StudyDictationSession.Listener listener){
                if(!platformMayOffer(activity))return null;
                return Api33.check(activity,main,tag,listener);
            }
            @Override public StudyDictationSession.Timer later(long ms,Runnable action){
                main.postDelayed(action,ms);return ()->main.removeCallbacks(action);
            }
            @Override public void state(StudyDictationSession.Status status){ui.stateChanged(status);}
            @Override public void draft(String text){ui.offerUnsavedDraft(text);}
        });
    }

    static boolean platformMayOffer(Activity activity){
        if(Build.VERSION.SDK_INT<33||!LAB_PACKAGE.equals(activity.getPackageName())
                ||(activity.getApplicationInfo().flags&ApplicationInfo.FLAG_DEBUGGABLE)==0)return false;
        try {return SpeechRecognizer.isOnDeviceRecognitionAvailable(activity);}
        catch(RuntimeException unavailable){return false;}
    }

    boolean active(){checkMain();return session.active();}
    void start(Locale locale){checkMain();session.start(locale);}
    void stop(){checkMain();session.stop();}
    void cancel(){checkMain();session.cancel();}
    @Override public void close(){checkMain();session.close();}

    // Permission belongs to the host UI and never starts listening.
    boolean hasPermission(){
        return activity.checkSelfPermission(Manifest.permission.RECORD_AUDIO)==PackageManager.PERMISSION_GRANTED;
    }
    private boolean canSeeEditor(){
        return !activity.isFinishing()&&!activity.isDestroyed()&&editorFocused.getAsBoolean();
    }
    private static void checkMain(){
        if(Looper.myLooper()!=Looper.getMainLooper())throw new IllegalStateException("Study dictation uses the main thread");
    }

    @TargetApi(33)
    private static final class Api33 implements StudyDictationSession.Handle,RecognitionListener {
        private final SpeechRecognizer recognizer;
        private final Handler main;
        private final StudyDictationSession.Listener listener;
        private final Intent request;
        private boolean disposed,armed,reportedSupport,installedConfirmed;

        static Api33 check(Activity owner,Handler main,String tag,StudyDictationSession.Listener listener){
            // No generic/remote recognizer, model downloads, injected audio or speech UI Intents.
            SpeechRecognizer recognizer=SpeechRecognizer.createOnDeviceSpeechRecognizer(owner);
            Api33 handle=new Api33(recognizer,main,tag,listener);
            try{
                recognizer.setRecognitionListener(handle);
                recognizer.checkRecognitionSupport(handle.request,action->{main.post(action);},new RecognitionSupportCallback(){
                    @Override public void onSupportResult(RecognitionSupport support){
                        if(handle.disposed||handle.reportedSupport)return;
                        handle.reportedSupport=true;
                        try{
                            handle.installedConfirmed=support!=null&&StudyOfflineRecognitionPolicy.installed(tag,
                                    support.getInstalledOnDeviceLanguages(),support.getOnlineLanguages());
                        }catch(RuntimeException invalid){
                            listener.failed(StudyDictationSession.Status.UNAVAILABLE);return;
                        }
                        listener.checked(handle.installedConfirmed);
                    }
                    @Override public void onError(int code){
                        if(handle.disposed||handle.reportedSupport)return;
                        handle.reportedSupport=true;
                        listener.failed(status(code));
                    }
                });
                return handle;
            }catch(RuntimeException unavailable){handle.dispose();throw unavailable;}
        }

        private Api33(SpeechRecognizer recognizer,Handler main,String tag,StudyDictationSession.Listener listener){
            this.recognizer=recognizer;this.main=main;this.listener=listener;
            request=new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                    .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL,RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                    .putExtra(RecognizerIntent.EXTRA_LANGUAGE,tag)
                    .putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE,true)
                    .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS,false)
                    .putExtra(RecognizerIntent.EXTRA_MAX_RESULTS,1);
        }
        @Override public void begin(){
            if(disposed||armed||!installedConfirmed)throw new IllegalStateException("Study mic not armed by a confirmed model");
            armed=true;
            recognizer.startListening(request);
        }
        @Override public void finish(){if(!disposed&&armed)recognizer.stopListening();}
        @Override public void dispose(){
            if(disposed)return;
            disposed=true;
            if(armed)try {recognizer.cancel();}catch(RuntimeException gone){}
            try {recognizer.destroy();}catch(RuntimeException gone){}
        }
        private void post(Runnable action){main.post(()->{if(!disposed&&armed)action.run();});}
        @Override public void onReadyForSpeech(Bundle ignored){post(listener::listening);}
        @Override public void onBeginningOfSpeech(){post(listener::listening);}
        @Override public void onEndOfSpeech(){post(listener::finishedListening);}
        @Override public void onError(int code){post(()->listener.failed(status(code)));}
        @Override public void onResults(Bundle result){
            String top=null;
            try{
                ArrayList<String> list=result==null?null:result.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
                if(list!=null&&!list.isEmpty())top=list.get(0);
            }catch(RuntimeException malformed){post(()->listener.failed(StudyDictationSession.Status.INVALID_RESULT));return;}
            if(top!=null&&top.length()>600){post(()->listener.failed(StudyDictationSession.Status.INVALID_RESULT));return;}
            String candidate=top;
            post(()->listener.result(candidate));
        }
        @Override public void onRmsChanged(float rms){}
        @Override public void onBufferReceived(byte[] ignored){}
        @Override public void onPartialResults(Bundle ignored){}
        @Override public void onEvent(int type,Bundle ignored){}

        private static StudyDictationSession.Status status(int code){
            switch(code){
                case SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS:return StudyDictationSession.Status.NEEDS_PERMISSION;
                case SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE:
                case SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED:return StudyDictationSession.Status.NO_INSTALLED_MODEL;
                case SpeechRecognizer.ERROR_RECOGNIZER_BUSY:return StudyDictationSession.Status.AUDIO_BUSY;
                case SpeechRecognizer.ERROR_NO_MATCH:
                case SpeechRecognizer.ERROR_SPEECH_TIMEOUT:return StudyDictationSession.Status.NO_SPEECH;
                // Even if an engine incorrectly signals a network error, never retry on any other engine.
                default:return StudyDictationSession.Status.UNAVAILABLE;
            }
        }
    }
}
