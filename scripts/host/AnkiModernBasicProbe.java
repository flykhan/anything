package dev.fastsearch.android;

import dev.fastsearch.core.StudyText;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.List;
import java.util.Random;

final class AnkiModernBasicProbe {
    private static int checks;
    static void check(boolean actual,String label){if(!actual)throw new AssertionError(label);checks++;}
    static void reject(byte[] bytes,String reason){
        try{AnkiModernBasicText.read(bytes);throw new AssertionError("Accepted "+reason);}
        catch(IOException expected){check(expected.getMessage()!=null&&expected.getMessage().contains(reason),"Expected "+reason+", got "+expected);}
    }
    public static void main(String[] args)throws Exception{
        Path temp=Paths.get(args[0]),original=temp.resolve("pinned-modern.sqlite");
        byte[] exact=Files.readAllBytes(original);
        List<StudyText.Card> expected=Arrays.asList(
                new StudyText.Card("English prompt","English answer"),
                new StudyText.Card("বাংলা প্রশ্ন","বাংলা উত্তর"));
        check(AnkiModernBasicText.read(exact).equals(expected),"passive genuine schema-18 export fields");
        check(AnkiModernBasicText.read(exact).equals(expected),"repeat exact content");
        int[] small=AnkiModernBasicText.stats(exact);
        check(small[0]==2,"schema-18 paired fixture count");
        int[] big=AnkiModernBasicText.stats(Files.readAllBytes(temp.resolve("stress.sqlite")));
        check(big[0]==98&&big[1]>1&&big[2]>0,"interior WITHOUT ROWID + overflow actually traversed: "+Arrays.toString(big));
        for(String name:new String[]{"field-order","duplicate-card","template-format","template-duplicate","template-wire","non-basic-type","markup","unknown-table"}){
            String reason;
            switch(name){
                case "field-order":reason="Front and Back";break;
                case "duplicate-card":reason="duplicate";break;
                case "template-format":reason="template layout";break;
                case "template-duplicate":reason="duplicate protobuf";break;
                case "template-wire":reason="protobuf wire mismatch";break;
                case "non-basic-type":reason="not a normal Basic";break;
                case "markup":reason="non-plain text";break;
                default:reason="unrecognized schema root";break;
            }
            reject(Files.readAllBytes(temp.resolve(name+".sqlite")),reason);
        }
        reject(Arrays.copyOf(exact,exact.length-1),"SQLite layout");
        byte[] journal=exact.clone();journal[18]=1;reject(journal,"SQLite layout");
        byte[] tooLarge=new byte[16*1024*1024+1];reject(tooLarge,"database size");
        byte[] wrongHeader=exact.clone();wrongHeader[100]=2;reject(wrongHeader,"incorrect B-tree page type");
        Random random=new Random(0x7a3344);
        for(int i=0;i<120;i++){
            byte[] altered=exact.clone();altered[random.nextInt(altered.length)]^=(byte)(1+random.nextInt(255));
            try{
                if(AnkiModernBasicText.read(altered).size()!=2)throw new AssertionError("Invalid partition accepted");
            }catch(IOException plausibleSafelyRefused){/* An unread field can change while card extraction stays valid. */}
            checks++;
        }
        Thread.currentThread().interrupt();
        try{reject(exact,"canceled");}finally{Thread.interrupted();}
        check(Arrays.equals(exact,Files.readAllBytes(original)),"test reference bytes unchanged");
        System.out.println("PASS "+checks+" passive modern Anki assertions; "+big[1]+" interior index pages and "+big[2]+" overflow pages verified.");
    }
}
