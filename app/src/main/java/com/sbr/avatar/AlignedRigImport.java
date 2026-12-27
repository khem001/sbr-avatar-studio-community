package com.sbr.avatar;
import android.graphics.*;
import java.io.*;
import java.util.*;
import java.util.function.BooleanSupplier;
import org.json.*;
/** Manual aligned PNGs -> existing framed Iki bundle. No legacy mesh construction or resampling. */
final class AlignedRigImport {
 static void prepareIki(InputStream raw,File destination,BooleanSupplier allowed)throws Exception{
  Map<String,byte[]> input=AlignedRigSource.read(raw);
  Map<String,String> hashes=new LinkedHashMap<>();
  Map<String,byte[]> byHash=new HashMap<>();
  JSONArray rows=new JSONArray();Set<String> roles=new HashSet<>();
  int width=0,height=0;long pixels=0;
  for(String kind:AlignedRigSource.ORDER){
   byte[] bytes=input.remove(kind);if(bytes==null)continue;
   if(!allowed.getAsBoolean())throw new InterruptedIOException("Cancelled");
   // A generic accessory has no defined attachment. Do not guess or drop it.
   String role=IkiPsdRoles.role(kind);
   if(role==null||!roles.add(role))throw new IOException("Invalid or duplicate layer role: "+kind);
   BitmapFactory.Options options=new BitmapFactory.Options();options.inPreferredConfig=Bitmap.Config.ARGB_8888;options.inScaled=false;
   Bitmap full=BitmapFactory.decodeByteArray(bytes,0,bytes.length,options);
   if(full==null)throw new IOException("อ่าน PNG ไม่ได้: "+kind);
   Bitmap cropped=null;
   try{
    int w=full.getWidth(),h=full.getHeight();if(width==0){width=w;height=h;}else if(width!=w||height!=h)throw new IOException("ทุก PNG ต้องมีขนาดผืนภาพเท่ากัน");
    int[] bounds={w,h,0,0},row=new int[w];boolean transparent=false;
    for(int y=0;y<h;y++){
     if(!allowed.getAsBoolean())throw new InterruptedIOException("Cancelled");
     full.getPixels(row,0,w,0,y,w,1);LayerAlphaReview.includeAlphaRow(bounds,y,row);
     if(!transparent)for(int px:row)if((px>>>24)!=255){transparent=true;break;}
    }
    int fw=bounds[2]-bounds[0],fh=bounds[3]-bounds[1];
    if(!transparent||fw<=0||fh<=0)throw new IOException("ต้องเป็นเลเยอร์ PNG โปร่งใสที่ไม่ว่าง: "+kind);
    if((pixels+=(long)fw*fh)>IkiLayerBundle.PIXELS)throw new IOException("Layer pixel budget");
    cropped=Bitmap.createBitmap(full,bounds[0],bounds[1],fw,fh);
    ByteArrayOutputStream output=new ByteArrayOutputStream();
    if(!cropped.compress(Bitmap.CompressFormat.PNG,100,output))throw new IOException("เข้ารหัส PNG ไม่ได้");
    byte[] png=output.toByteArray();PngLayer.inspect(png);
    String hash=MeshRevision.hash(new ByteArrayInputStream(png)),name=role+".png";
    hashes.put(name,hash);byHash.put(hash,png);
    rows.put(new JSONObject().put("name",name).put("sha256",hash).put("x",bounds[0]).put("y",bounds[1]).put("width",fw).put("height",fh));
   }finally{if(cropped!=null&&cropped!=full)cropped.recycle();full.recycle();}
  }
  IkiPsdRoles.require(roles);
  IkiLayerBundle.Framed manifest=IkiLayerBundle.framedManifest(new JSONObject().put("canvas",new JSONObject().put("width",width).put("height",height)).put("layers",rows));
  IkiLayerBundle.writeFramed(destination,manifest,hash->byHash.get(hash),allowed);
 }
}
