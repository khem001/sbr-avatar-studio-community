import {landParts} from "@ikijs/engine";
import {SetPartTransform,SetDeformerPivot,type EditCommand,type EditorDocument} from "@ikijs/editor";
import type {IkiModel,IkiPart} from "@ikijs/format";
type Point={x:number,y:number};
const centre=(p:ArrayLike<number>):Point=>{let x=0,y=0;for(let i=0;i<p.length;i+=2){x+=p[i];y+=p[i+1];}return {x:x/(p.length/2),y:y/(p.length/2)};};
const ns="http://www.w3.org/2000/svg";
function svg<K extends keyof SVGElementTagNameMap>(tag:K,attrs:Record<string,string|number>){const e=document.createElementNS(ns,tag);for(const [k,v] of Object.entries(attrs))e.setAttribute(k,String(v));return e;}
function probe(model:IkiModel,target:string,dx=0,dy=0){
 const split=target.indexOf(":"),kind=target.slice(0,split),id=target.slice(split+1);
 if(kind==="part"){
  const p=model.parts.find(p=>p.id===id);if(!p)return;
  const candidate={...model,parts:model.parts.map(q=>q===p?{...q,transform:{...q.transform,x:q.transform.x+dx,y:q.transform.y+dy}}:q)};
  const points=landParts(candidate,{},[id]).get(id);if(!points?.length)return;
  return {points,centre:centre(points),part:p};
 }
 if(kind==="pivot"){
  const d=model.deformers?.find(d=>d.id===id);if(!d||d.kind==="warp")return;
  const pivot={x:d.pivot.x+dx,y:d.pivot.y+dy};
  let marker="SBR_InternalPivotProbe";while(model.parts.some(p=>p.id===marker))marker+="_";
  const part:IkiPart={id:marker,width:1,height:1,color:[1,1,1,1],order:0,transform:pivot,deformer:id};
  const candidate={...model,deformers:model.deformers!.map(q=>q===d?{...d,pivot}:q),parts:[...model.parts,part]};
  const points=landParts(candidate,{},[marker]).get(marker);if(!points?.length)return;
  return {points,centre:centre(points),part:undefined};
 }
}
// Two upstream field commands behave as one undo step.
class MovePart implements EditCommand{
 readonly label="Move part";private x:SetPartTransform;private y:SetPartTransform;
 constructor(id:string,x:number,y:number){this.x=new SetPartTransform(id,"x",x);this.y=new SetPartTransform(id,"y",y);}
 apply(doc:EditorDocument){this.x.apply(doc);try{this.y.apply(doc);}catch(e){this.x.invert(doc);throw e;}}
 invert(doc:EditorDocument){this.y.invert(doc);this.x.invert(doc);}
}
export function dragCommand(model:IkiModel,target:string,delta:Point):EditCommand{
 const start=probe(model,target),x=probe(model,target,1,0),y=probe(model,target,0,1);
 if(!start||!x||!y)throw Error("ไม่มีจุดจับ");
 const a=x.centre.x-start.centre.x,b=y.centre.x-start.centre.x,c=x.centre.y-start.centre.y,d=y.centre.y-start.centre.y,det=a*d-b*c;
 if(!Number.isFinite(det)||Math.abs(det)<.05)throw Error("Deformer บิดหรือยึดจุดนี้มากเกินไป · ใช้ Inspector");
 const dx=(d*delta.x-b*delta.y)/det,dy=(-c*delta.x+a*delta.y)/det,span=Math.max(model.canvas.width,model.canvas.height);
 if(![dx,dy].every(Number.isFinite)||Math.hypot(dx,dy)>span*.25)throw Error("ลากไกลเกินไป · ปรับทีละช่วง");
 const result=probe(model,target,dx,dy);
 if(!result||Math.hypot(result.centre.x-start.centre.x-delta.x,result.centre.y-start.centre.y-delta.y)>Math.max(2,Math.hypot(delta.x,delta.y)*.18))throw Error("จุดจับเปลี่ยนผิดสัดส่วน · ใช้ Inspector");
 const id=target.slice(target.indexOf(":")+1);
 if(start.part)return new MovePart(id,start.part.transform.x+dx,start.part.transform.y+dy);
 const p=model.deformers?.find(d=>d.id===id);if(!p||p.kind==="warp")throw Error("Pivot unavailable");
 return new SetDeformerPivot(id,{x:p.pivot.x+dx,y:p.pivot.y+dy});
}
export class RigHandles{
 private layer=document.getElementById("rigOverlay") as unknown as SVGSVGElement;
 private active=false;
 private stage=document.getElementById("previewStage")!;
 private drawnWidth=-1;private drawnHeight=-1;
 private model:IkiModel|undefined;private target="";
 private drag:{id:number,x:number,y:number,k:number}|undefined;
 constructor(private commit:(delta:Point)=>void){
  // Observe the stable host, not the SVG whose display toggles inside draw().
  // Ignore initial/duplicate notifications so a live pointer target is not detached.
  new ResizeObserver(()=>{
   if(!this.active||!this.model)return;
   const rect=this.stage.getBoundingClientRect();
   if(rect.width===this.drawnWidth&&rect.height===this.drawnHeight)return;
   if(this.drag){const id=this.drag.id;this.drag=undefined;if(this.layer.hasPointerCapture(id))this.layer.releasePointerCapture(id);}
   this.draw();
  }).observe(this.stage);
  this.layer.addEventListener("pointermove",e=>{
   if(!this.drag||e.pointerId!==this.drag.id)return;
   const dot=this.layer.querySelector("#rigGhost");if(dot){dot.setAttribute("cx",String(e.clientX-this.layer.getBoundingClientRect().left));dot.setAttribute("cy",String(e.clientY-this.layer.getBoundingClientRect().top));}
  });
  this.layer.addEventListener("pointerup",e=>{
   const d=this.drag;if(!d||d.id!==e.pointerId)return;this.drag=undefined;
   this.draw();const dx=e.clientX-d.x,dy=e.clientY-d.y;if(Math.hypot(dx,dy)>=3)this.commit({x:dx/d.k,y:-dy/d.k});
  });
  this.layer.addEventListener("pointercancel",()=>{this.drag=undefined;this.draw();});
  this.layer.addEventListener("lostpointercapture",()=>{if(this.drag){this.drag=undefined;this.draw();}});
 }
 update(model:IkiModel|undefined,target:string,active:boolean){
  if(this.drag){const id=this.drag.id;this.drag=undefined;if(this.layer.hasPointerCapture(id))this.layer.releasePointerCapture(id);}
  this.model=model;this.target=target;this.active=active;this.draw();
 }
 private draw(){
  if(this.drag)return;this.layer.replaceChildren();this.layer.style.display=this.active&&this.model?"block":"none";
  if(!this.active||!this.model)return;
  const rect=this.stage.getBoundingClientRect();this.drawnWidth=rect.width;this.drawnHeight=rect.height;
  const k=Math.min(rect.width/this.model.canvas.width,rect.height/this.model.canvas.height);
  if(!(k>0))return;
  let result:ReturnType<typeof probe>;try{result=probe(this.model,this.target);}catch{return;}if(!result)return;
  const px=(x:number)=>rect.width/2+x*k,py=(y:number)=>rect.height/2-y*k;
  const points=result.points,idx=result.part?.mesh?.indices;
  // Selected part only; cap the wireframe to keep tablet interaction cheap.
  if(idx&&idx.length<=18000){
   let path="";for(let n=0;n<idx.length;n+=3){
    const a=idx[n]*2,b=idx[n+1]*2,c=idx[n+2]*2;
    path+="M"+px(points[a]).toFixed(1)+","+py(points[a+1]).toFixed(1)+"L"+px(points[b]).toFixed(1)+","+py(points[b+1]).toFixed(1)+"L"+px(points[c]).toFixed(1)+","+py(points[c+1]).toFixed(1)+"Z";
   }
   this.layer.append(svg("path",{d:path,fill:"none",stroke:"#c4a6ff","stroke-opacity":.65,"stroke-width":.65,"pointer-events":"none"}));
  }
  const x=px(result.centre.x),y=py(result.centre.y);
  if(!Number.isFinite(x)||!Number.isFinite(y))return;
  const dot=svg("circle",{id:"rigHandle",cx:x,cy:y,r:13,fill:"#8257d4",stroke:"white","stroke-width":2,"pointer-events":"all"});
  dot.style.cursor="move";dot.style.touchAction="none";
  dot.addEventListener("pointerdown",e=>{
   if(e.button!==0||this.drag)return;e.preventDefault();
   this.drag={id:e.pointerId,x:e.clientX,y:e.clientY,k};
   this.layer.setPointerCapture(e.pointerId);
   this.layer.append(svg("circle",{id:"rigGhost",cx:x,cy:y,r:13,fill:"none",stroke:"#ffffff","stroke-dasharray":"3 3","pointer-events":"none"}));
  });
  this.layer.append(dot);
 }
}
