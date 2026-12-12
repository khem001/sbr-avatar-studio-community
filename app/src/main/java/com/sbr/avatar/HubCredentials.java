package com.sbr.avatar;
import android.content.Context;
import android.content.SharedPreferences;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import javax.crypto.*;
import javax.crypto.spec.GCMParameterSpec;
import org.json.JSONObject;

/** AES-GCM encrypted preferences; keys remain in Android Keystore. No export of secrets. */
final class HubCredentials {
 private static final String ALIAS="sbr-avatar-hub-credentials-v1";
 private final SharedPreferences prefs;
 HubCredentials(Context c){prefs=c.getSharedPreferences("avatar_hub_v1",Context.MODE_PRIVATE);if(prefs.contains("fallback_polling"))prefs.edit().remove("fallback_polling").apply();}
 boolean exists(){return prefs.contains("sealed");}
 boolean readGranted(){return exists()&&prefs.getBoolean("local_read_granted",false);}
 String connectSession(){return readGranted()?prefs.getString("connect_event_session",""):"";}
 synchronized String enableConnect()throws IOException{if(!readGranted())throw new IOException("Read permission required");String token=java.util.UUID.randomUUID().toString();if(!prefs.edit().putString("connect_event_session",token).remove("connect_fgs_timeout").commit())throw new IOException("Connect session save failed");return token;}
 synchronized void disableConnect(){if(!prefs.edit().remove("connect_event_session").commit())throw new IllegalStateException("Connect session revoke failed");}
 boolean timedOut(){return readGranted()&&prefs.getBoolean("connect_fgs_timeout",false);}
 void setTimedOut(boolean value){prefs.edit().putBoolean("connect_fgs_timeout",value).apply();}
 boolean creatorGranted(){return readGranted()&&prefs.getBoolean("creator_granted",false);}
 synchronized void grantCreator(boolean value)throws IOException{if(value&&!readGranted())throw new IOException("Read permission required");SharedPreferences.Editor edit=prefs.edit().putBoolean("creator_granted",value);if(!value)edit.remove("publish_rights");if(!edit.commit())throw new IOException("Creator grant failed");}
 String diagnosticsGrant(){return readGranted()?prefs.getString("diagnostics_grant",""):"";}
 synchronized void grantDiagnostics(boolean value)throws IOException{
  if(value&&!readGranted())throw new IOException("Read permission required");
  SharedPreferences.Editor edit=prefs.edit();if(value)edit.putString("diagnostics_grant",java.util.UUID.randomUUID().toString());else edit.remove("diagnostics_grant");
  if(!edit.commit())throw new IOException("Diagnostics grant failed");
 }
 boolean publishGranted(){return creatorGranted()&&!prefs.getString("publish_rights","").isEmpty();}
 String publishRights()throws IOException{if(!publishGranted())throw new IOException("Publication permission required");return HubPublishPolicy.rights(prefs.getString("publish_rights",""));}
 synchronized void grantPublish(String declaration)throws IOException{SharedPreferences.Editor edit=prefs.edit();if(declaration==null)edit.remove("publish_rights");else{if(!creatorGranted())throw new IOException("Creator permission required");edit.putString("publish_rights",HubPublishPolicy.rights(declaration));}if(!edit.commit())throw new IOException("Publication grant failed");}
 synchronized void grantRead(boolean value)throws IOException{if(value&&!exists())throw new IOException("Pair first");SharedPreferences.Editor edit=prefs.edit().putBoolean("local_read_granted",value);if(!value)edit.remove("creator_granted").remove("publish_rights").remove("diagnostics_grant").remove("connect_fgs_timeout").remove("connect_event_session");if(!edit.commit())throw new IOException("Grant save failed");}
 private static KeyStore store()throws Exception{KeyStore s=KeyStore.getInstance("AndroidKeyStore");s.load(null);return s;}
 private static SecretKey key(boolean create)throws Exception{
  KeyStore s=store();if(!s.containsAlias(ALIAS)){
   if(!create)throw new IOException("Keystore key missing");
   KeyGenerator g=KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES,"AndroidKeyStore");
   g.init(new KeyGenParameterSpec.Builder(ALIAS,KeyProperties.PURPOSE_ENCRYPT|KeyProperties.PURPOSE_DECRYPT)
    .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).setKeySize(256).build());g.generateKey();
  }
  return (SecretKey)store().getKey(ALIAS,null);
 }
 private static byte[] aad(){return (HubBootstrap.ORIGIN+"\n"+HubBootstrap.APP+"\ncredentials-v1").getBytes(StandardCharsets.UTF_8);}
 static void validate(JSONObject c)throws Exception{
  if(!HubBootstrap.enabled()||!HubBootstrap.ORIGIN.equals(c.getString("origin"))||!HubBootstrap.APP.equals(c.getString("app_id"))||!HubBootstrap.PROTOCOL.equals(c.getString("protocol"))||!HubBootstrap.identifier(c.getString("installation_id"))||!HubBootstrap.token(c.getString("service_token"))||!HubBootstrap.token(c.getString("installation_token"))||!HubBootstrap.unexpired(c.getLong("expires_at"),System.currentTimeMillis()))throw new IOException("Invalid or expired installation");
 }
 synchronized void save(JSONObject c)throws Exception{
  validate(c);Cipher enc=Cipher.getInstance("AES/GCM/NoPadding");enc.init(Cipher.ENCRYPT_MODE,key(true));enc.updateAAD(aad());
  String sealed=HubBootstrap.encode(enc.getIV())+"."+HubBootstrap.encode(enc.doFinal(c.toString().getBytes(StandardCharsets.UTF_8)));
  if(!prefs.edit().putString("sealed",sealed).remove("connect_event_session").remove("connect_fgs_timeout").remove("local_read_granted").remove("creator_granted").remove("publish_rights").remove("diagnostics_grant").commit())throw new IOException("Credential save failed");
 }
 synchronized JSONObject read()throws Exception{
  String raw=prefs.getString("sealed","");String[] parts=raw.split("\\.",-1);if(parts.length!=2)throw new IOException("No valid saved pairing");
  byte[] iv=HubBootstrap.decode(parts[0],12);if(iv.length!=12)throw new IOException("Invalid credential IV");
  Cipher dec=Cipher.getInstance("AES/GCM/NoPadding");dec.init(Cipher.DECRYPT_MODE,key(false),new GCMParameterSpec(128,iv));dec.updateAAD(aad());
  JSONObject c=new JSONObject(new String(dec.doFinal(HubBootstrap.decode(parts[1],8192)),StandardCharsets.UTF_8));validate(c);return c;
 }
 synchronized void forget()throws Exception{
  if(!prefs.edit().remove("sealed").remove("connect_event_session").remove("connect_fgs_timeout").remove("local_read_granted").remove("creator_granted").remove("publish_rights").remove("diagnostics_grant").commit())throw new IOException("Could not clear local pairing");
  KeyStore s=store();if(s.containsAlias(ALIAS))s.deleteEntry(ALIAS);
 }
}
