package dev.fastsearch.android;

final class BrowserFullscreenAssistanceProbe {
    private static int checks;
    private static void expect(boolean condition,String label){
        if(!condition)throw new AssertionError(label);checks++;
    }
    public static void main(String[] args){
        Object original=new Object(),other=new Object();
        BrowserFullscreenAssistance<Object> token=new BrowserFullscreenAssistance<>();
        expect(token.take(1)==null,"untapped page never gets a native prompt");
        token.arm(original,100);
        expect(token.take(100)==original,"native opt-in binds exact original page identity");
        expect(token.take(101)==null,"one opportunity only, even after you decline the review");
        token.arm(original,200);
        expect(token.take(200+BrowserFullscreenAssistance.ARM_MILLIS)==null,"boundary expires closed");
        token.arm(original,200);
        expect(token.take(199+BrowserFullscreenAssistance.ARM_MILLIS)==original,"before expiry still available");
        token.arm(original,200);
        expect(token.take(100)==null,"clock cannot run before authorization");
        token.arm(original,200);token.clear();
        expect(token.take(201)==null,"navigation, Back or pause revoke");
        token.arm(original,200);token.arm(other,201);
        expect(token.take(202)==other&&token.take(203)==null,"single slot replaces, never queues");
        token.arm(null,201);expect(token.take(202)==null,"ineligible page cannot be armed");
        token.arm(original,-1);expect(token.take(202)==null,"invalid time rejected");
        System.out.println("PASS "+checks+" explicit fullscreen review policy checks");
    }
}
