package com.sbr.avatar;
/** Bounded display settings and read-only layer detail format. */
final class StudioProperties {
 private StudioProperties(){}
 static int zoom(int value){return Math.max(50,Math.min(350,value));}
 static int frame(int value){return Math.max(0,Math.min(3,value));}
 static String bounds(double x,double y,double w,double h){return String.format(java.util.Locale.US,"X %.1f · Y %.1f\nW %.1f · H %.1f",x,y,w,h);}
}
