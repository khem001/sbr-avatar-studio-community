package com.sbr.avatar;
import java.io.IOException;
import java.util.*;
/** Creator archive profile only. Does not grant permission to decode/render a larger model. */
final class LargeTextureBudget {
 static final long MIB=1048576L, MAX_UNIQUE_BYTES=16*MIB,MAX_LOGICAL_BYTES=32*MIB,MAX_LOGICAL_PIXELS=32_000_000L,MAX_ARCHIVE=24*MIB;
 static final int MAX_TEXTURES=320;
 private final Map<String,Entry> entries=new HashMap<>();private final Set<String> used=new HashSet<>();
 static final class Entry{final long bytes,pixels;Entry(long bytes,long pixels){this.bytes=bytes;this.pixels=pixels;}}
 long uniqueBytes,logicalBytes,logicalPixels;int references;
 void add(String hash,long bytes,long pixels)throws IOException{
  if(!MeshRevision.validHash(hash)||bytes<1||bytes>PngLayer.MAX_BYTES||pixels<1||pixels>(long)PngLayer.MAX_DIM*PngLayer.MAX_DIM||entries.containsKey(hash)||entries.size()>=MAX_TEXTURES||bytes>MAX_UNIQUE_BYTES-uniqueBytes)throw new IOException("Large texture budget");
  entries.put(hash,new Entry(bytes,pixels));uniqueBytes+=bytes;
 }
 void reference(String hash)throws IOException{
  Entry entry=entries.get(hash);
  if(entry==null||references>=MAX_TEXTURES||entry.bytes>MAX_LOGICAL_BYTES-logicalBytes||entry.pixels>MAX_LOGICAL_PIXELS-logicalPixels)throw new IOException("Large texture reference budget");
  references++;logicalBytes+=entry.bytes;logicalPixels+=entry.pixels;used.add(hash);
 }
 void finish()throws IOException{if(references==0||used.size()!=entries.size())throw new IOException("Missing or unused textures");}
 int uniqueCount(){return entries.size();}
 boolean legacyTextureBudget(){return logicalBytes<=PngLayer.MAX_TOTAL_BYTES&&logicalPixels<=PngLayer.MAX_PIXELS;}
}
