package com.sbr.avatar;

import android.graphics.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.function.BooleanSupplier;
import java.util.zip.*;
import org.json.*;

/** Lossless pixel checkpoints, separate from playable .sbrmesh. Private files only. */
final class ImageProjectArchive {
 static final int PNG_MAX=20*1024*1024,LOCAL_PNG_MAX=68*1024*1024,META_MAX=32768;
 interface Admission{void check(int w,int h)throws IOException;}
 private static boolean supported(int v){return v==1||v==2;}
 static final class State {
  String name; Bitmap source,original,result;byte[] background,mask;
  float[] polygon,sam,labels;boolean inverted,inpaint,preview;int feather,mode,stage,kind;
  void recycle(){for(Bitmap b:new Bitmap[]{source,original,result})if(b!=null&&!b.isRecycled())b.recycle();}
 }
 static JSONArray array(float[] a)throws JSONException{JSONArray out=new JSONArray();for(float v:a)out.put((double)v);return out;}
 static float[] readArray(JSONObject m,String key,int max)throws Exception{
  JSONArray a=m.getJSONArray(key);if(a.length()>max)throw new IOException("Too many points");float[] f=new float[a.length()];for(int i=0;i<f.length;i++){double d=a.getDouble(i);if(!Double.isFinite(d)||Math.abs(d)>ImageMaskEngine.EDITOR_SIDE)throw new IOException("Invalid coordinate");f[i]=(float)d;}return f;
 }
 private static void coords(float[] xy,int w,int h)throws IOException{if((xy.length&1)!=0)throw new IOException("Invalid points");for(int i=0;i<xy.length;i+=2)if(xy[i]<0||xy[i]>=w||xy[i+1]<0||xy[i+1]>=h)throw new IOException("Point outside image");}
 private static void validate(State s)throws Exception{
  if(s.source==null||s.name==null||s.name.trim().isEmpty()||s.name.length()>80)throw new IOException("Invalid project");
  int w=s.source.getWidth(),h=s.source.getHeight(),n=ImageMaskEngine.editorCount(w,h);
  for(Bitmap b:new Bitmap[]{s.original,s.result})if(b!=null&&(b.getWidth()!=w||b.getHeight()!=h))throw new IOException("Image size mismatch");
  for(byte[] b:new byte[][]{s.background,s.mask})if(b!=null&&b.length!=n)throw new IOException("Mask size mismatch");
  if((s.result==null)!=(s.mask==null)||(s.inpaint&&s.result==null)||(s.preview&&s.result==null))throw new IOException("Invalid result state");
  if(s.polygon.length>ImageMaskEngine.MAX_POINTS*2)throw new IOException("Invalid point count");
  coords(s.polygon,w,h);LegacyImageProjectV1.validatePrompts(s.sam,s.labels,w,h,s.mode);
  if(s.feather<0||s.feather>ImageMaskEngine.MAX_FEATHER||s.mode<0||s.mode>2||s.stage<0||s.stage>3||s.kind<0||s.kind>=AlignedRigSource.ORDER.length)throw new IOException("Invalid editor settings");
 }
 private static void entry(ZipOutputStream z,String name,byte[] data)throws IOException{z.putNextEntry(new ZipEntry(name));z.write(data);z.closeEntry();}
 private static void png(ZipOutputStream z,String name,Bitmap b,int limit,long[] total)throws IOException{
  if(b==null)return;z.putNextEntry(new ZipEntry(name));
  OutputStream bounded=new OutputStream(){
   long count;
   void reserve(int n)throws IOException{if(n>limit-count||n>CreatorProjectStore.MAX_REVISION-total[0])throw new IOException("PNG / project archive budget");count+=n;total[0]+=n;}
   @Override public void write(int value)throws IOException{reserve(1);z.write(value);}
   @Override public void write(byte[] bytes,int off,int len)throws IOException{reserve(len);z.write(bytes,off,len);}
  };
  if(!b.compress(Bitmap.CompressFormat.PNG,100,bounded))throw new IOException("Encode PNG failed");z.closeEntry();
 }
 static void save(File dest,State s,File work,BooleanSupplier cancel)throws Exception{
  validate(s);ImageMaskEngine.check(cancel);
  int version=ImageMaskEngine.highResolution(s.source.getWidth(),s.source.getHeight())||s.polygon.length>256||s.feather>16?2:1;
  JSONObject m=new JSONObject().put("version",version).put("name",s.name).put("width",s.source.getWidth()).put("height",s.source.getHeight()).put("polygon",array(s.polygon)).put("sam",array(s.sam)).put("labels",array(s.labels)).put("invert",s.inverted).put("feather",s.feather).put("mode",s.mode).put("stage",s.stage).put("kind",s.kind).put("inpaint",s.inpaint).put("preview",s.preview);
  try(FileOutputStream raw=new FileOutputStream(dest);ZipOutputStream z=new ZipOutputStream(new BufferedOutputStream(raw))){
   byte[] meta=m.toString().getBytes(StandardCharsets.UTF_8);if(meta.length>META_MAX)throw new IOException("Project metadata budget");
   long[] rawTotal={meta.length+(s.background==null?0:s.background.length)+(s.mask==null?0:s.mask.length)};
   int pngLimit=version==2?LOCAL_PNG_MAX:PNG_MAX;
   z.setLevel(1);entry(z,"manifest.json",meta);ImageMaskEngine.check(cancel);
   png(z,"source.png",s.source,pngLimit,rawTotal);ImageMaskEngine.check(cancel);png(z,"original.png",s.original,pngLimit,rawTotal);ImageMaskEngine.check(cancel);png(z,"result.png",s.result,pngLimit,rawTotal);
   if(s.background!=null)entry(z,"background.bin",s.background);if(s.mask!=null)entry(z,"mask.bin",s.mask);
   long total=0;byte[] buf=new byte[65536];for(String k:AlignedRigSource.ORDER){ImageMaskEngine.check(cancel);File f=new File(work,k+".png");if(!f.isFile())continue;if(ImageMaskEngine.highResolution(s.source.getWidth(),s.source.getHeight())||f.length()>PngLayer.MAX_BYTES||(total+=f.length())>AlignedRigSource.MAX_TOTAL||(rawTotal[0]+=f.length())>CreatorProjectStore.MAX_REVISION)throw new IOException("Layer budget exceeded");
    z.putNextEntry(new ZipEntry("layers/"+k+".png"));try(InputStream in=new FileInputStream(f)){int n;while((n=in.read(buf))!=-1){ImageMaskEngine.check(cancel);z.write(buf,0,n);}}z.closeEntry();}
   ImageMaskEngine.check(cancel);z.finish();z.flush();raw.getFD().sync();
  }
 }
 private static byte[] read(ZipFile z,ZipEntry e,int limit,BooleanSupplier cancel)throws Exception{
  if(e==null)return null;if(e.getSize()<0||e.getSize()>limit||e.getCrc()<0)throw new IOException("Invalid archive entry");
  try(InputStream in=z.getInputStream(e);ByteArrayOutputStream out=new ByteArrayOutputStream((int)Math.min(e.getSize(),65536))){
   CRC32 crc=new CRC32();byte[] b=new byte[65536];int n;while((n=in.read(b))!=-1){ImageMaskEngine.check(cancel);if(n>limit-out.size())throw new IOException("Entry exceeds budget");out.write(b,0,n);crc.update(b,0,n);}
   if(out.size()!=e.getSize()||crc.getValue()!=e.getCrc())throw new IOException("Archive integrity check failed");return out.toByteArray();
  }
 }
 private static Bitmap decode(byte[] data,int w,int h)throws Exception{
  if(data==null)return null;BitmapFactory.Options b=new BitmapFactory.Options();b.inJustDecodeBounds=true;BitmapFactory.decodeByteArray(data,0,data.length,b);
  if(!"image/png".equals(b.outMimeType)||b.outWidth!=w||b.outHeight!=h)throw new IOException("Invalid saved PNG size");
  BitmapFactory.Options o=new BitmapFactory.Options();o.inPreferredConfig=Bitmap.Config.ARGB_8888;o.inScaled=false;
  Bitmap bitmap=BitmapFactory.decodeByteArray(data,0,data.length,o);if(bitmap==null)throw new IOException("Saved PNG decode failed");return bitmap;
 }
 static byte[] creatorImage(File f,String entry,BooleanSupplier cancel)throws Exception{
  if(!Arrays.asList("source","original","result").contains(entry)||f.length()>CreatorProjectStore.MAX_REVISION)throw new IOException("Invalid image request");
  try(ZipFile z=new ZipFile(f)){byte[] bytes=read(z,z.getEntry(entry+".png"),PNG_MAX,cancel);if(bytes==null)throw new IOException("Image missing");return bytes;}
 }
 static String title(File f)throws Exception{
  if(f.length()>CreatorProjectStore.MAX_REVISION)throw new IOException("Oversize revision");try(ZipFile z=new ZipFile(f)){
   byte[] b=read(z,z.getEntry("manifest.json"),META_MAX,()->false);if(b==null)throw new IOException("Missing manifest");JSONObject j=new JSONObject(new String(b,StandardCharsets.UTF_8));String s=j.getString("name");if(s.trim().isEmpty()||s.length()>80||!supported(j.getInt("version")))throw new IOException("Invalid project metadata");return s;
  }
 }
 static State load(File f,File newWork,BooleanSupplier cancel)throws Exception{return load(f,newWork,cancel,(w,h)->{ImageMaskEngine.count(w,h);});}
 static State load(File f,File newWork,BooleanSupplier cancel,Admission admission)throws Exception{
  if(f.length()>CreatorProjectStore.MAX_REVISION)throw new IOException("Oversize revision");
  State s=new State();boolean ok=false;
  try(ZipFile z=new ZipFile(f)){
   HashMap<String,ZipEntry> entries=new HashMap<>();Enumeration<? extends ZipEntry> all=z.entries();
   HashSet<String> allowed=new HashSet<>(Arrays.asList("manifest.json","source.png","original.png","result.png","background.bin","mask.bin"));
   for(String k:AlignedRigSource.ORDER)allowed.add("layers/"+k+".png");
   long bytes=0;while(all.hasMoreElements()){ZipEntry e=all.nextElement();if(e.isDirectory()||!allowed.contains(e.getName())||entries.put(e.getName(),e)!=null||e.getSize()<0||(bytes+=e.getSize())>CreatorProjectStore.MAX_REVISION)throw new IOException("Invalid project archive");}
   byte[] meta=read(z,entries.get("manifest.json"),META_MAX,cancel);if(meta==null)throw new IOException("Missing manifest");
   JSONObject m=new JSONObject(new String(meta,StandardCharsets.UTF_8));int version=m.getInt("version");if(!supported(version))throw new IOException("Unsupported project version");
   int w=m.getInt("width"),h=m.getInt("height"),n=ImageMaskEngine.editorCount(w,h);if(version==1)ImageMaskEngine.count(w,h);admission.check(w,h);s.name=m.getString("name");
   s.polygon=readArray(m,"polygon",ImageMaskEngine.MAX_POINTS*2);s.sam=readArray(m,"sam",LegacyImageProjectV1.MAX_PROMPTS*2);s.labels=readArray(m,"labels",LegacyImageProjectV1.MAX_PROMPTS);
   s.inverted=m.getBoolean("invert");s.feather=m.getInt("feather");s.mode=m.getInt("mode");s.stage=m.getInt("stage");s.kind=m.getInt("kind");s.inpaint=m.getBoolean("inpaint");s.preview=m.getBoolean("preview");
   if(version==1&&(s.polygon.length>256||s.feather>16))throw new IOException("Legacy project limits");
   int pngLimit=version==2?LOCAL_PNG_MAX:PNG_MAX;
   s.source=decode(read(z,entries.get("source.png"),pngLimit,cancel),w,h);s.original=decode(read(z,entries.get("original.png"),pngLimit,cancel),w,h);s.result=decode(read(z,entries.get("result.png"),pngLimit,cancel),w,h);
   s.background=read(z,entries.get("background.bin"),n,cancel);s.mask=read(z,entries.get("mask.bin"),n,cancel);validate(s);
   long total=0;for(String k:AlignedRigSource.ORDER){byte[] b=read(z,entries.get("layers/"+k+".png"),PngLayer.MAX_BYTES,cancel);if(b==null)continue;
    if(ImageMaskEngine.highResolution(w,h)||(total+=b.length)>AlignedRigSource.MAX_TOTAL)throw new IOException("Layer budget exceeded");PngLayer.inspect(b);
    Bitmap decoded=decode(b,w,h);decoded.recycle();try(FileOutputStream out=new FileOutputStream(new File(newWork,k+".png"))){out.write(b);}
   }
   ImageMaskEngine.check(cancel);ok=true;return s;
  }finally{if(!ok)s.recycle();}
 }
}
