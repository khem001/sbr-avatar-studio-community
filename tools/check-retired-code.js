/* Targeted regression guard for RC2 removals, not a general reachability analyzer. */
const fs=require('node:fs'),path=require('node:path'),assert=require('node:assert/strict');
const root=path.join(__dirname,'../app/src/main');
function walk(dir){return fs.readdirSync(dir,{withFileTypes:true}).flatMap(e=>e.isDirectory()?walk(path.join(dir,e.name)):[path.join(dir,e.name)]);}
const java=walk(path.join(root,'java')).filter(p=>p.endsWith('.java'));
for(const p of java){
 const source=fs.readFileSync(p,'utf8');
 for(const [name,pattern] of [['old diagnostics',/\bcopyDiagnostics\s*\(/],['old encoder selection',/\bhardwareEncoder\s*\(/],['old import bypass',/\bimportMesh\s*\(/],['retired model IDs',/\bbuiltin:(?:miko|aka|midori|sora|ren)\b|\b(?:MIKO|AKA|MIDORI)\b/]]){
  assert(!pattern.test(source),name+' reintroduced in '+path.relative(root,p));
 }
 if(path.basename(p)==='MainActivity.java')assert(!/\bprivate\s+void\s+source\s*\(/.test(source),'retired source button helper');
}
// MobileSAM was deliberately restored as a narrow, pinned local adapter.
// The retired general model manager and other old inference paths remain banned.
const retired=/\b(?:AiModelBank|AiModelCenterActivity|AiModelFiles|ImageAiRuntime|LEGACY_IMAGE_AI|InochiAssets)\b/;
const sam=/\b(?:SamMaskInference|SamMaskMath|SamEmbeddingCache|PinnedSamModels|AnimeMaskInference|AnimeMaskMath|InpaintInference|InpaintMath|LayerPromptPlan|SamLayerBatch|LayerAlphaReview|LayerSourceIdentity|LayerBatchCheckpoint|DepthMath|DepthInference|FaceHintInference|FaceHintMath|BodyHintMath|BodyHintInference|GuidedLayerPlan|SemanticLayerPlan|SemanticInference|HiddenLayerMath|HiddenLayerRepair)\b/;
const samDir=path.join(root,'java/com/sbr/avatar');
const samAllowed=new Set(['SamMaskInference.java','SamMaskMath.java','SamEmbeddingCache.java','PinnedSamModels.java','AnimeMaskInference.java','AnimeMaskMath.java','InpaintInference.java','InpaintMath.java','LayerPromptPlan.java','SamLayerBatch.java','LayerAlphaReview.java','LayerSourceIdentity.java','LayerBatchCheckpoint.java','LayerStructureReview.java','DepthMath.java','DepthInference.java','FaceHintMath.java','FaceHintInference.java','BodyHintMath.java','BodyHintInference.java','GuidedLayerPlan.java','SemanticLayerPlan.java','SemanticInference.java','HiddenLayerMath.java','HiddenLayerRepair.java','ImageCutoutActivity.java'].map(n=>path.join(samDir,n)));
for(const p of java){
 const source=fs.readFileSync(p,'utf8');
 assert(!retired.test(source),'retired image runtime reference in '+path.relative(root,p));
 assert(!sam.test(source)||samAllowed.has(p),'MobileSAM outside the approved local editor boundary: '+path.relative(root,p));
}
const manifest=fs.readFileSync(path.join(root,'AndroidManifest.xml'),'utf8');
assert(!retired.test(manifest)&&!sam.test(manifest),'retired or unapproved AI activity');
for(const p of samAllowed)assert(fs.existsSync(p),'missing pinned MobileSAM path: '+p);
const samAdapter=fs.readFileSync(path.join(samDir,'SamMaskInference.java'),'utf8');
assert(samAdapter.includes('models.verify(true,cancel)')&&samAdapter.includes('models.verify(false,cancel)'),'MobileSAM must verify both models');
assert(samAdapter.includes('synchronized(PinnedSamModels.LOCK)'),'MobileSAM must serialize inference');
const samStore=fs.readFileSync(path.join(samDir,'PinnedSamModels.java'),'utf8');
assert(samStore.includes('SamMaskMath.ENC_SHA')&&samStore.includes('SamMaskMath.DEC_SHA')&&samStore.includes('k.sha.equals(digest(')&&samStore.includes('AnimeMaskMath.SHA')&&samStore.includes('InpaintMath.SHA'),'MobileSAM digest gate missing');
for(const [file,kind] of [['AnimeMaskInference.java','BACKGROUND'],['InpaintInference.java','INPAINT'],['DepthInference.java','DEPTH'],['SemanticInference.java','SEMANTIC']]){
 const s=fs.readFileSync(path.join(samDir,file),'utf8');
 assert(s.includes('models.verify(PinnedSamModels.Kind.'+kind+',cancel)')&&s.includes('synchronized(PinnedSamModels.LOCK)'),'unpinned or concurrent image inference '+file);
}
for(const p of samAllowed)assert(!/\b(?:HttpsURLConnection|HttpURLConnection|DownloadManager)\b/.test(fs.readFileSync(p,'utf8')),'unexpected automatic image model downloader');
for(const p of java){
 const source=fs.readFileSync(p,'utf8'),name=path.basename(p);
 assert(!/\bframeSprite\s*\(/.test(source),'retired PNGTuber framing helper: '+name);
 assert(!/\bLargeRuntimeRenderer\b/.test(source),'retired V2 runtime reference: '+name);
 if(name!=='RendererHost.java'){
  assert(!/\bnew\s+(?:android\.webkit\.)?WebView\s*\(/.test(source),'use RendererHost.create: '+name);
  assert(!/\.loadDataWithBaseURL\s*\(/.test(source),'use RendererHost.load: '+name);
 }
}
for(const p of java){const s=fs.readFileSync(p,'utf8');assert(!/\b(?:fallbackPolling|fallbackSwitch|FALLBACK_SECONDS|inspectLargeTexturePack|inspectLargeTextureUri)\b/.test(s),'retired polling or duplicate inspector in '+path.relative(root,p));}
const model=fs.readFileSync(path.join(root,'java/com/sbr/avatar/ModelLibrary.java'),'utf8');
// Legacy model publication is retired; read-only backup validation remains.
const retiredLibraryWrites=['storeLargeMesh','reviewMesh','editableMesh','localMeshIds','duplicateMesh','storeReviewedMesh','storeMesh'];
for(const n of retiredLibraryWrites){
 assert(!new RegExp('\\b'+n+'\\s*\\(').test(model),'retired library entry: '+n);
 for(const p of java)assert(!new RegExp('\\bModelLibrary\\s*\\.\\s*'+n+'\\b').test(fs.readFileSync(p,'utf8')),'retired library caller: '+path.relative(root,p));
}
assert(model.includes('static String importIki(')&&model.includes('static synchronized String storeIki(')&&model.includes('static String validate(String source)'),'Iki import or backup validator missing');
assert(!fs.existsSync(path.join(samDir,'LargeRuntimeRenderer.java')),'retired V2 live renderer file');
console.log('Retired-code regression guard passed across '+java.length+' Java files');

for(const name of ['starter-sora.svg','starter-ren.svg'])assert(!fs.existsSync(path.join(root,'assets',name)),'retired demo asset '+name);

// Single-engine production boundary. Older helpers still serve the pending Hub migration.
const main=fs.readFileSync(path.join(root,'java/com/sbr/avatar/MainActivity.java'),'utf8');
assert(!/\b(?:openMeshEditor|openLargeCreator|reviewMeshImport|importPngTuber)\s*\(/.test(main),'legacy Studio entry returned');
const image=fs.readFileSync(path.join(root,'java/com/sbr/avatar/ImageCutoutActivity.java'),'utf8');
assert(!/\bopenModelEditor\s*\(/.test(image),'legacy image handoff returned');
const runtime=model.slice(model.indexOf('private static void loadOptions('));
assert(runtime.includes('IkiRuntimeRenderer.load(')&&!/(LargeRuntimeRenderer\.load|RendererHost\.load|PngTuberPack\.html)\s*\(/.test(runtime),'legacy live renderer returned');
assert(!model.includes('new ArrayList<>(Arrays.asList(MESH,DEFAULT,VIOLET,BLUE))'),'legacy built-in catalog returned');

// Retired screens are physically absent, not hidden by UI flags.
const retiredScreens=/\b(?:MeshEditorActivity|LargeTexturePreviewActivity|StudioInspector|ExpressionGallery|LargeMeshCanvas)\b/;
for(const p of java)assert(!retiredScreens.test(fs.readFileSync(p,'utf8')),'retired screen reference: '+path.relative(root,p));
assert(!retiredScreens.test(fs.readFileSync(path.join(root,'AndroidManifest.xml'),'utf8')),'retired screen in manifest');

// Iki-only catalog; a cache miss must never fall back to the legacy preview.
const catalog=fs.readFileSync(path.join(samDir,'ModelLibraryView.java'),'utf8');
assert(!/\b(?:HubPosePreview|editableMesh|libraryPng|benchmarkHtml)\b/.test(catalog),'legacy catalog thumbnail path');
assert(catalog.includes('IkiRemoteEditor.preview(')&&catalog.includes('ThumbnailKey.ofIki('),'Iki thumbnail route missing');

// Retire unused legacy import/export entry points, not shared backup validators.
for(const p of java){
 const source=fs.readFileSync(p,'utf8');
 assert(!/\b(?:importPngTuber|importModel|expressionPngs|libraryPng|exportTemplate|svgFrom)\s*\(/.test(source),'retired model I/O entry: '+path.relative(root,p));
}
const exportPath=model.slice(model.indexOf('static void exportModel('),model.indexOf('static void load(Context'));
assert(exportPath.includes('ikiFile(c,id)')&&exportPath.includes('IkiRuntimeRenderer.verify('),'Iki export verification missing');
assert(!/\b(?:largeMesh|mesh|pngt|exportTemplate|PngTuberPack|LargeRigTexturePack)\b/.test(exportPath),'legacy model export returned');
assert(!/\b(?:requestMeshImport|project\.rig)\b/.test(catalog),'retired catalog action');

// Native Connect must not instantiate the retired Draft renderer or cache.
const queueService=fs.readFileSync(path.join(samDir,'HubQueueService.java'),'utf8');
assert(!/\bpreviewCache\b|HubPosePreview\.capture\s*\(|ModelLibrary\.(?:editableMesh|localMeshIds)\s*\(/.test(queueService),'legacy Connect renderer/catalog route');
assert(queueService.includes('HubDirectEntry.run(')&&queueService.includes('ikiPreviewCache,')&&queueService.includes('Draft รุ่นเก่าเลิกใช้งาน'),'Iki-only Direct preview routing');

// Old benchmark did not measure Iki; Replay must consume stored image evidence only.
for(const p of java)assert(!/\b(?:HubPosePreview|BenchmarkActivity|benchmarkHtml)\b/.test(fs.readFileSync(p,'utf8')),'retired preview/benchmark runtime: '+path.relative(root,p));
assert(!/\bBenchmarkActivity\b/.test(manifest),'retired benchmark screen');
for(const n of ['HubPosePreview.java','BenchmarkActivity.java'])assert(!fs.existsSync(path.join(samDir,n)),'retired runtime file '+n);
const replayActivity=fs.readFileSync(path.join(samDir,'ReplayActivity.java'),'utf8');
assert(replayActivity.includes('ReplayTimeline.savedImages(store.visualRevisions(id))')&&replayActivity.includes('store.readVisual(id,revision)'),'Replay saved-image route missing');
assert(!/\b(?:draftMonitorHtml|captureLocal|RendererHost|WebView)\b/.test(replayActivity),'legacy Replay render fallback');

// Native Monitor is a projection of existing receipts only.
for(const p of java)assert(!/\b(?:LiveRevisionWorkspace|draftMonitorHtml|splitDraftMonitorHtml|meshPage)\b/.test(fs.readFileSync(p,'utf8')),'retired monitor renderer: '+path.relative(root,p));
assert(!fs.existsSync(path.join(samDir,'LiveRevisionWorkspace.java')),'retired monitor workspace');
assert(queueService.includes('LiveCreatorReview.acceptIki('),'native receipt monitor missing');
const monitor=fs.readFileSync(path.join(samDir,'LiveCreatorShell.java'),'utf8');
assert(!/\b(?:WebView|RendererHost|CreatorProjectStore)\b/.test(monitor),'monitor must not load another model');

// Retired renderer files remain only as regression fixtures, never APK assets.
for(const name of ['avatar.html','rig.js','mesh.html','mesh.js']){
 assert(!fs.existsSync(path.join(root,'assets',name)),'retired packaged asset '+name);
 assert(fs.existsSync(path.join(__dirname,'../tests/fixtures/legacy-renderer',name)),'missing historical test fixture '+name);
}
assert(!fs.existsSync(path.join(samDir,'RendererHtml.java')),'retired HTML assembly class');
for(const p of java){
 const source=fs.readFileSync(p,'utf8');
 assert(!/\bRendererHtml\b|["'](?:avatar\.html|rig\.js|mesh\.html|mesh\.js)["']/.test(source),'retired renderer asset route: '+path.relative(root,p));
}

// Check the root-level developer tools, tests and workflow scripts as well as
// app source so an obsolete fixture import cannot break CI after packaging cleanup.
for(const dir of ['tools','tests','.github/workflows']){
 const folder=path.join(__dirname,'..',dir);
 for(const entry of fs.readdirSync(folder,{withFileTypes:true})){
  if(!entry.isFile()||! /\.(?:js|mjs|py|ya?ml)$/.test(entry.name)||entry.name==='check-retired-code.js')continue;
  const source=fs.readFileSync(path.join(folder,entry.name),'utf8');
  assert(!/app\/src\/main\/assets\/(?:mesh\.js|mesh\.html|avatar\.html|rig\.js)|app\/src\/main\/java\/com\/sbr\/avatar\/RendererHtml\.java/.test(source),'obsolete fixture path: '+dir+'/'+entry.name);
 }
}

// Old renderer-only classes are absent from production; historic JVM tests retain their original implementations.
const removedRendererHelpers=["RendererTextureSource","RendererMetrics","BenchmarkFixture","LiveMeshGeometry","LiveRigGraph","RendererTexturePage","LiveMeshDiagram","LiveRigDiagram"];
for(const name of removedRendererHelpers){
 assert(!fs.existsSync(path.join(samDir,name+'.java')),'retired helper file '+name);
 for(const p of java)assert(!new RegExp('\\b'+name+'\\b').test(fs.readFileSync(p,'utf8')),'retired helper reference '+name+': '+path.relative(root,p));
}
assert(!fs.readFileSync(path.join(samDir,'AvatarService.java'),'utf8').includes('sbrTakeRuntimeMetrics'),'obsolete Mesh metrics bridge');

// Old Draft validation remains on the wire, but execution is test-only.
assert(!fs.existsSync(path.join(samDir,'HistoricalDraftExecutor.java')),'historical Draft executor packaged');
for(const p of java)assert(!/\bHistoricalDraftExecutor\b|\bHubDraftCommands\s*\.\s*(?:execute|patch)\s*\(/.test(fs.readFileSync(p,'utf8')),'legacy Draft executor caller: '+path.relative(root,p));
const draftWire=fs.readFileSync(path.join(samDir,'HubDraftCommands.java'),'utf8');
assert(draftWire.includes('static void validateArgs(')&&! /\b(?:execute|patch|persist)\s*\(/.test(draftWire),'legacy Draft executor retained in wire parser');

// Test sources must call the historical fixture, not the retired wire methods.
function checkHistoricalDraftTestReferences(folder){
 for(const entry of fs.readdirSync(folder,{withFileTypes:true})){
  const p=path.join(folder,entry.name);
  if(entry.isDirectory())checkHistoricalDraftTestReferences(p);
  else if(entry.isFile()&&entry.name.endsWith('.java')){
   assert(!/\bHubDraftCommands\s*\.\s*(?:execute|patch)\s*\(/.test(fs.readFileSync(p,'utf8')),'retired Draft test caller: '+path.relative(path.join(__dirname,'..'),p));
  }
 }
}
checkHistoricalDraftTestReferences(path.join(__dirname,'../tests'));

// Legacy editing math has no production owner after Draft executor retirement.
const retiredEditingHelpers=["LargeRigEditing","LargeMeshDrag","HubRigCommands","MeshSelection","MeshTopology","RigMirror","KeyformSheet","HubCreatorAssist","MeshPoseInspector","ModelQualityInspector","LargeWorkspace","RigTexturePack"];
for(const name of retiredEditingHelpers){
 assert(!fs.existsSync(path.join(samDir,name+'.java')),'retired editing helper '+name);
 assert(fs.existsSync(path.join(__dirname,'../tests/fixtures/com/sbr/avatar',name+'.java')),'historical editing fixture missing '+name);
 for(const p of java)assert(!new RegExp('\\b'+name+'\\b').test(fs.readFileSync(p,'utf8')),'retired editing caller '+name+': '+path.relative(root,p));
}
