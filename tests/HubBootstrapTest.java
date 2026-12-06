package com.sbr.avatar;
import java.nio.charset.StandardCharsets;
import java.security.*;
import javax.crypto.Cipher;
import javax.crypto.spec.*;
import java.util.Arrays;
public final class HubBootstrapTest {
 static void ok(boolean value){if(!value)throw new AssertionError();}
 interface Attempt {void run()throws Exception;}
 static void reject(Attempt f)throws Exception{try{f.run();}catch(Exception expected){return;}throw new AssertionError("Invalid input accepted");}
 public static void main(String[] args)throws Exception{
  ok(HubBootstrap.enabled());ok(HubBootstrap.validOrigin("https://example.org"));
  for(String invalid:new String[]{"","http://example.org","https://example.org/path","https://example.org:443","https://example.org?x=1","https://user@example.org","https://example.org#fragment","https://-bad.example"})ok(!HubBootstrap.validOrigin(invalid));
  HubBootstrap h=new HubBootstrap();long now=System.currentTimeMillis();ok(h.fresh(now));ok(!h.fresh(h.created+600001));ok(!h.fresh(h.created-1));
  byte[] key=new byte[32],iv=new byte[12];SecureRandom random=new SecureRandom();random.nextBytes(key);random.nextBytes(iv);
  Cipher rsa=Cipher.getInstance("RSA/ECB/OAEPPadding");rsa.init(Cipher.ENCRYPT_MODE,h.keys.getPublic(),HubBootstrap.oaep());String wrapped=HubBootstrap.encode(rsa.doFinal(key));
  byte[] message="{\"test\":true}".getBytes(StandardCharsets.UTF_8);
  Cipher aes=Cipher.getInstance("AES/GCM/NoPadding");aes.init(Cipher.ENCRYPT_MODE,new SecretKeySpec(key,"AES"),new GCMParameterSpec(128,iv));aes.updateAAD(HubBootstrap.aad(HubBootstrap.ORIGIN,h.challenge,HubBootstrap.APP));
  byte[] sealed=aes.doFinal(message);
  String nonce=HubBootstrap.encode(iv),ciphertext=HubBootstrap.encode(sealed);
  ok(Arrays.equals(message,h.unwrap(wrapped,nonce,ciphertext,now)));
  byte[] corrupt=sealed.clone();corrupt[0]^=1;reject(()->h.unwrap(wrapped,nonce,HubBootstrap.encode(corrupt),now));
  reject(()->h.unwrap(wrapped,nonce,ciphertext,h.created+600001));
  HubBootstrap other=new HubBootstrap();reject(()->other.unwrap(wrapped,nonce,ciphertext,System.currentTimeMillis()));
  Cipher wrong=Cipher.getInstance("AES/GCM/NoPadding");wrong.init(Cipher.ENCRYPT_MODE,new SecretKeySpec(key,"AES"),new GCMParameterSpec(128,iv));wrong.updateAAD(HubBootstrap.aad(HubBootstrap.ORIGIN,h.challenge,"novelvault"));
  String wrongApp=HubBootstrap.encode(wrong.doFinal(message));reject(()->h.unwrap(wrapped,nonce,wrongApp,now));
  reject(()->HubBootstrap.decode("YWJj=",3));reject(()->HubBootstrap.decode("YWJj",2));reject(()->HubBootstrap.decode("AB",1));
  ok(HubBootstrap.matching(HubBootstrap.ORIGIN,"avatar",h.challenge,h.challenge,"sbr-hub/1"));ok(!HubBootstrap.matching(HubBootstrap.ORIGIN,"novelvault",h.challenge,h.challenge,"sbr-hub/1"));ok(!HubBootstrap.matching("https://other.example","avatar",h.challenge,h.challenge,"sbr-hub/1"));
  ok(HubBootstrap.unexpired(now/1000+60,now));ok(!HubBootstrap.unexpired(now/1000,now));ok(!HubBootstrap.token("token\r\nheader"));ok(HubBootstrap.token("abcdefghijklmnopqrstuv012345"));
  System.out.println("Hub bootstrap crypto/expiry/scope checks passed");
 }
}
