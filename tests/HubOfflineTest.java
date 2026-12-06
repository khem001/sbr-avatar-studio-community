package com.sbr.avatar;
public final class HubOfflineTest {
 public static void main(String[] args)throws Exception{
  if(HubBootstrap.enabled()||HubBootstrap.matching("","avatar","x","x","sbr-hub/1"))throw new AssertionError("Offline build enabled Connect");
  try{new HubBootstrap();}catch(java.security.GeneralSecurityException expected){System.out.println("Offline Connect guard passed");return;}
  throw new AssertionError("Offline bootstrap allowed");
 }
}
