"use strict";
// Research only; run from repository root: node docs/research/experiments/PALETTE-CONTRAST.js
function probe(p){
 const luminance=h=>{const c=h.slice(1).match(/../g).map(x=>parseInt(x,16)/255).map(x=>x<=.04045?x/12.92:((x+.055)/1.055)**2.4);return c[0]*.2126+c[1]*.7152+c[2]*.0722};
 const pairs=[["primary","darkBackground",false,false],["primary","darkSurface",false,false],["darkForeground","primary",true,true],["accent","darkBackground",true,true],["accent","darkSurface",true,true],["darkMuted","darkSurface",true,true],["darkForeground","darkSurface",true,true],["darkForeground","accent",false,false],["darkBackground","accent",true,true],["metallicSilver","darkBackground",true,true],["primary","amoledBackgroundReference",false,false]];
 const contrast=(a,b)=>(Math.max(a,b)+.05)/(Math.min(a,b)+.05);
 if(contrast(luminance("#000000"),luminance("#FFFFFF"))!==21||contrast(luminance("#FFFFFF"),luminance("#FFFFFF"))!==1)throw Error("reference");
 return pairs.map(([a,b,text,control])=>{const ratio=contrast(luminance(p[a]),luminance(p[b]));if((ratio>=4.5)!==text||(ratio>=3)!==control)throw Error(a+"/"+b);return {foreground:a,background:b,ratio,normalText:ratio>=4.5,nonText:ratio>=3};});
}
const palette = JSON.parse(require("node:fs").readFileSync("assets/branding/palette.json","utf8")).colors;
console.log(JSON.stringify(probe(palette),null,2));
