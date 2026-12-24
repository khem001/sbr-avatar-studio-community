package com.sbr.avatar;
import java.io.IOException;
public final class SamMaskMathTest{
 static void ok(boolean b){if(!b)throw new AssertionError();}
 interface Run{void run()throws Exception;}
 static void reject(Run r)throws Exception{try{r.run();}catch(IOException e){return;}throw new AssertionError("accepted invalid data");}
 public static void main(String[] args)throws Exception{
  SamMaskMath.Fit f=new SamMaskMath.Fit(400,800);ok(f.w==512&&f.h==1024);SamMaskMath.Prompt p=new SamMaskMath.Prompt(f,new float[]{200,400,0,0},new float[]{1,0});
  ok(p.coordinates[0]==256&&p.coordinates[1]==512&&p.labels.length==3&&p.labels[2]==-1);
  reject(()->new SamMaskMath.Prompt(f,new float[]{1,1},new float[]{0}));reject(()->new SamMaskMath.Prompt(f,new float[]{400,0},new float[]{1}));reject(()->new SamMaskMath.Prompt(f,new float[]{Float.NaN,0},new float[]{1}));
  float[] rgb=new float[3];SamMaskMath.rgb(rgb,0,0,f,0xffff8000,true);ok(rgb[0]==255&&rgb[1]==128&&rgb[2]==0);
  float[] chw=new float[3*1024*1024];SamMaskMath.rgb(chw,0,0,f,0xff000000,false);ok(Math.abs(chw[0]+123.675f/58.395f)<.00001f&&chw[1023]==0);
  byte[] mask=SamMaskMath.binary(new float[]{1,-1,0,0.01f},2,2,()->false);ok((mask[0]&255)==255&&mask[1]==0&&mask[2]==0&&(mask[3]&255)==255);
  reject(()->SamMaskMath.binary(new float[]{0,0,0,0},2,2,()->false));reject(()->SamMaskMath.binary(new float[]{Float.NaN,1,1,1},2,2,()->false));reject(()->SamMaskMath.binary(new float[]{1,1,1,1},2,2,()->true));
  // High original input, bounded decoder and original pixel coordinates.
  reject(()->new SamMaskMath.Fit(4096,4));
  reject(()->new SamMaskMath.Fit(4097,4,true));
  SamMaskMath.Fit high=new SamMaskMath.Fit(4096,4,true);
  ok(high.w==1024&&high.h==1&&high.maskW==2048&&high.maskH==2);
  SamMaskMath.Prompt hp=new SamMaskMath.Prompt(high,new float[]{2048,2},new float[]{1});
  ok(hp.coordinates[0]==512&&hp.coordinates[1]==.5f);
  float[] logits=new float[high.maskW*high.maskH];
  for(int y=0;y<high.maskH;y++)for(int x=0;x<high.maskW;x++)logits[y*high.maskW+x]=x<1024?1:-1;
  byte[] original=SamMaskMath.originalMask(logits,high,()->false);
  ok(original.length==4096*4);
  for(int y=0;y<4;y++)for(int x=0;x<4096;x++)ok((original[y*4096+x]&255)==(x<2048?255:0));
  int[] row=new int[4096];java.util.Arrays.fill(row,0x80426391);
  ImageMaskEngine.applyRow(row,original,0,row.length);
  ok(row[2047]==0x80426391&&(row[2048]>>>24)==0);
  // A subpixel zero-crossing must use logits before thresholding.
  logits[1023]=.1f;logits[1024]=-2f;
  byte[] shifted=SamMaskMath.originalMask(logits,high,()->false);
  ok((shifted[2047]&255)==0);
  reject(()->SamMaskMath.originalMask(logits,high,()->true));
  reject(()->SamMaskMath.originalMask(new float[1],high,()->false));
  logits[0]=Float.NaN;reject(()->SamMaskMath.originalMask(logits,high,()->false));
  ok(java.util.Arrays.equals(mask,SamMaskMath.originalMask(new float[]{1,-1,0,.01f},new SamMaskMath.Fit(2,2),()->false)));
  ok(SamMaskMath.known("prompt_mask",SamMaskMath.ENC_SHA)&&!SamMaskMath.known("background",SamMaskMath.DEC_SHA));
  SamEmbeddingCache cache=new SamEmbeddingCache();Object image=new Object(),other=new Object();long ticket=cache.ticket();
  float[] embedding=new float[SamEmbeddingCache.ELEMENTS];embedding[0]=.25f;
  ok(cache.get(ticket,image,SamMaskMath.ENC_SHA)==null);
  ok(!cache.put(ticket,image,SamMaskMath.ENC_SHA,new float[1]));
  ok(cache.put(ticket,image,SamMaskMath.ENC_SHA,embedding));
  ok(cache.get(ticket,image,SamMaskMath.ENC_SHA)==embedding);
  ok(cache.get(ticket,other,SamMaskMath.ENC_SHA)==null);
  ok(cache.get(ticket,image,SamMaskMath.DEC_SHA)==null);
  cache.clear();ok(cache.get(ticket,image,SamMaskMath.ENC_SHA)==null);
  ok(!cache.put(ticket,image,SamMaskMath.ENC_SHA,embedding));
  ok(cache.put(cache.ticket(),other,SamMaskMath.ENC_SHA,embedding));
  ok(cache.get(cache.ticket(),image,SamMaskMath.ENC_SHA)==null);
  ok(cache.get(cache.ticket(),other,SamMaskMath.ENC_SHA)==embedding);
  System.out.println("MobileSAM prompt geometry, preprocessing, mask and embedding cache tests passed");
 }
}
