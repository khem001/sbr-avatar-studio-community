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
  j.clear();long e=j.begin("draft.patch",1);j.running(e,false,2);j.step(e,"mesh.adaptive","hair",1,2,false,3);check(j.snapshot().detail.contains("mesh.adaptive"));j.step(e,"mesh.adaptive","hair",1,2,true,4);check(j.snapshot().detail.contains("ยังไม่บันทึก"));j.step(e,"bad type","",1,2,false,5);check(j.snapshot().events.size()==4);j.local(e,true,6);check(j.snapshot().detail.isEmpty());j.acknowledged(e,7);check(j.snapshot().acknowledged==1);j.step(e,"mesh.adaptive","hair",1,2,false,8);check(!j.snapshot().active);
  LiveCreatorJournal.Snapshot prior=j.snapshot();check(prior==j.snapshot());
  try{prior.events.clear();throw new AssertionError("mutable snapshot");}catch(UnsupportedOperationException expected){}
  long next=j.begin("iki.edit",100);LiveCreatorJournal.Snapshot started=j.snapshot();check(started!=prior&&started.active&&!prior.active);j.running(next,false,101);j.step(next,"keyform.repair_local","iris_L",1,1,false,102);check(j.snapshot()!=started&&j.snapshot().detail.contains("iris_L"));j.acknowledged(next,103);check(!j.snapshot().active);j.clear();LiveCreatorJournal.Snapshot empty=j.snapshot();j.clear();check(empty==j.snapshot()&&empty.events.isEmpty());
  System.out.println("LiveCreatorJournalTest passed");
 }
}
