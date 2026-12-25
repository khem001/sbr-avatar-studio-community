package com.sbr.avatar;
public final class PresentationSourceTest {
 static void check(boolean v){if(!v)throw new AssertionError();}
 public static void main(String[] args){
  String a="https://www.canva.com/design/DA-test/view",b="https://www.canva.com/design/DA-test/abc_123/view";
  check(PresentationSource.open(a).equals(a+"?embed"));
  check(PresentationSource.open(b+"?embed").equals(b+"?embed"));
  check(PresentationSource.open(b+"?page=2#page").equals(b+"?page=2&embed#page"));
  check(PresentationSource.open(b+"?embed=true").equals(b+"?embed=true"));
  check(PresentationSource.open(" "+a+" ").equals(a+"?embed"));
  check(PresentationSource.sameView(a,a+"?page=3"));
  check(!PresentationSource.sameView(a,b));check(!PresentationSource.sameView(a,a.replace("DA-test","DA-other")));
  for(String bad:new String[]{"http://www.canva.com/design/a/view","https://www.canva.com.evil.test/design/a/view","https://www.canva.com@evil.test/design/a/view","https://evil@www.canva.com/design/a/view","https://www.canva.com:443/design/a/view","https://www.canva.com/design/a/edit","https://www.canva.com/design/a/%76iew","https://www.canva.com/design/a/../view","https://www.canva.com/design/a/view/","https://www.canva.com/login","file:///design/a/view","javascript:alert(1)","content://www.canva.com/design/a/view","https://www.canva.com/design/a/view\nmalformed"}){
   check(PresentationSource.open(bad)==null);check(!PresentationSource.sameView(a,bad));
  }
  check(PresentationSource.open(null)==null);check(!PresentationSource.sameView(null,a));
  System.out.println("Presentation Canva view source and navigation checks passed");
 }
}
