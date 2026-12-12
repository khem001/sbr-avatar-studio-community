// Assemble only the upstream editor and the independent playback runtime.
import {readFileSync,writeFileSync,readdirSync,mkdirSync,rmSync,copyFileSync,existsSync} from "node:fs";
import {resolve,dirname} from "node:path";
import {fileURLToPath} from "node:url";
import {execFileSync} from "node:child_process";
const here=dirname(fileURLToPath(import.meta.url));
const pin="8c27475ce235d71b89983daaef537e9bbd74ac64";
if(!process.argv[2])throw Error("Supply pinned disposable upstream checkout");
const upstream=resolve(process.argv[2]);
if(execFileSync("git",["-C",upstream,"rev-parse","HEAD"],{encoding:"utf8"}).trim()!==pin)throw Error("Wrong upstream pin");
const editor=resolve(upstream,"examples/editor/dist-android"),runtime=resolve(here,"../iki-creator/dist-runtime");
const out=resolve(here,"dist-android");
rmSync(out,{recursive:true,force:true});mkdirSync(resolve(out,"assets"),{recursive:true});
function copyEntry(dir,name){
 const src=resolve(dir,name),target=resolve(out,name);
 if(existsSync(target)){
  if(!readFileSync(src).equals(readFileSync(target)))throw Error("Asset collision "+name);
 }else copyFileSync(src,target);
}
for(const [dir,page] of [[editor,"index.html"],[runtime,"runtime.html"]]){
 const html=readFileSync(resolve(dir,page),"utf8");
 if(!html.includes("Content-Security-Policy"))throw Error("Missing page security policy");
 if(!/\.\/assets\/[A-Za-z0-9_.-]+\.js/.test(html))throw Error("Missing local bundle for "+page);
 copyEntry(dir,page);
 for(const entry of readdirSync(resolve(dir,"assets"),{withFileTypes:true})){
  if(entry.isFile()&&/^[A-Za-z0-9_.-]+\.(js|css)$/.test(entry.name))copyEntry(dir,"assets/"+entry.name);
  else throw Error("Unexpected asset "+entry.name);
 }
}
copyFileSync(resolve(upstream,"LICENSE"),resolve(out,"SBR-IKI-LICENSE.txt"));
writeFileSync(resolve(out,"SBR-ANDROID-EDITOR.txt"),pin+"\n");
console.log("Unified Android assets assembled: original editor, runtime, MIT; no legacy Creator bundle or sample images.");
