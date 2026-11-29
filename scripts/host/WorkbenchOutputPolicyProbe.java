package dev.fastsearch.android;

final class WorkbenchOutputPolicyProbe {
    private static int assertions;
    public static void main(String[] args) {
        check(!WorkbenchOutputPolicy.copyable(null)&&!WorkbenchOutputPolicy.copyable(""),"no placeholder/empty result");
        String text="output\nবাংলা\t ";
        check(text.equals(WorkbenchOutputPolicy.copySnapshot(true,true,true,text)),"exact displayed text, including Unicode and whitespace");
        check(WorkbenchOutputPolicy.copySnapshot(false,true,true,text)==null,"background cannot write clipboard");
        check(WorkbenchOutputPolicy.copySnapshot(true,false,true,text)==null,"no clipboard under approval/unfocused window");
        check(WorkbenchOutputPolicy.copySnapshot(true,true,false,text)==null,"hidden transcript cannot be copied");
        check(WorkbenchOutputPolicy.copySnapshot(true,true,true,"x".repeat(65536))!=null,"exact bounded clipboard cap");
        check(WorkbenchOutputPolicy.copySnapshot(true,true,true,"x".repeat(65537))==null,"oversized text cannot be copied");
        check(!WorkbenchOutputPolicy.replaceTranscript(4,4,false),"unchanged output does not reset the text widget");
        check(!WorkbenchOutputPolicy.replaceTranscript(4,5,true),"selection survives queued live output");
        check(WorkbenchOutputPolicy.replaceTranscript(4,5,false),"pending output appears after selection ends");
        check(WorkbenchOutputPolicy.nearEnd(300,280,0,34),"follow small output");
        check(!WorkbenchOutputPolicy.nearEnd(1000,400,20,34),"do not snap reader away from previous output");
        check(WorkbenchOutputPolicy.nearEnd(1000,400,580,34),"follow while near end");
        System.out.println("PASS "+assertions+" terminal output navigation, selection and copy bounds.");
    }
    private static void check(boolean ok,String what){if(!ok)throw new AssertionError(what);assertions++;}
}
