package com.sbr.avatar;
import android.graphics.*;
import java.io.*;
import java.util.*;
import org.json.*;
/** Stage candidate layers off the UI thread, validate as a draft, then let the editor adopt or discard. */
final class AdvancedAlignedImport {
 static String prepare(InputStream raw,ArrayList<JSONObject> layers,ArrayList<Bitmap> textures)throws Exception{
  AdvancedAlignedSource.Plan plan=AdvancedAlignedSource.read(raw);
  PngLayer.Budget budget=new PngLayer.Budget(AdvancedAlignedSource.MAX_LAYERS);
  JSONArray list=new JSONArray();
  for(AdvancedAlignedSource.Part part:plan.parts){
   if(Thread.currentThread().isInterrupted())throw new InterruptedIOException("Cancelled");
   BitmapFactory.Options options=new BitmapFactory.Options();options.inPreferredConfig=Bitmap.Config.ARGB_8888;
   Bitmap full=BitmapFactory.decodeByteArray(part.png,0,part.png.length,options);
   if(full==null)throw new IOException("อ่าน PNG ไม่ได้: "+part.id);
   Bitmap crop=null;boolean retained=false;
   try{
    int w=full.getWidth(),h=full.getHeight();
    if(w!=plan.width||h!=plan.height)throw new IOException("ขนาด PNG ไม่ตรงกับ header");
    int left=w,top=h,right=0,bottom=0;boolean transparent=false;int[] row=new int[w];
    for(int y=0;y<h;y++){
     if(Thread.currentThread().isInterrupted())throw new InterruptedIOException("Cancelled");
     full.getPixels(row,0,w,0,y,w,1);
     for(int x=0;x<w;x++){int alpha=row[x]>>>24;if(alpha!=255)transparent=true;if(alpha!=0){left=Math.min(left,x);right=Math.max(right,x+1);top=Math.min(top,y);bottom=Math.max(bottom,y+1);}}
    }
    if(!transparent||right<=left||bottom<=top)throw new IOException("ต้องเป็น PNG โปร่งใสที่ไม่ว่าง: "+part.id);
    long px=(long)(right-left)*(bottom-top);
    if(px>PngLayer.MAX_PIXELS-budget.pixels)throw new IOException("Texture เกินงบ 8 ล้านพิกเซล: "+part.id);
    crop=Bitmap.createBitmap(full,left,top,right-left,bottom-top);
    ByteArrayOutputStream out=new ByteArrayOutputStream();
    if(!crop.compress(Bitmap.CompressFormat.PNG,100,out))throw new IOException("เข้ารหัส PNG ไม่ได้");
    String png=budget.accept(PngLayer.PREFIX+Base64.getEncoder().encodeToString(out.toByteArray()));
    double[] pos=AlignedRigSource.place(w,h,left,top,right,bottom);
    JSONObject layer=new JSONObject().put("id",part.id).put("kind",part.kind).put("grid",part.grid).put("x",pos[0]).put("y",pos[1]).put("w",pos[2]).put("h",pos[3]).put("png",png);
    if(part.mask!=null)layer.put("mask",part.mask);
    list.put(layer);layers.add(layer);textures.add(crop);retained=true;
   }finally{if(full!=crop||!retained)full.recycle();if(crop!=null&&crop!=full&&!retained)crop.recycle();}
  }
  String clean=MeshPack.validateDraft(new JSONObject().put("version",AdvancedAlignedSource.VERSION).put("layers",list).toString());
  return String.format(Locale.US,"เลเยอร์: %d / 320\nผืนภาพ: %d × %d\nVertex: %d / 8192 (ลด Grid %d ชิ้น)\nPNG ต้นฉบับ: %.2f MiB / 12 MiB\nPNG หลังตัดขอบ: %.2f MiB / 3 MiB\nTexture: %,d / 8,000,000 พิกเซล\nBitmap RGBA โดยประมาณ: %.1f MiB (ไม่รวมหน่วยความจำชั่วคราว/Renderer)\nแพ็ก Draft: %.2f MiB / 4 MiB\nชิ้นส่วนจำเป็นที่ขาด: %s\nเรียงตามประเภทและชื่อไฟล์ · ตรวจตำแหน่งและลำดับก่อน Publish",
   plan.parts.size(),plan.width,plan.height,plan.vertices,plan.reduced,plan.bytes/1048576.0,budget.bytes/1048576.0,budget.pixels,budget.pixels*4/1048576.0,clean.getBytes(java.nio.charset.StandardCharsets.UTF_8).length/1048576.0,plan.missing.isEmpty()?"ไม่มี":String.join(", ",plan.missing));
 }
}
