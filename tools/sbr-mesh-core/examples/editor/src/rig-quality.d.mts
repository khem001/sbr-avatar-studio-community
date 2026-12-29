import type {IkiMesh,IkiModel} from "@ikijs/format";
export function isFlexibleAccessory(role:string):boolean;
export function accessoryMesh(rgba:ArrayLike<number>,width:number,height:number,bbox:{x:number;y:number;w:number;h:number},adaptive?:boolean):IkiMesh;
export function effectiveReviewPose(parameters:Map<string,Pick<import("@ikijs/format").IkiParameter,"min"|"max"|"default">>,values:Record<string,number>):Record<string,number>;
export function facialInteractionPoses(model:IkiModel,ids:{x:string;y:string;gazeX:string;gazeY:string;leftOpen:string;rightOpen:string;leftSmile:string;rightSmile:string;mouthOpen:string;mouthForm:string}):Record<string,number>[];
export function headIntermediatePoses(model:IkiModel,axes:[string,string]):Record<string,number>[];
export function attachmentWarps(source:import("@ikijs/format").IkiPart,part:import("@ikijs/format").IkiPart,axes:string[],multiAnchor?:boolean,contact?:{x:number;y:number;minX:number;maxX:number;root:number}):import("@ikijs/format").IkiWarp[];
export function animalSwayKind(role:string):"ear"|"tail"|null;
export function swayProgress(role:string,y:number,root:number):number;
export function namedChainGroups(roles:string[]):{key:string;body:boolean;ids:string[];directional?:true}[];
export function directionalChainLayout(boxes:{x:number;y:number;width:number;height:number}[]):{pivot:{x:number;y:number};restAngle:number}[];
export function hullOverlapRatio(a:ArrayLike<number>,b:ArrayLike<number>):number;
export function chooseChainRange(parameters:{id:string;min:number;max:number}[],overlapAt:(values:Record<string,number>)=>number):number;
export function newContactExcess(reference:number,current:number):number;
export function namedChainRole(role:string):boolean;
export function articulatedLimbRole(role:string):boolean;
export function limbJointPivots(boxes:{x:number;y:number;width:number;height:number}[]):{x:number;y:number}[];
export function landingParameterIds(model:IkiModel,part:import("@ikijs/format").IkiPart):Set<string>;
export function motionInteractionPoses(model:IkiModel,part:import("@ikijs/format").IkiPart,active:readonly string[]):Record<string,number>[];
export function limbSeamWarp(part:import("@ikijs/format").IkiPart,pivot:{x:number;y:number},parameter:import("@ikijs/format").IkiParameter,sign:number):import("@ikijs/format").IkiWarp;
export function limbMotionPoses(model:IkiModel,groups:string[][],bodyRoll:string):Record<string,number>[];
export function bodyBalancePlan(width:number,legs:{hip:{x:number;y:number};ankle:{x:number;y:number}}[]):{shift:number;angles:number[]};
export function maskEditState(model:IkiModel,targetId:string,mode:"none"|"clip"|"occlusion",sources:string[],parameterId?:string,amounts?:number[]):Pick<import("@ikijs/format").IkiPart,"clip"|"occlusion">;
export function sharedMaskGroup(model:IkiModel,targetId:string):string[];
export function moveLayerBlock(parts:Pick<import("@ikijs/format").IkiPart,"id"|"order">[],ids:string[],direction:"front"|"back"):{id:string;order:number}[];
export function customExpressionChannels(model:IkiModel):import("@ikijs/format").IkiParameter[];
export function customExpressionFromPose(model:IkiModel,id:string,description:string,fadeIn:number,fadeOut:number,pose:Record<string,number>):import("@ikijs/format").IkiExpression;
export function partialKeyforms<T extends import("@ikijs/format").IkiWarp|import("@ikijs/format").IkiGrid2DWarp>(warp:T,neutral:Record<string,number>,operation:"strength"|"insertX"|"insertY",strength?:number,weights?:number[]):T;
export function motionBrushWeights(points:number[],point:number,radius:number,lockRoot?:boolean):number[];
export function mirroredBrushPoint(points:number[],point:number,other:number[]):number|null;
export function edgeSubdivision(mesh:IkiMesh):{mesh:IkiMesh;edges:[number,number][]};
export function transferEdgeAttributes(values:number[],n:number,edges:[number,number][]):number[];
export function eyeRepairGroup(model:IkiModel,side:"L"|"R"):{mask:string;parts:string[]};
export function singleMouthSpeechRepair(model:IkiModel,id:string):boolean;
export function localFoldRepairCandidate(model:IkiModel,id:string,parameter:string,triangle:number,strength:number,parameterY?:string,adjacent?:boolean,eyeSide?:"L"|"R",generatedKind?:"faceInterior"|"singleMouthSpeech"):{candidate:IkiModel;vertices:number[];warps:import("@ikijs/format").IkiPart["warps"];warp2d:import("@ikijs/format").IkiPart["warp2d"]};
export function rectangularCoverage(mesh:IkiMesh,uv:import("@ikijs/format").IkiUvRect):boolean;
export function agentModelReviewPlan(model:IkiModel):{counts:Record<string,number>;channels:{name:string;declared:string[]}[];cases:{name:string;pose:Record<string,number>}[]};

export interface SourceAlphaFootprint {width:number;height:number;bits:Uint8Array;count:number;solid:number}
export function sourceAlphaFootprint(rgba:ArrayLike<number>,width:number,height:number,minAlpha?:number):SourceAlphaFootprint;
export function accessoryRootSamples(rgba:ArrayLike<number>,width:number,height:number,bbox:{x:number;y:number;w:number;h:number},role:string):number[][];
export function bodyContactRole(role:string):boolean;
export function accessoryContact(bands:number[][],parents:[string,SourceAlphaFootprint][],maxAttached?:4|6):{role:string;root:number}|undefined;
export function accessoryContactAnchor(bands:number[][],mask:SourceAlphaFootprint|undefined,bbox:{x:number;y:number;w:number;h:number},root:number):{x:number;y:number;minX:number;maxX:number}|undefined;
export function sourceAlphaOverlap(part:SourceAlphaFootprint,mask:SourceAlphaFootprint):{pixels:number;coverage:number};

export interface SourceSeamProfile {x:number;w:number;band:number;top:Uint8Array;bottom:Uint8Array;topInset:number;bottomInset:number}
export function sourceSeamProfile(rgba:ArrayLike<number>,width:number,height:number,bbox:{x:number;y:number;w:number;h:number}):SourceSeamProfile;
export function sourceSeamCenter(parent:SourceSeamProfile|undefined,child:SourceSeamProfile|undefined):number|null;
export function sourceJointPivots(boxes:{x:number;y:number;width:number;height:number}[],profiles:(SourceSeamProfile|undefined)[],canvasWidth:number):{x:number;y:number}[];

export function limbSeamStops(part:Pick<import("@ikijs/format").IkiPart,"width"|"height"|"transform">,pivot:{x:number;y:number},parameter:Pick<import("@ikijs/format").IkiParameter,"min"|"max"|"default">):number[];

export function bakeAccessoryAttachment(source:import("@ikijs/format").IkiPart,part:import("@ikijs/format").IkiPart,axes:string[],strength:number,multiAnchor:boolean):import("@ikijs/format").IkiWarp[];

export interface SeamMotionLink {source:number;target:number;weight:number;sourceEnd?:number;fraction?:number}
export function suggestInterpolatedSeamLinks(source:import("@ikijs/format").IkiPart,target:import("@ikijs/format").IkiPart,frames?:{source:import("@ikijs/engine").Affine;target:import("@ikijs/engine").Affine}):SeamMotionLink[];
export function transferPartMotion(source:import("@ikijs/format").IkiPart,target:import("@ikijs/format").IkiPart,parameter:string,neutral:number,mode:"seam"|"surface",links:SeamMotionLink[],strength:number,replace:boolean,frames?:{source:import("@ikijs/engine").Affine;target:import("@ikijs/engine").Affine}):import("@ikijs/format").IkiWarp[];

export function suggestSeamLinks(source:import("@ikijs/format").IkiPart,target:import("@ikijs/format").IkiPart,frames?:{source:import("@ikijs/engine").Affine;target:import("@ikijs/engine").Affine}):{source:number;target:number;weight:number}[];
export function connectedMotionBrushWeights(mesh:import("@ikijs/format").IkiMesh,point:number,radius:number,lockRoot?:boolean):number[];

export function fingerRigGroups(roles:string[]):{side:"L"|"R";digit:string;roles:string[]}[];
export function fingerJointPivots(boxes:{x:number;y:number;width:number;height:number}[],profiles:(SourceSeamProfile|undefined)[],canvasWidth:number):{x:number;y:number}[];

export interface RigResourceAudit {unreferencedParameters:{count:number;items:string[]};parametersWithoutGeometryOrPhysicsInput:{count:number;items:string[]};unreferencedTextures:{count:number;items:string[]};unattachedDeformers:{count:number;items:string[]};advisory:true}
export function rigResourceAudit(model:IkiModel):RigResourceAudit;

export function garmentSwayRole(role:string):boolean;

export function handGripReviewPoses(model:IkiModel):Record<string,number>[];

export function hairEmptyMarginPlan(mesh:IkiMesh,rgba:ArrayLike<number>,rect:{x:number;y:number;w:number;h:number},atlasWidth:number,atlasHeight:number):{vertices:number[];indices:number[];removedTriangles:number;removedVertices:number};

export function transferPartGridMotion(source:import("@ikijs/format").IkiPart,target:import("@ikijs/format").IkiPart,neutral:Record<string,number>,mode:"seam"|"surface",links:SeamMotionLink[],strength:number,replace:boolean,frames?:{source:import("@ikijs/engine").Affine;target:import("@ikijs/engine").Affine}):import("@ikijs/format").IkiGrid2DWarp;
