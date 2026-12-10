package com.sbr.avatar;
import java.io.*;
import java.net.SocketTimeoutException;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
public final class HubDirectDeadlineTest {
 static void check(boolean ok){if(!ok)throw new AssertionError();}
 public static void main(String[] args)throws Exception{
  for(int i=0;i<20;i++)check(HubDirectDeadline.run(2000,()->true,p->7)==7);
  CountDownLatch started=new CountDownLatch(1),release=new CountDownLatch(1),exited=new CountDownLatch(1);
  AtomicBoolean lateAllowed=new AtomicBoolean(true);
  long start=System.nanoTime();
  try{
   try{HubDirectDeadline.run(150,()->true,p->{started.countDown();for(;;){try{release.await();break;}catch(InterruptedException ignored){}}lateAllowed.set(p.getAsBoolean());exited.countDown();return 99;});throw new AssertionError("late result accepted");}
   catch(SocketTimeoutException expected){}
   check(started.getCount()==0);check(TimeUnit.NANOSECONDS.toMillis(System.nanoTime()-start)<3000);
   try{HubDirectDeadline.run(1000,()->true,p->1);throw new AssertionError("overlapping network worker");}catch(IOException e){check("Direct network worker busy".equals(e.getMessage()));}
  }finally{release.countDown();}
  check(exited.await(2,TimeUnit.SECONDS));check(!lateAllowed.get());
  long end=System.nanoTime()+TimeUnit.SECONDS.toNanos(2);
  for(;;){try{check(HubDirectDeadline.run(1000,()->true,p->3)==3);break;}catch(IOException e){if(!"Direct network worker busy".equals(e.getMessage())||System.nanoTime()>=end)throw e;Thread.sleep(10);}}
  try{HubDirectDeadline.run(1000,()->false,p->{throw new AssertionError("revoked request started");});throw new AssertionError("revoked request accepted");}catch(InterruptedIOException expected){}
  HubDirectRecoveryGate gate=new HubDirectRecoveryGate();
  check(gate.pendingDelay(100)==-1);gate.failed("old",160,100);
  check(gate.blockedDelay("old",100)==61);check(gate.blockedDelay("new",100)==-1);
  check(gate.pendingDelay(159)==2);check(gate.blockedDelay("old",160)==-1);
  gate.failed("expired",100,100);check(gate.pendingDelay(100)==-1);
  gate.failed("another",150,100);gate.clear();check(gate.pendingDelay(100)==-1);
  System.out.println("Direct absolute deadline, isolated late result and finite recovery gate checks passed");
 }
}
