package com.sbr.avatar;
import java.io.*;
import java.util.*;
import java.util.zip.*;
/** Bounded, data-only aligned PNG bundle. IDs are explicit; no semantic AI. */
final class AdvancedAlignedSource {
 static final int VERSION=14, MAX_LAYERS=320;
 static final class Part {
  final String id,kind,suffix; final byte[] png;
  final int width,height; int grid; String mask;
  Part(String id,String kind,String suffix,byte[] png,int w,int h){
   this.id=id;this.kind=kind;this.suffix=suffix;this.png=png;width=w;height=h;grid=AlignedRigSource.grid(kind);
  }
 }
 static final class Plan {
  final List<Part> parts; final int width,height,vertices,reduced;
  final long bytes; final List<String> missing;
  Plan(List<Part> p,int w,int h,int v,int r,long b,List<String> m){
   parts=Collections.unmodifiableList(p);width=w;height=h;vertices=v;reduced=r;bytes=b;missing=Collections.unmodifiableList(m);
  }
 }
 private static int dim(byte[] p,int off){return (p[off]&255)<<24|(p[off+1]&255)<<16|(p[off+2]&255)<<8|(p[off+3]&255);}
 private static int count(Part p){return (p.grid+1)*(p.grid+1);}
 private static int priority(Part p){
  if(p.kind.equals("face")||p.kind.startsWith("eye")||p.kind.startsWith("iris")||p.kind.equals("mouth"))return 2;
  return p.kind.startsWith("hair")||p.kind.startsWith("brow")?1:0;
 }
 static Plan read(InputStream raw)throws IOException{
  if(raw==null)throw new IOException("เปิด ZIP ไม่ได้");
  List<Part> parts=new ArrayList<>();Set<String> ids=new HashSet<>();long bytes=0;int width=0,height=0;
  List<String> order=Arrays.asList(AlignedRigSource.ORDER);
  try(ZipInputStream z=new ZipInputStream(raw)){
   ZipEntry e;byte[] buf=new byte[8192];
   while((e=z.getNextEntry())!=null){
    String name=e.getName();
    if(e.isDirectory()||!name.matches("[A-Za-z][A-Za-z0-9_-]{0,39}\\.png")||parts.size()>=MAX_LAYERS)throw new IOException("ชื่อ PNG หรือจำนวนเลเยอร์ไม่รองรับ");
    String id=name.substring(0,name.length()-4);int sep=id.indexOf("__");
    String kind=sep<0?id:id.substring(0,sep),suffix=sep<0?"":id.substring(sep+2);
    if(!order.contains(kind)||(sep>=0&&!suffix.matches("[A-Za-z0-9][A-Za-z0-9_-]*"))||!ids.add(id.toLowerCase(Locale.ROOT)))throw new IOException("ชื่อซ้ำหรือชนิดเลเยอร์ไม่รองรับ: "+id);
    ByteArrayOutputStream out=new ByteArrayOutputStream();int n;
    while((n=z.read(buf))!=-1){
     if(n>PngLayer.MAX_BYTES-out.size()||n>AlignedRigSource.MAX_TOTAL-bytes)throw new IOException("ZIP เกินงบ PNG 2 MiB/ภาพ หรือ 12 MiB รวม");
     out.write(buf,0,n);bytes+=n;
    }
    byte[] png=out.toByteArray();PngLayer.inspect(png);int w=dim(png,16),h=dim(png,20);
    if(width==0){width=w;height=h;}else if(width!=w||height!=h)throw new IOException("ผืนภาพทุกเลเยอร์ต้องมีขนาดเท่ากัน");
    parts.add(new Part(id,kind,suffix,png,w,h));z.closeEntry();
   }
  }
  if(parts.isEmpty())throw new IOException("ZIP ไม่มีเลเยอร์");
  parts.sort(Comparator.comparingInt((Part p)->order.indexOf(p.kind)).thenComparing(p->p.id));
  Map<String,Part> byId=new HashMap<>();Set<String> kinds=new HashSet<>();int vertices=0;
  for(Part p:parts){byId.put(p.id,p);kinds.add(p.kind);vertices+=count(p);}
  // Resolve an iris to its matching eye; ambiguous references are never guessed.
  for(Part p:parts)if(p.kind.startsWith("iris")){
   String eye="eye"+p.kind.substring(4),match=eye+(p.suffix.isEmpty()?"":"__"+p.suffix);
   if(byId.containsKey(match))p.mask=match;
   else{
    Part only=null;for(Part q:parts)if(q.kind.equals(eye)){if(only!=null)throw new IOException("Mask ตาไม่ชัดเจน: "+p.id);only=q;}
    if(only==null)throw new IOException("ไม่พบเลเยอร์ตาสำหรับ "+p.id);p.mask=only.id;
   }
  }
  // Reduce lower-priority starter grids first. Never change texture resolution.
  List<Part> candidates=new ArrayList<>(parts);
  candidates.sort(Comparator.comparingInt(AdvancedAlignedSource::priority).thenComparing(p->p.id));
  Set<String> reduced=new HashSet<>();
  for(Part p:candidates)while(vertices>MeshLimits.V3_VERTICES&&p.grid>2){int before=count(p);p.grid--;vertices+=count(p)-before;reduced.add(p.id);}
  if(vertices>MeshLimits.V3_VERTICES)throw new IOException("เกินงบ Vertex");
  List<String> missing=new ArrayList<>();for(String k:order)if(AlignedRigSource.REQUIRED.contains(k)&&!kinds.contains(k))missing.add(k);
  return new Plan(parts,width,height,vertices,reduced.size(),bytes,missing);
 }
}
