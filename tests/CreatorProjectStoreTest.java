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
   List<CreatorProjectStore.Revision> rev=s.revisions(id);ok(rev.size()==4&&rev.get(0).number==4&&rev.get(3).number==1);ok(s.projects().size()==1&&s.used()==4);
   File tmp=new File(rev.get(0).file.getParentFile(),".stage-"+CreatorProjectStore.newId());Files.write(tmp.toPath(),new byte[]{1});s.cleanup();ok(!tmp.exists());
   try{s.save("../bad",f->Files.write(f.toPath(),new byte[]{1}));throw new AssertionError("path accepted");}catch(IOException expected){}
   ok(!s.saveVisual(id,3,new byte[]{7},()->true));ok(!s.saveVisual(id,4,new byte[]{7},()->false));
   ok(s.saveVisual(id,4,new byte[]{7},()->true));ok(s.visualRevisions(id).equals(Arrays.asList(4L)));
   for(int i=5;i<=30;i++){s.save(id,f->Files.write(f.toPath(),new byte[]{1}));ok(s.saveVisual(id,i,new byte[]{8},()->true));}
   ok(s.revisions(id).size()==30&&s.visualRevisions(id).size()==24&&s.visualRevisions(id).get(23)==7L);
   ok(s.readVisual(id,7)[0]==8&&s.readVisual(id,6)==null);s.clearVisual(id);ok(s.visualRevisions(id).isEmpty()&&s.revisions(id).size()==30);
   ArrayList<String> additional=new ArrayList<>();for(int i=0;i<9;i++){String extra=CreatorProjectStore.newId();s.save(extra,f->Files.write(f.toPath(),new byte[]{1}));additional.add(extra);}ok(s.projects().size()==10);for(String extra:additional)s.delete(extra);
   ok(s.saveVisual(id,30,new byte[]{1},()->true));
   s.saveRecovery(id,30,f->Files.write(f.toPath(),new byte[]{9}));
   try{s.deleteHistorical(id,29,2);throw new AssertionError("stale head accepted");}catch(IOException expected){}
   try{s.deleteHistorical(id,30,30);throw new AssertionError("latest deleted");}catch(IOException expected){}
   s.deleteHistorical(id,30,2);ok(s.revisions(id).size()==29&&s.revisions(id).get(0).number==30&&s.recovery(id)!=null);
   try{s.deleteHistorical(id,30,2);throw new AssertionError("missing revision accepted");}catch(IOException expected){}
   s.delete(id);ok(s.projects().isEmpty()&&s.used()==0&&s.visualRevisions(id).isEmpty());
  }finally{if(!s.projects().isEmpty())s.delete(id);root.delete();}
  File budgetRoot=Files.createTempDirectory("sbr-recovery-budget").toFile();
  CreatorProjectStore limited=new CreatorProjectStore(budgetRoot,8,16);String project=CreatorProjectStore.newId();
  try{
   limited.save(project,f->Files.write(f.toPath(),new byte[8]));
   limited.saveRecovery(project,1,f->Files.write(f.toPath(),new byte[8]));
   ok(limited.used()==16);
   limited.saveRecovery(project,1,f->Files.write(f.toPath(),new byte[]{9,8,7,6,5,4,3,2}));
   ok(limited.used()==16&&Files.readAllBytes(limited.recovery(project).file.toPath())[0]==9);
   try{limited.saveRecovery(project,1,f->{throw new IOException("cancel");});throw new AssertionError();}catch(IOException expected){}
   ok(Files.readAllBytes(limited.recovery(project).file.toPath())[0]==9);
   // Saving a revision replaces recovery only AFTER atomic publication.
   try{limited.saveExpected(project,1,f->{Files.write(f.toPath(),new byte[8]);throw new IOException("cancel");});throw new AssertionError();}catch(IOException expected){}
   ok(limited.used()==16&&limited.recovery(project)!=null);
   ok(limited.saveExpected(project,1,f->Files.write(f.toPath(),new byte[5])).number==2);
   ok(limited.used()==13&&limited.recovery(project)==null);
   // Actual size, not max revision size, determines logical admission.
   ok(limited.save(project,f->Files.write(f.toPath(),new byte[3])).number==3);
   ok(limited.used()==16);
   try{limited.save(project,f->Files.write(f.toPath(),new byte[9]));throw new AssertionError();}catch(IOException expected){}
   ok(limited.revisions(project).size()==3&&limited.used()==16);
   ok(limited.save(project,f->Files.write(f.toPath(),new byte[8])).number==4);
   ok(limited.used()==16&&limited.revisions(project).size()==3);
   // A small recovery can use remaining logical capacity.
   ok(limited.save(project,f->Files.write(f.toPath(),new byte[2])).number==5);
   ok(limited.used()==13);
   limited.saveRecovery(project,5,f->Files.write(f.toPath(),new byte[3]));
   ok(limited.used()==16);
  }finally{limited.delete(project);budgetRoot.delete();}
  System.out.println("Creator project atomic commit, interrupted save, revision retention and path tests passed");
 }
}
