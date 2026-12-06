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
  System.out.println("Stream completion ownership and startup deadline passed");
 }
}
