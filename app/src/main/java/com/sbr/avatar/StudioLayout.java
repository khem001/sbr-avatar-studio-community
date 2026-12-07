package com.sbr.avatar;
/** Native Studio layout policy in configuration dp. */
final class StudioLayout {
 static final int BG=0xfff6f5f9, INK=0xff242230, MUTED=0xff686575, WHITE=0xffffffff, PURPLE=0xff6545bd, PALE=0xffeee8fb, LINE=0xffe4e0eb, RAIL=0xff242032;
 static boolean rail(int w,int h){return w>=840&&h>=360&&w>h;}
 static int railWidth(boolean collapsed){return collapsed?68:168;}
 static int available(int w,int h,boolean collapsed){return Math.max(0,w-(rail(w,h)?railWidth(collapsed):0)-32);}
 static boolean split(int available){return available>=680;}
 static int columns(int available){return available>=900?3:available>=520?2:1;}
 static boolean threePane(int w,int h){return w>=1080&&h>=420&&w>h;}
 static int layerWidth(int w){return Math.max(180,Math.min(240,w/5));}
 static int imageInspectorWidth(int w){return Math.max(300,Math.min(420,w*38/100));}
 static int previewHeight(int h,boolean wide){return wide?Math.max(230,Math.min(480,h-190)):h<520?230:320;}
 private StudioLayout(){}
}
