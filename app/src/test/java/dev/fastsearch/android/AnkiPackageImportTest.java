package dev.fastsearch.android;

import dev.fastsearch.core.StudyText;

import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

final class AnkiPackageImportTest {
    private static int checks;
    private static final String LEGACY1="collection.anki2",LEGACY2="collection.anki21";
    private static List<StudyText.Card> read(Path path)throws IOException{
        try(FileChannel source=FileChannel.open(path)){return AnkiPackageProbe.importBasicText(source);}
    }
    private static Map<String,byte[]> entries(Path path)throws IOException{
        Map<String,byte[]> rows=new LinkedHashMap<>();
        try(ZipInputStream source=new ZipInputStream(Files.newInputStream(path))){
            for(ZipEntry entry;(entry=source.getNextEntry())!=null;){
                java.io.ByteArrayOutputStream bytes=new java.io.ByteArrayOutputStream();
                byte[] scratch=new byte[8192];
                for(int n;(n=source.read(scratch))>=0;)bytes.write(scratch,0,n);
                rows.put(entry.getName(),bytes.toByteArray());
            }
        }
        return rows;
    }
    private static void repack(Path path,Map<String,byte[]> rows)throws IOException{
        try(ZipOutputStream zip=new ZipOutputStream(Files.newOutputStream(path))){
            for(Map.Entry<String,byte[]> entry:rows.entrySet()){
                zip.putNextEntry(new ZipEntry(entry.getKey()));
                zip.write(entry.getValue());zip.closeEntry();
            }
        }
    }
    private static void require(boolean condition,String label){if(!condition)throw new AssertionError(label);checks++;}
    private static void reject(Path path,String message)throws IOException{
        try{read(path);throw new AssertionError("Accepted "+message);}
        catch(IOException refused){require(refused.getMessage()!=null&&refused.getMessage().contains(message),"Expected refusal "+message);}
    }
    private static boolean has(byte[] file,byte[] sought){
        outer:for(int offset=0;offset+sought.length<=file.length;offset++){
            for(int i=0;i<sought.length;i++)if(file[offset+i]!=sought[i])continue outer;
            return true;
        }
        return false;
    }
    public static void main(String[] args)throws Exception{
        Path folder=Paths.get(args[0]),compat=folder.resolve("official-compat.apkg"),modern=folder.resolve("official-modern.apkg");
        byte[] before=Files.readAllBytes(compat),modernBefore=Files.readAllBytes(modern);
        List<StudyText.Card> expected=Arrays.asList(new StudyText.Card("English prompt","English answer"),new StudyText.Card("বাংলা প্রশ্ন","বাংলা উত্তর"));
        Map<String,byte[]> chosen=entries(compat),newer=entries(modern);
        require(has(chosen.get(LEGACY1),"Please update to the latest Anki version".getBytes("UTF-8")),"real legacy-looking dummy");
        require(has(newer.get(LEGACY1),"Please update to the latest Anki version".getBytes("UTF-8")),"real modern dummy");
        require(read(compat).equals(expected),"only official compatibility real cards");
        require(read(compat).equals(expected),"repeat parse exact");
        char[] xs=new char[3800];
        Arrays.fill(xs,'x');
        for(int size:new int[]{512,1024,4096}){
            List<StudyText.Card> expanded=read(Paths.get(args[1]).resolve("page-"+size+".apkg"));
            require(expanded.size()==74&&expanded.subList(0,2).equals(expected),"multi-page B-tree "+size);
            for(int i=0;i<72;i++){
                StudyText.Card row=expanded.get(i+2);
                require(row.front.equals("ছোট প্রশ্ন "+i)&&row.back.equals("Answer "+new String(xs)),
                        "bounded multi-page overflow row "+i+" of "+size);
            }
        }
        reject(modern,"Modern Anki");
        Path stage=Files.createTempFile("anki-apkg-import", ".apkg");
        try{
            Map<String,byte[]> scratch=new LinkedHashMap<>(chosen);
            scratch.remove("meta");repack(stage,scratch);
            require(read(stage).equals(expected),"historical no-meta ZIP selects real collection.anki21");
            scratch.remove(LEGACY1);scratch.put(LEGACY1,scratch.remove(LEGACY2));repack(stage,scratch);
            require(read(stage).equals(expected),"legacy1 uses same passive schema parser");
            scratch.put(LEGACY1,chosen.get(LEGACY1));repack(stage,scratch);
            reject(stage,"Both front and back");
            scratch=new LinkedHashMap<>(chosen);
            scratch.remove(LEGACY2);repack(stage,scratch);reject(stage,"damaged");
            scratch=new LinkedHashMap<>(chosen);
            scratch.put("meta",new byte[]{8,9});repack(stage,scratch);reject(stage,"unknown version");
            scratch.put("meta",new byte[]{8,3});repack(stage,scratch);reject(stage,"damaged");
            scratch=new LinkedHashMap<>(chosen);
            scratch.put("collection.anki21b",newer.get("collection.anki21b"));repack(stage,scratch);reject(stage,"damaged");
            scratch=new LinkedHashMap<>(chosen);
            scratch.put("media","{\"0\":\"photo.png\"}".getBytes("UTF-8"));repack(stage,scratch);reject(stage,"contains media");
            scratch=new LinkedHashMap<>(chosen);
            scratch.put("0",new byte[]{1,2,3});repack(stage,scratch);reject(stage,"contains media");
            scratch.remove("0");scratch.put("other.dat",new byte[]{1,2,3});repack(stage,scratch);reject(stage,"damaged");
            scratch.remove("other.dat");
            byte[] actual=chosen.get(LEGACY2);
            scratch.put(LEGACY2,Arrays.copyOf(actual,actual.length-1));repack(stage,scratch);reject(stage,"damaged");
            byte[] edited=actual.clone();
            byte[] back="English answer".getBytes("UTF-8"),markup="<b>unsafe!</b>".getBytes("UTF-8");
            require(back.length==markup.length,"fixed width replacement keeps SQLite record offsets");
            int editedCount=0;
            for(int i=0;i+back.length<=edited.length;i++){
                boolean same=true;
                for(int j=0;j<back.length;j++)same&=edited[i+j]==back[j];
                if(same){System.arraycopy(markup,0,edited,i,markup.length);editedCount++;}
            }
            require(editedCount>0,"fixture contains exact ordinary back");
            scratch.put(LEGACY2,edited);repack(stage,scratch);reject(stage,"plain Basic");
            // Repeatable corrupt-page smoke test. Irrelevant bytes (e.g. ignored statistics) may still parse, but can never change accepted output.
            Random random=new Random(918793);
            for(int i=0;i<90;i++){
                edited=actual.clone();int at=random.nextInt(edited.length);
                edited[at]^=(byte)(1+random.nextInt(255));scratch.put(LEGACY2,edited);
                repack(stage,scratch);
                try{
                    List<StudyText.Card> changed=read(stage);
                    // A mutation to a user card can still be valid plain text. Do not assert SQLite-wide integrity.
                    if(changed.size()!=2)throw new AssertionError("Mutated archive changed card population silently");
                }catch(IOException expectedRefusal){/* Safe parser rejection. */}
            }
            checks+=90;
            List<String> interpreted=new ArrayList<>();
            for(StudyText.Card card:read(compat))interpreted.add(card.front);
            require(!interpreted.toString().contains("Please update"),"never imported dummy text");
            Thread.currentThread().interrupt();
            try{read(compat);throw new AssertionError("cancellation ignored");}
            catch(IOException canceled){checks++;}
            finally{Thread.interrupted();}
        }finally{Files.deleteIfExists(stage);}
        require(Arrays.equals(before,Files.readAllBytes(compat))&&Arrays.equals(modernBefore,Files.readAllBytes(modern)),"original fixtures byte-identical");
        System.out.println("PASS "+checks+" Anki import checks using genuine paired exports and adversarial repacks");
    }
}
