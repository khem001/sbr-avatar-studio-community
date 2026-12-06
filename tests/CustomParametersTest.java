package com.sbr.avatar;
import java.io.IOException;
import java.util.*;
public final class CustomParametersTest{
 static void ok(boolean b){if(!b)throw new AssertionError();}
 interface Run{void run()throws Exception;}
 static void reject(Run r)throws Exception{try{r.run();}catch(IOException expected){return;}throw new AssertionError("Invalid parameter accepted");}
 public static void main(String[] args)throws Exception{
  CustomParameters.Definition d=new CustomParameters.Definition("cp_Hair","roll",-.5);
  ok(d.value(1)==-.5&&d.value(0)==0&&d.value(-1)==.5);
  ok(new CustomParameters.Definition("cp_Manual","",1).value(1)==0);
  List<CustomParameters.Definition> list=new ArrayList<>();for(int i=0;i<147;i++)list.add(new CustomParameters.Definition("cp_P"+i,"jaw",1));
  ok(CustomParameters.validate(list).size()==160);list.add(d);reject(()->CustomParameters.validate(list));
  reject(()->CustomParameters.validate(Arrays.asList(d,d)));reject(()->new CustomParameters.Definition("jaw","roll",1));
  reject(()->new CustomParameters.Definition("cp_Test","cp_Hair",1));reject(()->new CustomParameters.Definition("cp_Test","roll",Double.NaN));
  System.out.println("Custom parameter count, IDs, source, gain and duplicate checks passed");
 }
}
