package com.sbr.avatar;
import java.io.*;
import java.util.*;
public final class HubDirectTransferJobTest {
 static int checks;
 static void ok(boolean v){if(!v)throw new AssertionError();checks++;}
 interface Action{void run()throws Exception;}
 static void reject(Action a)throws Exception{try{a.run();}catch(IOException expected){checks++;return;}throw new AssertionError("Not rejected");}
 static HubDirectTransferJob.Asset asset(String id,char c,int n)throws Exception{return new HubDirectTransferJob.Asset(id,String.valueOf(c).repeat(64),n);}
 static final class Fake implements HubDirectTransferJob.Store,HubDirectTransferJob.Fetch{
  final Map<String,Integer> offsets=new HashMap<>();int calls;boolean fail,wrong;
  public HubDirectTransferJob.State inspect(HubDirectTransferJob.Asset a,java.util.function.BooleanSupplier p){int n=offsets.getOrDefault(a.hash,0);return new HubDirectTransferJob.State(n,n==a.bytes);}
  public HubDirectTransferJob.State receive(HubDirectTransferJob.Asset a,HubDirectPngResponse.Range r,java.util.function.BooleanSupplier p)throws Exception{
   calls++;if(fail)throw new IOException("Interrupted");
   if(wrong)return new HubDirectTransferJob.State(0,false);
   offsets.put(a.hash,r.end+1);return inspect(a,p);
  }
 }
 public static void main(String[] args)throws Exception{
  int max=HubDirectPngResponse.MAX_BYTES;Fake f=new Fake();
  HubDirectTransferJob.Asset a=asset("a",'a',max),b=asset("b",'b',max),duplicate=asset("c",'a',max);
  HubDirectTransferJob.Result r=HubDirectTransferJob.run(Arrays.asList(a,b,duplicate),max,f,f,null,()->true);
  ok(r.files==3&&r.gets==2&&r.reused==1&&r.requestedBytes==2L*max);
  r=HubDirectTransferJob.run(Arrays.asList(a,b),max,f,f,null,()->true);ok(r.gets==0&&r.reused==2);
  Fake g=new Fake();g.offsets.put(a.hash,512*1024);
  r=HubDirectTransferJob.run(Collections.singletonList(a),512*1024,g,g,null,()->true);ok(r.gets==3&&r.requestedBytes==1536*1024);
  Fake h=new Fake();h.fail=true;reject(()->HubDirectTransferJob.run(Collections.singletonList(a),max,h,h,null,()->true));ok(h.calls==1);
  h.fail=false;r=HubDirectTransferJob.run(Collections.singletonList(a),max,h,h,null,()->true);ok(r.gets==1);
  Fake j=new Fake();j.wrong=true;reject(()->HubDirectTransferJob.run(Collections.singletonList(a),max,j,j,null,()->true));ok(j.calls==1);
  reject(()->HubDirectTransferJob.run(Arrays.asList(a,a),max,f,f,null,()->true));
  HubDirectTransferJob.Asset conflict=asset("d",'a',max-1);
  reject(()->HubDirectTransferJob.run(Arrays.asList(a,conflict),max,f,f,null,()->true));
  reject(()->HubDirectTransferJob.run(Collections.singletonList(a),1,f,f,null,()->true));
  reject(()->HubDirectTransferJob.run(Collections.singletonList(a),max,f,f,null,()->false));
  List<HubDirectTransferJob.Asset> many=new ArrayList<>();for(int i=0;i<8;i++)many.add(asset("i"+i,(char)('a'+i%6),max));
  Fake k=new Fake();r=HubDirectTransferJob.run(many,512*1024,k,k,null,()->true);ok(r.gets==24&&r.reused==2);
  many.add(a);reject(()->HubDirectTransferJob.run(many,max,k,k,null,()->true));
  // Reentrant job rejected instead of launching a second transfer.
  Fake q=new Fake();r=HubDirectTransferJob.run(Collections.singletonList(a),max,q,q,(x,y,z,bytes)->{
   try{HubDirectTransferJob.run(Collections.singletonList(a),max,q,q,null,()->true);throw new AssertionError();}catch(IOException expected){checks++;}catch(Exception other){throw new AssertionError(other);}
  },()->true);ok(r.gets==1);
  System.out.println("HubDirectTransferJobTest: "+checks+" checks passed");
 }
}
