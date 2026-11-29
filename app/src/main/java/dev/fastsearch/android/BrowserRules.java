package dev.fastsearch.android;

import java.io.UnsupportedEncodingException;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.URLEncoder;
import java.util.Locale;
import java.util.regex.Pattern;

/** No URL fixups that change user intent after the browser's trusted chrome parses it. */
final class BrowserRules {
    private static final String GOOGLE = "https://www.google.com/search?q=";
    private static final int MAX_SEARCH_LENGTH = 2048;
    // A host/IP or a dot within an identifier, even in pasted text, is not sent to Google.
    private static final Pattern EXPLICIT_SCHEME=Pattern.compile("^[A-Za-z][A-Za-z0-9+.-]*://");
    private static final Pattern URL_LIKE_DOT = Pattern.compile("[\\p{L}\\p{N}]\\.[\\p{L}\\p{N}]");
    // These standalone topics and short decimal amounts commonly appear in natural searches.
    private static final Pattern DOTTED_TOPIC = Pattern.compile(
            "(?i)(?<![\\p{L}\\p{N}.])(?:node\\.js|next\\.js|vue\\.js|react\\.js|three\\.js|d3\\.js|asp\\.net|\\.net)(?![\\p{L}\\p{N}.])");
    private static final Pattern SHORT_DECIMAL = Pattern.compile(
            "(?<![\\p{L}\\p{N}.])[0-9]{1,2}\\.[0-9]{1,2}(?![\\p{L}\\p{N}.])");
    private static final Pattern NON_WEB_HOST = Pattern.compile(
            "(?i)\\b(?:localhost|ip6-localhost)(?:\\b|$)");

    private BrowserRules() {}

    static URI submittedAddress(String input){
        if(input==null||input.length()>8192||hasHiddenCharacters(input))return null;
        String address=trimVisibleSpaces(input);
        if(address.isEmpty())return null;
        URI direct=browsingHttps(EXPLICIT_SCHEME.matcher(address).find()?address:"https://"+address);
        if(direct!=null)return direct;
        // A failed URL parse is not a search. Protect malformed, credential-bearing,
        // local and pasted URL/path-like inputs from disclosure to the search provider.
        boolean phrase=address.codePoints().anyMatch(Character::isSpaceChar);
        String addressSignals=phrase?SHORT_DECIMAL.matcher(DOTTED_TOPIC.matcher(address).replaceAll(" ")).replaceAll(" "):address;
        if(address.length()>MAX_SEARCH_LENGTH||address.matches(".*[/:@\\\\%#=\\[\\]<>].*")
                ||URL_LIKE_DOT.matcher(addressSignals).find()||NON_WEB_HOST.matcher(address).find()
                ||(address.startsWith(".")&&!(phrase&&DOTTED_TOPIC.matcher(address).lookingAt()))
                ||address.startsWith("~")
                ||(address.indexOf('?')>=0&&address.indexOf('?')!=address.length()-1)
                ||address.matches("(?i)(?:0x[0-9a-f]+|[0-9]{7,})")
                ||!address.codePoints().anyMatch(Character::isLetterOrDigit))return null;
        try{
            return browsingHttps(GOOGLE+URLEncoder.encode(address,"UTF-8"));
        }catch(UnsupportedEncodingException never){
            throw new AssertionError(never);
        }
    }

    private static String trimVisibleSpaces(String value){
        int first=0,last=value.length();
        while(first<last&&Character.isSpaceChar(value.charAt(first)))first++;
        while(last>first&&Character.isSpaceChar(value.charAt(last-1)))last--;
        return value.substring(first,last);
    }

    private static boolean hasHiddenCharacters(String input){
        for(int i=0;i<input.length();i++){
            int cp=input.codePointAt(i);
            if(Character.isISOControl(cp)||Character.getType(cp)==Character.FORMAT
                    ||Character.getType(cp)==Character.SURROGATE
                    ||Character.getType(cp)==Character.LINE_SEPARATOR
                    ||Character.getType(cp)==Character.PARAGRAPH_SEPARATOR)return true;
            if(Character.isSupplementaryCodePoint(cp))i++;
        }
        return false;
    }

    static boolean typedGoogleSearch(URI uri){
        return googleSearchHost(uri)&&"/search".equals(uri.getRawPath())
                &&uri.getRawQuery()!=null&&uri.getRawQuery().matches("q=[^&]+")&&uri.getRawFragment()==null;
    }

    static boolean googleVerification(URI uri){
        if(!googleSearchHost(uri))return false;
        String path=uri.getRawPath();
        return "/sorry".equals(path)||path.startsWith("/sorry/");
    }

    private static boolean googleSearchHost(URI uri){
        return uri!=null&&"https".equalsIgnoreCase(uri.getScheme())&&uri.getRawUserInfo()==null
                &&(uri.getPort()==-1||uri.getPort()==443)
                &&("www.google.com".equalsIgnoreCase(uri.getHost())||"google.com".equalsIgnoreCase(uri.getHost()));
    }

    static URI https(String address){return publicHttps(address,false);}

    /** Long-pressed page links do not implicitly carry query tokens or fragments to downloads. */
    static URI publicFileLink(String address){
        URI url=https(address);
        return url!=null&&url.getRawQuery()==null&&url.getRawFragment()==null?url:null;
    }

    static URI browsingHttps(String address){return publicHttps(address,true);}

    /** Extra browser ports are allowed as a top-level destination and for its own assets only. */
    static URI browsingRequest(String address,boolean mainFrame,URI currentOrigin){
        URI normal=https(address);
        if(normal!=null)return normal;
        URI candidate=browsingHttps(address);
        if(candidate==null)return null;
        return mainFrame||(currentOrigin!=null&&candidate.getPort()==currentOrigin.getPort()
                &&candidate.getHost().equalsIgnoreCase(currentOrigin.getHost()))?candidate:null;
    }

    private static URI publicHttps(String address,boolean allowBrowserPort){
        if(address==null||address.length()==0||address.length()>8192||hasHiddenCharacters(address))return null;
        for(int i=0;i<address.length();i++){
            char c=address.charAt(i);
            if(c=='\\'||Character.isWhitespace(c)||Character.isSpaceChar(c))return null;
        }
        try{
            URI uri=new URI(address);
            String host=uri.getHost(), authority=uri.getRawAuthority();
            if(!"https".equalsIgnoreCase(uri.getScheme())||uri.isOpaque()||host==null
                    ||uri.getRawUserInfo()!=null||authority==null||host.length()>253)return null;
            int port=uri.getPort();
            if(port!=-1&&port!=443&&(!allowBrowserPort||port<1024||port>65535))return null;
            String expected=port==-1?host:host+":"+port;
            if(!authority.equalsIgnoreCase(expected))return null;
            String h=host.toLowerCase(Locale.ROOT);
            int dot=h.lastIndexOf('.');
            if(dot<=0||dot==h.length()-1)return null;
            String tld=h.substring(dot+1);
            // This surface takes ordinary public hostnames, not IP literals, integer or hex IPs,
            // single-label/private suffixes, or local service URLs. Not a DNS security boundary.
            if(tld.length()<2||!(tld.matches("[a-z]+")||tld.matches("xn--[a-z0-9-]+"))
                    ||tld.matches("local|localhost|internal|home|lan|invalid|test|example|onion"))return null;
            return uri;
        }catch(URISyntaxException error){return null;}
    }

    static String safeName(String suggested,String token){
        if(token==null||!token.matches("[a-f0-9]{12}"))throw new IllegalArgumentException("Invalid name token");
        if(suggested==null)suggested="";
        // Remove separators, escapes, directional markers, controls and dot-only names.
        String filtered=suggested.length()>512?"":suggested.replaceAll("[^A-Za-z0-9._ -]","_")
                .replaceAll("^[ ._-]+|[ .]+$","");
        if(filtered.isEmpty())filtered="download";
        int dot=filtered.lastIndexOf('.');
        String ext=dot>0?filtered.substring(dot):"";
        if(!ext.matches("\\.[A-Za-z0-9]{1,12}"))ext="";
        String stem=ext.isEmpty()?filtered:filtered.substring(0,filtered.length()-ext.length());
        stem=stem.substring(0,Math.min(90,stem.length())).replaceAll("[ .]+$","");
        return (stem.isEmpty()?"download":stem)+"-"+token+ext;
    }
}
