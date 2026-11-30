package dev.fastsearch.android;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InterruptedIOException;
import java.io.OutputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

public final class BrowserHlsTransferTest {
    private static final URI ENTRY=uri("index.m3u8"), VARIANT=uri("sub/v.m3u8"),
            FIRST=uri("sub/first.ts"), SECOND=uri("sub/second.ts");
    private static final byte[] MASTER=bytes("#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=100,RESOLUTION=1280x720\nsub/v.m3u8\n");
    private static final byte[] VOD=bytes("#EXTM3U\n#EXT-X-TARGETDURATION:1\n#EXTINF:1,\nfirst.ts\n"
            +"#EXTINF:1,\nsecond.ts\n#EXT-X-ENDLIST\n");
    private static final byte[] A=packets(129,15), B=packets(6,66);
    private static final BrowserDownloadProtocol.Gate RUN=()->{};
    private static int checks;

    public static void main(String[] arguments)throws Exception {
        Fake client=fixture();
        BrowserHlsPlan.Playlist master=BrowserHlsTransfer.inspect(ENTRY,client,RUN);
        require(client.opened.equals(Arrays.asList(ENTRY))&&client.closed==1,"inspect does not prefetch variants or media");
        expectIo(()->BrowserHlsTransfer.inspect(URI.create("https://127.0.0.1/unsafe.m3u8"),client,RUN));
        expectIo(()->BrowserHlsTransfer.inspectVariant(master,null,client,RUN));
        require(client.opened.size()==1,"invalid entry and declined variant contact no server");
        BrowserHlsPlan.Playlist plan=BrowserHlsTransfer.inspectVariant(master,master.variants.get(0),client,RUN);
        require(client.opened.equals(Arrays.asList(ENTRY,VARIANT))&&client.closed==2,
                "chosen playlist fetched, neither media segment requested");
        Sink stage=new Sink();
        List<Long> sizes=new ArrayList<>();
        long saved=BrowserHlsTransfer.save(plan,client,stage,RUN,(count,total,size)->{
            require(total==2&&count==sizes.size(),"ordered progress at complete segment boundaries");
            sizes.add(size);
        });
        require(sizes.equals(Arrays.asList(0L,(long)A.length,(long)A.length+B.length)),"staged progress is exact and monotonic");
        require(saved==A.length+B.length&&stage.verified&&stage.committed&&!stage.discarded,"verify before single commit");
        require(Arrays.equals(concat(A,B),stage.bytes.toByteArray()),"published transport bytes match both packets in original order");
        require(client.opened.equals(Arrays.asList(ENTRY,VARIANT,FIRST,SECOND))
                &&client.closed==4,"only reviewed playlist and segment URIs requested and all streams closed");

        URI observed=URI.create(ENTRY+"?expiry=fixture");
        URI imageAddress=URI.create("https://cdn.example.com/video/part=1.webp");
        Fake capturedClient=new Fake();
        byte[] signedMaster=bytes("#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=100,NAME=\"HD\"\nsub/v.m3u8\n");
        byte[] crossOrigin=bytes("#EXTM3U\n#EXT-X-TARGETDURATION:1\n#EXTINF:1,\n"+imageAddress+"\n#EXT-X-ENDLIST\n");
        capturedClient.put(observed,200,"application/vnd.apple.mpegurl",signedMaster.length,signedMaster,"Vary: Origin\r\n");
        capturedClient.put(VARIANT,200,"application/vnd.apple.mpegurl",crossOrigin.length,crossOrigin,"");
        capturedClient.put(imageAddress,200,"image/webp",A.length,A,"");
        BrowserHlsPlan.Playlist observedMaster=BrowserHlsTransfer.inspect(observed,capturedClient,RUN,true);
        BrowserHlsPlan.Playlist observedPlan=BrowserHlsTransfer.inspectVariant(
                observedMaster,observedMaster.variants.get(0),capturedClient,RUN);
        Sink observedStage=new Sink();
        BrowserHlsTransfer.save(observedPlan,capturedClient,observedStage,RUN,(done,total,size)->{});
        require(observedStage.committed&&Arrays.equals(A,observedStage.bytes.toByteArray()),
                "captured cross-origin media keeps its exact transport bytes despite an inaccurate MIME type");
        capturedClient.put(imageAddress,200,"text/plain",A.length,A,"");
        Sink genericStage=new Sink();
        BrowserHlsTransfer.save(observedPlan,capturedClient,genericStage,RUN,(done,total,size)->{});
        require(genericStage.committed&&Arrays.equals(A,genericStage.bytes.toByteArray()),
                "captured media is validated by its packet bytes even with a generic response type");
        ByteArrayOutputStream png=new ByteArrayOutputStream();
        require(javax.imageio.ImageIO.write(new java.awt.image.BufferedImage(1,1,java.awt.image.BufferedImage.TYPE_INT_ARGB),
                "PNG",png),"fixture has a valid PNG prefix");
        byte[] framed=concat(concat(png.toByteArray(),new byte[135]),A);
        capturedClient.put(imageAddress,200,"image/png",framed.length,framed,"");
        Sink unwrapped=new Sink();
        BrowserHlsTransfer.save(observedPlan,capturedClient,unwrapped,RUN,(done,total,size)->{});
        require(unwrapped.committed&&Arrays.equals(A,unwrapped.bytes.toByteArray()),
                "valid PNG prefix and padding are dropped while every transport packet is preserved");
        URI redirectedFile=URI.create("https://other.example.com/video/part=2?signature=fixture");
        Fake redirectClient=new Fake();
        redirectClient.put(imageAddress,302,"text/plain",0,new byte[0],"Location: "+redirectedFile+"\r\n");
        redirectClient.put(redirectedFile,200,"image/png",framed.length,framed,"");
        Sink redirectedStage=new Sink();
        BrowserHlsTransfer.save(observedPlan,BrowserHlsTransfer.followPublicRedirects(redirectClient),
                redirectedStage,RUN,(done,total,size)->{});
        require(redirectClient.opened.equals(Arrays.asList(imageAddress,redirectedFile))&&redirectClient.closed==2
                &&Arrays.equals(A,redirectedStage.bytes.toByteArray()),"verified redirect preserves original transport packets");
        URI moved=URI.create("https://other.example.com/new/index.m3u8");
        Fake movedPlaylist=new Fake();
        movedPlaylist.put(observed,307,"text/plain",0,new byte[0],"Location: "+moved+"\r\n");
        movedPlaylist.put(moved,200,"application/vnd.apple.mpegurl",signedMaster.length,signedMaster,"");
        BrowserHlsPlan.Playlist movedPlan=BrowserHlsTransfer.inspect(observed,
                BrowserHlsTransfer.followPublicRedirects(movedPlaylist),RUN,true);
        require(moved.equals(movedPlan.uri)&&moved.resolve("sub/v.m3u8").equals(movedPlan.variants.get(0).uri),
                "relative renditions use the final playlist address");
        for(String target:new String[]{imageAddress.toString(),"https://127.0.0.1/private","http://cdn.example.com/clear"}){
            Fake blockedRedirect=new Fake();
            blockedRedirect.put(imageAddress,302,"text/plain",0,new byte[0],"Location: "+target+"\r\n");
            expectIo(()->BrowserHlsTransfer.followPublicRedirects(blockedRedirect).open(imageAddress,RUN));
            require(blockedRedirect.opened.size()==1&&blockedRedirect.closed==1,"unsafe redirect makes no second request");
        }
        byte[] corruptPrefix=framed.clone();
        corruptPrefix[29]^=1;
        capturedClient.put(imageAddress,200,"image/png",corruptPrefix.length,corruptPrefix,"");
        assertRollback(observedPlan,capturedClient,new Sink(),RUN,(done,total,size)->{});
        capturedClient.put(imageAddress,200,"image/png",png.size(),png.toByteArray(),"");
        assertRollback(observedPlan,capturedClient,new Sink(),RUN,(done,total,size)->{});
        capturedClient.put(imageAddress,200,"image/webp",A.length,new byte[A.length],"");
        assertRollback(observedPlan,capturedClient,new Sink(),RUN,(done,total,size)->{});
        for(String address:new String[]{"https://127.0.0.1/x","https://user@cdn.example.com/x","http://cdn.example.com/x"})
            require(BrowserHlsPlan.capturedAddress(URI.create(address))==null,"captured transport rejects unsafe addresses");

        Fake malformedRoot=fixture();
        malformedRoot.put(ENTRY,302,"application/vnd.apple.mpegurl",0,new byte[0],"Location: https://other.example.com/a.m3u8\r\n");
        expectIo(()->BrowserHlsTransfer.inspect(ENTRY,malformedRoot,RUN));
        require(malformedRoot.opened.equals(Arrays.asList(ENTRY))&&malformedRoot.closed==1,"redirect to any host is never followed");
        Fake truncated=fixture();
        truncated.put(ENTRY,200,"application/vnd.apple.mpegurl",MASTER.length+7,MASTER,"");
        expectIo(()->BrowserHlsTransfer.inspect(ENTRY,truncated,RUN));
        require(truncated.closed==1,"truncated playlist socket is released");
        Fake bad=fixture();
        bad.put(SECOND,302,"video/mp2t",0,new byte[0],"Location: https://media.example.com/public/copy.ts\r\n");
        assertRollback(plan,bad,new Sink(),RUN,(a,b,c)->{});
        require(bad.opened.equals(Arrays.asList(FIRST,SECOND)),"same-origin media redirect was not followed");
        bad=fixture();
        bad.put(SECOND,200,"video/mp2t",B.length+188,B,"");
        assertRollback(plan,bad,new Sink(),RUN,(a,b,c)->{});
        bad=fixture();
        bad.put(SECOND,200,"video/mp2t",B.length,B,"Set-Cookie: guarded=1\r\n");
        assertRollback(plan,bad,new Sink(),RUN,(a,b,c)->{});
        bad=fixture();
        byte[] scramble=A.clone();
        scramble[scramble.length-188+3]=(byte)0x90;
        bad.put(FIRST,200,"video/mp2t",scramble.length,scramble,"");
        assertRollback(plan,bad,new Sink(),RUN,(a,b,c)->{});
        require(bad.opened.equals(Arrays.asList(FIRST)),"bad packet late in first segment prevents next request");
        AtomicBoolean stop=new AtomicBoolean();
        Fake interrupted=fixture();
        assertRollback(plan,interrupted,new Sink(),()->{
            if(stop.get())throw new InterruptedIOException("fixture cancel");
        },(n,t,s)->{
            if(n==1)stop.set(true);
        });
        require(interrupted.opened.equals(Arrays.asList(FIRST)),"cancel does not contact another segment");
        Sink invalidOutput=new Sink();
        invalidOutput.badContainer=true;
        assertRollback(plan,fixture(),invalidOutput,RUN,(a,b,c)->{});
        Sink failPublish=new Sink();
        failPublish.badPublish=true;
        assertRollback(plan,fixture(),failPublish,RUN,(a,b,c)->{});
        Sink failDuringWrite=new Sink();
        failDuringWrite.badWrite=true;
        assertRollback(plan,fixture(),failDuringWrite,RUN,(a,b,c)->{});
        for(String unsafe:new String[]{"http://media.example.com/public/clip.ts","https://127.0.0.1/clip.ts",
                "https://user@media.example.com/public/clip.ts","https://media.example.com/public/clip.ts?q=credential"}){
            expectIo(()->BrowserHlsTransfer.publicClient(s->{
                throw new AssertionError("an unsafe address must not open a socket");
            }).open(URI.create(unsafe),RUN));
        }
        String request=new String(BrowserDownloadProtocol.request(FIRST,0,null),StandardCharsets.US_ASCII);
        require(!request.contains("Cookie:")&&!request.contains("Authorization:")&&!request.contains("Range:")
                &&request.startsWith("GET /public/sub/first.ts HTTP/1.1\r\n"),"wire sends anonymous GET, no resume or session replay");
        System.out.println("PASS "+checks+" offline HLS inspection, transfer, progress, and transactional rollback checks");
    }

    private static void assertRollback(BrowserHlsPlan.Playlist plan,Fake client,Sink sink,
            BrowserDownloadProtocol.Gate gate,BrowserHlsTransfer.Progress progress)throws Exception{
        expectIo(()->BrowserHlsTransfer.save(plan,client,sink,gate,progress));
        require(sink.discarded&&!sink.committed&&sink.bytes.size()==0
                &&client.closed==client.opened.size(),"failed transaction closes all connections and discards private bytes");
    }

    private static final class Fake implements BrowserHlsTransfer.Client {
        private final Map<URI,byte[]> replies=new HashMap<>();
        final List<URI> opened=new ArrayList<>();
        int closed;
        void put(URI uri,int status,String mime,int length,byte[] body,String headers){
            replies.put(uri,concat(bytes("HTTP/1.1 "+status+" Fixture\r\nContent-Length: "+length
                    +"\r\nContent-Type: "+mime+"\r\n"+headers+"\r\n"),body));
        }
        @Override public BrowserHlsTransfer.Response open(URI uri,BrowserDownloadProtocol.Gate gate)throws IOException{
            gate.check();
            opened.add(uri);
            byte[] reply=replies.get(uri);
            if(reply==null)throw new AssertionError("unexpected request");
            ByteArrayInputStream wire=new ByteArrayInputStream(reply);
            return new BrowserHlsTransfer.Response(BrowserDownloadProtocol.readHead(wire),wire,()->{closed++;wire.close();});
        }
    }

    private static final class Sink implements BrowserHlsTransfer.Stage {
        final ByteArrayOutputStream bytes=new ByteArrayOutputStream();
        boolean verified,committed,discarded,closed,badContainer,badPublish,badWrite;
        @Override public OutputStream begin(){return new OutputStream(){
            @Override public void write(int b)throws IOException{if(badWrite)throw new IOException("fixture write failure");bytes.write(b);}
            @Override public void write(byte[] b,int from,int len)throws IOException{
                if(badWrite)throw new IOException("fixture write failure");
                bytes.write(b,from,len);
            }
            @Override public void close(){closed=true;}
        };}
        @Override public void verify(long count,BrowserDownloadProtocol.Gate gate)throws IOException{
            gate.check();
            if(!closed||bytes.size()!=count||badContainer||count%188!=0)throw new IOException("fixture validation");
            verified=true;
        }
        @Override public void publish(long count,BrowserDownloadProtocol.Gate gate)throws IOException{
            gate.check();
            if(!verified||bytes.size()!=count||badPublish)throw new IOException("fixture commit failure");
            committed=true;
        }
        @Override public void discard(){discarded=true;bytes.reset();}
    }
    private static Fake fixture(){
        Fake fake=new Fake();
        fake.put(ENTRY,200,"application/vnd.apple.mpegurl",MASTER.length,MASTER,"");
        fake.put(VARIANT,200,"audio/mpegurl",VOD.length,VOD,"");
        fake.put(FIRST,200,"video/mp2t",A.length,A,"");
        fake.put(SECOND,200,"video/mp2t",B.length,B,"");
        return fake;
    }

    private static byte[] packets(int n,int value){
        byte[] packet=new byte[n*188];
        Arrays.fill(packet,(byte)value);
        for(int i=0;i<n;i++){packet[i*188]=0x47;packet[i*188+3]=(byte)(0x10+i%16);}
        return packet;
    }

    private static byte[] concat(byte[] left,byte[] right){
        byte[] joined=Arrays.copyOf(left,left.length+right.length);
        System.arraycopy(right,0,joined,left.length,right.length);
        return joined;
    }
    private static byte[] bytes(String s){return s.getBytes(StandardCharsets.US_ASCII);}
    private static URI uri(String path){return URI.create("https://media.example.com/public/"+path);}
    private interface Check {void run()throws Exception;}
    private static void expectIo(Check action)throws Exception{
        try{action.run();throw new AssertionError("expected refusal");}catch(IOException expected){checks++;}
    }
    private static void require(boolean ok,String why){if(!ok)throw new AssertionError(why);checks++;}
}
