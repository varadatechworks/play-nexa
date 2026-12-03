"use client";
import {useCallback,useEffect,useMemo,useState} from "react";
import Link from "next/link";
import {api,ApiError} from "@/lib/api";
import styles from "./operator-assignments.module.css";
type Row=Record<string,unknown>;
type User={id:string;fullName:string;email:string;mobile?:string;roles:string[];status:string};
type Facility={id:string;code:string;name:string;sportName:string;status:string};
export default function OperatorAssignmentsPage(){
 const [operators,setOperators]=useState<User[]>([]);
 const [assignmentMap,setAssignmentMap]=useState<Record<string,string[]>>({});
 const [facilities,setFacilities]=useState<Facility[]>([]);
 const [operatorId,setOperatorId]=useState("");
 const [selected,setSelected]=useState<string[]>([]);
 const [loading,setLoading]=useState(true),[selectedLoading,setSelectedLoading]=useState(false),[saving,setSaving]=useState(false);
 const [error,setError]=useState(""),[notice,setNotice]=useState("");
 const load=useCallback(async()=>{
  setLoading(true);setError("");
  try{
   const [users,f]=await Promise.all([api<Row>("/api/v1/admin/users?page=0&size=200"),api<Facility[]>("/api/v1/admin/catalog/facilities")]);
   const list=Array.isArray(users)?users:(Array.isArray(users.content)?users.content as unknown as User[]:[]);
   const ops=(list as User[]).filter(u=>u.roles.includes("OPERATIONS"));
   setOperators(ops);setFacilities(f);
   const entries=await Promise.all(ops.map(async o=>{
    try{const rows=await api<Row[]>(`/api/v1/admin/operator-assignments/${o.id}`);return [o.id,rows.map(row=>String(row.facilityId))] as const;}
    catch{return [o.id,null] as const;}
   }));
   setAssignmentMap(Object.fromEntries(entries.filter((entry):entry is readonly [string,string[]]=>entry[1]!==null)));
   if(entries.some(entry=>entry[1]===null))setError("Some operator assignments could not be loaded. Select an operator to retry its assignments.");
  }catch(e){setError(e instanceof ApiError?e.message:"Unable to load operators and facilities. Please retry.");}
  finally{setLoading(false);}
 },[]);
 useEffect(()=>{void load()},[load]);
 useEffect(()=>{
  if(!operatorId){setSelected([]);setSelectedLoading(false);return;}
  let active=true;setSelectedLoading(true);setError("");
  api<Row[]>(`/api/v1/admin/operator-assignments/${operatorId}`).then(rows=>{if(active){setSelected(rows.map(row=>String(row.facilityId)));setAssignmentMap(previous=>({...previous,[operatorId]:rows.map(row=>String(row.facilityId))}));}})
   .catch(e=>{if(active)setError(e instanceof ApiError?e.message:"Unable to load operator assignments. Retry the page.");})
   .finally(()=>{if(active)setSelectedLoading(false)});
  return()=>{active=false};
 },[operatorId]);
 const grouped=useMemo(()=>{const map=new Map<string,Facility[]>();for(const f of facilities){const group=map.get(f.sportName)||[];group.push(f);map.set(f.sportName,group)}return [...map.entries()]},[facilities]);
 function facilityLabel(id:string){const facility=facilities.find(item=>item.id===id);return facility?`${facility.sportName} · ${facility.name}`:`Facility ${id} (inactive or unavailable)`;}
 function toggle(id:string){setSelected(values=>values.includes(id)?values.filter(x=>x!==id):[...values,id])}
 async function save(){if(!operatorId||selectedLoading)return;try{setSaving(true);setError("");setNotice("");await api(`/api/v1/admin/operator-assignments/${operatorId}`,{method:"PUT",body:JSON.stringify({facilityIds:selected})});setAssignmentMap(previous=>({...previous,[operatorId]:[...selected]}));setNotice("Operator assignments saved. Their operations queue is now restricted to these facilities.");}catch(e){setError(e instanceof ApiError?e.message:"Unable to save assignments.");}finally{setSaving(false)}}
 return <main className={styles.page} aria-busy={loading||selectedLoading||saving}>
  <header className={styles.header}><div><span>ADMIN · OPERATIONS</span><h1>Operator Assignments</h1><p>Control exactly which sports facilities each Operator can view and operate.</p></div><div><Link href="/admin/bookings">Booking Explorer</Link></div></header>
  {error&&<div className={styles.error} role="alert">{error} <button type="button" onClick={()=>void load()} disabled={loading}>Retry</button></div>}
  {notice&&<div className={styles.success} role="status" aria-live="polite">{notice}</div>}
  {loading?<p role="status">Loading operators and facilities…</p>:<>
   <section className={styles.card} aria-label="Existing operator facility assignments"><h2>Existing Operators & Assigned Facilities</h2><p className={styles.hint}>Select an operator below to edit assignments. Inactive operators are shown for visibility.</p>
    {operators.length===0?<p role="status">No users with the OPERATIONS role were found. Assign the role from Admin → Users first.</p>:<div className={styles.operatorList}>{operators.map(o=><article className={styles.operatorRow} key={o.id}><div><strong>{o.fullName}</strong><div className={styles.hint}>{o.email} · {o.status}</div></div><div className={styles.assigned}>{assignmentMap[o.id]===undefined?<span className={styles.hint}>Unable to load assignments — select Edit to retry</span>:assignmentMap[o.id].length===0?<span className={styles.hint}>No assigned facilities</span>:assignmentMap[o.id].map(id=><span className={styles.chip} key={id}>{facilityLabel(id)}</span>)}</div><button className={styles.edit} type="button" onClick={()=>{setOperatorId(o.id);setNotice("");}}>Edit</button></article>)}</div>}
   </section>
   <section className={styles.card}><label>Operator<select value={operatorId} onChange={e=>{setOperatorId(e.target.value);setNotice("");}}><option value="">Choose an operator</option>{operators.map(o=><option key={o.id} value={o.id}>{o.fullName} · {o.email}</option>)}</select></label>
    {operatorId&&<>{selectedLoading?<p role="status">Loading selected operator assignments…</p>:<><div className={styles.summary}><strong>{selected.length}</strong><span>facilities assigned</span><button type="button" onClick={()=>setSelected(facilities.map(f=>f.id))}>Select all active</button><button type="button" onClick={()=>setSelected([])}>Clear</button></div><div className={styles.groups}>{grouped.map(([sport,items])=><fieldset key={sport}><legend>{sport}</legend>{items.map(f=><label key={f.id}><input type="checkbox" checked={selected.includes(f.id)} onChange={()=>toggle(f.id)}/><span><b>{f.name}</b><small>{f.code}</small></span></label>)}</fieldset>)}</div><button className={styles.save} onClick={()=>void save()} disabled={saving||selectedLoading}>{saving?"Saving…":"Save Assignments"}</button></>}</>}
   </section>
  </>}
 </main>;
}
