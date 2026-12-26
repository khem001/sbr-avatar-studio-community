package com.sbr.avatar;
import java.util.*;
/** Retained real revisions only. No inferred intermediate frames. */
final class ReplayTimeline {
 static final int LIMIT=24,FPS=15,HOLD=15,WIDTH=480,HEIGHT=640;
 static long[] retained(long[] values){
  TreeSet<Long> ids=new TreeSet<>();for(long v:values)if(v>0)ids.add(v);
  while(ids.size()>LIMIT)ids.pollFirst();long[] result=new long[ids.size()];int i=0;for(long v:ids)result[i++]=v;return result;
 }
 /** Only captured image revisions are eligible; draft metadata alone is not a frame. */
 static long[] savedImages(List<Long> visuals){
  long[] values=new long[visuals.size()];for(int i=0;i<values.length;i++)values[i]=visuals.get(i);
  return retained(values);
 }
 static long pts(int frame){if(frame<0||frame>LIMIT*HOLD)throw new IllegalArgumentException("Frame count");return frame*1000000L/FPS;}
}
