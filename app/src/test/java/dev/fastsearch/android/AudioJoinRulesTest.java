package dev.fastsearch.android;

import java.io.IOException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicBoolean;

public final class AudioJoinRulesTest {
    private static int checks;
    public static void main(String[] args)throws Exception{
        for(int rate:new int[]{44_100,48_000}){
            check(AudioJoinRules.time(0,rate)==0,"zero start");
            for(int at=1;at<=200_000;at++){
                long exact=(long)at*1024*1_000_000/rate;
                check(AudioJoinRules.time(at,rate)==exact,"sample-clock-derived endpoint, no cumulative error");
                AudioJoinRules.requireTime(exact,at,rate);
                AudioJoinRules.requireTime(exact+1,at,rate);
                AudioJoinRules.requireTime(exact-1,at,rate);
                if(at%1000==0){
                    int packet=at;reject(()->AudioJoinRules.requireTime(exact+2,packet,rate));
                }
            }
            reject(()->AudioJoinRules.requireTime(1,0,rate));
            reject(()->AudioJoinRules.requireTime(-1,0,rate));
            reject(()->AudioJoinRules.requireTime(AudioJoinRules.time(13,rate)-25,13,rate));
            reject(()->AudioJoinRules.requireTime(AudioJoinRules.time(12,rate),13,rate));
        }
        reject(()->AudioJoinRules.requireCount(0));reject(()->AudioJoinRules.requireCount(200_001));
        AudioJoinRules.requireCount(200_000);
        check(AudioJoinRules.time(13+18,48_000)==661_333L,
                "single global clock at seam");
        AudioJoinControl canceled=new AudioJoinControl();
        check(canceled.cancel(),"pre-publish cancellation wins");
        reject(canceled::check);reject(canceled::beginPublish);
        AudioJoinControl saving=new AudioJoinControl();
        saving.beginPublish();check(!saving.cancel(),"publication already owns commit");
        for(int i=0;i<128;i++){
            AudioJoinControl control=new AudioJoinControl();
            CountDownLatch start=new CountDownLatch(1);
            AtomicBoolean canceledFirst=new AtomicBoolean(),publishFirst=new AtomicBoolean();
            Thread cancel=new Thread(()->{await(start);canceledFirst.set(control.cancel());});
            Thread publish=new Thread(()->{
                await(start);try{control.beginPublish();publishFirst.set(true);}catch(IOException expected){}
            });
            cancel.start();publish.start();start.countDown();cancel.join();publish.join();
            check(canceledFirst.get()!=publishFirst.get(),"only cancel or publish may win the race");
        }
        System.out.println("PASS "+checks+" AAC timeline and cancel/publish checks");
    }
    private static void await(CountDownLatch start){
        try{start.await();}catch(InterruptedException interrupted){throw new AssertionError(interrupted);}
    }
    private static void check(boolean value,String label){
        if(!value)throw new AssertionError(label);checks++;
    }
    private static void reject(Task task)throws Exception{
        try{task.run();throw new AssertionError("unexpected acceptance");}catch(IOException expected){checks++;}
    }
    private interface Task{void run()throws Exception;}
}
