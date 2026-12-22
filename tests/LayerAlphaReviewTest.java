package com.sbr.avatar;
import java.util.*;
public final class LayerAlphaReviewTest{
 static void ok(boolean b){if(!b)throw new AssertionError();}
 public static void main(String[] args)throws Exception{
  LayerAlphaReview.Stats a=new LayerAlphaReview.Stats("eye_L",4,3),b=new LayerAlphaReview.Stats("eye_R",4,3);
  a.row(0,new int[]{0,0x20000000,0x21000000,0xff000000});a.row(1,new int[]{0,0,0,0});a.row(2,new int[4]);
  b.row(0,new int[]{0,0,0xff000000,0});b.row(1,new int[]{0,0xff000000,0,0});b.row(2,new int[4]);
  ok(a.count()==2&&a.nonzero==3&&a.soft==2&&a.left==2&&a.right==4&&a.top==0&&a.bottom==1&&a.edge());
  ok(a.missed(new float[]{2,0,0,0,3,0},new float[]{1,1,0},true)==1);
  ok(a.missed(new float[]{2,0,0,0,3,0},new float[]{1,1,0},false)==1);
  ok(LayerAlphaReview.overlap(a,b)==1&&LayerAlphaReview.paired("eye_L","eye_R")&&!LayerAlphaReview.paired("eye_L","iris_L"));
  BitSet fg=new BitSet();fg.set(0,12);ok(LayerAlphaReview.uncovered(fg,Arrays.asList(a,b))==9&&fg.cardinality()==12);
  ok(LayerAlphaReview.warnings(a,1,1).containsAll(Arrays.asList("very_small","touches_canvas_edge","positive_prompt_missing","negative_prompt_retained")));
  BitSet scratch=new BitSet();scratch.set(11);
  ok(LayerAlphaReview.overlap(a,b,scratch)==1&&LayerAlphaReview.overlap(b,a,scratch)==1);
  var c=new LayerAlphaReview.Stats("other",4,3);c.row(2,new int[]{0xff000000,0,0,0});
  ok(LayerAlphaReview.overlap(a,c,scratch)==0&&LayerAlphaReview.overlap(a,b,scratch)==1);
  ok(a.count()==2&&b.count()==2);
  var colors=new LayerAlphaReview.ColorComparison();
  int[] src=new int[40],dst=new int[40];Arrays.fill(src,0xff123456);Arrays.fill(dst,0xff123456);
  Arrays.fill(dst,0,4,0xff323456);dst[4]=0x80323456;colors.row(src,dst);
  ok(colors.compared==39&&colors.changed==4&&colors.maxDelta==32&&colors.review());
  var same=new LayerAlphaReview.ColorComparison();same.row(src,src);ok(same.compared==40&&same.changed==0&&!same.review());
  int[] source={0xff123456,0xffaabbcc,0x80123456,0xff123456,0};
  int[] layer={0xff000000,0x80aabbcc,0xff999999,0xff123456,0};
  ok(LayerAlphaReview.restoreSourceRow(source,layer)==1);
  ok(Arrays.equals(layer,new int[]{0xff123456,0x80aabbcc,0xff999999,0xff123456,0}));
  ok(LayerAlphaReview.restoreSourceRow(source,layer)==0);
  ok(LayerAlphaReview.hair("hair_front")&&LayerAlphaReview.hair("hair_back")&&!LayerAlphaReview.hair("extra_head_hat"));
  System.out.println("Layer alpha, prompt consistency, overlap and coverage tests passed");
 }
}
