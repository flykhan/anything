package dev.fastsearch.android;

/** Bounded plain text, never a terminal emulator, escape-sequence handler or saved log. */
final class TerminalTranscript {
    private static final int TEXT=0,ESCAPE=1,CSI=2,OSC=3,OSC_ESC=4;
    private final StringBuilder text=new StringBuilder();
    private int parse=TEXT,escapeLength;
    private boolean clipped,sawCr;
    private int change;

    synchronized void append(CharSequence chunk){
        for(int i=0;i<chunk.length();i++)accept(chunk.charAt(i));
        if(text.length()>TerminalPolicy.MAX_OUTPUT){
            int cut=text.length()-TerminalPolicy.MAX_OUTPUT;
            if(cut<text.length()&&Character.isLowSurrogate(text.charAt(cut)))cut++;
            text.delete(0,cut);clipped=true;
        }
    }
    private void accept(char c){
        if(parse!=TEXT){
            // A huge unterminated control sequence must never eat the rest of the session.
            if(++escapeLength>512){parse=TEXT;return;}
            if(parse==ESCAPE){parse=c=='['?CSI:c==']'?OSC:TEXT;return;}
            if(parse==CSI){if(c>=0x40&&c<=0x7e)parse=TEXT;return;}
            if(parse==OSC){if(c==7)parse=TEXT;else if(c==27)parse=OSC_ESC;return;}
            parse=c=='\\'?TEXT:OSC;return;
        }
        if(c==27){escapeLength=0;parse=ESCAPE;return;}
        // Some tools use CR progress updates. Render as text, no cursor moves/history injection.
        if(c=='\r'){text.append('\n');sawCr=true;change++;return;}
        if(c=='\n'&&sawCr){sawCr=false;return;}
        sawCr=false;
        if(c=='\n'||c=='\t'||(c>=32&&c!=127&&!(c>=0x80&&c<=0x9f)
                &&!(c>=0x202a&&c<=0x202e)&&!(c>=0x2066&&c<=0x2069))){
            text.append(c);change++;
        }
    }
    synchronized int version(){return change;}
    synchronized String read(){return (clipped?"[Older output was dropped.]\n":"")+text;}
    synchronized void clear(){
        text.setLength(0);clipped=false;sawCr=false;parse=TEXT;escapeLength=0;change++;
    }
}
