package com.sbr.avatar;

import java.io.*;
import java.util.Arrays;
import java.util.concurrent.atomic.AtomicInteger;

public final class HubDirectPngResponseTest {
 private static final String TAG="\""+"a".repeat(64)+"\"";
 private static int checks;
 interface Action {void run()throws Exception;}
 static void ok(boolean value){if(!value)throw new AssertionError();checks++;}
 static void reject(Action a)throws Exception{try{a.run();}catch(IOException expected){checks++;return;}throw new AssertionError("Accepted invalid response");}
 static void headers(HubDirectPngResponse.Range r,int status,String type,String encoding,String length,String cr,String tag)throws Exception{HubDirectPngResponse.validate(r,status,type,encoding,length,cr,tag,TAG);}
 public static void main(String[] args)throws Exception{
  for(int size:new int[]{118,100*1024,500*1024,1024*1024,2*1024*1024}){
   HubDirectPngResponse.Range full=HubDirectPngResponse.plan(size,0,HubDirectPngResponse.MAX_BYTES);
   ok(full.requestHeader()==null&&full.length()==size);
   headers(full,200,"image/png",null,Integer.toString(size),null,TAG);
   byte[] raw=new byte[size];raw[size-1]=42;
   ok(Arrays.equals(raw,HubDirectPngResponse.read(full,new ByteArrayInputStream(raw),()->true)));
  }
  HubDirectPngResponse.Range r=HubDirectPngResponse.plan(1048576,524288,524288);
  ok("bytes=524288-1048575".equals(r.requestHeader())&&r.length()==524288);
  java.util.ArrayList<Long> observed=new java.util.ArrayList<>();
  ok(HubDirectPngResponse.read(r,new ByteArrayInputStream(new byte[524288]),()->true,observed::add).length==524288);
  ok(observed.get(0)==589824L&&observed.get(observed.size()-1)==1048576L);
  String cr="bytes 524288-1048575/1048576",len="524288";
  headers(r,206,"image/png","identity",len,cr,TAG);checks++;
  reject(()->headers(r,200,"image/png",null,len,cr,TAG));
  reject(()->headers(r,302,"image/png",null,len,cr,TAG));
  reject(()->headers(r,206,"application/json",null,len,cr,TAG));
  reject(()->headers(r,206,"image/png","gzip",len,cr,TAG));
  reject(()->headers(r,206,"image/png",null,"524289",cr,TAG));
  reject(()->headers(r,206,"image/png",null,null,cr,TAG));
  reject(()->headers(r,206,"image/png",null,len,"bytes 0-524287/1048576",TAG));
  reject(()->headers(r,206,"image/png",null,len,cr,"W/"+TAG));
  reject(()->headers(r,206,"image/png",null,len,cr,"\"wrong\""));
  reject(()->HubDirectPngResponse.plan(2097153,0,1));
  reject(()->HubDirectPngResponse.plan(118,118,1));
  reject(()->HubDirectPngResponse.plan(118,0,0));
  reject(()->HubDirectPngResponse.read(r,new ByteArrayInputStream(new byte[524287]),()->true));
  reject(()->HubDirectPngResponse.read(r,new ByteArrayInputStream(new byte[524289]),()->true));
  AtomicInteger checksBeforeCancel=new AtomicInteger();
  reject(()->HubDirectPngResponse.read(r,new ByteArrayInputStream(new byte[524288]),()->checksBeforeCancel.incrementAndGet()<4));
  HubDirectPngResponse.Range first=HubDirectPngResponse.plan(1048576,0,524288);
  ok("bytes=0-524287".equals(first.requestHeader()));
  headers(first,206,"image/png",null,len,"bytes 0-524287/1048576",TAG);checks++;
  System.out.println("HubDirectPngResponseTest: "+checks+" checks passed");
 }
}
