package com.sbr.avatar;
public final class LiveCreatorJournalTest {
 private static void check(boolean ok){if(!ok)throw new AssertionError();}
 public static void main(String[] args){
  LiveCreatorJournal j=new LiveCreatorJournal();check(j.snapshot().events.isEmpty());
  long a=j.begin("draft.patch",1);j.running(a,false,2);j.local(a,true,3);check(j.snapshot().active);check(j.snapshot().phase.equals("local_ok"));
  j.acknowledged(a,4);check(!j.snapshot().active);check(j.snapshot().events.size()==4);check(j.snapshot().acknowledged==1&&j.snapshot().elapsed(100)==3);
  long b=j.begin("draft.preview",5);j.running(b,true,6);check(j.snapshot().phase.equals("cached"));j.local(b,false,7);j.interrupt(8);check(j.snapshot().phase.equals("unconfirmed"));
  j.acknowledged(b,9);check(j.snapshot().phase.equals("unconfirmed"));check(j.snapshot().unconfirmed==1&&j.snapshot().localErrors==1&&j.snapshot().elapsed(100)==3);
  long c=j.begin("draft.patch",10);j.clear();j.local(c,true,11);check(j.snapshot().events.isEmpty()&&j.snapshot().elapsed(100)==0&&j.snapshot().acknowledged==0);
  for(int i=0;i<100;i++){long t=j.begin("draft.patch",i);j.running(t,false,i);j.local(t,true,i);j.acknowledged(t,i);}
  check(j.snapshot().events.size()==LiveCreatorJournal.LIMIT);
  long d=j.begin("invalid payload!",1);check(j.snapshot().operation.equals("unknown"));j.interrupt(2);check(!j.snapshot().active);
  System.out.println("LiveCreatorJournalTest passed");
 }
}
