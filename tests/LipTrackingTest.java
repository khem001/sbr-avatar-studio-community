package com.sbr.avatar;
public class LipTrackingTest{
 static void check(boolean c){if(!c)throw new AssertionError();}
 public static void main(String[] args){
  check(LipTracking.open(0,0,0,0,2)==0);
  check(LipTracking.open(.02f,.04f,.02f,.04f,4)==0);
  check(LipTracking.open(.01f,.01f,0,0,2)==0);
  check(LipTracking.open(.03f,.06f,0,0,2)>.08f);
  check(LipTracking.open(.08f,.08f,0,0,4)>LipTracking.open(.08f,.08f,0,0,1));
  check(LipTracking.open(1,1,0,0,4)==1);
  check(LipTracking.open(Float.NaN,Float.NaN,0,0,2)==0);
  System.out.println("Lip tracking mapping tests passed");
 }
}
