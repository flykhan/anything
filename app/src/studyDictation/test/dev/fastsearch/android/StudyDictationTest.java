package dev.fastsearch.android;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

public final class StudyDictationTest {
    private static int count;
    private static final Locale EN=Locale.forLanguageTag("en-US"),BN=Locale.forLanguageTag("bn-BD");
    private static final List<String> NO_ONLINE=Collections.emptyList();
    private static final StudyDictationSession.Status IDLE=StudyDictationSession.Status.IDLE;
    private static final StudyDictationSession.Status REVIEW=StudyDictationSession.Status.READY_TO_REVIEW;
    private static final StudyDictationSession.Status UNSUPPORTED=StudyDictationSession.Status.NO_INSTALLED_MODEL;

    public static void main(String[] ignored){
        check(StudyOfflineRecognitionPolicy.installed("bn-BD", Arrays.asList("bn-bd"), NO_ONLINE),"BCP-47 exact normalized locale");
        check(!StudyOfflineRecognitionPolicy.installed("bn-BD",Arrays.asList("bn","bn-IN","en-US"),NO_ONLINE),"no locale/region fallback");
        check(!StudyOfflineRecognitionPolicy.installed("bn-BD",Arrays.asList("bn-BD"),Arrays.asList("en-US")),"online metadata fails closed");
        check(!StudyOfflineRecognitionPolicy.installed("bn-BD",Arrays.asList("bn-BD-not valid","bn_BD"),NO_ONLINE),"malformed tags refused");
        check(!StudyOfflineRecognitionPolicy.installed("bn-BD",null,NO_ONLINE),"missing model metadata denied");
        check(!StudyOfflineRecognitionPolicy.installed("bn-BD",Arrays.asList("bn-BD"),null),"missing online metadata denied");
        check(!StudyOfflineRecognitionPolicy.installed("bn-BD",Collections.nCopies(257,"bn-BD"),NO_ONLINE),"bounded model metadata");
        check(StudyOfflineRecognitionPolicy.tag(Locale.ROOT)==null,"not an implicit engine default");
        check(StudyOfflineRecognitionPolicy.tag(Locale.forLanguageTag("en-US-x-user"))==null,"no locale extensions");
        check("বাংলা".equals(StudyOfflineRecognitionPolicy.reviewText(" বাংলা ")),"Unicode remains editable text");
        check(StudyOfflineRecognitionPolicy.reviewText("hello\u0001world")==null,"invalid control character rejected");
        check(StudyOfflineRecognitionPolicy.reviewText("bad\ud800")==null,"invalid UTF-16 rejected");
        check(StudyOfflineRecognitionPolicy.reviewText(" ")==null,"empty draft refused");
        check(StudyOfflineRecognitionPolicy.reviewText(new String(new char[601]).replace('\u0000','x'))==null,"oversize is not truncated");
        Fake f=new Fake();StudyDictationSession parent=new StudyDictationSession(f);
        check(f.handles.isEmpty()&&!parent.active(),"construct never binds recognition service");
        f.available=false;parent.start(EN);
        check(f.handles.isEmpty()&&f.status==StudyDictationSession.Status.UNAVAILABLE,"unsupported Android never opens mic");
        f.available=true;f.audio=false;parent.start(EN);
        check(f.handles.isEmpty()&&f.status==StudyDictationSession.Status.AUDIO_BUSY,"another player wins");
        f.audio=true;f.visible=false;parent.start(EN);
        check(f.handles.isEmpty()&&f.status==StudyDictationSession.Status.UNAVAILABLE,"hidden view never binds");
        f.visible=true;parent.start(null);
        check(f.handles.isEmpty()&&f.status==UNSUPPORTED,"require selected language");
        parent.start(BN);Fake.Handle absent=f.handle();
        check(absent.tag.equals("bn-BD")&&f.status==StudyDictationSession.Status.CHECKING&&absent.begins==0,"capability query never starts mic");
        absent.callback.result("unsolicited");
        check(f.terms.isEmpty(),"unchecked model cannot emit a draft");
        absent.callback.checked(false);
        check(absent.disposals==1&&absent.begins==0&&f.status==UNSUPPORTED,"unsupported model does not prompt or record");
        f.permission=false;parent.start(BN);Fake.Handle gated=f.handle();gated.callback.checked(true);
        check(gated.disposals==1&&gated.begins==0&&f.status==StudyDictationSession.Status.NEEDS_PERMISSION,"must grant in a separate step");
        f.permission=true;gated.callback.checked(true);
        check(gated.begins==0,"permission granted does not arm an old request");
        parent.start(BN);Fake.Handle stale=f.handle();parent.cancel();stale.callback.checked(true);
        check(f.status==IDLE&&stale.begins==0&&stale.disposals==1,"leaving before ready cannot activate mic");
        parent.start(BN);Fake.Handle noLongerVisible=f.handle();f.visible=false;noLongerVisible.callback.checked(true);
        check(f.status==IDLE&&noLongerVisible.begins==0&&noLongerVisible.disposals==1,"needs window visibility on callback");
        f.visible=true;parent.start(BN);Fake.Handle active=f.handle();active.callback.checked(true);
        check(active.begins==1&&f.status==StudyDictationSession.Status.OPENING_MIC&&f.statusOnBegin==f.status,"visible mic status precedes listening request");
        parent.start(EN);check(f.handle()==active,"second tap cannot open a second microphone");
        active.callback.listening();check(f.status==StudyDictationSession.Status.LISTENING,"actual ready callback updates state");
        parent.stop();check(active.finishes==1&&f.status==StudyDictationSession.Status.FINISHING,"Stop asks for a bounded final result");
        active.callback.result(" editable ");
        check(active.disposals==1&&f.disposedBeforeDraft&&f.status==REVIEW&&f.terms.equals(Arrays.asList("editable")),"release microphone before sending a review-only draft");
        active.callback.result("second");check(f.terms.size()==1,"duplicate final result is ignored");

        parent.start(BN);Fake.Handle revoked=f.handle();revoked.callback.checked(true);f.permission=false;revoked.callback.result("discard");
        check(revoked.disposals==1&&f.status==IDLE&&f.terms.size()==1,"permission revocation discards response");
        f.permission=true;
        parent.start(EN);Fake.Handle timedCheck=f.handle();Fake.Timer timeout=f.timer();
        check(timeout.ms==StudyDictationSession.CHECK_MS,"bounded preflight");
        timeout.fire();timedCheck.callback.checked(true);
        check(f.status==StudyDictationSession.Status.UNAVAILABLE&&timedCheck.begins==0&&timedCheck.disposals==1,"ignore preflight after timeout");
        parent.start(EN);Fake.Handle timedRecord=f.handle();timedRecord.callback.checked(true);
        check(f.timer().ms==StudyDictationSession.SPEECH_MS,"bounded mic press");
        f.timer().fire();
        check(timedRecord.finishes==1&&f.timer().ms==StudyDictationSession.RESULT_MS,"bounded finalization after hard listening duration");
        f.timer().fire();timedRecord.callback.result("too late");
        check(timedRecord.disposals==1&&f.terms.size()==1,"result timeout destroys recognizer and rejects late result");
        parent.start(EN);Fake.Handle canceled=f.handle();canceled.callback.checked(true);parent.cancel();
        canceled.callback.result("old-face");check(canceled.disposals==1&&f.status==IDLE&&f.terms.size()==1,"face switch aborts audio and review");
        parent.start(EN);Fake.Handle reentrant=f.handle();reentrant.callback.checked(true);
        f.afterReview=parent::cancel;reentrant.callback.result("newly hidden");
        check(reentrant.disposals==1&&f.terms.size()==1,"UI leaving on review state suppresses the stale draft");
        parent.start(EN);Fake.Handle closing=f.handle();parent.close();closing.callback.checked(true);parent.start(BN);
        check(closing.begins==0&&closing.disposals==1&&!parent.active()&&f.handle()==closing,"close is permanent");
        System.out.println("PASS "+count+" offline Study dictation assertions");
    }

    private static void check(boolean value,String message){if(!value)throw new AssertionError(message);count++;}

    static final class Fake implements StudyDictationSession.Driver {
        boolean available=true,audio=true,visible=true,permission=true,disposedBeforeDraft;
        final List<Handle> handles=new ArrayList<>();
        final List<Timer> timers=new ArrayList<>();
        final List<String> terms=new ArrayList<>();
        StudyDictationSession.Status status,statusOnBegin;
        Runnable afterReview;
        @Override public boolean available(){return available;}
        @Override public boolean visible(){return visible;}
        @Override public boolean canUseAudio(){return audio;}
        @Override public boolean permission(){return permission;}
        @Override public Handle check(String tag,StudyDictationSession.Listener listener){
            Handle handle=new Handle(tag,listener);handles.add(handle);return handle;
        }
        Handle handle(){return handles.get(handles.size()-1);}
        @Override public Timer later(long ms,Runnable action){
            Timer timer=new Timer(ms,action);timers.add(timer);return timer;
        }
        Timer timer(){return timers.get(timers.size()-1);}
        @Override public void state(StudyDictationSession.Status state){
            status=state;
            if(state==REVIEW&&afterReview!=null)afterReview.run();
        }
        @Override public void draft(String text){
            disposedBeforeDraft=handle().disposals==1;terms.add(text);
        }
        final class Handle implements StudyDictationSession.Handle {
            final String tag;final StudyDictationSession.Listener callback;
            int begins,finishes,disposals;
            Handle(String tag,StudyDictationSession.Listener callback){this.tag=tag;this.callback=callback;}
            @Override public void begin(){statusOnBegin=status;begins++;}
            @Override public void finish(){finishes++;}
            @Override public void dispose(){disposals++;}
        }
        static final class Timer implements StudyDictationSession.Timer {
            final long ms;final Runnable action;boolean canceled;
            Timer(long ms,Runnable action){this.ms=ms;this.action=action;}
            void fire(){if(!canceled)action.run();}
            @Override public void cancel(){canceled=true;}
        }
    }
}
