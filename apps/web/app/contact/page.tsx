"use client";
import {FormEvent,useState} from "react";
import {useArenaBrand} from "@/components/arena-brand-provider";
import {Mail,MapPin,Phone} from "lucide-react";
import {SiteHeader} from "@/components/site-header";
import {SiteFooter} from "@/components/site-footer";
import {PageHero} from "@/components/page-hero";
import {api,ApiError} from "@/lib/api";
export default function Contact(){
 const arena=useArenaBrand();
 const [status,setStatus]=useState("");
 const [statusKind,setStatusKind]=useState<"info"|"success"|"error">("info");
 const [busy,setBusy]=useState(false);
 async function submit(e:FormEvent<HTMLFormElement>){
  e.preventDefault();if(busy)return;
  setBusy(true);setStatusKind("info");setStatus("Sending your enquiry…");
  const form=e.currentTarget,data=new FormData(form);
  try{
   await api("/api/v1/public/content/contact",{method:"POST",body:JSON.stringify({name:data.get("name"),email:data.get("email"),mobile:data.get("mobile"),subject:data.get("subject"),message:data.get("message")})});
   setStatusKind("success");setStatus("Thank you. Our team will contact you shortly.");form.reset();
  }catch(reason){
   setStatusKind("error");setStatus(reason instanceof ApiError?reason.message:"Unable to send your enquiry. Please try again.");
  }finally{setBusy(false);}
 }
 return <><SiteHeader/><main><PageHero eyebrow="Contact Us" title="Let’s Get You Moving" description="Questions about facilities, coaching, memberships or events? Our team is ready to help."/><section className="section"><div className="container contact-grid">
  <div className="contact-details"><div><MapPin/><span><strong>Visit</strong>{arena.name}, {arena.city}, Karnataka</span></div><div><Phone/><span><strong>Call</strong>{arena.phone?<a href={`tel:${arena.phone.replace(/[^+0-9]/g,"")}`}>{arena.phone}</a>:"Contact via the form"}</span></div></div>
  <form className="contact-form" onSubmit={submit} aria-busy={busy}>
   {status&&<div className="form-note" role={statusKind==="error"?"alert":"status"} aria-live={statusKind==="error"?"assertive":"polite"}>{status}</div>}
   <label>Name<input required name="name" autoComplete="name" disabled={busy}/></label>
   <label>Phone<input required name="mobile" type="tel" autoComplete="tel" pattern="[0-9+ -]{8,20}" disabled={busy}/></label>
   <label>Email<input required name="email" type="email" autoComplete="email" disabled={busy}/></label>
   <label>Subject<input required name="subject" disabled={busy}/></label>
   <label>How can we help?<textarea required name="message" rows={5} disabled={busy}/></label>
   <button className="btn primary large" type="submit" disabled={busy}>{busy?"Sending…":"Send Enquiry"}</button>
  </form>
 </div></section></main><SiteFooter/></>;
}
