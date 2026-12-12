// Model coordinates: canvas centre, +Y up. Stable neutral geometry, not a
// measured all-pose silhouette. Deliberate safety padding; never zoom per frame.
import {clamp} from "./avatar-motion.mjs";
const good=b=>b&&[b.x0,b.x1,b.y0,b.y1].every(Number.isFinite)&&b.x1>b.x0&&b.y1>b.y0;
const union=(a,b)=>!a?b:{x0:Math.min(a.x0,b.x0),x1:Math.max(a.x1,b.x1),y0:Math.min(a.y0,b.y0),y1:Math.max(a.y1,b.y1)};
const width=b=>b.x1-b.x0,height=b=>b.y1-b.y0;
const finite=(v,a,b,d=0)=>Number.isFinite(v)?clamp(v,a,b):d;
function partBounds(p){
 const t=p.transform;if(!t||![t.x,t.y,p.width,p.height].every(Number.isFinite)||p.width<=0||p.height<=0)return null;
 const sx=finite(t.scaleX,-16,16,1),sy=finite(t.scaleY,-16,16,1),r=finite(t.rotation,-36000,36000)*Math.PI/180;
 const c=Math.cos(r),s=Math.sin(r);let box=null;
 const verts=p.mesh?.vertices??[-.5,-.5,.5,-.5,.5,.5,-.5,.5];
 if(!Array.isArray(verts)||verts.length>400000)return null;
 for(let i=0;i+1<verts.length;i+=2){
  const vx=verts[i]*p.width*sx,vy=verts[i+1]*p.height*sy,x=t.x+vx*c-vy*s,y=t.y+vx*s+vy*c;
  if(!Number.isFinite(x)||!Number.isFinite(y))return null;
  const point={x0:x,x1:x,y0:y,y1:y};box=union(box,point);
 }
 return good(box)?box:null;
}
export function measureFraming(model){
 const cw=model.canvas.width,ch=model.canvas.height;
 if(!Number.isFinite(cw)||!Number.isFinite(ch)||cw<=0||ch<=0)throw Error("Invalid model canvas");
 const fallback={x0:-cw/2,x1:cw/2,y0:-ch/2,y1:ch/2};
 let all=null,head=null,face=null;
 for(const p of model.parts){
  const b=partBounds(p);if(!b)continue;
  all=union(all,b);
  if(p.id==="face")face=b;
  if(/^(face|hair_front|hair_side_[LR]|brow_[LR]|eye_[LR]|nose|mouth|lip_)/.test(p.id))head=union(head,b);
 }
 if(!good(all)||width(all)>cw*4||height(all)>ch*4)all=fallback;
 if(!good(face)||!good(head)||width(head)>width(all)*1.01||height(head)>height(all)*1.01){face=null;head=null;}
 return {all,head,face,source:all===fallback?"canvas-fallback":"neutral-part-geometry"};
}
export function frameView(metrics,mode="full",zoom=100,panX=0,panY=0){
 const {all,head,face}=metrics;let b={...all};
 if(face&&head&&mode!=="full"){
  const fh=height(face),fw=width(face),cx=(face.x0+face.x1)/2;
  const upper=Math.max(head.y1,all.y1); // includes hats/headwear even if role is custom
  const lower=mode==="face"?face.y0-fh*.12:mode==="bust"?face.y0-fh*.85:mode==="waist"?face.y0-fh*1.85:all.y0;
  if(["face","bust","waist"].includes(mode)){
   const cropWidth=Math.max(width(head),fw*(mode==="face"?1.15:mode==="bust"?1.85:2.35));
   b={x0:Math.min(head.x0,cx-cropWidth/2),x1:Math.max(head.x1,cx+cropWidth/2),y0:Math.max(all.y0,lower),y1:upper};
  }
 }
 if(!good(b))b={...all};
 const padX=width(b)*.10,padTop=height(b)*.10,padBottom=height(b)*.045;
 const safe={x0:b.x0-padX,x1:b.x1+padX,y0:b.y0-padBottom,y1:b.y1+padTop};
 const scale=finite(zoom,50,350,100)/100,w=width(safe)/scale,h=height(safe)/scale;
 const x=(safe.x0+safe.x1)/2-finite(panX,-100,100)*w/100;
 const y=(safe.y0+safe.y1)/2+finite(panY,-100,100)*h/100;
 return {x,y,width:w,height:h,anchorBottom:mode==="full"&&metrics.rest?metrics.rest.y0:b.y0,mode};
}
export function overlayBounds(view,pixelW,pixelH){
 if(!view||!(pixelW>0)||!(pixelH>0))return null;
 const fit=Math.min(pixelW/view.width,pixelH/view.height);
 // Visible crop floor, not an alpha readback: stable for a moving avatar.
 const bottom=clamp(.5+(view.y-view.anchorBottom)*fit/pixelH,.45,1);
 return [view.width/view.height,bottom];
}
