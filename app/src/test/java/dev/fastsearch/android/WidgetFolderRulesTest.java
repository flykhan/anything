package dev.fastsearch.android;

public final class WidgetFolderRulesTest {
    public static void main(String[] args){
        String root="/storage/emulated/0";
        for(String valid:new String[]{root,root+"/Download",root+"/Pictures/Trips",root+"/বাংলা",root+"/DCIM/Android"})
            check(WidgetFolderRules.allowed(root,valid),valid);
        for(String bad:new String[]{null,"/","/data/media/0","/data/data","/sdcard/Download","/storage/emulated/01",
                "/storage/emulated/10",root+"/Android",root+"/android/data",root+"/a/../b",root+"/.hidden",
                root+"/a/.t",root+"/a//b",root+"/Download/",root+"/a\0b",root+"/a/./b"})
            check(!WidgetFolderRules.allowed(root,bad),bad);
        System.out.println("PASS 21 widget folder policy assertions");
    }
    private static void check(boolean value,String label){
        if(!value)throw new AssertionError(label);
    }
}
