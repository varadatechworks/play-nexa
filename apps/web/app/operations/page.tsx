"use client";

import { FormEvent, useCallback, useEffect, useState } from "react";
import { useRouter } from "next/navigation";
import { api, ApiError } from "@/lib/api";
import { useApp } from "@/components/app-provider";
import styles from "./operations.module.css";
import { OperatorFacilityBoard } from "@/components/operator-facility-board";
import {PortalSideNavigation} from "@/components/portal-side-navigation";
import {SiteHeader} from "@/components/site-header";
import AdminLayout from "@/app/admin/layout";
import shell from "@/components/portal-shell.module.css";

type Booking = {
  id:string; bookingNumber:string; customerName?:string; customerEmail?:string; customerMobile?:string;
  sportName?:string; facilityName?:string; date?:string; startTime?:string; endTime?:string;
  status:string; paymentStatus?:string; checkedInAt?:string|null; checkedOutAt?:string|null;
};

type Action = "check-in"|"check-out"|"no-show";

function todayLocal(){return new Intl.DateTimeFormat("en-CA",{timeZone:"Asia/Kolkata",year:"numeric",month:"2-digit",day:"2-digit"}).format(new Date())}
function readable(value?:string){return value?value.replaceAll("_"," "):"—"}

export default function OperationsPage(){
  const router=useRouter();
  const {user,ready,signOut}=useApp();
  const allowed=!!user?.roles.some(role=>["SUPER_ADMIN","ADMIN","OPERATIONS"].includes(role));
  const today=todayLocal();
  const [selectedDate,setSelectedDate]=useState(today);
  const [bookings,setBookings]=useState<Booking[]>([]);
  const [checkingIn,setCheckingIn]=useState<Booking|null>(null); const [verified,setVerified]=useState(false); const [note,setNote]=useState("");
  const [busy,setBusy]=useState(""); const [error,setError]=useState(""); const [opsTab,setOpsTab]=useState<"bookings"|"incidents"|"equipment"|"handover">("bookings"); const [incidents,setIncidents]=useState<any[]>([]); const [equipment,setEquipment]=useState<any[]>([]); const [handovers,setHandovers]=useState<any[]>([]); const [opsText,setOpsText]=useState(""); const [opsLoading,setOpsLoading]=useState(false); const [opsBusy,setOpsBusy]=useState(""); const [opsError,setOpsError]=useState(""); const [opsNotice,setOpsNotice]=useState("");

  useEffect(()=>{if(ready&&!allowed)router.replace(user?"/dashboard":"/login")},[ready,allowed,user,router]);
  const load=useCallback(async()=>{if(!allowed)return;try{setError("");const rows=await api<Booking[]>(`/api/v1/admin/bookings?date=${selectedDate}`);setBookings(rows)}catch(e){setError(e instanceof ApiError?e.message:"Unable to load today's bookings.")}},[allowed,selectedDate]);
  const loadOpsData=useCallback(async()=>{if(!allowed)return;setOpsLoading(true);setOpsError("");const results=await Promise.allSettled([api<any[]>("/api/v1/operations/incidents"),api<any[]>("/api/v1/operations/equipment"),api<any[]>("/api/v1/operations/handovers")]);const failures:string[]=[];if(results[0].status==="fulfilled")setIncidents(results[0].value);else failures.push("Incident log could not be loaded.");if(results[1].status==="fulfilled")setEquipment(results[1].value);else failures.push("Equipment register could not be loaded.");if(results[2].status==="fulfilled")setHandovers(results[2].value);else failures.push("Shift handovers could not be loaded.");setOpsError(failures.join(" "));setOpsLoading(false)},[allowed]);
  useEffect(()=>{void load()},[load]);useEffect(()=>{void loadOpsData()},[loadOpsData]);

  async function action(booking:Booking,kind:Action){try{setBusy(booking.id+kind);setError("");if(kind==="check-in"){setCheckingIn(booking);setBusy("");return}await api(`/api/v1/operations/bookings/${booking.id}/${kind}`,{method:"POST",body:kind==="no-show"?JSON.stringify({reason:"Customer did not arrive within the grace period"}):undefined});await load()}catch(e){setError(e instanceof ApiError?e.message:`Unable to ${kind}.`)}finally{if(kind!=="check-in")setBusy("")}}
  async function confirmCheckIn(e:FormEvent){e.preventDefault();if(!checkingIn)return;try{setBusy(checkingIn.id+"check-in");setError("");await api(`/api/v1/operations/bookings/${checkingIn.bookingNumber}/check-in`,{method:"POST",body:JSON.stringify({identityVerified:verified,verificationNote:note.trim()||null})});setCheckingIn(null);setVerified(false);setNote("");await load()}catch(err){setError(err instanceof ApiError?err.message:"Unable to check in customer.")}finally{setBusy("")}}
  async function recordIncident(e:FormEvent<HTMLFormElement>){e.preventDefault();if(opsBusy)return;setOpsBusy("incident");setOpsError("");setOpsNotice("");try{await api("/api/v1/operations/incidents",{method:"POST",body:JSON.stringify({incidentType:"GENERAL",severity:"NORMAL",description:opsText})});setOpsText("");setOpsNotice("Incident recorded successfully.");await loadOpsData()}catch(cause){setOpsError(cause instanceof ApiError?cause.message:"Unable to record incident.")}finally{setOpsBusy("")}}
  async function saveHandover(e:FormEvent<HTMLFormElement>){e.preventDefault();if(opsBusy)return;setOpsBusy("handover");setOpsError("");setOpsNotice("");try{await api("/api/v1/operations/handovers",{method:"POST",body:JSON.stringify({shiftDate:today,notes:opsText})});setOpsText("");setOpsNotice("Shift handover saved successfully.");await loadOpsData()}catch(cause){setOpsError(cause instanceof ApiError?cause.message:"Unable to save shift handover.")}finally{setOpsBusy("")}}

  if(!ready||!allowed)return <main className={styles.page}>Checking access…</main>;
  const screen=<main className={styles.page}>
    <header className={styles.header}><div><span>OPERATIONS · {selectedDate}</span><h1>{selectedDate===today?"Today's Facility Operations":"Facility Operations"}</h1><p>Payment first, then verify customer, check in, and check out.</p></div>{!user?.roles.some(role=>role==="ADMIN"||role==="SUPER_ADMIN")&&<div className={styles.headerActions}><button onClick={()=>router.push("/dashboard")}>Customer portal</button><button onClick={()=>void signOut().then(()=>router.replace("/login"))}>Logout</button></div>}</header>
    <nav className={styles.opsTabs}><button onClick={()=>setOpsTab("bookings")}>Bookings</button><button onClick={()=>setOpsTab("incidents")}>Incidents</button><button onClick={()=>setOpsTab("equipment")}>Equipment</button><button onClick={()=>setOpsTab("handover")}>Shift Handover</button></nav>{opsLoading&&<p role="status">Loading operational registers…</p>}{opsError&&<p role="alert">{opsError} <button type="button" onClick={()=>void loadOpsData()} disabled={opsLoading}>Retry</button></p>}{opsNotice&&<p role="status" aria-live="polite">{opsNotice}</p>}{opsTab==="bookings"&&<OperatorFacilityBoard date={selectedDate} setDate={setSelectedDate} bookings={bookings} reload={load} onAction={action}/>}{opsTab==="incidents"&&<section className={styles.opsPanel}><h2>Incident Log</h2><form onSubmit={recordIncident} aria-busy={opsBusy==="incident"}><textarea required value={opsText} onChange={e=>setOpsText(e.target.value)} placeholder="Describe incident, injury, damage, closure or lost/found item"/><button disabled={!!opsBusy}>{opsBusy==="incident"?"Recording…":"Record Incident"}</button></form>{opsLoading?<p role="status">Loading incidents…</p>:incidents.length?incidents.map(x=><article key={x.id}><b>{x.incident_type}</b> · {x.severity}<p>{x.description}</p></article>):<p role="status">No incidents have been recorded.</p>}</section>}{opsTab==="equipment"&&<section className={styles.opsPanel}><h2>Equipment Register</h2><p>Issue/return records for onsite equipment. New issues can be recorded against booking/customer through the operations API.</p>{opsLoading?<p role="status">Loading equipment…</p>:equipment.length?equipment.map(x=><article key={x.id}><b>{x.equipment_name}</b> × {x.quantity}<p>{x.returned_at?"Returned":"Issued / awaiting return"}</p></article>):<p role="status">No equipment issue records have been recorded.</p>}</section>}{opsTab==="handover"&&<section className={styles.opsPanel}><h2>Shift Handover</h2><form onSubmit={saveHandover} aria-busy={opsBusy==="handover"}><textarea required value={opsText} onChange={e=>setOpsText(e.target.value)} placeholder="Pending payments, incidents, equipment, closures, customer follow-ups…"/><button disabled={!!opsBusy}>{opsBusy==="handover"?"Saving…":"Save Handover"}</button></form>{opsLoading?<p role="status">Loading handovers…</p>:handovers.length?handovers.map(x=><article key={x.id}><b>{x.shift_date} · {x.staff_name}</b><p>{x.notes}</p></article>):<p role="status">No shift handovers have been recorded.</p>}</section>}
    {checkingIn&&<div className={styles.backdrop}><form className={styles.dialog} onSubmit={confirmCheckIn}><h2>Check in {checkingIn.bookingNumber}</h2><p>{checkingIn.customerName} · {checkingIn.facilityName}</p><label className={styles.check}><input type="checkbox" checked={verified} onChange={e=>setVerified(e.target.checked)}/> Customer identity verified</label><label>Verification note<input value={note} maxLength={120} onChange={e=>setNote(e.target.value)} placeholder="Example: Name matched photo ID"/></label><div className={styles.actions}><button type="button" className={styles.secondary} onClick={()=>{setCheckingIn(null);setBusy("");}}>Cancel</button><button disabled={!!busy}>{busy?"Checking in…":"Confirm Check-in"}</button></div></form></div>}
  </main>;
  const isAdmin=!!user?.roles.some(role=>role==="ADMIN"||role==="SUPER_ADMIN");
  return isAdmin?<AdminLayout>{screen}</AdminLayout>:<><SiteHeader/><div className={shell.shell}><PortalSideNavigation active="operations"/>{screen}</div></>;
}
