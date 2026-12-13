package com.sbr.avatar;
import java.io.*;
/** Landmark candidates from one detected face. Never fabricates body or hair roles. */
final class FaceHintMath {
 static final int[] IDS={33,133,159,145,263,362,386,374,78,308,13,14,1,10,152,234,454};
 static final String[] NAMES={"eye33_outer","eye33_inner","eye33_upper","eye33_lower","eye263_outer","eye263_inner","eye263_upper","eye263_lower","mouth_corner78","mouth_corner308","lip_upper","lip_lower","nose","forehead","chin","face234","face454"};
 static void validate(float[] xy,int w,int h)throws IOException{
  ImageMaskEngine.count(w,h);if(xy==null||xy.length!=IDS.length*2)throw new IOException("Face landmark count");
  for(int i=0;i<xy.length;i+=2)if(!Float.isFinite(xy[i])||!Float.isFinite(xy[i+1])||xy[i]<0||xy[i]>=w||xy[i+1]<0||xy[i+1]>=h)throw new IOException("Face landmark outside image");
  double eyeA=distance(xy,0,1),eyeB=distance(xy,4,5),span=distance(xy,0,4),mouth=distance(xy,8,9),face=distance(xy,13,14);
  if(eyeA<2||eyeB<2||span<12||mouth<3||face<12||span>face*2||mouth>span*1.5||Math.min(eyeA,eyeB)<span*.04)throw new IOException("Face geometry ambiguous");
 }
 static double distance(float[] xy,int a,int b){return Math.hypot(xy[a*2]-xy[b*2],xy[a*2+1]-xy[b*2+1]);}
 static float[] center(float[] xy,int a,int b){return new float[]{(xy[a*2]+xy[b*2])*.5f,(xy[a*2+1]+xy[b*2+1])*.5f};}
}
