package com.sbr.avatar;
import java.io.*;
import java.nio.file.*;
public final class RigRecoveryTest{
 static void ok(boolean b){if(!b)throw new AssertionError();}
 interface Run{void run()throws Exception;}
 static void reject(Run r)throws Exception{try{r.run();throw new AssertionError("accepted invalid recovery");}catch(IOException expected){}}
 public static void main(String[] args)throws Exception{
  File root=Files.createTempDirectory("rig-recovery-test").toFile();CreatorProjectStore s=new CreatorProjectStore(root,1024,16384);String id=CreatorProjectStore.newId();
  try{
   reject(()->s.saveRecovery(id,1,f->Files.write(f.toPath(),new byte[]{1})));
   s.saveExpected(id,0,f->Files.write(f.toPath(),new byte[]{1}));
   s.saveRecovery(id,1,f->Files.write(f.toPath(),new byte[]{2}));
   ok(s.revisions(id).size()==1&&s.recovery(id).number==1&&s.used()==2);
   s.saveRecovery(id,1,f->Files.write(f.toPath(),new byte[]{3}));
   reject(()->s.saveRecovery(id,1,f->{Files.write(f.toPath(),new byte[]{4});throw new IOException("failure");}));
   ok(Files.readAllBytes(s.recovery(id).file.toPath())[0]==3);
   reject(()->s.saveRecovery(id,1,f->Files.write(f.toPath(),new byte[1025])));
   s.saveExpected(id,1,f->Files.write(f.toPath(),new byte[]{5}));
   ok(s.recovery(id)==null&&s.revisions(id).size()==2&&s.used()==2);
   reject(()->s.saveRecovery(id,1,f->Files.write(f.toPath(),new byte[]{1})));
   s.saveRecovery(id,2,f->Files.write(f.toPath(),new byte[]{6}));
   s.delete(id);ok(s.projects().isEmpty());
  }finally{root.delete();}
  System.out.println("Recovery atomic replacement, limits, revision isolation and stale-base rejection passed");
 }
}
