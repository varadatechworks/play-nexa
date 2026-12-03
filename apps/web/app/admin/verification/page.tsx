"use client";
import {useCallback,useEffect,useState} from "react";
import {api,apiDocument} from "@/lib/api";
type DocumentRow={id:string;userId:string;customer:string;email:string;type:string;status:string;uploadedAt:string};
export default function Verification(){
 const [rows,setRows]=useState<DocumentRow[]>([]);
 const [filter,setFilter]=useState("PENDING");
 const [pending,setPending]=useState(0);
 const [error,setError]=useState("");
 const [notice,setNotice]=useState("");
 const [busy,setBusy]=useState("");
 const [loading,setLoading]=useState(true);
 const [section,setSection]=useState("documents");
 const load=useCallback(async()=>{
  setLoading(true);setError("");
  try{
   const [docs,summary]=await Promise.all([
    api<DocumentRow[]>(`/api/v1/admin/verification/documents?status=${filter}`),
    api<{pendingDocuments:number}>("/api/v1/admin/verification/summary")
   ]);
   setRows(docs);setPending(summary.pendingDocuments);
  }catch(e){setError(e instanceof Error?e.message:"Unable to load documents");}
  finally{setLoading(false);}
 },[filter]);
 useEffect(()=>{void load()},[load]);
 async function review(id:string,status:"APPROVED"|"REJECTED"){
  let note="";
  if(status==="REJECTED"){const value=window.prompt("Enter the rejection reason");if(!value||value.trim().length<3)return;note=value.trim();}
  try{
   setBusy(id);setError("");setNotice("");
   await api(`/api/v1/admin/verification/documents/${id}`,{method:"PATCH",body:JSON.stringify({status,note})});
   setNotice(`Document ${status.toLowerCase()} successfully.`);
   await load();
  }catch(e){setError(e instanceof Error?e.message:"Unable to update document");}
  finally{setBusy("");}
 }
 async function view(id:string){
  try{const blob=await apiDocument(`/api/v1/admin/verification/documents/${id}/file`);
   const url=URL.createObjectURL(blob);const w=window.open(url,"_blank","noopener,noreferrer");
   if(!w)setError("Allow popups to preview documents.");window.setTimeout(()=>URL.revokeObjectURL(url),60000);
  }catch(e){setError(e instanceof Error?e.message:"Unable to view document");}
 }
 return <main className="admin-basic-page" aria-busy={loading||!!busy}>
  <header className="admin-page-heading"><div><span className="eyebrow">ADMIN · VERIFICATION</span><h1>Verification</h1><p>Review customer-submitted documents and verification requests.</p></div></header>
  <div className="admin-tabs" role="tablist" aria-label="Verification type">
   <button type="button" role="tab" aria-selected={section==="documents"} onClick={()=>setSection("documents")}>Documents ({pending} pending)</button>
   <button type="button" role="tab" aria-selected={section==="users"} onClick={()=>setSection("users")}>User verification</button>
  </div>
  {section==="users"?<section className="admin-card"><h2>User verification</h2><p>Review submitted identity documents under Documents. Separate user verification workflows are not available in this release.</p></section>:<section className="admin-card">
   <div className="admin-toolbar"><strong>Pending reviews: {pending}</strong><label>Show <select value={filter} onChange={e=>setFilter(e.target.value)}>{["PENDING","APPROVED","REJECTED","ALL"].map(s=><option key={s} value={s}>{s}</option>)}</select></label><button className="btn outline" disabled={loading} onClick={()=>void load()}>{loading?"Refreshing…":"Refresh"}</button></div>
   {notice&&<p className="form-success" role="status" aria-live="polite">{notice}</p>}
   {error&&<div className="form-error" role="alert">{error}</div>}
   {loading?<p role="status">Loading verification documents…</p>:<div className="admin-table-wrap"><table className="admin-table"><thead><tr><th>Customer</th><th>Email</th><th>Document</th><th>Uploaded</th><th>Status</th><th>Actions</th></tr></thead><tbody>{rows.map(d=><tr key={d.id}><td>{d.customer}</td><td>{d.email}</td><td>{d.type}</td><td>{new Date(d.uploadedAt).toLocaleString()}</td><td>{d.status}</td><td><button className="btn outline" disabled={!!busy} onClick={()=>void view(d.id)}>View</button> {d.status==="PENDING"&&<><button className="btn outline" disabled={!!busy} onClick={()=>void review(d.id,"APPROVED")}>Approve</button> <button className="btn outline" disabled={!!busy} onClick={()=>void review(d.id,"REJECTED")}>Reject</button></>}</td></tr>)}</tbody></table>{rows.length===0&&<p className="empty-state" role="status">No documents match this filter.</p>}</div>}
  </section>}
 </main>;
}
