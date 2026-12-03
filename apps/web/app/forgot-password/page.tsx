"use client";
import { FormEvent, useState } from "react";
import { api, ApiError } from "@/lib/api";
import { SiteHeader } from "@/components/site-header";
import { SiteFooter } from "@/components/site-footer";

export default function ForgotPassword(){
 const [message,setMessage]=useState("");
 const [error,setError]=useState("");
 const [busy,setBusy]=useState(false);
 async function submit(e:FormEvent<HTMLFormElement>){
  e.preventDefault();
  if(busy)return;
  setBusy(true);setError("");setMessage("");
  const d=new FormData(e.currentTarget);
  try{
   const r=await api<{message:string}>("/api/v1/auth/password/forgot",{method:"POST",body:JSON.stringify({email:d.get("email")})});
   setMessage(r.message);
  }catch(x){
   setError(x instanceof ApiError?x.message:"Unable to send reset instructions. Please try again.");
  }finally{setBusy(false);}
 }
 return <><SiteHeader/><main className="auth-page"><form className="auth-card" onSubmit={submit} aria-busy={busy}>
  <h1>Reset password</h1><p>We will send reset instructions if the email is registered.</p>
  {message&&<div className="form-success" role="status" aria-live="polite">{message}</div>}
  {error&&<div className="form-error" role="alert">{error}</div>}
  <label>Email<input name="email" required type="email" autoComplete="email" onChange={()=>{setError("");setMessage("");}}/></label>
  <button className="btn primary" type="submit" disabled={busy}>{busy?"Sending…":"Send instructions"}</button>
 </form></main><SiteFooter/></>;
}
