package com.sbr.avatar;
import android.content.Context;
import android.graphics.*;
import android.view.View;
/** Static UV topology view: actual saved geometry, deliberately not posed-space overlay. */
final class LiveMeshDiagram extends View{
 private final LiveMeshGeometry mesh;private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
 LiveMeshDiagram(Context c,LiveMeshGeometry m){super(c);mesh=m;setContentDescription("Mesh UV topology, committed revision");}
 @Override protected void onDraw(Canvas canvas){
  super.onDraw(canvas);canvas.drawColor(0xff191625);float edge=Math.max(1,Math.min(getWidth(),getHeight())*.86f),left=(getWidth()-edge)/2,top=(getHeight()-edge)/2;
  paint.setColor(0xffb18af7);paint.setStrokeWidth(1);paint.setStyle(Paint.Style.STROKE);
  // Bounded display samples only when very dense; exact vertex and triangle counts remain available.
  int step=Math.max(1,(mesh.triangles.length/3+4095)/4096)*3;
  Path path=new Path();
  for(int i=0;i<mesh.triangles.length;i+=step){int a=mesh.triangles[i]*2,b=mesh.triangles[i+1]*2,c=mesh.triangles[i+2]*2;path.moveTo(left+mesh.uv[a]*edge,top+mesh.uv[a+1]*edge);path.lineTo(left+mesh.uv[b]*edge,top+mesh.uv[b+1]*edge);path.lineTo(left+mesh.uv[c]*edge,top+mesh.uv[c+1]*edge);path.close();}
  canvas.drawPath(path,paint);paint.setStyle(Paint.Style.FILL);paint.setColor(0xfff7edff);int stride=Math.max(1,(mesh.uv.length/2+2047)/2048)*2;
  for(int i=0;i<mesh.uv.length;i+=stride)canvas.drawCircle(left+mesh.uv[i]*edge,top+mesh.uv[i+1]*edge,2,paint);
 }
}
