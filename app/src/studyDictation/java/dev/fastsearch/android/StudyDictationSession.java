package dev.fastsearch.android;

import java.util.Locale;

/** Narrow hold of one review-only recognition generation. All state and callbacks use the main thread. */
final class StudyDictationSession implements AutoCloseable {
    static final long CHECK_MS=7_000, SPEECH_MS=22_000, RESULT_MS=4_000;
    enum Status {IDLE, CHECKING, NEEDS_PERMISSION, OPENING_MIC, LISTENING, FINISHING, READY_TO_REVIEW,
        NO_INSTALLED_MODEL, UNAVAILABLE, AUDIO_BUSY, NO_SPEECH, INVALID_RESULT}
    interface Listener {
        void checked(boolean supported);
        void listening();
        void finishedListening();
        void result(String candidate);
        void failed(Status reason);
    }
    interface Handle {void begin();void finish();void dispose();}
    interface Timer {void cancel();}
    interface Driver {
        boolean available();
        boolean visible();
        boolean canUseAudio();
        boolean permission();
        /** Must not access the mic. Callbacks must be posted and not called inline. */
        Handle check(String languageTag,Listener listener);
        Timer later(long ms,Runnable action);
        void state(Status status);
        /** One temporary user-review candidate; receiving it does not mean the card was modified. */
        void draft(String text);
    }
    private final Driver driver;
    private Handle handle;
    private Timer timer;
    private Status status=Status.IDLE;
    private boolean closed;
    private long turn;

    StudyDictationSession(Driver driver){this.driver=driver;}
    boolean active(){return status==Status.CHECKING||capturing()||status==Status.FINISHING;}
    private boolean capturing(){return status==Status.OPENING_MIC||status==Status.LISTENING;}

    /** Only call from a fresh user Record action, never a permission callback or on resume. */
    void start(Locale locale){
        if(closed||active())return;
        dispose();
        if(!driver.visible()||!driver.available()){state(Status.UNAVAILABLE);return;}
        if(!driver.canUseAudio()){state(Status.AUDIO_BUSY);return;}
        String tag=StudyOfflineRecognitionPolicy.tag(locale);
        if(tag==null){state(Status.NO_INSTALLED_MODEL);return;}
        long request=turn;
        state(Status.CHECKING);
        if(!current(request))return;
        try{
            handle=driver.check(tag,new Listener(){
                @Override public void checked(boolean yes){
                    if(!current(request)||status!=Status.CHECKING)return;
                    if(!yes){end(Status.NO_INSTALLED_MODEL);return;}
                    if(!driver.visible()){cancel();return;}
                    if(!driver.canUseAudio()){end(Status.AUDIO_BUSY);return;}
                    if(!driver.permission()){end(Status.NEEDS_PERMISSION);return;}
                    cancelTimer();
                    state(Status.OPENING_MIC);
                    if(!current(request))return;
                    // UI callback may open a window or navigation; re-read all gates immediately.
                    if(!driver.visible()){cancel();return;}
                    if(!driver.canUseAudio()){end(Status.AUDIO_BUSY);return;}
                    if(!driver.permission()){end(Status.NEEDS_PERMISSION);return;}
                    try {handle.begin();}
                    catch(RuntimeException denied){end(Status.UNAVAILABLE);return;}
                    timer=driver.later(SPEECH_MS,()->{if(current(request))stop();});
                }
                @Override public void listening(){
                    if(current(request)&&status==Status.OPENING_MIC){
                        if(driver.visible()&&driver.permission()&&driver.canUseAudio())state(Status.LISTENING);
                        else cancel();
                    }
                }
                @Override public void finishedListening(){
                    if(current(request)&&capturing())beginFinishing(request);
                }
                @Override public void result(String candidate){
                    if(!current(request)||!capturing()&&status!=Status.FINISHING)return;
                    if(!driver.visible()||!driver.permission()||!driver.canUseAudio()){cancel();return;}
                    String draft=StudyOfflineRecognitionPolicy.reviewText(candidate);
                    if(draft==null){end(candidate==null?Status.NO_SPEECH:Status.INVALID_RESULT);return;}
                    // Dispose service and timers before exposing any transcription to the user.
                    long readyTurn=turn+1;end(Status.READY_TO_REVIEW);
                    if(current(readyTurn)&&status==Status.READY_TO_REVIEW&&driver.visible())driver.draft(draft);
                }
                @Override public void failed(Status reason){if(current(request))end(reason);}
            });
            if(handle==null){end(Status.UNAVAILABLE);return;}
            timer=driver.later(CHECK_MS,()->{if(current(request))end(Status.UNAVAILABLE);});
        }catch(RuntimeException unavailable){if(current(request))end(Status.UNAVAILABLE);}
    }

    /** Explicit Done/Stop: ask for a final result while visible; Cancel is separate and discards. */
    void stop(){
        if(closed)return;
        if(status==Status.CHECKING){cancel();return;}
        if(!capturing())return;
        if(!driver.visible()||!driver.permission()){cancel();return;}
        long request=turn;
        beginFinishing(request);
        if(!current(request))return;
        try {handle.finish();}
        catch(RuntimeException unavailable){end(Status.UNAVAILABLE);}
    }
    /** Face switch, Back, focus loss, Activity pause or user Cancel never emits a draft. */
    void cancel(){if(!closed)end(Status.IDLE);}
    @Override public void close(){if(!closed){closed=true;dispose();status=Status.IDLE;}}

    private void beginFinishing(long request){
        cancelTimer();
        state(Status.FINISHING);
        if(current(request))timer=driver.later(RESULT_MS,()->{if(current(request))end(Status.UNAVAILABLE);});
    }
    private boolean current(long request){return !closed&&request==turn;}
    private void end(Status next){dispose();state(next);}
    private void dispose(){
        turn++;
        cancelTimer();
        Handle old=handle;handle=null;
        if(old!=null)old.dispose();
    }
    private void cancelTimer(){if(timer!=null){timer.cancel();timer=null;}}
    private void state(Status next){if(status!=next){status=next;driver.state(next);}}
}
