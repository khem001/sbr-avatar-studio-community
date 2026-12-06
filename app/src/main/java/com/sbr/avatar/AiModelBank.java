package com.sbr.avatar;

import android.content.Context;
import android.content.SharedPreferences;
import java.io.*;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.*;
import javax.net.ssl.HttpsURLConnection;
import org.json.JSONObject;

/** Local-only immutable model files; metadata committed with the payload. */
final class AiModelBank {
 private static final Object WRITE_LOCK=new Object();
 final File root;private final SharedPreferences prefs;
 AiModelBank(Context c){root=new File(c.getFilesDir(),"imageAiModels");root.mkdirs();prefs=c.getSharedPreferences("image_ai_selection_v1",Context.MODE_PRIVATE);}
 static final class Item{
  final String id,name,role,sha,source,rights;final long bytes;
  Item(String id,JSONObject m,long length)throws Exception{this.id=id;name=m.getString("name");role=m.getString("role");sha=AiModelFiles.sha(m.getString("sha256"));source=m.getString("source");rights=m.getString("rights");bytes=m.getLong("bytes");if(!AiModelFiles.role(role)||bytes!=length||bytes<64||bytes>AiModelFiles.MAX_FILE)throw new IOException("Invalid manifest");}
 }
 private File directory(String id)throws IOException{
  if(id==null||!id.matches("[a-f0-9-]{36}"))throw new IOException("Invalid model ID");
  File d=new File(root,id);if(!d.getCanonicalFile().getParentFile().equals(root.getCanonicalFile()))throw new IOException("Invalid directory");return d;
 }
 private Item item(File d)throws Exception{
  File f=new File(d,"model.onnx"),m=new File(d,"manifest.json");
  if(!f.isFile()||!m.isFile()||m.length()>16384)throw new IOException("Incomplete model");
  return new Item(d.getName(),new JSONObject(new String(Files.readAllBytes(m.toPath()),StandardCharsets.UTF_8)),f.length());
 }
 List<Item> list(){
  ArrayList<Item> out=new ArrayList<>();File[] ds=root.listFiles();if(ds!=null)for(File d:ds)if(d.isDirectory()&&d.getName().matches("[a-f0-9-]{36}"))try{out.add(item(d));}catch(Exception ignored){}
  out.sort(Comparator.comparing(a->a.name,String.CASE_INSENSITIVE_ORDER));return out;
 }
 // Include incomplete directories in usage accounting, not just valid manifests.
 long used(){long bytes=0;File[] ds=root.listFiles();if(ds!=null)for(File d:ds)if(d.isDirectory()){File f=new File(d,"model.onnx");if(f.isFile())bytes+=f.length();}return bytes;}
 int count(){File[] ds=root.listFiles();int n=0;if(ds!=null)for(File d:ds)if(d.isDirectory()&&d.getName().matches("[a-f0-9-]{36}"))n++;return n;}
 String selected(String role){return prefs.getString(role,"");}
 void select(Item i)throws Exception{if(!AiModelFiles.role(i.role))throw new IOException("Invalid role");Item stored=item(directory(i.id));if(!i.sha.equals(stored.sha)||!i.role.equals(stored.role))throw new IOException("Model changed");if(!prefs.edit().putString(i.role,i.id).commit())throw new IOException("บันทึกตัวเลือกไม่สำเร็จ");}
 static void removeStage(File d){new File(d,"model.onnx").delete();new File(d,"manifest.json").delete();d.delete();}
 void cleanup(){synchronized(WRITE_LOCK){File[] ds=root.listFiles();if(ds!=null)for(File d:ds)if(d.getName().matches("\\.stage-[a-f0-9-]{36}"))removeStage(d);}}
 void delete(Item i)throws Exception{synchronized(WRITE_LOCK){File d=directory(i.id);if(selected(i.role).equals(i.id)&&!prefs.edit().remove(i.role).commit())throw new IOException("ล้างตัวเลือกไม่ได้");removeStage(d);if(d.exists())throw new IOException("ลบไฟล์ไม่ครบ");}}
 interface Source {InputStream open()throws Exception;}
 Item install(String name,String role,String rights,String source,long expected,String hash,Source input,AiModelFiles.Transfer t)throws Exception{
  synchronized(WRITE_LOCK){
   if(!root.isDirectory()||name.trim().isEmpty()||name.length()>80||rights.trim().length()<5||rights.length()>2000||source.length()>2048||!AiModelFiles.role(role))throw new IOException("ข้อมูลโมเดลไม่ครบ");
   if(count()>=AiModelFiles.MAX_COUNT)throw new IOException("คลังเต็ม 12 โมเดล");
   long limit=AiModelFiles.limit(used(),root.getUsableSpace());AiModelFiles.size(expected,limit);
   String id=UUID.randomUUID().toString();File stage=new File(root,".stage-"+id);if(!stage.mkdir())throw new IOException("สร้างพื้นที่ชั่วคราวไม่ได้");
   File payload=new File(stage,"model.onnx");
   boolean committed=false;
   try{
    String actual;
    try(InputStream in=input.open();FileOutputStream out=new FileOutputStream(payload)){
     actual=AiModelFiles.transfer(in,out,expected,limit,hash,new AiModelFiles.Transfer(){
      long checked=-AiModelFiles.MIB;
      public boolean cancelled(){return t.cancelled();}
      public void progress(long n,long total)throws IOException{if(n-checked>=AiModelFiles.MIB){checked=n;if(root.getUsableSpace()<AiModelFiles.RESERVE)throw new IOException("พื้นที่สำรองต่ำกว่า 512 MiB");}t.progress(n,total);}
     });out.getFD().sync();
    }
    AiModelFiles.envelope(payload);
    if(t.cancelled())throw new InterruptedIOException("ยกเลิกแล้ว");
    JSONObject m=new JSONObject().put("name",name.trim()).put("role",role).put("rights",rights.trim()).put("source",source).put("sha256",actual).put("bytes",payload.length()).put("created",System.currentTimeMillis()).put("validation","envelope-only");
    try(FileOutputStream out=new FileOutputStream(new File(stage,"manifest.json"))){out.write(m.toString().getBytes(StandardCharsets.UTF_8));out.getFD().sync();}
    Item result=item(stage);if(t.cancelled())throw new InterruptedIOException("ยกเลิกแล้ว");
    File dest=directory(id);Files.move(stage.toPath(),dest.toPath(),StandardCopyOption.ATOMIC_MOVE);committed=true;
    return new Item(id,m,result.bytes);
   }finally{if(!committed)removeStage(stage);}
  }
 }
 String verify(Item i,AiModelFiles.Transfer t)throws Exception{
  synchronized(WRITE_LOCK){
   File d=directory(i.id);Item actual=item(d);if(!actual.sha.equals(i.sha))throw new IOException("Metadata changed");
   File f=new File(d,"model.onnx");try(InputStream in=new FileInputStream(f);OutputStream sink=new OutputStream(){public void write(int b){}public void write(byte[] b,int off,int n){}}){
    String digest=AiModelFiles.transfer(in,sink,actual.bytes,actual.bytes,actual.sha,t);AiModelFiles.envelope(f);return digest;
   }
  }
 }
 /** Only this immutable known hash is accepted by the first image inference adapter. */
 File verifiedAnimeModel(Item i,AiModelFiles.Transfer t)throws Exception{
  synchronized(WRITE_LOCK){
   if(!"background".equals(i.role)||!AnimeMaskMath.SHA.equals(i.sha))throw new IOException("Unsupported background model");
   if(!AnimeMaskMath.SHA.equals(verify(i,t)))throw new IOException("Wrong model hash");
   File f=new File(directory(i.id),"model.onnx");
   if(!f.getCanonicalFile().getParentFile().equals(directory(i.id).getCanonicalFile()))throw new IOException("Invalid model path");
   return f;
  }
 }
 File verifiedSamModel(Item i,AiModelFiles.Transfer t)throws Exception{
  synchronized(WRITE_LOCK){
   if(!SamMaskMath.known(i.role,i.sha)||!i.sha.equals(verify(i,t)))throw new IOException("Unsupported MobileSAM file");
   File f=new File(directory(i.id),"model.onnx");
   if(!f.getCanonicalFile().getParentFile().equals(directory(i.id).getCanonicalFile()))throw new IOException("Invalid model path");
   return f;
  }
 }
 File verifiedInpaintModel(Item i,AiModelFiles.Transfer t)throws Exception{
  synchronized(WRITE_LOCK){
   if(!InpaintMath.known(i.role,i.sha)||!i.sha.equals(verify(i,t)))throw new IOException("Unsupported MI-GAN file");
   File f=new File(directory(i.id),"model.onnx");
   if(!f.getCanonicalFile().getParentFile().equals(directory(i.id).getCanonicalFile()))throw new IOException("Invalid model path");
   return f;
  }
 }
 /** Public, revision-pinned HF only. No authorization/cookies supplied by the app. */
 static InputStream download(URI initial,long expected,AiModelFiles.Transfer progress)throws Exception{
  URI u=initial;
  for(int step=0;step<=5;step++){
   if(progress.cancelled())throw new InterruptedIOException("ยกเลิกแล้ว");
   HttpsURLConnection c=(HttpsURLConnection)u.toURL().openConnection();
   boolean handedOff=false;
   try{
    c.setInstanceFollowRedirects(false);c.setConnectTimeout(12000);c.setReadTimeout(15000);c.setUseCaches(false);
    c.setRequestProperty("Accept","application/octet-stream");c.setRequestProperty("Accept-Encoding","identity");
    int code=c.getResponseCode();
    if(code==301||code==302||code==303||code==307||code==308){u=AiModelFiles.redirect(u,c.getHeaderField("Location"));continue;}
    if(code!=200)throw new IOException("Hugging Face HTTP "+code);
    long n=c.getContentLengthLong();if(n>=0&&n!=expected)throw new IOException("ขนาดจากเซิร์ฟเวอร์ไม่ตรง");
    InputStream in=c.getInputStream();handedOff=true;return new FilterInputStream(in){@Override public void close()throws IOException{try{super.close();}finally{c.disconnect();}}};
   }finally{if(!handedOff)c.disconnect();}
  }
  throw new IOException("Redirect มากเกินกำหนด");
 }
}
