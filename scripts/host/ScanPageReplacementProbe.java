package dev.fastsearch.android;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

final class ScanPageReplacementProbe {
    private static int checks;
    private static void require(boolean ok,String label){if(!ok)throw new AssertionError(label);checks++;}
    public static void main(String[] args){
        String original=new String("same"),same=new String("same");
        String first="first",third="third",fresh="new";
        var pages=new ArrayList<>(List.of(first,original,third));
        var cancel=ScanPageReplacement.track(pages,original);
        require(cancel.number()==2&&cancel.valid(pages),"pick exact page");
        cancel.cancel();
        require(!cancel.commit(pages,fresh)&&pages.get(1)==original,"cancel preserves original object");
        require(ScanPageReplacement.track(pages,same)==null,"similar pages are not interchangeable");
        var stale=ScanPageReplacement.track(pages,original);
        Collections.swap(pages,0,1);
        require(!stale.commit(pages,fresh)&&pages.get(0)==original&&pages.get(1)==first,"moved target cannot change its old slot");
        Collections.swap(pages,0,1);
        var replaced=ScanPageReplacement.track(pages,original);
        pages.set(1,same);
        require(!replaced.valid(pages)&&!replaced.commit(pages,fresh),"restored data with same value is still a different page");
        pages.set(1,original);
        var chosen=ScanPageReplacement.track(pages,original);
        require(!chosen.commit(pages,null)&&!chosen.commit(pages,original),"bad candidates do not apply");
        require(chosen.commit(pages,fresh)&&pages.size()==3&&pages.get(0)==first&&pages.get(1)==fresh&&pages.get(2)==third,
                "commit changes only selected slot");
        require(!chosen.commit(pages,original)&&pages.get(1)==fresh,"duplicate approval ignored");
        var full=new ArrayList<Object>();for(int i=0;i<32;i++)full.add(new Object());
        Object target=full.get(11),replacement=new Object(),neighbor=full.get(12);
        require(ScanPageReplacement.track(full,target).commit(full,replacement)
                &&full.size()==32&&full.get(11)==replacement&&full.get(12)==neighbor,"full draft can replace without adding");
        require(ScanPageReplacement.remaining(160,20,160)==20&&ScanPageReplacement.remaining(140,12,160)==32,
                "replacement uses previous page allocation");
        require(ScanPageReplacement.remaining(160,170,160)==0&&ScanPageReplacement.remaining(-1,0,160)==0,
                "invalid capacity input rejected");
        var quad=ScanPerspective.Quad.rectangle(42,120,62,43);
        var edited=new ScanPageTuning.Recipe(ScanPageTuning.Mode.BW,29,177,0,0,0,0,quad);
        var keep=ScanPageReplacement.cleanupFrom(edited);
        require(keep.mode==ScanPageTuning.Mode.BW&&keep.contrast==29&&keep.threshold==177,"keep selected cleanup");
        require(!keep.cropped()&&!keep.straightened()&&edited.corners==quad,"new framing starts fresh and old crop is unchanged");
        require(ScanPageReplacement.cleanupFrom(null).unchanged(),"default skips cleanup");
        System.out.println("PASS "+checks+" single-page replacement, no-append, identity/cancel, full draft and clean start checks.");
    }
}
