package com.sbr.avatar;
import java.io.IOException;
import java.util.Locale;

/** Creator-only metadata. No effect on playable mesh schema or renderer. */
final class LayerOrganization {
 static final int MAX_TEXT=40,MAX_BATCH=16;
 final String name,group;final boolean hidden,locked;
 LayerOrganization(String name,String group,boolean hidden,boolean locked)throws IOException{
  this.name=checked(name);this.group=checked(group);this.hidden=hidden;this.locked=locked;
 }
 private static String checked(String s)throws IOException{
  if(s==null||s.length()>MAX_TEXT)throw new IOException("ชื่อหรือกลุ่มยาวเกิน 40 ตัวอักษร");
  for(int i=0;i<s.length();i++)if(Character.isISOControl(s.charAt(i)))throw new IOException("Invalid layer label");
  return s.trim();
 }
 static String safeLabel(String s){
  if(s==null)return "";StringBuilder b=new StringBuilder();
  for(int i=0;i<s.length()&&b.length()<MAX_TEXT;i++){char c=s.charAt(i);if(!Character.isISOControl(c))b.append(c);}
  if(b.length()>0&&Character.isHighSurrogate(b.charAt(b.length()-1)))b.setLength(b.length()-1);return b.toString().trim();
 }
 boolean matches(String id,String kind,String query,String groupFilter){
  String g=group.isEmpty()?kind:group;
  if(groupFilter!=null&&!g.equals(groupFilter))return false;
  String text=(id+" "+kind+" "+name+" "+g).toLowerCase(Locale.ROOT);
  for(String token:query.trim().toLowerCase(Locale.ROOT).split("\\s+"))if(!text.contains(token))return false;
  return true;
 }
 static void batchCount(int current,int incoming,int limit)throws IOException{
  if(current<0||incoming<1||incoming>MAX_BATCH||current>limit||incoming>limit-current)throw new IOException("นำเข้าได้ครั้งละ 1–16 ภาพ ภายในจำนวนเลเยอร์ที่เหลือ");
 }
 static double[] placement(int w,int h){
  if(w<1||h<1)throw new IllegalArgumentException("Invalid image");
  double s=Math.min(160.0/w,180.0/h),ww=Math.max(1,w*s),hh=Math.max(1,h*s);
  return new double[]{(260-ww)/2,(330-hh)/2,ww,hh};
 }
}
