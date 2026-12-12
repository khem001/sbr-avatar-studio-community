export const LIMITS: Readonly<{layers:number;parts:number;side:number;pixels:number;file:number;total:number;model:number;atlas:number}>;
export function checkSelection(files: File[]): void;
export function pngSize(bytes: ArrayBuffer): [number,number];
export function inputBudget(high?:boolean):Readonly<{side:number;pixels:number}>;
export function checkPixels(total:number,w:number,h:number,budget?:Readonly<{side:number;pixels:number}>):number;
