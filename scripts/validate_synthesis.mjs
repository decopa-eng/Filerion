// Planning-baseline validator; no network or mutations. Node standard library.
import {readFileSync} from "node:fs";
import {fileURLToPath} from "node:url";
import {resolve,dirname} from "node:path";
function validate(d){
 const ck=(v,m)=>{if(!v)throw Error(m)},non=v=>typeof v==="string"&&!!v.trim(),list=v=>Array.isArray(v)&&v.length>0&&new Set(v).size===v.length&&v.every(non),same=(a,b)=>Array.isArray(a)&&Array.isArray(b)&&a.length===b.length&&new Set(a).size===a.length&&a.every(k=>b.includes(k));
 const idx=(rows,key,label)=>{ck(Array.isArray(rows),"shape "+label);const m=new Map();for(const x of rows){ck(x&&non(x[key])&&!m.has(x[key]),"duplicate/invalid "+label);m.set(x[key],x)}return m};
 const Q=idx(d.requirements.requirements,"id","REQ"),T=idx(d.tests.tests,"id","TST"),F=idx(d.findings.findings,"id","FIND"),S=idx(d.sources.sources,"id","SRC"),P=idx(d.topics.topics,"id","R"),W=idx(d.packages.packages,"id","WP"),M=idx(d.architecture.modules,"id","module"),O=idx(d.architecture.ownership,"area","owner"),A=idx([...d.features.features,...d.features.core],"id","area"),X=idx(d.trace.mappings,"finding","mapping");
 const range=(prefix,n,start=1)=>Array.from({length:n},(_,i)=>prefix+String(i+start).padStart(2,"0"));
 ck(same([...A.keys()],[...range("FLR-",40),...range("CORE-",16)])&&same([...W.keys()],range("WP-",14,0))&&same([...P.keys()],range("R-",21)),"inventory");
 ck(d.requirements.status==="accepted_planning_baseline"&&d.tests.status==="planned_not_executed"&&d.architecture.status==="accepted_logical_baseline"&&d.trace.status==="accepted_mapping_not_resolution","planning baseline state");
 ck(O.size===A.size&&X.size===F.size,"coverage size");
 for(const [id,o] of O)ck(A.has(id)&&W.has(o.phase)&&M.has(o.component)&&["MUST","SHOULD","COULD","DEFER","REJECT"].includes(o.priority),"owner "+id);
 for(const [id,q] of Q){ck(/^REQ-\d{3,}$/.test(id),"REQ namespace");const o=O.get(q.area);ck(o&&W.has(q.phase)&&M.has(q.component)&&q.status==="proposed"&&["MUST","SHOULD","COULD","DEFER","REJECT"].includes(q.priority),"requirement shape "+id);ck(non(q.behavior)&&non(q.precondition)&&non(q.failure_policy),"requirement text "+id);ck(list(q.research)&&q.research.every(k=>P.has(k))&&Array.isArray(q.source_refs)&&q.source_refs.every(k=>S.has(k)),"source/research "+id);ck(Array.isArray(q.finding_ids)&&q.finding_ids.every(k=>F.has(k)),"finding ref "+id);
 if(q.kind==="feature_slice")ck(!q.finding_ids.length&&q.priority===o.priority&&q.phase===o.phase&&q.component===o.component&&same(q.research,A.get(q.area).research),"feature owner "+id);else ck(["critical_fault","risk_regression","planning_regression"].includes(q.kind)&&q.finding_ids.length===1&&q.priority==="MUST","risk kind "+id);
 const direct=q.finding_ids.length?(F.get(q.finding_ids[0]).evidence||[]):[];ck(same(q.source_refs,direct),"direct provenance "+id);
 const exact=[...S.values()].filter(x=>x.features.includes(q.area)&&x.topics.some(k=>q.research.includes(k))).map(x=>x.id),top=[...S.values()].filter(x=>x.topics.some(k=>q.research.includes(k))).map(x=>x.id),p=q.provenance;
 ck(p&&p.status==="context_not_qualification"&&p.direct_finding_evidence===(direct.length?"recorded_in_finding":"none_recorded")&&p.context_kind===(exact.length?"area_and_topic":"topic_only")&&list(p.context_refs)&&same(p.context_refs,exact.length?exact:top),"context provenance "+id);
 ck(list(q.test_ids)&&q.test_ids.every(k=>T.get(k)?.req_ids.includes(id)),"forward test "+id);}
 for(const [id,t] of T){ck(/^TST-\d{3,}$/.test(id),"TST namespace");ck(t.status==="not_run"&&Array.isArray(t.evidence)&&!t.evidence.length,"unexecuted test "+id);ck(list(t.req_ids)&&t.req_ids.every(k=>Q.get(k)?.test_ids.includes(id)&&Q.get(k).phase===t.phase&&Q.get(k).kind===t.kind),"reverse test "+id);ck(non(t.fixture)&&list(t.steps)&&non(t.expected),"test text "+id);if(t.kind==="critical_fault"){const p=t.protocol;ck(p&&p.status==="specified_not_run"&&list(p.setup)&&list(p.actions)&&list(p.assertions)&&list(p.evidence_required)&&list(p.qualification_packages)&&p.qualification_packages.every(k=>W.has(k))&&p.qualification_packages.includes("WP-11"),"critical protocol "+id)}}
 for(const [id,f] of F){const x=X.get(id),q=x&&Q.get(x.requirement),t=x&&T.get(x.test);ck(x&&q&&t&&q.finding_ids.includes(id)&&t.req_ids.includes(q.id)&&q.test_ids.includes(t.id)&&q.research.includes(f.research)&&q.area===(f.feature||"CORE-16"),"mapping "+id);ck(x.severity===f.severity&&x.source_status===f.status&&x.disposition===(f.status==="resolved_planning"?"planning_regression":"open_pending_evidence"),"finding status "+id);ck(q.kind===(f.severity==="critical"?"critical_fault":f.status==="resolved_planning"?"planning_regression":"risk_regression"),"finding risk "+id);}
 for(const [id] of A)ck([...Q.values()].some(q=>q.area===id&&q.kind==="feature_slice"),"uncovered area "+id);
 for(const [id,q] of Q)if(q.finding_ids.length)ck(X.get(q.finding_ids[0])?.requirement===id,"unmapped risk "+id);
 function dag(m,label){const done=new Set(),active=new Set();function walk(k){ck(m.has(k)&&!active.has(k),"cycle/unknown "+label+" "+k);if(done.has(k))return;active.add(k);const deps=m.get(k).depends_on;ck(Array.isArray(deps)&&new Set(deps).size===deps.length,"dependency shape "+k);for(const x of deps)walk(x);active.delete(k);done.add(k)}for(const k of m.keys())walk(k)}
 dag(M,"module");dag(W,"work");dag(P,"research");const b=d.architecture.boundaries;
 ck(b?.mutation?.orchestrator==="safecore"&&b.mutation.wiring==="app"&&b.mutation.access==="private_injected_only"&&same(b.mutation.raw_adapter_ports,["storage","network","cloud"])&&b.authorization==="policy"&&b.durable_intent==="journal"&&b.resource_budget==="resources"&&b.test_only==="quality","mutation boundary");
 ck(same(M.get("app").depends_on,[...M.keys()].filter(k=>!["app","quality"].includes(k))),"composition wiring");
 for(const [id,m] of M)if(id!=="quality")ck(!m.depends_on.includes("quality"),"runtime quality dependency");
 for(const id of ["explorer","archives","tools","expert","vault","backup","sync"])ck(M.get(id)?.depends_on.includes("safecore"),"mutation edge "+id);
 for(const id of ["explorer","archives","tools","expert","vault","backup","sync","intelligence","preview","search","tasks"])ck(!M.get(id)?.depends_on.some(k=>b.mutation.raw_adapter_ports.includes(k)),"raw adapter edge "+id);
 ck(same(W.get("WP-02").depends_on,["WP-01"])&&W.get("WP-03").depends_on.includes("WP-02")&&same(W.get("WP-13").depends_on,["WP-03"])&&W.get("WP-04").depends_on.includes("WP-13"),"replan edges");
 function anc(k,target){return W.get(k).depends_on.some(x=>x===target||anc(x,target))}for(let i=4;i<=12;i++)ck(anc("WP-"+String(i).padStart(2,"0"),"WP-13"),"gate bypass");
 ck(W.get("WP-01").status==="accepted"&&W.get("WP-02").status==="accepted"&&W.get("WP-02").acceptance_record==="docs/project/RESEARCH-REPLAN-DECISION.md"&&P.get("R-20").status==="accepted"&&P.get("R-20").closure_record==="docs/research/closures/R-20.md"&&W.get("WP-03").status==="accepted"&&W.get("WP-03").acceptance_record==="docs/project/FOUNDATION-EXECUTION.md"&&W.get("WP-03").accepted_commit==="875e5cddb2d321b95f4df293d0d896347bddfdb0"&&W.get("WP-03").evidence_record==="docs/quality/FOUNDATION-BUILD-52017265260.json"&&W.get("WP-13").status==="accepted"&&W.get("WP-13").acceptance_record==="docs/project/POST-FOUNDATION-REPLAN.md"&&W.get("WP-13").reviewed_commit===W.get("WP-03").accepted_commit&&W.get("WP-13").plan_revision==="3.0"&&W.get("WP-00").status==="accepted"&&W.get("WP-04").start_record==="docs/project/UNIVERSALFS-EXECUTION.md","planning phase gate");
 const safe=W.get("WP-04"),e=d.safeCoreEvidence;
 ck(["in_progress","accepted"].includes(safe.status),"SafeCore phase state");
 if(safe.status==="accepted"){
   ck(safe.acceptance_record==="docs/project/WP04-SOFTWARE-REVIEW.md"&&safe.accepted_commit==="8c0ff005de250cf6690e91627fa28b920af7059b"&&safe.evidence_record==="docs/quality/UNIVERSALFS-BUILD-52036312361.json"&&safe.acceptance_scope==="bounded SAF/new-document copy, private recovery and host contracts; no destructive provider, runtime or release qualification","SafeCore acceptance record");
   ck(e?.commit===safe.accepted_commit&&e.run_id===52036312361&&e.job_id===160894955873&&e.conclusion==="success"&&e.unit_tests?.tests===258&&e.unit_tests.failures===0&&e.unit_tests.errors===0&&e.unit_tests.skipped===0&&e.permissions===0&&e.debug_signature_verified===true&&e.device_runtime==="not_run"&&e.release==="not_run"&&e.dependency_adoption===false,"SafeCore evidence");
 }
 ck(W.get("WP-05").depends_on.includes("WP-04"),"Explorer gate bypass");
 const explorer=W.get("WP-05"),xe=d.explorerEvidence;
 ck(W.get("WP-06").depends_on.includes("WP-05"),"Professional Explorer gate bypass");
 if(explorer.status==="accepted"){
   ck(explorer.acceptance_record==="docs/project/WP05-SOFTWARE-REVIEW.md"&&explorer.accepted_commit==="47507f4f8d1ebf00b2a7111a3cc2d0d68f2212ca"&&explorer.evidence_record==="docs/quality/EXPLORER-BUILD-52039927165.json"&&explorer.acceptance_scope==="bounded Core Explorer navigation, selection, panes and explicit empty-target copy UX; no destructive, runtime or release qualification","Explorer acceptance record");
   ck(xe?.commit===explorer.accepted_commit&&xe.run_id===52039927165&&xe.job_id===160906022078&&xe.conclusion==="success"&&xe.unit_tests?.tests===314&&xe.unit_tests.failures===0&&xe.unit_tests.errors===0&&xe.unit_tests.skipped===0&&xe.permissions===0&&xe.debug_signature_verified===true&&xe.device_runtime==="not_run"&&xe.release==="not_run"&&xe.dependency_adoption===false,"Explorer evidence");
 }
 const professional=W.get("WP-06"),pe=d.professionalEvidence;
 ck(W.get("WP-07").depends_on.includes("WP-04")&&W.get("WP-07").depends_on.includes("WP-05"),"Connect gate bypass");
 if(professional.status==="accepted"){
   ck(professional.acceptance_record==="docs/project/WP06-SOFTWARE-REVIEW.md"&&professional.accepted_commit==="be0a3180a5cf904b086ac96a0dc73c8a4cd52b96"&&professional.evidence_record==="docs/quality/PROFESSIONAL-BUILD-52044969519.json"&&professional.acceptance_scope==="bounded ZIP metadata/preview, draft save-copy, batch dry-run, current-folder duplicate and storage analysis; no destructive, runtime or release qualification","Professional Explorer acceptance record");
   ck(pe?.commit===professional.accepted_commit&&pe.run_id===52044969519&&pe.job_id===160922287067&&pe.conclusion==="success"&&pe.unit_tests?.tests===387&&pe.unit_tests.failures===0&&pe.unit_tests.errors===0&&pe.unit_tests.skipped===0&&pe.permissions===0&&pe.debug_signature_verified===true&&pe.device_runtime==="not_run"&&pe.release==="not_run"&&pe.dependency_adoption===false,"Professional Explorer evidence");
 }
 const connect=W.get("WP-07"),ce=d.connectEvidence;
 if(["in_progress","accepted"].includes(connect.status))ck(connect.start_record==="docs/project/CONNECT-EXECUTION.md","Connect start record");
 if(connect.status==="accepted"){
   ck(connect.acceptance_record==="docs/project/WP07-SOFTWARE-REVIEW.md"&&connect.accepted_commit==="bd3b1b675b29efcd5dd1eba7e1b1c228854e2c20"&&connect.evidence_record==="docs/quality/CONNECT-BUILD-52247847975.json"&&connect.acceptance_scope==="bounded platform HTTPS/WebDAV and paired private transfer host contracts, separate permission-gated Connect debug APK; isolated SMB/SFTP/FTPS experiments only; no production network activation, dependency adoption, full feature, device or release qualification","Connect acceptance record");
   ck(ce?.commit===connect.accepted_commit&&ce.run_id===52247847975&&ce.job_id===161571961587&&ce.conclusion==="success"&&ce.unit_tests?.tests===664&&ce.unit_tests.failures===0&&ce.unit_tests.errors===0&&ce.unit_tests.skipped===0&&ce.unit_test_reports===72&&ce.permissions===0&&ce.debug_signature_verified===true&&ce.lint==="passed"&&ce.device_runtime==="not_run"&&ce.release==="not_run"&&ce.dependency_adoption===false&&ce.planning_run===52247847988&&ce.planning_conclusion==="success","Connect evidence");
   const candidate=ce.connect_candidate;
   ck(candidate?.commit===connect.accepted_commit&&candidate.package==="com.decopa.filerion.connecttest"&&same(candidate.permissions,["android.permission.INTERNET","android.permission.ACCESS_LOCAL_NETWORK"])&&candidate.lint==="passed"&&candidate.debug_signature_verified===true&&candidate.device_runtime==="not_run"&&candidate.release==="not_run"&&candidate.dependency_adoption===false,"Connect candidate boundary");
 }
 const vault=W.get("WP-08"),ve=d.vaultEvidence,va=d.vaultAdapter,vp=d.vaultPublisher;
 ck(same(vault.depends_on,["WP-04"])&&same(W.get("WP-09").depends_on,["WP-07","WP-08"])&&same(W.get("WP-10").depends_on,["WP-05","WP-08"]),"Vault gate bypass");
 if(["in_progress","accepted"].includes(vault.status))ck(vault.start_record==="docs/project/VAULT-EXECUTION.md","Vault start record");
 if(vault.status==="accepted"){
   ck(vault.acceptance_record==="docs/project/WP08-SOFTWARE-REVIEW.md"&&vault.accepted_commit==="fa3c7895b29f4b986562010f9afad5d3e9c620fe"&&vault.evidence_record==="docs/quality/VAULT-BUILD-52254709151.json"&&vault.acceptance_scope==="bounded key lifecycle, portable recovery and authenticated inventory/backup contracts, read-only backup inspection, isolated streaming and restore candidate only; no production Vault activation, dependency or format admission, full feature, device or release qualification","Vault acceptance record");
   ck(ve?.commit===vault.accepted_commit&&ve.run_id===52254709151&&ve.job_id===161593966078&&ve.conclusion==="success"&&ve.unit_tests?.tests===665&&ve.unit_tests.failures===0&&ve.unit_tests.errors===0&&ve.unit_tests.skipped===0&&ve.unit_test_reports===72&&ve.permissions===0&&ve.debug_signature_verified===true&&ve.lint==="passed"&&ve.device_runtime==="not_run"&&ve.release==="not_run"&&ve.dependency_adoption===false&&ve.planning_run===52254709181&&ve.planning_conclusion==="success","Vault evidence");
   const candidate=d.thirdParty.components.find(x=>x.id==="DEP-012");
   ck(candidate?.adopted===false&&candidate.status==="research_candidate"&&va?.commit==="ca48c5992a25ca428c805658116f43541c84c18a"&&va.run_id===52246195213&&va.job_id===161566716267&&va.conclusion==="success"&&va.tests===3&&va.errors===0&&va.failures===0&&va.skipped===0&&va.android_compile==="passed"&&va.legacy_interop==="passed"&&va.android_runtime==="not_run"&&va.dependency_adoption===false&&va.license_clearance===false&&va.publisher_trust_verified===false&&vp?.run_id===52231489453&&vp.verified_binary_and_source_pairs===0&&vp.strict_signature_acceptance===false&&vp.full_closure===false&&vp.dependency_adoption===false,"Vault candidate boundary");
 }
 const sync=W.get("WP-09"),se=d.syncEvidence,expert=W.get("WP-10");
 if(["in_progress","accepted"].includes(sync.status))ck(sync.start_record==="docs/project/SYNC-EXECUTION.md","Sync start record");
 if(sync.status==="accepted"){
   ck(sync.acceptance_record==="docs/project/WP09-SOFTWARE-REVIEW.md"&&sync.accepted_commit==="65aadd91cd8ba2facaed38a9446f6a07a9ac600c"&&sync.evidence_record==="docs/quality/SYNC-BUILD-52262391889.json"&&sync.acceptance_scope==="bounded offline sync comparison, local checkpoint/index, PKCE and provider evidence contracts, explicit read-only document comparison; no live provider OAuth/token persistence, sync execution, deletion, restore, dependency adoption, device or release qualification","Sync acceptance record");
   ck(se?.commit===sync.accepted_commit&&se.run_id===52262391889&&se.job_id===161619694718&&se.conclusion==="success"&&se.unit_tests?.tests===681&&se.unit_tests.failures===0&&se.unit_tests.errors===0&&se.unit_tests.skipped===0&&se.unit_test_reports===78&&se.permissions===0&&se.debug_signature_verified===true&&se.lint==="passed"&&se.device_runtime==="not_run"&&se.release==="not_run"&&se.dependency_adoption===false&&se.planning_run===52262391844&&se.planning_conclusion==="success","Sync evidence");
   const candidate=se.connect_candidate;
   ck(candidate?.commit===sync.accepted_commit&&candidate.package==="com.decopa.filerion.connecttest"&&same(candidate.permissions,["android.permission.INTERNET","android.permission.ACCESS_LOCAL_NETWORK"])&&candidate.lint==="passed"&&candidate.debug_signature_verified===true&&candidate.device_runtime==="not_run"&&candidate.release==="not_run"&&candidate.dependency_adoption===false,"Sync candidate boundary");
 }
 if(["in_progress","accepted"].includes(expert.status))ck(expert.start_record==="docs/project/EXPERT-EXECUTION.md","Expert start record");
 const qe=W.get("WP-11"),ee=d.expertEvidence;
 ck(same(qe.depends_on,["WP-04","WP-05","WP-06","WP-07","WP-08","WP-09","WP-10"])&&same(W.get("WP-12").depends_on,["WP-11"]),"Qualification gate bypass");
 if(expert.status==="accepted"){
   ck(expert.acceptance_record==="docs/project/WP10-SOFTWARE-REVIEW.md"&&expert.accepted_commit==="485e40389920d4d6fd70edd52a855a072ba6dd9b"&&expert.evidence_record==="docs/quality/EXPERT-BUILD-52268494488.json"&&expert.acceptance_scope==="bounded read-only HEX, SQLite main-file header, APK archive layout, selected Git HEAD and metadata-only rule previews; no full binary/database/package/repository editing, signature validation, installer, automation execution, root/ADB, device or release qualification","Expert acceptance record");
   ck(ee?.commit===expert.accepted_commit&&ee.run_id===52268494488&&ee.job_id===161640620015&&ee.conclusion==="success"&&ee.unit_tests?.tests===693&&ee.unit_tests.failures===0&&ee.unit_tests.errors===0&&ee.unit_tests.skipped===0&&ee.unit_test_reports===83&&ee.permissions===0&&ee.debug_signature_verified===true&&ee.lint==="passed"&&ee.device_runtime==="not_run"&&ee.release==="not_run"&&ee.dependency_adoption===false&&ee.planning_run===52268494580&&ee.planning_conclusion==="success","Expert evidence");
   const candidate=ee.connect_candidate;
   ck(candidate?.commit===expert.accepted_commit&&candidate.package==="com.decopa.filerion.connecttest"&&same(candidate.permissions,["android.permission.INTERNET","android.permission.ACCESS_LOCAL_NETWORK"])&&candidate.lint==="passed"&&candidate.debug_signature_verified===true&&candidate.device_runtime==="not_run"&&candidate.release==="not_run"&&candidate.dependency_adoption===false,"Expert candidate boundary");
 }
 if(["in_progress","accepted"].includes(qe.status))ck(qe.start_record==="docs/project/QUALIFICATION-EXECUTION.md","Qualification start record");
 for(const [id,w] of W){
   ck(["pending","in_progress","accepted","blocked","deferred"].includes(w.status),"work status "+id);
   if(["accepted","in_progress"].includes(w.status))ck(w.depends_on.every(k=>W.get(k).status==="accepted"),"unaccepted prerequisite "+id);
 }
 ck(same(P.get("R-20").depends_on,[...P.keys()].filter(k=>k!=="R-20"))&&[...P.values()].filter(x=>x.status==="accepted").length===21,"research gate");
 return {requirements:Q.size,tests:T.size,findings:F.size,areas:A.size,modules:M.size,critical:[...T.values()].filter(t=>t.kind==="critical_fault").length,context_only:[...Q.values()].filter(q=>!q.source_refs.length).length,topic_only:[...Q.values()].filter(q=>q.provenance.context_kind==="topic_only").length,product_tests_passed:0};
}
function negative(d){
 const cases=[
 ["duplicate-test","duplicate/invalid TST",x=>x.tests.tests.push({...x.tests.tests[0]})],
 ["req-as-test-id","forward test",x=>{x.tests.tests[0].id=x.requirements.requirements[0].id}],
 ["missing-test","forward test",x=>x.tests.tests.shift()],
 ["broken-link","forward test",x=>{x.tests.tests[0].req_ids=["REQ-002"]}],
 ["invented-source","source/research",x=>x.requirements.requirements[0].source_refs.push("SRC-999999")],
 ["context-as-direct","direct provenance",x=>x.requirements.requirements[0].source_refs.push(x.requirements.requirements[0].provenance.context_refs[0])],
 ["missing-context","context provenance",x=>{x.requirements.requirements[0].provenance.context_refs=[]}],
 ["context-promoted","context provenance",x=>{x.requirements.requirements[0].provenance.status="verified"}],
 ["unknown-component","requirement shape",x=>{x.requirements.requirements[0].component="ghost"}],
 ["priority-drift","feature owner",x=>{x.requirements.requirements[0].priority="DEFER"}],
 ["critical-downgrade","risk kind",x=>{x.requirements.requirements.find(q=>q.kind==="critical_fault").priority="COULD"}],
 ["fabricated-pass","unexecuted test",x=>{x.tests.tests[0].status="passed"}],
 ["fabricated-evidence","unexecuted test",x=>x.tests.tests[0].evidence.push("unverified")],
 ["missing-protocol","critical protocol",x=>{delete x.tests.tests.find(t=>t.kind==="critical_fault").protocol}],
 ["missing-assertion","critical protocol",x=>{x.tests.tests.find(t=>t.kind==="critical_fault").protocol.assertions=[]}],
 ["finding-status-drift","finding status",x=>{x.trace.mappings[0].source_status="resolved_planning"}],
 ["missing-mapping","coverage size",x=>x.trace.mappings.pop()],
 ["module-cycle","cycle/unknown module",x=>x.architecture.modules.find(m=>m.id==="contracts").depends_on.push("app")],
 ["runtime-quality","runtime quality dependency",x=>x.architecture.modules.find(m=>m.id==="preview").depends_on.push("quality")],
 ["missing-wiring","composition wiring",x=>{const m=x.architecture.modules.find(m=>m.id==="app");m.depends_on=m.depends_on.filter(k=>k!=="safecore")}],
 ["raw-mutation-edge","raw adapter edge",x=>x.architecture.modules.find(m=>m.id==="explorer").depends_on.push("storage")],
 ["gate-bypass","replan edges",x=>{x.packages.packages.find(w=>w.id==="WP-04").depends_on=["WP-03"]}],
 ["missing-foundation-evidence","planning phase gate",x=>{delete x.packages.packages.find(w=>w.id==="WP-03").evidence_record}],
 ["unaccepted-post-foundation","planning phase gate",x=>{x.packages.packages.find(w=>w.id==="WP-13").status="pending"}],
 ["wrong-foundation-revision","planning phase gate",x=>{x.packages.packages.find(w=>w.id==="WP-13").reviewed_commit="wrong"}],
 ["missing-test-text","test text",x=>{x.tests.tests[0].expected=""}],
 ["missing-replan-decision","planning phase gate",x=>{delete x.packages.packages.find(w=>w.id==="WP-02").acceptance_record}],
 ["unaccepted-research","planning phase gate",x=>{x.topics.topics.find(r=>r.id==="R-20").status="in_progress"}],
 ["missing-safecore-evidence","SafeCore acceptance record",x=>{delete x.packages.packages.find(w=>w.id==="WP-04").evidence_record}],
 ["wrong-safecore-evidence","SafeCore evidence",x=>{x.safeCoreEvidence.commit="wrong"}],
 ["fabricated-safecore-device-pass","SafeCore evidence",x=>{x.safeCoreEvidence.device_runtime="passed"}],
 ["unaccepted-safecore","unaccepted prerequisite WP-05",x=>{x.packages.packages.find(w=>w.id==="WP-04").status="in_progress"}],
 ["explorer-gate-bypass","Explorer gate bypass",x=>{x.packages.packages.find(w=>w.id==="WP-05").depends_on=["WP-13"]}],
 ["missing-explorer-evidence","Explorer acceptance record",x=>{delete x.packages.packages.find(w=>w.id==="WP-05").evidence_record}],
 ["wrong-explorer-evidence","Explorer evidence",x=>{x.explorerEvidence.commit="wrong"}],
 ["fabricated-explorer-device-pass","Explorer evidence",x=>{x.explorerEvidence.device_runtime="passed"}],
 ["unaccepted-explorer","unaccepted prerequisite WP-06",x=>{x.packages.packages.find(w=>w.id==="WP-05").status="in_progress"}],
 ["professional-explorer-gate-bypass","Professional Explorer gate bypass",x=>{x.packages.packages.find(w=>w.id==="WP-06").depends_on=["WP-04"]}],
 ["missing-professional-evidence","Professional Explorer acceptance record",x=>{delete x.packages.packages.find(w=>w.id==="WP-06").evidence_record}],
 ["wrong-professional-evidence","Professional Explorer evidence",x=>{x.professionalEvidence.commit="wrong"}],
 ["fabricated-professional-device-pass","Professional Explorer evidence",x=>{x.professionalEvidence.device_runtime="passed"}],
 ["connect-gate-bypass","Connect gate bypass",x=>{x.packages.packages.find(w=>w.id==="WP-07").depends_on=["WP-05"]}],
 ["connect-missing-start","Connect start record",x=>{delete x.packages.packages.find(w=>w.id==="WP-07").start_record}],
 ["connect-missing-acceptance","Connect acceptance record",x=>{delete x.packages.packages.find(w=>w.id==="WP-07").evidence_record}],
 ["connect-wrong-evidence","Connect evidence",x=>{x.connectEvidence.commit="wrong"}],
 ["connect-fabricated-device-pass","Connect evidence",x=>{x.connectEvidence.device_runtime="passed"}],
 ["connect-permission-expansion","Connect candidate boundary",x=>{x.connectEvidence.connect_candidate.permissions.push("android.permission.ACCESS_NETWORK_STATE")}],
 ["connect-candidate-adoption","Connect candidate boundary",x=>{x.connectEvidence.connect_candidate.dependency_adoption=true}],
 ["vault-gate-bypass","Vault gate bypass",x=>{x.packages.packages.find(w=>w.id==="WP-09").depends_on=["WP-07"]}],
 ["vault-missing-start","Vault start record",x=>{delete x.packages.packages.find(w=>w.id==="WP-08").start_record}],
 ["vault-missing-evidence","Vault acceptance record",x=>{delete x.packages.packages.find(w=>w.id==="WP-08").evidence_record}],
 ["vault-fabricated-device-pass","Vault evidence",x=>{x.vaultEvidence.device_runtime="passed"}],
 ["vault-candidate-adoption","Vault candidate boundary",x=>{x.thirdParty.components.find(y=>y.id==="DEP-012").adopted=true}],
 ["vault-fabricated-publisher-pass","Vault candidate boundary",x=>{x.vaultPublisher.strict_signature_acceptance=true}],
 ["sync-missing-start","Sync start record",x=>{delete x.packages.packages.find(w=>w.id==="WP-09").start_record}],
 ["sync-missing-evidence","Sync acceptance record",x=>{delete x.packages.packages.find(w=>w.id==="WP-09").evidence_record}],
 ["sync-fabricated-device-pass","Sync evidence",x=>{x.syncEvidence.device_runtime="passed"}],
 ["sync-candidate-adoption","Sync candidate boundary",x=>{x.syncEvidence.connect_candidate.dependency_adoption=true}],
 ["expert-missing-start","Expert start record",x=>{delete x.packages.packages.find(w=>w.id==="WP-10").start_record}],
 ["expert-missing-evidence","Expert acceptance record",x=>{delete x.packages.packages.find(w=>w.id==="WP-10").evidence_record}],
 ["expert-fabricated-device-pass","Expert evidence",x=>{x.expertEvidence.device_runtime="passed"}],
 ["expert-candidate-adoption","Expert candidate boundary",x=>{x.expertEvidence.connect_candidate.dependency_adoption=true}],
 ["qualification-gate-bypass","Qualification gate bypass",x=>{x.packages.packages.find(w=>w.id==="WP-11").depends_on.pop()}],
 ["qualification-missing-start","Qualification start record",x=>{delete x.packages.packages.find(w=>w.id==="WP-11").start_record}]
 ];const rejected=[];for(const [name,expected,mutate] of cases){const copy=JSON.parse(JSON.stringify(d));mutate(copy);let msg="";try{validate(copy)}catch(e){msg=String(e.message)}if(!msg.includes(expected))throw Error("negative "+name+" expected "+expected+" got "+msg);rejected.push(name)}return {negative_cases:cases.length,rejected};
}
const root=resolve(dirname(fileURLToPath(import.meta.url)),"..");
const files={
  "requirements": "docs/product/requirements.json",
  "tests": "docs/quality/tests.json",
  "trace": "docs/project/finding-traceability.json",
  "architecture": "docs/project/architecture-draft.json",
  "features": "docs/product/features.json",
  "findings": "docs/project/findings.json",
  "sources": "docs/research/sources.json",
  "topics": "docs/research/topics.json",
  "packages": "docs/project/work-packages.json",
  "safeCoreEvidence": "docs/quality/UNIVERSALFS-BUILD-52036312361.json",
  "explorerEvidence": "docs/quality/EXPLORER-BUILD-52039927165.json",
  "professionalEvidence": "docs/quality/PROFESSIONAL-BUILD-52044969519.json",
  "connectEvidence": "docs/quality/CONNECT-BUILD-52247847975.json",
  "vaultEvidence": "docs/quality/VAULT-BUILD-52254709151.json",
  "vaultAdapter": "docs/quality/VAULT-SHARED-CORE-52246195213.json",
  "vaultPublisher": "docs/quality/VAULT-PUBLISHER-52231489453.json",
  "syncEvidence": "docs/quality/SYNC-BUILD-52262391889.json",
  "expertEvidence": "docs/quality/EXPERT-BUILD-52268494488.json",
  "thirdParty": "docs/project/third-party.json"
};
const data=Object.fromEntries(Object.entries(files).map(([k,p])=>[k,JSON.parse(readFileSync(resolve(root,p),"utf8"))]));
console.log(JSON.stringify(validate(data)));
if(process.argv.includes("--self-test"))console.log(JSON.stringify(negative(data)));
