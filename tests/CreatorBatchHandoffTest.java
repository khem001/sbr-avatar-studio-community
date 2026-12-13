package com.sbr.avatar;
import java.io.*;
import java.nio.file.*;
public final class CreatorBatchHandoffTest {
 interface Task{void run()throws Exception;}
 static void reject(Task t)throws Exception{try{t.run();}catch(IOException expected){return;}throw new AssertionError("Expected refusal");}
 static void ok(boolean v){if(!v)throw new AssertionError();}
 public static void main(String[] args)throws Exception{
  File dir=Files.createTempDirectory("guided-proof").toFile();
  try{
   File source=new File(dir,"source.json");Files.writeString(source.toPath(),"{\"format\":\"sbrlayers/1\"}");
   String hash=MeshRevision.hashIkiSource(new FileInputStream(source)),other="b".repeat(64);
   String a=CreatorBatchHandoff.stage(dir,source,hash,()->false),b=CreatorBatchHandoff.stage(dir,source,hash,()->false);
   ok(!a.equals(b)&&CreatorBatchHandoff.verified(dir,a,hash).isFile());
   CreatorBatchHandoff.requireReceipt(a,hash,a,hash,other);
   reject(()->CreatorBatchHandoff.requireReceipt(a,hash,b,hash,other));
   reject(()->CreatorBatchHandoff.requireReceipt(a,hash,a,other,other));
   reject(()->CreatorBatchHandoff.requireReceipt(a,hash,a,hash,"bad"));
   reject(()->CreatorBatchHandoff.verified(dir,"../source",hash));
   reject(()->CreatorBatchHandoff.stage(dir,source,other,()->false));
   reject(()->CreatorBatchHandoff.stage(dir,source,hash,()->true));
   File first=CreatorBatchHandoff.file(dir,a);Files.writeString(first.toPath(),"changed");
   reject(()->CreatorBatchHandoff.verified(dir,a,hash));
   ok(CreatorBatchHandoff.verified(dir,b,hash).isFile());
   ok(dir.listFiles((d,n)->n.startsWith("iki-guided-stage-")).length==0);
  }finally{for(File f:dir.listFiles())f.delete();dir.delete();}
  System.out.println("Guided Creator source binding, isolated handoff, cancellation and receipt passed");
 }
}
