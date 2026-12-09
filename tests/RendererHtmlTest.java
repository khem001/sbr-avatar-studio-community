package com.sbr.avatar;
public final class RendererHtmlTest {
 private static void check(boolean yes){if(!yes)throw new AssertionError();}
 private static void reject(String template){try{RendererHtml.mesh(template,"code","null");}catch(IllegalArgumentException expected){return;}throw new AssertionError("accepted malformed template");}
 public static void main(String[] args){
  String template="<script src=\"mesh.js\"></script><script>mount(/*MODEL*/null)</script>";
  String script="const marker='/*MODEL*/null';";
  check(RendererHtml.mesh(template,script,"{\"layers\":[]}").equals("<script>"+script+"</script><script>mount({\"layers\":[]})</script>"));
  check(RendererHtml.mesh(template,"code","null").endsWith("mount(null)</script>"));
  reject("");reject(template+template);reject(template.replace("/*MODEL*/null","null"));
  check(RendererHtml.splitMesh("img-src data:;"+template,"code","null").contains("img-src data: https://sbr.invalid/__sbr_texture/;"));
  check(!RendererHtml.mesh("img-src data:;"+template,"code","null").contains("sbr.invalid"));
  System.out.println("RendererHtmlTest passed");
 }
}
