import type { IkiPart } from "@ikijs/format";
import type { ParameterStore } from "./parameter-store";
type Track=NonNullable<IkiPart["orderTrack"]>;
export function orderOffset(track:Track,value:number):number{
  const s=track.stops;
  if(value<=s[0].value)return s[0].offset;
  for(let i=1;i<s.length;i++)if(value<=s[i].value){
    const a=s[i-1],b=s[i],t=(value-a.value)/(b.value-a.value);
    return a.offset*(1-t)+b.offset*t;
  }
  return s[s.length-1].offset;
}
// Stable model/buffer indices, separate reusable paint traversal.
export class PoseDrawOrder{
  private readonly indices:number[];
  private readonly orders:number[];
  private readonly tracks:{index:number;track:Track;last:number|undefined}[];
  constructor(private readonly parts:readonly IkiPart[]){
    this.indices=parts.map((_,i)=>i);
    this.orders=parts.map(p=>p.order);
    this.tracks=parts.flatMap((p,index)=>p.orderTrack?[{index,track:p.orderTrack,last:undefined}]:[]);
  }
  resolve(params:Pick<ParameterStore,"get">):readonly number[]{
    let dirty=false;
    for(const entry of this.tracks){
      const value=params.get(entry.track.parameter);
      if(value===entry.last)continue;
      entry.last=value;
      const next=this.parts[entry.index].order+orderOffset(entry.track,value);
      if(next!==this.orders[entry.index]){
        this.orders[entry.index]=next;dirty=true;
      }
    }
    if(dirty)this.indices.sort((a,b)=>this.orders[a]-this.orders[b]||a-b);
    return this.indices;
  }
}
