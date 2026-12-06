package com.sbr.avatar;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.security.spec.MGF1ParameterSpec;
import java.util.Arrays;
import java.util.Base64;
import javax.crypto.Cipher;
import javax.crypto.spec.*;

/** Contract 1 bootstrap primitives. No long-lived RSA key, no plaintext credential export. */
final class HubBootstrap {
 static final String ORIGIN=BuildConfig.HUB_ORIGIN, APP="avatar", PROTOCOL="sbr-hub/1", HASH="SHA-256";
 static boolean validOrigin(String value){
  if(value==null||!value.matches("https://[A-Za-z0-9.-]+"))return false;
  try{return new java.net.URI(value).getHost()!=null;}catch(java.net.URISyntaxException e){return false;}
 }
 static boolean enabled(){return validOrigin(ORIGIN);}
 static final long MAX_AGE_MS=600_000L;
 static final int MAX_ENVELOPE=32*1024;
 final KeyPair keys;
 final String challenge;
 final long created;
 HubBootstrap()throws GeneralSecurityException{
  if(!enabled())throw new GeneralSecurityException("Connect not configured");
  KeyPairGenerator generator=KeyPairGenerator.getInstance("RSA");
  generator.initialize(2048,new SecureRandom());keys=generator.generateKeyPair();
  byte[] random=new byte[32];new SecureRandom().nextBytes(random);challenge=encode(random);created=System.currentTimeMillis();
 }
 static String encode(byte[] bytes){return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);}
 static byte[] decode(String s,int max)throws IOException{
  if(s==null||s.isEmpty()||s.length()>((max+2)/3)*4||!s.matches("[A-Za-z0-9_-]+"))throw new IOException("Invalid base64url");
  try{byte[] b=Base64.getUrlDecoder().decode(s);if(b.length>max||!encode(b).equals(s))throw new IOException("Invalid base64url");return b;}catch(IllegalArgumentException e){throw new IOException("Invalid base64url");}
 }
 String publicKey(){return encode(keys.getPublic().getEncoded());}
 boolean fresh(long now){return now>=created&&now-created<=MAX_AGE_MS;}
 static byte[] aad(String origin,String challenge,String app){return (origin+"\n"+challenge+"\n"+app).getBytes(StandardCharsets.UTF_8);}
 static OAEPParameterSpec oaep(){return new OAEPParameterSpec(HASH,"MGF1",MGF1ParameterSpec.SHA256,PSource.PSpecified.DEFAULT);}
 byte[] unwrap(String wrapped,String iv,String ciphertext,long now)throws Exception{
  if(!fresh(now))throw new IOException("Setup expired");
  byte[] key=null;
  try{
   byte[] wrappedBytes=decode(wrapped,512),nonce=decode(iv,12),sealed=decode(ciphertext,MAX_ENVELOPE);
   if(wrappedBytes.length!=256||nonce.length!=12||sealed.length<16)throw new IOException("Invalid envelope lengths");
   Cipher rsa=Cipher.getInstance("RSA/ECB/OAEPPadding");rsa.init(Cipher.DECRYPT_MODE,keys.getPrivate(),oaep());key=rsa.doFinal(wrappedBytes);
   if(key.length!=32)throw new IOException("Invalid AES key");
   Cipher aes=Cipher.getInstance("AES/GCM/NoPadding");aes.init(Cipher.DECRYPT_MODE,new SecretKeySpec(key,"AES"),new GCMParameterSpec(128,nonce));aes.updateAAD(aad(ORIGIN,challenge,APP));
   return aes.doFinal(sealed);
  }finally{if(key!=null)Arrays.fill(key,(byte)0);}
 }
 static boolean token(String value){return value!=null&&value.matches("[A-Za-z0-9_-]{20,256}");}
 static boolean identifier(String value){return value!=null&&value.matches("[A-Za-z0-9_-]{1,128}");}
 static boolean unexpired(long expiresSeconds,long nowMs){return expiresSeconds>0&&nowMs>=0&&expiresSeconds>nowMs/1000;}
 static boolean matching(String origin,String app,String challenge,String expected,String protocol){
  return enabled()&&ORIGIN.equals(origin)&&APP.equals(app)&&expected.equals(challenge)&&PROTOCOL.equals(protocol);
 }
}
