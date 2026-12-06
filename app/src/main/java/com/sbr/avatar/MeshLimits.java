package com.sbr.avatar;

import java.io.IOException;

/** Version-specific geometry budgets. V3 grows layer count, not image-memory budget. */
final class MeshLimits {
 static final int LEGACY=24,EXTENDED=64, V3_VERTICES=8192;
 static int layers(int version){if(version==1||version==2)return LEGACY;if(version==3||version==4)return EXTENDED;if(version>=5&&version<=11)return 128;if(version==12)return 198;if(version==13)return 262;if(version==14||version==15)return 320;throw new IllegalArgumentException("Unsupported mesh version");}
 static int offsets(int version){return version>=3?80000:40000;}
 static int addVertices(int version,int used,int grid)throws IOException{
  if(grid<2||grid>12||used<0)throw new IOException("Invalid mesh grid");
  return addVertexCount(version,used,(grid+1)*(grid+1));
 }
 static int addVertexCount(int version,int used,int count)throws IOException{
  if(used<0||count<3||count>169)throw new IOException("Invalid vertex count");
  int total=used+count;
  if(version>=3&&total>V3_VERTICES)throw new IOException("V3 mesh เกิน 8192 vertices · ลด Grid ของชิ้นส่วนที่ไม่จำเป็น");
  return total;
 }
 static void count(int version,int count,boolean draft)throws IOException{
  if(count<(draft?1:5)||count>layers(version))throw new IOException("จำนวนชิ้นส่วนเกินขอบเขต V"+version+" (สูงสุด "+layers(version)+")");
 }
}
