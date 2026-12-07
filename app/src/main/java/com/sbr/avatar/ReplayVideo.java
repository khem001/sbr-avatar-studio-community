package com.sbr.avatar;

import android.graphics.*;
import android.media.*;
import android.os.SystemClock;
import java.io.*;
import java.nio.ByteBuffer;
import java.util.function.BooleanSupplier;

/** Silent H.264 slideshow of actual rendered revision PNGs. No screen capture. */
final class ReplayVideo {
 interface Source { Bitmap frame(int index)throws Exception; }
 private static final int W=ReplayTimeline.WIDTH,H=ReplayTimeline.HEIGHT;
 private static final long MAX_BYTES=16L*1024*1024;
 static void encode(File file,int count,Source source,BooleanSupplier allowed)throws Exception{
  if(count<2||count>ReplayTimeline.LIMIT)throw new IOException("At least two retained revisions required");
  MediaFormat format=MediaFormat.createVideoFormat("video/avc",W,H);
  format.setInteger(MediaFormat.KEY_COLOR_FORMAT,MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible);
  format.setInteger(MediaFormat.KEY_BIT_RATE,1200000);format.setInteger(MediaFormat.KEY_FRAME_RATE,ReplayTimeline.FPS);format.setInteger(MediaFormat.KEY_I_FRAME_INTERVAL,1);
  String name=new MediaCodecList(MediaCodecList.REGULAR_CODECS).findEncoderForFormat(format);if(name==null)throw new IOException("No compatible AVC encoder");
  MediaCodec codec=null;MediaMuxer mux=null;boolean codecStarted=false,success=false;Drain drain=null;
  try{
   codec=MediaCodec.createByCodecName(name);codec.configure(format,null,null,MediaCodec.CONFIGURE_FLAG_ENCODE);codec.start();codecStarted=true;
   mux=new MediaMuxer(file.getAbsolutePath(),MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);drain=new Drain(codec,mux,file);
   int frame=0;
   for(int i=0;i<count;i++){
    require(allowed);Bitmap sourceBitmap=source.frame(i);if(sourceBitmap==null)throw new IOException("Missing snapshot");
    byte[][] planes;try{planes=yuv(sourceBitmap);}finally{sourceBitmap.recycle();}
    for(int j=0;j<ReplayTimeline.HOLD;j++){
     int idx=input(codec,drain,allowed);Image image=codec.getInputImage(idx);if(image==null||image.getPlanes().length!=3)throw new IOException("Flexible encoder input unavailable");
     Image.Plane[] dst=image.getPlanes();put(dst[0],planes[0],W,H);put(dst[1],planes[1],W/2,H/2);put(dst[2],planes[2],W/2,H/2);
     codec.queueInputBuffer(idx,0,W*H*3/2,ReplayTimeline.pts(frame++),0);drain.available();
    }
   }
   int end=input(codec,drain,allowed);codec.queueInputBuffer(end,0,0,ReplayTimeline.pts(frame),MediaCodec.BUFFER_FLAG_END_OF_STREAM);
   long deadline=SystemClock.elapsedRealtime()+12000;
   while(!drain.eos){require(allowed);if(SystemClock.elapsedRealtime()>deadline)throw new IOException("Encoder drain timeout");drain.available();if(!drain.eos)Thread.sleep(10);}
   if(!drain.started||drain.samples==0)throw new IOException("Empty output");mux.stop();drain.started=false;
   if(file.length()<100||file.length()>MAX_BYTES)throw new IOException("MP4 size");
   validate(file);require(allowed);success=true;
  }finally{
   if(codec!=null){if(codecStarted)try{codec.stop();}catch(Exception ignored){}try{codec.release();}catch(Exception ignored){}}
   if(mux!=null){if(drain!=null&&drain.started)try{mux.stop();}catch(Exception ignored){}try{mux.release();}catch(Exception ignored){}}
   if(!success)file.delete();
  }
 }
 private static void require(BooleanSupplier allowed)throws InterruptedIOException{if(Thread.currentThread().isInterrupted()||!allowed.getAsBoolean())throw new InterruptedIOException("Replay cancelled");}
 private static int input(MediaCodec codec,Drain drain,BooleanSupplier allowed)throws Exception{
  long deadline=SystemClock.elapsedRealtime()+12000;
  while(SystemClock.elapsedRealtime()<deadline){require(allowed);drain.available();int i=codec.dequeueInputBuffer(10000);if(i>=0)return i;}
  throw new IOException("Encoder input timeout");
 }
 private static final class Drain{
  final MediaCodec codec;final MediaMuxer mux;final File file;final MediaCodec.BufferInfo info=new MediaCodec.BufferInfo();int track=-1,samples;boolean started,eos;
  Drain(MediaCodec c,MediaMuxer m,File f){codec=c;mux=m;file=f;}
  void available()throws Exception{
   for(int i=0;i<64;i++){
    int n=codec.dequeueOutputBuffer(info,0);if(n==MediaCodec.INFO_TRY_AGAIN_LATER)return;
    if(n==MediaCodec.INFO_OUTPUT_FORMAT_CHANGED){if(started)throw new IOException("Encoder format changed");track=mux.addTrack(codec.getOutputFormat());mux.start();started=true;continue;}
    if(n<0)continue;
    try{if(info.size>0&&(info.flags&MediaCodec.BUFFER_FLAG_CODEC_CONFIG)==0){ByteBuffer b=codec.getOutputBuffer(n);if(b==null||!started)throw new IOException("Output buffer unavailable");b.position(info.offset);b.limit(info.offset+info.size);mux.writeSampleData(track,b,info);samples++;if(file.length()>MAX_BYTES)throw new IOException("MP4 size");}if((info.flags&MediaCodec.BUFFER_FLAG_END_OF_STREAM)!=0)eos=true;}
    finally{codec.releaseOutputBuffer(n,false);}
    if(eos)return;
   }
  }
 }
 private static void put(Image.Plane plane,byte[] values,int width,int height)throws IOException{
  ByteBuffer b=plane.getBuffer();int base=b.position(),row=plane.getRowStride(),pixel=plane.getPixelStride();
  if(row<1||pixel<1||base+(long)(height-1)*row+(long)(width-1)*pixel>=b.limit())throw new IOException("Encoder plane bounds");
  for(int y=0;y<height;y++)for(int x=0;x<width;x++)b.put(base+y*row+x*pixel,values[y*width+x]);
 }
 private static int clip(int v){return Math.min(255,Math.max(0,v));}
 private static byte[][] yuv(Bitmap input){
  Bitmap frame=Bitmap.createBitmap(W,H,Bitmap.Config.ARGB_8888);int[] rgb=new int[W*H];
  try{Canvas c=new Canvas(frame);c.drawColor(0xff191625);float scale=Math.min((float)W/input.getWidth(),(float)H/input.getHeight());float w=input.getWidth()*scale,h=input.getHeight()*scale;Paint paint=new Paint(Paint.FILTER_BITMAP_FLAG);c.drawBitmap(input,null,new RectF((W-w)/2,(H-h)/2,(W+w)/2,(H+h)/2),paint);frame.getPixels(rgb,0,W,0,0,W,H);}finally{frame.recycle();}
  byte[] y=new byte[W*H],u=new byte[W*H/4],v=new byte[W*H/4];
  for(int row=0;row<H;row+=2)for(int col=0;col<W;col+=2){int rr=0,gg=0,bb=0;for(int dy=0;dy<2;dy++)for(int dx=0;dx<2;dx++){int at=(row+dy)*W+col+dx,p=rgb[at],r=(p>>16)&255,g=(p>>8)&255,b=p&255;y[at]=(byte)clip(((66*r+129*g+25*b+128)>>8)+16);rr+=r;gg+=g;bb+=b;}int r=rr/4,g=gg/4,b=bb/4,i=(row/2)*(W/2)+col/2;u[i]=(byte)clip(((-38*r-74*g+112*b+128)>>8)+128);v[i]=(byte)clip(((112*r-94*g-18*b+128)>>8)+128);}
  return new byte[][]{y,u,v};
 }
 private static void validate(File f)throws IOException{
  MediaExtractor x=new MediaExtractor();try{x.setDataSource(f.getAbsolutePath());if(x.getTrackCount()!=1)throw new IOException("Unexpected tracks");MediaFormat m=x.getTrackFormat(0);if(!"video/avc".equals(m.getString(MediaFormat.KEY_MIME))||m.getInteger(MediaFormat.KEY_WIDTH)!=W||m.getInteger(MediaFormat.KEY_HEIGHT)!=H||!m.containsKey(MediaFormat.KEY_DURATION)||m.getLong(MediaFormat.KEY_DURATION)<=0)throw new IOException("Invalid output track");x.selectTrack(0);if(x.getSampleTime()<0)throw new IOException("No samples");}finally{x.release();}
 }
}
