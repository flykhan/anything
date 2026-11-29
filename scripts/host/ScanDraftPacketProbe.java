package dev.fastsearch.android;

import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.zip.*;

final class ScanDraftPacketProbe {
    private static int checks;
    interface Io {void run()throws IOException;}
    private static void require(boolean valid,String description){
        if(!valid)throw new AssertionError(description);checks++;
    }
    private static void fails(Io call,String description)throws Exception{
        try{call.run();throw new AssertionError(description);}catch(IOException intended){checks++;}
    }
    public static void main(String[] args)throws Exception{
        Path root=Path.of(args[0]),work=Files.createDirectory(root.resolve("cache")),library=root.resolve("library");
        File first=root.resolve("source-a.jpg").toFile(),second=root.resolve("source-b.png").toFile(),mark=root.resolve("mark.png").toFile();
        byte[] originalA=new byte[190123],originalB=new byte[80072],originalMark=new byte[501];
        Random random=new Random(2981);
        random.nextBytes(originalA);random.nextBytes(originalB);random.nextBytes(originalMark);
        Files.write(first.toPath(),originalA);Files.write(second.toPath(),originalB);Files.write(mark.toPath(),originalMark);
        var crop=ScanPerspective.Quad.of(67,42,951,63,924,958,91,916);
        var straight=new ScanPageTuning.Recipe(ScanPageTuning.Mode.BW,39,173,0,0,0,0,crop);
        var color=new ScanPageTuning.Recipe(ScanPageTuning.Mode.COLOR,17,165,198,111,126,69);
        List<ScanDraftPacket.Entry> source=List.of(new ScanDraftPacket.Entry(second,3,straight,mark,new float[]{.18f,.73f,.3f,.8f}),
                new ScanDraftPacket.Entry(first,2,color,null,null));
        File shelf=library.toFile();
        var saved=ScanDraftPacket.save(shelf,"বাংলা draft",source,()->{});
        var items=ScanDraftPacket.list(shelf,()->{});
        require(items.size()==1&&items.get(0).id.equals(saved.id)&&items.get(0).pages==2,"enumeration");
        require("বাংলা draft".equals(items.get(0).name),"localized name");
        var reopened=ScanDraftPacket.restore(shelf,saved.id,work.toFile(),()->{});
        require(reopened.entries.size()==2,"page count");
        var page=reopened.entries.get(0);var later=reopened.entries.get(1);
        require(page.turns==3&&later.turns==2,"ordered rotations");
        require(page.tuning.mode==ScanPageTuning.Mode.BW&&page.tuning.threshold==173&&page.tuning.contrast==39,"black and white levels");
        require(later.tuning.mode==ScanPageTuning.Mode.COLOR&&later.tuning.left==198&&later.tuning.bottom==69,"rect crop preserved");
        for(int i=0;i<4;i++)require(page.tuning.corners.x(i)==crop.x(i)&&page.tuning.corners.y(i)==crop.y(i),"quadrilateral coordinate "+i);
        require(Arrays.equals(Files.readAllBytes(page.photo.toPath()),originalB)&&Arrays.equals(Files.readAllBytes(later.photo.toPath()),originalA),"source byte hashes in order");
        require(Arrays.equals(Files.readAllBytes(page.markFile.toPath()),originalMark)&&page.mark[1]==.73f&&page.mark[3]==.8f,"mark bytes and placement");
        Files.write(page.photo.toPath(),new byte[]{2,3,4});
        ScanDraftPacket.dropWorkspace(reopened.directory);
        var next=ScanDraftPacket.restore(shelf,saved.id,work.toFile(),()->{});
        require(Arrays.equals(Files.readAllBytes(next.entries.get(0).photo.toPath()),originalB),"mutating the workspace never alters saved bytes");
        ScanDraftPacket.dropWorkspace(next.directory);
        int[] cancel={0};
        fails(()->ScanDraftPacket.save(shelf,"Interrupted",source,()->{
            if(++cancel[0]==4)throw new InterruptedIOException("user canceled");
        }),"partial save must not publish");
        require(ScanDraftPacket.list(shelf,()->{}).size()==1,"abort preserved committed draft");
        cancel[0]=0;
        fails(()->ScanDraftPacket.restore(shelf,saved.id,work.toFile(),()->{
            if(++cancel[0]==4)throw new InterruptedIOException("user canceled");
        }),"partial restore must not publish");
        try(var dirs=Files.list(work)){require(dirs.findAny().isEmpty(),"canceled restore cleaned workspace");}
        Files.write(library.resolve("draft-aborted.partial"),new byte[]{1});
        require(ScanDraftPacket.list(shelf,()->{}).size()==1&&!Files.exists(library.resolve("draft-aborted.partial")),"process-death staging cleanup");
        require(Arrays.equals(originalA,Files.readAllBytes(first.toPath()))&&Arrays.equals(originalB,Files.readAllBytes(second.toPath())),"no imported originals changed");

        // Corrupt the media while keeping a structurally valid ZIP and unchanged manifest.
        Path committed=library.resolve(saved.id+".scan"),tampered=root.resolve("tampered.scan");
        try(ZipFile zip=new ZipFile(committed.toFile());ZipOutputStream out=new ZipOutputStream(Files.newOutputStream(tampered))){
            var all=zip.entries();
            while(all.hasMoreElements()){
                ZipEntry entry=all.nextElement();byte[] bytes=zip.getInputStream(entry).readAllBytes();
                if(entry.getName().equals("page-1.img"))bytes[bytes.length-1]^=1;
                out.putNextEntry(new ZipEntry(entry.getName()));out.write(bytes);out.closeEntry();
            }
        }
        Files.move(tampered,committed,StandardCopyOption.REPLACE_EXISTING);
        fails(()->ScanDraftPacket.restore(shelf,saved.id,work.toFile(),()->{}),"asset mismatch detected despite valid ZIP");
        try(var dirs=Files.list(work)){require(dirs.findAny().isEmpty(),"failed integrity cleanup");}
        fails(()->ScanDraftPacket.delete(shelf,"../source-a"),"reject non-UUID paths");
        require(Files.exists(first.toPath()),"path rejection preserved source");
        Files.write(committed,new byte[]{4,8,9});
        require(ScanDraftPacket.list(shelf,()->{}).get(0).damaged,"damaged manifest stays visible for cleanup");
        for(int i=1;i<ScanDraftPacket.MAX_DRAFTS;i++)ScanDraftPacket.save(shelf,"draft "+i,source,()->{});
        fails(()->ScanDraftPacket.save(shelf,"over quota",source,()->{}),"explicit quota");
        require(ScanDraftPacket.list(shelf,()->{}).size()==ScanDraftPacket.MAX_DRAFTS,"never silently evict drafts");
        ScanDraftPacket.delete(shelf,saved.id);
        require(ScanDraftPacket.list(shelf,()->{}).size()==ScanDraftPacket.MAX_DRAFTS-1,"specific delete");
        require(Files.exists(first.toPath())&&Files.exists(second.toPath())&&Files.exists(mark.toPath()),"delete only app-owned packet");
        System.out.println("PASS "+checks+" reversible draft snapshot, integrity, exact settings, process-death recovery, capacity and cancellation checks.");
    }
}
