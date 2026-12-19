package com.sbr.avatar;
/** Queue hints carry only a local session generation and a fixed wake kind. */
final class HubEventWake {
 static final String START="start",PUSH="push",MANUAL="manual",RECOVER="recover",REFRESH="refresh";
 static boolean valid(String kind){return START.equals(kind)||PUSH.equals(kind)||MANUAL.equals(kind)||RECOVER.equals(kind)||REFRESH.equals(kind);}
 static boolean allowed(String enabled,String generation,String kind){return enabled!=null&&!enabled.isEmpty()&&enabled.equals(generation)&&valid(kind);}
 static boolean recoveryOnly(String kind){return RECOVER.equals(kind);}
 static int manual(String kind){return recoveryOnly(kind)?2:MANUAL.equals(kind)?1:0;}
 static boolean refresh(String kind){return START.equals(kind)||PUSH.equals(kind)||REFRESH.equals(kind)||MANUAL.equals(kind)||RECOVER.equals(kind);}
 // A wake may refresh negotiation without re-registering an unchanged FCM token.
 static boolean refreshRegistration(String kind){return START.equals(kind)||REFRESH.equals(kind);}
}
