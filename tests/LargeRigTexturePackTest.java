package com.sbr.avatar;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import org.json.*;
public final class LargeRigTexturePackTest{
 static void ok(boolean b){if(!b)throw new AssertionError();}
 public static void main(String[] args)throws Exception{
  Path dir=Files.createTempDirectory("large-texture");File file=dir.resolve("pack.zip").toFile();
  try{
   byte[] png=TextureArchiveTest.png(0xff123456);String uri=PngLayer.PREFIX+Base64.getEncoder().encodeToString(png);
   JSONObject layer=new JSONObject().put("id","a").put("kind","accessory").put("grid",2).put("x",0).put("y",0).put("w",10).put("h",10).put("png",uri);
   String mesh=new JSONObject().put("version",14).put("layers",new JSONArray().put(layer)).toString();
   String meta="{\"version\":1,\"type\":\"sbr-rig-draft\",\"name\":\"QA\"}";
   LargeRigTexturePack.writeFromLegacy(file,meta,mesh,()->false);
   LargeRigTexturePack.Info i=LargeRigTexturePack.inspect(file,()->false);
   ok(i.layers==1&&i.textures==1&&i.uniqueBytes==png.length&&i.legacyTextureBudget&&!i.geometry.contains(PngLayer.PREFIX));
   boolean rejected=false;try{MeshPack.validateDraft(i.geometry);}catch(Exception expected){rejected=true;}ok(rejected);
   JSONObject bad=new JSONObject(i.geometry);bad.getJSONArray("layers").getJSONObject(0).put("x",999);
   rejected=false;try{MeshPack.validateSplitDraft(bad.toString(),h->{});}catch(Exception expected){rejected=true;}ok(rejected);
   byte[] original=Files.readAllBytes(file.toPath());File copy=dir.resolve("edited.zip").toFile();
   try{
    JSONObject edited=new JSONObject(i.geometry);edited.getJSONArray("layers").getJSONObject(0).put("x",12).put("opacity",0.5);
    LargeRigTexturePack.Info saved=LargeRigTexturePack.rewrite(file,copy,edited.toString(),()->false);
    ok(new JSONObject(saved.geometry).getJSONArray("layers").getJSONObject(0).getDouble("x")==12);
    ok(Arrays.equals(original,Files.readAllBytes(file.toPath()))&&saved.uniqueBytes==i.uniqueBytes);
    ok(LargeRigTexturePack.inspect(copy,()->false).hash.equals(saved.hash));
    rejected=false;try{LargeRigTexturePack.rewrite(file,file,edited.toString(),()->false);}catch(IOException expected){rejected=true;}ok(rejected);
    edited.getJSONArray("layers").getJSONObject(0).put("texture_sha256","0".repeat(64));
    rejected=false;try{LargeRigTexturePack.editGeometry(i,edited.toString());}catch(IOException expected){rejected=true;}ok(rejected);
   }finally{Files.deleteIfExists(copy.toPath());}
   File added=dir.resolve("added.zip").toFile(),replaced=dir.resolve("replaced.zip").toFile(),removed=dir.resolve("removed.zip").toFile();
   try{
    byte[] different=TextureArchiveTest.png(0xfffedcba);
    LargeRigTexturePack.Info add=LargeRigTexturePack.modifyLayers(file,added,i.geometry,"add",0,different,()->false);
    ok(add.layers==2&&add.textures==2);
    LargeRigTexturePack.Info replace=LargeRigTexturePack.modifyLayers(added,replaced,add.geometry,"replace",0,different,()->false);
    ok(replace.layers==2&&replace.textures==1);
    LargeRigTexturePack.Info remove=LargeRigTexturePack.modifyLayers(replaced,removed,replace.geometry,"delete",0,null,()->false);
    ok(remove.layers==1&&remove.textures==1&&Arrays.equals(original,Files.readAllBytes(file.toPath())));
    File invalid=dir.resolve("invalid.zip").toFile();boolean refused=false;
    try{LargeRigTexturePack.modifyLayers(removed,invalid,remove.geometry,"delete",0,null,()->false);}catch(IOException expected){refused=true;}ok(refused&&!invalid.exists());
   }finally{Files.deleteIfExists(added.toPath());Files.deleteIfExists(replaced.toPath());Files.deleteIfExists(removed.toPath());}
   File workspaceRoot=dir.resolve("workspace").toFile();workspaceRoot.mkdir();
   try{
    LargeWorkspace workspace=new LargeWorkspace(workspaceRoot);
    CreatorProjectStore.Revision first=workspace.save(null,0,file,i.geometry,()->false);ok(first.number==1);
    JSONObject changed=new JSONObject(i.geometry);changed.getJSONArray("layers").getJSONObject(0).put("x",15);
    workspace.checkpoint(first.id,1,file,changed.toString(),()->false);ok(workspace.recovery(first.id)!=null&&workspace.history(first.id).size()==1);
    File restored=dir.resolve("checkpoint.zip").toFile();workspace.copyRevision(first.id,1,0,restored,()->false);
    ok(new JSONObject(LargeRigTexturePack.inspect(restored,()->false).geometry).getJSONArray("layers").getJSONObject(0).getInt("x")==15);
    CreatorProjectStore.Revision second=workspace.save(first.id,1,restored,changed.toString(),()->false);ok(second.number==2&&workspace.recovery(first.id)==null);restored.delete();
    boolean conflict=false;try{workspace.checkpoint(first.id,1,file,i.geometry,()->false);}catch(IOException expected){conflict=true;}ok(conflict);
   }finally{try(java.util.stream.Stream<Path> walk=Files.walk(workspaceRoot.toPath())){for(Path path:walk.sorted(Comparator.reverseOrder()).toArray(Path[]::new))Files.deleteIfExists(path);}}
   File created=dir.resolve("created.zip").toFile(),complete=dir.resolve("complete.zip").toFile();
   try{
    LargeRigTexturePack.Info fresh=LargeRigTexturePack.create(created,"New test",png,()->false);
    ok(fresh.layers==1&&fresh.textures==1&&fresh.legacyTextureBudget);
    boolean missing=false;try{LargeRigTexturePack.playable(created,fresh.geometry,()->false);}catch(IOException expected){missing=true;}ok(missing);
    JSONObject ready=new JSONObject(fresh.geometry);JSONArray rows=ready.getJSONArray("layers");JSONObject template=rows.getJSONObject(0);
    String[] kinds={"face","eyeL","eyeR","mouth"};String geometry=fresh.geometry;File current=created;
    for(int j=0;j<kinds.length;j++){
     File next=dir.resolve("piece-"+j+".zip").toFile();
     LargeRigTexturePack.Info add=LargeRigTexturePack.modifyLayers(current,next,geometry,"add",0,png,()->false);
     if(current!=created)current.delete();current=next;JSONObject edited=new JSONObject(add.geometry);
     edited.getJSONArray("layers").getJSONObject(j+1).put("kind",kinds[j]);geometry=edited.toString();
    }
    try{String playable=LargeRigTexturePack.playable(current,geometry,()->false);ok(new JSONObject(playable).getJSONArray("layers").length()==5&&!playable.contains("texture_sha256"));LargeRigTexturePack.rewrite(current,complete,geometry,()->false);ok(LargeRigTexturePack.inspect(complete,()->false).textures==1);}finally{current.delete();}
   }finally{created.delete();complete.delete();}
   byte[] savedBytes=Files.readAllBytes(file.toPath());
   LargeWorkspace.verifyCopy(file,new ByteArrayInputStream(savedBytes),()->false);
   boolean different=false;byte[] damaged=savedBytes.clone();damaged[0]^=1;
   try{LargeWorkspace.verifyCopy(file,new ByteArrayInputStream(damaged),()->false);}catch(IOException expected){different=true;}ok(different);
   boolean shortFile=false;try{LargeWorkspace.verifyCopy(file,new ByteArrayInputStream(Arrays.copyOf(savedBytes,savedBytes.length-1)),()->false);}catch(IOException expected){shortFile=true;}ok(shortFile);
   boolean extra=false;try{LargeWorkspace.verifyCopy(file,new ByteArrayInputStream(Arrays.copyOf(savedBytes,savedBytes.length+1)),()->false);}catch(IOException expected){extra=true;}ok(extra);
   boolean draftOnly=false;try{LargeRigTexturePack.runtimeGeometry(i,i.geometry);}catch(IOException expected){draftOnly=true;}ok(draftOnly);
   ok(MeshRevision.validHash(LargeRigTexturePack.runtimeHash(file)));
   System.out.println("LargeRigTexturePackTest passed");
  }finally{Files.deleteIfExists(file.toPath());Files.deleteIfExists(dir);}
 }
}
