import type {LayerSetMeasurement,AtlasSource} from "@ikijs/editor";
export function atlasPlan(layers:readonly Pick<LayerSetMeasurement["layers"][number],"role"|"cropW"|"cropH">[],partIds:(role:string)=>readonly string[]): {sources:AtlasSource[];owners:Map<string,string>};
export function atlasBudget(layout:{pageWidth:number;pageHeight:number},side:number,pixels:number):number;
export function planPages(sources:AtlasSource[],pack:typeof import("@ikijs/editor").packAtlas,padding:number,side:number,totalPixels:number,maxPages?:number):{pages:import("@ikijs/editor").AtlasLayout[];pixels:number};
