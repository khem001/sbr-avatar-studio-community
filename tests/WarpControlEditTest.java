package com.sbr.avatar;
public final class WarpControlEditTest{
 static void ok(boolean b){if(!b)throw new AssertionError();}
 public static void main(String[] args)throws Exception{
  for(int size:new int[]{3,5,7,9}){
   WarpCage old=new WarpCage(0,0,20,20,size,new double[2*size*size]);int i=size*size/2;
   WarpCage moved=WarpControlEdit.move(old,i,100,-100);ok(moved.offsets[2*i]>0&&moved.offsets[2*i+1]<0&&moved.offsets[2*i]<=20&&moved.offsets[2*i+1]>=-20);
   for(int j=0;j<old.offsets.length;j++)if(j!=2*i&&j!=2*i+1)ok(moved.offsets[j]==0);ok(old.offsets[2*i]==0);
   ok(moved.apply(10,10,0)[0]==10);
   WarpCage reset=WarpControlEdit.move(moved,i,0,0);ok(reset.offsets[2*i]==0&&reset.offsets[2*i+1]==0);
  }
  WarpCage big=new WarpCage(0,0,260,330,3,new double[18]);ok(WarpControlEdit.move(big,4,8,-5).offsets[8]==8);
  try{WarpControlEdit.move(big,9,0,0);throw new AssertionError();}catch(java.io.IOException expected){}
  System.out.println("Warp control drag bounds, slope, neutral and source preservation passed");
 }
}
