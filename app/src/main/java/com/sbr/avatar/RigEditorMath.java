package com.sbr.avatar;
final class RigEditorMath{
 static float clamp(float v,float lo,float hi){return Math.max(lo,Math.min(hi,v));}
 static float[] vertex(int grid,int index,float x,float y,float w,float h,float[] offsets){
  if(grid<2||grid>12||index<0||index>=(grid+1)*(grid+1))throw new IllegalArgumentException("vertex");
  return new float[]{x+(index%(grid+1))*w/grid+offsets[2*index],y+(index/(grid+1))*h/grid+offsets[2*index+1]};
 }
 static int nearest(float[] vertices,float x,float y,float radius){
  float best=radius*radius;int index=-1;for(int i=0;i<vertices.length;i+=2){float dx=vertices[i]-x,dy=vertices[i+1]-y,d=dx*dx+dy*dy;if(d<=best){best=d;index=i/2;}}return index;
 }
 static float[] move(float oldX,float oldY,float dx,float dy){return new float[]{clamp(oldX+dx,-40,40),clamp(oldY+dy,-40,40)};}
}
