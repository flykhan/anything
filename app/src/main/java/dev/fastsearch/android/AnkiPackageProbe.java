package dev.fastsearch.android;

import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.zip.CRC32;

/** Bounded package envelope selection. Never opens SQLite or authorizes Study writes. */
final class AnkiPackageProbe {
    static final long MAX_PACKAGE=32L*1024*1024, MAX_LEGACY_DB=16L*1024*1024;
    private static final String META="meta", LEGACY1="collection.anki2", LEGACY2="collection.anki21", MODERN="collection.anki21b";
    private static final byte[] SQLITE="SQLite format 3\0".getBytes(StandardCharsets.US_ASCII);
    enum Variant { LEGACY1, LEGACY2, MODERN_UNSUPPORTED }
    static final class Result {
        final Variant variant;
        final boolean mediaPresent;
        final long dbBytes;
        final int checkedPageSize;
        final String message;
        private Result(Variant variant,boolean mediaPresent,long dbBytes,int checkedPageSize,String message){
            this.variant=variant;this.mediaPresent=mediaPresent;this.dbBytes=dbBytes;
            this.checkedPageSize=checkedPageSize;this.message=message;
        }
    }
    private AnkiPackageProbe(){}
    private static final class Selection {
        final Variant variant;
        final boolean mediaPresent;
        final ZipDirectory.Entry collection;
        final boolean otherEntries;
        final ZipDirectory.Entry mediaMap;
        final int declared;
        Selection(Variant variant,boolean mediaPresent,ZipDirectory.Entry collection,boolean otherEntries,ZipDirectory.Entry mediaMap,int declared){
            this.variant=variant;this.mediaPresent=mediaPresent;this.collection=collection;this.otherEntries=otherEntries;this.mediaMap=mediaMap;this.declared=declared;
        }
    }
    /** Input must be a private immutable snapshot or a pinned, regular source its caller rechecks. */
    private static Selection select(FileChannel file)throws IOException{
        PreviewText.cancelled();
        if(file.size()>MAX_PACKAGE)throw new IOException("Anki packages over 32 MiB are outside this inspection limit.");
        ZipDirectory.Listing listing=ZipDirectory.readForIntegrity(file);
        if(listing.truncated)throw new IOException("This Anki package contains more entries than the safe inspection limit.");
        Map<String,ZipDirectory.Entry> entries=new HashMap<>();
        boolean hasMedia=false,otherEntries=false;
        for(ZipDirectory.Entry entry:listing.entries){
            PreviewText.cancelled();
            String name=entry.rawName;
            if(name==null||name.length()>128||!name.matches("[A-Za-z0-9_.-]+")||name.equals(".")||name.equals("..")
                    ||entry.directory||entry.encrypted||entry.special||entries.put(name,entry)!=null)
                throw invalid();
            String lower=name.toLowerCase(Locale.ROOT);
            if(!name.equals(lower)&&(lower.equals(META)||lower.equals(LEGACY1)||lower.equals(LEGACY2)||lower.equals(MODERN)||lower.equals("media")))
                throw invalid();
            if(lower.matches("collection\\.anki.*[-.](?:wal|shm|journal)")||lower.endsWith(".colpkg"))throw invalid();
            boolean numbered=name.matches("[0-9]{1,10}");
            hasMedia|=numbered;
            otherEntries|=!(numbered||name.equals(META)||name.equals(LEGACY1)||name.equals(LEGACY2)||name.equals(MODERN)||name.equals("media"));
        }
        ZipDirectory.Entry modern=entries.get(MODERN);
        ZipDirectory.Entry meta=entries.get(META);
        int declared=0;
        if(meta!=null){
            if(meta.size!=2)throw unknown();
            byte[] header=verified(file,meta,2,2);
            if(header[0]!=8||header[1]<1||header[1]>3)throw unknown();
            declared=header[1];
        }
        boolean newerLegacy=entries.containsKey(LEGACY2);
        // Modern evidence blocks fallbacks even if the compatibility placeholder is valid SQLite.
        if(modern!=null||declared==3){
            if(modern==null||newerLegacy||declared!=0&&declared!=3)throw invalid();
            return new Selection(Variant.MODERN_UNSUPPORTED,hasMedia,modern,otherEntries,entries.get("media"),declared);
        }
        if(declared==1&&newerLegacy)throw invalid();
        Variant version=declared==2||newerLegacy?Variant.LEGACY2:Variant.LEGACY1;
        ZipDirectory.Entry collection=entries.get(version==Variant.LEGACY2?LEGACY2:LEGACY1);
        if(collection==null)throw invalid();
        if(collection.size>MAX_LEGACY_DB)throw new IOException("The Anki database exceeds the 16 MiB inspection limit.");
        if(collection.size<512)throw invalid();
        return new Selection(version,hasMedia,collection,otherEntries,entries.get("media"),declared);
    }
    static Result inspect(FileChannel file)throws IOException{
        Selection chosen=select(file);
        ZipDirectory.Entry entry=chosen.collection;
        if(chosen.variant==Variant.MODERN_UNSUPPORTED)return unsupportedModern(chosen.mediaPresent,entry.size);
        byte[] header=verified(file,entry,MAX_LEGACY_DB,101);
        int pageSize=validLegacyHeader(header,entry.size);
        return new Result(chosen.variant,chosen.mediaPresent,entry.size,pageSize,
                "Legacy Anki package recognized. ZIP data and the SQLite header were checked; "
                +"notes and database schema were not opened. Import is unavailable. "
                +"Plain-text imports do not preserve templates, media, scheduling history or sync.");
    }
    static boolean isModern(FileChannel snapshot)throws IOException{
        return select(snapshot).variant==Variant.MODERN_UNSUPPORTED;
    }
    static final class ModernInput{
        final byte[] collection,emptyMedia;
        private ModernInput(byte[] collection,byte[] emptyMedia){this.collection=collection;this.emptyMedia=emptyMedia;}
    }
    /** Used only by the optional isolated debug reader, after pinning the unopened APKG. */
    static ModernInput readModernFrames(FileChannel snapshot)throws IOException{
        Selection chosen=select(snapshot);
        if(chosen.variant!=Variant.MODERN_UNSUPPORTED||chosen.declared!=3||chosen.otherEntries
                ||chosen.mediaPresent||chosen.mediaMap==null)throw invalid();
        ZipDirectory.Entry member=chosen.collection,media=chosen.mediaMap;
        if(member.size<9||member.size>MAX_LEGACY_DB||media.size<9||media.size>1024
                ||member.method!=0||media.method!=0)throw invalid();
        byte[] mediaFrame=verified(snapshot,media,1024,(int)media.size);
        byte[] collection=verified(snapshot,member,MAX_LEGACY_DB,(int)member.size);
        return new ModernInput(collection,mediaFrame);
    }
    static java.util.List<dev.fastsearch.core.StudyText.Card> importBasicText(FileChannel snapshot)throws IOException{
        Selection chosen=select(snapshot);
        if(chosen.variant==Variant.MODERN_UNSUPPORTED)
            throw new IOException("Modern Anki packages are not supported here. In Anki, export with Support older Anki versions enabled, or choose Anki text export.");
        if(chosen.otherEntries)throw invalid();
        boolean media=chosen.mediaPresent;
        if(!media&&chosen.mediaMap!=null){
            media=chosen.mediaMap.size!=2;
            if(!media){
                byte[] map=verified(snapshot,chosen.mediaMap,2,2);
                media=map[0]!='{'||map[1]!='}';
            }
        }
        if(media)throw new IOException("This Anki package contains media. Export Basic text cards without media, or keep the complete package in Anki.");
        ZipDirectory.Entry entry=chosen.collection;
        byte[] data=verified(snapshot,entry,MAX_LEGACY_DB,(int)entry.size);
        int pageSize=validLegacyHeader(data,entry.size);
        return AnkiLegacyText.read(data,pageSize);
    }
    private static Result unsupportedModern(boolean media,long bytes){
        return new Result(Variant.MODERN_UNSUPPORTED,media,bytes,0,
                "This package uses the modern Anki format. It is not supported. Any legacy placeholder was ignored. "
                +"Export two columns as UTF-8 CSV/TSV for a plain-text Study import, or use Anki to keep the complete deck.");
    }
    private static byte[] verified(FileChannel file,ZipDirectory.Entry entry,long max,int keep)throws IOException{
        if(entry.size<keep||entry.size>max||entry.compressedSize>max+65536||entry.crc<0)throw invalid();
        verifyLocalName(file,entry);
        byte[] first=new byte[keep],buffer=new byte[8192];
        CRC32 crc=new CRC32();
        long total=0;
        try(InputStream stream=ZipDirectory.open(file,entry)){
            for(;;){
                PreviewText.cancelled();
                int n=stream.read(buffer,0,(int)Math.min(buffer.length,entry.size-total+1));
                if(n<0)break;
                if(n==0||n>entry.size-total)throw invalid();
                if(total<keep)System.arraycopy(buffer,0,first,(int)total,(int)Math.min(n,keep-total));
                crc.update(buffer,0,n);total+=n;
            }
        }
        if(total!=entry.size||crc.getValue()!=entry.crc)throw invalid();
        return first;
    }
    private static void verifyLocalName(FileChannel file,ZipDirectory.Entry entry)throws IOException{
        long start=entry.offset;
        if(start<0||start>entry.boundary-30)throw invalid();
        ByteBuffer header=ByteBuffer.allocate(30).order(ByteOrder.LITTLE_ENDIAN);
        fill(file,start,header);
        if(header.getInt(0)!=0x04034b50)throw invalid();
        byte[] expected=entry.rawName.getBytes(StandardCharsets.US_ASCII);
        int count=header.getShort(26)&65535;
        if(count!=expected.length||start+30+count>entry.boundary)throw invalid();
        ByteBuffer data=ByteBuffer.allocate(count);
        fill(file,start+30,data);
        for(int i=0;i<count;i++)if(data.get(i)!=expected[i])throw invalid();
    }
    private static void fill(FileChannel file,long at,ByteBuffer data)throws IOException{
        while(data.hasRemaining()){
            PreviewText.cancelled();
            if(file.read(data,at+data.position())<=0)throw invalid();
        }
    }
    private static int validLegacyHeader(byte[] header,long bytes)throws IOException{
        for(int i=0;i<SQLITE.length;i++)if(header[i]!=SQLITE[i])throw invalid();
        ByteBuffer b=ByteBuffer.wrap(header).order(ByteOrder.BIG_ENDIAN);
        int page=b.getShort(16)&65535;
        if(page==1)page=65536;
        if(page<512||page>65536||(page&(page-1))!=0||bytes%page!=0)throw invalid();
        // Refuse WAL-dependent copies; don't try to recover or open sidecars.
        if(header[18]!=1||header[19]!=1||header[21]!=64||header[22]!=32||header[23]!=32
                ||page-(header[20]&255)<480||b.getInt(24)!=b.getInt(92))throw invalid();
        if(Integer.toUnsignedLong(b.getInt(28))!=bytes/page||b.getInt(44)<1||b.getInt(44)>4
                ||b.getInt(56)<1||b.getInt(56)>3||header[100]!=5&&header[100]!=13)throw invalid();
        for(int i=72;i<92;i++)if(header[i]!=0)throw invalid();
        return page;
    }
    private static IOException invalid(){return new IOException("This Anki package is damaged or outside the supported inspection format.");}
    private static IOException unknown(){return new IOException("This Anki package has an unknown version. No legacy fallback was opened.");}
}
