package com.sbr.avatar;
import java.io.*;
import java.nio.file.*;
import java.util.*;
public final class LiveProjectCommitTest{
 static void ok(boolean b){if(!b)throw new AssertionError();}
 public static void main(String[] args)throws Exception{
  File root=Files.createTempDirectory("sbr-live-commit").toFile();
  CreatorProjectStore store=new CreatorProjectStore(root,1024,8192);String project=CreatorProjectStore.newId();
  List<Long> events=new ArrayList<>();
  CreatorProjectStore.CommitListener listener=(path,id,r)->{ok(path.equals(root)&&id.equals(project));events.add(r);};
  CreatorProjectStore.observeCommits(listener);
  try{
   CreatorProjectStore.observeCommits(listener);
   store.saveExpected(project,0,file->Files.write(file.toPath(),new byte[]{1}));
   ok(events.equals(Arrays.asList(1L)));
   try{store.saveExpected(project,1,file->{throw new IOException("fail");});throw new AssertionError();}catch(IOException expected){}
   ok(events.size()==1);
   try{store.saveExpected(project,0,file->Files.write(file.toPath(),new byte[]{2}));throw new AssertionError();}catch(IOException expected){}
   ok(events.size()==1);
   store.saveExpected(project,1,file->Files.write(file.toPath(),new byte[]{2}));
   ok(events.equals(Arrays.asList(1L,2L)));
   ok(store.withRevision(project,1,row->Files.readAllBytes(row.file.toPath())[0])==1);
   CreatorProjectStore.unobserveCommits(listener);
   store.saveExpected(project,2,file->Files.write(file.toPath(),new byte[]{3}));
   ok(events.size()==2);
   ok(LiveRevisionRef.local(project,3).revision==3&&LiveRevisionRef.local("invalid",3)==null&&LiveRevisionRef.local(project,0)==null);
   ok(!LiveRevisionRef.writes("local.revision"));
   System.out.println("Committed revision viewer notification and read checks passed");
  }finally{CreatorProjectStore.unobserveCommits(listener);try(java.util.stream.Stream<Path> paths=Files.walk(root.toPath())){for(Path path:paths.sorted(Comparator.reverseOrder()).toArray(Path[]::new))Files.deleteIfExists(path);}}
 }
}
