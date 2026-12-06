package com.sbr.avatar;

/** Fixed numeric renderer telemetry; no model name, pose, path or arbitrary string. */
final class RendererMetrics {
 static final String[] KEYS={"mesh_version","layers","authored_vertices","runtime_vertices","source_texels","allocated_texels","textures","atlas_pages","masked_layers","reduced_layers","mesh_pressure","texture_binds","draw_samples","draw_cpu_mean_us","draw_cpu_p95_us","atlas_fallback"};
 private static final int[] MAX={14,320,10816,10816,8000000,8000000,320,320,320,320,2,640,360,10000000,10000000,1};
 static final String[] WINDOW_KEYS={"window_ms","window_drawn_frames","window_draw_calls","window_geometry_computations","window_geometry_hits","window_position_uploads","window_position_bytes","window_draw_cpu_max_us","position_buffer_bytes"};
 static long[] parseRuntime(String raw){
  if(raw==null||raw.length()>768||!raw.matches("\\[\\s*[0-9]+(?:\\s*,\\s*[0-9]+){24}\\s*\\]"))return null;
  String[] parts=raw.substring(1,raw.length()-1).split(",");
  int[] base=parse("["+String.join(",",java.util.Arrays.copyOf(parts,KEYS.length))+"]");if(base==null)return null;
  long[] out=new long[KEYS.length+WINDOW_KEYS.length];for(int i=0;i<base.length;i++)out[i]=base[i];
  try{for(int i=base.length;i<out.length;i++)out[i]=Long.parseLong(parts[i].trim());}catch(NumberFormatException e){return null;}
  long ms=out[16],frames=out[17],draw=out[18],computes=out[19],hits=out[20],uploads=out[21],bytes=out[22],max=out[23],buffer=out[24];
  if(ms>86400000L||frames>13000000L||draw>frames*640L||computes>draw||hits!=draw-computes||uploads>draw||bytes>uploads*1352L||bytes<uploads*24L||max>10000000||buffer<24||buffer>86528||buffer%8!=0||base[12]>frames||(frames==0&&max!=0))return null;
  return out;
 }
 static int[] parse(String raw){
  if(raw==null||raw.length()>512||!raw.matches("\\[\\s*[0-9]+(?:\\s*,\\s*[0-9]+){15}\\s*\\]"))return null;
  String[] a=raw.substring(1,raw.length()-1).split(",");int[] v=new int[KEYS.length];
  try{for(int i=0;i<v.length;i++){v[i]=Integer.parseInt(a[i].trim());if(v[i]<0||v[i]>MAX[i])return null;}}
  catch(NumberFormatException e){return null;}
  if(v[1]<1||v[2]<v[3]||v[3]<v[1]*(v[0]>=4?3:9)||v[4]<1||v[5]<v[4]||v[6]<1||v[6]>v[1]||v[7]>v[6]||v[8]>v[1]||v[9]>v[1]||v[11]>v[1]+v[8]||(v[12]==0&&(v[13]!=0||v[14]!=0)))return null;
  if(v[0]>0&&(v[1]>(v[0]==14?320:v[0]==13?262:v[0]==12?198:v[0]>=5?128:v[0]>=3?64:24)||(v[0]>=3&&v[2]>8192)))return null;
  return v;
 }
}
