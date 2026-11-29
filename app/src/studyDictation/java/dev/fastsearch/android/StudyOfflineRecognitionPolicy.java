package dev.fastsearch.android;

import java.util.List;
import java.util.Locale;

final class StudyOfflineRecognitionPolicy {
    private StudyOfflineRecognitionPolicy(){}

    static String tag(Locale locale){
        if(locale==null||locale.getLanguage().isEmpty()||"und".equals(locale.getLanguage())
                ||locale.hasExtensions()||!locale.getVariant().isEmpty())return null;
        return locale.toLanguageTag();
    }

    static boolean installed(String wanted,List<String> locals,List<String> online){
        // An Android-only recognizer is expected to report no online languages. Fail closed on
        // contradictory or missing metadata; supported-but-not-downloaded is not installed.
        if(wanted==null||locals==null||online==null||!online.isEmpty()||locals.size()>256)return false;
        for(String raw:locals){
            if(raw==null||raw.length()>64)continue;
            try{
                String installed=tag(new Locale.Builder().setLanguageTag(raw).build());
                if(wanted.equals(installed))return true;
            }catch(java.util.IllformedLocaleException badTag){}
        }
        return false;
    }

    static String reviewText(String candidate){
        if(candidate==null||candidate.length()>600)return null;
        String draft=candidate.trim();
        if(draft.isEmpty())return null;
        for(int i=0;i<draft.length();){
            int code=draft.codePointAt(i);
            if(Character.isISOControl(code)&&code!='\n'&&code!='\t')return null;
            if(code>=0xD800&&code<=0xDFFF)return null;
            i+=Character.charCount(code);
        }
        return draft;
    }
}
