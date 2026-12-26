package com.sbr.avatar;
import java.util.*;
/** Pure library filtering; no fabricated states or dates. */
final class LibraryQuery {
 static final int ALL=0,MESH=1,PNG=2,SVG=3,FAVORITES=4,PAGE=24;
 // Migrate only the old duplicate Favorites spinner, preserving the Projects tab.
 static int restoreTab(int tab,int oldFilter){return tab==0&&oldFilter==1?2:Math.max(0,Math.min(3,tab));}
 // Hidden is a local catalog preference, not an engine or publication state.
 static String hiddenKey(String id,String hash){return id==null||id.isEmpty()||hash==null||!hash.matches("[a-f0-9]{64}")?null:id+"\n"+hash;}
 static boolean visibleInTab(int tab,boolean hidden,boolean favorite,boolean selected){
  if(tab==3)return hidden;
  if(tab==1)return false;
  return (!hidden||selected)&&(tab!=2||favorite);
 }
 static int pageCount(int n){return n<=0?1:1+(n-1)/PAGE;}
 static int page(int requested,int n){return Math.max(0,Math.min(requested,pageCount(n)-1));}
 static boolean includes(String label,String format,boolean favorite,int filter,String query){
  if(filter==MESH&&!"SBR MESH".equals(format)&&!"SBR V2".equals(format)&&!"IKI".equals(format)||filter==PNG&&!"PNGTUBER".equals(format)||filter==SVG&&!"SVG".equals(format)||filter==FAVORITES&&!favorite)return false;
  String q=query==null?"":query.trim().toLowerCase(Locale.ROOT);
  return (label+" "+format).toLowerCase(Locale.ROOT).contains(q);
 }
}
