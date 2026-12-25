export const LIMITS: Readonly<{layers:number;parts:number;parameters:number;texturePages:number;side:number;pixels:number;file:number;total:number;model:number;atlas:number}>;
export const RIG_AUTHOR_LIMITS:Readonly<{deformers:number;chains:number;chainOutputs:number;segments:number}>;
export function requireChainBudget(model:import("@ikijs/format").IkiModel,segments:readonly number[]):void;
export function checkSelection(files: File[]): void;
export function pngSize(bytes: ArrayBuffer | Uint8Array<ArrayBuffer>): [number,number];
export function inputBudget(high?:boolean):Readonly<{side:number;pixels:number}>;
export function checkPixels(total:number,w:number,h:number,budget?:Readonly<{side:number;pixels:number}>):number;
export function decodeLayerBase64(encoded:string,maxBytes?:number):Uint8Array<ArrayBuffer>;
export function utf8Length(raw:string):number;
export function readBoundedUtf8(response:Response,cap?:number):Promise<string>;
export function validateModelEnvelope(model:import("@ikijs/format").IkiModel,native?:boolean):void;

export type SplitEntry={sha256:string;bytes:number;width:number;height:number};
export function parseSplitDescriptor(parsed:unknown,parseModel:(input:unknown)=>import("@ikijs/format").IkiModel,high?:boolean):{model:import("@ikijs/format").IkiModel;entries:SplitEntry[]};
export function readSplitTexture(entry:SplitEntry,stopped?:()=>boolean):Promise<Blob>;
export function validateGeometryEnvelope(model:import("@ikijs/format").IkiModel,native?:boolean,budget?:Readonly<{texturePages:number;pixels:number}>):void;
export const SPLIT_LIMITS:Readonly<{texturePages:number;pixels:number}>;
export function splitTextureBudget(high?:boolean):Readonly<{texturePages:number;pixels:number}>;
