package com.sbr.avatar;
import java.io.*;
public final class LayerSourceIdentityTest {
 public static void main(String[] args)throws Exception{
  int[] data={0xff123456,0x80001122,0,0xff998877};
  LayerSourceIdentity.RowReader r=(y,row)->System.arraycopy(data,y*2,row,0,2);
  String a=LayerSourceIdentity.pixels(2,2,r,()->false),b=LayerSourceIdentity.pixels(2,2,r,()->false);
  if(!a.equals(b)||!a.matches("[a-f0-9]{64}"))throw new AssertionError();
  data[2]=1;if(a.equals(LayerSourceIdentity.pixels(2,2,r,()->false)))throw new AssertionError("changed pixels");
  byte[] mask={1,2,3,4};String m=LayerSourceIdentity.mask(2,2,mask,()->false);mask[3]=5;
  if(m.equals(LayerSourceIdentity.mask(2,2,mask,()->false))||LayerSourceIdentity.mask(2,2,null,()->false)!=null)throw new AssertionError("mask identity");
  try{LayerSourceIdentity.pixels(2,2,r,()->true);throw new AssertionError("cancel");}catch(InterruptedIOException expected){}
  System.out.println("Layer source and background identity passed");
 }
}