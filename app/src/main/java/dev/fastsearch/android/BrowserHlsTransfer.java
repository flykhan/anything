package dev.fastsearch.android;

import java.io.Closeable;
import java.io.EOFException;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.SocketTimeoutException;
import java.net.URI;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.TimeUnit;

/**
 * Unpublished synchronous prototype. The caller owns consent, worker threading, deadline,
 * socket cancellation, and transactional storage. No start, retry, or retry-with-cookies policy.
 */
final class BrowserHlsTransfer {
    private static final long INSPECTION_NANOS=TimeUnit.SECONDS.toNanos(30);
    private static final long TRANSFER_NANOS=TimeUnit.MINUTES.toNanos(5);
    private static final int MAX_REDIRECTS=5;

    interface Client {
        Response open(URI uri,BrowserDownloadProtocol.Gate gate)throws IOException;
    }
    static final class Response implements Closeable {
        final BrowserDownloadProtocol.Head head;
        final InputStream body;
        final URI finalAddress;
        private final Closeable owner;
        Response(BrowserDownloadProtocol.Head head,InputStream body,Closeable owner){
            this(head,body,owner,null);
        }
        private Response(BrowserDownloadProtocol.Head head,InputStream body,Closeable owner,URI finalAddress){
            this.head=head;this.body=body;this.owner=owner;this.finalAddress=finalAddress;
        }
        @Override public void close()throws IOException{owner.close();}
    }

    interface Stage {
        /** Private scratch, never a final/shared name. Each transfer begins an empty stage. */
        OutputStream begin()throws IOException;
        /** Verify actual staged size and playable declared container/tracks before publishing. */
        void verify(long bytes,BrowserDownloadProtocol.Gate gate)throws IOException;
        /** Atomically publish or throw without publishing; recheck cancellation inside that transaction. */
        void publish(long bytes,BrowserDownloadProtocol.Gate gate)throws IOException;
        /** Discard incomplete scratch. Must be safe even if begin() itself failed. */
        void discard()throws IOException;
    }
    interface Progress {void completed(int segmentCount,int totalSegments,long stagedBytes);}

    private BrowserHlsTransfer(){}

    static Client publicClient(BrowserPublicTls.Lease lease){
        return publicClient(lease,null);
    }

    static Client publicClient(BrowserPublicTls.Lease lease,BrowserDownloadProtocol.PlaybackContext playback){
        boolean captured=playback!=null;
        Client requestClient=(uri,gate)->{
            if(captured?BrowserHlsPlan.capturedAddress(uri)==null:!BrowserHlsPlan.isTransportAddress(uri))
                throw BrowserDownloadProtocol.reject("Unsafe HLS transport address.");
            byte[] request=captured?BrowserDownloadProtocol.capturedRequest(uri,playback,false,0,null)
                    :BrowserDownloadProtocol.request(uri,0,null);
            URI socketTarget=captured?BrowserDownloadProtocol.capturedTlsAddress(uri):uri;
            BrowserPublicTls.Link link=BrowserPublicTls.open(socketTarget,gate,lease);
            try {
                link.output().write(request);
                link.output().flush();
                BrowserDownloadProtocol.Head head=BrowserDownloadProtocol.readHead(new FilterInputStream(link.input){
                    @Override public int read()throws IOException{gate.check();return super.read();}
                });
                return new Response(head,link.input,link);
            }catch(IOException|RuntimeException failure){link.close();throw failure;}
        };
        return captured?followPublicRedirects(requestClient):requestClient;
    }

    static Client followPublicRedirects(Client request){
        return (original,gate)->{
            URI address=original;
            Set<URI> visited=new HashSet<>();
            for(int hops=0;hops<=MAX_REDIRECTS;hops++){
                if(BrowserHlsPlan.capturedAddress(address)==null||!visited.add(address))
                    throw BrowserDownloadProtocol.reject("The media redirect could not be verified.");
                gate.check();
                Response reply=request.open(address,gate);
                int status=reply.head.status;
                if(status!=301&&status!=302&&status!=303&&status!=307&&status!=308)
                    return new Response(reply.head,reply.body,reply,address);
                try(Response redirect=reply){
                    String target=redirect.head.get("location");
                    if(target==null||target.isEmpty()||target.length()>8192||target.startsWith("//"))
                        throw BrowserDownloadProtocol.reject("The server returned an invalid media redirect.");
                    try{address=address.resolve(URI.create(target));}
                    catch(IllegalArgumentException invalid){
                        throw BrowserDownloadProtocol.reject("The server returned an invalid media redirect.");
                    }
                }
            }
            throw BrowserDownloadProtocol.reject("The media server redirected too many times.");
        };
    }

    /** Invoke only after the person asks to inspect the individual public playlist. */
    static BrowserHlsPlan.Playlist inspect(URI selected,Client client,BrowserDownloadProtocol.Gate gate)
            throws IOException,BrowserHlsPlan.Rejected {
        return inspect(selected,client,gate,false);
    }

    static BrowserHlsPlan.Playlist inspect(URI selected,Client client,BrowserDownloadProtocol.Gate gate,boolean captured)
            throws IOException,BrowserHlsPlan.Rejected {
        URI approved=BrowserHlsPlan.entryAddress(selected,captured);
        if(approved==null)throw BrowserDownloadProtocol.reject("Unsafe playlist address.");
        PlaylistBody body=readPlaylist(approved,client,withDeadline(gate,INSPECTION_NANOS),captured);
        return BrowserHlsPlan.parseEntry(body.address,body.bytes,captured);
    }

    /** Invoke only after the person chooses an explicitly declared variant from this master. */
    static BrowserHlsPlan.Playlist inspectVariant(BrowserHlsPlan.Playlist master,BrowserHlsPlan.Variant variant,
            Client client,BrowserDownloadProtocol.Gate gate)throws IOException,BrowserHlsPlan.Rejected {
        if(master==null||variant==null||!master.variants.contains(variant))
            throw BrowserDownloadProtocol.reject("Unapproved playlist variant.");
        PlaylistBody body=readPlaylist(variant.uri,client,withDeadline(gate,INSPECTION_NANOS),master.captured);
        return BrowserHlsPlan.parseVariant(master,variant,body.address,body.bytes);
    }

    private static BrowserDownloadProtocol.Gate withDeadline(BrowserDownloadProtocol.Gate caller,long nanos){
        long end=System.nanoTime()+nanos;
        return ()->{
            caller.check();
            if(System.nanoTime()-end>=0)throw new SocketTimeoutException("HLS download timed out.");
        };
    }

    private static final class PlaylistBody {
        final URI address;
        final byte[] bytes;
        PlaylistBody(URI address,byte[] bytes){this.address=address;this.bytes=bytes;}
    }

    private static PlaylistBody readPlaylist(URI url,Client client,BrowserDownloadProtocol.Gate gate,boolean captured)throws IOException {
        gate.check();
        try(Response reply=client.open(url,gate)){
            int count=BrowserHlsEnvelope.playlistLength(reply.head,captured);
            byte[] bytes=new byte[count];
            for(int p=0;p<count;){
                gate.check();
                int got=reply.body.read(bytes,p,Math.min(8192,count-p));
                if(got<=0)throw new EOFException("Truncated HLS playlist.");
                p+=got;
            }
            gate.check();
            return new PlaylistBody(captured&&reply.finalAddress!=null?reply.finalAddress:url,bytes);
        }
    }

    /** Invoke only after explicit download approval of this exact immutable finite plan. */
    static long save(BrowserHlsPlan.Playlist plan,Client client,Stage stage,BrowserDownloadProtocol.Gate gate,
            Progress progress)throws IOException {
        if(plan==null||plan.isMaster()||plan.segments.isEmpty())
            throw BrowserDownloadProtocol.reject("Choose a finite HLS variant first.");
        if(!plan.captured)gate=withDeadline(gate,TRANSFER_NANOS);
        long stored=0;
        try {
            gate.check();
            try(OutputStream output=stage.begin()){
                int done=0,total=plan.segments.size();
                progress.completed(0,total,0);
                for(BrowserHlsPlan.Segment part:plan.segments){
                    gate.check();
                    long length;
                    try(Response reply=client.open(part.uri,gate)){
                        long wireLength=BrowserHlsEnvelope.segmentLength(reply.head,stored,plan.captured);
                        length=BrowserHlsEnvelope.copySegment(reply.body,output,wireLength,stored,gate,plan.captured);
                    }
                    stored+=length;
                    progress.completed(++done,total,stored);
                }
            }
            gate.check();
            stage.verify(stored,gate);
            gate.check();
            stage.publish(stored,gate);
            return stored;
        } catch(IOException|RuntimeException|Error failure){
            try{stage.discard();}catch(IOException|RuntimeException|Error cleanup){if(cleanup!=failure)failure.addSuppressed(cleanup);}
            throw failure;
        }
    }
}
