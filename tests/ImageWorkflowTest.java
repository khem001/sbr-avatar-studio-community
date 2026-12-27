package com.sbr.avatar;
public final class ImageWorkflowTest {
 static void ok(boolean v){if(!v)throw new AssertionError();}
 static boolean near(float a,float b){return Math.abs(a-b)<.01f;}
 public static void main(String[] args){
  ImageViewport v=new ImageViewport();v.layout(400,300,200,400);
  ok(near(v.scale,.75f)&&near(v.left,125)&&near(v.top,0));
  ok(near(v.imageX(200),100)&&near(v.imageY(150),200));
  v.zoomAt(4,200,150);ok(near(v.zoom,4)&&near(v.imageX(200),100)&&near(v.imageY(150),200));
  v.pan(100000,-100000);ok(v.left<=.01f&&v.left+v.width>=400&&v.top<=.01f&&v.top+v.height>=300);
  v.zoomAt(1000,200,150);ok(v.zoom==8);v.reset();ok(v.zoom==1&&near(v.left,125)&&near(v.top,0));
  v.layout(300,400,200,400);ok(near(v.scale,1)&&near(v.left,50));
  v.layout(320,240,4096,4096);v.reset();
  ok(v.scale<.1f);v.pixelScale(1);ok(near(v.scale,1)&&near(v.imageX(160),2048)&&near(v.imageY(120),2048));
  v.pixelScale(2);ok(near(v.scale,2)&&near(v.imageX(160),2048));
  v.zoomAt(1000,160,120);ok(near(v.scale,2));v.reset();ok(near(v.zoom,1));
  v.pixelScale(Float.NaN);ok(near(v.zoom,1));
  v.layout(800,600,100,100);v.reset();v.pixelScale(1);ok(near(v.zoom,1)&&near(v.scale,6));
  System.out.println("Image workflow viewport tests passed");
 }
}
