package com.sbr.avatar;
import android.graphics.*;
import java.io.*;
import java.util.*;
import org.json.*;
/** CPU-only one-layer-at-a-time preparation. No third-party model or network. */
final class AlignedRigImport {
 static void prepare(InputStream raw,ArrayList<JSONObject> layers,ArrayList<Bitmap> textures)throws Exception{
  Map<String,byte[]> input=AlignedRigSource.read(raw);int width=0,height=0;
  PngLayer.Budget budget=new PngLayer.Budget();JSONArray list=new JSONArray();
  for(String kind:AlignedRigSource.ORDER){
   byte[] bytes=input.remove(kind);if(bytes==null)continue;
   BitmapFactory.Options options=new BitmapFactory.Options();options.inPreferredConfig=Bitmap.Config.ARGB_8888;
   Bitmap full=BitmapFactory.decodeByteArray(bytes,0,bytes.length,options);
   if(full==null)throw new IOException("อ่าน PNG ไม่ได้: "+kind);
   Bitmap cropped=null;boolean retained=false;
   try{
    int w=full.getWidth(),h=full.getHeight();if(width==0){width=w;height=h;}else if(width!=w||height!=h)throw new IOException("ทุก PNG ต้องมีขนาดผืนภาพเท่ากัน");
    int left=w,top=h,right=0,bottom=0;boolean transparent=false;int[] row=new int[w];
    for(int y=0;y<h;y++){full.getPixels(row,0,w,0,y,w,1);for(int x=0;x<w;x++){int alpha=row[x]>>>24;if(alpha!=255)transparent=true;if(alpha!=0){left=Math.min(left,x);right=Math.max(right,x+1);top=Math.min(top,y);bottom=Math.max(bottom,y+1);}}}
    if(!transparent||right<=left||bottom<=top)throw new IOException("ต้องเป็นเลเยอร์ PNG โปร่งใสที่ไม่ว่าง: "+kind);
    double[] pos=AlignedRigSource.place(w,h,left,top,right,bottom);
    cropped=Bitmap.createBitmap(full,left,top,right-left,bottom-top);
    ByteArrayOutputStream output=new ByteArrayOutputStream();
    if(!cropped.compress(Bitmap.CompressFormat.PNG,100,output))throw new IOException("เข้ารหัส PNG ไม่ได้");
    String png=budget.accept(PngLayer.PREFIX+java.util.Base64.getEncoder().encodeToString(output.toByteArray()));
    JSONObject layer=new JSONObject();layer.put("id",kind);layer.put("kind",kind);layer.put("grid",AlignedRigSource.grid(kind));layer.put("x",pos[0]);layer.put("y",pos[1]);layer.put("w",pos[2]);layer.put("h",pos[3]);layer.put("png",png);
    if(kind.startsWith("iris"))layer.put("mask","eye"+kind.substring(4));
    list.put(layer);layers.add(layer);textures.add(cropped);retained=true;
   }finally{if(full!=cropped||!retained)full.recycle();if(cropped!=null&&cropped!=full&&!retained)cropped.recycle();}
  }
  JSONObject model=new JSONObject();model.put("version",2);model.put("layers",list);MeshPack.validate(model.toString());
 }
}
