package dev.fastsearch.android;

import dev.fastsearch.core.StudyCardFilter;
import java.util.Locale;

public final class StudyPdfUsabilityProbe {
    private static int checked;
    private static void check(boolean test,String expected){if(!test)throw new AssertionError(expected);checked++;}
    public static void main(String... args)throws Exception{
        Locale original=Locale.getDefault();
        try{
            Locale.setDefault(new Locale("tr","TR"));
            check(StudyCardFilter.of(" find ").matches("FIND ME",""),"literal search does not depend on device locale");
            check(StudyCardFilter.of("CaFé").matches("none","Cafe\u0301 au lait"),"case folding and Unicode equivalence on the back");
            check(StudyCardFilter.of("বাংলা").matches("বাংলা ভাষা","দুই"),"Bengali text");
            check(StudyCardFilter.of("😀").matches("Arabic","مرحبا 😀"),"supplementary character");
            check(!StudyCardFilter.of("%").matches("plain","word"),"percent not a wildcard");
            check(StudyCardFilter.of("%_").matches("literal %_ fragment",null),"wildcard form treated as a literal");
            check(!StudyCardFilter.of("first second").matches("first","second"),"no accidental match across the two faces");
            check(StudyCardFilter.of(null).isEmpty()&&StudyCardFilter.of("   ").isEmpty(),"empty filter lists all cards");
            String over=new String(new char[121]).replace('\0','a');
            try{StudyCardFilter.of(over);throw new AssertionError("unbounded literal accepted");}
            catch(IllegalArgumentException expected){checked++;}
        }finally{Locale.setDefault(original);}
        PdfWordRange single=PdfWordRange.of(2,2,10),range=PdfWordRange.of(2,4,10);
        check(single.copyTitle().equals("Converted PDF - page 2.docx"),"preserve default when only a provider URI is known");
        check(range.copyTitle("Catalog.PDF").equals("Catalog - pages 2-4.docx"),"meaningful named output and range");
        check(range.copyTitle("বাংলা প্রতিবেদন.pdf").equals("বাংলা প্রতিবেদন - pages 2-4.docx"),"preserve meaningful Unicode");
        check(single.copyTitle("..//a:\\b\u0000\u202E  c?*.pdf").equals("a b c - page 2.docx"),"no slashes, controls, spoofing markers, or document-name delimiters");
        check(single.copyTitle("...pdf").equals("Converted PDF - page 2.docx"),"fallback for empty sanitized stems");
        String oversized=new String(new char[63]).replace('\0','q')+"😀.pdf";
        check(single.copyTitle(oversized).equals(oversized.substring(0,63)+" - page 2.docx"),"do not split a surrogate pair at filename limit");
        System.out.println("PASS "+checked+" usability assertions for local Study search and safe suggested document names.");
    }
}
