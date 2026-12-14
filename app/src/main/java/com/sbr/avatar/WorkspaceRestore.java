package com.sbr.avatar;

import android.content.Context;
import android.content.SharedPreferences;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.function.BooleanSupplier;
import org.json.JSONObject;

/** Owner-selected restore; bounded, validated, no overwrite and no credentials. */
final class WorkspaceRestore {
 static final String[] PROJECTS={"creator-projects-v1","rig-drafts-v1",LargeWorkspace.ROOT};
 static void check(BooleanSupplier stop)throws IOException{if(stop.getAsBoolean()||Thread.currentThread().isInterrupted())throw new InterruptedIOException("Cancelled");}
 static File[] files(File dir)throws IOException{if(!dir.exists())return new File[0];if(!dir.isDirectory()||Files.isSymbolicLink(dir.toPath()))throw new IOException("Invalid directory");File[] f=dir.listFiles();if(f==null)throw new IOException("Cannot list");Arrays.sort(f,Comparator.comparing(File::getName));return f;}
 static void clear(File f){if(f.isDirectory()&&!Files.isSymbolicLink(f.toPath())){File[] children=f.listFiles();if(children!=null)for(File c:children)clear(c);}f.delete();}
 static String text(File f,long max)throws IOException{if(!f.isFile()||f.length()<1||f.length()>max)throw new IOException("Invalid file size");return new String(Files.readAllBytes(f.toPath()),StandardCharsets.UTF_8);}
 static String hash(File f)throws Exception{return f.getName().endsWith(".sbrv2")?LargeRigTexturePack.runtimeHash(f):ModelLibrary.iki(f.getName())?MeshRevision.hashIkiFile(f):MeshRevision.hash(new FileInputStream(f));}
 static final class Result {int models,projects,drafts,skipped;}
 static final class Move {final File from,to;Move(File a,File b){from=a;to=b;}}
 static synchronized Result restore(Context c,InputStream raw,BooleanSupplier stop)throws Exception{
  File root=c.getFilesDir().getCanonicalFile();
  recover(c);
  File stage=Files.createTempDirectory(root.toPath(),WorkspaceRestoreJournal.PREFIX).toFile();
  ArrayList<Move> plan=new ArrayList<>();
  SharedPreferences rights=c.getSharedPreferences("assetRights",0),revisions=c.getSharedPreferences("meshRevisions",0);
  SharedPreferences.Editor re=rights.edit(),rv=revisions.edit();
  boolean committed=false;
  Result result=new Result();
  try{
   WorkspaceBackup.stage(raw,stage,stop);
   JSONObject meta=new JSONObject(text(new File(stage,"model-metadata.json"),WorkspaceBackup.MAX_MANIFEST));
   JSONObject r=meta.getJSONObject("rights"),v=meta.getJSONObject("revisions");
   File models=new File(root,"models");File[] incoming=files(new File(stage,"models"));
   LibraryStorage.require(root,0);
   for(File model:incoming){
    check(stop);String id=model.getName();File dest=new File(models,id);
    if(!WorkspaceBackup.allowed("models/"+id))throw new IOException("Invalid model path");
    if(dest.exists()||rights.contains(id)||revisions.contains(id)){result.skipped++;continue;}

    String original=r.getString(id),revision=v.optString(id,"");
    if(original.length()>4096||revision.length()>4096||!original.startsWith("ผู้ใช้ยืนยันเอง: ")||!original.contains("\nSHA-256 ของไฟล์ที่บันทึก: "+hash(model)+"\n"))throw new IOException("Model rights/hash mismatch");
    if(id.endsWith(".sbrv2")){LargeRigTexturePack.Info info=LargeRigTexturePack.inspect(model,stop);LargeRigTexturePack.runtimeGeometry(info,info.geometry);}
    else if(id.endsWith(".sbrmesh"))MeshPack.validate(text(model,MeshPack.MAX));
    else if(ModelLibrary.iki(id)){if(!BuildConfig.IKI_CREATOR_ENABLED)throw new IOException("Iki Creator required to restore this backup");if(id.endsWith(".sbrmesh3")&&IkiSplitModel.isArchive(model)){try(IkiSplitModel checked=IkiSplitModel.open(model,stop)){}}else IkiBackupGuard.validate(model);}
    else if(id.endsWith(".svg"))ModelLibrary.validate(text(model,ModelLibrary.MAX));
    else if(id.endsWith(".pngt"))try(InputStream in=new FileInputStream(model)){PngTuberPack.read(in);}
    else throw new IOException("Unknown model");
    re.putString(id,original);if(!revision.isEmpty())rv.putString(id,revision);
    plan.add(new Move(model,dest));result.models++;
   }
   File sourceRoot=new File(root,"iki-source-v1"),incomingSources=new File(stage,"iki-source-v1");
   Set<String> referenced=new HashSet<>();
   for(File model:incoming){if(!ModelLibrary.iki(model.getName()))continue;String revision=v.optString(model.getName(),"");String marker="\nSource bundle SHA-256: ";int at=revision.indexOf(marker);if(at>=0){String h=revision.substring(at+marker.length());if(!MeshRevision.validHash(h))throw new IOException("Source metadata");referenced.add(h);}}
   File draftStage=new File(stage,"iki-rig-draft-v1"),draftDest=new File(root,"iki-rig-draft-v1");
   IkiDraftStore.Draft draft=null;
   if(draftStage.exists()){
    if(!BuildConfig.IKI_CREATOR_ENABLED)throw new IOException("Iki Creator required for draft restore");
    draft=new IkiDraftStore(draftStage).open();
    File[] entries=files(draftStage);
    if(entries.length!=2||!WorkspaceBackup.ikiDraft("iki-rig-draft-v1/"+draft.file.getName()))throw new IOException("Unexpected draft entries");
    for(File entry:entries)if(!entry.equals(draft.file)&&!entry.getName().equals("current"))throw new IOException("Unexpected draft entry");
    try(IkiSplitModel checked=IkiSplitModel.open(draft.file,stop)){}
    if(draft.source!=null)referenced.add(draft.source);
    if(!new IkiDraftStore(draftDest).emptySlot()){result.skipped++;draft=null;}
   }
   long usedSources=0;for(File old:files(sourceRoot))if(old.getName().matches("[a-f0-9]{64}\\.json")&&old.isFile())usedSources+=old.length();
   for(File source:files(incomingSources)){
    check(stop);String name=source.getName();if(!WorkspaceBackup.ikiSource("iki-source-v1/"+name)||!referenced.contains(name.substring(0,64)))throw new IOException("Unreferenced source");
    String h=name.substring(0,64);IkiLayerBundle.verified(incomingSources,h);File dest=new File(sourceRoot,name);
    if(dest.exists()){IkiLayerBundle.verified(sourceRoot,h);continue;}
    if((usedSources+=source.length())>2L*1024*1024*1024)throw new IOException("Source storage budget");
    plan.add(new Move(source,dest));
   }
   if(draft!=null){
    if(draft.source!=null){
     File local=new File(sourceRoot,draft.source+".json");
     if(local.exists())IkiLayerBundle.verified(sourceRoot,draft.source);
     else IkiLayerBundle.verified(incomingSources,draft.source);
    }
    if(draft.parent!=null){
     File local=new File(models,draft.parent);
     if(local.exists()){
      if(!draft.parentHash.equals(ModelLibrary.runtimeRightsHash(c,draft.parent))||!draft.parentHash.equals(MeshRevision.hashIkiFile(ModelLibrary.ikiFile(c,draft.parent))))throw new IOException("Draft parent conflict");
     }else{
      File incomingParent=new File(stage,"models/"+draft.parent);
      boolean planned=false;for(Move move:plan)if(move.from.equals(incomingParent)&&move.to.equals(local)){planned=true;break;}
      if(!planned||!draft.parentHash.equals(MeshRevision.hashIkiFile(incomingParent)))throw new IOException("Draft parent unavailable");
     }
    }
    plan.add(new Move(draftStage,draftDest));result.drafts++;
   }
   for(String kind:PROJECTS){
    File parent=new File(root,kind),source=new File(stage,kind);
    int count=files(parent).length;long used=0;
    for(File existing:files(parent))for(File item:files(existing))if(item.isFile())used+=item.length();
    for(File project:files(source)){
     check(stop);File dest=new File(parent,project.getName());if(dest.exists()){result.skipped++;continue;}
     if(++count>CreatorProjectStore.MAX_PROJECTS)throw new IOException("Project capacity");
     int archives=0,recoveries=0,visuals=0;long latest=0,recoveryBase=0;
     for(File item:files(project)){
      check(stop);String name=item.getName();
      if(!WorkspaceBackup.allowed(kind+"/"+project.getName()+"/"+name))throw new IOException("Invalid project file");
      used+=item.length();if(used>(kind.equals(LargeWorkspace.ROOT)?LargeWorkspace.MAX_TOTAL:CreatorProjectStore.MAX_TOTAL))throw new IOException("Project storage budget");
      if(name.startsWith("visual-")){
       if(++visuals>CreatorProjectStore.VISUAL_KEEP||item.length()>CreatorProjectStore.VISUAL_MAX)throw new IOException("Visual limit");
       PngLayer.inspect(Files.readAllBytes(item.toPath()));continue;
      }
      if(name.startsWith("r-")){if(++archives>CreatorProjectStore.KEEP)throw new IOException("Revision limit");latest=Math.max(latest,Long.parseLong(name.substring(2,name.length()-4)));}
      else{if(++recoveries>1)throw new IOException("Recovery limit");recoveryBase=Long.parseLong(name.substring(9,name.length()-4));}
      if(kind.equals(LargeWorkspace.ROOT)){
       LargeRigTexturePack.inspect(item,stop);
      }else if(kind.equals("rig-drafts-v1")){
       RigDraftArchive.Data d=RigDraftArchive.load(item);JSONObject m=new JSONObject(d.meta);
       String title=m.getString("name");if(m.getInt("version")!=1||!"sbr-rig-draft".equals(m.getString("type"))||title.trim().isEmpty()||title.length()>80)throw new IOException("Invalid rig metadata");
       MeshPack.validateDraft(d.mesh);
      }else{
       File work=Files.createTempDirectory(stage.toPath(),".image-check-").toFile();
       try{ImageProjectArchive.State state=ImageProjectArchive.load(item,work,stop);state.recycle();}finally{clear(work);}
      }
     }
     if(archives==0||(recoveries!=0&&recoveryBase!=latest))throw new IOException("Incomplete project history");
     plan.add(new Move(project,dest));result.projects++;
    }
   }
   // Final check before publishing any files. Existing paths are never replaced.
   check(stop);
   for(Move m:plan){File parent=m.to.getParentFile();if(m.to.exists()||!parent.getCanonicalFile().equals(parent.getAbsoluteFile()))throw new IOException("Restore conflict");}
   ArrayList<String> paths=new ArrayList<>();
   for(Move m:plan)paths.add(root.toPath().relativize(m.to.toPath()).toString());
   WorkspaceRestoreJournal.prepare(root,stage,paths);
   for(Move m:plan){
    check(stop);File parent=m.to.getParentFile();
    if(!parent.exists()&&!parent.mkdir())throw new IOException("Cannot create restore directory");
    WorkspaceRestoreJournal.move(m.from,m.to);
   }
   check(stop);
   if(!re.commit()||!rv.commit())throw new IOException("Metadata commit failed");
   WorkspaceRestoreJournal.finish(root,stage);
   committed=true;return result;
  }finally{
   if(!committed&&stage.exists())WorkspaceRestoreJournal.rollback(root,stage,modelsToRemove->removeMetadata(c,modelsToRemove));
  }
 }
 private static void removeMetadata(Context c,List<String> ids)throws IOException{
  if(ids.isEmpty())return;
  SharedPreferences.Editor rights=c.getSharedPreferences("assetRights",0).edit(),revisions=c.getSharedPreferences("meshRevisions",0).edit();
  for(String id:ids){rights.remove(id);revisions.remove(id);}
  if(!rights.commit()||!revisions.commit())throw new IOException("Restore metadata recovery failed");
 }
 static synchronized void recover(Context c)throws IOException{
  WorkspaceRestoreJournal.recover(c.getFilesDir().getCanonicalFile(),ids->removeMetadata(c,ids));
 }
}
