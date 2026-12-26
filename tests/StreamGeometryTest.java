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
  for(int width:new int[]{0,1,17,320,1080,1920,3200,Integer.MAX_VALUE})
   for(int pct:new int[]{0,1,15,20,30,40,90})for(boolean left:new boolean[]{false,true}){
    int[] panels=StreamGeometry.presentationPanels(width,pct,left);
    check(panels[1]>=0&&panels[3]>=0&&panels[1]+panels[3]==width);
    check(panels[0]+panels[1]<=width&&panels[2]+panels[3]<=width);
    check(left?panels[2]+panels[3]==panels[0]:panels[0]+panels[1]==panels[2]);
    if(pct==0)check(panels[1]==width&&panels[3]==0);
   }
  check(java.util.Arrays.equals(StreamGeometry.presentationPanels(1920,20,false),new int[]{0,1536,1536,384}));
  check(java.util.Arrays.equals(StreamGeometry.presentationPanels(1920,20,true),new int[]{384,1536,0,384}));
  for(int[] canvas:new int[][]{{1920,1080},{3200,2136},{1080,1920},{1,1},{Integer.MAX_VALUE,Integer.MAX_VALUE}})
   for(int[] image:new int[][]{{400,200},{200,400},{1,4096},{4096,1}})for(int pct:new int[]{5,15,35})for(int x:new int[]{0,50,100})for(int y:new int[]{0,50,100}){
    int[] b=StreamGeometry.presentationLogo(canvas[0],canvas[1],image[0],image[1],pct,x,y);
    check(b[0]>=0&&b[1]>=0&&b[2]>0&&b[3]>0&&b[0]+b[2]<=canvas[0]&&b[1]+b[3]<=canvas[1]);
    if(x==100)check(b[0]+b[2]==canvas[0]);if(y==100)check(b[1]+b[3]==canvas[1]);
   }
  check(java.util.Arrays.equals(StreamGeometry.presentationLogo(1920,1080,400,200,10,100,0),new int[]{1728,0,192,96}));
  check(java.util.Arrays.equals(StreamGeometry.presentationLogo(0,1080,400,200,10,100,0),new int[]{0,0,0,0}));
  for(int[] c:new int[][]{{1920,1080},{3200,2136},{1080,1920},{1,1},{Integer.MAX_VALUE,Integer.MAX_VALUE}})for(int size:new int[]{50,75,100})for(int x:new int[]{0,50,100})for(int y:new int[]{0,50,100}){
   int[] b=StreamGeometry.presentationFrame(c[0],c[1],size,x,y);
   check(b[0]>=0&&b[1]>=0&&b[2]>0&&b[3]>0&&b[0]+b[2]<=c[0]&&b[1]+b[3]<=c[1]);
   if(size==100)check(java.util.Arrays.equals(b,new int[]{0,0,c[0],c[1]}));
   if(x==100)check(b[0]+b[2]==c[0]);if(y==100)check(b[1]+b[3]==c[1]);
  }
  check(StreamGeometry.presentationTravel(150,300,0)==50);
  check(StreamGeometry.presentationTravel(-100,300,0)==0);
  check(StreamGeometry.presentationTravel(800,300,0)==100);
  check(StreamGeometry.presentationTravel(100,0,73)==73);
  check(StreamGeometry.presentationTravel(Double.NaN,300,73)==73);
  check(StreamGeometry.presentationResize(20,192,1920,15,40)==30);
  check(StreamGeometry.presentationResize(20,-1920,1920,15,40)==15);
  check(StreamGeometry.presentationResize(20,1920,1920,15,40)==40);
  check(StreamGeometry.presentationResize(100,-480,1920,50,100)==75);
  check(StreamGeometry.presentationResize(20,100,0,15,40)==20);
  for(int[] panel:new int[][]{{1536,1080},{1080,1920},{1,1},{Integer.MAX_VALUE,Integer.MAX_VALUE}})
   for(int[] page:new int[][]{{1920,1080},{595,842},{1,Integer.MAX_VALUE},{Integer.MAX_VALUE,1},{Integer.MAX_VALUE,Integer.MAX_VALUE}}){
    int[] b=StreamGeometry.presentationPdfSize(page[0],page[1],panel[0],panel[1]);
    check(b[0]>=1&&b[1]>=1&&b[0]<=panel[0]&&b[1]<=panel[1]);
    check(b[0]==panel[0]||b[1]==panel[1]);
    long err=Math.abs((long)b[0]*page[1]-(long)b[1]*page[0]);check(err<=Math.max(page[0],page[1]));
   }
  check(java.util.Arrays.equals(StreamGeometry.presentationPdfSize(1920,1080,1536,1080),new int[]{1536,864}));
  check(java.util.Arrays.equals(StreamGeometry.presentationPdfSize(1,1,0,1080),new int[]{0,0}));
  check(StreamGeometry.presentationPageIndex(0,-1,20)==0);
  check(StreamGeometry.presentationPageIndex(19,1,20)==19);
  check(StreamGeometry.presentationPageIndex(5,1,20)==6);
  check(StreamGeometry.presentationPageIndex(5,-1,20)==4);
  check(StreamGeometry.presentationPageIndex(Integer.MAX_VALUE,Integer.MAX_VALUE,20)==19);
  check(StreamGeometry.presentationPageIndex(5,1,0)==0);
  for(int[] window:new int[][]{{3200,2136},{2136,3200},{1920,1080},{1,1},{0,0},{Integer.MAX_VALUE,Integer.MAX_VALUE}})
   for(int mode=0;mode<3;mode++)for(int reserve:new int[]{0,64,192,Integer.MAX_VALUE}){
    int available=Math.max(0,window[1]-Math.min(window[1],reserve));
    int[] r=StreamGeometry.presentationStage(window[0],window[1],mode,reserve);
    check(r[0]>=0&&r[1]>=0&&r[2]>=0&&r[0]<=window[0]&&r[1]<=available&&r[2]+r[1]<=available);
    if(window[0]==0||available==0)check(r[0]==0&&r[1]==0);
    else if(mode==2)check(r[0]==window[0]&&r[1]==available);
    else if(window[0]>=4&&available>=4){
     int[] expected=StreamGeometry.fit(mode==1?3:16,mode==1?2:9,window[0],available);
     check(r[0]==expected[0]&&r[1]==expected[1]);
    }
    if(reserve==0)check(r[2]==0);else check(r[2]==(available-r[1])/2||r[0]==0);
   }
  check(java.util.Arrays.equals(StreamGeometry.presentationStage(1920,1080,0,0),new int[]{1920,1080,0}));
  check(java.util.Arrays.equals(StreamGeometry.presentationStage(1920,1080,2,64),new int[]{1920,1016,0}));
  System.out.println("Stream and non-overlapping presentation geometry tests passed");
 }
}
