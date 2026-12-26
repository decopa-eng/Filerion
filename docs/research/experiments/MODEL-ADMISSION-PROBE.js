"use strict";
// Research-only model, not actual provider authorization.
function testAdmission(){
 const fields=["optIn","grantCurrent","versionCurrent","modelVerified","budgetAvailable","localOnly"];
 const allowed=x=>!!x&&typeof x==="object"&&!Array.isArray(x)&&fields.every(k=>Object.prototype.hasOwnProperty.call(x,k)&&x[k]===true);
 let boolean=0,unknown=0,missing=0,malformed=0;
 for(let mask=0;mask<64;mask++){const obj=Object.fromEntries(fields.map((k,i)=>[k,Boolean(mask&(1<<i))]));if(allowed(obj)!==(mask===63))throw Error("boolean");boolean++}
 const good=Object.fromEntries(fields.map(k=>[k,true]));for(const k of fields){for(const value of [null,undefined,1,"true",{}]){if(allowed({...good,[k]:value}))throw Error("unknown");unknown++}const x={...good};delete x[k];if(allowed(x))throw Error("missing");missing++}
 for(const x of [null,[],true,{},Object.create(good)]){if(allowed(x))throw Error("shape");malformed++}
 return {boolean,unknown,missing,malformed,total:boolean+unknown+missing+malformed};
}
console.log(JSON.stringify(testAdmission()));
