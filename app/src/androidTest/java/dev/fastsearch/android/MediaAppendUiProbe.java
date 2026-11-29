package dev.fastsearch.android;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.media.MediaMetadataRetriever;
import android.os.Build;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.Button;
import android.widget.TextView;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.lang.reflect.Field;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

import dev.fastsearch.core.FileEntry;

/** Real user append flow and independent native timeline/decoder checks, on tiny synthetic videos only. */
public final class MediaAppendUiProbe extends Instrumentation {
    private static final String PACKAGE="com.callcraftstudio.anything.mediaappend.fresh";
    private static final String IMAGE="Android/sdk_phone64_x86_64/emu64x:15/AE3A.240806.019/12368160:userdebug/test-keys";
    private static final long STEP=40_000L,SEAM=480_000L,END=960_000L;
    private boolean optedIn,approved,audioCopy,soundtrack,mix,audioJoin;
    private int checks;
    private String phase="guard";
    private File area;
    private FileViewerActivity viewer;
    @Override public void onCreate(Bundle args){
        super.onCreate(args); optedIn=args!=null&&"true".equals(args.getString("emulatorShared"));
        audioCopy=args!=null&&"true".equals(args.getString("audioCopy"));
        soundtrack=args!=null&&"true".equals(args.getString("soundtrack"));
        mix=args!=null&&"true".equals(args.getString("mix"));
        audioJoin=args!=null&&"true".equals(args.getString("audioJoin"));start();
    }
    @Override public void onStart(){
        Bundle out=new Bundle();int code=Activity.RESULT_CANCELED;
        try{
            Context target=getTargetContext();
            check(optedIn&&BuildConfig.DEBUG&&Build.VERSION.SDK_INT==35&&"ranchu".equals(Build.HARDWARE)
                    &&IMAGE.equals(Build.FINGERPRINT)&&PACKAGE.equals(target.getPackageName())
                    &&(PACKAGE+".test").equals(getContext().getPackageName())
                    &&android.os.Process.myUid()==target.getApplicationInfo().uid,"exact opted-in isolated Android acceptance environment");
            approved=true;
            phase="local fixture";
            File dir=new File(target.getCacheDir().getCanonicalFile(),"AppendUiProbe-"+UUID.randomUUID());
            check(dir.mkdir(),"unique private run directory");area=dir;
            if(audioJoin){
                verifyAudioJoin(target);
                out.putString("stream","PASS "+checks+" audio join UI, native packets, playback and publication checks.\n");
                code=Activity.RESULT_OK;
            }else if(mix){
                verifyVideoMix(target);
                out.putString("stream","PASS "+checks+" bounded video mix, original packets and decoded tone assertions.\n");
                code=Activity.RESULT_OK;
            }else if(soundtrack){
                verifySoundtrack(target);
                out.putString("stream","PASS "+checks+" soundtrack UI, encoded sample and playback assertions.\n");
                code=Activity.RESULT_OK;
            }else if(audioCopy){
                verifyAudioCopy(target);
                out.putString("stream","PASS "+checks+" audio extraction UI, encoded sample and playback assertions.\n");
                code=Activity.RESULT_OK;
            }else{
            File first=fixture("ink-a.mp4"),second=fixture("ink-b.mp4"),bad=fixture("incompatible.mp4");
            byte[] a=sha(first),b=sha(second),w=sha(bad);
            File destination=new File(area,"ink-a - joined.mp4");
            check(!destination.exists(),"new output path starts empty");
            List<Packet> left=readPackets(first),right=readPackets(second);
            check(left.size()==12&&right.size()==12&&left.get(0).sync&&right.get(0).sync
                    &&!Arrays.equals(left.get(0).bytes,right.get(0).bytes),"two distinct independently decodable encoded sources");
            check(readFrame(first,0,true)&&readFrame(second,0,false),"native decoder recognizes source red and blue markers");
            FileEntry entry=new FileEntry(first.getCanonicalPath(),false,first.length(),first.lastModified());
            PreviewSession preview=PreviewSession.create(Collections.singletonList(entry),entry.path(),false);
            viewer=(FileViewerActivity)startActivitySync(FileViewerActivity.intent(target,null,entry.name,entry.path(),entry.size)
                    .putExtra(PreviewSession.EXTRA,preview.id).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            await(()->ui(()->get(viewer,"shown")!=null),"native video viewer opened");
            phase="real review and incompatible source";
            openSheet();
            check(!enabled("Review join"),"review disabled until an explicit second selection");
            check(ui(()->named(sheet().content,first.getName())==null),"first file is not offered as the second clip");
            press(bad.getName());press("Review join");
            await(()->ui(this::visibleMismatch),"incompatible width produces a refusal with no save");
            check(!destination.exists(),"incompatible review writes nothing");
            phase="cancel compatibility review";
            press(second.getName());press("Review join");reviewed(first,second);
            press("Change clip");
            await(()->ui(()->enabledInMain("Review join")&&named(sheet().content,second.getName())!=null),"change returns to explicit sibling chooser");
            press(second.getName());press("Review join");reviewed(first,second);
            press("Cancel");
            await(()->ui(()->sheet()==null||!sheet().isShowing()),"review canceled through real sheet");
            check(!destination.exists(),"cancel writes no destination");
            phase="explicit real save";
            openSheet();press(second.getName());press("Review join");reviewed(first,second);
            press("Save copy");
            await(()->ui(()->enabledInMain("Done")&&contains(sheet().content,"Saved without re-encoding.")
                    &&contains(sheet().content,destination.getName())),"actual sheet reports successful new sibling");
            check(destination.isFile()&&destination.getCanonicalFile().getParentFile().equals(area),"saved exact private sibling");
            byte[] saved=sha(destination);
            phase="independent Android native verification";
            List<Packet> output=readPackets(destination);
            check(output.size()==24,"exact 24 encoded output packets");
            for(int i=0;i<output.size();i++){
                Packet expected=i<12?left.get(i):right.get(i-12),actual=output.get(i);
                long shifted=(i<12?left.get(i).pts-left.get(0).pts:right.get(i-12).pts-right.get(0).pts+SEAM);
                if(actual.pts!=i*STEP||actual.pts!=shifted||actual.sync!=expected.sync||!Arrays.equals(actual.bytes,expected.bytes))
                    throw new AssertionError("Raw packet sequence, bytes, keyframe flag or exact time step changed at index "+i);
            }
            check(true,"all packet bytes, order and flags, including first right keyframe, match exactly");
            check(duration(destination)==END,"native MP4 metadata reports exact 960 ms duration");
            check(readFrame(destination,0,true)&&readFrame(destination,SEAM,false)
                    &&readFrame(destination,SEAM+160_000L,false),"independent Android decoder transitions from red to blue at join");
            phase="collision and cleanup";
            press("Done");
            openSheet();press(second.getName());press("Review join");reviewed(first,second);press("Save copy");
            await(()->ui(()->contains(sheet().content,"already exists")&&!enabledInMain("Done")),"same output name refused in user-facing sheet");
            check(Arrays.equals(saved,sha(destination)),"existing copy content never overwritten");
            check(Arrays.equals(a,sha(first))&&Arrays.equals(b,sha(second))&&Arrays.equals(w,sha(bad)),"all three original fixture files unchanged");
            try(java.util.stream.Stream<java.nio.file.Path> files=Files.list(area.toPath())){
                check(files.noneMatch(f->f.getFileName().toString().startsWith(".anything-media-")),"no partial temporary output left");
            }
            out.putString("stream","PASS "+checks+" native append UI, ordered packet and cross-seam decode assertions.\n");
            code=Activity.RESULT_OK;
            }
        }catch(Throwable failure){
            StringWriter trace=new StringWriter();failure.printStackTrace(new PrintWriter(trace));
            out.putString("stream","FAIL after "+checks+" media assertions; phase="+phase+".\n"+trace);
        }finally{
            if(approved&&viewer!=null)try{runOnMainSync(viewer::finish);}catch(RuntimeException ignored){}
            if(approved&&area!=null){File[] entries=area.listFiles();if(entries!=null)for(File e:entries)e.delete();area.delete();}
        }
        finish(code,out);
    }
    private void verifyAudioJoin(Context target)throws Exception{
        phase="audio join fixtures";
        File first=joinFixture("a48.m4a"),second=joinFixture("b48.m4a"),wrong=joinFixture("a44.m4a"),
                right44=joinFixture("b44.m4a"),partial=joinFixture("partial.m4a"),edit=joinFixture("edited.m4a");
        byte[] a=sha(first),b=sha(second);
        File destination=new File(area,"a48 - joined.m4a");
        FileEntry entry=new FileEntry(first.getCanonicalPath(),false,first.length(),first.lastModified());
        PreviewSession preview=PreviewSession.create(Collections.singletonList(entry),entry.path(),false);
        viewer=(FileViewerActivity)startActivitySync(FileViewerActivity.intent(target,null,entry.name,entry.path(),entry.size)
                .putExtra(PreviewSession.EXTRA,preview.id).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        await(()->ui(()->get(viewer,"shown")!=null),"native audio viewer opened");
        phase="audio join compatibility through real menu";
        openJoin();
        check(!enabled("Review join"),"review disabled before choosing the second clip");
        check(ui(()->named(sheet().content,"a48.m4a")==null),"current clip is not a separate choice");
        press(wrong.getName());press("Review join");
        await(()->ui(()->contains(sheet().content,"matching single-track")),"different clocks are refused");
        press(partial.getName());press("Review join");
        await(()->ui(()->contains(sheet().content,"partial final")),"a partial final packet is refused");
        press(edit.getName());press("Review join");
        await(()->ui(()->contains(sheet().content,"timing edit list")),"a timing edit list is refused");
        check(!destination.exists(),"failed reviews don't create an output");
        phase="audio join cancellation and playback";
        press(second.getName());press("Review join");
        await(()->ui(()->enabledInMain("Save copy")&&contains(sheet().content,"1. a48.m4a\n2. b48.m4a")
                &&contains(sheet().content,"without re-encoding")),"review explicitly shows order and encoded copy");
        press("Change clip");
        await(()->ui(()->enabledInMain("Review join")),"can return from review to change selection");
        press("Cancel");
        await(()->ui(()->!sheet().isShowing()),"cancel closed the chooser");check(!destination.exists(),"cancel left no output");
        AudioClipJoin.Plan plan=AudioClipJoin.prepare(first.getPath(),null,second.getPath());
        AudioJoinControl stop=new AudioJoinControl();check(stop.cancel(),"cancel won before the worker starts");
        expectJoinRefusal(()->MediaLosslessTrim.exportAudioJoin(target,plan,stop),"pre-canceled export refused");
        check(!destination.exists(),"pre-canceled worker left no output");
        openJoin();press(second.getName());press("Review join");
        await(()->ui(()->enabledInMain("Save copy")),"vetted pair ready");press("Save copy");
        await(()->ui(()->enabledInMain("Done")&&contains(sheet().content,"Saved without re-encoding.")),"real UI saved the verified copy");
        assertJoin(first,second,destination,48_000);
        check(Math.abs(duration(destination)-661_333)<2_000,"duration visible to Android");
        android.media.MediaPlayer player=new android.media.MediaPlayer();
        try{player.setDataSource(destination.getPath());player.prepare();check(player.getDuration()>=660,"Android MediaPlayer prepared the saved AAC");}
        finally{player.release();}
        phase="44.1 kHz clock and collisions";
        File output44=new File(MediaLosslessTrim.exportAudioJoin(target,
                AudioClipJoin.prepare(wrong.getPath(),null,right44.getPath()),new AudioJoinControl()));
        assertJoin(wrong,right44,output44,44_100);
        byte[] joined=sha(destination);
        expectJoinRefusal(()->MediaLosslessTrim.exportAudioJoin(target,plan,new AudioJoinControl()),"same output name refused");
        check(Arrays.equals(joined,sha(destination)),"existing output retained byte for byte");
        check(Arrays.equals(a,sha(first))&&Arrays.equals(b,sha(second)),"both originals retained byte for byte");
        Files.delete(destination.toPath()); // Only the synthetic copy in this invocation's private cache.
        try(java.io.OutputStream changed=new java.io.FileOutputStream(second,true)){changed.write(1);}
        expectJoinRefusal(()->MediaLosslessTrim.exportAudioJoin(target,plan,new AudioJoinControl()),"a changed source invalidates the saved plan");
        check(!destination.exists(),"stale plan did not publish");
        try(java.util.stream.Stream<java.nio.file.Path> files=Files.list(area.toPath())){
            check(files.noneMatch(p->p.getFileName().toString().startsWith(".anything-media-")),"no unfinished stage left");
        }
    }
    private void openJoin(){
        ui(()->{activate((View)get(viewer,"moreAction"),"More file actions");return null;});
        await(()->ui(()->named(menu(),getTargetContext().getString(AudioJoinSheet.LABEL))!=null),"Join audio clips in the actual file menu");
        ui(()->{activate(named(menu(),getTargetContext().getString(AudioJoinSheet.LABEL)),getTargetContext().getString(AudioJoinSheet.LABEL));return null;});
        await(()->ui(()->sheet()!=null&&sheet().isShowing()&&named(sheet().content,"b48.m4a")!=null),"second clip is listed");
    }
    private void assertJoin(File a,File b,File output,int rate)throws Exception{
        List<Packet> left=readAudioPackets(a,true),right=readAudioPackets(b,true),result=readAudioPackets(output,true);
        check(left.size()==13&&right.size()==18&&result.size()==31,"all 31 encoded packets saved");
        for(int i=0;i<result.size();i++){
            Packet actual=result.get(i),expected=i<left.size()?left.get(i):right.get(i-left.size());
            check(Arrays.equals(actual.bytes,expected.bytes)&&Math.abs(actual.pts-i*1024*1_000_000L/rate)<=1,
                    "packet payload and exact sample-clock timestamp at "+i);
        }
    }
    private void expectJoinRefusal(JoinTask task,String note)throws Exception{
        try{task.run();throw new AssertionError(note);}catch(IOException expected){check(true,note);}
    }
    private interface JoinTask{void run()throws Exception;}
    private File joinFixture(String name)throws IOException{
        File output=new File(area,name);
        try(InputStream in=getContext().getAssets().open("audio-join/"+name)){Files.copy(in,output.toPath());}
        return output;
    }
    private void verifyVideoMix(Context target)throws Exception{
        phase="video mix fixture and guard";
        File spoken=fixture("plain-av.mp4"),audio=fixture("soundtrack-short.m4a"),silent=fixture("ink-a.mp4");
        byte[] spokenHash=sha(spoken),audioHash=sha(audio);
        VideoSoundtrack.Plan eligible=VideoSoundtrack.prepare(spoken.getCanonicalPath(),null,audio.getCanonicalPath());
        check(VideoSoundtrack.canMix(eligible),"compatible AAC-LC tracks approved");
        check(!VideoSoundtrack.canMix(VideoSoundtrack.prepare(silent.getCanonicalPath(),null,audio.getCanonicalPath())),
                "a silent clip is attachment-only");
        File earlyOutput=new File(area,"plain-av - mixed audio.mp4");
        try{
            MediaLosslessTrim.exportSoundtrackMix(target,eligible,50,status->{
                if(status.startsWith("Mixing PCM"))Thread.currentThread().interrupt();
            });
            throw new AssertionError("Accepted cancellation during decode/encode workflow");
        }catch(java.io.InterruptedIOException expected){
            check(!earlyOutput.exists(),"canceled processing does not publish a partial output");
        }finally{Thread.interrupted();}
        FileEntry entry=new FileEntry(spoken.getCanonicalPath(),false,spoken.length(),spoken.lastModified());
        PreviewSession preview=PreviewSession.create(Collections.singletonList(entry),entry.path(),false);
        viewer=(FileViewerActivity)startActivitySync(FileViewerActivity.intent(target,null,entry.name,entry.path(),entry.size)
                .putExtra(PreviewSession.EXTRA,preview.id).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        await(()->ui(()->get(viewer,"shown")!=null),"video viewer started");
        phase="native mix cancellation";
        File mixed=new File(area,"plain-av - mixed audio.mp4");
        reviewSoundtrack(audio);press("Mix both audio tracks");
        check(ui(()->contains(sheet().content,"lossy AAC")&&contains(sheet().content,"Original 50% · Added 50%")),
                "mode explicitly discloses lossy mix and selected balance");
        press("Cancel");await(()->ui(()->!sheet().isShowing()),"mix review canceled");
        check(!mixed.exists(),"review cancel wrote nothing");
        phase="native mix export";
        reviewSoundtrack(audio);press("Mix both audio tracks");press("Save MP4 copy");
        await(()->ui(()->contains(sheet().content,"Saved a new MP4 with mixed AAC audio")&&enabledInMain("Done")),"actual mix saved");
        byte[] saved=sha(mixed);
        compareStream(readPackets(spoken,false),readPackets(mixed,false),"video track");
        inspectMixedAudio(mixed);
        android.media.MediaPlayer player=new android.media.MediaPlayer();
        try{player.setDataSource(mixed.getPath());player.prepare();
            check(player.getVideoWidth()>0&&Math.abs(player.getDuration()-duration(spoken)/1000)<=3,
                    "native playback opens mixed file at original duration");
        }finally{player.release();}
        phase="mix collision and sources";
        press("Done");reviewSoundtrack(audio);press("Mix both audio tracks");press("Save MP4 copy");
        await(()->ui(()->contains(sheet().content,"already exists")&&!enabledInMain("Done")),"mixed file cannot overwrite");
        check(Arrays.equals(spokenHash,sha(spoken))&&Arrays.equals(audioHash,sha(audio))&&Arrays.equals(saved,sha(mixed)),
                "both inputs and preexisting mix copy unchanged");
        String[] files=area.list();
        check(files!=null&&Arrays.stream(files).noneMatch(f->f.startsWith(".anything-media-")),"no pending stage remained");
    }
    private void inspectMixedAudio(File mixed)throws Exception{
        MediaExtractor reader=new MediaExtractor();
        MediaFormat audio=null;int audioIndex=-1;
        try{
            reader.setDataSource(mixed.getPath());
            check(reader.getTrackCount()==2,"two tracks in mixed MP4");
            for(int i=0;i<reader.getTrackCount();i++){
                MediaFormat candidate=reader.getTrackFormat(i);
                if(PcmAacEncoder.MIME.equals(candidate.getString(MediaFormat.KEY_MIME))){audio=candidate;audioIndex=i;}
            }
        }finally{reader.release();}
        check(audio!=null,"fresh encoded AAC track found");
        try(android.os.ParcelFileDescriptor fd=android.os.ParcelFileDescriptor.open(mixed,android.os.ParcelFileDescriptor.MODE_READ_ONLY)){
            File wav=VideoAacDecoder.decode(fd.getFileDescriptor(),audioIndex,audio,area);
            try{
                byte[] data=Files.readAllBytes(wav.toPath());
                ByteBuffer pcm=ByteBuffer.wrap(data).order(java.nio.ByteOrder.LITTLE_ENDIAN);
                double early440=tone(pcm,2400,8400,440),early1567=tone(pcm,2400,8400,1567);
                double tail440=tone(pcm,24000,30000,440),tail1567=tone(pcm,24000,30000,1567);
                check(early440>200&&early1567>200,"decoded overlap contains both separately identifiable source tones");
                check(tail440>200&&tail1567<tail440/8,"short input falls silent, original survives alone");
            }finally{wav.delete();}
        }
    }
    private static double tone(ByteBuffer pcm,int start,int end,int hz){
        double i=0,q=0;
        for(int frame=start;frame<end;frame++){
            double t=2*Math.PI*hz*frame/48000.0;
            double sample=pcm.getShort(44+frame*2);
            i+=sample*Math.cos(t);q+=sample*Math.sin(t);
        }
        return Math.hypot(i,q)/(end-start);
    }
    private void verifySoundtrack(Context target)throws Exception{
        phase="soundtrack fixtures";
        File silent=fixture("ink-a.mp4"),spoken=fixture("plain-av.mp4"),audio=fixture("soundtrack-short.m4a");
        byte[] silentHash=sha(silent),spokenHash=sha(spoken),audioHash=sha(audio);
        List<Packet> expectedAudio=readAudioPackets(audio,true);
        check(expectedAudio.size()>4,"replacement audio source has independently readable AAC samples");
        check(!Arrays.equals(readAudioPackets(spoken,false).get(0).bytes,expectedAudio.get(0).bytes),
                "old and replacement AAC are distinguishable");
        try{VideoSoundtrack.requireFit(1000,1001);throw new AssertionError("Too-long audio accepted");}
        catch(IOException expected){check(expected.getMessage().contains("longer"),"longer soundtrack gives a trim instruction");}
        check(VideoSoundtrack.siblings(spoken.getCanonicalPath()).equals(Collections.singletonList(audio.getCanonicalPath())),
                "only the requested audio type is listed");
        phase="replacement UI review";
        FileEntry entry=new FileEntry(spoken.getCanonicalPath(),false,spoken.length(),spoken.lastModified());
        PreviewSession preview=PreviewSession.create(Collections.singletonList(entry),entry.path(),false);
        viewer=(FileViewerActivity)startActivitySync(FileViewerActivity.intent(target,null,entry.name,entry.path(),entry.size)
                .putExtra(PreviewSession.EXTRA,preview.id).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        await(()->ui(()->get(viewer,"shown")!=null),"local video viewer opened");
        File replaced=new File(area,"plain-av - soundtrack.mp4");
        reviewSoundtrack(audio);
        check(ui(()->contains(sheet().content,"Replaces the original soundtrack.")
                &&contains(sheet().content,"shorter track leaves the rest silent")),"accurate replacement and short-track policy");
        press("Cancel");
        await(()->ui(()->!sheet().isShowing()),"cancel returned to viewer");
        check(!replaced.exists(),"review cancel publishes nothing");
        phase="replacement UI save and reopen";
        reviewSoundtrack(audio);press("Save MP4 copy");
        await(()->ui(()->enabledInMain("Done")&&contains(sheet().content,"Saved a new MP4 copy")),"native sheet confirms save");
        check(replaced.isFile(),"exact output in fixture directory");
        byte[] saved=sha(replaced);
        verifySoundtrackPackets(spoken,expectedAudio,replaced);
        press("Done");reviewSoundtrack(audio);press("Save MP4 copy");
        await(()->ui(()->contains(sheet().content,"already exists")&&!enabledInMain("Done")),"collision refuses overwrite");
        check(Arrays.equals(saved,sha(replaced)),"previous copy remained identical");
        phase="add a soundtrack to silent video";
        VideoSoundtrack.Plan attach=VideoSoundtrack.prepare(silent.getCanonicalPath(),null,audio.getCanonicalPath());
        File added=new File(MediaLosslessTrim.exportSoundtrack(target,attach));
        verifySoundtrackPackets(silent,expectedAudio,added);
        check(Arrays.equals(silentHash,sha(silent))&&Arrays.equals(spokenHash,sha(spoken))
                &&Arrays.equals(audioHash,sha(audio)),"all source files unchanged");
        String[] files=area.list();
        check(files!=null&&Arrays.stream(files).noneMatch(f->f.startsWith(".anything-media-")),"no partial output remained");
    }
    private void reviewSoundtrack(File audio){
        ui(()->{activate((View)get(viewer,"moreAction"),"More file actions");return null;});
        await(()->ui(()->named(menu(),VideoSoundtrackSheet.LABEL)!=null),"soundtrack action is available");
        ui(()->{activate(named(menu(),VideoSoundtrackSheet.LABEL),VideoSoundtrackSheet.LABEL);return null;});
        await(()->ui(()->sheet()!=null&&sheet().isShowing()&&named(sheet().content,audio.getName())!=null),"real soundtrack chooser opens");
        press(audio.getName());press("Review soundtrack");
        await(()->enabled("Save MP4 copy"),"track approved for explicit save");
    }
    private void verifySoundtrackPackets(File original,List<Packet> expectedAudio,File output)throws Exception{
        List<Packet> actualAudio=readAudioPackets(output,false);
        List<Packet> originalVideo=readPackets(original,false),actualVideo=readPackets(output,false);
        compareStream(expectedAudio,actualAudio,"replacement AAC");
        compareStream(originalVideo,actualVideo,"H.264");
        android.media.MediaPlayer player=new android.media.MediaPlayer();
        try{player.setDataSource(output.getPath());player.prepare();
            check(player.getVideoWidth()>0&&player.getDuration()>0&&Math.abs(player.getDuration()-duration(original)/1000)<=3,
                    "independent Android player opened the new MP4 at the original video duration");
        }finally{player.release();}
    }
    private void compareStream(List<Packet> expected,List<Packet> actual,String name){
        check(expected.size()==actual.size()&&!actual.isEmpty(),"exact "+name+" packet count");
        for(int i=0;i<expected.size();i++){
            Packet left=expected.get(i),right=actual.get(i);
            if(Math.abs(left.pts-right.pts)>2000||left.sync!=right.sync||!Arrays.equals(left.bytes,right.bytes))
                throw new AssertionError(name+" packet differs at "+i);
        }
        check(true,name+" payload, timestamp and sync flags independently read back");
    }
    private void verifyAudioCopy(Context target)throws Exception{
        phase="audio extraction fixtures";
        File video=fixture("plain-av.mp4"),silent=fixture("ink-a.mp4");
        File copy=new File(area,"plain-av - audio.m4a");
        byte[] before=sha(video),silentBefore=sha(silent);
        List<Packet> input=readAudioPackets(video,false);
        check(input.size()>100,"synthetic source has AAC samples");
        try{MediaLosslessTrim.audioCopy(silent.getCanonicalPath(),null);throw new AssertionError("Silent video accepted");}
        catch(IOException expected){check(expected.getMessage().contains("does not contain an AAC"),"silent video explained");}
        FileEntry entry=new FileEntry(video.getCanonicalPath(),false,video.length(),video.lastModified());
        PreviewSession preview=PreviewSession.create(Collections.singletonList(entry),entry.path(),false);
        viewer=(FileViewerActivity)startActivitySync(FileViewerActivity.intent(target,null,entry.name,entry.path(),entry.size)
                .putExtra(PreviewSession.EXTRA,preview.id).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        await(()->ui(()->get(viewer,"shown")!=null),"local video viewer opened");
        phase="audio review cancel";
        openAudioSheet();
        await(()->enabled("Save M4A copy"),"AAC ready for explicit save");
        check(ui(()->contains(sheet().content,"without re-encoding")),"copy-only scope disclosed");
        press("Cancel");
        await(()->ui(()->!sheet().isShowing()),"cancel returned to viewer");
        check(!copy.exists(),"review and cancel did not save");
        phase="audio production save";
        openAudioSheet();
        await(()->enabled("Save M4A copy"),"AAC ready after reopening");
        press("Save M4A copy");
        await(()->ui(()->enabledInMain("Done")&&contains(sheet().content,"Saved without re-encoding.")),"real UI confirmed the save");
        check(copy.isFile()&&copy.getCanonicalFile().getParentFile().equals(area),"exact sibling name");
        byte[] export=sha(copy);
        List<Packet> output=readAudioPackets(copy,true);
        check(input.size()==output.size(),"exact packet count and no video track");
        for(int i=0;i<input.size();i++){
            long beforeTime=input.get(i).pts-input.get(0).pts,afterTime=output.get(i).pts-output.get(0).pts;
            if(!Arrays.equals(input.get(i).bytes,output.get(i).bytes)||Math.abs(beforeTime-afterTime)>2_000)
                throw new AssertionError("AAC packet or relative timing changed at "+i);
        }
        check(true,"independent AAC bytes and relative timestamp readback");
        android.media.MediaPlayer player=new android.media.MediaPlayer();
        try{player.setDataSource(copy.getPath());player.prepare();
            check(player.getDuration()>=3_500&&player.getDuration()<=4_500,"independent Android player opens expected AAC duration");
        }finally{player.release();}
        press("Done");openAudioSheet();
        await(()->enabled("Save M4A copy"),"AAC collision retry ready");
        press("Save M4A copy");
        await(()->ui(()->enabledInMain("Done")&&contains(sheet().content,"already exists")),"existing copy refused");
        check(Arrays.equals(export,sha(copy))&&Arrays.equals(before,sha(video))&&Arrays.equals(silentBefore,sha(silent)),
                "originals and existing output unchanged");
        String[] files=area.list();
        check(files!=null&&Arrays.stream(files).noneMatch(f->f.startsWith(".anything-media-")),"no temporary output left");
    }
    private void openAudioSheet(){
        ui(()->{activate((View)get(viewer,"moreAction"),"More file actions");return null;});
        await(()->ui(()->named(menu(),MediaEditSheet.AUDIO_COPY_LABEL)!=null),"Extract audio in real file actions");
        ui(()->{activate(named(menu(),MediaEditSheet.AUDIO_COPY_LABEL),MediaEditSheet.AUDIO_COPY_LABEL);return null;});
        await(()->ui(()->sheet()!=null&&sheet().isShowing()),"native extraction dialog");
    }
    private static List<Packet> readAudioPackets(File file,boolean standalone)throws IOException{
        MediaExtractor reader=new MediaExtractor();
        try{
            reader.setDataSource(file.getPath());
            if(standalone&&reader.getTrackCount()!=1)throw new IOException("Expected a single track");
            int track=-1;
            for(int i=0;i<reader.getTrackCount();i++)
                if("audio/mp4a-latm".equals(reader.getTrackFormat(i).getString(MediaFormat.KEY_MIME))){
                    if(track>=0)throw new IOException("Multiple AAC tracks");track=i;
                }
            if(track<0)throw new IOException("AAC not found");
            reader.selectTrack(track);
            List<Packet> result=new ArrayList<>();ByteBuffer packet=ByteBuffer.allocateDirect(8192);
            while(reader.getSampleTrackIndex()>=0){
                if(result.size()>=512)throw new IOException("Synthetic AAC too long");
                packet.clear();int count=reader.readSampleData(packet,0);
                if(count<=0||count>=packet.capacity())throw new IOException("Unexpected synthetic AAC packet");
                byte[] bytes=new byte[count];packet.position(0);packet.get(bytes);
                result.add(new Packet(reader.getSampleTime(),false,bytes));
                if(!reader.advance())break;
            }
            return result;
        }finally{reader.release();}
    }
    private void openSheet(){
        ui(()->{View more=(View)get(viewer,"moreAction");check(more!=null&&more.isEnabled()&&more.performAccessibilityAction(AccessibilityNodeInfo.ACTION_CLICK,null),"actual More file actions");return null;});
        await(()->ui(()->named(menu(),MediaAppendSheet.LABEL)!=null),"user-facing Append video clip is available");
        ui(()->{activate(named(menu(),MediaAppendSheet.LABEL),MediaAppendSheet.LABEL);return null;});
        await(()->ui(()->sheet()!=null&&sheet().isShowing()&&named(sheet().content,"ink-b.mp4")!=null),"real sibling list populated");
    }
    private void reviewed(File first,File second){
        await(()->ui(()->enabledInMain("Save copy")&&contains(sheet().content,"1. "+first.getName()+"\n2. "+second.getName())
                &&contains(sheet().content,MediaEditSheet.time(END)+" total")),"review shows exact order/duration before save");
    }
    private boolean visibleMismatch(){
        if(sheet()==null||enabledInMain("Save copy")||!enabledInMain("Review join"))return false;
        return contains(sheet().content,"match")||contains(sheet().content,"dimensions")
                ||contains(sheet().content,"codec configuration")||contains(sheet().content,"verify this pair");
    }
    private void press(String caption){
        ui(()->{AppSheet d=sheet();check(d!=null&&d.isShowing(),"active append sheet");View v=named(d.actions,caption);
            if(v==null)v=named(d.content,caption);activate(v,caption);return null;});
    }
    private boolean enabled(String label){return ui(()->enabledInMain(label));}
    private boolean enabledInMain(String label){AppSheet d=sheet();View v=d==null?null:named(d.actions,label);return v instanceof Button&&v.isEnabled();}
    private void activate(View control,String label){
        check(control!=null&&control.isEnabled()&&control.performAccessibilityAction(AccessibilityNodeInfo.ACTION_CLICK,null),"accessible control: "+label);
    }
    private View menu(){Object controller=get(viewer,"previewActions");return controller==null?null:(View)get(controller,"card");}
    private AppSheet sheet(){return (AppSheet)get(viewer,"activeSheet");}
    private static Object get(Object owner,String name){
        try{Field f=owner.getClass().getDeclaredField(name);f.setAccessible(true);return f.get(owner);}
        catch(ReflectiveOperationException error){throw new AssertionError(name,error);}
    }
    private static View named(View root,String caption){
        if(root==null||root.getVisibility()!=View.VISIBLE)return null;
        if(caption.contentEquals(String.valueOf(root.getContentDescription()))
                ||root instanceof TextView&&caption.contentEquals(((TextView)root).getText()))return root;
        if(root instanceof ViewGroup){ViewGroup group=(ViewGroup)root;for(int i=0;i<group.getChildCount();i++){
            View v=named(group.getChildAt(i),caption);if(v!=null)return v;}}
        return null;
    }
    private static boolean contains(View root,String text){
        if(root==null||root.getVisibility()!=View.VISIBLE)return false;
        if(root instanceof TextView&&((TextView)root).getText().toString().contains(text))return true;
        if(root instanceof ViewGroup){ViewGroup group=(ViewGroup)root;for(int i=0;i<group.getChildCount();i++)if(contains(group.getChildAt(i),text))return true;}
        return false;
    }
    private File fixture(String name)throws IOException{
        File output=new File(area,name);
        try(InputStream source=getContext().getAssets().open("media-edit/"+name)){Files.copy(source,output.toPath());}
        return output;
    }
    private static byte[] sha(File input)throws Exception{return MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(input.toPath()));}
    private static final class Packet{
        final long pts;final boolean sync;final byte[] bytes;
        Packet(long pts,boolean sync,byte[] bytes){this.pts=pts;this.sync=sync;this.bytes=bytes;}
    }
    private static List<Packet> readPackets(File clip)throws Exception{return readPackets(clip,true);}
    private static List<Packet> readPackets(File clip,boolean standalone)throws Exception{
        MediaExtractor reader=new MediaExtractor();
        try{
            reader.setDataSource(clip.getPath());
            if(standalone&&reader.getTrackCount()!=1)throw new IOException("Expected a standalone track");
            int track=-1;
            for(int i=0;i<reader.getTrackCount();i++){
                if(!"video/avc".equals(reader.getTrackFormat(i).getString(MediaFormat.KEY_MIME)))continue;
                if(track>=0)throw new IOException("Unexpected additional video track");
                track=i;
            }
            if(track<0)throw new IOException("Expected one H.264 video track");
            reader.selectTrack(track);
            List<Packet> result=new ArrayList<>();ByteBuffer data=ByteBuffer.allocateDirect(64*1024);
            while(reader.getSampleTrackIndex()>=0){
                if(result.size()>=48)throw new IOException("Unexpected synthetic frame count");
                data.clear();int length=reader.readSampleData(data,0);
                if(length<1||length>data.capacity())throw new IOException("Unexpected synthetic packet length");
                byte[] bytes=new byte[length];data.position(0);data.get(bytes);
                result.add(new Packet(reader.getSampleTime(),(reader.getSampleFlags()&MediaExtractor.SAMPLE_FLAG_SYNC)!=0,bytes));
                if(!reader.advance())break;
            }
            return result;
        }finally{reader.release();}
    }
    private static long duration(File clip)throws Exception{
        MediaMetadataRetriever retriever=new MediaMetadataRetriever();
        try{retriever.setDataSource(clip.getPath());return Long.parseLong(retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION))*1000L;}
        finally{retriever.release();}
    }
    private static boolean readFrame(File clip,long micros,boolean red)throws Exception{
        MediaMetadataRetriever retriever=new MediaMetadataRetriever();
        try{
            retriever.setDataSource(clip.getPath());Bitmap image=retriever.getFrameAtTime(micros,MediaMetadataRetriever.OPTION_CLOSEST);
            if(image==null)return false;
            try{int p=image.getPixel(image.getWidth()/2,image.getHeight()/2);
                return red?Color.red(p)>170&&Color.blue(p)<100:Color.blue(p)>170&&Color.red(p)<100;
            }finally{image.recycle();}
        }finally{retriever.release();}
    }
    private void await(BooleanSupplier ready,String why){
        long until=SystemClock.uptimeMillis()+14000;
        do{if(ready.getAsBoolean()){checks++;return;}SystemClock.sleep(80);}while(SystemClock.uptimeMillis()<until);
        throw new AssertionError("Timeout: "+why);
    }
    private <T>T ui(Supplier<T> action){
        AtomicReference<T> output=new AtomicReference<>();AtomicReference<Throwable> failure=new AtomicReference<>();
        runOnMainSync(()->{try{output.set(action.get());}catch(Throwable error){failure.set(error);}});
        if(failure.get()!=null)throw new AssertionError("Main-thread assertion",failure.get());return output.get();
    }
    private void check(boolean ok,String why){if(!ok)throw new AssertionError(why);checks++;}
}
