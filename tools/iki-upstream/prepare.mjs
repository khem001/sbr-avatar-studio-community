// Build-time adapter for the ORIGINAL Iki browser editor, not a new rig engine.
// Run against a disposable checkout, never against the owner's source checkout.
import {readFileSync,copyFileSync,cpSync,existsSync} from "node:fs";
import {resolve} from "node:path";
import {fileURLToPath} from "node:url";
const project=resolve(fileURLToPath(new URL("../../",import.meta.url)));
const root=resolve(process.argv[2]??"");
const pin="8c27475ce235d71b89983daaef537e9bbd74ac64";
const core=resolve(project,"tools/sbr-mesh-core");
if(!process.argv[2]||root!==resolve(project,"upstream-iki")||existsSync(root))throw Error("Use a fresh disposable upstream-iki directory in this repository");
if(readFileSync(resolve(core,"UPSTREAM.txt"),"utf8").trim()!==pin)throw Error("Wrong SBR core provenance");
cpSync(core,root,{recursive:true,errorOnExist:true,force:false});
for(const [name,version] of Object.entries({editor:"0.41.0",engine:"0.15.0",format:"0.15.0"})){
 const pkg=JSON.parse(readFileSync(resolve(root,"packages",name,"package.json"),"utf8"));
 if(pkg.version!==version)throw Error("Unexpected Iki "+name+" version");
}
const base=resolve(root,"examples/editor");
copyFileSync(fileURLToPath(new URL("../iki-creator/limits.mjs",import.meta.url)),resolve(base,"src/sbr-limits.mjs"));
// Reuse SBR layer and rig utilities from their single maintained source.
for (const name of ["layer-pipeline.ts","atlas-plan.mjs","keyform-edit.ts","chain-edit.ts","chain-author.ts","rig-quality.mjs"]) {
 const destination=resolve(base,"src",name);
 copyFileSync(fileURLToPath(new URL("../iki-creator/"+name,import.meta.url)),destination);
}
copyFileSync(resolve(base,"src/sbr-limits.mjs"),resolve(base,"src/limits.mjs"));
copyFileSync(resolve(base,"src/sbr-limits.d.mts"),resolve(base,"src/limits.d.mts"));
copyFileSync(resolve(root,"LICENSE"),resolve(base,"SBR-IKI-LICENSE.txt"));
console.log("Prepared single local SBR Mesh core/editor workspace.");
