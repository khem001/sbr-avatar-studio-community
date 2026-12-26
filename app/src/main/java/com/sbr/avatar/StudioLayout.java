package com.sbr.avatar;
/** Native Studio layout policy in configuration dp. */
final class StudioLayout {
 static final int BG=0xfff7f6fa, INK=0xff1d1927, MUTED=0xff696474, WHITE=0xffffffff, PURPLE=0xff7044c2, PALE=0xfff1ecfa, LINE=0xffe6e1ed, RAIL=0xff211b2c;
 static final int HOME=4;
 static int tab(int value){return Math.max(0,Math.min(value,HOME));}
 static final int NAV_COUNT=7;
 // Keep usable touch targets on phones; the existing horizontal scroller handles overflow.
 static int mobileNavWidth(int w){return Math.max(56,(w-16-4*NAV_COUNT)/NAV_COUNT);}
 static int activeNav(int tab,boolean recording){return tab==HOME?10:tab==0?(recording?7:0):tab==1?1:tab==3?2:3;}
 static boolean rail(int w,int h){return w>=840&&h>=360&&w>h;}
 static int railWidth(boolean collapsed){return collapsed?68:168;}
 static int available(int w,int h,boolean collapsed){return Math.max(0,w-(rail(w,h)?railWidth(collapsed):0)-32);}
 static boolean split(int available){return available>=680;}
 static boolean voiceSplit(int width){return split(Math.max(0,width-36));}
 static int columns(int available){return available>=900?3:available>=520?2:1;}
 static boolean creatorSplit(int w,int h){return w>=900&&h>=360;}
 static int creatorInspectorWidth(int w){return Math.max(210,Math.min(260,w/4));}
 static boolean threePane(int w,int h){return w>=1080&&h>=420&&w>h;}
 static int layerWidth(int w){return Math.max(180,Math.min(240,w/5));}
 static int imageInspectorWidth(int w){return Math.max(300,Math.min(420,w*38/100));}
 static int previewHeight(int h,boolean wide){return wide?Math.max(230,Math.min(480,h-190)):h<520?230:320;}
 static final int DARK_BG=0xff13111e,DARK_PANEL=0xff201c30,DARK_LINE=0xff41354f,DARK_TEXT=0xfff8f4ff,DARK_MUTED=0xffcbbbe7,DARK_CONTROL=0xff302840,DARK_CANVAS=0xff191625,DANGER=0xff8e304b;
 private StudioLayout(){}
}
