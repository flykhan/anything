package dev.fastsearch.android;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.TextView;
import dev.fastsearch.core.FileEntry;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.function.BooleanSupplier;

/** Real muxer/extractor round trip, with tiny generated synthetic fixtures only. */
public final class MediaEditProbe extends Instrumentation {
    private int assertions;
    private boolean keepCueOutput;
    private final StringBuilder log=new StringBuilder();
    @Override public void onCreate(Bundle options){super.onCreate(options);
        keepCueOutput=options!=null&&"true".equals(options.getString("keepCueOutput"));start();}
    @Override public void onStart(){
        boolean passed=false;Path folder=null;FileViewerActivity viewer=null;
        try{
            Context target=getTargetContext();
            folder=Files.createTempDirectory(target.getCacheDir().toPath(),"media-edit-probe-");
            File video=copyFixture(folder,"fixture.mp4"),audio=copyFixture(folder,"fixture.m4a");
            String videoHash=hash(video.toPath()),audioHash=hash(audio.toPath());
            MediaLosslessTrim.Source v=MediaLosslessTrim.inspect(video.getCanonicalPath(),null);
            check(v.video&&v.tracks.size()==2,"H.264 and AAC video opened");
            MediaLosslessTrim.Plan plan=MediaLosslessTrim.plan(v,1_150_000,3_275_000,false);
            check(plan.bounds[0]==2_000_000&&plan.bounds[1]==v.duration,"video boundaries snap forward");
            List<String> trimmed=MediaLosslessTrim.export(target,plan);
            check(trimmed.size()==1,"new video created");
            compareSamples(video,new File(trimmed.get(0)),plan.bounds[0],plan.bounds[1]);
            String outputHash=hash(new File(trimmed.get(0)).toPath());
            try{MediaLosslessTrim.export(target,plan);throw new AssertionError("overwrite allowed");}
            catch(MediaLosslessTrim.ExportException expected){
                check(expected.saved.isEmpty()&&expected.getMessage().contains("already exists"),"existing trim protects original output");
            }
            check(outputHash.equals(hash(new File(trimmed.get(0)).toPath())),"existing trim unchanged");
            MediaLosslessTrim.Plan splitV=MediaLosslessTrim.plan(v,1_000_000,0,true);
            check(splitV.bounds[1]==1_000_000,"snap preserves exact keyframe");
            List<String> videoParts=MediaLosslessTrim.export(target,splitV);
            check(videoParts.size()==2,"video split produces two files");
            compareSamples(video,new File(videoParts.get(0)),splitV.bounds[0],splitV.bounds[1]);
            compareSamples(video,new File(videoParts.get(1)),splitV.bounds[1],splitV.bounds[2]);
            MediaLosslessTrim.Source a=MediaLosslessTrim.inspect(audio.getCanonicalPath(),null);
            check(!a.video&&a.tracks.size()==1,"AAC-only M4A opened");
            MediaLosslessTrim.Plan split=MediaLosslessTrim.plan(a,975_000,0,true);
            List<String> parts=MediaLosslessTrim.export(target,split);
            check(parts.size()==2,"audio split saves two siblings");
            compareSamples(audio,new File(parts.get(0)),split.bounds[0],split.bounds[1]);
            compareSamples(audio,new File(parts.get(1)),split.bounds[1],split.bounds[2]);
            check(videoHash.equals(hash(video.toPath()))&&audioHash.equals(hash(audio.toPath())),"sources remain byte-identical");
            check(Arrays.stream(folder.toFile().list()).noneMatch(x->x.startsWith(".anything-media-")),"temporary stages were cleaned");
            try{MediaLosslessTrim.plan(v,1_100_000,1_150_000,false);throw new AssertionError("empty keyframe interval accepted");}
            catch(IOException expected){check(true,"no-keyframe interval rejected");}
            try{MediaLosslessTrim.inspect(video.getCanonicalPath(),"old identity");throw new AssertionError("stale clip revision accepted");}
            catch(IOException expected){check(true,"clip identity rechecked");}
            check(MediaEditSheet.parse("1:23.500")==83_500_000&&MediaEditSheet.parse(MediaEditSheet.time(1_337_001))==1_337_001,
                    "precise range entry round trips");
            verifyCutBoundary(target,folder);
            log.append("Engine verified.\n");
            FileEntry entry=new FileEntry(audio.getCanonicalPath(),false,audio.length(),audio.lastModified());
            PreviewSession session=PreviewSession.create(Collections.singletonList(entry),entry.path(),false);
            viewer=(FileViewerActivity)startActivitySync(FileViewerActivity.intent(target,null,entry.name,entry.path(),entry.size)
                    .putExtra(PreviewSession.EXTRA,session.id).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            verifyViewer(viewer);
            passed=true;
        }catch(Throwable error){java.io.StringWriter trace=new java.io.StringWriter();error.printStackTrace(new java.io.PrintWriter(trace));log.append(trace);}
        finally{
            if(viewer!=null){Activity closing=viewer;runOnMainSync(closing::finish);}
            if(folder!=null)try(java.util.stream.Stream<Path> tree=Files.walk(folder)){
                for(Path path:(Iterable<Path>)tree.sorted(java.util.Comparator.reverseOrder())::iterator)Files.deleteIfExists(path);
            }catch(IOException error){passed=false;log.append(error);}
        }
        Bundle result=new Bundle();result.putBoolean("passed",passed);
        result.putString("stream",log.append(passed?"PASS ":"FAIL ").append(assertions).append(" media edit assertions.\n").toString());
        finish(passed?Activity.RESULT_OK:Activity.RESULT_CANCELED,result);
    }

    private void verifyCutBoundary(Context target,Path dir)throws Exception{
        File cue=copyFixture(dir,"keyframe-cue.mp4");
        MediaLosslessTrim.Source source=MediaLosslessTrim.inspect(cue.getCanonicalPath(),null);
        final long request=1_150_000,requestedEnd=3_275_000;
        MediaLosslessTrim.Plan cut=MediaLosslessTrim.plan(source,request,requestedEnd,false);
        check(cut.bounds[0]==2_000_000&&cut.bounds[1]==source.duration,
                "between-keyframes request snaps forward past the earlier marker");
        File saved=new File(MediaLosslessTrim.export(target,cut).get(0));
        java.util.Map<String,List<Packet>> original=packets(cue),render=packets(saved);
        check(original.keySet().equals(render.keySet())&&render.size()==2,"audio and video both preserved");
        long commonOffset=Long.MIN_VALUE;
        for(String track:original.keySet()){
            List<Packet> input=original.get(track),actual=render.get(track),wanted=new ArrayList<>();
            java.util.Set<String> forbidden=new java.util.HashSet<>(),kept=new java.util.HashSet<>();
            for(Packet packet:input){
                if(packet.time>=cut.bounds[0]&&packet.time<cut.bounds[1]){wanted.add(packet);kept.add(packet.digest);}
                else forbidden.add(packet.digest);
            }
            forbidden.removeAll(kept); // Repeated identical AAC frames can legitimately be kept later.
            check(!forbidden.isEmpty(),"earlier distinctive "+track+" packets exist");
            check(!wanted.isEmpty()&&actual.size()==wanted.size(),"exact "+track+" retained packet count");
            for(int i=0;i<wanted.size();i++){
                Packet before=wanted.get(i),after=actual.get(i);
                if(!before.digest.equals(after.digest)||before.sync!=after.sync||forbidden.contains(after.digest))
                    throw new AssertionError("Retained "+track+" packet bytes, order or sync markers changed");
                long offset=after.time-(before.time-cut.bounds[0]);
                if(commonOffset==Long.MIN_VALUE)commonOffset=offset;
                if(Math.abs(offset-commonOffset)>2_000)
                    throw new AssertionError("Trim changed A/V sync or timing by more than 2 ms");
            }
            check(true,"encoded "+track+" bytes, order, sync and common time origin verified");
            if(track.startsWith("video/"))check(actual.get(0).sync,"first retained video packet is independently decodable");
        }
        log.append("Requested ").append(cutTime(request,requestedEnd)).append("; actual ").append(cutTime(cut.bounds[0],cut.bounds[1]))
                .append(" (microseconds).\n");
        if(keepCueOutput){
            Path pickup=Files.createTempDirectory(target.getFilesDir().toPath(),"cue-playback-");
            Files.copy(saved.toPath(),pickup.resolve("cue-trim.mp4"));
            log.append("Independent-player export fixture: ").append(pickup.getFileName()).append("/cue-trim.mp4\n");
        }
        checkFrameColor(cue,1_300_000,true);
        checkFrameColor(saved,0,false);
        playIndependently(saved);
    }

    private void checkFrameColor(File clip,long time,boolean earlier)throws Exception{
        android.media.MediaMetadataRetriever decoder=new android.media.MediaMetadataRetriever();
        try{
            decoder.setDataSource(clip.getPath());
            android.graphics.Bitmap frame=decoder.getFrameAtTime(time,android.media.MediaMetadataRetriever.OPTION_CLOSEST_SYNC);
            check(frame!=null,"native video decoder returned the "+(earlier?"earlier source":"first exported")+" frame");
            try{
                int p=frame.getPixel(frame.getWidth()/2,frame.getHeight()/2);
                check(earlier?android.graphics.Color.red(p)>180&&android.graphics.Color.green(p)<80
                        :android.graphics.Color.green(p)>180&&android.graphics.Color.red(p)<80,
                        earlier?"earlier source shows the magenta marker":"export starts on cyan, not on the earlier magenta marker");
            }finally{frame.recycle();}
        }finally{decoder.release();}
    }

    private void playIndependently(File exported)throws Exception{
        // Separate native playback stack, not the exporter or extractor used for its packet assertions.
        java.util.concurrent.CountDownLatch ready=new java.util.concurrent.CountDownLatch(1);
        java.util.concurrent.atomic.AtomicBoolean problem=new java.util.concurrent.atomic.AtomicBoolean();
        java.util.concurrent.atomic.AtomicReference<android.media.MediaPlayer> holder=new java.util.concurrent.atomic.AtomicReference<>();
        runOnMainSync(()->holder.set(new android.media.MediaPlayer()));
        android.media.MediaPlayer player=holder.get();
        try{
            player.setDataSource(exported.getPath());
            player.setOnPreparedListener(p->ready.countDown());
            player.setOnErrorListener((p,what,extra)->{problem.set(true);ready.countDown();return true;});
            player.prepareAsync();
            check(ready.await(15,java.util.concurrent.TimeUnit.SECONDS)&&!problem.get(),
                    "independent native player prepares the exported clip");
            player.setVolume(0f,0f); // Keep shared test hosts quiet; packet checks verify audible content.
            player.start();
            await(()->!problem.get()&&player.getCurrentPosition()>=220,10_000,"independent native player advances through exported clip");
            log.append("Independent native player prepared and advanced.\n");
        }finally{player.release();}
    }

    private static String cutTime(long a,long b){return a+".."+b;}

    private static final class Packet{
        final long time;final boolean sync;final String digest;
        Packet(long time,boolean sync,String digest){this.time=time;this.sync=sync;this.digest=digest;}
    }
    private static java.util.Map<String,List<Packet>> packets(File path)throws Exception{
        MediaExtractor reader=new MediaExtractor();
        try{
            reader.setDataSource(path.getPath());
            String[] formats=new String[reader.getTrackCount()];
            java.util.Map<String,List<Packet>> tracks=new java.util.LinkedHashMap<>();
            for(int i=0;i<formats.length;i++){
                formats[i]=reader.getTrackFormat(i).getString(MediaFormat.KEY_MIME);
                tracks.put(formats[i],new ArrayList<>());reader.selectTrack(i);
            }
            ByteBuffer input=ByteBuffer.allocateDirect(1<<20);
            MessageDigest hash=MessageDigest.getInstance("SHA-256");
            while(reader.getSampleTrackIndex()>=0){
                input.clear();int length=reader.readSampleData(input,0);
                if(length<=0)throw new IOException("Invalid synthetic packet");
                input.position(0);input.limit(length);hash.update(input);
                tracks.get(formats[reader.getSampleTrackIndex()]).add(new Packet(reader.getSampleTime(),
                        (reader.getSampleFlags()&MediaExtractor.SAMPLE_FLAG_SYNC)!=0,
                        android.util.Base64.encodeToString(hash.digest(),android.util.Base64.NO_WRAP)));
                if(!reader.advance())break;
            }
            return tracks;
        }finally{reader.release();}
    }

    private void verifyViewer(FileViewerActivity viewer)throws Exception{
        await(()->main(()->member(viewer,"shown")!=null),35_000,"viewer source ready");
        runOnMainSync(()->((View)member(viewer,"moreAction")).performClick());
        await(()->main(()->find((View)member(member(viewer,"previewActions"),"card"),MediaEditSheet.LABEL)!=null),10_000,"real viewer menu shows Trim or split");
        runOnMainSync(()->find((View)member(member(viewer,"previewActions"),"card"),MediaEditSheet.LABEL).performClick());
        await(()->main(()->{
            AppSheet sheet=(AppSheet)member(viewer,"activeSheet");
            return sheet!=null&&sheet.isShowing()&&field(sheet.content,"Start")!=null;
        }),20_000,"actual media sheet opens");
        runOnMainSync(()->{
            AppSheet sheet=(AppSheet)member(viewer,"activeSheet");
            field(sheet.content,"Start").setText("0.25");
            field(sheet.content,"End").setText("1.75");
            find(sheet.actions,"Review cut").performClick();
        });
        await(()->main(()->find(((AppSheet)member(viewer,"activeSheet")).actions,"Save clip")!=null),25_000,"preview actual audio boundary before saving");
        runOnMainSync(()->find(((AppSheet)member(viewer,"activeSheet")).actions,"Save clip").performClick());
        await(()->main(()->find(((AppSheet)member(viewer,"activeSheet")).actions,"Done")!=null),30_000,"complete trim from viewer sheet");
        AppSheet sheet=(AppSheet)member(viewer,"activeSheet");
        check(main(()->hasText(sheet.content,"Saved without re-encoding.")),"successful export receipt");
    }

    private void compareSamples(File source,File output,long start,long end)throws Exception{
        List<String> wanted=samples(source,start,end),actual=samples(output,Long.MIN_VALUE,Long.MAX_VALUE);
        check(!wanted.isEmpty()&&wanted.size()==actual.size(),"expected packet count");
        Collections.sort(wanted);Collections.sort(actual);
        check(wanted.equals(actual),"encoded packet payloads match without re-encoding");
    }
    private static List<String> samples(File file,long start,long end)throws Exception{
        MediaExtractor reader=new MediaExtractor();
        try{
            reader.setDataSource(file.getPath());
            String[] mime=new String[reader.getTrackCount()];
            for(int i=0;i<mime.length;i++){mime[i]=reader.getTrackFormat(i).getString(MediaFormat.KEY_MIME);reader.selectTrack(i);}
            ArrayList<String> values=new ArrayList<>();
            ByteBuffer buffer=ByteBuffer.allocateDirect(1<<20);MessageDigest digest=MessageDigest.getInstance("SHA-256");
            while(reader.getSampleTrackIndex()>=0){
                if(reader.getSampleTime()>=start&&reader.getSampleTime()<end){
                    buffer.clear();int count=reader.readSampleData(buffer,0);
                    if(count<=0)throw new IOException("Empty fixture packet");
                    buffer.position(0);buffer.limit(count);digest.update(buffer);
                    values.add(mime[reader.getSampleTrackIndex()]+":"+android.util.Base64.encodeToString(digest.digest(),android.util.Base64.NO_WRAP));
                }
                if(!reader.advance())break;
            }
            return values;
        }finally{reader.release();}
    }
    private File copyFixture(Path dir,String name)throws IOException{
        File file=dir.resolve(name).toFile();
        try(InputStream input=getContext().getAssets().open("media-edit/"+name)){Files.copy(input,file.toPath());}
        return file;
    }
    private static String hash(Path path)throws Exception{
        return android.util.Base64.encodeToString(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(path)),android.util.Base64.NO_WRAP);
    }
    private void await(BooleanSupplier test,long timeout,String why){
        long end=SystemClock.elapsedRealtime()+timeout;
        while(SystemClock.elapsedRealtime()<end){if(test.getAsBoolean()){check(true,why);return;}SystemClock.sleep(80);}
        check(false,why);
    }
    private boolean main(BooleanSupplier test){java.util.concurrent.atomic.AtomicBoolean value=new java.util.concurrent.atomic.AtomicBoolean();runOnMainSync(()->value.set(test.getAsBoolean()));return value.get();}
    private void check(boolean state,String why){if(!state)throw new AssertionError(why);assertions++;}
    private static Object member(Object owner,String name){
        try{java.lang.reflect.Field field=owner.getClass().getDeclaredField(name);field.setAccessible(true);return field.get(owner);}
        catch(Exception failure){throw new AssertionError(failure);}
    }
    private static View find(View root,String label){
        if(root==null)return null;
        if(root.isShown()&&(label.contentEquals(root.getContentDescription()==null?"":root.getContentDescription())
                ||root instanceof TextView&&label.contentEquals(((TextView)root).getText())))return root;
        if(root instanceof ViewGroup){ViewGroup group=(ViewGroup)root;for(int i=0;i<group.getChildCount();i++){
            View result=find(group.getChildAt(i),label);if(result!=null)return result;
        }}
        return null;
    }
    private static EditText field(View root,String label){
        if(root instanceof EditText&&label.contentEquals(root.getContentDescription()))return (EditText)root;
        if(root instanceof ViewGroup){ViewGroup group=(ViewGroup)root;for(int i=0;i<group.getChildCount();i++){
            EditText result=field(group.getChildAt(i),label);if(result!=null)return result;
        }}
        return null;
    }
    private static boolean hasText(View root,String part){
        if(root instanceof TextView&&((TextView)root).getText().toString().contains(part))return true;
        if(root instanceof ViewGroup){ViewGroup group=(ViewGroup)root;for(int i=0;i<group.getChildCount();i++)if(hasText(group.getChildAt(i),part))return true;}
        return false;
    }
}
