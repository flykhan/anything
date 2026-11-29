package dev.fastsearch.android;

import android.app.Service;
import android.content.Intent;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.os.Message;
import android.os.Messenger;
import android.os.ParcelFileDescriptor;
import android.os.RemoteException;
import android.system.Os;
import android.system.OsConstants;
import android.system.StructStat;
import dev.fastsearch.core.StudyText;
import java.io.IOException;
import java.util.List;

/** Isolated read-only decoding. A bounded read-only descriptor in, reviewed plain text bytes to a separate private slot. */
public final class AnkiModernIsolatedService extends Service {
    private HandlerThread thread;
    private Messenger worker;
    @Override public void onCreate(){
        super.onCreate();
        thread=new HandlerThread("anki-package-reader");thread.start();
        worker=new Messenger(new Handler(thread.getLooper(),this::read));
    }
    @Override public IBinder onBind(Intent request){return worker.getBinder();}
    @Override public void onDestroy(){thread.interrupt();thread.quitSafely();super.onDestroy();}
    private boolean read(Message request){
        if(request.what!=StudyModernAnkiClient.READ)return false;
        int length=-1,rows=-1;
        try(ParcelFileDescriptor in=request.getData().getParcelable("readOnly");
            ParcelFileDescriptor out=request.getData().getParcelable("emptySlot")){
            if(!BuildConfig.MODERN_ANKI_ENABLED||!BuildConfig.APPLICATION_ID.equals(getPackageName())
                    ||request.sendingUid!=getApplicationInfo().uid
                    ||request.replyTo==null||in==null||out==null)throw new IOException("Reader request rejected.");
            // The descriptor access-mode audit is mandatory. Never decode without it.
            if(Build.VERSION.SDK_INT<Build.VERSION_CODES.R)throw new IOException("Reader descriptor audit unavailable.");
            StructStat left=Os.fstat(in.getFileDescriptor()),right=Os.fstat(out.getFileDescriptor());
            if(!OsConstants.S_ISREG(left.st_mode)||!OsConstants.S_ISREG(right.st_mode)
                    ||left.st_size<1||left.st_size>AnkiPackageProbe.MAX_PACKAGE||right.st_size!=0
                    ||left.st_dev==right.st_dev&&left.st_ino==right.st_ino
                    ||(Os.fcntlInt(in.getFileDescriptor(),OsConstants.F_GETFL,0)&OsConstants.O_ACCMODE)!=OsConstants.O_RDONLY
                    ||(Os.fcntlInt(out.getFileDescriptor(),OsConstants.F_GETFL,0)&OsConstants.O_ACCMODE)==OsConstants.O_RDONLY)
                throw new IOException("Reader descriptor policy.");
            List<StudyText.Card> cards;
            try(ParcelFileDescriptor.AutoCloseInputStream stream=
                        new ParcelFileDescriptor.AutoCloseInputStream(ParcelFileDescriptor.dup(in.getFileDescriptor()))){
                cards=AnkiModernDecoder.read(stream.getChannel());
            }
            byte[] tsv=StudyText.exportTsv(cards);
            try(ParcelFileDescriptor.AutoCloseOutputStream deliver=
                        new ParcelFileDescriptor.AutoCloseOutputStream(ParcelFileDescriptor.dup(out.getFileDescriptor()))){
                deliver.write(tsv);deliver.flush();
            }
            length=tsv.length;rows=cards.size();
        }catch(Exception|LinkageError refused){/* Failure never authorizes a Study preview or transaction. */}
        Message reply=Message.obtain();reply.what=StudyModernAnkiClient.REPLY;reply.arg1=request.arg1;reply.arg2=length;
        Bundle verdict=new Bundle();verdict.putInt("rows",rows);reply.setData(verdict);
        if(request.replyTo!=null)try{request.replyTo.send(reply);}catch(RemoteException canceled){/* output stays private */}
        return true;
    }
}
