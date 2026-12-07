package com.sbr.avatar;
public final class ProjectSelectionTest{
 public static void main(String[] args){
  if(!ProjectSelection.valid("12345678-1234-1234-1234-123456789abc"))throw new AssertionError();
  for(String s:new String[]{null,"","../../draft","12345678-1234-1234-1234-123456789ABC","12345678-1234-1234-1234-123456789abc/../"})if(ProjectSelection.valid(s))throw new AssertionError("invalid navigation key");
  System.out.println("ProjectSelectionTest passed");
 }
}
