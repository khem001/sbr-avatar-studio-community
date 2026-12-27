package com.sbr.avatar;
import java.io.*;
import java.util.*;
import java.util.zip.*;
/** Original bounded reader and placement math for aligned transparent PNG layers. */
final class AlignedRigSource {
 static final String[] ORDER={"hairBack","body","neck","face","eyeL","irisL","eyeR","irisR","browL","browR","mouth","hairFront","accessory"};
 static final Set<String> REQUIRED=new HashSet<>(Arrays.asList("body","face","eyeL","eyeR","mouth"));
 static final int MAX_TOTAL=12*1024*1024;
 static Map<String,byte[]> read(InputStream raw)throws IOException {
  if(raw==null)throw new IOException("เปิด ZIP ไม่ได้");
  Map<String,byte[]> out=new HashMap<>();int total=0,width=0,height=0;
  try(ZipInputStream zip=new ZipInputStream(raw)){ZipEntry e;byte[] buf=new byte[8192];
   while((e=zip.getNextEntry())!=null){
    String n=e.getName();if(e.isDirectory()||!n.endsWith(".png"))throw new IOException("ZIP ต้องมีเฉพาะ PNG ตามชื่อที่กำหนด");
    String kind=n.substring(0,n.length()-4);
    if(!Arrays.asList(ORDER).contains(kind)||out.containsKey(kind))throw new IOException("ชื่อไฟล์ไม่รองรับหรือซ้ำ: "+n);
    ByteArrayOutputStream bytes=new ByteArrayOutputStream();int count;
    while((count=zip.read(buf))!=-1){if(count>PngLayer.MAX_BYTES-bytes.size()||count>MAX_TOTAL-total)throw new IOException("ZIP เกินงบขนาดภาพ");bytes.write(buf,0,count);total+=count;}
    byte[] png=bytes.toByteArray();PngLayer.inspect(png);
    java.nio.ByteBuffer header=java.nio.ByteBuffer.wrap(png);int w=header.getInt(16),h=header.getInt(20);
    if(width==0){width=w;height=h;}else if(width!=w||height!=h)throw new IOException("Layer canvases differ");
    out.put(kind,png);zip.closeEntry();
   }
  }
  if(!out.keySet().containsAll(REQUIRED))throw new IOException("ขาด body, face, eyeL, eyeR หรือ mouth");
  return out;
 }
 /** Tight nonzero-alpha bounds, including partially transparent edge pixels. */
 static void includeAlphaRow(int[] bounds,int y,int[] row){
  for(int x=0;x<row.length;x++)if((row[x]>>>24)!=0){
   bounds[0]=Math.min(bounds[0],x);bounds[1]=Math.min(bounds[1],y);
   bounds[2]=Math.max(bounds[2],x+1);bounds[3]=Math.max(bounds[3],y+1);
  }
 }
 static double[] place(int width,int height,int left,int top,int right,int bottom){
  if(width<1||height<1||left<0||top<0||right>width||bottom>height||right<=left||bottom<=top)throw new IllegalArgumentException("Invalid bounds");
  double s=Math.min(260.0/width,330.0/height),w=Math.max(1,(right-left)*s),h=Math.max(1,(bottom-top)*s);
  return new double[]{Math.min(260-w,(260-width*s)/2+left*s),Math.min(330-h,(330-height*s)/2+top*s),w,h};
 }
 static int grid(String kind){return kind.equals("face")||kind.startsWith("hair")||kind.equals("mouth")?8:4;}
}
