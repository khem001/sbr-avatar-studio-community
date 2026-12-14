package com.sbr.avatar;
import java.io.*;
import java.nio.file.*;
import java.util.*;

public final class WorkspaceRestoreJournalTest {
 static void ok(boolean value){if(!value)throw new AssertionError();}
 static File stage(File root)throws IOException{return Files.createTempDirectory(root.toPath(),WorkspaceRestoreJournal.PREFIX).toFile();}
 static File put(File dir,String path,String text)throws IOException{File f=new File(dir,path);f.getParentFile().mkdirs();Files.write(f.toPath(),text.getBytes(java.nio.charset.StandardCharsets.UTF_8));return f;}
 public static void main(String[] args)throws Exception{
  File root=Files.createTempDirectory("sbr-restore-journal").toFile().getCanonicalFile();
  String model="models/new.svg",existing="models/existing.svg",project="creator-projects-v1/aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa";
  try{
   File old=put(root,existing,"original");File s=stage(root);File m=put(s,model,"new");put(s,project+"/r-1.zip","archive");
   WorkspaceRestoreJournal.prepare(root,s,Arrays.asList(model,project));
   WorkspaceRestoreJournal.move(m,new File(root,model));
   List<String> removed=new ArrayList<>();WorkspaceRestoreJournal.recover(root,removed::addAll);
   ok(!new File(root,model).exists()&&!s.exists()&&old.isFile()&&removed.equals(Collections.singletonList("new.svg")));
   s=stage(root);m=put(s,model,"new");WorkspaceRestoreJournal.prepare(root,s,Collections.singletonList(model));WorkspaceRestoreJournal.move(m,new File(root,model));
   WorkspaceRestoreJournal.finish(root,s);removed.clear();WorkspaceRestoreJournal.recover(root,removed::addAll);
   ok(new File(root,model).isFile()&&removed.isEmpty());
   s=stage(root);put(s,existing,"collision");try{WorkspaceRestoreJournal.prepare(root,s,Collections.singletonList(existing));throw new AssertionError("accepted conflict");}catch(IOException expected){}
   WorkspaceRestoreJournal.recover(root,removed::addAll);ok(new String(Files.readAllBytes(old.toPath()),java.nio.charset.StandardCharsets.UTF_8).equals("original"));
   String second="models/second.svg";s=stage(root);m=put(s,second,"second");WorkspaceRestoreJournal.prepare(root,s,Collections.singletonList(second));WorkspaceRestoreJournal.move(m,new File(root,second));
   try{WorkspaceRestoreJournal.recover(root,ids->{throw new IOException("metadata unavailable");});throw new AssertionError("accepted metadata failure");}catch(IOException expected){}
   ok(s.isDirectory()&&!new File(root,second).exists());removed.clear();WorkspaceRestoreJournal.recover(root,removed::addAll);
   ok(removed.equals(Collections.singletonList("second.svg"))&&!s.exists());
   ok(!WorkspaceRestoreJournal.allowed("models/../token")&&!WorkspaceRestoreJournal.allowed("shared_prefs/hub.xml"));
   // Crash after moving an entire project directory, before metadata commit.
   s=stage(root);put(s,project+"/r-1.zip","archive");WorkspaceRestoreJournal.prepare(root,s,Collections.singletonList(project));
   new File(root,"creator-projects-v1").mkdirs();WorkspaceRestoreJournal.move(new File(s,project),new File(root,project));
   WorkspaceRestoreJournal.recover(root,ids->ok(ids.isEmpty()));ok(!new File(root,project).exists()&&!s.exists());
   String v2="rig-texture-projects-v2/bbbbbbbb-bbbb-bbbb-bbbb-bbbbbbbbbbbb";s=stage(root);put(s,v2+"/r-1.zip","archive");
   WorkspaceRestoreJournal.prepare(root,s,Collections.singletonList(v2));new File(root,"rig-texture-projects-v2").mkdirs();WorkspaceRestoreJournal.move(new File(s,v2),new File(root,v2));
   WorkspaceRestoreJournal.recover(root,ids->ok(ids.isEmpty()));ok(!new File(root,v2).exists()&&!s.exists());
   String iki="models/new.iki";s=stage(root);m=put(s,iki,"iki fixture");WorkspaceRestoreJournal.prepare(root,s,Collections.singletonList(iki));WorkspaceRestoreJournal.move(m,new File(root,iki));
   removed.clear();WorkspaceRestoreJournal.recover(root,removed::addAll);ok(!new File(root,iki).exists()&&removed.equals(Collections.singletonList("new.iki")));
   String draft="iki-rig-draft-v1";s=stage(root);put(s,draft+"/current","draft pointer");put(s,draft+"/draft-aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa.zip","archive");
   WorkspaceRestoreJournal.prepare(root,s,Collections.singletonList(draft));WorkspaceRestoreJournal.move(new File(s,draft),new File(root,draft));
   WorkspaceRestoreJournal.recover(root,ids->ok(ids.isEmpty()));ok(!new File(root,draft).exists()&&!s.exists());
   ok(!WorkspaceRestoreJournal.allowed(draft+"/current"));
   System.out.println("Restore journal: process interruption, commit, collision, retry and project rollback passed");
  }finally{WorkspaceRestoreJournal.deleteTree(root);}
 }
}
