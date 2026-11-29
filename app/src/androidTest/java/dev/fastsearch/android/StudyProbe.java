package dev.fastsearch.android;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.os.Bundle;
import android.os.ParcelFileDescriptor;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.List;

import dev.fastsearch.core.StudySchedule;
import dev.fastsearch.core.StudyCardFilter;
import dev.fastsearch.core.StudyText;

public final class StudyProbe extends Instrumentation {
    private int checks;
    private Activity ui;
    @Override public void onCreate(Bundle args){super.onCreate(args);start();}
    @Override public void onStart(){
        Bundle result=new Bundle();boolean ok=false;
        Context app=getTargetContext();String isolated="study-probe-"+java.util.UUID.randomUUID()+".db";
        File copy=null;StudyStore store=new StudyStore(app,isolated);
        try{
            long now=1_000_000_000;
            verifyReviewResume(app,now);
            verifyUndoLastAnswer(app,now);
            verifyWidgetDueSnapshot(app,now);
            long deck=store.createDeck("日本語 · বাংলা · العربية");
            StudyText.Card first=new StudyText.Card("日本語","العربية");
            store.save(deck,null,first,now);
            List<StudyText.Card> source=StudyText.decode(("日本語,العربية\n日本語,another back\nবাংলা,এক\nবাংলা,এক\n")
                    .getBytes(StandardCharsets.UTF_8),',',false);
            StudyStore.Preview preview=store.preview(deck,source);
            require(preview.newCards==2&&preview.duplicates==2,"same-deck exact preview");
            require(store.cards(deck,0).size()==1,"preview and cancel write nothing");
            StudyStore.Preview imported=store.importCards(deck,source,now);
            require(imported.newCards==2&&imported.duplicates==2,"all new cards committed once");
            require(store.importCards(deck,source,now).newCards==0,"reimport never replaces existing rows");
            require(store.cardsMatching(deck,0,StudyCardFilter.of("ANOTHER")).size()==1,"literal matching back side case insensitively");
            require(store.cardsMatching(deck,0,StudyCardFilter.of("日本語")).size()==2,"literal multilingual front matching");
            require(store.cardsMatching(deck,1,StudyCardFilter.of("日本語")).size()==1,"search offsets matching rows, not unrelated cards");
            require(store.cardsMatching(deck,0,StudyCardFilter.of("%")).isEmpty(),"no implicit wildcard");

            StudyStore.Card reviewed=store.next(deck,now);
            require(reviewed.text.equals(first),"due order stable");
            StudySchedule.Next next=store.grade(reviewed,StudySchedule.Choice.GOOD,now);
            require(next.rung==1&&next.due==now+86_400_000L,"review writes correct schedule");
            try{store.grade(reviewed,StudySchedule.Choice.EASY,now);throw new AssertionError("stale review accepted");}
            catch(IOException expected){checks++;}
            StudyStore.Card edit=store.cards(deck,0).get(0);
            StudyText.Card replacement=new StudyText.Card("日本語😀","مرحبا");
            store.save(deck,edit,replacement,now+10);
            store.close();store=new StudyStore(app,isolated);
            StudyStore.Card restored=store.cards(deck,0).get(0);
            require(restored.id==reviewed.id&&restored.due==next.due&&restored.rung==next.rung&&restored.text.equals(replacement),
                    "edited Unicode and scheduling survive reopening without replacing identity");
            try(Cursor log=store.getReadableDatabase().rawQuery("SELECT count(*) FROM reviews WHERE card=? AND schedule_ver=1",
                    new String[]{Long.toString(restored.id)})){
                require(log.moveToFirst()&&log.getInt(0)==1,"one persisted review event");
            }
            byte[] anki=("#separator:tab\n#html:false\n日本語😀\tمرحبا\n日本語😀\tNew back\n"
                    +"日本語😀\tNew back\n").getBytes(StandardCharsets.UTF_8);
            byte[] ankiOriginal=anki.clone();
            List<StudyText.Card> ankiCards=StudyText.decodeAnkiPlainText(anki);
            StudyStore.Preview ankiPreview=store.preview(deck,ankiCards);
            require(ankiPreview.newCards==1&&ankiPreview.duplicates==2&&store.cards(deck,0).size()==3,
                    "Anki preview deduplicates same-deck and repeated input without a write");
            long ankiAddedElsewhere=store.createDeck("Personal Anki copy");
            require(store.importCards(ankiAddedElsewhere,ankiCards,now).newCards==2,"Anki exact duplicates are deck-scoped");
            StudyStore.Preview ankiSaved=store.importCards(deck,ankiCards,now);
            require(ankiSaved.newCards==1&&ankiSaved.duplicates==2&&store.cards(deck,0).size()==4,
                    "Anki transaction admits same front with distinct back");
            StudyStore.Card preserved=store.cards(deck,0).get(0);
            require(preserved.id==restored.id&&preserved.due==restored.due&&preserved.rung==restored.rung
                    &&preserved.revision==restored.revision&&preserved.text.equals(restored.text)
                    &&Arrays.equals(anki,ankiOriginal)&&store.importCards(deck,ankiCards,now).newCards==0,
                    "Anki reimport preserves prior schedule, card identity and source bytes");
            try(Cursor log=store.getReadableDatabase().rawQuery("SELECT count(*) FROM reviews WHERE card=?",
                    new String[]{Long.toString(restored.id)})){
                require(log.moveToFirst()&&log.getInt(0)==1,"Anki reimport leaves the review log intact");
            }
            verifyAnkiPackage(store,app,now);
            long nearlyFull=store.createDeck("Atomic rollback probe");
            SQLiteDatabase probe=store.getWritableDatabase();
            probe.execSQL("WITH RECURSIVE seq(n) AS (SELECT 1 UNION ALL SELECT n+1 FROM seq WHERE n<1999)"
                    +" INSERT INTO cards(deck,front,back,due,rung) SELECT ?,'Probe '||n,'Back',?,0 FROM seq",
                    new Object[]{nearlyFull,now});
            require(store.cardsMatching(nearlyFull,0,StudyCardFilter.of("probe")).size()==StudyStore.LIST_LIMIT+1
                    &&store.cardsMatching(nearlyFull,1_998,StudyCardFilter.of("probe")).size()==1,
                    "guarded results page through a near-capacity deck");
            List<StudyText.Card> overflow=StudyText.decodeAnkiPlainText(
                    "#separator:tab\n#html:false\nOverflow A\tB\nOverflow B\tC".getBytes(StandardCharsets.UTF_8));
            StudyStore.Preview overLimit=store.preview(nearlyFull,overflow);
            require(!overLimit.fits()&&overLimit.availableSlots==1&&overLimit.newCards==2,"preview warns before confirming overflow");
            StudyText.Card duplicate=new StudyText.Card("Probe 1","Back");
            StudyStore.Preview fits=store.preview(nearlyFull,Arrays.asList(duplicate,overflow.get(0)));
            require(fits.fits()&&fits.availableSlots==1&&fits.newCards==1&&fits.duplicates==1,
                    "capacity counts exact new cards only, and an exact fit is allowed");
            try{store.importCards(nearlyFull,overflow,now);throw new AssertionError("capacity overflow committed");}
            catch(IOException expected){checks++;}
            try(Cursor c=probe.rawQuery("SELECT COUNT(*) FROM cards WHERE deck=? AND front LIKE 'Overflow%'",
                    new String[]{Long.toString(nearlyFull)})){require(c.moveToFirst()&&c.getInt(0)==0,"rolls back earlier row on late failure");}
            require(store.importCards(nearlyFull,Arrays.asList(duplicate,overflow.get(0)),now).newCards==1,"exactly fills remaining slot");
            StudyStore.Preview fullDuplicates=store.preview(nearlyFull,Arrays.asList(duplicate,overflow.get(0)));
            require(fullDuplicates.fits()&&fullDuplicates.availableSlots==0&&fullDuplicates.newCards==0,
                    "an all-duplicates file remains a valid no-op in a full deck");
            Thread.currentThread().interrupt();
            try{store.importCards(deck,Arrays.asList(new StudyText.Card("Canceled","No"),new StudyText.Card("Canceled2","No")),now);
                throw new AssertionError("canceled commit accepted");}
            catch(IOException expected){checks++;}
            finally{Thread.interrupted();}
            require(store.cards(deck,0).size()==4,"interrupted import leaves collection unchanged");
            byte[] tsv=StudyText.exportTsv(store.export(deck));
            copy=File.createTempFile("study-copy-", ".tsv",app.getCacheDir());
            try(ParcelFileDescriptor fd=ParcelFileDescriptor.open(copy,ParcelFileDescriptor.MODE_READ_WRITE)){
                StudyFiles.writeNew(fd,tsv);
                try{StudyFiles.writeNew(fd,tsv);throw new AssertionError("overwrote existing text");}
                catch(IOException expected){checks++;}
            }
            require(Arrays.equals(tsv,Files.readAllBytes(copy.toPath()))
                    &&StudyText.decode(tsv,'\t',true).equals(store.export(deck)),"verified copy and text round trip");
            ui=startActivitySync(new Intent(app,StudyActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            runOnMainSync(()->{
                View root=ui.getWindow().getDecorView();
                require(named(root,"Study")&&named(root,"New deck"),"Study screen is a native deck list");
            });
            result.putString("stream","PASS "+checks+" Study checks; Files picker is not automated.\n");ok=true;
        }catch(Throwable failure){
            java.io.StringWriter trace=new java.io.StringWriter();failure.printStackTrace(new java.io.PrintWriter(trace));
            result.putString("stream","FAIL after "+checks+" Study checks.\n"+trace);
        }finally{
            if(ui!=null)runOnMainSync(ui::finish);
            if(copy!=null)copy.delete();
            store.close();app.deleteDatabase(isolated);
        }
        finish(ok?Activity.RESULT_OK:Activity.RESULT_CANCELED,result);
    }
    private void verifyReviewResume(Context app,long now)throws Exception{
        String testId=java.util.UUID.randomUUID().toString();
        String dbName="review-resume-"+testId+".db";
        File markerFile=new File(app.getCacheDir(),"review-resume-"+testId);
        StudyStore store=new StudyStore(app,dbName);
        try{
            long deck=store.createDeck("Review resume");
            long another=store.createDeck("Other deck");
            store.save(deck,null,new StudyText.Card("বাংলা","এক"),now);
            store.save(deck,null,new StudyText.Card("Second","Two"),now+1);
            StudyStore.Card first=store.next(deck,now+1);
            StudyReviewPositionStore positions=new StudyReviewPositionStore(markerFile);
            require(positions.save(new StudyReviewPosition(deck,first.id,first.revision,true)),"durable answer position written");
            store.close();
            store=new StudyStore(app,dbName);
            positions=new StudyReviewPositionStore(markerFile);
            StudyReviewPosition recovered=positions.read();
            require(recovered!=null&&recovered.revealed&&store.resumeDue(recovered,now+1).id==first.id,
                    "opening new database and marker handles restores the same revealed answer");
            positions.clearIfDeck(another);
            require(positions.read()!=null,"closing another deck cannot clear the last review position");
            try(Cursor events=store.getReadableDatabase().rawQuery("SELECT count(*) FROM reviews",null)){
                require(events.moveToFirst()&&events.getInt(0)==0,"resuming/revealing does not count as a review");
            }
            store.grade(first,StudySchedule.Choice.GOOD,now+1);
            // Simulate exit immediately after grade commit, before saving the next marker.
            store.close();
            store=new StudyStore(app,dbName);
            require(store.resumeDue(new StudyReviewPositionStore(markerFile).read(),now+2)==null,
                    "a post-commit stale marker cannot reopen the graded answer");
            StudyStore.Card second=store.next(deck,now+2);
            require(second!=null&&second.id!=first.id&&second.text.front.equals("Second"),
                    "after post-commit exit the queue advances to the next due card");
            try{store.grade(first,StudySchedule.Choice.EASY,now+2);throw new AssertionError("stale grade accepted");}
            catch(IOException expected){checks++;}
            store.save(deck,second,new StudyText.Card("Edited second","Two"),now+2);
            require(store.resumeDue(new StudyReviewPosition(deck,second.id,second.revision,true),now+2)==null,
                    "an edit invalidates a saved revealed answer");
            require(store.next(deck,now+2).text.front.equals("Edited second"),"edited card is still due through the normal queue");
            require(store.backup(deck).reviewCount()==1,"one persisted grade is present in the valid backup");
            positions.clearIfDeck(deck);
            require(positions.read()==null,"completed deck's marker can be cleared");
        }finally{
            store.close();
            app.deleteDatabase(dbName);
            new android.util.AtomicFile(markerFile).delete();
        }
    }
    private void verifyUndoLastAnswer(Context app,long now)throws Exception{
        String isolated="review-undo-"+java.util.UUID.randomUUID()+".db";
        StudyStore store=new StudyStore(app,isolated);
        try{
            long deck=store.createDeck("Undo probe");
            store.save(deck,null,new StudyText.Card("বাংলা","এক"),now);
            StudyStore.Card first=store.next(deck,now);
            StudySchedule.Next previous=store.grade(first,StudySchedule.Choice.GOOD,now);
            StudyStore.Card ready=store.next(deck,previous.due);
            StudyStore.GradeReceipt change=store.gradeForSession(ready,StudySchedule.Choice.EASY,previous.due);
            require(store.resumeDue(new StudyReviewPosition(deck,ready.id,ready.revision,true),previous.due)==null,
                    "committed grade invalidates the previous reveal marker");
            SQLiteDatabase sqlite=store.getWritableDatabase();
            sqlite.execSQL("CREATE TRIGGER simulated_error BEFORE DELETE ON reviews BEGIN SELECT RAISE(ABORT, 'synthetic'); END");
            try{store.undoLastAnswer(change);throw new AssertionError("undo completed despite event write failure");}
            catch(android.database.sqlite.SQLiteException expected){checks++;}
            finally{sqlite.execSQL("DROP TRIGGER simulated_error");}
            StudyStore.Card stillGraded=store.cards(deck,0).get(0);
            require(stillGraded.due==change.after.due&&stillGraded.revision==ready.revision+1
                    &&store.backup(deck).reviewCount()==2,"failed event deletion rolls back the card update");
            StudyReviewPosition undone=store.undoLastAnswer(change);
            StudyStore.Card restored=store.resumeDue(undone,previous.due);
            require(undone.revealed&&restored.id==ready.id&&restored.due==ready.due&&restored.rung==ready.rung
                    &&restored.revision==ready.revision+2,"undo returns the same card and due state with a fresh revision");
            require(store.resumeDue(new StudyReviewPosition(deck,ready.id,ready.revision,true),previous.due)==null,
                    "undo cannot reactivate pre-grade snapshots");
            require(dev.fastsearch.core.StudyBackup.encode(store.backup(deck)).length>0&&store.backup(deck).reviewCount()==1,
                    "older history stays intact and backup remains valid");
            try{store.undoLastAnswer(change);throw new AssertionError("second undo accepted");}
            catch(StudyStore.UndoUnavailable expected){checks++;}
            StudyStore.GradeReceipt regraded=store.gradeForSession(restored,StudySchedule.Choice.HARD,previous.due);
            long another=store.createDeck("Other answers");
            store.save(another,null,new StudyText.Card("Other","Deck"),previous.due);
            store.grade(store.next(another,previous.due),StudySchedule.Choice.AGAIN,previous.due);
            try{store.undoLastAnswer(regraded);throw new AssertionError("undo skipped a newer answer");}
            catch(StudyStore.UndoUnavailable expected){checks++;}
            require(store.cards(deck,0).get(0).due==regraded.after.due&&store.backup(deck).reviewCount()==2
                    &&store.backup(another).reviewCount()==1,"guard refusal preserves current and unrelated grades");
            StudyStore.Card edited=store.next(deck,regraded.after.due);
            StudyStore.GradeReceipt beforeEdit=store.gradeForSession(edited,StudySchedule.Choice.GOOD,regraded.after.due);
            StudyStore.Card latest=store.cards(deck,0).get(0);
            store.save(deck,latest,new StudyText.Card("Edited","Card"),regraded.after.due);
            try{store.undoLastAnswer(beforeEdit);throw new AssertionError("undo would overwrite later edit");}
            catch(StudyStore.UndoUnavailable expected){checks++;}
            require(store.cards(deck,0).get(0).text.front.equals("Edited")&&store.backup(deck).reviewCount()==3,
                    "newer card edit and its review chain survive refusal");
        }finally{store.close();app.deleteDatabase(isolated);}
    }
    private void verifyWidgetDueSnapshot(Context app,long now)throws Exception{
        String name="widget-due-"+java.util.UUID.randomUUID()+".db";
        File path=app.getDatabasePath(name);
        try(StudyStore counts=new StudyStore(app,name)){
            require(Integer.valueOf(0).equals(StudyStore.dueForWidget(path,now))&&!path.exists(),
                    "widget count treats a missing collection as empty without creating it");
            long one=counts.createDeck("First synthetic deck");
            long two=counts.createDeck("Second synthetic deck");
            counts.save(one,null,new StudyText.Card("A","B"),now);
            counts.save(one,null,new StudyText.Card("C","D"),now+1);
            counts.save(two,null,new StudyText.Card("Another","Deck"),now);
            require(Integer.valueOf(2).equals(StudyStore.dueForWidget(path,now))
                    &&Integer.valueOf(3).equals(StudyStore.dueForWidget(path,now+1)),
                    "read-only snapshot counts due cards in all decks, not future cards");
            StudyStore.GradeReceipt grade=counts.gradeForSession(counts.next(one,now),StudySchedule.Choice.GOOD,now);
            require(Integer.valueOf(1).equals(StudyStore.dueForWidget(path,now)),"graded card leaves widget due count");
            counts.undoLastAnswer(grade);
            require(Integer.valueOf(2).equals(StudyStore.dueForWidget(path,now)),"undo restores the widget due count");
            counts.getWritableDatabase().setVersion(2);
            require(StudyStore.dueForWidget(path,now)==null&&counts.getReadableDatabase().getVersion()==2,
                    "widget does not migrate or reset an unknown schema");
        }finally{app.deleteDatabase(name);}
        File corrupt=File.createTempFile("widget-due-test",".db",app.getCacheDir());
        byte[] invalid="not a SQLite database".getBytes(StandardCharsets.UTF_8);
        try{
            Files.write(corrupt.toPath(),invalid);
            require(StudyStore.dueForWidget(corrupt,now)==null&&Arrays.equals(invalid,Files.readAllBytes(corrupt.toPath())),
                    "unreadable DB returns no number and remains untouched");
        }finally{Files.deleteIfExists(corrupt.toPath());}
    }
    private void verifyAnkiPackage(StudyStore store,Context app,long now)throws Exception{
        long id=store.createDeck("Package import acceptance");
        StudyText.Card existing=new StudyText.Card("English prompt","English answer");
        store.save(id,null,existing,now);
        StudyStore.Card before=store.cards(id,0).get(0);
        store.grade(before,StudySchedule.Choice.GOOD,now);
        StudyStore.Card reviewed=store.cards(id,0).get(0);
        File compat=File.createTempFile("anki-compat-", ".apkg",app.getCacheDir());
        File modern=File.createTempFile("anki-modern-", ".apkg",app.getCacheDir());
        try{
            installAsset("official-compat.apkg",compat);
            installAsset("official-modern.apkg",modern);
            byte[] initialSource=Files.readAllBytes(compat.toPath());
            try(FileChannel input=FileChannel.open(modern.toPath())){
                try{AnkiPackageProbe.importBasicText(input);throw new AssertionError("modern package imported");}
                catch(IOException rejected){require(rejected.getMessage().contains("Modern Anki"),"modern detection refuses its valid dummy");}
            }
            require(store.cards(id,0).size()==1,"unsupported package makes no destination updates");
            List<StudyText.Card> incoming;
            try(FileChannel input=FileChannel.open(compat.toPath())){incoming=AnkiPackageProbe.importBasicText(input);}
            StudyStore.Preview pending=store.preview(id,incoming);
            require(pending.total==2&&pending.newCards==1&&pending.duplicates==1&&store.cards(id,0).size()==1,
                    "package preview reports exact duplicates and writes nothing");
            StudyStore.Preview saved=store.importCards(id,incoming,now);
            require(saved.newCards==1&&store.importCards(id,incoming,now).newCards==0,"package repeat import adds no rows");
            List<StudyStore.Card> cards=store.cards(id,0);
            require(cards.size()==2&&cards.get(1).text.equals(new StudyText.Card("বাংলা প্রশ্ন","বাংলা উত্তর"))
                    &&cards.get(1).due==now&&cards.get(1).rung==0,"exact text added with new schedule, not Anki history");
            StudyStore.Card after=cards.get(0);
            require(after.id==reviewed.id&&after.due==reviewed.due&&after.rung==reviewed.rung
                    &&after.revision==reviewed.revision&&after.text.equals(existing),"destination reviewed card preserved exactly");
            try(Cursor r=store.getReadableDatabase().rawQuery("SELECT COUNT(*) FROM reviews WHERE card=?",
                    new String[]{Long.toString(after.id)})){
                require(r.moveToFirst()&&r.getInt(0)==1,"destination review event preserved");
            }
            require(Arrays.equals(initialSource,Files.readAllBytes(compat.toPath())),"exact package source remains unmodified");
        }finally{compat.delete();modern.delete();}
    }
    private void installAsset(String name,File target)throws IOException{
        try(InputStream input=getContext().getAssets().open("anki-package/"+name);
            java.io.OutputStream out=Files.newOutputStream(target.toPath())){
            byte[] bytes=new byte[8192];
            for(int n;(n=input.read(bytes))>=0;)out.write(bytes,0,n);
        }
    }
    private void require(boolean condition,String name){if(!condition)throw new AssertionError(name);checks++;}
    private static boolean named(View node,String text){
        if(node instanceof TextView&&text.contentEquals(((TextView)node).getText()))return true;
        if(node instanceof ViewGroup){ViewGroup group=(ViewGroup)node;
            for(int i=0;i<group.getChildCount();i++)if(named(group.getChildAt(i),text))return true;}
        return false;
    }
}
