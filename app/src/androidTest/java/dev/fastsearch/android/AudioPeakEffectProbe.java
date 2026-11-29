package dev.fastsearch.android;

import android.app.Activity;
import android.app.Instrumentation;
import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioTrack;
import android.os.Bundle;

import java.util.ArrayDeque;
import java.util.concurrent.Executor;

import dev.fastsearch.core.AudioPeakSession;

/** Optional device config/control probe. Creates a dedicated silent slot, never plays samples. */
public final class AudioPeakEffectProbe extends Instrumentation {
    @Override public void onCreate(Bundle arguments){super.onCreate(arguments);start();}
    @Override public void onStart(){
        Bundle out=new Bundle();boolean pass=false;
        AudioTrack track=null;
        SilentExecutor queue=new SilentExecutor();
        AndroidAudioPeakEffect factory=new AndroidAudioPeakEffect();
        try(AudioPeakSession mode=new AudioPeakSession(factory,queue)){
            mode.player(0,2,true);mode.select(AudioPeakSession.Choice.TAME_PEAKS);
            require(mode.status()==AudioPeakSession.Status.WAITING_FOR_PLAYER,"zero session must not attach");
            if(!factory.supported()){
                out.putString("stream","SKIP engine read-back: this device has no supported insert effect. Zero session guard passed.\n");
                pass=true;
            }else{
                int rate=48000;
                int min=AudioTrack.getMinBufferSize(rate,AudioFormat.CHANNEL_OUT_STEREO,AudioFormat.ENCODING_PCM_16BIT);
                if(min<=0)throw new AssertionError("no test PCM buffer");
                track=new AudioTrack.Builder().setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).build())
                        .setAudioFormat(new AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                                .setSampleRate(rate).setChannelMask(AudioFormat.CHANNEL_OUT_STEREO).build())
                        .setBufferSizeInBytes(Math.max(min,16384)).setTransferMode(AudioTrack.MODE_STREAM)
                        .setSessionId(AudioManager.AUDIO_SESSION_ID_GENERATE).build();
                require(track.getState()==AudioTrack.STATE_INITIALIZED&&track.getAudioSessionId()>0,"owned PCM test session");
                mode.player(track.getAudioSessionId(),2,true);queue.drain();mode.health();
                AudioPeakSession.Status result=mode.status();
                require(result==AudioPeakSession.Status.ACTIVE||result==AudioPeakSession.Status.UNAVAILABLE
                        ||result==AudioPeakSession.Status.CONTROL_LOST,"device returns effect or safe fallback");
                mode.select(AudioPeakSession.Choice.ORIGINAL);queue.drain();
                require(mode.status()==AudioPeakSession.Status.ORIGINAL,"Original releases native handle");
                out.putString("stream",(result==AudioPeakSession.Status.ACTIVE?"PASS device config read-back":
                        "SKIP device config read-back; safe Original fallback")+" ("+result+"). No samples played or captured.\n");
                pass=true;
            }
        }catch(Throwable failure){
            java.io.StringWriter trace=new java.io.StringWriter();failure.printStackTrace(new java.io.PrintWriter(trace));
            out.putString("stream","FAIL audio effect probe.\n"+trace);
        }finally{if(track!=null)track.release();}
        finish(pass?Activity.RESULT_OK:Activity.RESULT_CANCELED,out);
    }
    private static void require(boolean good,String what){if(!good)throw new AssertionError(what);}
    private static final class SilentExecutor implements Executor {
        final ArrayDeque<Runnable> tasks=new ArrayDeque<>();
        @Override public synchronized void execute(Runnable action){tasks.add(action);}
        synchronized void drain(){while(!tasks.isEmpty())tasks.remove().run();}
    }
}
