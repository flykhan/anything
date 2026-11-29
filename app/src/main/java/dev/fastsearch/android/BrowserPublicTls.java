package dev.fastsearch.android;

import java.io.BufferedInputStream;
import java.io.Closeable;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Proxy;
import java.net.ProxySelector;
import java.net.Socket;
import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import javax.net.ssl.SSLParameters;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;

/** Pin each connection to its checked public DNS answer, with normal HTTPS identity checks. */
final class BrowserPublicTls {
    interface Lease {void attach(Socket raw)throws IOException;}

    static Link open(URI supplied,BrowserDownloadProtocol.Gate gate,Lease lease)throws IOException {
        URI target=BrowserDownloadProtocol.direct(supplied==null?null:supplied.toASCIIString());
        if(target==null)throw BrowserDownloadProtocol.reject("Unsafe download address.");
        gate.check();
        ProxySelector proxies=ProxySelector.getDefault();
        List<Proxy> choices=proxies==null?null:proxies.select(target);
        if(choices!=null)for(Proxy proxy:choices)if(proxy!=null&&proxy.type()!=Proxy.Type.DIRECT)
            throw BrowserDownloadProtocol.reject("This network uses a proxy. Choose Android download instead.");
        InetAddress[] addresses=InetAddress.getAllByName(target.getHost());
        if(addresses.length==0||addresses.length>32)
            throw BrowserDownloadProtocol.reject("Couldn’t verify a public server address.");
        for(InetAddress address:addresses)if(!BrowserDownloadProtocol.publicAddress(address))
            throw BrowserDownloadProtocol.reject("The address is not a public HTTPS server.");
        gate.check();
        Socket raw=new Socket(Proxy.NO_PROXY);
        SSLSocket tls=null;
        try {
            lease.attach(raw);
            raw.connect(new InetSocketAddress(addresses[0],443),6500);
            raw.setSoTimeout(6500);
            gate.check();
            SSLSocketFactory factory=(SSLSocketFactory)SSLSocketFactory.getDefault();
            tls=(SSLSocket)factory.createSocket(raw,target.getHost(),443,true);
            SSLParameters params=tls.getSSLParameters();
            params.setEndpointIdentificationAlgorithm("HTTPS");
            tls.setSSLParameters(params);
            List<String> secure=new ArrayList<>();
            for(String version:tls.getSupportedProtocols())
                if("TLSv1.3".equals(version)||"TLSv1.2".equals(version))secure.add(version);
            if(secure.isEmpty())throw new IOException("TLS 1.2 or newer is required.");
            tls.setEnabledProtocols(secure.toArray(new String[0]));
            tls.setSoTimeout(6500);
            tls.startHandshake();
            gate.check();
            return new Link(tls);
        } catch(IOException|RuntimeException failure){shut(tls);shut(raw);throw failure;}
    }

    private BrowserPublicTls(){}

    static void shut(Closeable close){if(close!=null)try{close.close();}catch(IOException ignored){}}

    static final class Link implements Closeable {
        private final SSLSocket socket;
        final BufferedInputStream input;
        private Link(SSLSocket socket)throws IOException{
            this.socket=socket;input=new BufferedInputStream(socket.getInputStream(),32*1024);
        }
        OutputStream output()throws IOException{return socket.getOutputStream();}
        @Override public void close(){shut(socket);}
    }
}
