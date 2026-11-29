package dev.fastsearch.android;

public final class StudyVoiceDraftTest {
    private static int count;
    public static void main(String[] ignored){
        check("draft".equals(new StudyVoiceDraft("").append(""," draft ",40)),"empty side can receive reviewed text");
        check("typed\nreviewed".equals(new StudyVoiceDraft("typed").append("typed","reviewed",40)),"never replaces existing text");
        check("typed\nreviewed".equals(new StudyVoiceDraft("typed\n").append("typed\n","reviewed",40)),"no redundant separator");
        check("টেক্সট\nবাংলা".equals(new StudyVoiceDraft("টেক্সট").append("টেক্সট","বাংলা",40)),"preserves Bengali");
        check(new StudyVoiceDraft("typed").append("new edit","old draft",40)==null,"stale typed snapshot rejects");
        check(new StudyVoiceDraft("typed").append("typed","reviewed",13)==null,"no truncation to fit");
        check(new StudyVoiceDraft("typed").append("typed","reviewed",14).length()==14,"exact capacity boundary");
        check(new StudyVoiceDraft("").append("","\n\t",40)==null,"no blank draft");
        check(new StudyVoiceDraft("").append("","x\u0001y",40)==null,"no control characters passed to editor");
        check(new StudyVoiceDraft("").append("","x\ud800",40)==null,"no invalid UTF-16");
        check(new StudyVoiceDraft("").append("",new String(new char[601]),4096)==null,"enforces review draft cap at Apply");
        System.out.println("PASS "+count+" Study voice editor handoff assertions");
    }
    private static void check(boolean ok,String label){if(!ok)throw new AssertionError(label);count++;}
}
