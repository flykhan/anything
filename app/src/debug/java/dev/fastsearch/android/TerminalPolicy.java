package dev.fastsearch.android;

import java.util.LinkedHashMap;
import java.util.Map;
import java.io.File;
import java.util.function.Predicate;

/** Debug console boundary. Root uses only fixed, foreground diagnostics. */
final class TerminalPolicy {
    static final int MAX_COMMAND=4096,MAX_OUTPUT=48_000;
    private static final Map<String,String> ROOT_DIAGNOSTICS=new LinkedHashMap<>();
    static{
        ROOT_DIAGNOSTICS.put("id","/system/bin/id -u");
        ROOT_DIAGNOSTICS.put("pwd","pwd");
        ROOT_DIAGNOSTICS.put("df","/system/bin/df -h /system /data");
        ROOT_DIAGNOSTICS.put("system dirs","/system/bin/ls -ld /system /vendor /data");
        ROOT_DIAGNOSTICS.put("android version","/system/bin/getprop ro.build.version.release");
        ROOT_DIAGNOSTICS.put("exit","exit");
    }
    static String rootActions(){return String.join(", ",ROOT_DIAGNOSTICS.keySet());}
    static String command(String typed,boolean root){
        if(typed==null||typed.trim().isEmpty()||typed.length()>MAX_COMMAND)return null;
        for(int i=0;i<typed.length();i++){
            char c=typed.charAt(i);
            if(c=='\r'||c=='\n'||c=='\0'||c==127||(c<32&&c!='\t'))return null;
        }
        return root?ROOT_DIAGNOSTICS.get(typed.trim()):typed;
    }
    static String[] launcher(boolean root,String candidate,Predicate<String> executable){
        if(!root)return new String[]{"/system/bin/sh"};
        if(candidate==null||!new File(candidate).isAbsolute()||!executable.test(candidate))return null;
        return new String[]{candidate,"-c","exec /system/bin/sh"};
    }
    static String handshake(String challenge){
        // Challenge is generated internally from ASCII hex; command/input never supplies it.
        if(challenge==null||!challenge.matches("[a-f0-9]{32}"))throw new IllegalArgumentException("Invalid challenge");
        return "printf 'ANY_UID_"+challenge+"_%s\\n' \"$(/system/bin/id -u)\"\n";
    }
    static boolean lineMatches(String line,String challenge,int uid){
        return uid>=0&&("ANY_UID_"+challenge+"_"+uid).equals(line);
    }
    private TerminalPolicy(){}
}
