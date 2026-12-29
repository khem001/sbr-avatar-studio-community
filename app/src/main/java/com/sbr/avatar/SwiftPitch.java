package com.sbr.avatar;

import ai.onnxruntime.*;
import android.content.Context;
import java.io.*;
import java.net.*;
import java.nio.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
import java.util.function.BooleanSupplier;

/** Explicit local installation of the MIT SwiftF0 0.3.0 analysis model.
 * Upstream commit and Git blob identity are pinned. No voice weights are bundled. */
final class SwiftPitch {
 static final String SOURCE="https://raw.githubusercontent.com/lars76/swift-f0/d1ba77fe5331310b778ebe126b6cb3656d41d24f/swift_f0/model.onnx";
 static final String BLOB="3619f9ab7ad7c852b995550c74d971be236225d7";
 static final int SIZE=135090;
 static File file(Context c){return new File(c.getFilesDir(),"swift-f0-0.3.0.onnx");}
 static boolean valid(File f)throws IOException{
  if(!f.isFile()||f.length()!=SIZE)return false;
  try{
   MessageDigest d=MessageDigest.getInstance("SHA-1");
   d.update(("blob "+SIZE+"\0").getBytes(StandardCharsets.UTF_8));
   try(InputStream in=new FileInputStream(f)){byte[] b=new byte[8192];int n;long total=0;while((n=in.read(b))!=-1){total+=n;if(total>SIZE)return false;d.update(b,0,n);}if(total!=SIZE)return false;}
   return BLOB.equals(CoolVoiceInstaller.hex(d.digest()));
  }catch(java.security.GeneralSecurityException e){throw new IOException(e);}
 }
 static synchronized void install(Context c,BooleanSupplier allowed)throws Exception{
  File dest=file(c);
  if(valid(dest))return;
  File tmp=File.createTempFile("swift-f0-",".part",c.getFilesDir());
  javax.net.ssl.HttpsURLConnection connection=(javax.net.ssl.HttpsURLConnection)new URL(SOURCE).openConnection();
  connection.setInstanceFollowRedirects(false);connection.setConnectTimeout(15000);connection.setReadTimeout(15000);
  try{
   if(!allowed.getAsBoolean())throw new InterruptedIOException("ยกเลิก");
   if(connection.getResponseCode()!=200)throw new IOException("ดาวน์โหลด SwiftF0 ไม่สำเร็จ");
   try(InputStream in=connection.getInputStream();OutputStream out=new FileOutputStream(tmp)){
    byte[] b=new byte[8192];int n,total=0;
    while((n=in.read(b))!=-1){if(!allowed.getAsBoolean())throw new InterruptedIOException("ยกเลิก");total+=n;if(total>SIZE)throw new IOException("ขนาด SwiftF0 ไม่ตรง");out.write(b,0,n);}
   }
   if(!valid(tmp)||!allowed.getAsBoolean())throw new IOException("SwiftF0 ไม่ตรงกับ upstream pin หรือยกเลิก");
   java.nio.file.Files.move(tmp.toPath(),dest.toPath(),java.nio.file.StandardCopyOption.REPLACE_EXISTING,java.nio.file.StandardCopyOption.ATOMIC_MOVE);
  }finally{connection.disconnect();tmp.delete();}
 }
 static void check(OrtSession p)throws IOException{
  if(!p.getInputNames().equals(Set.of("audio","fmin","fmax"))||!p.getOutputNames().equals(Set.of("pitch","confidence")))throw new IOException("SwiftF0 ONNX contract ไม่ตรง");
 }
 static float[] run(OrtEnvironment env,OrtSession p,float[] waveform)throws Exception{
  try(OnnxTensor audio=OnnxTensor.createTensor(env,FloatBuffer.wrap(waveform),new long[]{1,waveform.length})){
   return run(env,p,waveform,audio);
  }
 }
 // Borrow the serial analysis tensor. Its owner releases it after this run.
 static float[] run(OrtEnvironment env,OrtSession p,float[] waveform,OnnxTensor audio)throws Exception{
  return run(env,p,waveform,audio,new VoiceMath.SwiftFrames());
 }
 static float[] run(OrtEnvironment env,OrtSession p,float[] waveform,OnnxTensor audio,VoiceMath.SwiftFrames frames)throws Exception{
  if(audio.getInfo().type!=OnnxJavaType.FLOAT||!Arrays.equals(audio.getInfo().getShape(),new long[]{1,waveform.length}))throw new IOException("SwiftF0 input ไม่ตรง");
  try(OnnxTensor min=OnnxTensor.createTensor(env,FloatBuffer.wrap(new float[]{46.875f}),new long[0]);
      OnnxTensor max=OnnxTensor.createTensor(env,FloatBuffer.wrap(new float[]{2093.75f}),new long[0]);
      OrtSession.Result result=p.run(Map.of("audio",audio,"fmin",min,"fmax",max))){
   int n=waveform.length/256;
   OnnxTensor pitch=(OnnxTensor)result.get("pitch").orElseThrow();
   OnnxTensor confidence=(OnnxTensor)result.get("confidence").orElseThrow();
   if(n<1||(pitch.getInfo().type!=OnnxJavaType.DOUBLE&&pitch.getInfo().type!=OnnxJavaType.FLOAT)||(confidence.getInfo().type!=OnnxJavaType.FLOAT&&confidence.getInfo().type!=OnnxJavaType.DOUBLE)
      ||!Arrays.equals(pitch.getInfo().getShape(),new long[]{1,n})||!Arrays.equals(confidence.getInfo().getShape(),new long[]{1,n}))throw new IOException("SwiftF0 output ไม่ตรง");
   frames.prepare(waveform.length);
   double[] hz=frames.hz;float[] conf=frames.confidence;
   if(pitch.getInfo().type==OnnxJavaType.DOUBLE)pitch.getDoubleBuffer().get(hz);
   else {FloatBuffer f=pitch.getFloatBuffer();for(int j=0;j<n;j++)hz[j]=f.get();}
   if(confidence.getInfo().type==OnnxJavaType.FLOAT)confidence.getFloatBuffer().get(conf);
   else {DoubleBuffer f=confidence.getDoubleBuffer();for(int j=0;j<n;j++)conf[j]=(float)f.get();}
   return VoiceMath.swiftPitch(waveform,hz,conf,frames);
  }
 }
}
