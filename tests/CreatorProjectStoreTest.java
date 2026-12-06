package com.sbr.avatar;
import java.io.*;
import java.nio.file.*;
import java.util.*;
public final class CreatorProjectStoreTest{
 static void ok(boolean b){if(!b)throw new AssertionError();}
 public static void main(String[] args)throws Exception{
  File root=Files.createTempDirectory("sbr-project-test").toFile();CreatorProjectStore s=new CreatorProjectStore(root);String id=CreatorProjectStore.newId();
  try{
   CreatorProjectStore.Revision one=s.save(id,f->Files.write(f.toPath(),new byte[]{1}));ok(one.number==1);
   try{s.save(id,f->{Files.write(f.toPath(),new byte[]{9});throw new IOException("interrupted");});throw new AssertionError("save succeeded");}catch(IOException expected){}
   ok(s.revisions(id).size()==1&&Files.readAllBytes(one.file.toPath())[0]==1);
   for(int i=2;i<=4;i++){final int n=i;s.save(id,f->Files.write(f.toPath(),new byte[]{(byte)n}));}
   List<CreatorProjectStore.Revision> rev=s.revisions(id);ok(rev.size()==3&&rev.get(0).number==4&&rev.get(2).number==2);ok(s.projects().size()==1&&s.used()==3);
   File tmp=new File(rev.get(0).file.getParentFile(),".stage-"+CreatorProjectStore.newId());Files.write(tmp.toPath(),new byte[]{1});s.cleanup();ok(!tmp.exists());
   try{s.save("../bad",f->Files.write(f.toPath(),new byte[]{1}));throw new AssertionError("path accepted");}catch(IOException expected){}
   s.delete(id);ok(s.projects().isEmpty()&&s.used()==0);
  }finally{if(!s.projects().isEmpty())s.delete(id);root.delete();}
  System.out.println("Creator project atomic commit, interrupted save, revision retention and path tests passed");
 }
}
