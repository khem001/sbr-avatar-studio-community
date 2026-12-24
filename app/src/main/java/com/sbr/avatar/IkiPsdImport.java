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
  File directory=dest.getAbsoluteFile().getParentFile();
  // Reserve actual bytes as each temporary PNG and bundle row is written.
  // Keep the existing disk floor, payload limits and streaming encoder.
  try{LibraryStorage.require(directory,4096);
      if(cancelled.getAsBoolean())throw new InterruptedIOException("Cancelled");}
  catch(Exception e){if(in!=null)in.close();throw e;}
  PsdRigSource.Document doc=PsdRigSource.readSemantic(in,high);
  Map<String,List<PsdRigSource.Layer>> grouped=new LinkedHashMap<>();JSONArray warnings=new JSONArray();
  List<PsdRigSource.Layer> order=new ArrayList<>(doc.layers.values());Collections.reverse(order); // PSD records front-to-back.
  boolean hasBody=false;for(PsdRigSource.Layer layer:order)if("body".equals(IkiPsdRoles.role(layer.name)))hasBody=true;
  for(PsdRigSource.Layer layer:order){
   String role=IkiPsdRoles.role(layer.name);
   if(role==null){warnings.put("Background excluded");continue;}
   if(!hasBody&&role.equals("extra_body_neck")){role="body";hasBody=true;warnings.put("Neck used as body anchor");}
   if(grouped.containsKey(role))throw new IOException("Duplicate semantic role; name each separate piece explicitly: "+layer.name);
   grouped.computeIfAbsent(role,k->new ArrayList<>()).add(layer);
   if(!role.equals(layer.name))warnings.put(layer.name+" mapped to "+role);
  }
  IkiPsdRoles.require(grouped.keySet());if(grouped.size()>PsdRigSource.MAX_SEMANTIC_LAYERS||(long)doc.width*doc.height*grouped.size()>(high?PsdRigSource.HIGH_PIXELS:MAX_PIXELS))throw new IOException("Aligned canvas pixel budget; use smaller PSD");
  // High-resolution local PSDs use the existing /2 framed layer handoff.
  // Keep the existing virtual scan budget, compressed cap and native
  // memory admission; never resize or change source-space coordinates.
  boolean framed=high&&(doc.width>PngLayer.MAX_DIM||doc.height>PngLayer.MAX_DIM);
  int left=-1,right=-1;long encoded=0;boolean first=true;
  try(FileOutputStream stream=new FileOutputStream(dest);BufferedWriter writer=new BufferedWriter(new OutputStreamWriter(stream,StandardCharsets.UTF_8))){
   if(framed)writer.write("{\"format\":\"sbrlayers/2\",\"canvas\":{\"width\":"+doc.width+",\"height\":"+doc.height+"},\"layers\":[");
   else writer.write("{\"format\":\"sbrlayers/1\",\"layers\":[");
   for(Map.Entry<String,List<PsdRigSource.Layer>> entry:grouped.entrySet()){
    if(cancelled.getAsBoolean())throw new IOException("Cancelled");
    // Semantic role mapping rejects duplicates, so a role owns exactly
    // one PSD record; its frame needs no union or inferred placement.
    int[] frame=entry.getValue().get(0).outputFrame(doc.width,doc.height,framed);
    Bitmap canvas=Bitmap.createBitmap(frame[2],frame[3],Bitmap.Config.ARGB_8888);
    try{
     Canvas compositor=new Canvas(canvas);Paint paint=new Paint();
     for(PsdRigSource.Layer layer:entry.getValue()){
      if(cancelled.getAsBoolean())throw new IOException("Cancelled");
      Bitmap part=Bitmap.createBitmap(doc.pixels(layer),layer.width(),layer.height(),Bitmap.Config.ARGB_8888);
      try{paint.setAlpha(layer.opacity);compositor.drawBitmap(part,layer.left-frame[0],layer.top-frame[1],paint);}finally{part.recycle();}
     }
     int min=frame[2],max=-1;int[] row=new int[frame[2]];
     for(int y=0;y<frame[3];y++){if((y&127)==0&&cancelled.getAsBoolean())throw new InterruptedIOException("Cancelled");canvas.getPixels(row,0,frame[2],0,y,frame[2],1);for(int x=0;x<frame[2];x++)if((row[x]>>>24)!=0){min=Math.min(min,x);max=Math.max(max,x);}}
     if(max<0)throw new IOException("Empty PSD role: "+entry.getKey());
     // Eye-side validation must remain in original PSD coordinates.
     if(entry.getKey().equals("eye_L"))left=min+max+2*frame[0];if(entry.getKey().equals("eye_R"))right=min+max+2*frame[0];
     writer.flush();LibraryStorage.require(directory,4096);
    File png=File.createTempFile("iki-role-",".png",directory);
     try{
      try(OutputStream raw=new BufferedOutputStream(new FileOutputStream(png));
          OutputStream bounded=new FilterOutputStream(raw){
           long count,nextCheck;
           private void reserve(int n)throws IOException{if(n<0||count+n>24L*1024*1024)throw new IOException("PNG budget");if(cancelled.getAsBoolean())throw new InterruptedIOException("Cancelled");if(count+n>=nextCheck){LibraryStorage.require(directory,(long)n+65536+8192);nextCheck=count+n+65536;}count+=n;}
           @Override public void write(int b)throws IOException{reserve(1);out.write(b);}
           @Override public void write(byte[] b,int off,int len)throws IOException{reserve(len);out.write(b,off,len);}
          }){
       if(!canvas.compress(Bitmap.CompressFormat.PNG,100,bounded))throw new IOException("PNG encode");
      }
      long size=png.length(),encodedLength=4*((size+2)/3);
      if(size<1||size>24L*1024*1024||(encoded+=encodedLength)>MAX_BUNDLE-65536)throw new IOException("Bundle budget");
      LibraryStorage.require(directory,encodedLength+1024);
      if(!first)writer.write(',');first=false;
      writer.write("{\"name\":"+JSONObject.quote(entry.getKey()+".png")+",\"png\":\"");writer.flush();
      // Close only the encoder (to emit its final padding), not the bundle.
      try(InputStream source=new BufferedInputStream(new FileInputStream(png));
          OutputStream base64=Base64.getEncoder().wrap(new FilterOutputStream(stream){
           @Override public void write(byte[] b,int off,int len)throws IOException{out.write(b,off,len);}
           @Override public void close()throws IOException{flush();}
          })){
       byte[] buf=new byte[32768];int n;
       while((n=source.read(buf))!=-1){if(cancelled.getAsBoolean())throw new InterruptedIOException("Cancelled");base64.write(buf,0,n);}
      }
      writer.write("\"");
      if(framed)writer.write(",\"x\":"+frame[0]+",\"y\":"+frame[1]+",\"width\":"+frame[2]+",\"height\":"+frame[3]);
      writer.write("}");
     }finally{png.delete();}
    }finally{canvas.recycle();}
   }
   if(left<=right)throw new IOException("Eye sides reversed or ambiguous (character left is screen right)");
   String warningJson=warnings.toString();writer.flush();LibraryStorage.require(directory,4L*warningJson.length()+32);
   writer.write("],\"warnings\":");writer.write(warningJson);writer.write("}");writer.flush();stream.getFD().sync();
  }
  if(dest.length()>MAX_BUNDLE||cancelled.getAsBoolean())throw new IOException("Bundle size or cancellation");
 }
}
