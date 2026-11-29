package dev.fastsearch.android;

import android.Manifest;
import android.app.Activity;
import android.content.pm.PackageManager;

import java.util.Locale;
import java.util.function.BooleanSupplier;

/** Loaded only with the isolated debug source set and package ID. */
final class StudyDictationEntry implements StudyVoiceEditor.Factory {
    @Override public boolean available(Activity activity){return StudyDictationLab.platformMayOffer(activity);}
    @Override public boolean hasPermission(Activity activity){
        return activity.checkSelfPermission(Manifest.permission.RECORD_AUDIO)==PackageManager.PERMISSION_GRANTED;
    }
    @Override public void askForPermission(Activity activity){
        if(available(activity)&&!hasPermission(activity))
            activity.requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO},85);
        // No record on grant: the editor requires a new, visible Record tap.
    }
    @Override public StudyVoiceEditor.Session open(Activity activity,BooleanSupplier focused,BooleanSupplier idleAudio,
                                                    StudyVoiceEditor.Callback callback){
        StudyDictationLab lab=new StudyDictationLab(activity,focused,idleAudio,new StudyDictationLab.Ui(){
            @Override public void stateChanged(StudyDictationSession.Status state){
                callback.state(StudyVoiceEditor.State.valueOf(state.name()));
            }
            @Override public void offerUnsavedDraft(String text){callback.offer(text);}
        });
        return new StudyVoiceEditor.Session(){
            @Override public void start(Locale language){lab.start(language);}
            @Override public void stop(){lab.stop();}
            @Override public void cancel(){lab.cancel();}
            @Override public void close(){lab.close();}
        };
    }
}
