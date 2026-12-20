import {landParts} from "@ikijs/engine";
import {StandardParameter as P,type IkiModel} from "@ikijs/format";
/** Stable review framing over neutral and declared head angle corners.
 * The full original model remains unchanged. A bounded or invalid sweep
 * deliberately falls back to the original canvas. */
export function reviewView(model:IkiModel){
 const fallback={x:0,y:0,width:model.canvas.width,height:model.canvas.height};
 const ids=model.parts.map(p=>p.id),ps=model.parameters.filter(p=>([P.AngleX,P.AngleY,P.AngleZ] as string[]).includes(p.id)&&p.min<p.max);
 let corners:Record<string,number>[]=[{}];
 for(const p of ps)corners=corners.flatMap(v=>[{...v,[p.id]:p.min},{...v,[p.id]:p.max}]);
 const poses=[{},...corners],vertices=model.parts.reduce((n,p)=>n+(p.mesh?.vertices.length??8)/2,0),grid=(model.deformers??[]).reduce((n,d)=>n+(d.kind==="warp"?d.grid.points.length/2:4),0);
 if((vertices+grid)*poses.length>1_500_000)return fallback;
 let x0=Infinity,x1=-Infinity,y0=Infinity,y1=-Infinity;
 try{
  for(const pose of poses)for(const [,points] of landParts(model,pose,ids))for(let i=0;i<points.length;i+=2){
   const x=points[i],y=points[i+1];if(!Number.isFinite(x)||!Number.isFinite(y))return fallback;
   x0=Math.min(x0,x);x1=Math.max(x1,x);y0=Math.min(y0,y);y1=Math.max(y1,y);
  }
 }catch{return fallback;}
 const w=x1-x0,h=y1-y0;
 if(!(w>0&&h>0)||w>model.canvas.width*4||h>model.canvas.height*4)return fallback;
 return {x:(x0+x1)/2,y:(y0+y1)/2,width:w*1.4,height:h*1.4};
}
