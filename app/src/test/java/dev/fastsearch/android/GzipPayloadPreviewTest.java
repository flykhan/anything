package dev.fastsearch.android;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Arrays;
import java.util.Random;
import java.util.zip.CRC32;
import java.util.zip.GZIPOutputStream;

/** Synthetic wire fixtures; no files extracted or archive paths honored. */
public final class GzipPayloadPreviewTest {
    private static Path file;
    private static int assertions;

    public static void main(String[] args)throws Exception{
        file=Files.createTempFile("gzip-payload-test-", ".gz");
        try{accepted();refusals();limitsAndCancel();}
        finally{Files.deleteIfExists(file);}
        System.out.println("PASS "+assertions+" bounded GZIP payload assertions");
    }

    private static void accepted()throws Exception{
        byte[] plain="বাংলা\r\nExact UTF-8 fixture".getBytes(StandardCharsets.UTF_8);
        byte[] sample=gzip(plain);
        check(Arrays.equals(plain,decode(sample)),"exact decoded contents include Unicode and original line endings");
        check(decode(gzip(new byte[0])).length==0,"empty payload is valid");
        byte[] large=new byte[140000];
        new Random(31).nextBytes(large);
        check(Arrays.equals(large,decode(gzip(large))),"several compressed and decoded buffers");
        byte[] optional=withHeader(sample);
        check(Arrays.equals(plain,decode(optional)),"valid extra fields, unsafe filename, comment and header CRC are ignored as metadata");
        check(Arrays.equals(optional,Files.readAllBytes(file)),"preview does not change the input");
    }

    private static void refusals()throws Exception{
        byte[] valid=gzip("checksum".getBytes(StandardCharsets.UTF_8));
        byte[] bad=valid.clone();bad[0]=0;
        refused(GzipPayloadPreview.Cause.HEADER,bad,"bad magic");
        bad=valid.clone();bad[2]=7;
        refused(GzipPayloadPreview.Cause.HEADER,bad,"unsupported compression method");
        bad=valid.clone();bad[3]=(byte)0x80;
        refused(GzipPayloadPreview.Cause.HEADER,bad,"reserved bits");
        bad=withHeader(valid);bad[24]^=1; // optional header bytes, not payload
        refused(GzipPayloadPreview.Cause.HEADER,bad,"header CRC is verified");
        bad=valid.clone();bad[bad.length-8]^=1;
        refused(GzipPayloadPreview.Cause.CHECKSUM,bad,"wrong data CRC");
        bad=valid.clone();bad[bad.length-4]^=1;
        refused(GzipPayloadPreview.Cause.TRAILER,bad,"declared decoded length must match");
        bad=join(valid,valid);
        refused(GzipPayloadPreview.Cause.TRAILER,bad,"concatenated members are not silently shown as one");
        refused(GzipPayloadPreview.Cause.TRAILER,join(join(Arrays.copyOf(valid,valid.length-8),new byte[]{0}),
                Arrays.copyOfRange(valid,valid.length-8,valid.length)),"extra bytes after DEFLATE are refused");
        bad=new byte[70_000];Arrays.fill(bad,(byte)'x');System.arraycopy(valid,0,bad,0,10);bad[3]=8;
        refused(GzipPayloadPreview.Cause.HEADER,bad,"unterminated optional name cannot scan past 64 KiB");
        refused(GzipPayloadPreview.Cause.HEADER,Arrays.copyOf(valid,10),"truncated file");
    }

    private static void limitsAndCancel()throws Exception{
        byte[] valid=gzip(new byte[]{1,2,3});
        byte[] bad=valid.clone();bad[bad.length-4]=1;bad[bad.length-1]=2;
        refused(GzipPayloadPreview.Cause.LIMIT,bad,"advertised decoded length over 32 MiB rejected");
        Files.write(file,valid);
        try(FileChannel growing=FileChannel.open(file,StandardOpenOption.WRITE)){
            growing.write(ByteBuffer.wrap(new byte[]{1}),GzipPayloadPreview.MAX_BYTES);
        }
        try(FileChannel channel=FileChannel.open(file)){
            try{GzipPayloadPreview.inspect(channel);throw new AssertionError("compressed source limit");}
            catch(GzipPayloadPreview.Refused expected){check(expected.cause==GzipPayloadPreview.Cause.LIMIT,"compressed source cap");}
        }
        Files.write(file,gzip(new byte[96_000]));
        try(FileChannel channel=FileChannel.open(file)){
            GzipPayloadPreview.Plan plan=GzipPayloadPreview.inspect(channel);
            try{
                GzipPayloadPreview.inflate(channel,plan,new OutputStream(){
                    @Override public void write(int value){}
                    @Override public void write(byte[] payload,int start,int length){Thread.currentThread().interrupt();}
                });
                throw new AssertionError("missing cancellation");
            }catch(IOException canceled){
                check(!(canceled instanceof GzipPayloadPreview.Refused)&&Thread.currentThread().isInterrupted(),"cancel after first output block");
            }finally{Thread.interrupted();}
        }
    }

    private static byte[] decode(byte[] input)throws Exception{
        Files.write(file,input);
        ByteArrayOutputStream privateBuffer=new ByteArrayOutputStream();
        try(FileChannel channel=FileChannel.open(file)){
            GzipPayloadPreview.Plan plan=GzipPayloadPreview.inspect(channel);
            GzipPayloadPreview.inflate(channel,plan,privateBuffer);
            if(plan.decoded!=privateBuffer.size())throw new AssertionError("plan");
        }
        return privateBuffer.toByteArray();
    }

    private static void refused(GzipPayloadPreview.Cause expected,byte[] input,String label)throws Exception{
        try{decode(input);}catch(GzipPayloadPreview.Refused refused){check(refused.cause==expected,label);return;}
        throw new AssertionError(label);
    }

    private static byte[] gzip(byte[] clear)throws IOException{
        ByteArrayOutputStream result=new ByteArrayOutputStream();
        try(GZIPOutputStream gzip=new GZIPOutputStream(result)){gzip.write(clear);}
        return result.toByteArray();
    }

    private static byte[] withHeader(byte[] member)throws IOException{
        byte[] header=Arrays.copyOf(member,10);header[3]=30;
        ByteArrayOutputStream longHeader=new ByteArrayOutputStream();
        longHeader.write(header);longHeader.write(new byte[]{2,0,19,20});
        longHeader.write("../private.txt".getBytes(StandardCharsets.US_ASCII));longHeader.write(0);
        longHeader.write("unused-comment".getBytes(StandardCharsets.US_ASCII));longHeader.write(0);
        CRC32 crc=new CRC32();crc.update(longHeader.toByteArray());
        longHeader.write((int)(crc.getValue()&255));longHeader.write((int)(crc.getValue()>>8&255));
        return join(longHeader.toByteArray(),Arrays.copyOfRange(member,10,member.length));
    }

    private static byte[] join(byte[] a,byte[] b){
        byte[] result=Arrays.copyOf(a,a.length+b.length);System.arraycopy(b,0,result,a.length,b.length);return result;
    }
    private static void check(boolean condition,String label){assertions++;if(!condition)throw new AssertionError(label);}
}
