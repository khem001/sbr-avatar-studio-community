package com.sbr.avatar;
/** Embedded renderer page assembly. Caller must validate model JSON first. */
final class RendererHtml {
 private RendererHtml(){}
 static String mesh(String template,String script,String validatedModel){
  if(template==null||script==null||validatedModel==null)throw new IllegalArgumentException("Renderer inputs required");
  String token="<script src=\"mesh.js\"></script>",model="/*MODEL*/null";
  if(!once(template,token)||!once(template,model))throw new IllegalArgumentException("Renderer template mismatch");
  // Substitute the template model first; never search or rewrite the inserted script.
  return template.replace(model,validatedModel).replace(token,"<script>"+script+"</script>");
 }
 /** Opt-in internal image path; legacy page retains data-only CSP. */
 static String splitMesh(String template,String script,String model){
  String policy="img-src data:;";
  if(!once(template,policy))throw new IllegalArgumentException("Renderer CSP mismatch");
  return mesh(template.replace(policy,"img-src data: https://sbr.invalid/__sbr_texture/;"),script,model);
 }
 private static boolean once(String source,String token){int i=source.indexOf(token);return i>=0&&source.indexOf(token,i+token.length())<0;}
}
