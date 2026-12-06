package com.sbr.avatar;
import java.io.IOException;
import org.json.*;
/** Publication only from a final valid immutable draft; local user supplies rights declaration. */
final class HubPublishPolicy {
 static String name(String value)throws IOException{
  if(value==null||value.trim().isEmpty()||value.length()>80||value.codePoints().anyMatch(Character::isISOControl))throw new IOException("Invalid model name");
  return value.trim();
 }
 static String rights(String value)throws IOException{
  if(value==null||value.trim().length()<5||value.length()>1500||value.codePoints().anyMatch(Character::isISOControl))throw new IOException("Local rights declaration required");
  return value.trim();
 }
 static JSONObject inspect(String project,long revision,String mesh)throws Exception{
  MeshImportReview review=MeshImportReview.prepare("Draft",mesh);
  return new JSONObject().put("project_id",project).put("revision",revision).put("ready",true).put("normalized_sha256",review.sha256).put("mesh_version",review.version).put("layers",review.layers).put("vertices",review.vertices).put("triangles",review.triangles).put("masked",review.masked).put("parameters",review.parameters).put("texels",review.texels).put("png_bytes",review.pngBytes).put("normalized_bytes",review.fileBytes);
 }
}
