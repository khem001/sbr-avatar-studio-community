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
  String web="https://example.org/path?q=test#part";
  check(web.equals(PresentationSource.web(web)));
  check(web.equals(PresentationSource.web(" "+web+" ")));
  check("https://example.org:8443/".equals(PresentationSource.web("https://example.org:8443/")));
  check(PresentationSource.navigation(true,web,"https://www.example.net/next"));
  check(PresentationSource.navigation(false,a,a+"?page=3"));
  check(!PresentationSource.navigation(false,a,web));
  for(String bad:new String[]{"http://example.org","https://","https:///file","https://user:password@example.org/","https://example.org@evil.test/","https://example.org:0/","https://example.org:65536/","https://example.org:/","https://example%2eorg/","file:///a","content://a/b","intent://example.org","javascript:alert(1)","data:text/html,hello","https://example.org/a\\b","https://example.org/a\nmalformed","//example.org"}){
   check(PresentationSource.web(bad)==null);check(!PresentationSource.navigation(true,web,bad));
  }
  check(PresentationSource.web(null)==null&&PresentationSource.web("https://example.org/"+"a".repeat(4096))==null);
  System.out.println("Presentation Canva and explicit HTTPS Browser navigation checks passed");
 }
}
