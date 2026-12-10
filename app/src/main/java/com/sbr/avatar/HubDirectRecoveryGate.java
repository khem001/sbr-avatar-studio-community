package com.sbr.avatar;
/** Worker-confined local hold of a failed request, never a server lease or credential.
 * Fresh authenticated poll on each wake; one expiry-bound followup, no repeated body attempts.
 */
final class HubDirectRecoveryGate {
 private String request="";private long expiry;
 void clear(){request="";expiry=0;}
 void failed(String id,long expires,long now){if(id==null||expires<=now){clear();return;}request=id;expiry=expires;}
 long pendingDelay(long now){if(expiry<=now){clear();return -1;}return Math.max(1,expiry-now+1);}
 long blockedDelay(String id,long now){long delay=pendingDelay(now);return request.equals(id)?delay:-1;}
}
