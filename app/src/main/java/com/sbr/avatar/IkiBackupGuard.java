package com.sbr.avatar;

import android.util.JsonReader;
import android.util.JsonToken;
import java.io.*;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Base64;

/** Streaming restore/publication envelope. The existing Iki runtime owns
 * full model schema and rendering validation. No full-file byte[] or JSON tree. */
final class IkiBackupGuard {
 static final long MAX=32L*1024*1024;
 private static final String PREFIX="data:image/png;base64,";
 static void validate(File f)throws Exception{
  if(!f.isFile()||f.length()<1||f.length()>MAX)throw new IOException("Iki size");
  try(InputStream file=new FileInputStream(f);
      InputStream bounded=new FilterInputStream(file){
       long count;
       private void used(int n)throws IOException{if(n>0&&(count+=n)>MAX)throw new IOException("Iki size");}
       @Override public int read()throws IOException{int v=in.read();if(v>=0)used(1);return v;}
       @Override public int read(byte[] b,int off,int len)throws IOException{int n=in.read(b,off,len);used(n);return n;}
      };
      JsonReader r=new JsonReader(new InputStreamReader(bounded,StandardCharsets.UTF_8.newDecoder()))){
   r.setLenient(false);r.beginObject();
   boolean canvas=false,parts=false,params=false,textures=false;
   while(r.hasNext()){
    switch(r.nextName()){
     case "canvas":if(canvas)throw new IOException("Duplicate canvas");canvas=true;canvas(r);break;
     case "parts":if(parts)throw new IOException("Duplicate parts");parts=true;array(r,320,true);break;
     case "parameters":if(params)throw new IOException("Duplicate parameters");params=true;array(r,256,false);break;
     case "textures":if(textures)throw new IOException("Duplicate textures");textures=true;textures(r);break;
     default:skip(r,1);
    }
   }
   r.endObject();
   if(!canvas||!parts||!params||!textures||r.peek()!=JsonToken.END_DOCUMENT)throw new IOException("Iki JSON envelope");
  }catch(IllegalStateException|IllegalArgumentException e){throw new IOException("Iki JSON envelope",e);}
 }
 private static void canvas(JsonReader r)throws IOException{
  r.beginObject();double w=0,h=0;boolean seenW=false,seenH=false;
  while(r.hasNext()){
   switch(r.nextName()){
    case "width":if(seenW)throw new IOException("Duplicate width");seenW=true;w=r.nextDouble();break;
    case "height":if(seenH)throw new IOException("Duplicate height");seenH=true;h=r.nextDouble();break;
    default:skip(r,2);
   }
  }
  r.endObject();
  if(!seenW||!seenH||!Double.isFinite(w)||!Double.isFinite(h)||w<=0||h<=0||w>4096||h>4096)throw new IOException("Iki canvas");
 }
 private static void array(JsonReader r,int max,boolean required)throws IOException{
  r.beginArray();int n=0;
  while(r.hasNext()){if(++n>max||r.peek()!=JsonToken.BEGIN_OBJECT)throw new IOException("Iki complexity");skip(r,2);}
  r.endArray();if(required&&n==0)throw new IOException("Iki complexity");
 }
 private static void textures(JsonReader r)throws IOException{
  r.beginArray();int n=0;long pixels=0;
  while(r.hasNext()){
   if(++n>8)throw new IOException("Iki complexity");
   r.beginObject();boolean source=false;
   while(r.hasNext()){
    if(r.nextName().equals("source")){
     if(source||r.peek()!=JsonToken.STRING)throw new IOException("Iki embedded PNG required");
     source=true;pixels+=pngPixels(r.nextString());
     if(pixels>32_000_000)throw new IOException("Iki texture budget");
    }else skip(r,3);
   }
   r.endObject();if(!source)throw new IOException("Iki embedded PNG required");
  }
  r.endArray();if(n==0)throw new IOException("Iki complexity");
 }
 private static long pngPixels(String src)throws IOException{
  if(!src.startsWith(PREFIX)||src.length()<PREFIX.length()+32)throw new IOException("Iki embedded PNG required");
  byte[] header=Base64.getDecoder().decode(src.substring(PREFIX.length(),PREFIX.length()+32));
  if(header.length<24)throw new IOException("Iki PNG");
  byte[] sig={(byte)137,80,78,71,13,10,26,10};
  for(int j=0;j<8;j++)if(header[j]!=sig[j])throw new IOException("Iki PNG signature");
  ByteBuffer b=ByteBuffer.wrap(header);int w=b.getInt(16),h=b.getInt(20);
  if(b.getInt(8)!=13||b.getInt(12)!=0x49484452||w<=0||h<=0||w>4096||h>4096)throw new IOException("Iki texture budget");
  return (long)w*h;
 }
 /** Bound nesting before traversing unknown content; never build its tree. */
 private static void skip(JsonReader r,int depth)throws IOException{
  JsonToken token=r.peek();
  if(token==JsonToken.BEGIN_OBJECT||token==JsonToken.BEGIN_ARRAY){
   if(depth>=64)throw new IOException("Iki JSON depth");
   if(token==JsonToken.BEGIN_OBJECT){r.beginObject();while(r.hasNext()){r.nextName();skip(r,depth+1);}r.endObject();}
   else{r.beginArray();while(r.hasNext())skip(r,depth+1);r.endArray();}
  }else if(token==JsonToken.STRING||token==JsonToken.NUMBER||token==JsonToken.BOOLEAN||token==JsonToken.NULL)r.skipValue();
  else throw new IOException("Iki JSON value");
 }
}
