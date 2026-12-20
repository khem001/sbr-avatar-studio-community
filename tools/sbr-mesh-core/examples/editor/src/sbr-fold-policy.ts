import {checkFolds} from "@ikijs/engine";
import {SHUT_BY} from "@ikijs/editor";
import {StandardParameter as P,type IkiModel} from "@ikijs/format";

/** Recognize only a two-stop vertical eye-white closing warp whose neutral
 * offsets vanish and whose closed vertices share a line in each x column.
 * Never classify arbitrary custom meshes, lashes or deformers as compression. */
export function reviewFoldPolicy(model:IkiModel):NonNullable<Parameters<typeof checkFolds>[1]>{
 const scales=new Map<string,string>();
 for(const part of model.parts){
  const id=part.id==="eye_L"?P.EyeOpenLeft:part.id==="eye_R"?P.EyeOpenRight:undefined;
  if(!id||!part.mesh)continue;
  const param=model.parameters.find(p=>p.id===id);
  if(!param||param.min!==0||param.max!==1||param.default!==1)continue;
  const warps=part.warps??[],warp=warps.find(w=>w.parameter===id);
  if(!warp||warp.keyforms.length!==2||warp.keyforms[0].value!==0||warp.keyforms[1].value!==1)continue;
  const vertices=part.mesh.vertices,closed=warp.keyforms[0].offsets,open=warp.keyforms[1].offsets;
  if(closed.length!==vertices.length||open.length!==vertices.length||open.some(v=>v!==0))continue;
  const rows=new Map<number,number>();let valid=true;
  for(let i=0;i<vertices.length;i+=2){
   const x=vertices[i],y=vertices[i+1]+closed[i+1],prior=rows.get(x);
   if(!Number.isFinite(x)||!Number.isFinite(y)||closed[i]!==0||(prior!==undefined&&Math.abs(y-prior)>1.1e-4)){valid=false;break;}
   rows.set(x,y);
  }
  // Require an actual triangulated closure, not a custom diagonal warp.
  const area=(v:number[],i:number,j:number,k:number)=>(v[2*j]-v[2*i])*(v[2*k+1]-v[2*i+1])-(v[2*j+1]-v[2*i+1])*(v[2*k]-v[2*i]);
  const landed=vertices.map((v,i)=>v+closed[i]),indices=part.mesh.indices;
  for(let i=0;valid&&i<indices.length;i+=3){
   const [a,b,c]=indices.slice(i,i+3),rest=area(vertices,a,b,c);
   if(!Number.isFinite(rest)||Math.abs(rest)<1e-10||Math.abs(area(landed,a,b,c)/rest)>.001)valid=false;
  }
  if(valid&&rows.size>1&&indices.length>0)scales.set(part.id,id);
 }
 return {
  expected:(target,_,value)=>target.kind==="part"&&SHUT_BY.has(target.id)&&value(SHUT_BY.get(target.id)!)<=.001,
  collapseScale:(target,_,value)=>{
   const id=target.kind==="part"?scales.get(target.id):undefined;
   return id?Math.max(.001,Math.min(1,value(id))):1;
  }
 };
}
