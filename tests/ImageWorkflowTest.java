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
  SamEmbeddingCache cache=new SamEmbeddingCache();Object a=new Object(),b=new Object();float[] data=new float[SamEmbeddingCache.ELEMENTS];long t=cache.ticket();
  ok(cache.get(t,a,"x")==null&&cache.put(t,a,"x",data)&&cache.get(t,a,"x")==data);
  ok(cache.get(t,b,"x")==null&&cache.get(t,a,"y")==null);
  cache.clear();ok(cache.get(t,a,"x")==null&&!cache.put(t,a,"x",data));long next=cache.ticket();
  ok(!cache.put(next,a,"x",new float[1])&&cache.put(next,b,"y",data)&&cache.get(next,b,"y")==data);
  System.out.println("Image workflow viewport and cache lifecycle tests passed");
 }
}
