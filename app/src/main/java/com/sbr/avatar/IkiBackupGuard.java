package com.sbr.avatar;

import android.util.Base64;
import java.io.*;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import org.json.*;

/** Bounded restore envelope; full Iki schema, folds and textures are validated by the
 * existing isolated runtime on open. This does not certify visual quality. */
final class IkiBackupGuard {
 static void validate(File f)throws Exception{
  if(!f.isFile()||f.length()<1||f.length()>32L*1024*1024)throw new IOException("Iki size");
  String raw=StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(Files.readAllBytes(f.toPath()))).toString();
  // Limit recursive JSON nesting before Android JSONTokener allocates the tree.
  int depth=0;boolean quoted=false,escaped=false;
  for(int i=0;i<raw.length();i++){char c=raw.charAt(i);if(quoted){if(escaped)escaped=false;else if(c=='\\')escaped=true;else if(c=='"')quoted=false;}else if(c=='"')quoted=true;else if(c=='{'||c=='['){if(++depth>64)throw new IOException("Iki JSON depth");}else if(c=='}'||c==']'){if(--depth<0)throw new IOException("Iki JSON");}}
  if(quoted||depth!=0)throw new IOException("Iki JSON incomplete");
  JSONTokener tok=new JSONTokener(raw);Object value=tok.nextValue();if(!(value instanceof JSONObject)||tok.nextClean()!=0)throw new IOException("Iki JSON root");
  JSONObject m=(JSONObject)value;JSONObject canvas=m.getJSONObject("canvas");double w=canvas.getDouble("width"),h=canvas.getDouble("height");
  if(!Double.isFinite(w)||!Double.isFinite(h)||w<=0||h<=0||w>4096||h>4096)throw new IOException("Iki canvas");
  JSONArray parts=m.getJSONArray("parts"),params=m.getJSONArray("parameters"),textures=m.getJSONArray("textures");
  if(parts.length()<1||parts.length()>320||params.length()>256||textures.length()<1||textures.length()>8)throw new IOException("Iki complexity");
  long pixels=0;String prefix="data:image/png;base64,";
  for(int i=0;i<textures.length();i++){
   String src=textures.getJSONObject(i).getString("source");
   if(!src.startsWith(prefix)||src.length()<prefix.length()+32)throw new IOException("Iki embedded PNG required");
   String data=src.substring(prefix.length(),prefix.length()+32);
   byte[] header=Base64.decode(data,Base64.NO_WRAP);if(header.length<24)throw new IOException("Iki PNG");
   byte[] sig={(byte)137,80,78,71,13,10,26,10};for(int j=0;j<8;j++)if(header[j]!=sig[j])throw new IOException("Iki PNG signature");
   ByteBuffer bytes=ByteBuffer.wrap(header);int tw=bytes.getInt(16),th=bytes.getInt(20);
   if(bytes.getInt(8)!=13||bytes.getInt(12)!=0x49484452||tw<=0||th<=0||tw>4096||th>4096||(pixels+=(long)tw*th)>32_000_000)throw new IOException("Iki texture budget");
  }
 }
}
