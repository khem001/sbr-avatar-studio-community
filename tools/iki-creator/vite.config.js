import {defineConfig} from "vite";
import {resolve} from "node:path";
export default defineConfig(({mode})=>({base:"./",build:{outDir:mode==="sbr-runtime"?"dist-runtime":"dist",rollupOptions:{input:mode==="sbr-runtime"?{runtime:resolve("runtime.html")}:{creator:resolve("index.html"),runtime:resolve("runtime.html")}}}}));
