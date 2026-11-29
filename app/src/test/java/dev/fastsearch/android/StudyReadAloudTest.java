package dev.fastsearch.android;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Host test: generation ownership, cancellation, focus gate, and offline locale policy. */
public final class StudyReadAloudTest {
    private static int count;
    private static final Locale EN=Locale.forLanguageTag("en-US"), BN=Locale.forLanguageTag("bn-BD");

    public static void main(String[] args){
        Fake f=new Fake();StudySpeechSession session=new StudySpeechSession(f);
        check(f.opens()==0&&!session.active(),"construct never opens an engine");
        session.play("",EN);check(f.last()==StudySpeechSession.State.EMPTY&&f.opens()==0,"empty input rejected");
        session.play(new String(new char[601]).replace('\u0000','x'),EN);
        check(f.last()==StudySpeechSession.State.TOO_LONG&&f.opens()==0,"long input rejected without truncating");
        session.play("text",null);check(f.last()==StudySpeechSession.State.NO_VOICE&&f.opens()==0,"missing locale gives no default");
        f.visible=false;session.play("hidden",EN);
        check(f.last()==StudySpeechSession.State.AUDIO_BUSY&&f.opens()==0,"hidden or competing playback denies engine");
        f.visible=true;
        session.play("Front",EN);
        Fake.Handle front=f.handle();Fake.Timer frontTimeout=f.timer();
        check(f.last()==StudySpeechSession.State.STARTING&&session.active()&&front.speaks==0,"await Android readiness");
        session.stop();front.listener.ready(true);
        check(front.disposed==1&&front.speaks==0&&frontTimeout.canceled&&f.last()==StudySpeechSession.State.IDLE,
                "stop during startup releases and cannot speak");
        front.listener.started();front.listener.finished(StudySpeechSession.State.NO_VOICE);frontTimeout.action.run();
        check(f.last()==StudySpeechSession.State.IDLE,"stop makes old engine callbacks and timer inert");
        session.play("Face A",EN);Fake.Handle old=f.handle();
        session.play("Face B",BN);Fake.Handle replacement=f.handle();
        old.listener.ready(true);old.listener.finished(StudySpeechSession.State.NO_VOICE);
        check(old.speaks==0&&old.disposed==1&&replacement.speaks==0&&session.active(),"new tap replaces pending generation");
        replacement.listener.ready(true);
        check(replacement.speaks==1&&"Face B".equals(replacement.text)&&BN.equals(replacement.locale),
                "only selected face and language passed to engine");
        check(f.last()==StudySpeechSession.State.STARTING,"queueing alone does not claim audible playback");
        replacement.listener.ready(true);
        check(replacement.speaks==1,"duplicate ready cannot repeat speech");
        replacement.listener.started();check(f.last()==StudySpeechSession.State.SPEAKING,"actual utterance start updates UI");
        replacement.listener.finished(StudySpeechSession.State.IDLE);
        check(replacement.disposed==1&&!session.active()&&f.last()==StudySpeechSession.State.IDLE,
                "completion closes controller session and abandons focus");
        session.play("Hidden while loading",BN);Fake.Handle hidden=f.handle();f.visible=false;hidden.listener.ready(true);
        check(hidden.speaks==0&&hidden.disposed==1&&f.last()==StudySpeechSession.State.AUDIO_BUSY,
                "window/focus rechecked after init before handing off text");
        f.visible=true;
        for(StudySpeechSession.Start outcome:new StudySpeechSession.Start[]{StudySpeechSession.Start.NO_VOICE,
                StudySpeechSession.Start.AUDIO_BUSY,StudySpeechSession.Start.ERROR}){
            session.play("No output",BN);Fake.Handle h=f.handle();h.result=outcome;h.listener.ready(true);
            StudySpeechSession.State expected=outcome==StudySpeechSession.Start.ERROR?StudySpeechSession.State.NOT_AVAILABLE
                    :StudySpeechSession.State.valueOf(outcome.name());
            check(h.disposed==1&&f.last()==expected&&!session.active(),"failed launch stops; no fallback: "+outcome);
        }
        session.play("Initialization times out",EN);Fake.Handle timed=f.handle();
        check(f.timer().millis==StudySpeechSession.INIT_TIMEOUT_MS,"bounded initialization");
        f.timer().fire();timed.listener.ready(true);
        check(f.last()==StudySpeechSession.State.NOT_AVAILABLE&&timed.disposed==1&&timed.speaks==0,
                "startup deadline cancels before late engine ready");
        session.play("Stalled audio",EN);Fake.Handle stalled=f.handle();stalled.listener.ready(true);stalled.listener.started();
        check(f.timer().millis==StudySpeechSession.SPEECH_TIMEOUT_MS,"bounded utterance");
        f.timer().fire();check(stalled.disposed==1&&!session.active(),"stalled utterance releases resources");
        session.play("Headphones",EN);Fake.Handle noisy=f.handle();noisy.listener.ready(true);noisy.listener.started();
        noisy.listener.finished(StudySpeechSession.State.IDLE);
        check(!session.active()&&noisy.disposed==1,"routing or focus loss releases active session");
        int before=f.opens();noisy.listener.started();check(f.opens()==before,"audio returning never resumes");
        session.play("Last",EN);Fake.Handle closing=f.handle();
        session.close();closing.listener.ready(true);session.play("Never read",EN);
        check(closing.disposed==1&&closing.speaks==0&&!session.active()&&f.handle()==closing,"close permanently releases; no latent speech");

        check(StudyOfflineVoicePolicy.match(EN,EN,false,true)==16,"rank exact voice");
        check(StudyOfflineVoicePolicy.match(BN,Locale.forLanguageTag("bn-IN"),false,true)>0,"allow another installed dialect in the same language");
        check(StudyOfflineVoicePolicy.match(BN,EN,false,true)==0,"never read Bengali with English default");
        check(StudyOfflineVoicePolicy.match(BN,BN,true,true)==0,"network voices always refused");
        check(StudyOfflineVoicePolicy.match(BN,BN,false,false)==0,"unverified or missing resources refused");
        check(StudyOfflineVoicePolicy.match(Locale.ROOT,EN,false,true)==0,"undefined language denied");
        check(StudyOfflineVoicePolicy.match(Locale.forLanguageTag("sr-Cyrl"),Locale.forLanguageTag("sr-Latn"),false,true)==0,
                "incompatible explicit scripts refused");
        check(StudyOfflineVoicePolicy.match(Locale.forLanguageTag("sr-Cyrl"),Locale.forLanguageTag("sr"),false,true)==0,
                "unverified script denied when the user explicitly requests one");
        check(StudyOfflineVoicePolicy.match(EN,null,false,true)==0,"undefined offered locale denied");
        System.out.println("PASS "+count+" offline flashcard speech assertions");
    }

    private static void check(boolean value,String message){if(!value)throw new AssertionError(message);count++;}
    private static final class Fake implements StudySpeechSession.Driver {
        private final List<Handle> handles=new ArrayList<>();
        private final List<Timer> timers=new ArrayList<>();
        private final List<StudySpeechSession.State> seen=new ArrayList<>();
        boolean visible=true;
        int opens(){return handles.size();}
        Handle handle(){return handles.get(handles.size()-1);}
        Timer timer(){return timers.get(timers.size()-1);}
        StudySpeechSession.State last(){return seen.get(seen.size()-1);}
        @Override public boolean canSpeak(){return visible;}
        @Override public Handle open(StudySpeechSession.Listener listener){
            Handle handle=new Handle(listener);handles.add(handle);return handle;
        }
        @Override public Timer later(long millis,Runnable action){
            Timer timer=new Timer(millis,action);timers.add(timer);return timer;
        }
        @Override public void changed(StudySpeechSession.State state){seen.add(state);}
        static final class Handle implements StudySpeechSession.Handle {
            final StudySpeechSession.Listener listener;
            int speaks,disposed;
            String text;
            Locale locale;
            StudySpeechSession.Start result=StudySpeechSession.Start.QUEUED;
            Handle(StudySpeechSession.Listener listener){this.listener=listener;}
            @Override public StudySpeechSession.Start speak(String text,Locale locale){
                this.text=text;this.locale=locale;speaks++;return result;
            }
            @Override public void dispose(){disposed++;}
        }
        static final class Timer implements StudySpeechSession.Timer {
            final long millis;final Runnable action;boolean canceled;
            Timer(long millis,Runnable action){this.millis=millis;this.action=action;}
            void fire(){if(!canceled)action.run();}
            @Override public void cancel(){canceled=true;}
        }
    }
}
