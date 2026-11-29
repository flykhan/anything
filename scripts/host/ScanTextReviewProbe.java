package dev.fastsearch.android;

public final class ScanTextReviewProbe {
    private static int checks;
    private static void require(boolean good){if(!good)throw new AssertionError("Failed assertion "+(checks+1));checks++;}
    public static void main(String[] args){
        for(String invalid:new String[]{null,"","\n  \t"}){
            try{new ScanTextReview(invalid);throw new AssertionError("Empty recognition accepted");}
            catch(IllegalArgumentException expected){checks++;}
        }
        String first="Line 1\nক্ষুদ্র পরীক্ষা";
        String edited=first+"\nAdded by the reviewer.";
        ScanTextReview review=new ScanTextReview(first);
        require(!review.changed(new StringBuilder(first)));
        require(review.changed(edited)&&review.changed(null));
        Object canceled=review.beginRetry();
        try{review.beginRetry();throw new AssertionError("Allowed concurrent retry");}
        catch(IllegalStateException expected){checks++;}
        require(!review.completeRetry(canceled,null)&&review.original().equals(first)&&review.changed(edited));
        Object empty=review.beginRetry();
        require(!review.completeRetry(canceled,"late text"));
        require(!review.completeRetry(empty,"\n\n ")&&review.original().equals(first));
        Object accepted=review.beginRetry();
        require(!review.completeRetry(null,"wrong token"));
        String second="Second reading\nবাংলা";
        require(review.completeRetry(accepted,second)&&review.original().equals(second));
        require(!review.completeRetry(accepted,"duplicate result")&&review.original().equals(second));
        require(!review.changed(second)&&review.changed(edited));
        System.out.println("PASS "+checks+" scanner text-review assertions");
    }
}
