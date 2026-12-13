package com.sbr.avatar;
import java.io.*;
import java.nio.file.*;
public final class PinnedSamModelsTest {
 public static void main(String[] args)throws Exception{
  byte[] data={97,98,99};
  ByteArrayOutputStream out=new ByteArrayOutputStream();
  if(!PinnedSamModels.digest(new ByteArrayInputStream(data),out,3,()->false).equals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad")||!java.util.Arrays.equals(data,out.toByteArray()))throw new AssertionError();
  File dir=Files.createTempDirectory("sbr-sam-proof").toFile();PinnedSamModels m=new PinnedSamModels(dir);
  try{
   try{m.install(true,new ByteArrayInputStream(data),()->false);throw new AssertionError("wrong model accepted");}catch(IOException expected){}
   if(m.present()||m.file(true).exists()||dir.list().length!=0)throw new AssertionError("unverified file committed");
   for(PinnedSamModels.Kind k:PinnedSamModels.Kind.values()){
    try{m.install(k,new ByteArrayInputStream(data),()->false);throw new AssertionError("wrong pinned model accepted");}catch(IOException expected){}
    if(m.file(k).exists())throw new AssertionError("unverified artifact");
    try{m.verify(k,()->false);throw new AssertionError("missing model verified");}catch(IOException expected){}
   }
   if(dir.list().length!=0)throw new AssertionError("temporary files left");
   try{PinnedSamModels.digest(new ByteArrayInputStream(data),null,2,()->false);throw new AssertionError("limit");}catch(IOException expected){}
   try{PinnedSamModels.digest(new ByteArrayInputStream(data),null,3,()->true);throw new AssertionError("cancel");}catch(InterruptedIOException expected){}
  }finally{for(File f:dir.listFiles())f.delete();dir.delete();}
  System.out.println("Pinned model digest, size, cancellation and atomic refusal passed");
 }
}