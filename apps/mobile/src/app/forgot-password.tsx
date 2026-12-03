import {router} from 'expo-router';
import {useState} from 'react';
import {ActivityIndicator,Pressable,StyleSheet,Text,TextInput,View} from 'react-native';
import {useTranslation} from 'react-i18next';
import {BrandColors} from '@/constants/brand';
import {api} from '@/lib/api';

export default function ForgotPassword(){
 const {t}=useTranslation();
 const [mobile,setMobile]=useState('');
 const [otp,setOtp]=useState('');
 const [password,setPassword]=useState('');
 const [sent,setSent]=useState(false);
 const [completed,setCompleted]=useState(false);
 const [busy,setBusy]=useState(false);
 const [message,setMessage]=useState('');
 const [messageKind,setMessageKind]=useState<'success'|'error'>('success');
 async function go(){
  if(completed){router.replace('/login');return;}
  if(busy)return;
  const digits=mobile.replace(/\D/g,'');
  if(digits.length<10){setMessageKind('error');setMessage(t('mobilePasswordReset.invalidMobile'));return;}
  if(sent&&(!/^\d{6}$/.test(otp)||password.length<8)){
   setMessageKind('error');setMessage(!/^\d{6}$/.test(otp)?t('mobilePasswordReset.invalidOtp'):t('mobilePasswordReset.shortPassword'));return;
  }
  setBusy(true);setMessage('');
  try{
   if(!sent){
    await api('/api/v1/auth/otp/password/request',{method:'POST',body:JSON.stringify({mobile})});
    setSent(true);setMessageKind('success');setMessage(t('mobilePasswordReset.requestSuccess'));
   }else{
    await api('/api/v1/auth/otp/password/reset',{method:'POST',body:JSON.stringify({mobile,otp,newPassword:password})});
    setCompleted(true);setMessageKind('success');setMessage(t('mobilePasswordReset.resetSuccess'));
   }
  }catch(reason){
   setMessageKind('error');setMessage(reason instanceof Error?reason.message:t('mobilePasswordReset.failed'));
  }finally{setBusy(false);}
 }
 return <View style={s.screen}><View style={s.card}>
  <Text style={s.eyebrow}>PLAYNEXA</Text><Text style={s.title}>{t('mobilePasswordReset.title')}</Text>
  <Text style={s.description}>{t('mobilePasswordReset.description')}</Text>
  <Text style={s.label}>{t('mobilePasswordReset.mobile')}</Text>
  <TextInput style={s.input} value={mobile} onChangeText={value=>{setMobile(value);setMessage('');}} keyboardType="phone-pad" placeholder={t('mobilePasswordReset.mobilePlaceholder')} accessibilityLabel={t('mobilePasswordReset.mobile')} editable={!busy&&!completed}/>
  {sent&&!completed&&<><Text style={s.label}>{t('mobilePasswordReset.otp')}</Text><TextInput style={s.input} value={otp} onChangeText={value=>{setOtp(value.replace(/\D/g,'').slice(0,6));setMessage('');}} keyboardType="number-pad" maxLength={6} placeholder={t('mobilePasswordReset.otpPlaceholder')} accessibilityLabel={t('mobilePasswordReset.otp')} editable={!busy}/><Text style={s.label}>{t('mobilePasswordReset.newPassword')}</Text><TextInput style={s.input} value={password} onChangeText={value=>{setPassword(value);setMessage('');}} secureTextEntry placeholder={t('mobilePasswordReset.passwordPlaceholder')} accessibilityLabel={t('mobilePasswordReset.newPassword')} editable={!busy}/></>}
  {!!message&&<Text accessibilityRole="alert" accessibilityLiveRegion="polite" style={messageKind==='error'?s.error:s.success}>{message}</Text>}
  <Pressable accessibilityRole="button" accessibilityState={{disabled:busy}} disabled={busy} style={[s.btn,busy&&s.disabled]} onPress={()=>void go()}>{busy?<ActivityIndicator color="#fff"/>:<Text style={s.bt}>{completed?t('mobilePasswordReset.goToLogin'):sent?t('mobilePasswordReset.verifyReset'):t('mobilePasswordReset.send')}</Text>}</Pressable>
  <Pressable accessibilityRole="button" disabled={busy} onPress={()=>router.replace('/login')}><Text style={s.back}>{t('mobilePasswordReset.backToLogin')}</Text></Pressable>
 </View></View>;
}
const s=StyleSheet.create({screen:{flex:1,backgroundColor:BrandColors.primary,justifyContent:'center',padding:20},card:{backgroundColor:BrandColors.surface,borderRadius:20,padding:22,gap:12,width:'100%',maxWidth:520,alignSelf:'center'},eyebrow:{color:BrandColors.accent,fontWeight:'900',letterSpacing:1.5},title:{fontSize:28,fontWeight:'900',color:BrandColors.textPrimary},description:{color:BrandColors.textSecondary,lineHeight:21},label:{color:BrandColors.textPrimary,fontWeight:'800'},input:{backgroundColor:'#fff',borderWidth:1,borderColor:BrandColors.border,borderRadius:12,padding:13,color:BrandColors.textPrimary},btn:{backgroundColor:BrandColors.accent,padding:14,borderRadius:12,alignItems:'center',minHeight:50,justifyContent:'center'},disabled:{opacity:.65},bt:{color:'#fff',fontWeight:'900'},error:{color:'#B42318',fontWeight:'700'},success:{color:'#167647',fontWeight:'700'},back:{color:BrandColors.accent,fontWeight:'800',textAlign:'center',padding:8}});
