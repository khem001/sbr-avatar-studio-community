package com.sbr.avatar;
import java.io.*;
import android.content.Context;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.*;
final class StreamVoice {
 static File resolve(File files,String id)throws IOException{
  if(id==null||!id.matches("pack-[0-9]+-[0-9a-f-]{36}"))throw new IOException("เลือกแพ็กเสียง AI ก่อน");
  File f=new File(new File(files,"voicePacks"),id);
  if(!f.isDirectory()||!new File(f,"rights.txt").isFile())throw new IOException("ไม่พบแพ็กเสียงที่เลือก");
  for(String n:VoicePack.REQUIRED)if(!new File(f,n).isFile())throw new IOException("แพ็กเสียงไม่ครบ");
  return f;
 }
 static File[] list(File files){
  File[] f=new File(files,"voicePacks").listFiles(x->{try{resolve(files,x.getName());return true;}catch(IOException e){return false;}});
  if(f==null)return new File[0];Arrays.sort(f,Comparator.comparing(File::getName));return f;
 }
 static void convert(Context context,File raw,File dest,File pack,int pitch,int profile,RvcPreview.Progress progress)throws Exception{
  int rate=StreamVoiceMath.RATE;long bytes=raw.length();
  if(!StreamVoiceMath.validPcm(bytes))throw new IOException("PCM สั้นเกินไปหรือเกินช่วงตำแหน่งตัวอย่างเสียง");
  int total=(int)(bytes/2);
  boolean success=false;
  // Keep only the current window and its unfinished crossfade in memory.
  StreamVoiceMath.Mixer mixer=new StreamVoiceMath.Mixer();
  progress.update("กำลังโหลดโมเดลเสียง AI");
  try(RandomAccessFile in=new RandomAccessFile(raw,"r");
      DataOutputStream out=new DataOutputStream(new BufferedOutputStream(new FileOutputStream(dest)));
      RvcPreview.Engine engine=new RvcPreview.Engine(context,new File(pack,"contentvec.onnx"),new File(pack,"rmvpe.onnx"),new File(pack,"voice.onnx"),profile)){
   int chunks=(total+StreamVoiceMath.CORE-1)/StreamVoiceMath.CORE,done=0;
   for(int core=0;core<total;core+=StreamVoiceMath.CORE){
    progress.update("แปลงเสียง AI "+(++done)+"/"+chunks);
    int lo=StreamVoiceMath.start(core),hi=StreamVoiceMath.end(core,total);
    int contextStart=Math.floorDiv(lo-StreamVoiceMath.CONTEXT,3)*3,contextEnd=((hi+StreamVoiceMath.CONTEXT+2)/3)*3;
    short[] window=new short[contextEnd-contextStart];
    int a=Math.max(0,contextStart),b=Math.min(total,contextEnd);
    if(b>a){
     byte[] encoded=new byte[(b-a)*2];in.seek(2L*a);in.readFully(encoded);
     ByteBuffer.wrap(encoded).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(window,a-contextStart,b-a);
    }
    float[] input=StreamVoiceMath.downsample(window);
    if(input.length<8000)input=Arrays.copyOf(input,8000);
    RvcPreview.Audio result=engine.run(input,pitch,ignored->{});
    StreamVoiceMath.requireCoverage(result.samples,result.rate,lo-contextStart,hi-contextStart);
    float[] mix=new float[hi-lo];
    for(int i=lo;i<hi;i++){double index=StreamVoiceMath.samplePosition(i-contextStart,result.rate,rate);mix[i-lo]+=StreamVoiceMath.interpolate(result.samples,index)*StreamVoiceMath.weight(i,core,total);}
    mixer.append(core,total,mix,value->out.writeShort(Short.reverseBytes(VoiceMath.pcm(value))));
   }
   out.flush();
   if(mixer.written()!=total||dest.length()!=bytes)throw new IOException("ความยาวเสียง AI ไม่ตรง");
   success=true;
  }catch(Exception|LinkageError e){success=false;throw e;}finally{if(!success)dest.delete();}
 }
}
