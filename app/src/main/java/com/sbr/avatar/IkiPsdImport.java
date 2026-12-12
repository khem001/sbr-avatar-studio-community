package com.sbr.avatar;
import android.graphics.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import org.json.*;
/** Convert one PSD role at a time, keeping decoded memory bounded. */
final class IkiPsdImport {
 static final long MAX_BUNDLE=44L*1024*1024,MAX_PIXELS=32_000_000;
 static void convert(InputStream in,File dest,java.util.function.BooleanSupplier cancelled)throws Exception{
  convert(in,dest,cancelled,false);
 }
 static void convert(InputStream in,File dest,java.util.function.BooleanSupplier cancelled,boolean high)throws Exception{
  PsdRigSource.Document doc=PsdRigSource.readSemantic(in,high);
  Map<String,List<PsdRigSource.Layer>> grouped=new LinkedHashMap<>();JSONArray warnings=new JSONArray();
  List<PsdRigSource.Layer> order=new ArrayList<>(doc.layers.values());Collections.reverse(order); // PSD records front-to-back.
  for(PsdRigSource.Layer layer:order){
   String role=IkiPsdRoles.role(layer.name);
   if(role==null){warnings.put("Background excluded");continue;}
   grouped.computeIfAbsent(role,k->new ArrayList<>()).add(layer);
   if(!role.equals(layer.name))warnings.put(layer.name+" mapped to "+role);
  }
  IkiPsdRoles.require(grouped.keySet());if(grouped.size()>32||(long)doc.width*doc.height*grouped.size()>(high?PsdRigSource.HIGH_PIXELS:MAX_PIXELS))throw new IOException("Aligned canvas pixel budget; use smaller PSD");
  int left=-1,right=-1;long encoded=0;boolean first=true;
  try(FileOutputStream stream=new FileOutputStream(dest);BufferedWriter writer=new BufferedWriter(new OutputStreamWriter(stream,StandardCharsets.UTF_8))){
   writer.write("{\"format\":\"sbrlayers/1\",\"layers\":[");
   for(Map.Entry<String,List<PsdRigSource.Layer>> entry:grouped.entrySet()){
    if(cancelled.getAsBoolean())throw new IOException("Cancelled");
    Bitmap canvas=Bitmap.createBitmap(doc.width,doc.height,Bitmap.Config.ARGB_8888);
    try{
     Canvas compositor=new Canvas(canvas);Paint paint=new Paint();
     for(PsdRigSource.Layer layer:entry.getValue()){
      if(cancelled.getAsBoolean())throw new IOException("Cancelled");
      Bitmap part=Bitmap.createBitmap(doc.pixels(layer),layer.width(),layer.height(),Bitmap.Config.ARGB_8888);
      try{paint.setAlpha(layer.opacity);compositor.drawBitmap(part,layer.left,layer.top,paint);}finally{part.recycle();}
     }
     int min=doc.width,max=-1;int[] row=new int[doc.width];
     for(int y=0;y<doc.height;y++){canvas.getPixels(row,0,doc.width,0,y,doc.width,1);for(int x=0;x<doc.width;x++)if((row[x]>>>24)!=0){min=Math.min(min,x);max=Math.max(max,x);}}
     if(max<0)throw new IOException("Empty PSD role: "+entry.getKey());
     if(entry.getKey().equals("eye_L"))left=min+max;if(entry.getKey().equals("eye_R"))right=min+max;
     ByteArrayOutputStream png=new ByteArrayOutputStream();if(!canvas.compress(Bitmap.CompressFormat.PNG,100,png))throw new IOException("PNG encode");
     if(png.size()>24*1024*1024)throw new IOException("PNG budget");
     String b64=android.util.Base64.encodeToString(png.toByteArray(),android.util.Base64.NO_WRAP);encoded+=b64.length();if(encoded>MAX_BUNDLE-65536)throw new IOException("Bundle budget");
     if(!first)writer.write(',');first=false;writer.write("{\"name\":"+JSONObject.quote(entry.getKey()+".png")+",\"png\":\"");writer.write(b64);writer.write("\"}");
    }finally{canvas.recycle();}
   }
   if(left<=right)throw new IOException("Eye sides reversed or ambiguous (character left is screen right)");
   writer.write("],\"warnings\":");writer.write(warnings.toString());writer.write("}");writer.flush();stream.getFD().sync();
  }
  if(dest.length()>MAX_BUNDLE||cancelled.getAsBoolean())throw new IOException("Bundle size or cancellation");
 }
}
