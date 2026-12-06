package com.sbr.avatar;
public final class BenchmarkFixtureTest{
 static void ok(boolean v){if(!v)throw new AssertionError();}
 public static void main(String[] args)throws Exception{
  for(int n:new int[]{24,64,128,198,262,320}){
   String model=BenchmarkFixture.model(n);ok(model.equals(BenchmarkFixture.model(n)));ok(model.length()<4*1024*1024);ok(model.split("\"id\":",-1).length==n+1);
   PngLayer.Budget b=new PngLayer.Budget(n);for(int i=0;i<n;i++){byte[] png=BenchmarkFixture.png(i);ok(PngLayer.inspect(png)==128*128);b.accept("data:image/png;base64,"+java.util.Base64.getEncoder().encodeToString(png));}
   ok(b.pixels==n*128*128&&b.layers==n);ok(model.startsWith("{\"version\":"+BenchmarkFixture.version(n)));if(n<262)ok(model.split("\"grid\":"+BenchmarkFixture.grid(n),-1).length==n+1);else if(n==262){ok(model.split("\"grid\":5",-1).length==13);ok(model.split("\"grid\":4",-1).length==221);ok(model.split("\"mesh\":",-1).length==31);ok(model.split("\"mask\":",-1).length==38);ok(model.split("\"reverseMask\":true",-1).length==11);ok(BenchmarkFixture.vertices(n)==6052&&BenchmarkFixture.triangles(n)==7700);java.util.Set<Integer> sources=new java.util.HashSet<>();for(int i=0;i<n;i++){int source=BenchmarkFixture.maskSource(n,i);if(source>=0){ok(source<i&&BenchmarkFixture.maskSource(n,source)<0);sources.add(source);}}ok(sources.size()==16);}else{ok(model.split("\"grid\":5",-1).length==13);ok(model.split("\"grid\":4",-1).length==269);ok(model.split("\"mesh\":",-1).length==41);ok(model.split("\"mask\":",-1).length==51);ok(model.split("\"reverseMask\":true",-1).length==15);ok(BenchmarkFixture.vertices(n)==7292&&BenchmarkFixture.triangles(n)==9256);java.util.Set<Integer> sources=new java.util.HashSet<>();for(int i=0;i<n;i++){int source=BenchmarkFixture.maskSource(n,i);if(source>=0){ok(source<i&&BenchmarkFixture.maskSource(n,source)<0);sources.add(source);}}ok(sources.size()==20);}
  }
  ok(BenchmarkFixture.version(198)==12&&BenchmarkFixture.grid(198)==5&&BenchmarkFixture.fixtureVersion(198)==3);
  ok(BenchmarkFixture.version(262)==13&&BenchmarkFixture.fixtureVersion(262)==4);
  ok(BenchmarkFixture.version(320)==14&&BenchmarkFixture.fixtureVersion(320)==5);
  try{BenchmarkFixture.model(321);throw new AssertionError();}catch(IllegalArgumentException expected){}
  System.out.println("Benchmark deterministic PNG fixture, model size and layer limits passed");
 }
}
