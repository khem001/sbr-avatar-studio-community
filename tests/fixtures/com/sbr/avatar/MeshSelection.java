package com.sbr.avatar;
import java.io.IOException;
import java.util.*;
/** Editor-only selection weights. No new model fields or runtime work. */
final class MeshSelection {
 static int[] lasso(float[] positions,float[] polygon)throws IOException{
  if(positions==null||positions.length<6||positions.length>338||(positions.length&1)!=0||polygon==null||polygon.length<6||polygon.length>512||(polygon.length&1)!=0)throw new IOException("Lasso bounds");
  for(float v:positions)if(!Float.isFinite(v))throw new IOException("Invalid vertex");
  for(float v:polygon)if(!Float.isFinite(v)||Math.abs(v)>2048)throw new IOException("Invalid polygon");
  int[] selected=new int[positions.length/2];int n=0;
  for(int i=0;i<positions.length;i+=2){double x=positions[i],y=positions[i+1];boolean inside=false;
   for(int a=0,b=polygon.length-2;a<polygon.length;b=a,a+=2){
    double ax=polygon[a],ay=polygon[a+1],bx=polygon[b],by=polygon[b+1],cross=(bx-ax)*(y-ay)-(by-ay)*(x-ax);
    if(Math.abs(cross)<1e-5&&x>=Math.min(ax,bx)-1e-5&&x<=Math.max(ax,bx)+1e-5&&y>=Math.min(ay,by)-1e-5&&y<=Math.max(ay,by)+1e-5){inside=true;break;}
    if((ay>y)!=(by>y)&&x<(bx-ax)*(y-ay)/(by-ay)+ax)inside=!inside;
   }if(inside)selected[n++]=i/2;
  }
  return Arrays.copyOf(selected,n);
 }
 static float[] weights(float[] positions,int[] seeds,float radius)throws IOException{
  if(positions==null||positions.length<6||positions.length>338||(positions.length&1)!=0||seeds==null||seeds.length<1||seeds.length>positions.length/2||!Float.isFinite(radius)||radius<0||radius>150)throw new IOException("Selection bounds");
  int n=positions.length/2;float[] weights=new float[n];boolean[] seen=new boolean[n];
  for(float v:positions)if(!Float.isFinite(v))throw new IOException("Invalid vertex");
  for(int seed:seeds){if(seed<0||seed>=n||seen[seed])throw new IOException("Invalid or duplicate selection");seen[seed]=true;weights[seed]=1;}
  if(radius==0)return weights;
  for(int i=0;i<n;i++){if(seen[i])continue;double distance=Double.POSITIVE_INFINITY;for(int seed:seeds)distance=Math.min(distance,Math.hypot(positions[2*i]-positions[2*seed],positions[2*i+1]-positions[2*seed+1]));double t=Math.max(0,1-distance/radius);weights[i]=(float)(t*t*(3-2*t));}
  return weights;
 }
 static float[] translate(float[] original,float[] weights,float dx,float dy)throws IOException{
  if(original==null||weights==null||original.length!=2*weights.length||!Float.isFinite(dx)||!Float.isFinite(dy)||Math.abs(dx)>1000||Math.abs(dy)>1000)throw new IOException("Translation bounds");
  float[] next=original.clone();
  for(int i=0;i<weights.length;i++){float w=weights[i],x=original[2*i],y=original[2*i+1];if(!Float.isFinite(w)||w<0||w>1||!Float.isFinite(x)||!Float.isFinite(y)||Math.abs(x)>40||Math.abs(y)>40)throw new IOException("Offset bounds");next[2*i]=RigEditorMath.clamp(x+dx*w,-40,40);next[2*i+1]=RigEditorMath.clamp(y+dy*w,-40,40);}
  return next;
 }
}
