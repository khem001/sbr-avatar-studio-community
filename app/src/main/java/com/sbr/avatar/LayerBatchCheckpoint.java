package com.sbr.avatar;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.ByteBuffer;
import java.nio.file.*;
import java.util.*;
import java.util.function.BooleanSupplier;

/** Explicit private fresh-batch or exact-parent additive checkpoint. No background jobs or publication. */
final class LayerBatchCheckpoint {
 static final Object LOCK=new Object();
 static final long MAX_TOTAL=30L*1024*1024,RESERVE=128L*1024*1024;
 private final File root;
 private final String plan;
 private final int width,height;
 private boolean originalPixels(){return ImageMaskEngine.highResolution(width,height);}
 private final Set<String> roles;
 private LayerBatchCheckpoint(File root,String plan,int w,int h,Set<String> roles){this.root=root;this.plan=plan;width=w;height=h;this.roles=roles;}
 private static File planFile(File root){return new File(root,"plan.json");}
 static boolean exists(File root){return planFile(root).isFile();}
 static byte[] bounded(File f,int max)throws IOException{
  if(!f.isFile()||f.length()<1||f.length()>max)throw new IOException("Checkpoint file missing or oversized");
  try(InputStream in=new FileInputStream(f);ByteArrayOutputStream out=new ByteArrayOutputStream()){
   byte[] buf=new byte[8192];int n;while((n=in.read(buf))!=-1){if(n>max-out.size())throw new IOException("Checkpoint file budget");out.write(buf,0,n);}return out.toByteArray();
  }
 }
 static LayerPromptPlan readPlan(File root,int w,int h)throws Exception{
  synchronized(LOCK){return LayerPromptPlan.read(new ByteArrayInputStream(bounded(planFile(root),LayerPromptPlan.MAX_BYTES)),w,h,ImageMaskEngine.highResolution(w,h));}
 }
 private static void write(File root,File dest,byte[] bytes,BooleanSupplier cancel)throws Exception{
  ImageMaskEngine.check(cancel);
  File temp=File.createTempFile("stage-",".tmp",root);
  try{
   try(FileOutputStream out=new FileOutputStream(temp)){out.write(bytes);out.getFD().sync();}
   ImageMaskEngine.check(cancel);Files.move(temp.toPath(),dest.toPath(),StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);
  }finally{temp.delete();}
 }
 static LayerBatchCheckpoint open(File root,LayerPromptPlan plan,String source,String background,BooleanSupplier cancel)throws Exception{
  return openBound(root,plan,source,background,null,null,cancel);
 }
 static LayerBatchCheckpoint openExtension(File root,LayerPromptPlan plan,LayerPromptPlan prior,String parent,String source,String background,BooleanSupplier cancel)throws Exception{
  if(prior==null||!plan.extensionOf(prior,parent))throw new IOException("Recovery requires an exact additive extension");
  prior.bind(source,background,prior.parentHash);
  Set<String> previous=new HashSet<>();for(LayerPromptPlan.Layer l:prior.layers)previous.add(l.role);
  return openBound(root,plan,source,background,parent,previous,cancel);
 }
 private static LayerBatchCheckpoint openBound(File root,LayerPromptPlan plan,String source,String background,String parent,Set<String> previous,BooleanSupplier cancel)throws Exception{
  plan.bind(source,background,parent);
  String json=plan.boundJson(source,background,parent);
  byte[] bytes=json.getBytes(StandardCharsets.UTF_8);
  if(bytes.length>LayerPromptPlan.MAX_BYTES)throw new IOException("Plan budget");
  if(!root.isDirectory()&&!root.mkdirs())throw new IOException("Cannot create recovery directory");
  if(root.getUsableSpace()<RESERVE+MAX_TOTAL)throw new IOException("Recovery storage budget");
  File[] stages=root.listFiles((d,n)->n.matches("stage-[0-9]+\\.tmp"));
  if(stages!=null)for(File f:stages)if(f.isFile()&&!Files.isSymbolicLink(f.toPath())&&f.getCanonicalFile().equals(f.getAbsoluteFile()))Files.deleteIfExists(f.toPath());
  if(exists(root)){
   if(!Arrays.equals(bytes,bounded(planFile(root),LayerPromptPlan.MAX_BYTES)))throw new IOException("Another saved layer job exists; resume or explicitly discard it");
  }else{
   File[] existing=root.listFiles();if(existing==null||existing.length!=0)throw new IOException("Unrecognized recovery files; discard checkpoint first");
   write(root,planFile(root),bytes,cancel);
  }
  Set<String> roles=new HashSet<>();for(LayerPromptPlan.Layer l:plan.layers)if(previous==null||!previous.contains(l.role))roles.add(l.role);
  return new LayerBatchCheckpoint(root,json,plan.width,plan.height,roles);
 }
 boolean tracks(String role){return roles.contains(role);}
 private File file(String role,String suffix)throws IOException{
  if(!roles.contains(role)||!role.matches("[A-Za-z0-9_]{1,64}"))throw new IOException("Recovery role");
  return new File(root,role+suffix);
 }
 static final class Entry{
  final byte[] png;final int[] frame;
  Entry(byte[] png,int[] frame){this.png=png;this.frame=frame;}
 }
 private int[] fullFrame(){return new int[]{0,0,width,height};}
 private String verify(byte[] png,int[] frame)throws Exception{
  LayerAlphaReview.checkedFrame(width,height,frame);
  if(!originalPixels()&&!Arrays.equals(frame,fullFrame()))throw new IOException("Legacy recovery requires aligned PNG");
  if(originalPixels())PngLayer.inspectCreator(png);else PngLayer.inspect(png);
  ByteBuffer b=ByteBuffer.wrap(png);
  if(b.getInt(16)!=frame[2]||b.getInt(20)!=frame[3])throw new IOException("Recovery canvas mismatch");
  return MeshRevision.hash(new ByteArrayInputStream(png));
 }
 private String marker(String hash,int[] frame)throws Exception{
  if(Arrays.equals(frame,fullFrame()))return hash; // read and write the original aligned format
  String data=hash+":"+frame[0]+":"+frame[1]+":"+frame[2]+":"+frame[3];
  return data+":"+MeshRevision.hash(new ByteArrayInputStream(data.getBytes(StandardCharsets.US_ASCII)));
 }
 Entry loadEntry(String role,BooleanSupplier cancel)throws Exception{
  ImageMaskEngine.check(cancel);File marker=file(role,".sha256");
  if(!marker.exists())return null;
  String expected=new String(bounded(marker,160),StandardCharsets.US_ASCII);
  int[] frame=fullFrame();
  if(expected.length()!=64){
   if(!originalPixels()||!expected.matches("[a-f0-9]{64}(:[0-9]{1,4}){4}:[a-f0-9]{64}"))throw new IOException("Recovery frame marker");
   String[] fields=expected.split(":");
   frame=new int[]{Integer.parseInt(fields[1]),Integer.parseInt(fields[2]),Integer.parseInt(fields[3]),Integer.parseInt(fields[4])};
  }
  byte[] png=bounded(file(role,".png"),originalPixels()?PngLayer.CREATOR_MAX_BYTES:PngLayer.MAX_BYTES);
  if(!expected.equals(marker(verify(png,frame),frame)))throw new IOException("Recovery PNG/frame hash mismatch: "+role);
  ImageMaskEngine.check(cancel);return new Entry(png,frame);
 }
 byte[] load(String role,BooleanSupplier cancel)throws Exception{Entry e=loadEntry(role,cancel);return e==null?null:e.png;}
 void save(String role,byte[] png,BooleanSupplier cancel)throws Exception{save(role,png,fullFrame(),cancel);}
 void save(String role,byte[] png,int[] frame,BooleanSupplier cancel)throws Exception{
  String hash=verify(png,frame);
  if(!plan.equals(new String(bounded(planFile(root),LayerPromptPlan.MAX_BYTES),StandardCharsets.UTF_8)))throw new IOException("Recovery plan changed");
  Entry old=loadEntry(role,cancel);
  if(old!=null){if(!Arrays.equals(old.png,png)||!Arrays.equals(old.frame,frame))throw new IOException("Committed recovery PNG/frame is immutable");return;}
  long total=png.length;
  for(String other:roles)if(!other.equals(role))total+=file(other,".png").length();
  if(total>MAX_TOTAL)throw new IOException("Recovery PNG budget");
  write(root,file(role,".png"),png,cancel);
  // Commit marker written after the verified PNG; no marker means retry this role.
  write(root,file(role,".sha256"),marker(hash,frame).getBytes(StandardCharsets.US_ASCII),cancel);
 }
 static void discard(File root)throws IOException{
  synchronized(LOCK){
   File[] files=root.listFiles();if(files==null){if(root.exists())throw new IOException("Recovery directory unavailable");return;}
   for(File f:files){if(!f.isFile())throw new IOException("Unexpected recovery directory");}
   for(File f:files)Files.deleteIfExists(f.toPath());
   Files.deleteIfExists(root.toPath());
  }
 }
}
