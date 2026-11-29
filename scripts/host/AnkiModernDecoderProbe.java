package dev.fastsearch.android;

import dev.fastsearch.core.StudyText;
import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.CRC32;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

final class AnkiModernDecoderProbe {
    private static final String REAL="collection.anki21b",DUMMY="collection.anki2",MEDIA="media";
    static int checks;
    private static void check(boolean condition,String why){if(!condition)throw new AssertionError(why);checks++;}
    private static List<StudyText.Card> read(Path f)throws IOException{
        try(FileChannel p=FileChannel.open(f)){return AnkiModernDecoder.read(p);}
    }
    private static Map<String,byte[]> entries(Path src)throws IOException{
        Map<String,byte[]> found=new LinkedHashMap<>();
        try(ZipInputStream zip=new ZipInputStream(Files.newInputStream(src))){
            for(ZipEntry file;(file=zip.getNextEntry())!=null;){
                java.io.ByteArrayOutputStream out=new java.io.ByteArrayOutputStream();
                byte[] buffer=new byte[8192];
                for(int n;(n=zip.read(buffer))>=0;){if(n==0||out.size()+n>1024*1024)throw new IOException("Fixture byte limit");out.write(buffer,0,n);}
                found.put(file.getName(),out.toByteArray());
            }
        }
        return found;
    }
    private static void repack(Path p,Map<String,byte[]> data,boolean compressedCollection)throws IOException{
        try(ZipOutputStream z=new ZipOutputStream(Files.newOutputStream(p))){
            for(Map.Entry<String,byte[]> row:data.entrySet()){
                byte[] contents=row.getValue();ZipEntry e=new ZipEntry(row.getKey());
                if(!compressedCollection||!row.getKey().equals(REAL)){
                    CRC32 crc=new CRC32();crc.update(contents);e.setMethod(ZipEntry.STORED);
                    e.setSize(contents.length);e.setCompressedSize(contents.length);e.setCrc(crc.getValue());
                }
                z.putNextEntry(e);z.write(contents);z.closeEntry();
            }
        }
    }
    private static void reject(Path p,String label)throws IOException{
        try{read(p);throw new AssertionError(label);}
        catch(IOException expected){checks++;}
    }
    private static byte[] bytes(int... values){byte[] b=new byte[values.length];for(int i=0;i<b.length;i++)b[i]=(byte)values[i];return b;}
    public static void main(String[] args)throws Exception{
        Path assets=Paths.get(args[0]),modern=assets.resolve("official-modern.apkg"),compatible=assets.resolve("official-compat.apkg");
        byte[] original=Files.readAllBytes(modern),old=Files.readAllBytes(compatible);
        List<StudyText.Card> expected=Arrays.asList(new StudyText.Card("English prompt","English answer"),
                new StudyText.Card("বাংলা প্রশ্ন","বাংলা উত্তর"));
        check(read(modern).equals(expected),"official modern envelope, Zstd, passive Basic parser");
        check(read(modern).equals(expected),"repeat exact decoded cards");
        check(StudyText.decode(StudyText.exportTsv(read(modern)),'\t',true).equals(expected),"app-to-isolated-slot encoded text survives same bounded decode");
        try(FileChannel file=FileChannel.open(compatible)){
            check(AnkiPackageProbe.importBasicText(file).equals(expected),"compatible and modern canonical duplicates use the same two exact text pairs");
        }
        reject(compatible,"compatible cannot enter modern decoder");
        try(FileChannel file=FileChannel.open(modern)){
            try{AnkiPackageProbe.importBasicText(file);throw new AssertionError("default app silently imported modern");}
            catch(IOException refused){check(refused.getMessage().contains("Modern Anki packages are not supported"),"default fallback stays gated");}
        }
        Map<String,byte[]> verified=entries(modern);
        byte[] zstd=verified.get(REAL);
        check(AnkiModernDecoder.decode(zstd,16*1024*1024).length>=512,"decodes real compressed bytes to a SQLite snapshot");
        try{AnkiModernDecoder.decode(zstd,128);throw new AssertionError("known compressed output escaped strict stream cap");}
        catch(IOException limited){checks++;}
        check(AnkiModernDecoder.decode(verified.get(MEDIA),0).length==0,"support official zero-byte decoded media map only");
        Path synthetic=Files.createTempFile("anki-modern-owned-", ".apkg");
        try{
            for(String missing:Arrays.asList("meta",REAL,MEDIA)){
                Map<String,byte[]> changed=new LinkedHashMap<>(verified);changed.remove(missing);
                repack(synthetic,changed,false);reject(synthetic,"missing "+missing);
            }
            Map<String,byte[]> changed=new LinkedHashMap<>(verified);changed.put("meta",bytes(8,2));
            repack(synthetic,changed,false);reject(synthetic,"wrong metadata never falls back");
            changed=new LinkedHashMap<>(verified);changed.put("collection.anki21",verified.get(DUMMY));
            repack(synthetic,changed,false);reject(synthetic,"contradictory real member");
            changed=new LinkedHashMap<>(verified);changed.put("collection.anki21b-wal",bytes(0));
            repack(synthetic,changed,false);reject(synthetic,"sidecar blocked");
            changed=new LinkedHashMap<>(verified);changed.put("0",bytes(0));
            repack(synthetic,changed,false);reject(synthetic,"media entry");
            changed=new LinkedHashMap<>(verified);changed.put(MEDIA,bytes(0x28,0xb5,0x2f,0xfd,0x20,1,9,0,0,7));
            repack(synthetic,changed,false);reject(synthetic,"nonempty modern media map");
            changed=new LinkedHashMap<>(verified);changed.put("unknown.bin",bytes(0));
            repack(synthetic,changed,false);reject(synthetic,"unknown member");
            changed=new LinkedHashMap<>(verified);changed.put(REAL,Arrays.copyOf(zstd,zstd.length-1));
            repack(synthetic,changed,false);reject(synthetic,"truncated zstd");
            changed.put(REAL,Arrays.copyOf(zstd,zstd.length+1));repack(synthetic,changed,false);reject(synthetic,"trailing framing");
            repack(synthetic,verified,true);reject(synthetic,"unexpected outer compression");
            changed=new LinkedHashMap<>(verified);changed.put(DUMMY,bytes(1,2,3));
            repack(synthetic,changed,false);check(read(synthetic).equals(expected),"dummy payload is never interpreted");
            repack(synthetic,verified,false);
            byte[] tampered=Files.readAllBytes(synthetic);
            // Alter a tiny synthetic stored local payload byte without updating its checksum.
            for(int i=0;i+8<tampered.length;i++){
                if((tampered[i]&255)==0x28&&(tampered[i+1]&255)==0xb5&&(tampered[i+2]&255)==0x2f&&(tampered[i+3]&255)==0xfd){
                    tampered[i+8]^=1;break;
                }
            }
            Files.write(synthetic,tampered);reject(synthetic,"member CRC mismatch");
        }finally{Files.delete(synthetic);}
        Thread.currentThread().interrupt();
        try{reject(modern,"cancellation");}finally{Thread.interrupted();}
        check(Arrays.equals(original,Files.readAllBytes(modern))&&Arrays.equals(old,Files.readAllBytes(compatible)),"official original archive bytes unchanged");
        System.out.println("PASS "+checks+" current JNI bounded modern-Anki leaf-decoder assertions.");
    }
}
