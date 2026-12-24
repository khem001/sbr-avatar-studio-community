package com.sbr.avatar;
import java.util.*;
public final class LayerAlphaReviewTest{
 static void ok(boolean b){if(!b)throw new AssertionError();}
 public static void main(String[] args)throws Exception{
  LayerAlphaReview.Stats a=new LayerAlphaReview.Stats("eye_L",4,3),b=new LayerAlphaReview.Stats("eye_R",4,3);
  a.row(0,new int[]{0,0x20000000,0x21000000,0xff000000});a.row(1,new int[]{0,0,0,0});a.row(2,new int[4]);
  b.row(0,new int[]{0,0,0xff000000,0});b.row(1,new int[]{0,0xff000000,0,0});b.row(2,new int[4]);
  ok(a.count()==2&&a.nonzero==3&&a.soft==2&&a.left==2&&a.right==4&&a.top==0&&a.bottom==1&&a.edge());
  ok(!a.promptFailed(new float[]{2,0,0,0,3,0},new float[]{1,1,0},0));
  ok(a.promptFailed(new float[]{2,0,0,0,3,0},new float[]{1,1,0},1));
  ok(a.promptFailed(new float[]{2,0,0,0,3,0},new float[]{1,1,0},2));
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
  int[][] original=new int[5][5],cutout=new int[5][5];byte[] matte=new byte[25];
  for(int y=0;y<5;y++)for(int x=0;x<5;x++){
   int aa=x<2?255:x==2?128:0;matte[y*5+x]=(byte)aa;
   original[y][x]=x<2?0xffff0000:x==2?0xffff7f7f:0xffffffff;
   cutout[y][x]=x<2?0xffff0000:x==2?0x80ff7f7f:0;
  }
  int fixed=LayerAlphaReview.demattePixel(original,cutout,matte,5,0,2,2);
  ok(fixed==0x80ff0000);
  ok(LayerAlphaReview.demattePixel(original,cutout,matte,5,0,2,1)==0xffff0000);
  ok(LayerAlphaReview.demattePixel(original,cutout,matte,5,0,2,3)==0);
  matte[12]=(byte)200;
  ok(LayerAlphaReview.demattePixel(original,cutout,matte,5,0,2,2)==0x80ff7f7f);
  matte[12]=(byte)128;original[0][4]=0xff000000;
  ok(LayerAlphaReview.demattePixel(original,cutout,matte,5,0,2,2)==0x80ff7f7f);
  original[0][4]=0xffffffff;cutout[2][2]=fixed;
  ok(LayerAlphaReview.demattePixel(original,cutout,matte,5,0,2,2)==fixed);
  ok(!LayerAlphaReview.closePremultiplied(0x80ff0000,0x81ff0000));
  // Offset window must read the original matte stride, not the crop width.
  cutout[2][2]=0x80ff7f7f;
  byte[] largeMatte=new byte[4096*8];
  for(int y=0;y<5;y++)System.arraycopy(matte,y*5,largeMatte,(y+2)*4096+3000,5);
  ok(LayerAlphaReview.dematteWindowPixel(original,cutout,largeMatte,4096,3000,2,4,2)==fixed);
  ok(LayerAlphaReview.dematteWindowPixel(original,cutout,largeMatte,4096,3000,2,4,1)==0xffff0000);
  ok(LayerAlphaReview.dematteWindowPixel(original,cutout,largeMatte,4096,3000,2,4,3)==0);
  largeMatte[4*4096+3002]=(byte)200;
  ok(LayerAlphaReview.dematteWindowPixel(original,cutout,largeMatte,4096,3000,2,4,2)==0x80ff7f7f);
  ok(LayerAlphaReview.hair("hair_front")&&LayerAlphaReview.hair("hair_back")&&!LayerAlphaReview.hair("extra_head_hat"));
  int[] bounds={4096,4096,0,0};
  LayerAlphaReview.includeAlphaRow(bounds,3000,new int[]{0,0x01010203,0xff112233,0});
  ok(Arrays.equals(bounds,new int[]{1,3000,3,3001}));
  LayerAlphaReview.Stats framed=new LayerAlphaReview.Stats("face",4096,4096);
  framed.row(3000,3000,new int[]{0x01010203,0xff112233});
  ok(framed.nonzero==2&&framed.soft==1&&framed.count()==1&&framed.left==3001&&framed.top==3000);
  ok(framed.missed(new float[]{3001,3000,2999,3000},new float[]{1,0},true)==0);
  int ew=24,eh=16,white=0xffeeeef0,ink=0xff325a91;
  int[] flat=new int[ew*eh];
  for(int y=2;y<14;y++)Arrays.fill(flat,y*ew+2,y*ew+22,white);
  for(int y=4;y<12;y++)Arrays.fill(flat,y*ew+8,y*ew+16,ink);
  flat[7*ew+10]=0xffffffff;flat[8*ew+11]=0xff101010;
  var split=LayerAlphaReview.splitFlatEye(flat,ew,eh,()->false);
  ok(split.pixels==64&&split.plate[7*ew+10]==white&&split.iris[7*ew+10]==0xffffffff&&split.iris[split.irisPoint]!=0&&split.plate[split.whitePoint]==white);
  for(int k=0;k<flat.length;k++)ok((split.iris[k]!=0?split.iris[k]:split.plate[k])==flat[k]);
  int[] separate=flat.clone();separate[3*ew+4]=ink;
  try{LayerAlphaReview.splitFlatEye(separate,ew,eh,()->false);throw new AssertionError();}catch(java.io.IOException expected){}
  int[] touches=flat.clone();touches[2*ew+9]=ink;
  try{LayerAlphaReview.splitFlatEye(touches,ew,eh,()->false);throw new AssertionError();}catch(java.io.IOException expected){}
  int[] transparent=flat.clone();transparent[7*ew+10]=0x80325a91;
  try{LayerAlphaReview.splitFlatEye(transparent,ew,eh,()->false);throw new AssertionError();}catch(java.io.IOException expected){}
  try{LayerAlphaReview.splitFlatEye(flat,ew,eh,()->true);throw new AssertionError();}catch(java.io.InterruptedIOException expected){}
  // Enclosed dark pupil and independent bright reflection on flat iris.
  int dw=32,dh=24,base=0xff386a9a,dark=0xff151821,glint=0xfffafcff;
  int[] irisArt=new int[dw*dh];
  for(int y=3;y<21;y++)Arrays.fill(irisArt,y*dw+5,y*dw+27,base);
  for(int y=9;y<15;y++)Arrays.fill(irisArt,y*dw+13,y*dw+19,dark);
  for(int y=5;y<8;y++)Arrays.fill(irisArt,y*dw+8,y*dw+11,glint);
  var detail=LayerAlphaReview.splitFlatIris(irisArt,dw,dh,()->false);
  ok(detail.pixels==45&&detail.pupil[detail.pupilPoint]==dark&&detail.highlight[detail.highlightPoint]==glint&&detail.plate[detail.basePoint]==base);
  for(int k=0;k<irisArt.length;k++)ok((detail.highlight[k]!=0?detail.highlight[k]:detail.pupil[k]!=0?detail.pupil[k]:detail.plate[k])==irisArt[k]);
  int[] pupilOnly=irisArt.clone();for(int k=0;k<pupilOnly.length;k++)if(pupilOnly[k]==glint)pupilOnly[k]=base;
  var pd=LayerAlphaReview.splitFlatIris(pupilOnly,dw,dh,()->false);ok(pd.pupil!=null&&pd.highlight==null&&pd.pixels==36);
  int[] touching=irisArt.clone();touching[9*dw+12]=glint;
  try{LayerAlphaReview.splitFlatIris(touching,dw,dh,()->false);throw new AssertionError();}catch(java.io.IOException expected){}
  int[] shade=irisArt.clone();shade[4*dw+6]=0xff396b9b;
  try{LayerAlphaReview.splitFlatIris(shade,dw,dh,()->false);throw new AssertionError();}catch(java.io.IOException expected){}
  int[] edgeInk=irisArt.clone();edgeInk[3*dw+5]=dark;
  try{LayerAlphaReview.splitFlatIris(edgeInk,dw,dh,()->false);throw new AssertionError();}catch(java.io.IOException expected){}
  try{LayerAlphaReview.splitFlatIris(irisArt,dw,dh,()->true);throw new AssertionError();}catch(java.io.InterruptedIOException expected){}
  // Exact disjoint upper/lower bands, plus an untouched iris island.
  int lw=32,lh=20,lid=0xff202028;
  int[] lidArt=new int[lw*lh];
  for(int y=3;y<17;y++)Arrays.fill(lidArt,y*lw+3,y*lw+29,white);
  for(int y=3;y<5;y++)Arrays.fill(lidArt,y*lw+4,y*lw+28,lid);
  Arrays.fill(lidArt,16*lw+5,16*lw+27,lid);
  for(int y=8;y<13;y++)Arrays.fill(lidArt,y*lw+12,y*lw+20,ink);
  var lids=LayerAlphaReview.splitLidInk(lidArt,lw,lh,()->false);
  ok(lids.pixels==70&&lids.upper[lids.upperPoint]==lid&&lids.lower[lids.lowerPoint]==lid&&lids.plate[lids.basePoint]==white);
  ok(lids.plate[9*lw+14]==ink);
  for(int k=0;k<lidArt.length;k++){
   ok((lids.upper[k]!=0?lids.upper[k]:lids.lower[k]!=0?lids.lower[k]:lids.plate[k])==lidArt[k]);
   if(lids.upper[k]!=0||lids.lower[k]!=0)ok(lids.plate[k]==0);
  }
  // The exact partition leaves an isolated iris eligible for the existing
  // next-stage split; neither stage invents a lash or moves a pixel.
  var nextEye=LayerAlphaReview.splitFlatEye(lids.plate,lw,lh,()->false);
  ok(nextEye.pixels==40);
  int[] gap=lidArt.clone();gap[3*lw+15]=gap[4*lw+15]=white;
  try{LayerAlphaReview.splitLidInk(gap,lw,lh,()->false);throw new AssertionError();}catch(java.io.IOException expected){}
  int[] shadedLid=lidArt.clone();shadedLid[3*lw+8]=0xff303038;
  try{LayerAlphaReview.splitLidInk(shadedLid,lw,lh,()->false);throw new AssertionError();}catch(java.io.IOException expected){}
  int[] partialLid=lidArt.clone();partialLid[3*lw+8]=0x80202028;
  try{LayerAlphaReview.splitLidInk(partialLid,lw,lh,()->false);throw new AssertionError();}catch(java.io.IOException expected){}
  int[] upperOnly=lidArt.clone();Arrays.fill(upperOnly,16*lw+5,16*lw+27,white);
  var upperSplit=LayerAlphaReview.splitLidInk(upperOnly,lw,lh,()->false);ok(upperSplit.upper!=null&&upperSplit.lower==null&&upperSplit.pixels==48);
  try{LayerAlphaReview.splitLidInk(lidArt,lw,lh,()->true);throw new AssertionError();}catch(java.io.InterruptedIOException expected){}
  System.out.println("Layer alpha, prompt consistency, overlap and coverage tests passed");
 }
}
