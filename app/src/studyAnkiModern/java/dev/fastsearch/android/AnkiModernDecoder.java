package dev.fastsearch.android;

import com.github.luben.zstd.ZstdInputStreamNoFinalizer;
import dev.fastsearch.core.StudyText;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.channels.FileChannel;
import java.util.List;

/** Compiled only in the isolated debug reader build. Native bytes never go to SQLite. */
final class AnkiModernDecoder {
    private AnkiModernDecoder(){}
    static List<StudyText.Card> read(FileChannel snapshot)throws IOException{
        AnkiPackageProbe.ModernInput frames=AnkiPackageProbe.readModernFrames(snapshot);
        if(decode(frames.emptyMedia,0).length!=0)throw unsupported();
        byte[] binary=decode(frames.collection,AnkiZstdFrame.MAX);
        return AnkiModernBasicText.read(binary);
    }
    static byte[] decode(byte[] frame,int limit)throws IOException{
        AnkiZstdFrame.Frame approved=AnkiZstdFrame.inspect(frame,limit);
        int declared=approved.declared>=0?(int)approved.declared:16*1024;
        try(ZstdInputStreamNoFinalizer decoded=new ZstdInputStreamNoFinalizer(new ByteArrayInputStream(frame));
            ByteArrayOutputStream output=new ByteArrayOutputStream(declared)){
            decoded.setLongMax(24).setContinuous(false);
            byte[] piece=new byte[8192];int total=0;
            for(;;){
                PreviewText.cancelled();
                int n=decoded.read(piece,0,Math.min(piece.length,limit-total+1));
                if(n<0)break;
                if(n==0||n>limit-total)throw unsupported();
                output.write(piece,0,n);total+=n;
            }
            approved.requireDecodedLength(total,limit);
            return output.toByteArray();
        }
    }
    private static IOException unsupported(){return new IOException("This modern Anki package contains media or exceeds the safe text import limit.");}
}
