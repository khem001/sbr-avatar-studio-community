package com.sbr.avatar;
import java.io.*;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.function.BooleanSupplier;
import org.json.JSONObject;
import org.json.JSONArray;

/** Bounded local handoff for aligned or explicitly framed PNGs. No new transport or rig engine. */
final class IkiLayerBundle {
 static final long MAX=44L*1024*1024,PIXELS=32_000_000L;
 interface Reader{byte[] read(String hash)throws Exception;}
 static final long FRAMED_WORK_PIXELS=64_000_000L;
 private static final long ORIGINAL_WORK_PIXELS=256_000_000L,ORIGINAL_LAYER_PIXELS=64_000_000L;
 static final class Frame {
  final int x,y,width,height;
  Frame(int x,int y,int width,int height){this.x=x;this.y=y;this.width=width;this.height=height;}
 }
 static final class Framed {
  final int width,height;
  final Map<String,String> hashes;
  final Map<String,Frame> frames;
  private Framed(int w,int h,Map<String,String> hashes,Map<String,Frame> frames){
   width=w;height=h;this.hashes=Collections.unmodifiableMap(hashes);this.frames=Collections.unmodifiableMap(frames);
  }
 }
 private static void exact(JSONObject row,String... expected)throws IOException{
  Set<String> fields=new HashSet<>();Iterator<String> it=row.keys();
  while(it.hasNext())fields.add(it.next());
  if(!fields.equals(new HashSet<>(Arrays.asList(expected))))throw new IOException("Framed layer fields");
 }
 private static int integer(JSONObject row,String key,int min,int max)throws Exception{
  Object v=row.get(key);if(!(v instanceof Integer)||(Integer)v<min||(Integer)v>max)throw new IOException("Invalid "+key);
  return (Integer)v;
 }
 /** Strict manifest; PNG bytes and dimensions are checked again on assembly. */
 static Framed framedManifest(JSONObject args)throws Exception{return framedManifest(args,false);}
 private static Framed framedManifest(JSONObject args,boolean original)throws Exception{
  exact(args,"canvas","layers");JSONObject c=args.getJSONObject("canvas");exact(c,"width","height");
  int side=original?PngLayer.CREATOR_MAX_DIM:PngLayer.MAX_DIM;
  int w=integer(c,"width",1,side),h=integer(c,"height",1,side);
  JSONArray rows=args.getJSONArray("layers");int n=rows.length();
  if(n<1||n>32||(long)w*h*n>(original?ORIGINAL_WORK_PIXELS:FRAMED_WORK_PIXELS))throw new IOException("Framed layer work budget");
  // Preserve the existing remote canonical name order and local plan order.
  Map<String,String> hashes=original?new LinkedHashMap<>():new TreeMap<>();
  Map<String,Frame> frames=original?new LinkedHashMap<>():new TreeMap<>();
  Set<String> seen=new HashSet<>();long pixels=0;
  for(int i=0;i<n;i++){
   JSONObject row=rows.getJSONObject(i);exact(row,"name","sha256","x","y","width","height");
   Object name=row.get("name"),hash=row.get("sha256");
   if(!(name instanceof String)||!((String)name).matches("[A-Za-z0-9_]{1,80}\\.png")||
      !seen.add(((String)name).toLowerCase(Locale.ROOT))||!(hash instanceof String)||!MeshRevision.validHash((String)hash))
     throw new IOException("Layer identity");
   int x=integer(row,"x",0,w-1),y=integer(row,"y",0,h-1);
   int fw=integer(row,"width",1,w-x),fh=integer(row,"height",1,h-y);
   if((pixels+=(long)fw*fh)>(original?ORIGINAL_LAYER_PIXELS:PIXELS))throw new IOException("Layer pixel budget");
   hashes.put((String)name,(String)hash);frames.put((String)name,new Frame(x,y,fw,fh));
  }
  return new Framed(w,h,hashes,frames);
 }
 static void writeFramed(File destination,Framed manifest,Reader reader,BooleanSupplier allowed)throws Exception{
  if(manifest==null)throw new IOException("Framed manifest");
  writeInternal(destination,manifest.hashes,reader,allowed,false,manifest,false);
 }
 static void write(File destination,Map<String,String> manifest,Reader reader,BooleanSupplier allowed)throws Exception{
  write(destination,manifest,reader,allowed,false);
 }
 // Only the local batch path can explicitly request the larger envelope.
 // Remote callers retain the original pixel budget.
 static void write(File destination,Map<String,String> manifest,Reader reader,BooleanSupplier allowed,boolean high)throws Exception{
  writeInternal(destination,manifest,reader,allowed,high,null,false);
 }
 static boolean bundleSpace(long usable,long nextBytes){return nextBytes>=0&&nextBytes<=MAX&&usable>=CreatorProjectStore.RESERVE&&usable-CreatorProjectStore.RESERVE>=nextBytes;}
 // Only source-bound local batch calls this; no remote admission change.
 static void writeOriginalBatch(File destination,int w,int h,Map<String,String> manifest,Map<String,int[]> frames,Reader reader,BooleanSupplier allowed)throws Exception{
  if(manifest==null||frames==null||manifest.isEmpty()||manifest.size()>32||!manifest.keySet().equals(frames.keySet()))throw new IOException("Original batch frame manifest");
  JSONArray rows=new JSONArray();
  for(String name:manifest.keySet()){
   int[] f=frames.get(name);
   if(f==null||f.length!=4)throw new IOException("Original batch frame shape");
   rows.put(new JSONObject().put("name",name).put("sha256",manifest.get(name)).put("x",f[0]).put("y",f[1]).put("width",f[2]).put("height",f[3]));
  }
  Framed checked=framedManifest(new JSONObject().put("canvas",new JSONObject().put("width",w).put("height",h)).put("layers",rows),true);
  writeInternal(destination,checked.hashes,reader,allowed,true,checked,true);
 }
 private static void writeInternal(File destination,Map<String,String> manifest,Reader reader,BooleanSupplier allowed,boolean high,Framed framed,boolean originalPixels)throws Exception{
  if(manifest==null||manifest.isEmpty()||manifest.size()>32||!allowed.getAsBoolean())throw new IOException("Layer count or permission");
  File dir=destination.getAbsoluteFile().getParentFile();
  if(!dir.isDirectory()||!bundleSpace(dir.getUsableSpace(),4096))throw new IOException("Bundle storage");
  File temp=File.createTempFile("iki-bundle-",".tmp",dir);
  int w=0,h=0;long pixels=0,encoded=0;boolean first=true;
  try{
   try(FileOutputStream out=new FileOutputStream(temp);BufferedWriter writer=new BufferedWriter(new OutputStreamWriter(out,StandardCharsets.UTF_8))){
    if(framed==null)writer.write("{\"format\":\"sbrlayers/1\",\"layers\":[");
    else writer.write("{\"format\":\"sbrlayers/2\",\"canvas\":{\"width\":"+framed.width+",\"height\":"+framed.height+"},\"layers\":[");
    for(Map.Entry<String,String> e:manifest.entrySet()){
     if(!allowed.getAsBoolean())throw new InterruptedIOException("Permission");
     String name=e.getKey(),hash=e.getValue();
     if(name==null||!name.matches("[A-Za-z0-9_]{1,80}\\.png")||!MeshRevision.validHash(hash))throw new IOException("Layer name or hash");
     byte[] png=reader.read(hash);
     long px=originalPixels?PngLayer.inspectCreator(png):PngLayer.inspect(png);
     if(!hash.equals(MeshRevision.hash(new ByteArrayInputStream(png))))throw new IOException("Layer hash mismatch");
     ByteBuffer b=ByteBuffer.wrap(png);int pw=b.getInt(16),ph=b.getInt(20);
     Frame frame=framed==null?null:framed.frames.get(name);
     if(framed!=null){
      if(frame==null||pw!=frame.width||ph!=frame.height)throw new IOException("Layer frame PNG dimensions differ");
     }else if(w==0){w=pw;h=ph;}else if(pw!=w||ph!=h)throw new IOException("Layer canvases differ");
     if((pixels+=px)>(high?ORIGINAL_LAYER_PIXELS:PIXELS))throw new IOException("Layer pixel budget");
     long encodedLength=((long)png.length+2)/3*4;
     if((encoded+=encodedLength)>MAX-65536)throw new IOException("Bundle budget");
     // Flush previous rows so usable space reflects already-written bytes.
     // Reserve the next actual payload and bounded metadata, not 44 MiB.
     writer.flush();
     if(!bundleSpace(dir.getUsableSpace(),encodedLength+1024))throw new IOException("Bundle storage");
     String data=Base64.getEncoder().encodeToString(png);
     if(!first)writer.write(',');first=false;
     writer.write("{\"name\":"+JSONObject.quote(name)+",\"png\":\"");writer.write(data);writer.write("\"");
     if(frame!=null)writer.write(",\"x\":"+frame.x+",\"y\":"+frame.y+",\"width\":"+frame.width+",\"height\":"+frame.height);
     writer.write("}");
    }
    writer.flush();if(!bundleSpace(dir.getUsableSpace(),32))throw new IOException("Bundle storage");
    writer.write("],\"warnings\":[]}");writer.flush();out.getFD().sync();
   }
   if(temp.length()>MAX||!allowed.getAsBoolean())throw new IOException("Bundle size or permission");
   Files.move(temp.toPath(),destination.toPath(),StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);
  }finally{temp.delete();}
 }
 /** Identify by bytes, never the provider's display name or MIME type. */
 static boolean isPsd(BufferedInputStream in)throws IOException{
  in.mark(4);
  try{
   return in.read()=='8'&&in.read()=='B'&&in.read()=='P'&&in.read()=='S';
  }finally{in.reset();}
 }
 /** Stage a user-selected prepared layer bundle without a whole-file heap copy.
  * The shared Creator parser remains authoritative for JSON, PNG, roles and rig quality.
  * Destination must be a private temporary file owned by the caller. */
 static void stagePrepared(BufferedInputStream in,File dest,BooleanSupplier allowed)throws IOException{
  boolean success=false;
  try{
   if(!allowed.getAsBoolean())throw new InterruptedIOException("Cancelled");
   in.mark(4096);int first=-1;
   for(int i=0;i<4096;i++){first=in.read();if(first!=' '&&first!='\t'&&first!='\r'&&first!='\n')break;}
   in.reset();
   if(first!='{')throw new IOException("Expected PSD or .sbrlayers JSON");
   long total=0;File directory=dest.getAbsoluteFile().getParentFile();
   if(!directory.isDirectory()||!bundleSpace(directory.getUsableSpace(),4096))throw new IOException("Bundle storage");
   try(FileOutputStream out=new FileOutputStream(dest)){
    byte[] buf=new byte[65536];int n;
    while((n=in.read(buf))!=-1){
     if(!allowed.getAsBoolean())throw new InterruptedIOException("Cancelled");
     if((total+=n)>MAX)throw new IOException("Layer bundle exceeds budget");
     if(!bundleSpace(directory.getUsableSpace(),n))throw new IOException("Bundle storage");
     out.write(buf,0,n);
    }
    if(total<2||!allowed.getAsBoolean())throw new IOException("Empty bundle or cancelled");
    out.getFD().sync();
   }
   success=true;
  }finally{if(!success)dest.delete();}
 }
 /** Store original converted layer bytes by content hash; deduplicate revisions. */
 static final long ARCHIVE_MAX=2L*1024*1024*1024;
 static synchronized JSONObject inventory(File root,BooleanSupplier allowed)throws Exception{return inventory(root,allowed,false);}
 static synchronized JSONObject inventory(File root,BooleanSupplier allowed,boolean diskCapacity)throws Exception{
  if(!allowed.getAsBoolean())throw new InterruptedIOException("Permission");
  long bytes=0;int count=0;
  if(root.exists())try(DirectoryStream<Path> files=Files.newDirectoryStream(root.toPath())){for(Path f:files){if(!allowed.getAsBoolean())throw new InterruptedIOException("Permission");if(f.getFileName().toString().matches("[a-f0-9]{64}\\.json")&&Files.isRegularFile(f,LinkOption.NOFOLLOW_LINKS)){count++;bytes+=Files.size(f);}}}
  File disk=root.exists()?root:root.getAbsoluteFile().getParentFile();
  return new JSONObject().put("files",count).put("bytes",bytes).put("limit_bytes",diskCapacity?HubAssetInbox.diskLimit(bytes,disk.getUsableSpace()):ARCHIVE_MAX);
 }
 static synchronized String retain(File root,File source)throws Exception{return retain(root,source,true);}
 static synchronized String retain(File root,File source,boolean diskCapacity)throws Exception{
  if(!source.isFile()||source.length()<1||source.length()>MAX)throw new IOException("Source bundle size");
  if(!root.isDirectory()&&!root.mkdirs())throw new IOException("Source archive unavailable");
  String hash=MeshRevision.hashIkiSource(new FileInputStream(source));File dest=new File(root,hash+".json");
  if(dest.isFile()){if(!hash.equals(MeshRevision.hashIkiSource(new FileInputStream(dest))))throw new IOException("Stored source corrupt");return hash;}
  if(root.getUsableSpace()<HubAssetInbox.RESERVE+source.length()||!diskCapacity&&inventory(root,()->true,false).getLong("bytes")>ARCHIVE_MAX-source.length())throw new IOException("Source archive budget");
  File temp=File.createTempFile("iki-source-",".tmp",root);
  try{
   Files.copy(source.toPath(),temp.toPath(),StandardCopyOption.REPLACE_EXISTING);
   if(!hash.equals(MeshRevision.hashIkiSource(new FileInputStream(temp))))throw new IOException("Source changed");
   try(RandomAccessFile sync=new RandomAccessFile(temp,"rw")){sync.getFD().sync();}
   Files.move(temp.toPath(),dest.toPath(),StandardCopyOption.ATOMIC_MOVE);
   return hash;
  }finally{temp.delete();}
 }
 static final class SourceAbsent extends IOException{SourceAbsent(){super("Source absent");}}
 static final class SourceUnverifiable extends IOException{SourceUnverifiable(){super("Source unverifiable");}}
 /** Absence is a point-in-time observation, never proof of nonexecution. */
 static synchronized JSONObject proveRetainedDetailed(File root,String hash,BooleanSupplier allowed)throws Exception{
  if(!allowed.getAsBoolean())throw new InterruptedIOException("Permission");
  if(!MeshRevision.validHash(hash))throw new SourceUnverifiable();
  if(Files.notExists(root.toPath(),LinkOption.NOFOLLOW_LINKS)){if(!allowed.getAsBoolean())throw new InterruptedIOException("Permission");throw new SourceAbsent();}
  if(!Files.isDirectory(root.toPath(),LinkOption.NOFOLLOW_LINKS))throw new SourceUnverifiable();
  File target=new File(root,hash+".json");
  if(Files.notExists(target.toPath(),LinkOption.NOFOLLOW_LINKS)){if(!allowed.getAsBoolean())throw new InterruptedIOException("Permission");throw new SourceAbsent();}
  if(!Files.isRegularFile(target.toPath(),LinkOption.NOFOLLOW_LINKS))throw new SourceUnverifiable();
  try{return proveRetained(root,hash,allowed);}
  catch(InterruptedIOException e){throw e;}
  catch(Exception e){if(!allowed.getAsBoolean())throw new InterruptedIOException("Permission");throw new SourceUnverifiable();}
 }
 /** Read back canonical remote bundles, one bounded row at a time. */
 static JSONObject proveRetained(File root,String hash,BooleanSupplier allowed)throws Exception{
  if(!allowed.getAsBoolean())throw new InterruptedIOException("Permission");
  File file=verified(root,hash);JSONArray assets=new JSONArray();Set<String> names=new HashSet<>();
  try(BufferedReader in=Files.newBufferedReader(file.toPath(),StandardCharsets.UTF_8)){
   String prefix=until(in,'[',256,allowed);
   boolean framed=prefix.startsWith("{\"format\":\"sbrlayers/2\",\"canvas\":");
   if(!framed&&!prefix.equals("{\"format\":\"sbrlayers/1\",\"layers\":"))throw new IOException("Canonical source header");
   if(framed&&!prefix.matches("\\{\"format\":\"sbrlayers/2\",\"canvas\":\\{\"width\":[0-9]{1,4},\"height\":[0-9]{1,4}\\},\"layers\":"))throw new IOException("Canonical framed header");
   while(true){
    if(assets.length()>=32)throw new IOException("Source layer count");
    JSONObject row=new JSONObject(until(in,'}',(PngLayer.MAX_BYTES+2)/3*4+512,allowed)+"}");
    if(framed)exact(row,"name","png","x","y","width","height");else exact(row,"name","png");
    String name=row.getString("name");
    if(!name.matches("[A-Za-z0-9_]{1,80}\\.png")||!names.add(name.toLowerCase(Locale.ROOT)))throw new IOException("Source layer identity");
    byte[] png=Base64.getDecoder().decode(row.getString("png"));PngLayer.inspect(png);
    assets.put(new JSONObject().put("name",name).put("sha256",MeshRevision.hash(new ByteArrayInputStream(png))).put("bytes",png.length));
    int next=in.read();if(next==']')break;if(next!=',')throw new IOException("Source delimiter");
   }
   if(!until(in,'}',128,allowed).equals(",\"warnings\":[]")||in.read()!=-1)throw new IOException("Canonical source tail");
  }
  if(!allowed.getAsBoolean()||!hash.equals(MeshRevision.hashIkiSource(new FileInputStream(file))))throw new IOException("Source changed or permission");
  return new JSONObject().put("source_sha256",hash).put("source_verified",true).put("assets",assets).put("source_bytes",file.length()).put("release_authorized",false);
 }
 private static String until(BufferedReader in,char stop,int max,BooleanSupplier allowed)throws IOException{
  StringBuilder value=new StringBuilder();int ch;
  while((ch=in.read())!=-1){
   if(ch==stop)return value.toString();
   if(value.length()>=max)throw new IOException("Source field budget");
   if((value.length()&16383)==0&&!allowed.getAsBoolean())throw new InterruptedIOException("Permission");
   value.append((char)ch);
  }
  throw new EOFException("Incomplete source");
 }
 static File verified(File root,String hash)throws Exception{
  if(!MeshRevision.validHash(hash))throw new IOException("Source hash");
  File f=new File(root,hash+".json");if(!f.isFile()||f.length()<1||f.length()>MAX||!hash.equals(MeshRevision.hashIkiSource(new FileInputStream(f))))throw new IOException("Source archive unavailable or corrupt");
  return f;
 }
}
