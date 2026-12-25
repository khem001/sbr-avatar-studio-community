package com.sbr.avatar;
import java.util.concurrent.atomic.AtomicInteger;
public class StreamCompletionTest{
 static void check(boolean b){if(!b)throw new AssertionError();}
 public static void main(String[] args)throws Exception{
  StreamCompletion c=new StreamCompletion();check(!c.finish());
  AtomicInteger wins=new AtomicInteger();Thread[] workers=new Thread[16];
  for(int i=0;i<workers.length;i++){workers[i]=new Thread(()->{if(c.begin())wins.incrementAndGet();});workers[i].start();}
  for(Thread t:workers)t.join();check(wins.get()==1);check(c.finish());check(!c.finish());check(!c.begin());
  check(!StreamCompletion.startExpired(100,30099));check(StreamCompletion.startExpired(100,30100));check(!StreamCompletion.startExpired(100,99));
  StreamCompletion.FrameSchedule schedule=new StreamCompletion.FrameSchedule(30);
  long origin=12345,now=origin;
  for(int n=1;n<=108000;n++){
   long next=schedule.next(now);
   check(next==origin+(n*1000L+29)/30&&next>now&&(next-now==33||next-now==34));
   now=next;
  }
  check(now-origin==3600000);
  long hitch=now+123456,next=schedule.next(hitch);
  check(next>hitch&&next-hitch<=34);
  check(schedule.next(next)>next);
  AtomicInteger released=new AtomicInteger();
  StreamCompletion.release(()->{throw new IllegalStateException("failed callback removal");});
  StreamCompletion.release(()->{throw new LinkageError("failed native release");});
  StreamCompletion.release(()->released.incrementAndGet());check(released.get()==1);
  AtomicInteger deleted=new AtomicInteger();
  StreamCompletion.SidecarCleanup early=new StreamCompletion.SidecarCleanup(()->deleted.incrementAndGet());
  early.discard();check(deleted.get()==0);early.writerFinished();check(deleted.get()==1);
  early.discard();early.writerFinished();check(deleted.get()==1);
  StreamCompletion.SidecarCleanup late=new StreamCompletion.SidecarCleanup(()->deleted.incrementAndGet());
  late.writerFinished();check(deleted.get()==1);late.discard();check(deleted.get()==2);
  for(int i=0;i<100;i++){
   StreamCompletion.SidecarCleanup concurrent=new StreamCompletion.SidecarCleanup(()->deleted.incrementAndGet());
   Thread writer=new Thread(concurrent::writerFinished),discard=new Thread(concurrent::discard);
   writer.start();discard.start();writer.join();discard.join();check(deleted.get()==i+3);
  }
  System.out.println("Stream completion ownership, startup deadline, exact output cadence and deferred sidecar cleanup passed");
 }
}
