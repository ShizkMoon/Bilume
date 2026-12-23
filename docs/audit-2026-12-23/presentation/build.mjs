// 构建：把 shell.html 与 sections/*.html 合成单文件 index.html
// 用法：node build.mjs
import { readFileSync, writeFileSync, existsSync } from "node:fs";
import { fileURLToPath } from "node:url";
import { dirname, join } from "node:path";

const root = dirname(fileURLToPath(import.meta.url));
const shell = readFileSync(join(root, "src/shell.html"), "utf8");
const order = JSON.parse(readFileSync(join(root, "src/order.json"), "utf8"));
let body = "";
for (const name of order) {
  const f = join(root, "src/sections", name + ".html");
  if (!existsSync(f)) { console.warn("skip missing", name); continue; }
  body += readFileSync(f, "utf8") + "\n";
}
const out = shell.replace("<!--SECTIONS-->", body);
writeFileSync(join(root, "index.html"), out);
console.log("index.html written", out.length, "bytes");
