package dev.fastsearch.android;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteException;
import android.os.Bundle;
import android.os.ParcelFileDescriptor;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.UUID;

import dev.fastsearch.core.StudyBackup;
import dev.fastsearch.core.StudySchedule;
import dev.fastsearch.core.StudyText;

public final class StudyBackupProbe extends Instrumentation {
    private int checks;
    @Override public void onCreate(Bundle args){super.onCreate(args);start();}
    @Override public void onStart(){
        Context app=getTargetContext();Bundle out=new Bundle();boolean success=false;
        String filename="study-backup-probe-"+UUID.randomUUID()+".db";
        StudyStore store=new StudyStore(app,filename);File output=null;
        try{
            long now=4_000_000L;
            long original=store.createDeck("私の時間 · বাংলা · العربية");
            StudyText.Card words=new StudyText.Card("今日","আজ\nاليوم 😀");
            store.save(original,null,words,now);
            StudyStore.Card fresh=store.next(original,now);
            StudySchedule.Next next=store.grade(fresh,StudySchedule.Choice.GOOD,now);
            StudyStore.Card after=store.next(original,next.due);
            StudySchedule.Next relearn=store.grade(after,StudySchedule.Choice.AGAIN,next.due);
            byte[] source=StudyBackup.encode(store.backup(original));
            output=File.createTempFile("study-save-probe-", ".studybak",app.getCacheDir());
            try(ParcelFileDescriptor fd=ParcelFileDescriptor.open(output,ParcelFileDescriptor.MODE_READ_WRITE)){
                StudyFiles.writeNew(fd,source,StudyBackup.MAX_BYTES);
                try{StudyFiles.writeNew(fd,source,StudyBackup.MAX_BYTES);throw new AssertionError("Existing file replaced.");}
                catch(IOException expected){checks++;}
            }
            byte[] persisted=Files.readAllBytes(output.toPath());
            require(Arrays.equals(source,persisted),"exact backup bytes saved");
            StudyBackup.Deck preview=StudyBackup.decode(persisted);
            require(preview.cards.size()==1&&preview.reviewCount()==2&&store.decks(now).size()==1,"preview validates without restoring");

            SQLiteDatabase db=store.getWritableDatabase();
            db.execSQL("CREATE TRIGGER synthetic_restore_failure BEFORE INSERT ON reviews"
                    +" BEGIN SELECT RAISE(ABORT,'synthetic restore failure'); END");
            try{store.restoreCopy(preview,now);throw new AssertionError("Failed restore committed.");}
            catch(SQLiteException denied){checks++;}
            require(store.decks(now).size()==1&&total(db,"cards")==1&&total(db,"reviews")==2,
                    "late review insert failure rolls back entire new deck");
            db.execSQL("DROP TRIGGER synthetic_restore_failure");

            StudyStore.Deck copy=store.restoreCopy(preview,now);
            StudyStore.Deck second=store.restoreCopy(preview,now);
            store.close();store=new StudyStore(app,filename);
            require(copy.id!=original&&second.id!=original&&copy.id!=second.id&&!copy.name.equals(second.name),"unique copies after collision");
            require(copy.name.endsWith(" (restored)")&&second.name.endsWith(" (restored 2)"),"copy names clearly tagged");
            StudyStore.Card restored=store.cards(copy.id,0).get(0);
            require(restored.id!=fresh.id&&restored.due==relearn.due&&restored.rung==relearn.rung&&restored.text.equals(words),
                    "new card ID retains exact schedule and Unicode");
            StudyBackup.Deck roundTrip=store.backup(copy.id);
            require(roundTrip.reviewCount()==2&&roundTrip.cards.get(0).reviews.get(1).beforeDue==next.due
                    &&roundTrip.cards.get(0).reviews.get(1).afterDue==relearn.due,"review chain survives reopening");
            require(Arrays.equals(StudyBackup.encode(store.backup(original)),source)
                    &&Arrays.equals(Files.readAllBytes(output.toPath()),source),"original deck and selected backup unchanged");
            out.putString("stream","PASS "+checks+" Study backup SQLite/read-back checks. Files UI not automated.\n");success=true;
        }catch(Throwable problem){
            java.io.StringWriter trace=new java.io.StringWriter();problem.printStackTrace(new java.io.PrintWriter(trace));
            out.putString("stream","FAIL after "+checks+" Study backup checks.\n"+trace);
        }finally{if(output!=null)output.delete();store.close();app.deleteDatabase(filename);}
        finish(success?Activity.RESULT_OK:Activity.RESULT_CANCELED,out);
    }
    private static int total(SQLiteDatabase db,String table){
        try(Cursor result=db.rawQuery("SELECT count(*) FROM "+table,null)){return result.moveToFirst()?result.getInt(0):-1;}
    }
    private void require(boolean yes,String info){if(!yes)throw new AssertionError(info);checks++;}
}
