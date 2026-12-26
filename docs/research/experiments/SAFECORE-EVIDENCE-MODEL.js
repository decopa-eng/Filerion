"use strict";
// Research-only model. Run: node docs/research/experiments/SAFECORE-EVIDENCE-MODEL.js
function runModel() {
  // Abstract evidence model; no actual filesystem, scheduler, or provider I/O.
  const fields=["journal","targetVerified","targetDurable","targetProtected","sourceVersion","conditionalDelete","authorized","notAliased"];
  function mayDelete(e, omit="") {return fields.filter(k=>k!==omit).every(k=>e[k]===true);}
  let cases=0, denied=0, allowed=0, mutants=0;
  for(let mask=0;mask<256;mask++){
    const e=Object.fromEntries(fields.map((k,i)=>[k,Boolean(mask&(1<<i))]));
    const actual=mayDelete(e);
    if(actual!==(mask===255))throw Error("truth table "+mask);
    actual?allowed++:denied++;cases++;
  }
  for(const k of fields){
    const e=Object.fromEntries(fields.map(x=>[x,x!==k]));
    if(mayDelete(e)||!mayDelete(e,k))throw Error("mutant "+k);
    mutants++;
  }
  for(const k of fields)for(const value of [null,undefined,"unknown",1]){
    const e=Object.fromEntries(fields.map(x=>[x,true]));e[k]=value;
    if(mayDelete(e))throw Error("unknown "+k);cases++;
  }
  const stages=["intent","staged","verified","committed","durable","delete_ack_lost","done"];
  function recover(stage,obs){
    if(stage==="done")return "recorded_complete";
    if(obs.source==="absent"&&stage==="delete_ack_lost"&&obs.target==="expected"&&obs.durable===true&&obs.deleteProof===true)return "reconciled_complete";
    // A restart does not replay a delete, including when the journal is ahead of observation.
    return "hold_reconcile";
  }
  let recovery=0;
  for(const stage of stages)for(const source of ["expected","changed","absent","unknown"])for(const target of ["expected","changed","absent","unknown"])for(const durable of [true,false])for(const deleteProof of [true,false]){
    const result=recover(stage,{source,target,durable,deleteProof});
    const expected=stage==="done"?"recorded_complete":stage==="delete_ack_lost"&&source==="absent"&&target==="expected"&&durable&&deleteProof?"reconciled_complete":"hold_reconcile";
    if(result!==expected)throw Error("recovery");
    recovery++;
  }
  return {guard_cases:cases,boolean_allowed:allowed,boolean_denied:denied,mutants_detected:mutants,recovery_cases:recovery};
}
console.log(JSON.stringify(runModel()));
