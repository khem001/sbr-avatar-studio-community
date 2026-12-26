package com.sbr.avatar;
public final class StudioLayoutTest{
 static void ok(boolean v){if(!v)throw new AssertionError();}
 public static void main(String[] args){
  ok(StudioLayout.rail(1024,600)&&!StudioLayout.rail(600,1024)&&!StudioLayout.rail(839,500)&&!StudioLayout.rail(1000,359));
  ok(StudioLayout.available(1024,600,false)==824&&StudioLayout.available(1024,600,true)==924);
  ok(StudioLayout.available(400,800,false)==368);
  ok(StudioLayout.split(824)&&!StudioLayout.split(640));
  ok(!StudioLayout.voiceSplit(360)&&!StudioLayout.voiceSplit(715)&&StudioLayout.voiceSplit(716)&&StudioLayout.voiceSplit(1024));
  ok(StudioLayout.columns(368)==1&&StudioLayout.columns(824)==2&&StudioLayout.columns(924)==3);
  ok(StudioLayout.previewHeight(600,true)==410&&StudioLayout.previewHeight(1000,true)==480&&StudioLayout.previewHeight(400,false)==230);
  ok(StudioLayout.threePane(1200,800)&&!StudioLayout.threePane(1024,600)&&!StudioLayout.threePane(1200,400));
  ok(StudioLayout.layerWidth(1080)==216&&StudioLayout.layerWidth(1600)==240&&StudioLayout.imageInspectorWidth(840)==319&&StudioLayout.imageInspectorWidth(1600)==420);
  ok(!StudioLayout.creatorSplit(360,800)&&!StudioLayout.creatorSplit(899,600)&&!StudioLayout.creatorSplit(1024,359));
  ok(StudioLayout.creatorSplit(900,360)&&StudioLayout.creatorSplit(1024,600)&&StudioLayout.creatorSplit(1280,800));
  ok(StudioLayout.creatorInspectorWidth(900)==225&&StudioLayout.creatorInspectorWidth(1024)==256&&StudioLayout.creatorInspectorWidth(1600)==260);
  for(int width:new int[]{900,1024,1280,1600})ok(width-StudioLayout.layerWidth(width)-StudioLayout.creatorInspectorWidth(width)-28>=400);
  ok(StudioLayout.tab(4)==StudioLayout.HOME&&StudioLayout.tab(99)==StudioLayout.HOME&&StudioLayout.tab(-1)==0);
  ok(StudioLayout.activeNav(4,false)==10&&StudioLayout.activeNav(0,false)==0&&StudioLayout.activeNav(0,true)==7&&StudioLayout.activeNav(1,false)==1&&StudioLayout.activeNav(3,false)==2&&StudioLayout.activeNav(2,false)==3);
  ok(StudioLayout.NAV_COUNT==7);
  for(int w:new int[]{320,360,400,600,839}){
   int item=StudioLayout.mobileNavWidth(w),total=item*StudioLayout.NAV_COUNT+16+4*StudioLayout.NAV_COUNT;
   ok(item>=56);
   if(w>=56*StudioLayout.NAV_COUNT+16+4*StudioLayout.NAV_COUNT)ok(total<=w&&total+StudioLayout.NAV_COUNT>w);
   else ok(total>w); // compact phone uses the existing horizontal scroll host
  }
  System.out.println("Studio layout breakpoints, Creator canvas budget, rail budget, columns and preview height passed");
 }
}
