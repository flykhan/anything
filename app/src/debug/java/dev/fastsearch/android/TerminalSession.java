package dev.fastsearch.android;

import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/** One private pipe shell, bounded text, and no Activity/tool callback from worker threads. */
final class TerminalSession implements AutoCloseable {
    enum State{STARTING,ACTIVE,DENIED,ENDED}
    interface Launcher{Process start()throws IOException;}
    private final String challenge=UUID.randomUUID().toString().replace("-","");
    private final TerminalTranscript transcript=new TerminalTranscript();
    private final ThreadPoolExecutor writer=new ThreadPoolExecutor(1,1,0L,TimeUnit.MILLISECONDS,
            new ArrayBlockingQueue<>(8),work->daemon("local-terminal-input",work));
    private final ScheduledExecutorService deadline=Executors.newSingleThreadScheduledExecutor(
            work->daemon("local-terminal-deadline",work));
    private final boolean root,pty;
    private final int expectedUid;
    private volatile State state=State.STARTING;
    private volatile boolean closed;
    private Process process;
    private boolean started;

    TerminalSession(boolean root,int expectedUid){this(root,expectedUid,false);}
    TerminalSession(boolean root,int expectedUid,boolean pty){
        if(root!=(expectedUid==0)||expectedUid<0||(root&&pty))throw new IllegalArgumentException("Invalid mode/UID");
        this.root=root;this.expectedUid=expectedUid;this.pty=pty;
    }
    synchronized void open(Launcher launcher){
        if(closed||started)return;
        started=true;
        deadline.schedule(this::deadlineExpired,9,TimeUnit.SECONDS);
        daemon("local-terminal-output",()->read(launcher)).start();
    }
    private void read(Launcher launcher){
        try{
            if(closed)return;
            Process fresh=launcher.start();
            synchronized(this){
                if(closed){terminate(fresh);return;}
                process=fresh;
                String nonce=TerminalPolicy.handshake(challenge);
                if(pty)nonce=nonce.replace("printf '","printf '\\n");
                byte[] handshake=nonce.getBytes(StandardCharsets.UTF_8);
                enqueue(fresh,pty?frame(1,handshake):handshake);
            }
            try(InputStreamReader out=new InputStreamReader(fresh.getInputStream(),StandardCharsets.UTF_8)){
                StringBuilder line=new StringBuilder();
                char[] buffer=new char[2048];int n,seen=0;
                while(!closed&&(n=out.read(buffer))!=-1){
                    if(state==State.ACTIVE){transcript.append(new String(buffer,0,n));continue;}
                    for(int i=0;i<n&&!closed;i++){
                        char c=buffer[i];
                        if(++seen>8192){finish(State.DENIED);return;}
                        if(c=='\n'){
                            String sample=line.toString();
                            if(sample.endsWith("\r"))sample=sample.substring(0,sample.length()-1);
                            line.setLength(0);
                            if(TerminalPolicy.lineMatches(sample,challenge,expectedUid)){
                                if(verified()&&i+1<n)transcript.append(new String(buffer,i+1,n-i-1));
                                break;
                            }
                            if(sample.startsWith("ANY_UID_"+challenge+"_")){finish(State.DENIED);return;}
                        }else line.append(c);
                    }
                }
            }
            finish(state==State.STARTING?State.DENIED:State.ENDED);
        }catch(IOException|RuntimeException problem){
            finish(state==State.STARTING?State.DENIED:State.ENDED);
        }
    }
    private synchronized void deadlineExpired(){if(state==State.STARTING)finish(State.DENIED);}
    private synchronized boolean verified(){
        if(closed||state!=State.STARTING)return false;
        state=State.ACTIVE;
        deadline.shutdownNow();
        return true;
    }

    synchronized boolean send(String typed){
        String command=TerminalPolicy.command(typed,root);
        if(state!=State.ACTIVE||closed||process==null||command==null)return false;
        byte[] line=(command+"\n").getBytes(StandardCharsets.UTF_8);
        if(pty&&line.length>4095)return false;
        return enqueue(process,pty?frame(1,line):line);
    }
    synchronized boolean resize(int rows,int cols){
        if(!pty||state!=State.ACTIVE||closed||process==null||rows<4||rows>120||cols<16||cols>240)return false;
        return enqueue(process,frame(2,new byte[]{(byte)(rows>>8),(byte)rows,(byte)(cols>>8),(byte)cols}));
    }
    synchronized boolean interrupt(){
        return pty&&state==State.ACTIVE&&!closed&&process!=null&&enqueue(process,frame(3,new byte[0]));
    }
    private boolean enqueue(Process target,byte[] data){
        try{writer.execute(()->write(target,data));return true;}
        catch(RejectedExecutionException full){return false;}
    }
    private static byte[] frame(int opcode,byte[] payload){
        byte[] message=new byte[payload.length+3];
        message[0]=(byte)opcode;message[1]=(byte)(payload.length>>8);message[2]=(byte)payload.length;
        System.arraycopy(payload,0,message,3,payload.length);
        return message;
    }
    private void write(Process target,byte[] line){
        if(closed)return;
        try{
            OutputStream in=target.getOutputStream();
            in.write(line);in.flush();
        }catch(IOException|RuntimeException stopped){finish(state==State.STARTING?State.DENIED:State.ENDED);}
    }

    State state(){return state;}
    boolean root(){return root;}
    boolean pty(){return pty;}
    TerminalTranscript output(){return transcript;}
    @Override public void close(){finish(State.ENDED);}
    private void finish(State result){
        Process old;
        synchronized(this){
            if(closed)return;
            closed=true;state=result;old=process;process=null;
            deadline.shutdownNow();writer.shutdownNow();
        }
        if(old!=null)daemon("local-terminal-cleanup",()->terminate(old)).start();
    }
    private static Thread daemon(String name,Runnable action){Thread t=new Thread(action,name);t.setDaemon(true);return t;}
    private void terminate(Process child){
        // Give the PTY relay time to hang up the owning terminal session and reap its shell.
        if(pty)try{
            child.destroy();
            if(child.waitFor(900,TimeUnit.MILLISECONDS))return;
        }catch(InterruptedException interrupted){Thread.currentThread().interrupt();}
        catch(RuntimeException unavailable){/* fall through to forced close */}
        // Managed foreground shell only; do not enumerate/kill unrelated processes or roots.
        try{child.destroyForcibly();}catch(RuntimeException unavailable){try{child.destroy();}catch(RuntimeException ignored){}}
        try{child.getOutputStream().close();}catch(IOException|RuntimeException ignored){}
        try{child.getInputStream().close();}catch(IOException|RuntimeException ignored){}
        try{child.getErrorStream().close();}catch(IOException|RuntimeException ignored){}
    }
}
