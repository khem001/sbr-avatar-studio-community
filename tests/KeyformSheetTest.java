package com.sbr.avatar;
import java.util.*;
import org.json.*;
public final class KeyformSheetTest{
 static void ok(boolean b){if(!b)throw new AssertionError();}
 public static void main(String[] args)throws Exception{
  JSONObject l=new JSONObject().put("grid",2);
  float[] end=new float[18];Arrays.fill(end,10);RigKeyforms.writeOffsets(l,"yaw",1,end);
  KeyformSheet.insert(l,"yaw",.5);ok(RigKeyforms.readOffsets(l,"yaw",.5)[0]==5);
  ok(Arrays.asList(KeyformSheet.choices(l,"yaw")).contains("0.5"));
  ok(!Arrays.asList(KeyformSheet.choices(l,"jaw")).contains("-1.0"));
  KeyformSheet.insert(l,"yaw",-.5);ok(RigKeyforms.readOffsets(l,"yaw",-.5)[0]==0);
  KeyformSheet.insert(l,"yaw",-1);ok(KeyformSheet.keys(l,"yaw").length()==5);
  try{KeyformSheet.insert(l,"yaw",.25);throw new AssertionError();}catch(java.io.IOException expected){}
  try{KeyformSheet.insert(l,"jaw",-1);throw new AssertionError();}catch(java.io.IOException expected){}
  try{KeyformSheet.insert(l,"jaw",0);throw new AssertionError();}catch(java.io.IOException expected){}
  KeyformSheet.insert(l,"jaw",.5);ok(KeyformSheet.keys(l,"jaw").length()==2);
  System.out.println("Keyform sheet interpolation, choices, neutral and limits passed");
 }
}
