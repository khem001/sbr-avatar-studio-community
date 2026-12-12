export const LIMITS: Readonly<{layers:number;parts:number;parameters:number;texturePages:number;side:number;pixels:number;file:number;total:number;model:number;atlas:number}>;
export function checkSelection(files: File[]): void;
export function pngSize(bytes: ArrayBuffer): [number,number];
export function inputBudget(high?:boolean):Readonly<{side:number;pixels:number}>;
export function checkPixels(total:number,w:number,h:number,budget?:Readonly<{side:number;pixels:number}>):number;
export function utf8Length(raw:string):number;
export function readBoundedUtf8(response:Response,cap?:number):Promise<string>;
export function validateModelEnvelope(model:import("@ikijs/format").IkiModel,native?:boolean):void;
