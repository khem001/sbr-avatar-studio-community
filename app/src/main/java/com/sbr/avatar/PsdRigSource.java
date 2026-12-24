package com.sbr.avatar;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.zip.Inflater;
import java.util.zip.DataFormatException;
/** Restricted original PSD v1 reader: named, normal raster layers; no effects or external references. */
final class PsdRigSource {
 static final int MAX_FILE=24*1024*1024, HIGH_FILE=48*1024*1024;
 static final long HIGH_PIXELS=256_000_000L;
 static final int MAX_SEMANTIC_LAYERS=256;
 static IOException bad(String message){return new IOException("PSD: "+message);}
 static final class Cursor {
  final byte[] data;int pos;final int limit;
  Cursor(byte[] data,int pos,int limit){this.data=data;this.pos=pos;this.limit=limit;}
  void need(int n)throws IOException{if(n<0||n>limit-pos)throw bad("ข้อมูลไม่ครบหรือเกินขอบเขต");}
  int u8()throws IOException{need(1);return data[pos++]&255;}
  int u16()throws IOException{return (u8()<<8)|u8();}
  int i16()throws IOException{return (short)u16();}
  int i32()throws IOException{return (u8()<<24)|(u8()<<16)|(u8()<<8)|u8();}
  int length()throws IOException{int n=i32();if(n<0)throw bad("ขนาดไม่รองรับ");return n;}
  String ascii(int n)throws IOException{need(n);String s=new String(data,pos,n,StandardCharsets.ISO_8859_1);pos+=n;return s;}
  void skip(int n)throws IOException{need(n);pos+=n;}
  Cursor part(int n)throws IOException{need(n);Cursor c=new Cursor(data,pos,pos+n);pos+=n;return c;}
  int left(){return limit-pos;}
 }
 static final class Channel {int id,size,offset;Channel(int id,int size){this.id=id;this.size=size;}}
 static final class Layer {
  String name;int left,top,right,bottom,opacity;boolean simpleMask;
  final List<Channel> channels=new ArrayList<>();
  int width(){return right-left;}int height(){return bottom-top;}
  // Existing framed handoff stores the PSD record's original rectangle.
  // The legacy aligned path keeps its full canvas, including empty margins.
  int[] outputFrame(int canvasWidth,int canvasHeight,boolean framed){
   return framed?new int[]{left,top,width(),height()}:new int[]{0,0,canvasWidth,canvasHeight};
  }
 }
 static final class Document {
  final byte[] bytes;final int width,height;final Map<String,Layer> layers;
  Document(byte[] b,int w,int h,Map<String,Layer> l){bytes=b;width=w;height=h;layers=l;}
  int[] pixels(Layer l)throws IOException{
   int w=l.width(),h=l.height();int[] rgba=new int[w*h];Arrays.fill(rgba,0xff000000);
   byte[] row=new byte[w],maskPixels=l.simpleMask?new byte[w*h]:null;
   for(Channel channel:l.channels){
    Cursor c=new Cursor(bytes,channel.offset,channel.offset+channel.size);int mode=c.u16();
    int[] lengths=null;
    if(mode==1){lengths=new int[h];for(int y=0;y<h;y++)lengths[y]=c.u16();}
    else if(mode!=0&&mode!=2&&mode!=3)throw bad("รูปแบบ channel ไม่รองรับ");
    byte[] zip=(mode==2||mode==3)?inflate(c,w,h,mode==3):null;
    int shift=channel.id<0?24:(2-channel.id)*8,mask=~(255<<shift);
    for(int y=0;y<h;y++){
     if(mode==0){c.need(w);System.arraycopy(bytes,c.pos,row,0,w);c.skip(w);}
     else if(mode==1)unpack(c.part(lengths[y]),row);
     else System.arraycopy(zip,y*w,row,0,w);
     if(channel.id==-2)System.arraycopy(row,0,maskPixels,y*w,w);
     else for(int x=0;x<w;x++){int i=y*w+x;rgba[i]=(rgba[i]&mask)|((row[x]&255)<<shift);}
    }
    if(c.left()!=0)throw bad("ขนาดข้อมูล channel ไม่ตรง");
   }
   if(maskPixels!=null)for(int i=0;i<rgba.length;i++){int alpha=((rgba[i]>>>24)*(maskPixels[i]&255)+127)/255;rgba[i]=(rgba[i]&0xffffff)|(alpha<<24);}
   return rgba;
  }
 }
 // Photoshop PSD v1, 8-bit ZIP channels. Exact decoded size, no trailing streams.
 static byte[] inflate(Cursor c,int w,int h,boolean prediction)throws IOException{
  long expected=(long)w*h;if(expected<1||expected>32_000_000)throw bad("ZIP pixel budget");
  byte[] out=new byte[(int)expected];Inflater inflater=new Inflater();
  try{
   inflater.setInput(c.data,c.pos,c.left());int n=0;
   while(n<out.length){int k=inflater.inflate(out,n,out.length-n);if(k==0)throw bad("ZIP channel incomplete");n+=k;}
   byte[] extra=new byte[1];int more=inflater.finished()?0:inflater.inflate(extra);
   if(more!=0||!inflater.finished()||inflater.getRemaining()!=0)throw bad("ZIP channel size/trailing bytes");
   c.skip(c.left());
  }catch(DataFormatException e){throw bad("ZIP channel invalid");}finally{inflater.end();}
  if(prediction)for(int y=0;y<h;y++)for(int x=1;x<w;x++){int i=y*w+x;out[i]=(byte)(out[i]+out[i-1]);}
  return out;
 }
 static void unpack(Cursor c,byte[] row)throws IOException{
  int x=0;
  while(c.left()>0){int n=(byte)c.u8();if(n==-128)continue;
   if(n>=0){int len=n+1;if(len>row.length-x)throw bad("RLE เกินความกว้าง");c.need(len);System.arraycopy(c.data,c.pos,row,x,len);c.skip(len);x+=len;}
   else{int len=1-n;if(len>row.length-x)throw bad("RLE เกินความกว้าง");Arrays.fill(row,x,x+len,(byte)c.u8());x+=len;}
  }
  if(x!=row.length)throw bad("RLE ไม่ครบแถว");
 }
 static Document read(InputStream raw)throws IOException{return read(raw,false,false);}
 static Document readSemantic(InputStream raw)throws IOException{return read(raw,true,false);}
 static Document readSemantic(InputStream raw,boolean high)throws IOException{return read(raw,true,high);}
 private static Document read(InputStream raw,boolean semantic,boolean high)throws IOException{
  int fileLimit=high?HIGH_FILE:MAX_FILE,sideLimit=high?4096:PngLayer.MAX_DIM;
  if(raw==null)throw bad("เปิดไฟล์ไม่ได้");
  byte[] bytes;
  try(InputStream in=raw;ByteArrayOutputStream out=new ByteArrayOutputStream()){
   byte[] buf=new byte[8192];int n;while((n=in.read(buf))!=-1){if(n>fileLimit-out.size())throw bad("ไฟล์เกิน "+(fileLimit/1048576)+" MiB");out.write(buf,0,n);}bytes=out.toByteArray();
  }
  Cursor c=new Cursor(bytes,0,bytes.length);
  if(!c.ascii(4).equals("8BPS")||c.u16()!=1)throw bad("รองรับ PSD v1 เท่านั้น");
  c.skip(6);int channels=c.u16(),h=c.length(),w=c.length(),depth=c.u16(),color=c.u16();
  if(channels<3||channels>4||w<1||h<1||w>sideLimit||h>sideLimit||depth!=8||color!=3)throw bad("ต้องเป็น RGB 8-bit ขนาดไม่เกิน "+sideLimit+"×"+sideLimit);
  c.skip(c.length());c.skip(c.length());
  Cursor section=c.part(c.length());Cursor info=section.part(section.length());int count=Math.abs(info.i16());
  if(count<(semantic?4:5)||count>(semantic?MAX_SEMANTIC_LAYERS:AlignedRigSource.ORDER.length))throw bad("จำนวนเลเยอร์ไม่รองรับ");
  List<Layer> records=new ArrayList<>();Map<String,Layer> byName=new LinkedHashMap<>();long pixels=0;
  for(int i=0;i<count;i++){
   Layer l=new Layer();l.top=info.i32();l.left=info.i32();l.bottom=info.i32();l.right=info.i32();
   if(l.top<0||l.left<0||l.right>w||l.bottom>h||l.right<=l.left||l.bottom<=l.top)throw bad("เลเยอร์ต้องอยู่ภายในผืนภาพ");
   long crop=(long)l.width()*l.height();if(high&&crop>8_000_000L)throw bad("Single crop memory budget");pixels+=crop;if(pixels>(semantic?(high?HIGH_PIXELS:32_000_000L):PngLayer.MAX_PIXELS))throw bad("เลเยอร์เกินงบพิกเซล");
   int n=info.u16();if(n<3||n>(semantic?5:4))throw bad("รองรับ RGB/RGBA และ simple alpha mask เท่านั้น");
   Set<Integer> seen=new HashSet<>();
   for(int j=0;j<n;j++){int id=info.i16(),size=info.length();if(id<(semantic?-2:-1)||id>2||!seen.add(id)||size<2)throw bad("channel ไม่รองรับ");l.channels.add(new Channel(id,size));}
   if(!seen.containsAll(Arrays.asList(0,1,2)))throw bad("ขาด RGB channel");
   if(!info.ascii(4).equals("8BIM")||!info.ascii(4).equals("norm"))throw bad("รองรับ Normal blend เท่านั้น");
   l.opacity=info.u8();int clipping=info.u8(),flags=info.u8();info.skip(1);
   if(clipping!=0||(flags&2)!=0||l.opacity==0)throw bad("ไม่รองรับ clipping, hidden หรือ opacity 0");
   Cursor extra=info.part(info.length());int mask=extra.length();
   if(mask!=0){
    if(!semantic||mask!=20||!seen.contains(-2))throw bad("รองรับเฉพาะ simple alpha mask ที่มีขนาดตรงกับ layer");
    Cursor m=extra.part(mask);
    if(m.i32()!=l.top||m.i32()!=l.left||m.i32()!=l.bottom||m.i32()!=l.right||m.u8()!=0||m.u8()!=0||m.u16()!=0)throw bad("mask geometry/flags ไม่รองรับ");
    l.simpleMask=true;
   }else if(seen.contains(-2))throw bad("ขาด mask metadata");
   int ranges=extra.length();Cursor blend=extra.part(ranges);
   while(blend.left()>0){if(blend.left()<8||blend.i32()!=0x0000ffff||blend.i32()!=0x0000ffff)throw bad("ไม่รองรับ custom blend ranges");}
   int len=extra.u8();l.name=extra.ascii(len);extra.skip((4-(len+1)%4)%4);
   while(extra.left()>0){
    if(extra.left()<12||!extra.ascii(4).equals("8BIM"))throw bad("ข้อมูลเสริมเลเยอร์ไม่รองรับ");
    String key=extra.ascii(4);int size=extra.length();Cursor tag=extra.part(size);
    if(key.equals("luni")){int chars=tag.length();if(chars>128||chars*2>tag.left())throw bad("ชื่อเลเยอร์ไม่ถูกต้อง");l.name=new String(bytes,tag.pos,chars*2,StandardCharsets.UTF_16BE);while(l.name.endsWith("\u0000"))l.name=l.name.substring(0,l.name.length()-1);}
    else if(!Arrays.asList("lyid","lclr","lspf","fxrp","lnsr","iOpa").contains(key))throw bad("ข้อมูลเลเยอร์ "+key+" ไม่รองรับ · Flatten effects/groups ก่อน");
    else if(key.equals("iOpa")&&(size<1||tag.u8()!=255))throw bad("ไม่รองรับ Fill opacity");
    if((size&1)!=0)extra.skip(1);
   }
   if(l.name.isEmpty()||l.name.length()>128||(!semantic&&!Arrays.asList(AlignedRigSource.ORDER).contains(l.name))||byName.put(l.name,l)!=null)throw bad("ชื่อเลเยอร์ไม่รองรับหรือซ้ำ: "+l.name);
   records.add(l);
  }
  for(Layer l:records)for(Channel channel:l.channels){
   Cursor data=info.part(channel.size);channel.offset=data.pos;int mode=data.u16();if(mode!=0&&mode!=1&&(!semantic||(mode!=2&&mode!=3)))throw bad("รูปแบบ compression ไม่รองรับ");
  }
  if(info.left()>1)throw bad("ข้อมูลเลเยอร์เกินขนาด");
  if(!semantic&&!byName.keySet().containsAll(AlignedRigSource.REQUIRED))throw bad("ขาด body, face, eyeL, eyeR หรือ mouth");
  // Global layer masks and global tagged data are not applied by this subset.
  if(section.left()>0){int global=section.length();if(global!=0||section.left()!=0)throw bad("ไม่รองรับ global layer mask หรือ global tags");}
  return new Document(bytes,w,h,byName);
 }
}
