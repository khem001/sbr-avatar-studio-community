package com.sbr.avatar;

import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.zip.*;
import javax.net.ssl.HttpsURLConnection;

/** Owner-initiated installation of one verified public RVC conversion.
 * No upload, private URL, external inference, credentials, or background retries.
 */
final class CoolVoiceInstaller {
 static final String VOICE_SHA="1c39fd28000c6df72e70e5ee2cf01aa84962e9a8843d7a3b7d8b27b13d63717c";
 static final long VOICE_LIMIT=128L*1024*1024;
 static final long SPACE=1100L*1024*1024;
 static final String STAGE="cool-style-stage-v1";
 static final java.util.concurrent.atomic.AtomicBoolean STAGING=new java.util.concurrent.atomic.AtomicBoolean();
 static final String CONTENT_URL="https://huggingface.co/wok000/weights_gpl/resolve/c2f3e4a8884dba0995347dfe24dc0ad40acb9eb7/content-vec/contentvec-f.onnx";
 static final String PITCH_URL="https://huggingface.co/wok000/weights_gpl/resolve/4e52f49020cfef782268184e44a9a67798c6061e/rmvpe/rmvpe_20231006.onnx";
 static final String CONTENT_SHA="4b31ed3d95a568fab7952de923ff7f7d3d17128ea6fce69f665509d24c3156db",PITCH_SHA="84f0586308e36157f75b77c8591bf636d6719c0c4ba95f8faf3df479e7566219";
 static final String TERMS="Common Voice RVC V2 Cool Style (CC0; do not attempt to identify Common Voice speakers), https://booth.pm/ja/items/4763870. ContentVec and RMVPE analysis weights: GPL-3.0, https://huggingface.co/wok000/weights_gpl. Review original terms separately; private local use, no bundled redistribution.";
 static void check(BooleanSupplier active,File dest)throws IOException{
  if(!active.getAsBoolean())throw new IOException("ยกเลิกติดตั้ง");
  if(dest.getParentFile().getUsableSpace()<VoicePack.MARGIN)throw new IOException("พื้นที่ว่างไม่พอ");
 }
 static String hex(byte[] hash){StringBuilder s=new StringBuilder();for(byte b:hash)s.append(String.format(Locale.ROOT,"%02x",b&255));return s.toString();}
 static void copyVerified(InputStream in,File dest,long cap,String expected,BooleanSupplier active,Consumer<Long> progress)throws Exception{
  MessageDigest md=MessageDigest.getInstance("SHA-256");long n=0;byte[] buf=new byte[65536];boolean ok=false;
  try{
   try(OutputStream out=new BufferedOutputStream(new FileOutputStream(dest))){
    for(int k;(k=in.read(buf))!=-1;){check(active,dest);if(k==0)continue;n+=k;if(n>cap)throw new IOException("ไฟล์ใหญ่เกินกำหนด");out.write(buf,0,k);md.update(buf,0,k);progress.accept(n);}
   }
   if(n<64||!hex(md.digest()).equals(expected))throw new IOException("SHA-256 ไม่ตรง: "+dest.getName());
   ok=true;
  }finally{if(!ok)dest.delete();}
 }
 static void extractVoice(InputStream source,File dest,String expected,BooleanSupplier active)throws Exception{
  if(source==null)throw new IOException("เปิด ZIP ไม่ได้");
  boolean ok=false;Set<String> seen=new HashSet<>();
  try{
   try(ZipInputStream zip=new ZipInputStream(new BufferedInputStream(source))){
    for(ZipEntry e;(e=zip.getNextEntry())!=null;){
     check(active,dest);
     String name=e.getName();
     if(e.isDirectory()||!Set.of("voice.onnx","SOURCE.txt","SHA256SUMS.txt").contains(name)||!seen.add(name))throw new IOException("ZIP ไม่ใช่ไฟล์ Export ที่รองรับ");
     if(name.equals("voice.onnx"))copyVerified(zip,dest,VOICE_LIMIT,expected,active,n->{});
     else{long n=0;byte[] b=new byte[4096];for(int k;(k=zip.read(b))!=-1;){check(active,dest);n+=k;if(n>65536)throw new IOException("ข้อมูลประกอบใหญ่เกินกำหนด");}}
     zip.closeEntry();
    }
   }
   if(!seen.contains("voice.onnx"))throw new IOException("ไม่พบ voice.onnx");
   ok=true;
  }finally{if(!ok)dest.delete();}
 }
 static boolean verified(File f,long cap,String expected,BooleanSupplier active)throws Exception{
  if(!active.getAsBoolean())throw new IOException("ยกเลิกติดตั้ง");
  if(!f.isFile()||f.length()<64||f.length()>cap)return false;
  MessageDigest md=MessageDigest.getInstance("SHA-256");long size=0;byte[] b=new byte[65536];
  try(InputStream in=new FileInputStream(f)){for(int n;(n=in.read(b))!=-1;){if(!active.getAsBoolean())throw new IOException("ยกเลิกติดตั้ง");size+=n;if(size>cap)return false;md.update(b,0,n);}}
  return size==f.length()&&hex(md.digest()).equals(expected);
 }
 static void reuseOrDownload(String url,File dest,String expected,BooleanSupplier active,Consumer<String> report)throws Exception{
  if(verified(dest,VoicePack.LIMIT,expected,active)){report.accept("ใช้ไฟล์ที่ตรวจแล้ว · "+dest.getName());return;}
  if(dest.exists()&&!dest.delete())throw new IOException("ล้างไฟล์ดาวน์โหลดเดิมไม่ได้");
  download(url,dest,expected,active,report);
 }
 static boolean allowed(URL u){
  String host=u.getHost().toLowerCase(Locale.ROOT);
  return "https".equals(u.getProtocol())&&u.getUserInfo()==null&&(u.getPort()==-1||u.getPort()==443)
      &&(host.equals("huggingface.co")||host.endsWith(".huggingface.co")||host.endsWith(".hf.co"));
 }
 static void download(String source,File dest,String expected,BooleanSupplier active,Consumer<String> report)throws Exception{
  URL url=new URL(source);
  BooleanSupplier live=active; // No total duration cap; connect/read timeouts still bound stalls.
  for(int redirect=0;redirect<6;redirect++){
   check(live,dest);if(!allowed(url))throw new IOException("ปลายทางดาวน์โหลดไม่อยู่ในแหล่งที่อนุญาต");
   HttpsURLConnection c=(HttpsURLConnection)url.openConnection();
   c.setInstanceFollowRedirects(false);c.setConnectTimeout(15000);c.setReadTimeout(15000);c.setRequestProperty("Accept-Encoding","identity");
   try{
    int code=c.getResponseCode();
    if(code==301||code==302||code==303||code==307||code==308){
     String target=c.getHeaderField("Location");if(target==null)throw new IOException("redirect ไม่สมบูรณ์");
     url=new URL(url,target);continue;
    }
    if(code!=200)throw new IOException("ดาวน์โหลดไม่สำเร็จ · HTTP "+code);
    if(c.getContentLengthLong()>VoicePack.LIMIT)throw new IOException("โมเดลใหญ่เกินกำหนด");
    final long[] last={-1};
    try(InputStream in=c.getInputStream()){
     copyVerified(in,dest,VoicePack.LIMIT,expected,live,n->{long mb=n/1048576;if(mb/8!=last[0]){last[0]=mb/8;report.accept("ดาวน์โหลด "+dest.getName()+" · "+mb+" MiB");}});
    }
    return;
   }finally{c.disconnect();}
  }
  throw new IOException("redirect มากเกินกำหนด");
 }
 static void install(InputStream source,File dir,BooleanSupplier active,Consumer<String> report)throws Exception{
  report.accept("ตรวจไฟล์ Export ต้นฉบับ");
  File voice=new File(dir,"voice.onnx");
  try(InputStream input=source){
   if(!verified(voice,VOICE_LIMIT,VOICE_SHA,active)){
    if(voice.exists()&&!voice.delete())throw new IOException("ล้างไฟล์เสียงเดิมไม่ได้");
    if(input==null)throw new IOException("เลือกไฟล์ Export ก่อน");
    extractVoice(input,voice,VOICE_SHA,active);
   }
  }
  reuseOrDownload(CONTENT_URL,new File(dir,"contentvec.onnx"),CONTENT_SHA,active,report);
  reuseOrDownload(PITCH_URL,new File(dir,"rmvpe.onnx"),PITCH_SHA,active,report);
  check(active,new File(dir,"voice.onnx"));
  try(Writer w=new OutputStreamWriter(new FileOutputStream(new File(dir,"rights.txt")),StandardCharsets.UTF_8)){
   w.write("User explicitly accepted the source and analysis model terms for private installation.\n"+TERMS+"\n");
   w.write("voice.onnx SHA-256 "+VOICE_SHA+"\ncontentvec.onnx SHA-256 "+CONTENT_SHA+"\nrmvpe.onnx SHA-256 "+PITCH_SHA+"\n");
  }
  VoicePack.rename(dir,"Common Voice · Cool Style");
 }
}
