package dev.fastsearch.android;

import java.io.Closeable;
import java.io.EOFException;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.SocketTimeoutException;
import java.net.URI;
import java.util.concurrent.TimeUnit;

/**
 * Unpublished synchronous prototype. The caller owns consent, worker threading, deadline,
 * socket cancellation, and transactional storage. No start, retry, or retry-with-cookies policy.
 */
final class BrowserHlsTransfer {
    private static final long INSPECTION_NANOS=TimeUnit.SECONDS.toNanos(30);
    private static final long TRANSFER_NANOS=TimeUnit.MINUTES.toNanos(5);

    interface Client {
        Response open(URI uri,BrowserDownloadProtocol.Gate gate)throws IOException;
    }
    static final class Response implements Closeable {
        final BrowserDownloadProtocol.Head head;
        final InputStream body;
        private final Closeable owner;
        Response(BrowserDownloadProtocol.Head head,InputStream body,Closeable owner){
            this.head=head;this.body=body;this.owner=owner;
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

    /**
     * Production-policy adapter only; injected Client exists for offline fixtures. No redirects:
     * a 3xx is refused by envelope validation before an attempt to consume the response body.
     */
    static Client publicClient(BrowserPublicTls.Lease lease){
        return (uri,gate)->{
            if(!BrowserHlsPlan.isTransportAddress(uri))
                throw BrowserDownloadProtocol.reject("Unsafe HLS transport address.");
            byte[] request=BrowserDownloadProtocol.request(uri,0,null);
            BrowserPublicTls.Link link=BrowserPublicTls.open(uri,gate,lease);
            try {
                link.output().write(request);
                link.output().flush();
                BrowserDownloadProtocol.Head head=BrowserDownloadProtocol.readHead(new FilterInputStream(link.input){
                    @Override public int read()throws IOException{gate.check();return super.read();}
                });
                return new Response(head,link.input,link);
            }catch(IOException|RuntimeException failure){link.close();throw failure;}
        };
    }

    /** Invoke only after the person asks to inspect the individual public playlist. */
    static BrowserHlsPlan.Playlist inspect(URI selected,Client client,BrowserDownloadProtocol.Gate gate)
            throws IOException,BrowserHlsPlan.Rejected {
        URI approved=BrowserHlsPlan.candidate(selected==null?null:selected.toASCIIString());
        if(approved==null)throw BrowserDownloadProtocol.reject("Unsafe playlist address.");
        return BrowserHlsPlan.parseEntry(approved,readPlaylist(approved,client,withDeadline(gate,INSPECTION_NANOS)));
    }

    /** Invoke only after the person chooses an explicitly declared variant from this master. */
    static BrowserHlsPlan.Playlist inspectVariant(BrowserHlsPlan.Playlist master,BrowserHlsPlan.Variant variant,
            Client client,BrowserDownloadProtocol.Gate gate)throws IOException,BrowserHlsPlan.Rejected {
        if(master==null||variant==null||!master.variants.contains(variant))
            throw BrowserDownloadProtocol.reject("Unapproved playlist variant.");
        return BrowserHlsPlan.parseVariant(master,variant,readPlaylist(variant.uri,client,withDeadline(gate,INSPECTION_NANOS)));
    }

    private static BrowserDownloadProtocol.Gate withDeadline(BrowserDownloadProtocol.Gate caller,long nanos){
        long end=System.nanoTime()+nanos;
        return ()->{
            caller.check();
            if(System.nanoTime()-end>=0)throw new SocketTimeoutException("HLS download timed out.");
        };
    }

    private static byte[] readPlaylist(URI url,Client client,BrowserDownloadProtocol.Gate gate)throws IOException {
        gate.check();
        try(Response reply=client.open(url,gate)){
            int count=BrowserHlsEnvelope.playlistLength(reply.head);
            byte[] bytes=new byte[count];
            for(int p=0;p<count;){
                gate.check();
                int got=reply.body.read(bytes,p,Math.min(8192,count-p));
                if(got<=0)throw new EOFException("Truncated HLS playlist.");
                p+=got;
            }
            gate.check();
            return bytes;
        }
    }

    /** Invoke only after explicit download approval of this exact immutable finite plan. */
    static long save(BrowserHlsPlan.Playlist plan,Client client,Stage stage,BrowserDownloadProtocol.Gate gate,
            Progress progress)throws IOException {
        if(plan==null||plan.isMaster()||plan.segments.isEmpty())
            throw BrowserDownloadProtocol.reject("Choose a finite HLS variant first.");
        gate=withDeadline(gate,TRANSFER_NANOS);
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
                        length=BrowserHlsEnvelope.segmentLength(reply.head,stored);
                        BrowserHlsEnvelope.copySegment(reply.body,output,length,stored,gate);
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
