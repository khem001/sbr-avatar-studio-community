import {defineConfig} from "vite";
import {resolve} from "node:path";
import {fileURLToPath} from "node:url";
export default defineConfig(()=>({base:"./",resolve:{alias:Object.fromEntries(["editor","engine","format"].map(name=>["@ikijs/"+name,fileURLToPath(new URL("../sbr-mesh-core/packages/"+name+"/src/index.ts",import.meta.url))]))},server:{fs:{allow:[fileURLToPath(new URL("../../",import.meta.url))]}},build:{outDir:"dist-runtime",rollupOptions:{input:{runtime:resolve("runtime.html")}}}}));
