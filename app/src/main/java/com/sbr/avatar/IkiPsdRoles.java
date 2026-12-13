package com.sbr.avatar;
import java.io.IOException;
import java.util.*;
/** Semantic names only. Never guesses an unknown layer or silently drops pixels. */
final class IkiPsdRoles {
 static final Set<String> REQUIRED=Set.of("face","eye_L","eye_R");
 private static final Set<String> CANONICAL=Set.of("face","nose","mouth","mouth_open","mouth_inner","mouth_tongue","mouth_teeth","lip_lower","lip_upper","body","hair_back","hair_front","hair_side_L","hair_side_R","arm_L","arm_R","forearm_pose_L","forearm_pose_R","eye_L","eye_R","iris_L","iris_R","pupil_L","pupil_R","highlight_L","highlight_R","lash_L","lash_R","lash_lower_L","lash_lower_R","brow_L","brow_R","blush_L","blush_R");
 static String role(String raw)throws IOException{
  String n=raw.trim().toLowerCase(Locale.ROOT).replaceAll("[-_\\s]+","_");
  if(n.equals("background")||n.equals("bg"))return null;
  String canonical=n.replaceFirst("_l$","_L").replaceFirst("_r$","_R");
  if(CANONICAL.contains(canonical)||canonical.matches("extra_(body|ear|head|face)_[A-Za-z0-9_]{1,50}"))return canonical;
  switch(n){
   case "hairf":case "front_hair":case "hairfront":return "hair_front";
   case "hairb":case "back_hair":case "hairback":return "hair_back";
   case "eyel":return "eye_L";case "eyer":return "eye_R";
   case "irisl":return "iris_L";case "irisr":return "iris_R";
   case "browl":return "brow_L";case "browr":return "brow_R";
   case "skin":return "body";
   case "neck":case "topwear":case "bottomwear":case "legwear":case "footwear":case "neckwear":case "handwear":case "handwear_l":case "handwear_r":case "arm":case "arms":case "leg":case "legs":return "extra_body_"+canonical;
   case "ears":case "earl":case "earr":case "ears_l":case "ears_r":return "extra_ear_"+canonical;
   case "beard":return "extra_face_beard";
   case "headwear":case "earwear":case "earwear_l":case "earwear_r":case "eyewear":return "extra_head_"+canonical;
  }
  if(n.matches("(eyewhite|eye_white|irides|eyelash|eyebrow)_[lr]")){
   String key=n.substring(0,n.length()-2),side=n.substring(n.length()-1).toUpperCase(Locale.ROOT);
   String target=key.equals("irides")?"iris":key.equals("eyelash")?"lash":key.equals("eyebrow")?"brow":"eye";
   return target+"_"+side;
  }
  throw new IOException("PSD role requires manual preparation: "+raw);
 }
 static void require(Set<String> roles)throws IOException{
  if(!roles.containsAll(REQUIRED))throw new IOException("PSD requires face and two eyes");
  Set<String> lips=Set.of("mouth_inner","lip_lower","lip_upper");
  boolean partial=lips.stream().anyMatch(roles::contains);
  if(partial){
   if(!roles.containsAll(lips)||roles.contains("mouth")||roles.contains("mouth_open"))throw new IOException("Incomplete or mixed lip set");
  }else if(!roles.contains("mouth")||roles.contains("mouth_tongue")||roles.contains("mouth_teeth"))throw new IOException("Mouth or complete lip set required");
 }
}
