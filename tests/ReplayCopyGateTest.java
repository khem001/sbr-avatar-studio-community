package com.sbr.avatar;
public final class ReplayCopyGateTest{
 public static void main(String[] args){
  if(!ReplayCopyGate.allowed(false,1,1,false)||ReplayCopyGate.allowed(false,1,2,false)||ReplayCopyGate.allowed(true,1,1,false)||ReplayCopyGate.allowed(false,1,1,true))throw new AssertionError();
  System.out.println("ReplayCopyGateTest passed");
 }
}
