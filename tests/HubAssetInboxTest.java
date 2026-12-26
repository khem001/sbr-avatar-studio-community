package com.sbr.avatar;
import java.io.*;
import java.nio.file.*;
import java.util.*;
public final class HubAssetInboxTest{
 static void check(boolean v){if(!v)throw new AssertionError();}
 static final class JSONObjectProof{
  static void check(File file,String hash,byte[] png)throws Exception{
   org.json.JSONObject j=new org.json.JSONObject(Files.readString(file.toPath()));
   HubAssetInboxTest.check("sbrlayers/1".equals(j.getString("format"))&&j.getJSONArray("layers").length()==2);
   for(int i=0;i<2;i++){byte[] got=Base64.getDecoder().decode(j.getJSONArray("layers").getJSONObject(i).getString("png"));HubAssetInboxTest.check(Arrays.equals(got,png)&&hash.equals(MeshRevision.hash(new ByteArrayInputStream(got))));}
  }
 }
 public static void main(String[] args)throws Exception{
  File root=Files.createTempDirectory("asset-inbox").toFile();HubAssetInbox box=new HubAssetInbox(root,"qa-device");
  byte[] png=BenchmarkFixture.png(1);String hash=MeshRevision.hash(new ByteArrayInputStream(png));int offset=0;
  while(offset<png.length){int end=Math.min(png.length,offset+1000);String b64=Base64.getEncoder().encodeToString(Arrays.copyOfRange(png,offset,end));check(box.append(hash,png.length,offset,b64,()->true).getInt("next_offset")==end);check(box.append(hash,png.length,offset,b64,()->true).getInt("next_offset")==end);offset=end;}
  check(box.status(hash,png.length).getBoolean("ready"));check(box.png(hash,()->true).equals(PngLayer.PREFIX+Base64.getEncoder().encodeToString(png)));
  boolean rejected=false;try{box.png(hash,()->false);}catch(Exception e){rejected=true;}check(rejected);
  HubAssetInbox other=new HubAssetInbox(root,"other-device");check(!other.status(hash,png.length).getBoolean("ready"));
  check(Arrays.equals(box.verifiedPngBytes(hash,()->true),png));
  rejected=false;try{other.verifiedPngBytes(hash,()->true);}catch(IOException e){rejected=true;}check(rejected);
  rejected=false;try{box.verifiedPngBytes(hash,()->false);}catch(IOException e){rejected=true;}check(rejected);
  String bad="0".repeat(64);rejected=false;try{box.append(bad,png.length,1,Base64.getEncoder().encodeToString(new byte[]{1}),()->true);}catch(Exception e){rejected=true;}check(rejected);
  check(box.release(hash,()->true).getBoolean("removed"));check(!box.status(hash,png.length).getBoolean("ready"));check(!box.release(hash,()->true).getBoolean("removed"));
  // Raw direct ingestion candidate: use only already validated response bytes.
  // The decoder callback below is a test double, not Android BitmapFactory QA.
  int half=png.length/2;int[] decoded={0};
  HubAssetInbox.PngDecoder decoder=bytes->{check(Arrays.equals(bytes,png));decoded[0]++;};
  check(box.acceptDirectRange(hash,png.length,0,Arrays.copyOfRange(png,0,half),()->true,decoder).getInt("next_offset")==half);
  check(decoded[0]==0&&!box.status(hash,png.length).getBoolean("ready"));
  rejected=false;try{box.acceptDirectRange(hash,png.length,half+1,new byte[]{1},()->true,decoder);}catch(IOException e){rejected=true;}check(rejected);
  rejected=false;try{box.acceptDirectRange(hash,png.length,half,Arrays.copyOfRange(png,half,png.length),()->false,decoder);}catch(IOException e){rejected=true;}check(rejected);
  check(box.status(hash,png.length).getInt("next_offset")==half);
  check(box.acceptDirectRange(hash,png.length,half,Arrays.copyOfRange(png,half,png.length),()->true,decoder).getBoolean("ready"));
  check(decoded[0]==1);
  check(box.acceptDirectRange(hash,png.length,0,png,()->true,decoder).getBoolean("ready")&&decoded[0]==2);
  check(box.directStatus(hash,png.length,()->true,decoder).getBoolean("ready")&&decoded[0]==3);
  // Reject corrupt committed bytes before decoding or acknowledging.
  File committed=new File(new File(root,MeshRevision.hash("qa-device")),hash+".png");
  byte[] damaged=png.clone();damaged[damaged.length-1]^=1;Files.write(committed.toPath(),damaged);
  rejected=false;try{box.directStatus(hash,png.length,()->true,decoder);}catch(IOException e){rejected=true;}
  check(rejected&&decoded[0]==3);
  Files.write(committed.toPath(),png);
  java.util.concurrent.atomic.AtomicBoolean allowed=new java.util.concurrent.atomic.AtomicBoolean(true);
  rejected=false;try{box.directStatus(hash,png.length,allowed::get,bytes->{check(Arrays.equals(bytes,png));allowed.set(false);});}catch(IOException e){rejected=true;}
  check(rejected);
  box.release(hash,()->true);
  rejected=false;try{box.acceptDirectRange(hash,png.length,0,png,()->true,bytes->{throw new IOException("decode rejected");});}catch(IOException e){rejected=true;}
  check(rejected&&!box.status(hash,png.length).getBoolean("ready"));
  rejected=false;try{box.acceptDirectRange(hash,png.length,0,png,()->true,null);}catch(IOException e){rejected=true;}check(rejected);
  // Integrated local candidate: rejected headers/length do not create inbox data.
  HubDirectPngResponse.Range full=HubDirectPngResponse.plan(png.length,0,HubDirectPngResponse.MAX_BYTES);
  String tag="\""+hash+"\"",length=Integer.toString(png.length);
  rejected=false;try{box.receiveDirectResponse(hash,full,302,"image/png",null,length,null,tag,tag,new ByteArrayInputStream(png),()->true,decoder);}catch(IOException e){rejected=true;}
  check(rejected&&box.status(hash,png.length).getInt("next_offset")==0);
  rejected=false;try{box.receiveDirectResponse(hash,full,200,"image/png",null,length,null,tag,tag,new ByteArrayInputStream(Arrays.copyOf(png,png.length-1)),()->true,decoder);}catch(IOException e){rejected=true;}
  check(rejected&&box.status(hash,png.length).getInt("next_offset")==0);
  check(box.receiveDirectResponse(hash,full,200,"image/png",null,length,null,tag,tag,new ByteArrayInputStream(png),()->true,decoder).getBoolean("ready"));
  check(box.png(hash,()->true).equals(PngLayer.PREFIX+Base64.getEncoder().encodeToString(png)));
  // Batch preflight is read-only; verified data may be reused, partial and
  // corrupt files must never be counted as ready or silently deleted.
  String batchMissing="1".repeat(64),batchPartial="2".repeat(64),batchFull="3".repeat(64),batchCorrupt="4".repeat(64),batchStale="5".repeat(64);
  File batchFolder=committed.getParentFile();
  Files.write(new File(batchFolder,batchPartial+".part").toPath(),Arrays.copyOf(png,half));
  Files.write(new File(batchFolder,batchFull+".part").toPath(),png);
  Files.write(new File(batchFolder,batchCorrupt+".png").toPath(),png);
  File staleFile=new File(batchFolder,batchStale+".part");Files.write(staleFile.toPath(),Arrays.copyOf(png,half));
  Files.setLastModifiedTime(staleFile.toPath(),java.nio.file.attribute.FileTime.fromMillis(System.currentTimeMillis()-90000000L));
  org.json.JSONArray batchAssets=new org.json.JSONArray();for(String key:new String[]{hash,batchMissing,batchPartial,batchFull,batchCorrupt,batchStale})batchAssets.put(new org.json.JSONObject().put("sha256",key).put("total_bytes",png.length));
  int[] batchDecodes={0},batchProgress={0};
  org.json.JSONObject batchResult=box.statusBatch(batchAssets,()->true,bytes->{check(Arrays.equals(bytes,png));batchDecodes[0]++;},n->batchProgress[0]=n);
  check(batchResult.getInt("ready")==1&&batchResult.getInt("missing")==1&&batchResult.getInt("partial")==1&&batchResult.getInt("needs_finalize")==1&&batchResult.getInt("blocked")==2);
  check(batchResult.getLong("ready_bytes")==png.length&&batchResult.getLong("total_bytes")==6L*png.length&&!batchResult.getBoolean("all_ready")&&!batchResult.getBoolean("transfer_authorized"));
  check(batchDecodes[0]==1&&batchProgress[0]==6);
  org.json.JSONArray batchRows=batchResult.getJSONArray("assets");
  check(batchRows.getJSONObject(2).getInt("next_offset")==half&&batchRows.getJSONObject(3).getString("status").equals("needs_finalize"));
  check(batchRows.getJSONObject(4).getString("status").equals("blocked")&&!batchRows.getJSONObject(4).has("next_offset"));
  check(batchRows.getJSONObject(5).getString("status").equals("expired_partial")&&staleFile.isFile());
  check(new File(batchFolder,batchFull+".part").isFile()&&!new File(batchFolder,batchFull+".png").exists());
  check(other.statusBatch(batchAssets,()->true,bytes->{throw new AssertionError("Other installation");},null).getInt("missing")==6);
  boolean[] batchPermit={true};rejected=false;try{box.statusBatch(batchAssets,()->batchPermit[0],bytes->{batchPermit[0]=false;},null);}catch(InterruptedIOException e){rejected=true;}check(rejected);
  rejected=false;try{box.statusBatch(new org.json.JSONArray().put(batchAssets.getJSONObject(0)).put(batchAssets.getJSONObject(0)),()->true,bytes->{throw new AssertionError("Validate before reading");},null);}catch(IOException e){rejected=true;}check(rejected);
  org.json.JSONObject decodeFailure=box.statusBatch(new org.json.JSONArray().put(batchAssets.getJSONObject(0)),()->true,bytes->{throw new IOException("Decoder failure");},null);
  check(decodeFailure.getInt("blocked")==1&&committed.isFile());
  for(String key:new String[]{batchPartial,batchFull,batchCorrupt,batchStale})box.release(key,()->true);
  File prepared=new File(root,"prepared.json");
  byte[] preparedBytes="{\"format\":\"sbrlayers/1\",\"layers\":[]}".getBytes(java.nio.charset.StandardCharsets.UTF_8);
  IkiLayerBundle.stagePrepared(new BufferedInputStream(new ByteArrayInputStream(preparedBytes)),prepared,()->true);
  check(Arrays.equals(preparedBytes,Files.readAllBytes(prepared.toPath())));
  rejected=false;try{IkiLayerBundle.stagePrepared(new BufferedInputStream(new ByteArrayInputStream(preparedBytes)),prepared,()->false);}catch(IOException e){rejected=true;}
  check(rejected&&!prepared.exists());
  check(IkiLayerBundle.bundleSpace(CreatorProjectStore.RESERVE+4096,4096));
  check(!IkiLayerBundle.bundleSpace(CreatorProjectStore.RESERVE+4095,4096));
  check(!IkiLayerBundle.bundleSpace(Long.MAX_VALUE,IkiLayerBundle.MAX+1));
  check(!IkiLayerBundle.bundleSpace(Long.MAX_VALUE,-1));
  File bundle=new File(root,"layers.json");Map<String,String> manifest=new LinkedHashMap<>();manifest.put("face.png",hash);manifest.put("eye_L.png",hash);
  box.writeIkiBundle(bundle,manifest,()->true);
  JSONObjectProof.check(bundle,hash,png);
  String sourceHash=IkiLayerBundle.retain(new File(root,"retained"),bundle);
  check(sourceHash.equals(IkiLayerBundle.retain(new File(root,"retained"),bundle)));
  byte[] original=Files.readAllBytes(bundle.toPath());
  rejected=false;try{box.writeIkiBundle(bundle,manifest,()->false);}catch(Exception e){rejected=true;}check(rejected&&Arrays.equals(original,Files.readAllBytes(bundle.toPath())));
  rejected=false;try{other.writeIkiBundle(bundle,manifest,()->true);}catch(Exception e){rejected=true;}check(rejected&&Arrays.equals(original,Files.readAllBytes(bundle.toPath())));
  check(Arrays.equals(original,Files.readAllBytes(IkiLayerBundle.verified(new File(root,"retained"),sourceHash).toPath())));
  int pw=java.nio.ByteBuffer.wrap(png).getInt(16),ph=java.nio.ByteBuffer.wrap(png).getInt(20);
  org.json.JSONObject row=new org.json.JSONObject().put("name","face.png").put("sha256",hash).put("x",3).put("y",4).put("width",pw).put("height",ph);
  org.json.JSONObject framed=new org.json.JSONObject().put("canvas",new org.json.JSONObject().put("width",pw+6).put("height",ph+8)).put("layers",new org.json.JSONArray().put(row));
  File framedFile=new File(root,"framed.json");
  box.writeIkiFramedBundle(framedFile,IkiLayerBundle.framedManifest(framed),()->true);
  byte[] framedBytes=Files.readAllBytes(framedFile.toPath());
  org.json.JSONObject output=new org.json.JSONObject(Files.readString(framedFile.toPath()));
  check(output.getString("format").equals("sbrlayers/2")&&output.getJSONObject("canvas").getInt("width")==pw+6);
  org.json.JSONObject outRow=output.getJSONArray("layers").getJSONObject(0);
  check(outRow.getInt("x")==3&&outRow.getInt("y")==4&&Arrays.equals(Base64.getDecoder().decode(outRow.getString("png")),png));
  org.json.JSONObject badFrame=new org.json.JSONObject(framed.toString());badFrame.getJSONArray("layers").getJSONObject(0).put("width",pw+1);
  rejected=false;try{box.writeIkiFramedBundle(framedFile,IkiLayerBundle.framedManifest(badFrame),()->true);}catch(Exception e){rejected=true;}
  check(rejected&&Arrays.equals(framedBytes,Files.readAllBytes(framedFile.toPath())));
  rejected=false;try{other.writeIkiFramedBundle(framedFile,IkiLayerBundle.framedManifest(framed),()->true);}catch(Exception e){rejected=true;}
  check(rejected&&Arrays.equals(framedBytes,Files.readAllBytes(framedFile.toPath())));
  rejected=false;try{box.writeIkiFramedBundle(framedFile,IkiLayerBundle.framedManifest(framed),()->false);}catch(Exception e){rejected=true;}
  check(rejected&&Arrays.equals(framedBytes,Files.readAllBytes(framedFile.toPath())));
  // The local original-resolution path uses the same strict frame
  // validator but not the remote profile or any image-inference classes.
  File local=new File(root,"local-original.json");
  byte[] wide=PngLayerTest.png(2304,4);
  String wideHash=MeshRevision.hash(new ByteArrayInputStream(wide));
  Map<String,String> localManifest=new LinkedHashMap<>();
  localManifest.put("face.png",wideHash);localManifest.put("body.png",hash);
  Map<String,int[]> localFrames=new LinkedHashMap<>();
  localFrames.put("face.png",new int[]{1024,3000,2304,4});
  localFrames.put("body.png",new int[]{0,0,pw,ph});
  IkiLayerBundle.Reader readLocal=key->key.equals(wideHash)?wide:png;
  IkiLayerBundle.writeOriginalBatch(local,4096,4096,localManifest,localFrames,readLocal,()->true);
  byte[] localBytes=Files.readAllBytes(local.toPath());
  org.json.JSONObject localJson=new org.json.JSONObject(Files.readString(local.toPath()));
  check("sbrlayers/2".equals(localJson.getString("format"))&&localJson.getJSONObject("canvas").getInt("width")==4096);
  org.json.JSONObject firstLocal=localJson.getJSONArray("layers").getJSONObject(0);
  check("face.png".equals(firstLocal.getString("name"))&&firstLocal.getInt("x")==1024&&firstLocal.getInt("y")==3000&&Arrays.equals(Base64.getDecoder().decode(firstLocal.getString("png")),wide));
  org.json.JSONObject remoteLarge=new org.json.JSONObject().put("canvas",new org.json.JSONObject().put("width",4096).put("height",4096)).put("layers",new org.json.JSONArray().put(new org.json.JSONObject().put("name","face.png").put("sha256",wideHash).put("x",1024).put("y",3000).put("width",2304).put("height",4)));
  rejected=false;try{IkiLayerBundle.framedManifest(remoteLarge);}catch(IOException e){rejected=true;}check(rejected);
  localFrames.put("face.png",new int[]{2000,3000,2304,4});
  rejected=false;try{IkiLayerBundle.writeOriginalBatch(local,4096,4096,localManifest,localFrames,readLocal,()->true);}catch(IOException e){rejected=true;}
  check(rejected&&Arrays.equals(localBytes,Files.readAllBytes(local.toPath())));
  localFrames.put("face.png",new int[]{1024,3000,2303,4});
  rejected=false;try{IkiLayerBundle.writeOriginalBatch(local,4096,4096,localManifest,localFrames,readLocal,()->true);}catch(IOException e){rejected=true;}
  check(rejected&&Arrays.equals(localBytes,Files.readAllBytes(local.toPath())));
  HubAssetInbox expanded=new HubAssetInbox(root,"qa-device",true);
  org.json.JSONObject expandedUsage=expanded.inventory(()->true);
  check(expandedUsage.getInt("file_limit")==Integer.MAX_VALUE&&expandedUsage.getLong("global_limit_bytes")==HubAssetInbox.diskLimit(expandedUsage.getLong("global_bytes"),expandedUsage.getLong("free_bytes")));
  check(HubAssetInbox.diskLimit(100,HubAssetInbox.RESERVE+50)==150&&HubAssetInbox.diskLimit(100,0)==100);
  org.json.JSONObject usage=box.inventory(()->true);
  check(usage.getInt("ready_files")==1&&usage.getInt("partial_files")==0&&usage.getLong("installation_bytes")==png.length);
  check(other.inventory(()->true).getInt("ready_files")==0);
  check(IkiLayerBundle.inventory(new File(root,"retained"),()->true).getInt("files")==1);
  org.json.JSONObject proof=IkiLayerBundle.proveRetained(new File(root,"retained"),sourceHash,()->true);
  check(proof.getBoolean("source_verified")&&!proof.getBoolean("release_authorized")&&proof.getJSONArray("assets").length()==2);
  check(proof.getJSONArray("assets").getJSONObject(0).getString("sha256").equals(hash));
  String framedHash=IkiLayerBundle.retain(new File(root,"retained"),framedFile);
  org.json.JSONObject framedProof=IkiLayerBundle.proveRetained(new File(root,"retained"),framedHash,()->true);
  check(framedProof.getJSONArray("assets").getJSONObject(0).getString("sha256").equals(hash));
  rejected=false;try{IkiLayerBundle.proveRetained(new File(root,"retained"),framedHash,()->false);}catch(Exception e){rejected=true;}check(rejected);
  check(box.status(hash,png.length).getBoolean("ready"));
  rejected=false;try{box.inventory(()->false);}catch(Exception e){rejected=true;}check(rejected);
  File large=new File(root,"large-source.json");try(RandomAccessFile out=new RandomAccessFile(large,"rw")){out.setLength(5L*1024*1024);}
  String largeHash=IkiLayerBundle.retain(new File(root,"retained"),large);check(MeshRevision.validHash(largeHash));check(IkiLayerBundle.verified(new File(root,"retained"),largeHash).length()==large.length());
  HubAssetInbox.clearAll(root);
  try(java.util.stream.Stream<Path> paths=Files.walk(root.toPath())){for(Path p:paths.sorted(Comparator.reverseOrder()).toArray(Path[]::new))Files.deleteIfExists(p);}
  System.out.println("Bounded asset inbox: PNG integrity, chunk retry, installation isolation, permissions");
 }
}
