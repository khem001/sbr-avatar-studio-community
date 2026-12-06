package com.sbr.avatar;
public class FacePoseMathTest {
 static void check(boolean b){if(!b)throw new AssertionError();}
 static void near(float a,float b){check(Math.abs(a-b)<.001f);}
 static float[] sample(double degrees,double scale,double along,double down){
  double a=Math.toRadians(degrees),c=Math.cos(a),s=Math.sin(a),x=320,y=240;
  float[] out=new float[3];
  check(FacePoseMath.estimate((float)(x-scale*c/2),(float)(y-scale*s/2),(float)(x+scale*c/2),(float)(y+scale*s/2),(float)(x+scale*(along*c-down*s)),(float)(y+scale*(along*s+down*c)),out));return out;
 }
 public static void main(String[] args){
  float[] neutral=sample(0,100,0,.37);near(neutral[0],0);near(neutral[1],0);
  for(int angle=-25;angle<=25;angle+=5){float[] p=sample(angle,150,0,.37);near(p[0],0);near(p[1],0);near(p[2],angle);}
  float[] baseline=sample(0,80,.12,.48);
  for(int angle=-25;angle<=25;angle+=5){float[] p=sample(angle,160,.12,.48);near(p[0],baseline[0]);near(p[1],baseline[1]);}
  check(!FacePoseMath.estimate(1,1,2,2,3,3,new float[3]));
  check(!FacePoseMath.estimate(Float.NaN,1,100,2,30,3,new float[3]));
  near(FacePoseMath.finiteClamp(Float.NaN,-1,1),0);
  System.out.println("Roll-compensated 2D head pose: rotation, scale and invalid geometry passed");
 }
}
