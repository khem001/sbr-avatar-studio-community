package com.sbr.avatar;
import java.io.*;
public class MeshRevisionTest{
 static void check(boolean b){if(!b)throw new AssertionError();}
 public static void main(String[] args)throws Exception{
  String a=MeshRevision.hash("abc"),b=MeshRevision.hash("abd");
  check(a.equals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad"));
  check(MeshRevision.identical(3,a,3,a));check(!MeshRevision.identical(3,a,3,b));check(!MeshRevision.identical(4,a,3,a));check(!MeshRevision.identical(3,"x",3,"x"));
  check(a.equals(MeshRevision.hash(new ByteArrayInputStream(new byte[]{97,98,99}))));
  try{MeshRevision.hash(new ByteArrayInputStream(new byte[MeshRevision.MAX_BYTES+1]));throw new AssertionError();}catch(IOException expected){}
  System.out.println("Local mesh revision content identity and bounded read passed");
 }
}
