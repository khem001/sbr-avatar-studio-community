package com.sbr.avatar;
import java.io.IOException;
public final class MeshLimitsTest{
 static void ok(boolean b){if(!b)throw new AssertionError();}
 interface Run{void run()throws Exception;}
 static void reject(Run r)throws Exception{try{r.run();}catch(IOException expected){return;}throw new AssertionError("accepted invalid model budget");}
 public static void main(String[] args)throws Exception{
  MeshLimits.count(2,24,false);reject(()->MeshLimits.count(2,25,false));
  MeshLimits.count(3,64,false);reject(()->MeshLimits.count(3,65,false));
  MeshLimits.count(3,1,true);reject(()->MeshLimits.count(3,1,false));
  int v=0;for(int i=0;i<64;i++)v=MeshLimits.addVertices(3,v,8);ok(v==5184);
  reject(()->MeshLimits.addVertices(3,8192,2));reject(()->MeshLimits.addVertices(3,0,13));
  ok(MeshLimits.offsets(2)==40000&&MeshLimits.offsets(3)==80000);
  String uri=PngLayerTest.uri(PngLayerTest.png(8,8));PngLayer.Budget b=new PngLayer.Budget(64);
  for(int i=0;i<64;i++)b.accept(uri);reject(()->b.accept(uri));ok(b.pixels==4096);
  PngLayer.Budget large=new PngLayer.Budget(64);String p=PngLayerTest.uri(PngLayerTest.png(2000,2000));large.accept(p);large.accept(p);reject(()->large.accept(p));
  MeshLimits.count(5,128,false);reject(()->MeshLimits.count(5,129,false));reject(()->MeshLimits.count(4,65,false));
  int total=0;for(int i=0;i<128;i++)total=MeshLimits.addVertices(5,total,6);ok(total==6272);
  reject(()->MeshLimits.addVertexCount(5,8192,3));ok(MeshLimits.offsets(5)==80000);
  PngLayer.Budget extended=new PngLayer.Budget(128);for(int i=0;i<128;i++)extended.accept(uri);reject(()->extended.accept(uri));
  MeshLimits.count(12,198,false);reject(()->MeshLimits.count(12,199,false));reject(()->MeshLimits.count(11,129,false));
  int v12=0;for(int i=0;i<198;i++)v12=MeshLimits.addVertices(12,v12,5);ok(v12==7128);
  reject(()->MeshLimits.addVertexCount(12,8192,3));ok(MeshLimits.offsets(12)==80000);
  PngLayer.Budget b12=new PngLayer.Budget(198);for(int i=0;i<198;i++)b12.accept(uri);reject(()->b12.accept(uri));ok(b12.pixels==198*64);
  MeshLimits.count(13,262,false);reject(()->MeshLimits.count(13,263,false));reject(()->MeshLimits.count(12,199,false));
  int v13=0;for(int i=0;i<262;i++)v13=MeshLimits.addVertexCount(13,v13,i<12?36:i>=232?4:25);ok(v13==6052);
  reject(()->MeshLimits.addVertexCount(13,8192,3));ok(MeshLimits.offsets(13)==80000);
  PngLayer.Budget b13=new PngLayer.Budget(262);for(int i=0;i<262;i++)b13.accept(uri);reject(()->b13.accept(uri));ok(b13.pixels==262*64);
  MeshLimits.count(14,320,false);reject(()->MeshLimits.count(14,321,false));reject(()->MeshLimits.count(13,263,false));
  int v14=0;for(int i=0;i<320;i++)v14=MeshLimits.addVertexCount(14,v14,i<12?36:i>=280?4:25);ok(v14==7292);
  reject(()->MeshLimits.addVertexCount(14,8192,3));ok(MeshLimits.offsets(14)==80000);
  PngLayer.Budget b14=new PngLayer.Budget(320);for(int i=0;i<320;i++)b14.accept(uri);reject(()->b14.accept(uri));ok(b14.pixels==320*64);
  System.out.println("V1–V14 layer, vertex, keyform and unchanged pixel budgets passed");
 }
}
