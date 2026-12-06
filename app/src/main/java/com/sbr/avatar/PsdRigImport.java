package com.sbr.avatar;
import android.graphics.Bitmap;
import java.io.*;
import java.util.*;
import org.json.*;
final class PsdRigImport {
 static void prepare(InputStream raw,ArrayList<JSONObject> layers,ArrayList<Bitmap> textures)throws Exception{
  PsdRigSource.Document doc=PsdRigSource.read(raw);PngLayer.Budget budget=new PngLayer.Budget();JSONArray list=new JSONArray();
  for(String kind:AlignedRigSource.ORDER){
   PsdRigSource.Layer l=doc.layers.get(kind);if(l==null)continue;
   int[] pixels=doc.pixels(l);boolean visible=false;for(int pixel:pixels)if((pixel>>>24)!=0){visible=true;break;}
   if(!visible)throw new IOException("PSD: เลเยอร์ว่าง "+kind);
   Bitmap image=Bitmap.createBitmap(pixels,l.width(),l.height(),Bitmap.Config.ARGB_8888);boolean retained=false;
   try{
    ByteArrayOutputStream out=new ByteArrayOutputStream();if(!image.compress(Bitmap.CompressFormat.PNG,100,out))throw new IOException("เข้ารหัส PNG ไม่ได้");
    String png=budget.accept(PngLayer.PREFIX+java.util.Base64.getEncoder().encodeToString(out.toByteArray()));
    double[] pos=AlignedRigSource.place(doc.width,doc.height,l.left,l.top,l.right,l.bottom);
    JSONObject layer=new JSONObject();layer.put("id",kind);layer.put("kind",kind);layer.put("grid",AlignedRigSource.grid(kind));layer.put("x",pos[0]);layer.put("y",pos[1]);layer.put("w",pos[2]);layer.put("h",pos[3]);layer.put("opacity",l.opacity/255.0);layer.put("png",png);
    if(kind.startsWith("iris"))layer.put("mask","eye"+kind.substring(4));
    list.put(layer);layers.add(layer);textures.add(image);retained=true;
   }finally{if(!retained)image.recycle();}
  }
  JSONObject model=new JSONObject();model.put("version",2);model.put("layers",list);MeshPack.validate(model.toString());
 }
}
