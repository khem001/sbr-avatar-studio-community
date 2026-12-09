package com.sbr.avatar;
import java.util.Locale;
/** Read-only budget labels. Never changes storage, validation, or texture sizes. */
final class CreatorTextureUsage {
 private CreatorTextureUsage(){}
 static long encodedPngBytes(String uri){
  if(uri==null||!uri.startsWith(PngLayer.PREFIX))return -1;
  int n=uri.length()-PngLayer.PREFIX.length();if(n<4||n%4!=0||n>((PngLayer.MAX_BYTES+2)/3)*4)return -1;
  int pad=uri.endsWith("==")?2:uri.endsWith("=")?1:0;
  long bytes=(long)n/4*3-pad;return bytes>0&&bytes<=PngLayer.MAX_BYTES?bytes:-1;
 }
 static String mib(long bytes){return String.format(Locale.ROOT,"%.2f",bytes/1048576.0);}
 static String modelSummary(long pixels,long raw,long allocated,boolean complete){
  String prefix=complete?"":"อย่างน้อย ";
  return "PNG ดิบ (คำนวณจาก Base64) "+prefix+mib(raw)+"/"+mib(PngLayer.MAX_TOTAL_BYTES)+" MiB\nพิกเซล "+prefix+pixels+"/"+PngLayer.MAX_PIXELS+"\nBitmap ที่ถืออยู่ "+prefix+mib(allocated)+" MiB · ไม่รวม RAM ทั้งแอป/GPU";
 }
}
