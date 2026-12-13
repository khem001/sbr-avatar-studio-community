package com.sbr.avatar;
import android.media.*;
import android.os.SystemClock;
import java.io.*;
import java.nio.*;
/** Encode aligned PCM to AAC, then copy compressed video + audio into a separate MP4.
 * Original video is preserved until the combined file is fully finalized. */
final class StreamAudioMux {
 private static final int RATE=StreamAudioMath.RATE;
 static StreamAudioMath.Alignment combine(File video,File pcm,long offset,File audio,File combined)throws Exception{
  long duration=duration(video);if(!StreamVoiceMath.durationSupported(duration))throw new IOException("ระยะเวลาวิดีโอไม่รองรับ");
  if(!pcm.isFile()||pcm.length()%2!=0)throw new IOException("PCM ไม่สมบูรณ์");
  StreamAudioMath.Alignment alignment=new StreamAudioMath.Alignment(duration*RATE/1_000_000L,pcm.length()/2,offset);
  if(!alignment.usable())throw new IOException("ช่วงเสียงที่ตรงกับวิดีโอสั้นเกินไป");
  encode(pcm,offset,duration,audio);merge(video,audio,combined,duration);
  if(!validVideo(combined,true)||!validTiming(combined,duration))throw new IOException("MP4 รวมเสียงหรือระยะเวลาไม่ผ่านการตรวจสอบ");
  return alignment;
 }
 private static long duration(File f)throws Exception{MediaExtractor e=new MediaExtractor();try{e.setDataSource(f.getAbsolutePath());for(int i=0;i<e.getTrackCount();i++){MediaFormat t=e.getTrackFormat(i);String mime=t.getString(MediaFormat.KEY_MIME);if(mime!=null&&mime.startsWith("video/")&&t.containsKey(MediaFormat.KEY_DURATION))return t.getLong(MediaFormat.KEY_DURATION);}throw new IOException("ไม่พบระยะเวลาวิดีโอ");}finally{e.release();}}
 /** Structural sample check, not a full video decode. */
 static boolean validVideo(File f,boolean requireAudio)throws Exception{
  if(!f.isFile()||f.length()<64)return false;
  MediaExtractor e=new MediaExtractor();
  try{
   e.setDataSource(f.getAbsolutePath());boolean video=false,audio=false;
   for(int i=0;i<e.getTrackCount();i++){
    MediaFormat format=e.getTrackFormat(i);String mime=format.getString(MediaFormat.KEY_MIME);
    if(mime==null||(!mime.startsWith("video/")&&!mime.startsWith("audio/")))continue;
    e.selectTrack(i);e.seekTo(0,MediaExtractor.SEEK_TO_CLOSEST_SYNC);
    boolean sample=e.getSampleTrackIndex()==i&&e.getSampleSize()>0&&e.getSampleTime()>=0;
    e.unselectTrack(i);
    if(mime.startsWith("video/")&&format.containsKey(MediaFormat.KEY_DURATION)&&format.getLong(MediaFormat.KEY_DURATION)>0&&sample)video=true;
    if(mime.startsWith("audio/")&&sample)audio=true;
   }
   return video&&(!requireAudio||audio);
  }finally{e.release();}
 }
 /** Check final container duration and start position, allowing codec framing.
  * This cannot certify visual lip sync or detect every discontinuity. */
 static boolean validTiming(File f,long expected)throws Exception{
  MediaExtractor e=new MediaExtractor();
  try{
   e.setDataSource(f.getAbsolutePath());boolean video=false,audio=false;
   for(int i=0;i<e.getTrackCount();i++){
    MediaFormat t=e.getTrackFormat(i);String mime=t.getString(MediaFormat.KEY_MIME);
    if(mime==null||!mime.startsWith("audio/")&&!mime.startsWith("video/"))continue;
    if(!t.containsKey(MediaFormat.KEY_DURATION)||!StreamAudioMath.durationMatches(expected,t.getLong(MediaFormat.KEY_DURATION),mime.startsWith("audio/")?150_000L:100_000L))return false;
    e.selectTrack(i);e.seekTo(0,MediaExtractor.SEEK_TO_CLOSEST_SYNC);long first=e.getSampleTime();e.unselectTrack(i);
    if(first<0||first>100_000L)return false;
    if(mime.startsWith("video/"))video=true;else audio=true;
   }
   return video&&audio;
  }finally{e.release();}
 }
 private static void encode(File raw,long offset,long duration,File audio)throws Exception{
  MediaCodec c=null;MediaMuxer mux=null;boolean started=false,muxStarted=false,finished=false;
  long count=duration*RATE/1_000_000L,position=0;int track=-1;boolean inputEnd=false,outputEnd=false;
  byte[] bytes=new byte[4096];MediaCodec.BufferInfo info=new MediaCodec.BufferInfo();
  try(RandomAccessFile in=new RandomAccessFile(raw,"r")){
   long available=in.length()/2;if(!new StreamAudioMath.Alignment(count,available,offset).usable())throw new IOException("ไม่มีช่วงเสียงที่ตรงกับวิดีโอ");
   MediaFormat f=MediaFormat.createAudioFormat("audio/mp4a-latm",RATE,1);f.setInteger(MediaFormat.KEY_AAC_PROFILE,MediaCodecInfo.CodecProfileLevel.AACObjectLC);f.setInteger(MediaFormat.KEY_BIT_RATE,96000);f.setInteger(MediaFormat.KEY_MAX_INPUT_SIZE,4096);
   c=MediaCodec.createEncoderByType("audio/mp4a-latm");c.configure(f,null,null,MediaCodec.CONFIGURE_FLAG_ENCODE);c.start();started=true;mux=new MediaMuxer(audio.getAbsolutePath(),MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
   long lastProgress=SystemClock.elapsedRealtime();
   while(!outputEnd){
    boolean progress=false;
    if(!inputEnd){int id=c.dequeueInputBuffer(5000);if(id>=0){ByteBuffer b=c.getInputBuffer(id);if(b==null)throw new IOException("AAC input");b.clear();int frames=(int)Math.min(Math.min(bytes.length/2,b.remaining()/2),count-position);
     if(frames<=0){c.queueInputBuffer(id,0,0,StreamAudioMath.pts(position),MediaCodec.BUFFER_FLAG_END_OF_STREAM);inputEnd=true;}
     else{java.util.Arrays.fill(bytes,0,frames*2,(byte)0);long src=StreamAudioMath.sourceIndex(position,offset);int lead=(int)Math.min(frames,Math.max(0,-src));long first=Math.max(0,src);int take=(int)Math.min(frames-lead,Math.max(0,available-first));if(take>0){in.seek(first*2);in.readFully(bytes,lead*2,take*2);}b.put(bytes,0,frames*2);c.queueInputBuffer(id,0,frames*2,StreamAudioMath.pts(position),0);position+=frames;}progress=true;}}
    int id=c.dequeueOutputBuffer(info,5000);
    if(id==MediaCodec.INFO_OUTPUT_FORMAT_CHANGED){if(muxStarted)throw new IOException("AAC format changed");track=mux.addTrack(c.getOutputFormat());mux.start();muxStarted=true;progress=true;}
    else if(id>=0){try{ByteBuffer b=c.getOutputBuffer(id);if(muxStarted&&b!=null&&info.size>0&&(info.flags&MediaCodec.BUFFER_FLAG_CODEC_CONFIG)==0){b.position(info.offset);b.limit(info.offset+info.size);mux.writeSampleData(track,b,info);}outputEnd=(info.flags&MediaCodec.BUFFER_FLAG_END_OF_STREAM)!=0;}finally{c.releaseOutputBuffer(id,false);}progress=true;}
    if(progress)lastProgress=SystemClock.elapsedRealtime();else if(SystemClock.elapsedRealtime()-lastProgress>5000)throw new IOException("AAC encoder timeout");
   }
   if(!muxStarted)throw new IOException("AAC ไม่มี output");mux.stop();muxStarted=false;finished=true;
  }finally{if(c!=null){if(started)try{c.stop();}catch(Exception ignored){}c.release();}if(mux!=null){if(muxStarted)try{mux.stop();}catch(Exception ignored){}mux.release();}if(!finished)audio.delete();}
 }
 private static int select(MediaExtractor e,String prefix)throws Exception{for(int i=0;i<e.getTrackCount();i++){String mime=e.getTrackFormat(i).getString(MediaFormat.KEY_MIME);if(mime!=null&&mime.startsWith(prefix)){e.selectTrack(i);return i;}}throw new IOException("ไม่พบ track "+prefix);}
 private static void merge(File video,File audio,File out,long duration)throws Exception{
  MediaExtractor v=new MediaExtractor(),a=new MediaExtractor();MediaMuxer m=null;boolean started=false,ok=false;
  try{v.setDataSource(video.getAbsolutePath());a.setDataSource(audio.getAbsolutePath());int vi=select(v,"video/"),ai=select(a,"audio/");m=new MediaMuxer(out.getAbsolutePath(),MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);int vt=m.addTrack(v.getTrackFormat(vi)),at=m.addTrack(a.getTrackFormat(ai));m.start();started=true;
   ByteBuffer buf=ByteBuffer.allocateDirect(8*1024*1024);MediaCodec.BufferInfo info=new MediaCodec.BufferInfo();long lastV=-1,lastA=-1;int vc=0,ac=0;
   while(true){long vp=v.getSampleTime(),ap=a.getSampleTime();if(ap>=duration)ap=-1;if(vp<0&&ap<0)break;boolean videoNext=vp>=0&&(ap<0||vp<=ap);MediaExtractor e=videoNext?v:a;long pts=videoNext?vp:ap;long size=e.getSampleSize();if(size<0||size>buf.capacity())throw new IOException("ขนาด sample เกินกำหนด");buf.clear();int len=e.readSampleData(buf,0);if(len<0)throw new IOException("อ่าน sample ไม่ได้");if(pts<(videoNext?lastV:lastA))throw new IOException("PTS ไม่เรียง");int flags=(e.getSampleFlags()&MediaExtractor.SAMPLE_FLAG_SYNC)!=0?MediaCodec.BUFFER_FLAG_KEY_FRAME:0;info.set(0,len,pts,flags);buf.position(0);buf.limit(len);m.writeSampleData(videoNext?vt:at,buf,info);if(videoNext){lastV=pts;vc++;}else{lastA=pts;ac++;}e.advance();}
   if(vc==0||ac==0)throw new IOException("track ว่าง");m.stop();started=false;ok=true;
  }finally{v.release();a.release();if(m!=null){if(started)try{m.stop();}catch(Exception ignored){}m.release();}if(!ok)out.delete();}
 }
}
