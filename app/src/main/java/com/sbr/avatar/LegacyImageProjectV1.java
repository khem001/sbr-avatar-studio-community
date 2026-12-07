package com.sbr.avatar;
import java.io.IOException;
/** Data-only compatibility for saved image project v1 prompt metadata. No model runtime. */
final class LegacyImageProjectV1 {
 static final int MAX_PROMPTS=32;
 private LegacyImageProjectV1(){}
 static void validatePrompts(float[] xy,float[] labels,int w,int h,int mode)throws IOException{
  if(xy==null||labels==null||labels.length>MAX_PROMPTS||xy.length!=labels.length*2||mode<0||mode>2)throw new IOException("Invalid legacy prompt metadata");
  for(int i=0;i<labels.length;i++){float x=xy[2*i],y=xy[2*i+1],tag=labels[i];if(!Float.isFinite(x)||!Float.isFinite(y)||x<0||x>=w||y<0||y>=h||(tag!=0&&tag!=1))throw new IOException("Invalid legacy prompt");}
 }
}
