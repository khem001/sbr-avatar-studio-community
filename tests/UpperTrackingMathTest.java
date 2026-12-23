package com.sbr.avatar;
import java.util.Arrays;
public final class UpperTrackingMathTest{
 static void ok(boolean b){if(!b)throw new AssertionError();}
 public static void main(String[] args){
  TrackingFreshness f=new TrackingFreshness(2);ok(f.value(0,100,0)==0);
  f.observe(0,75,100);f.observe(1,.7f,200);f.observe(0,Float.NaN,500);
  ok(f.value(0,550,0)==75&&f.value(0,551,0)==0&&f.value(1,551,0)==.7f);
  f.observe(0,20,99);ok(f.value(0,100,0)==75);f.clear();ok(f.value(1,200,0)==0);
  ok(Float.isNaN(UpperTrackingMath.angle(.5f,.5f,.5f,.5f,1)));
  ok(Math.abs(UpperTrackingMath.angle(.5f,.3f,.5f,.7f,1))<.001f);
  ok(UpperTrackingMath.delta(-170,170)==20);
  float[][] wrists={{.25f,.6f},{.75f,.6f}};
  ok(Arrays.equals(UpperTrackingMath.assign(new float[][]{{.76f,.6f},{.24f,.6f}},wrists,1),new int[]{1,0}));
  int[] duplicate=UpperTrackingMath.assign(new float[][]{{.25f,.6f},{.27f,.6f}},wrists,1);ok(duplicate[0]==0&&duplicate[1]==-1);
  float[][] missing={{Float.NaN,Float.NaN},{Float.NaN,Float.NaN}};
  ok(UpperTrackingMath.assign(new float[][]{{.5f,.5f}},missing,1)[0]==-1);
  ok(UpperTrackingMath.assign(new float[][]{{.2f,.5f}},missing,1)[0]==0);
  ok(UpperTrackingMath.assign(new float[][]{{.9f,.2f}},wrists,1)[0]==-1);
  float[][] crossed={{.75f,.6f},{.25f,.6f}};
  ok(Arrays.equals(UpperTrackingMath.assign(new float[][]{{.24f,.6f},{.76f,.6f}},crossed,1,false),new int[]{1,0}));
  float[][] close={{.48f,.6f},{.52f,.6f}};
  ok(Arrays.equals(UpperTrackingMath.assign(new float[][]{{.499f,.6f},{.501f,.6f}},close,1,false),new int[]{-1,-1}));
  ok(UpperTrackingMath.assign(new float[][]{{.5f,.6f}},close,1,false)[0]==-1);
  ok(UpperTrackingMath.assign(new float[][]{{.2f,.5f}},missing,1,false)[0]==-1);
  float[][] one={{.25f,.6f},{Float.NaN,Float.NaN}};
  ok(Arrays.equals(UpperTrackingMath.assign(new float[][]{{.26f,.6f},{.8f,.6f}},one,1,true),new int[]{0,1}));
  ok(Arrays.equals(UpperTrackingMath.assign(new float[][]{{.26f,.6f},{.8f,.6f}},one,1,false),new int[]{0,-1}));
  ok(UpperTrackingMath.assign(new float[][]{{.56f,.6f}},new float[][]{{.49f,.6f},{Float.NaN,Float.NaN}},1,true)[0]==0);
  ok(Arrays.equals(UpperTrackingMath.assign(new float[][]{{.47f,.6f},{.53f,.6f}},close,1,false),new int[]{0,1}));
  float[] x=new float[21],y=new float[21];Arrays.fill(x,.5f);Arrays.fill(y,.5f);ok(Float.isNaN(UpperTrackingMath.grip(x,y,1)));
  for(int t:new int[]{8,12,16,20}){y[t-2]=.6f;y[t]=.65f;}
  ok(UpperTrackingMath.grip(x,y,1)<.01f);
  // Straight and right-angle digit, independent joints, invalid landmark.
  Arrays.fill(x,.5f);Arrays.fill(y,.5f);
  x[0]=.5f;y[0]=.7f;
  for(int digit=0;digit<5;digit++){
   int base=1+digit*4;
   for(int j=0;j<4;j++){x[base+j]=.5f;y[base+j]=.6f-j*.04f;}
  }
  float[] straight=UpperTrackingMath.fingerBends(x,y,1);
  ok(straight.length==15);for(float v:straight)ok(v<.001f);
  x[7]=.54f;y[7]=y[6];x[8]=.58f;y[8]=y[6];
  float[] bent=UpperTrackingMath.fingerBends(x,y,1);
  ok(bent[3]<.001f&&bent[4]>.8f&&bent[5]<.001f&&bent[7]<.001f);
  x[7]=Float.NaN;float[] invalid=UpperTrackingMath.fingerBends(x,y,1);
  ok(Float.isNaN(invalid[4])&&Float.isNaN(invalid[5])&&invalid[7]<.001f);
  ok(UpperTrackingMath.WRIST_OFFSET==50&&UpperTrackingMath.POSE_SIZE==52);
  ok(UpperTrackingMath.shoulderRelative(35,15)==20);
  ok(UpperTrackingMath.shoulderRelative(-170,170)==20);
  Arrays.fill(x,.5f);Arrays.fill(y,.5f);x[0]=.5f;y[0]=.5f;x[9]=.5f;y[9]=.6f;
  ok(Math.abs(UpperTrackingMath.wristBend(0,.5f,.5f,x,y,1))<.001f);
  x[9]=.45f;y[9]=.6f;
  ok(UpperTrackingMath.wristBend(0,.5f,.5f,x,y,1)==25);
  x[9]=.55f;ok(UpperTrackingMath.wristBend(0,.5f,.5f,x,y,1)==-25);
  ok(Float.isNaN(UpperTrackingMath.wristBend(0,.2f,.5f,x,y,1)));
  ok(Float.isNaN(UpperTrackingMath.wristBend(Float.NaN,.5f,.5f,x,y,1)));
  y[9]=.4f;x[9]=.5f;ok(Float.isNaN(UpperTrackingMath.wristBend(0,.5f,.5f,x,y,1)));
  UpperTrackingMath.Association reuse=new UpperTrackingMath.Association();
  float[][] two={{.24f,.6f},{.76f,.6f}};
  int[] borrowed=reuse.assign(two,2,wrists,1,true);
  ok(Arrays.equals(borrowed,new int[]{0,1}));
  ok(reuse.assign(two,1,wrists,1,true)==borrowed&&Arrays.equals(borrowed,new int[]{0,-1}));
  ok(Arrays.equals(reuse.assign(two,0,wrists,1,true),new int[]{-1,-1}));
  for(int n=0;n<1000;n++){
   int count=n%3;float[][] actual=Arrays.copyOf(two,count);
   ok(Arrays.equals(reuse.assign(two,count,wrists,1,n%2==0),UpperTrackingMath.assign(actual,wrists,1,n%2==0)));
  }
  float[] fingerWorkspace=new float[UpperTrackingMath.DIGITS_PER_HAND];
  ok(UpperTrackingMath.fingerBends(x,y,1,fingerWorkspace)==fingerWorkspace);
  ok(Arrays.equals(fingerWorkspace,UpperTrackingMath.fingerBends(x,y,1)));
  Arrays.fill(fingerWorkspace,1f);
  UpperTrackingMath.fingerBends(x,y,Float.NaN,fingerWorkspace);
  for(float v:fingerWorkspace)ok(Float.isNaN(v));
  System.out.println("Tracking freshness, geometry, wrist assignment, grip and digit bends passed");
 }
}
