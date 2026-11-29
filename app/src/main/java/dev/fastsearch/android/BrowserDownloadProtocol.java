package dev.fastsearch.android;

import java.io.ByteArrayOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.RandomAccessFile;
import java.net.InetAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Strict fixed-length subset of HTTP/1.1 for one anonymous download, not a general browser. */
final class BrowserDownloadProtocol {
    static final long MAX_BYTES=128L*1024*1024;
    static final int RESUME_OVERLAP=64*1024;
    private static final Pattern RANGE=Pattern.compile("bytes ([0-9]{1,12})-([0-9]{1,12})/([0-9]{1,12})");
    private static final Pattern STATUS=Pattern.compile("HTTP/1\\.[01] ([1-5][0-9]{2})(?: [ -~]*)?");
    private BrowserDownloadProtocol(){}

    static URI direct(String raw){
        URI uri=BrowserRules.https(raw);
        return uri!=null&&uri.getRawQuery()==null&&uri.getRawFragment()==null?uri:null;
    }
    static boolean publicAddress(InetAddress address){
        if(address==null||address.isAnyLocalAddress()||address.isLoopbackAddress()||address.isLinkLocalAddress()
                ||address.isSiteLocalAddress()||address.isMulticastAddress())return false;
        byte[] ip=address.getAddress();
        int a=ip[0]&255,b=ip[1]&255,c=ip[2]&255;
        if(ip.length==4)return a!=0&&a!=10&&a!=127&&a<224
                &&!(a==100&&b>=64&&b<=127)&&!(a==169&&b==254)&&!(a==172&&b>=16&&b<=31)
                &&!(a==192&&(b==168||b==0&&(c==0||c==2)||b==88&&c==99))
                &&!(a==198&&(b==18||b==19||b==51&&c==100))&&!(a==203&&b==0&&c==113);
        if(ip.length!=16||(a&0xe0)!=0x20)return false;
        int d=ip[3]&255;
        return !(a==0x20&&(b==0x02||b==0x01&&(c<2||c==0x0d&&d==0xb8)))
                &&!(a==0x3f&&b==0xff&&c<16);
    }

    static byte[] request(URI original,long offset,String validator)throws IOException{
        URI uri=direct(original==null?null:original.toASCIIString());
        if(uri==null||offset<0||offset>=MAX_BYTES
                ||(validator==null?offset!=0:!strong(validator)))throw reject("Unsafe download request.");
        String path=uri.getRawPath();
        if(path==null||path.isEmpty())path="/";
        if(!path.startsWith("/")||path.startsWith("//")||path.length()>4096)throw reject("Unsupported download path.");
        String range=validator==null?"":"Range: bytes="+offset+"-\r\nIf-Range: "+validator+"\r\n";
        return ("GET "+path+" HTTP/1.1\r\nHost: "+uri.getHost()
                +"\r\nUser-Agent: Anything-Downloads/1.0\r\nAccept: */*\r\nAccept-Encoding: identity"
                +"\r\nConnection: close\r\n"+range+"\r\n").getBytes(StandardCharsets.US_ASCII);
    }

    static final class Head{
        final int status;
        final Map<String,String> headers;
        Head(int status,Map<String,String> headers){this.status=status;this.headers=headers;}
        String get(String name){return headers.get(name);}
    }
    static Head readHead(InputStream input)throws IOException{
        int[] remaining={32*1024};
        Matcher status=STATUS.matcher(line(input,remaining));
        if(!status.matches())throw reject("Unsupported HTTP response.");
        Map<String,String> headers=new HashMap<>();
        for(int i=0;i<72;i++){
            String row=line(input,remaining);
            if(row.isEmpty())return new Head(Integer.parseInt(status.group(1)),headers);
            int colon=row.indexOf(':');
            if(colon<1||!row.substring(0,colon).matches("[A-Za-z0-9!#$%&'*+.^_|~-]+"))
                throw reject("Malformed HTTP header.");
            String key=row.substring(0,colon).toLowerCase(Locale.ROOT),value=row.substring(colon+1).trim();
            if(headers.put(key,value)!=null){
                if("content-length".equals(key)||"content-range".equals(key)||"etag".equals(key)
                        ||"content-encoding".equals(key)||"content-type".equals(key)||"accept-ranges".equals(key))
                    throw reject("Ambiguous HTTP download headers.");
                if("vary".equals(key))headers.put(key,"*");
            }
        }
        throw reject("Too many HTTP headers.");
    }
    private static String line(InputStream input,int[] remaining)throws IOException{
        ByteArrayOutputStream row=new ByteArrayOutputStream(80);
        while(row.size()<=4096&&remaining[0]>0){
            int b=input.read();remaining[0]--;
            if(b==-1)throw new EOFException();
            if(b=='\r'){
                if(--remaining[0]<0||input.read()!='\n')throw reject("Malformed HTTP header line.");
                return new String(row.toByteArray(),StandardCharsets.ISO_8859_1);
            }
            if(b!='\t'&&(b<32||b==127))throw reject("Malformed HTTP header line.");
            row.write(b);
        }
        throw reject("HTTP headers exceed the download limit.");
    }

    static final class Identity{
        final long length;
        final String tag;
        Identity(long length,String tag){this.length=length;this.tag=tag;}
        boolean canPause(){return tag!=null;}
    }
    static Identity initial(Head head)throws IOException{
        if(head.status!=200)throw status(head.status);
        long size=length(head);
        if(head.get("content-range")!=null)throw reject("Unexpected range in the initial download.");
        String tag=head.get("etag");
        return new Identity(size,strong(tag)&&"bytes".equalsIgnoreCase(head.get("accept-ranges"))?tag:null);
    }
    static void resumed(Head head,Identity original,long offset)throws IOException{
        if(head.status!=206||original==null||!original.canPause()||offset<0||offset>=original.length)
            throw reject("The server did not confirm a safe resume. Nothing was appended.");
        if(length(head)!=original.length-offset||!original.tag.equals(head.get("etag")))
            throw reject("The download changed. Nothing was appended.");
        String range=head.get("content-range");
        Matcher exact=RANGE.matcher(range==null?"":range);
        if(!exact.matches()||number(exact.group(1))!=offset||number(exact.group(2))!=original.length-1
                ||number(exact.group(3))!=original.length)
            throw reject("The server returned the wrong bytes. Nothing was appended.");
    }
    private static long length(Head head)throws IOException{
        String encoding=head.get("content-encoding"),vary=head.get("vary"),type=head.get("content-type");
        if(head.get("transfer-encoding")!=null||encoding!=null&&!"identity".equalsIgnoreCase(encoding)
                ||type!=null&&type.toLowerCase(Locale.ROOT).startsWith("multipart/")
                ||head.get("set-cookie")!=null||head.get("www-authenticate")!=null||head.get("proxy-authenticate")!=null)
            throw reject("This server requires a download mode Anything does not support.");
        if(vary!=null){
            for(String field:vary.split(",")){
                String name=field.trim().toLowerCase(Locale.ROOT);
                if(!"accept".equals(name)&&!"accept-encoding".equals(name)&&!"user-agent".equals(name))
                    throw reject("This server does not provide an unambiguous public file.");
            }
        }
        long length=number(head.get("content-length"));
        if(length<0||length>MAX_BYTES)throw reject("Direct downloads need a known size of 128 MiB or less.");
        return length;
    }
    private static long number(String value){
        return value!=null&&value.matches("[0-9]{1,12}")?Long.parseLong(value):-1;
    }
    private static boolean strong(String tag){
        if(tag==null||tag.length()<2||tag.length()>256||tag.charAt(0)!='"'||tag.charAt(tag.length()-1)!='"')return false;
        for(int i=1;i<tag.length()-1;i++){
            char c=tag.charAt(i);
            if(c<0x21||c>0x7e||c=='"')return false;
        }
        return true;
    }
    private static Rejected status(int code){
        if(code==401||code==403||code==407)return reject("The server requires permission or sign-in. No credentials were sent.");
        if(code>=300&&code<400)return reject("The server redirects this link. Use a direct HTTPS file link.");
        return reject("The server could not provide the file (HTTP "+code+").");
    }
    static Rejected reject(String message){return new Rejected(message);}
    static final class Rejected extends IOException{
        private static final long serialVersionUID=1L;
        Rejected(String message){super(message);}
    }

    interface Gate{void check()throws IOException;}
    interface Progress{void update(long done);}
    /** Re-request a bounded portion of saved bytes before appending a single remote byte. */
    static long resumeStart(long cached){
        if(cached<=0||cached>=MAX_BYTES)throw new IllegalArgumentException("Invalid saved length");
        return Math.max(0,cached-RESUME_OVERLAP);
    }
    static void verifySavedOverlap(InputStream network,RandomAccessFile stage,long cached,long requested,Gate gate)throws IOException{
        if(cached<=0||cached>=MAX_BYTES||requested!=resumeStart(cached)||stage.length()!=cached)
            throw reject("The temporary file changed. Nothing was appended.");
        stage.seek(requested);
        byte[] remote=new byte[8192],local=new byte[8192];
        long remaining=cached-requested;
        while(remaining>0){
            gate.check();
            int n=network.read(remote,0,(int)Math.min(remaining,remote.length));
            if(n<=0)throw new EOFException("The connection stopped during resume verification.");
            gate.check();
            stage.readFully(local,0,n);
            for(int i=0;i<n;i++)if(local[i]!=remote[i])
                throw reject("The server sent different bytes for the saved part. Nothing was appended.");
            remaining-=n;
        }
        gate.check();
    }

    static void append(InputStream network,RandomAccessFile stage,Identity original,long offset,Gate gate,Progress progress)throws IOException{
        if(stage.length()!=offset)throw reject("The temporary file changed. Nothing was appended.");
        stage.seek(offset);
        byte[] bytes=new byte[64*1024];
        for(long at=offset;at<original.length;){
            gate.check();
            int n=network.read(bytes,0,(int)Math.min(bytes.length,original.length-at));
            if(n<=0)throw new EOFException("Download stopped before the verified length.");
            gate.check();
            stage.write(bytes,0,n);at+=n;
            progress.update(at);
        }
        if(stage.length()!=original.length)throw reject("The temporary file did not match the verified length.");
        stage.getFD().sync();
        gate.check();
    }
}
