package com.sbr.avatar;
import android.content.Context;
import android.content.SharedPreferences;
final class ModelDisplay {
 static final String[] FRAMES={"full","waist","bust","face"};
 static final String[] FRAME_LABELS={"เต็มตัว / ภาพต้นฉบับ","ครึ่งตัว","ช่วงอก","ใบหน้า"};
 static final int[] FPS={30,60,90,120,144};
 static final String[] FPS_LABELS={"30 FPS","60 FPS","90 FPS","120 FPS","144 FPS (ทดลอง)"};
 static final float[] DPR={1f,1.5f,3f,4f};
 static final String[] QUALITY={"ประหยัด","สมดุล","คมชัดตามจอ","Ultra · ทดลอง"};
 static String key(String id,boolean overlay){return "display:"+id+":"+(overlay?"overlay:":"preview:");}
 static int get(Context c,String key,int d,int min,int max){return Math.max(min,Math.min(max,c.getSharedPreferences("avatar",0).getInt(key,d)));}
 static int fps(Context c,String id,boolean overlay){return FPS[get(c,key(id,overlay)+"fps",1,0,FPS.length-1)];}
 static void apply(Context c,android.webkit.WebView view,String id,boolean overlay){
  if(view==null)return;String k=key(id,overlay);int f=get(c,k+"frame",overlay?1:0,0,3);
  view.evaluateJavascript("if(window.sbrSetView)window.sbrSetView("+get(c,k+"zoom",100,50,350)+","+get(c,k+"x",0,-100,100)+","+get(c,k+"y",0,-100,100)+",'"+FRAMES[f]+"');",null);
 }
 static void copyToOverlay(Context c,String id){String from=key(id,false),to=key(id,true);SharedPreferences p=c.getSharedPreferences("avatar",0);
  p.edit().putInt(to+"frame",p.getInt(from+"frame",0)).putInt(to+"zoom",p.getInt(from+"zoom",100)).putInt(to+"x",p.getInt(from+"x",0)).putInt(to+"y",p.getInt(from+"y",0)).apply();
 }
 static String query(Context c,String id,boolean overlay,boolean physics){
  String k=key(id,overlay);SharedPreferences p=c.getSharedPreferences("avatar",0);
  return "&frame="+FRAMES[get(c,k+"frame",overlay?1:0,0,3)]+"&zoom="+get(c,k+"zoom",100,50,350)+"&x="+get(c,k+"x",0,-100,100)+"&y="+get(c,k+"y",0,-100,100)+"&fps="+fps(c,id,overlay)+"&dpr="+DPR[get(c,k+"dpr",2,0,3)]+"&arms="+(p.getBoolean(k+"arms",false)?"1":"0")+"&physics="+(physics?"1":"0");
 }
}
