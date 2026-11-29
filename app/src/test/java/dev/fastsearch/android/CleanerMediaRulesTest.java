package dev.fastsearch.android;

/** Host-only policy and receipt tests; no MediaStore or user files. */
public final class CleanerMediaRulesTest {
    private static int assertions;
    private static final String ROOT="/storage/emulated/0";
    private static final String FILE=ROOT+"/Pictures/Copies/Photo (1).jpg";
    private static final String TRASHED=ROOT+"/Pictures/Copies/.trashed-123-Photo (1).jpg";

    public static void main(String[] args){
        for(String path:new String[]{"DCIM/Camera/Party.png","Movies/Trip (1).mp4",
                "Music/Copy 2.m4a","Download/photo.jpeg","Podcasts/Café.mp3","Pictures/trashcan.png"}){
            check(CleanerMediaRules.publicMediaPath(ROOT+"/"+path,ROOT),"ordinary public media path");
        }
        for(String path:new String[]{"Android/media/chat/Photo.jpg","Download/backup_2021/img.jpg",
                "Pictures/Originals/Test.png","Pictures/.hidden/file.jpg","Pictures/test.jpg.bak",
                "Pictures/.trashed-9-Test.jpg","Pictures/Recovery/keep.jpg","Pictures/secure/file.jpg",
                "Pictures/../other.jpg","Pictures//a.jpg","Pictures/folder\\x.jpg","Pictures/a\u202Eb.jpg",
                "Pictures/Trash/file.jpg","Pictures/Important-file.jpg","Pictures/$RECYCLE/photo.jpg",
                "/Pictures/a.jpg","image.jpg"}){
            check(!CleanerMediaRules.publicMediaPath(ROOT+"/"+path,ROOT),"excluded or ambiguous path");
        }
        check(!CleanerMediaRules.publicMediaPath("/storage/emulated/01/Pictures/A.jpg",ROOT),"must use selected volume boundary");
        check(CleanerMediaRules.publicMediaPath("/storage/1122-3344/Music/song.mp3","/storage/1122-3344"),
                "removable volume explicitly identified by Android");
        check(usable(FILE,FILE,"Photo (1).jpg","Photo (1).jpg",543,543,51,5,8,0,0,0,true),"one ordinary MediaStore row");
        check(!usable(FILE,FILE+"2","Photo (1).jpg","Photo (1).jpg",543,543,51,5,8,0,0,0,true),"wrong physical path");
        check(!usable(FILE,FILE,"Photo (1).jpg","picture.jpg",543,543,51,5,8,0,0,0,true),"wrong display name");
        check(!usable(FILE,FILE,"Photo (1).jpg","Photo (1).jpg",543,544,51,5,8,0,0,0,true),"wrong provider size");
        check(!usable(FILE,FILE,"Photo (1).jpg","Photo (1).jpg",543,543,0,5,8,0,0,0,true),"invalid row ID");
        check(!usable(FILE,FILE,"Photo (1).jpg","Photo (1).jpg",543,543,51,0,8,0,0,0,true),"no identity generation");
        check(!usable(FILE,FILE,"Photo (1).jpg","Photo (1).jpg",543,543,51,5,2,0,0,0,true),"older row generation");
        check(!usable(FILE,FILE,"Photo (1).jpg","Photo (1).jpg",543,543,51,5,8,1,0,0,true),"pending media");
        check(!usable(FILE,FILE,"Photo (1).jpg","Photo (1).jpg",543,543,51,5,8,0,1,0,true),"already trashed media");
        check(!usable(FILE,FILE,"Photo (1).jpg","Photo (1).jpg",543,543,51,5,8,0,0,1,true),"favorited media");
        check(!usable(FILE,FILE,"Photo (1).jpg","Photo (1).jpg",543,543,51,5,8,0,0,0,false),"incomplete provider metadata");
        check(trash("vol-A","vol-A",5,5,51,51,FILE,TRASHED,0,1),"verified trash transition");
        check(!trash("vol-A","vol-B",5,5,51,51,FILE,TRASHED,0,1),"provider database changed");
        check(!trash("vol-A","vol-A",5,6,51,51,FILE,TRASHED,0,1),"reused provider row");
        check(!trash("vol-A","vol-A",5,5,51,52,FILE,TRASHED,0,1),"wrong row");
        check(!trash("vol-A","vol-A",5,5,51,51,FILE,FILE,0,1),"path not moved");
        check(!trash("vol-A","vol-A",5,5,51,51,FILE,TRASHED,0,0),"not actually trashed");
        check(!trash("vol-A","vol-A",5,5,51,51,FILE,null,0,1),"unknown rather than success");
        check(!trash("vol-A","vol-A",5,5,51,51,FILE,TRASHED,1,1),"pending not verified");
        String originalName="Photo (1).jpg";
        check(CleanerMediaRules.generatedTrashPath(ROOT,FILE,originalName,TRASHED,originalName,123),
                "exact same-parent Android Trash display name and row expiry");
        for(String path:new String[]{FILE,"/data/media/0/Pictures/Copies/.trashed-123-Photo (1).jpg",
                "/storage/emulated/1/Pictures/Copies/.trashed-123-Photo (1).jpg",
                ROOT+"/Pictures/Other/.trashed-123-Photo (1).jpg",
                ROOT+"/Pictures/Copies/../Copies/.trashed-123-Photo (1).jpg",
                ROOT+"/Pictures/Copies//.trashed-123-Photo (1).jpg",
                ROOT+"/Pictures/Copies/.pending-123-Photo (1).jpg",
                ROOT+"/Pictures/Copies/.trashed-0123-Photo (1).jpg",
                ROOT+"/Pictures/Copies/.trashed-123-photo (1).jpg",
                ROOT+"/Pictures/Copies/.trashed-123-Photo (2).jpg",
                ROOT+"/Pictures/Copies/.trashed-123-Photo (1).jpg/other",null}){
            check(!CleanerMediaRules.generatedTrashPath(ROOT,FILE,originalName,path,originalName,123),"reject spoofed Trash path");
        }
        check(!CleanerMediaRules.generatedTrashPath(ROOT,FILE,originalName,TRASHED,"Unrelated.jpg",123),"row name disagrees");
        check(!CleanerMediaRules.generatedTrashPath(ROOT,FILE,originalName,TRASHED,originalName,124),"row expiry differs from generated leaf");
        check(!CleanerMediaRules.generatedTrashPath(ROOT,FILE,originalName,TRASHED,originalName,0),"missing row expiry");
        String overlong=new String(new char[250]).replace('\0','p')+".jpg";
        String dir=ROOT+"/Pictures/Copies/";
        check(!CleanerMediaRules.generatedTrashPath(ROOT,dir+overlong,overlong,dir+".trashed-123-"+overlong,overlong,123),
                "shortening required; do not infer hidden path");
        check(CleanerMediaRules.receiptObservationUnchanged(true,"db-before","db-before"),"exact row and volume version unchanged after pin");
        check(!CleanerMediaRules.receiptObservationUnchanged(false,"db-before","db-before"),"changed or disappeared typed row remains unknown");
        check(!CleanerMediaRules.receiptObservationUnchanged(true,"db-before","db-rebuilt"),"database changed after physical evidence");
        check(!CleanerMediaRules.receiptObservationUnchanged(true,"",""),"no empty provider version proof");
        System.out.println("PASS "+assertions+" duplicate MediaStore Trash policy checks");
    }
    private static boolean usable(String ep,String ap,String en,String an,long es,long as,long id,long a,long u,int p,int t,int f,boolean m){
        return CleanerMediaRules.usableRow(ep,ap,en,an,es,as,id,a,u,p,t,f,m);
    }
    private static boolean trash(String ev,String v,long ea,long a,long ei,long i,String ep,String p,int pending,int t){
        return CleanerMediaRules.verifiedTrash(ev,v,ea,a,ei,i,ep,p,pending,t);
    }
    private static void check(boolean outcome,String description){
        if(!outcome)throw new AssertionError(description);assertions++;
    }
}
