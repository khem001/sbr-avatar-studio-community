package com.sbr.avatar;
public final class ImportedMaskTest {
 static void ok(boolean b){if(!b)throw new AssertionError();}
 public static void main(String[] args)throws Exception{
  byte[] a=new byte[4];int[] row={0xff000000,0xff808080,0xffffffff};
  ImageMaskEngine.importMaskRow(row,a,1,3,false);
  ok((a[1]&255)==0&&(a[2]&255)==128&&(a[3]&255)==255);
  ImageMaskEngine.importMaskRow(new int[]{0x00000000,0x80445566,0xffffffff},a,0,3,true);
  ok((a[0]&255)==0&&(a[1]&255)==128&&(a[2]&255)==255);
  for(int invalid:new int[]{0x80ffffff,0xff123456}){
   boolean rejected=false;try{ImageMaskEngine.importMaskRow(new int[]{invalid},a,0,1,false);}catch(java.io.IOException expected){rejected=true;}ok(rejected);
  }
  boolean rejected=false;try{ImageMaskEngine.importMaskRow(row,a,3,3,false);}catch(java.io.IOException expected){rejected=true;}ok(rejected);
  int[] rendered=new int[3];ImageMaskEngine.maskRow(rendered,a,0,3);byte[] round=new byte[3];
  ImageMaskEngine.importMaskRow(rendered,round,0,3,false);
  ok(round[0]==a[0]&&round[1]==a[1]&&round[2]==a[2]);
  System.out.println("Imported grayscale/alpha mask checks passed");
 }
}
