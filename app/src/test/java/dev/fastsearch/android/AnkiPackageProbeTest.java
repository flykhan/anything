package dev.fastsearch.android;

import java.io.IOException;
import java.nio.*;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardOpenOption;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.zip.CRC32;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

final class AnkiPackageProbeTest {
    private static final String A="collection.anki2", B="collection.anki21", C="collection.anki21b";
    private static int count;
    private static void yes(boolean test,String name){count++;if(!test)throw new AssertionError(name);}
    private static byte[] header(){
        ByteBuffer b=ByteBuffer.allocate(512).order(ByteOrder.BIG_ENDIAN);
        b.put("SQLite format 3\0".getBytes(StandardCharsets.US_ASCII));
        b.putShort(16,(short)512);b.put(18,(byte)1);b.put(19,(byte)1);
        b.put(21,(byte)64);b.put(22,(byte)32);b.put(23,(byte)32);
        b.putInt(24,8);b.putInt(28,1);b.putInt(44,4);b.putInt(56,1);b.putInt(92,8);b.put(100,(byte)13);
        return b.array();
    }
    private static Map<String,byte[]> pack(Object... values){
        Map<String,byte[]> entries=new LinkedHashMap<>();
        for(int i=0;i<values.length;i+=2)entries.put((String)values[i],(byte[])values[i+1]);
        return entries;
    }
    private static Path zip(Map<String,byte[]> source)throws IOException{
        Path file=Files.createTempFile("anki-diagnostic-", ".apkg");
        try(ZipOutputStream output=new ZipOutputStream(Files.newOutputStream(file))){
            for(Map.Entry<String,byte[]> entry:source.entrySet()){
                ZipEntry z=new ZipEntry(entry.getKey());byte[] b=entry.getValue();
                if(b.length<4096){CRC32 c=new CRC32();c.update(b);z.setMethod(ZipEntry.STORED);z.setSize(b.length);z.setCrc(c.getValue());}
                output.putNextEntry(z);output.write(b);output.closeEntry();
            }
        }
        return file;
    }
    private static AnkiPackageProbe.Result inspect(Map<String,byte[]> data)throws IOException{
        Path p=zip(data);try{return inspect(p);}finally{Files.delete(p);}
    }
    private static AnkiPackageProbe.Result inspect(Path p)throws IOException{
        try(FileChannel channel=FileChannel.open(p,StandardOpenOption.READ)){return AnkiPackageProbe.inspect(channel);}
    }
    private static void rejects(Map<String,byte[]> data,String label)throws IOException{
        try{inspect(data);throw new AssertionError("Accepted "+label);}catch(IOException expected){count++;}
    }
    private static byte[] version(int n){return new byte[]{8,(byte)n};}
    public static void main(String[] args)throws Exception{
        byte[] dummy={99};byte[] good=header();
        AnkiPackageProbe.Result old=inspect(pack(A,good));
        yes(old.variant==AnkiPackageProbe.Variant.LEGACY1&&!old.mediaPresent&&old.dbBytes==512&&old.checkedPageSize==512,"legacy 1");
        yes(old.message.contains("Import is unavailable")&&old.message.contains("templates")&&old.message.contains("scheduling"),"no import promise or hidden loss");
        yes(inspect(pack("meta",version(1),A,good)).variant==AnkiPackageProbe.Variant.LEGACY1,"metadata legacy 1");
        AnkiPackageProbe.Result l2=inspect(pack("meta",version(2),A,dummy,B,good,"media",new byte[0],"0",dummy));
        yes(l2.variant==AnkiPackageProbe.Variant.LEGACY2&&l2.mediaPresent,"metadata legacy 2 never reads dummy");
        yes(inspect(pack(A,dummy,B,good)).variant==AnkiPackageProbe.Variant.LEGACY2,"official no-metadata legacy 2");
        yes(inspect(pack(A,good,"media",new byte[]{123,125})).mediaPresent==false,"empty conventional media map not claimed as attached media");
        AnkiPackageProbe.Result m=inspect(pack(A,good,C,dummy));
        yes(m.variant==AnkiPackageProbe.Variant.MODERN_UNSUPPORTED&&m.checkedPageSize==0&&m.message.contains("placeholder"),"modern member always overrides legacy");
        rejects(pack("meta",version(3),A,good),"missing declared modern collection never falls back");
        rejects(pack("meta",version(1),A,good,C,dummy),"conflicting metadata never falls back");
        rejects(pack("meta",version(2),A,good),"missing declared newer collection");
        rejects(pack("meta",version(1),A,good,B,good),"conflicting legacy designation");
        rejects(pack("meta",version(9),A,good),"unknown metadata not ignored");
        rejects(pack("meta",new byte[]{8,1,16,0},A,good),"extended metadata unsupported, not guessed");
        rejects(pack(A,good,"../"+C,dummy),"nested traversal marker");
        rejects(pack(A,good,"Collection.Anki21b",dummy),"case-spoofed modern marker");
        rejects(pack(A,good,"collection.anki2-wal",dummy),"unexpected WAL member");
        rejects(pack(A,new byte[512]),"SQLite header missing");
        byte[] wal=header();wal[18]=2;wal[19]=2;rejects(pack(A,wal),"WAL-dependent header");
        byte[] stale=header();stale[95]=9;rejects(pack(A,stale),"unreliable SQLite header");
        byte[] badPages=header();badPages[31]=2;rejects(pack(A,badPages),"SQLite page count mismatch");
        byte[] badType=header();badType[100]=10;rejects(pack(A,badType),"invalid first-page B-tree class");
        rejects(pack(A,new byte[16*1024*1024+1]),"high-expansion oversized DB");
        Path staged=zip(pack(A,good));
        try{
            byte[] corruption=Files.readAllBytes(staged);
            int nameByte=30;
            corruption[nameByte]='C';Files.write(staged,corruption);
            try{inspect(staged);throw new AssertionError("local name mismatch accepted");}catch(IOException expected){count++;}
            corruption[nameByte]='c';corruption[30+A.length()+200]=5;Files.write(staged,corruption);
            try{inspect(staged);throw new AssertionError("bad CRC accepted");}catch(IOException expected){count++;}
            Thread.currentThread().interrupt();
            try{inspect(staged);throw new AssertionError("worker cancellation ignored");}catch(IOException expected){count++;}
            finally{Thread.interrupted();}
        }finally{Files.delete(staged);}
        if(args.length==1){
            AnkiPackageProbe.Result actual=inspect(Paths.get(args[0]));
            yes(actual.variant==AnkiPackageProbe.Variant.LEGACY2&&actual.checkedPageSize>=512&&actual.dbBytes>2048,"real host SQLite database package");
        }
        System.out.println("PASS "+count+" Anki package diagnostic assertions");
    }
}
