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
  ok(LibraryQuery.restoreTab(0,1)==2&&LibraryQuery.restoreTab(0,0)==0);
  ok(LibraryQuery.restoreTab(1,1)==1&&LibraryQuery.restoreTab(2,0)==2);
  ok(LibraryQuery.pageCount(0)==1&&LibraryQuery.pageCount(24)==1&&LibraryQuery.pageCount(25)==2);
  ok(LibraryQuery.pageCount(100)==5&&LibraryQuery.page(99,100)==4&&LibraryQuery.page(-1,100)==0);
  System.out.println("LibraryQueryTest passed");
 }
}
