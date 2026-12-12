import {defineConfig} from "vite";
import {resolve} from "node:path";
import {fileURLToPath} from "node:url";
export default defineConfig(({mode})=>({base:"./",resolve:{alias:Object.fromEntries(["editor","engine","format"].map(name=>["@ikijs/"+name,fileURLToPath(new URL("../sbr-mesh-core/packages/"+name+"/src/index.ts",import.meta.url))]))},server:{fs:{allow:[fileURLToPath(new URL("../../",import.meta.url))]}},build:{outDir:mode==="sbr-runtime"?"dist-runtime":"dist",rollupOptions:{input:mode==="sbr-runtime"?{runtime:resolve("runtime.html")}:{creator:resolve("index.html"),runtime:resolve("runtime.html")}}}}));
