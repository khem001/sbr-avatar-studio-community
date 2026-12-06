package com.sbr.avatar;
final class RendererMetricsTest{
 static void ok(boolean b){if(!b)throw new AssertionError();}
 public static void main(String[] args){
  String valid="[3,64,1600,1024,16384,20736,1,1,1,36,2,1,120,1200,2000,0]";
  ok(RendererMetrics.parse(valid)!=null);ok(RendererMetrics.parse("null")==null);
  ok(RendererMetrics.parse(valid.replace("1600","100"))==null);
  ok(RendererMetrics.parse(valid.replace("16384","8000001"))==null);
  ok(RendererMetrics.parse(valid.replace("120,1200","0,1200"))==null);
  ok(RendererMetrics.parse(valid.replace("1600","\"private\""))==null);
  String v5="[5,128,6272,6272,2097152,2163200,2,2,1,0,0,2,300,1200,2000,0]";
  ok(RendererMetrics.parse(v5)!=null);ok(RendererMetrics.parse(v5.replace("[5,","[4,"))==null);
  ok(RendererMetrics.parse(v5.replace("6272,6272","8193,8193"))==null);
  ok(RendererMetrics.parse(v5.replace("128,6272","129,6272"))==null);
  String v12="[12,198,7128,7128,3244032,3400000,3,3,1,0,0,3,300,1200,2000,0]";
  ok(RendererMetrics.parse(v12)!=null);ok(RendererMetrics.parse(v12.replace("[12,","[11,"))==null);
  ok(RendererMetrics.parse(v12.replace("198,7128","199,7128"))==null);
  String v13="[13,262,6052,6052,4292608,4500000,4,4,37,0,0,4,300,1200,2000,0]";
  ok(RendererMetrics.parse(v13)!=null);ok(RendererMetrics.parse(v13.replace("[13,","[12,"))==null);
  ok(RendererMetrics.parse(v13.replace("262,6052","263,6052"))==null);
  String v14="[14,320,7292,7292,5242880,5500000,4,4,50,0,0,4,300,1200,2000,0]";
  ok(RendererMetrics.parse(v14)!=null);ok(RendererMetrics.parse(v14.replace("[14,","[13,"))==null);
  ok(RendererMetrics.parse(v14.replace("320,7292","321,7292"))==null);
  ok(RendererMetrics.parse(v14.replace("7292,7292","8193,8193"))==null);
  String extended=v14.substring(0,v14.length()-1)+",120000,1000,340000,200000,140000,10000,2000000,9000,58336]";
  ok(RendererMetrics.parseRuntime(extended)!=null);ok(RendererMetrics.parse(extended)==null);
  ok(RendererMetrics.parseRuntime(extended.replace("140000","140001"))==null);
  ok(RendererMetrics.parseRuntime(extended.replace("2000000,9000","9999999999,9000"))==null);
  ok(RendererMetrics.parseRuntime(extended.replace("58336]","86536]"))==null);
  String idle=v14.replace("300,1200,2000","0,0,0");idle=idle.substring(0,idle.length()-1)+",120000,0,0,0,0,0,0,0,58336]";
  ok(RendererMetrics.parseRuntime(idle)!=null);
  ok(RendererMetrics.parseRuntime(idle.replace(",0,58336]",",1,58336]"))==null);
  System.out.println("Renderer metrics fixed schema and numeric bounds passed");
 }
}
