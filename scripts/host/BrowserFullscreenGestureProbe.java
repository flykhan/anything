package dev.fastsearch.android;

final class BrowserFullscreenGestureProbe {
    private static int checks;
    private static void expect(boolean ok,String label){
        if(!ok)throw new AssertionError(label);checks++;
    }
    public static void main(String[] args){
        Object page=new Object(), other=new Object();
        BrowserFullscreenGesture<Object> gate=new BrowserFullscreenGesture<>(14);
        expect(gate.take(0)==null,"no request without input");
        gate.down(page,1,0,0,100);gate.up(1,8,8,120);
        expect(gate.take(121)==page,"real tap binds exact original page token");
        expect(gate.take(122)==null,"accepted authorization is single use");
        gate.down(page,1,0,0,100);gate.up(1,0,0,100);
        expect(gate.take(1001)==null,"stale touch expires");
        gate.down(page,1,0,0,100);gate.up(1,0,0,99);
        expect(gate.take(101)==null,"wrong time order rejected");
        gate.down(page,1,0,0,100);gate.up(1,0,0,601);
        expect(gate.take(602)==null,"long press does not grant");
        gate.down(page,0,0,0,100);gate.up(0,0,0,120);
        expect(gate.take(120)==null,"default/nonphysical device ID does not grant");
        gate.down(page,1,0,0,100);gate.up(2,0,0,120);
        expect(gate.take(121)==null,"distinct device cannot complete existing tap");
        gate.down(page,1,0,0,100);gate.move(1,200,0);gate.up(1,0,0,120);
        expect(gate.take(121)==null,"drag back within tap bounds stays refused");
        gate.down(page,1,0,0,100);gate.up(1,10,11,120);
        expect(gate.take(121)==null,"tap uses radial slop");
        gate.down(page,1,0,0,100);gate.cancel();gate.up(1,0,0,120);
        expect(gate.take(121)==null,"canceled gesture or pointer cannot resume");
        gate.down(null,1,0,0,100);gate.up(1,0,0,120);
        expect(gate.take(121)==null,"ineligible page can't be armed");
        gate.down(page,1,Float.NaN,0,100);gate.up(1,0,0,120);
        expect(gate.take(121)==null,"non-finite geometry fails closed");
        gate.key(other,100);expect(gate.take(101)==other,"trusted hardware key binds current page");
        gate.key(other,100);expect(gate.take(99)==null,"future event not accepted");
        gate.key(other,100);gate.cancel();expect(gate.take(101)==null,"lifecycle clearance invalidates pending key");
        gate.key(other,100);gate.down(page,1,0,0,110);gate.up(1,0,0,120);
        expect(gate.take(121)==page,"new input replaces rather than multiplying tokens");
        System.out.println("PASS "+checks+" browser fullscreen gesture policy checks");
    }
}
