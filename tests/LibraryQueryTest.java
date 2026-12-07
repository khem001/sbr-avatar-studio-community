package com.sbr.avatar;
public final class LibraryQueryTest {
 static void ok(boolean b){if(!b)throw new AssertionError();}
 public static void main(String[] a){
  ok(LibraryQuery.includes("Cyber Witch","SBR MESH",true,LibraryQuery.ALL," WITCH "));
  ok(LibraryQuery.includes("Cyber Witch","SBR MESH",true,LibraryQuery.FAVORITES,"mesh"));
  ok(!LibraryQuery.includes("Cyber Witch","SBR MESH",false,LibraryQuery.FAVORITES,""));
  ok(!LibraryQuery.includes("Cyber Witch","SBR MESH",true,LibraryQuery.PNG,""));
  ok(LibraryQuery.includes("ตัวละคร","SVG",false,LibraryQuery.SVG,"ตัว"));
  ok(!LibraryQuery.includes("ตัวละคร","SVG",false,LibraryQuery.ALL,"missing"));
  System.out.println("LibraryQueryTest passed");
 }
}
