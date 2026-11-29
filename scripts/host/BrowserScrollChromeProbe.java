package dev.fastsearch.android;

final class BrowserScrollChromeProbe {
    private static int checks;
    private static final BrowserScrollChrome c=new BrowserScrollChrome(10,60,36,12);
    private static void expect(BrowserScrollChrome.Change wanted,BrowserScrollChrome.Change actual,String reason){
        if(wanted!=actual)throw new AssertionError(reason+": "+actual);
        checks++;
    }
    private static void swipe(int finger,int from,int... points){
        c.begin(0,100);c.move(1,100+finger);
        for(int y:points){c.scrolled(from,y);from=y;}
    }
    public static void main(String[] args){
        c.scrolled(0,600);
        expect(BrowserScrollChrome.Change.NONE,c.finish(false,600),"programmatic scroll ignored");
        swipe(-70,0,24,45,60);
        expect(BrowserScrollChrome.Change.HIDE,c.finish(false,60),"owned vertical swipe past hide threshold");
        swipe(-80,0,59);
        expect(BrowserScrollChrome.Change.NONE,c.finish(false,59),"hide has its own threshold");
        swipe(50,100,80,63);
        expect(BrowserScrollChrome.Change.SHOW,c.finish(true,63),"up-page swipe uses lower reveal threshold");
        swipe(50,100,65);
        expect(BrowserScrollChrome.Change.NONE,c.finish(true,65),"short reverse swipe leaves bar stable");
        swipe(40,34,10);
        expect(BrowserScrollChrome.Change.SHOW,c.finish(true,10),"reveal near top without overscroll");
        swipe(50,150,114);
        expect(BrowserScrollChrome.Change.NONE,c.finish(false,114),"reverse swipe does not hide visible controls");
        swipe(-90,0,100);
        expect(BrowserScrollChrome.Change.NONE,c.finish(true,100),"continuing deeper leaves controls collapsed");
        c.begin(0,100);c.move(80,98);c.move(81,-200);c.scrolled(0,300);
        expect(BrowserScrollChrome.Change.NONE,c.finish(false,300),"horizontal axis locks out later scroll");
        c.begin(0,100);c.move(1,96);c.scrolled(0,200);
        expect(BrowserScrollChrome.Change.NONE,c.finish(false,200),"tiny gesture jitter is not a scroll");
        swipe(-100,0,98);
        c.cancel();
        expect(BrowserScrollChrome.Change.NONE,c.finish(false,98),"pinch or canceled gesture fails closed");
        swipe(-90,10,80);
        c.move(1,55);c.scrolled(80,70);
        expect(BrowserScrollChrome.Change.NONE,c.finish(false,70),"direction reversal clears accumulated accidental hide");
        swipe(-100,100,0);
        expect(BrowserScrollChrome.Change.NONE,c.finish(false,0),"scroll opposite to finger does not consume distance");
        swipe(-100,0,70);
        expect(BrowserScrollChrome.Change.HIDE,c.finish(false,70),"first transition in gesture");
        expect(BrowserScrollChrome.Change.NONE,c.finish(false,70),"no duplicate transition after gesture end");
        swipe(75,200,150,165);
        expect(BrowserScrollChrome.Change.SHOW,c.finish(true,165),"viewport movement opposite finger is ignored");
        swipe(-100,Integer.MIN_VALUE,Integer.MAX_VALUE);
        expect(BrowserScrollChrome.Change.HIDE,c.finish(false,Integer.MAX_VALUE),"distance arithmetic saturates safely");
        System.out.println("PASS "+checks+" browser scroll chrome policy checks");
    }
}
