"use client";
import {FormEvent,useCallback,useEffect,useState} from "react";
import {api,ApiError} from "@/lib/api";
import {useApp} from "@/components/app-provider";
import {useRouter} from "next/navigation";
import {useArenaBrand} from "@/components/arena-brand-provider";
import "./release1.css";
import {PortalSideNavigation} from "@/components/portal-side-navigation";
import {SiteHeader} from "@/components/site-header";
import shell from "@/components/portal-shell.module.css";

type Tab="dependents"|"support"|"consent";
type HistoryRow={id?:string;full_name?:string;ticket_number?:string;consent_type?:string;relationship?:string;status?:string;document_version?:string};
const endpoint:Record<Tab,string>={dependents:"/api/v1/dependents/me",support:"/api/v1/support/me",consent:"/api/v1/consents/me"};
export default function AccountServices(){
 const {user,ready}=useApp();const router=useRouter();const arena=useArenaBrand();
 const [tab,setTab]=useState<Tab>("dependents");
 const [rows,setRows]=useState<HistoryRow[]>([]);
 const [loading,setLoading]=useState(true),[saving,setSaving]=useState(false);
 const [error,setError]=useState(""),[notice,setNotice]=useState("");
 const [form,setForm]=useState<Record<string,string>>({});
 const load=useCallback(async()=>{
  if(!user){setLoading(false);return;}
  setLoading(true);setError("");
  try{setRows(await api<HistoryRow[]>(endpoint[tab]));}
  catch(e){setError(e instanceof ApiError?e.message:"Unable to load account history. Please retry.");}
  finally{setLoading(false);}
 },[tab,user]);
 useEffect(()=>{if(ready&&!user)router.replace("/login")},[ready,user,router]);
 useEffect(()=>{if(user)void load();},[user,load]);
 function changeTab(next:Tab){setTab(next);setForm({});setError("");setNotice("");}
 async function submit(e:FormEvent){
  e.preventDefault();if(saving)return;
  setSaving(true);setError("");setNotice("");
  try{
   if(tab==="dependents")await api("/api/v1/dependents",{method:"POST",body:JSON.stringify({fullName:form.name,dateOfBirth:form.dob,relationship:form.relationship,guardianConsent:true,waiverVersion:"R1-2026"})});
   if(tab==="support")await api("/api/v1/support",{method:"POST",body:JSON.stringify({category:form.category||"GENERAL",subject:form.subject,description:form.description,priority:form.priority||"NORMAL"})});
   if(tab==="consent")await api("/api/v1/consents",{method:"POST",body:JSON.stringify({consentType:form.type||"TERMS_PRIVACY_WAIVER",documentVersion:"R1-2026",accepted:true})});
   setNotice(tab==="dependents"?"Dependent added successfully.":tab==="support"?"Support request submitted successfully.":"Consent recorded successfully.");
   setForm({});await load();
  }catch(e){setError(e instanceof ApiError?e.message:"Unable to save this information. Please try again.");}
  finally{setSaving(false);}
 }
 if(!ready||!user)return <main className="r1-page" role="status">Checking access…</main>;
 return <><SiteHeader/><div className={shell.shell}><PortalSideNavigation active="account"/><main className="r1-page">
  <header><div><small>{arena.name}</small><h1>Account & Family Services</h1></div><button type="button" onClick={()=>router.push("/dashboard")}>Back to dashboard</button></header>
  <nav aria-label="Account services">{(["dependents","support","consent"] as Tab[]).map(x=><button type="button" className={tab===x?"active":""} onClick={()=>changeTab(x)} key={x} aria-current={tab===x?"page":undefined}>{x==="dependents"?"Dependents / Minors":x==="support"?"Help & Complaints":"Consent & Waiver"}</button>)}</nav>
  <section className="r1-card"><form onSubmit={submit} aria-busy={saving}>
   {tab==="dependents"&&<><h2>Add dependent / minor</h2><label>Full name<input required placeholder="Full name" value={form.name||""} onChange={e=>setForm({...form,name:e.target.value})}/></label><label>Date of birth<input required type="date" value={form.dob||""} onChange={e=>setForm({...form,dob:e.target.value})}/></label><label>Relationship<input required placeholder="Relationship" value={form.relationship||""} onChange={e=>setForm({...form,relationship:e.target.value})}/></label><label><input type="checkbox" required/> I am the guardian and accept the current waiver.</label></>}
   {tab==="support"&&<><h2>Raise support request</h2><label>Subject<input required placeholder="Subject" value={form.subject||""} onChange={e=>setForm({...form,subject:e.target.value})}/></label><label>Priority<select value={form.priority||"NORMAL"} onChange={e=>setForm({...form,priority:e.target.value})}><option>NORMAL</option><option>HIGH</option><option>URGENT</option></select></label><label>Describe the issue<textarea required placeholder="Describe the issue" value={form.description||""} onChange={e=>setForm({...form,description:e.target.value})}/></label></>}
   {tab==="consent"&&<><h2>Terms, privacy & waiver</h2><p>Record acceptance of the current Release-1 terms, privacy notice and sports participation waiver.</p><label><input type="checkbox" required/> I have read and accept version R1-2026.</label></>}
   <button type="submit" disabled={saving}>{saving?"Saving…":"Save"}</button>
  </form>
  {notice&&<p className="r1-message" role="status" aria-live="polite">{notice}</p>}
  {error&&<p className="r1-message" role="alert">{error} <button type="button" onClick={()=>void load()} disabled={loading}>Retry</button></p>}
  </section>
  <section className="r1-card" aria-busy={loading}><h2>History</h2>{loading?<p role="status">Loading history…</p>:rows.length===0?<p role="status">No records yet for this section.</p>:rows.map((r,i)=><article key={r.id||i}><b>{r.full_name||r.ticket_number||r.consent_type}</b><span>{r.relationship||r.status||r.document_version}</span></article>)}</section>
 </main></div></>;
}
