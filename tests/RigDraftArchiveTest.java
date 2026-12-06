package com.sbr.avatar;
import java.io.*;
import java.nio.file.*;
import java.util.zip.*;
public final class RigDraftArchiveTest{
 static void ok(boolean b){if(!b)throw new AssertionError();}
 interface Run{void run()throws Exception;}
 static void reject(Run r)throws Exception{try{r.run();}catch(IOException expected){return;}throw new AssertionError("invalid archive accepted");}
 public static void main(String[] args)throws Exception{
  File dir=Files.createTempDirectory("rig-draft-test").toFile(),f=new File(dir,"draft.zip");
  try{
   RigDraftArchive.save(f,"{\"name\":\"ทดสอบ\"}","{\"version\":2,\"layers\":[]}");
   RigDraftArchive.Data d=RigDraftArchive.load(f);ok(d.meta.equals("{\"name\":\"ทดสอบ\"}")&&d.mesh.contains("\"version\":2"));
   reject(()->RigDraftArchive.save(f,"x".repeat(RigDraftArchive.MAX_META+1),"{}"));
   try(ZipOutputStream z=new ZipOutputStream(new FileOutputStream(f))){z.putNextEntry(new ZipEntry("../draft.json"));z.write(1);z.closeEntry();z.putNextEntry(new ZipEntry("mesh.json"));z.write(1);z.closeEntry();}
   reject(()->RigDraftArchive.load(f));
   CreatorProjectStore store=new CreatorProjectStore(new File(dir,"bank"),1024,4096);String id=CreatorProjectStore.newId();
   store.save(id,a->Files.write(a.toPath(),new byte[]{1}));reject(()->store.save(id,a->Files.write(a.toPath(),new byte[1025])));ok(store.revisions(id).size()==1);store.delete(id);store.root.delete();
  }finally{f.delete();dir.delete();}
  System.out.println("Rig draft archive roundtrip, unsafe entry and revision size tests passed");
 }
}
