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
  ok(LibraryQuery.restoreTab(3,0)==3&&LibraryQuery.restoreTab(99,0)==3);
  String hash="a".repeat(64),other="b".repeat(64);
  ok(LibraryQuery.hiddenKey("model",hash).equals("model\n"+hash));
  ok(!LibraryQuery.hiddenKey("model",hash).equals(LibraryQuery.hiddenKey("model",other)));
  ok(LibraryQuery.hiddenKey("model",null)==null&&LibraryQuery.hiddenKey("model","invalid")==null);
  ok(LibraryQuery.visibleInTab(0,false,false,false)&&!LibraryQuery.visibleInTab(0,true,false,false));
  ok(LibraryQuery.visibleInTab(0,true,false,true));
  ok(!LibraryQuery.visibleInTab(2,true,true,false)&&LibraryQuery.visibleInTab(2,false,true,false));
  ok(LibraryQuery.visibleInTab(3,true,false,false)&&!LibraryQuery.visibleInTab(3,false,true,false));
  ok(!LibraryQuery.visibleInTab(1,false,true,false));
  System.out.println("LibraryQueryTest passed");
 }
}
