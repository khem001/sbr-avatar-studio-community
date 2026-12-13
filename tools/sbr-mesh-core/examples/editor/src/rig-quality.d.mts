import type {IkiMesh,IkiModel} from "@ikijs/format";
export function isFlexibleAccessory(role:string):boolean;
export function accessoryMesh(rgba:ArrayLike<number>,width:number,height:number,bbox:{x:number;y:number;w:number;h:number}):IkiMesh;
export function headIntermediatePoses(model:IkiModel,axes:[string,string]):Record<string,number>[];
export function attachmentWarps(source:import("@ikijs/format").IkiPart,part:import("@ikijs/format").IkiPart,axes:string[]):import("@ikijs/format").IkiWarp[];
export function animalSwayKind(role:string):"ear"|"tail"|null;
export function swayProgress(role:string,y:number,root:number):number;
export function namedChainGroups(roles:string[]):{key:string;body:boolean;ids:string[];directional?:true}[];
export function directionalChainLayout(boxes:{x:number;y:number;width:number;height:number}[]):{pivot:{x:number;y:number};restAngle:number}[];
