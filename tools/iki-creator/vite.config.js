import {defineConfig} from "vite";
import {resolve} from "node:path";
export default defineConfig({base:"./",build:{rollupOptions:{input:{creator:resolve("index.html"),runtime:resolve("runtime.html")}}}});
