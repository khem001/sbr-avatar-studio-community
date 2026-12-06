package com.sbr.avatar;

import java.io.*;
import java.net.URI;
import java.security.MessageDigest;
import java.util.Locale;

/** Bounded file transfer and shallow ONNX envelope check; never executes a model. */
final class AiModelFiles {
 static final long MIB=1024L*1024, MAX_FILE=1024*MIB, MAX_TOTAL=4096*MIB, RESERVE=512*MIB;
 static final int MAX_COUNT=12;
 static final String[] ROLES={"background","prompt_mask","semantic","inpaint","optimization"};
 interface Transfer { boolean cancelled(); void progress(long received,long expected)throws IOException; }
 static boolean role(String s){for(String r:ROLES)if(r.equals(s))return true;return false;}
 static String sha(String s)throws IOException{
  if(s==null||!s.matches("[a-fA-F0-9]{64}"))throw new IOException("ระบุ SHA-256 จำนวน 64 ตัวอักษร");
  return s.toLowerCase(Locale.ROOT);
 }
 static long limit(long used,long free)throws IOException{
  long n=Math.min(MAX_FILE,Math.min(MAX_TOTAL-Math.max(0,used),Math.max(0,free)-RESERVE));
  if(n<64)throw new IOException("พื้นที่จัดเก็บไม่เพียงพอ");return n;
 }
 static void size(long expected,long limit)throws IOException{
  if(expected!=-1&&(expected<64||expected>limit))throw new IOException("ขนาดไฟล์เกินขอบเขตหรือพื้นที่ไม่พอ");
 }
 static URI initialUrl(String raw)throws Exception{
  URI u=new URI(raw.trim());checkHttps(u);
  if(!"huggingface.co".equalsIgnoreCase(u.getHost())||u.getRawQuery()!=null||
    !u.getRawPath().matches("/[A-Za-z0-9][A-Za-z0-9._-]*/[A-Za-z0-9][A-Za-z0-9._-]*/resolve/[a-fA-F0-9]{40}/(?:[A-Za-z0-9_-][A-Za-z0-9._-]*/)*[A-Za-z0-9_-][A-Za-z0-9._-]*\\.onnx"))
   throw new IOException("ต้องใช้ Hugging Face resolve URL ที่ตรึง commit 40 ตัว และเป็น .onnx");
  return u;
 }
 static void checkHttps(URI u)throws IOException{
  if(!"https".equalsIgnoreCase(u.getScheme())||u.getHost()==null||u.getUserInfo()!=null||u.getFragment()!=null||
     (u.getPort()!=-1&&u.getPort()!=443))throw new IOException("URL ต้องเป็น HTTPS ที่อนุญาต");
 }
 static URI redirect(URI previous,String location)throws Exception{
  if(location==null||location.length()>8192)throw new IOException("Redirect ไม่รองรับ");
  URI u=previous.resolve(location);checkHttps(u);String h=u.getHost().toLowerCase(Locale.ROOT);
  if(!h.equals("huggingface.co")&&!h.endsWith(".huggingface.co")&&!h.endsWith(".hf.co"))throw new IOException("ปลายทางดาวน์โหลดไม่อยู่ในโดเมนที่อนุญาต");
  return u;
 }
 static String hex(byte[] bytes){StringBuilder out=new StringBuilder();for(byte b:bytes){out.append("0123456789abcdef".charAt((b>>>4)&15));out.append("0123456789abcdef".charAt(b&15));}return out.toString();}
 static String transfer(InputStream in,OutputStream out,long expected,long limit,String expectedSha,Transfer t)throws Exception{
  size(expected,limit);if(in==null||out==null)throw new IOException("เปิดไฟล์ไม่ได้");
  if(expectedSha!=null)expectedSha=sha(expectedSha);
  MessageDigest digest=MessageDigest.getInstance("SHA-256");byte[] buffer=new byte[64*1024];long total=0;
  while(true){
   if(t.cancelled())throw new InterruptedIOException("ยกเลิกแล้ว");int n=in.read(buffer);if(n<0)break;if(n==0)continue;
   if(n>limit-total||(expected>=0&&n>expected-total))throw new IOException("ไฟล์ใหญ่กว่าขนาดที่อนุญาต");
   out.write(buffer,0,n);digest.update(buffer,0,n);total+=n;t.progress(total,expected);
  }
  if(t.cancelled())throw new InterruptedIOException("ยกเลิกแล้ว");
  if(total<64||(expected>=0&&total!=expected))throw new IOException("ไฟล์ไม่ครบตามขนาด");
  String actual=hex(digest.digest());if(expectedSha!=null&&!expectedSha.equals(actual))throw new IOException("SHA-256 ไม่ตรง");return actual;
 }
 static long varint(RandomAccessFile in,long end)throws IOException{
  long v=0;for(int i=0;i<10;i++){if(in.getFilePointer()>=end)throw new EOFException();int b=in.readUnsignedByte();if(i==9&&(b&254)!=0)throw new IOException("Invalid varint");v|=(long)(b&127)<<(i*7);if((b&128)==0)return v;}throw new IOException("Invalid varint");
 }
 /** ModelProto top-level IR version + nonempty graph + opset import. Not graph/operator/external data validation. */
 static void envelope(File file)throws IOException{
  try(RandomAccessFile in=new RandomAccessFile(file,"r")){
   long end=in.length();if(end<64||end>MAX_FILE)throw new IOException("ขนาด ONNX ไม่รองรับ");
   boolean ir=false,graph=false,opset=false;int fields=0;
   while(in.getFilePointer()<end){
    if(++fields>10000)throw new IOException("ONNX header ซับซ้อนเกินกำหนด");
    long tag=varint(in,end),field=tag>>>3;int wire=(int)(tag&7);
    if(field==0||field>0x1fffffffL)throw new IOException("ONNX header ไม่ถูกต้อง");
    if(wire==0){long v=varint(in,end);if(field==1){if(ir||v<1||v>1000)throw new IOException("IR version ไม่ถูกต้อง");ir=true;}}
    else if(wire==2){long n=varint(in,end);if(n<0||n>end-in.getFilePointer())throw new IOException("ONNX length ไม่ถูกต้อง");if(field==7){if(graph||n==0)throw new IOException("Graph ไม่ถูกต้อง");graph=true;}if(field==8&&n>0)opset=true;in.seek(in.getFilePointer()+n);}
    else if(wire==1||wire==5){int n=wire==1?8:4;if(n>end-in.getFilePointer())throw new EOFException();in.seek(in.getFilePointer()+n);}
    else throw new IOException("ONNX wire type ไม่รองรับ");
   }
   if(!ir||!graph||!opset)throw new IOException("ไม่พบ ONNX ModelProto IR/graph/opset");
  }
 }
}
