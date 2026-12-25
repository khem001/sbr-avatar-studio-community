package com.sbr.avatar;
public class StreamGeometryTest {
 static void check(boolean v){if(!v)throw new AssertionError();}
 public static void main(String[] a){
  int[] d=StreamGeometry.fit(3200,2136,1280,720);check(d[0]==1078&&d[1]==720);
  d=StreamGeometry.fit(1080,2400,1280,720);check(d[0]==324&&d[1]==720);
  for(int[] s:new int[][]{{3200,2136},{2136,3200},{1080,2400},{1920,1080}})for(int p=0;p<3;p++)for(int aspect=0;aspect<2;aspect++){
   int[] out=StreamGeometry.output(s[0],s[1],p,aspect,2,2);check(out[0]%2==0&&out[1]%2==0&&Math.max(out[0],out[1])<=1920);
   int[] content=StreamGeometry.fit(s[0],s[1],out[0],out[1]);
   for(int f=0;f<4;f++)for(int n:new int[]{-1,0,500,1000})for(int corner=0;corner<4;corner++){
    int[] b=StreamGeometry.buffer(p,f),r=StreamGeometry.scene(out[0],out[1],content[0],content[1],35,corner,n,n,b[0],b[1]);
    // Compare cached layout to the old two-stage fit and scene calculation.
    StreamGeometry.SceneLayout layout=new StreamGeometry.SceneLayout(s[0],s[1],out[0],out[1],35,corner,n,n,b[0],b[1]);
    int[] fitted=StreamGeometry.fit(content[0],content[1],out[0],out[1]);
    int[] previous=StreamGeometry.scene(out[0],out[1],fitted[0],fitted[1],35,corner,n,n,b[0],b[1]);
    check(layout.captureW==content[0]&&layout.captureH==content[1]);
    check(layout.gameW==fitted[0]&&layout.gameH==fitted[1]&&layout.gameX==(out[0]-fitted[0])/2&&layout.gameY==(out[1]-fitted[1])/2);
    check(java.util.Arrays.equals(previous,new int[]{layout.avatarX,layout.avatarY,layout.avatarW,layout.avatarH}));
    check(layout.sameCapture(new StreamGeometry.SceneLayout(s[0],s[1],out[0],out[1],20,corner,n,n,b[0],b[1])));
    int x=(out[0]-content[0])/2,y=(out[1]-content[1])/2;
    check(r[0]>=x&&r[1]>=y&&r[0]+r[2]<=x+content[0]&&r[1]+r[3]<=y+content[1]);
   }
  }
  int[] nativeSize=StreamGeometry.output(3200,2136,0,0,2,2);check(nativeSize[0]==1078&&nativeSize[1]==720);
  System.out.println("Stream geometry tests passed");
 }
}
