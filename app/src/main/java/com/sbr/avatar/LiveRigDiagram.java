package com.sbr.avatar;
import android.content.Context;
import android.graphics.*;
import android.view.View;
import java.util.HashMap;
/** Static saved pivot positions and parent links; not animated skeleton or synthetic motion. */
final class LiveRigDiagram extends View{
 private final LiveRigGraph graph;private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
 LiveRigDiagram(Context c,LiveRigGraph graph){super(c);this.graph=graph;setContentDescription("Committed rig pivot and parent graph");}
 @Override protected void onDraw(Canvas c){
  super.onDraw(c);c.drawColor(0xff191625);float scale=Math.max(.01f,Math.min((getWidth()-24f)/260,(getHeight()-24f)/330)),left=(getWidth()-260*scale)/2,top=(getHeight()-330*scale)/2;
  HashMap<String,LiveRigGraph.Node> seen=new HashMap<>();paint.setColor(0xffa66df7);paint.setStrokeWidth(2);
  for(LiveRigGraph.Node n:graph.nodes){LiveRigGraph.Node p=seen.get(n.parent);if(p!=null)c.drawLine(left+p.x*scale,top+p.y*scale,left+n.x*scale,top+n.y*scale,paint);seen.put(n.id,n);}
  paint.setColor(0xfff7edff);paint.setTextSize(11*getResources().getDisplayMetrics().scaledDensity);
  int i=0;for(LiveRigGraph.Node n:graph.nodes){float x=left+n.x*scale,y=top+n.y*scale;c.drawCircle(x,y,4,paint);c.drawText(Integer.toString(++i),x+6,y-6,paint);}
 }
}
