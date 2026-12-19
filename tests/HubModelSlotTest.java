package com.sbr.avatar;
import java.io.*;
import java.nio.file.*;
public final class HubModelSlotTest {
 static void check(boolean b){if(!b)throw new AssertionError();}
 interface Action{void run()throws Exception;}
 static void reject(Action a)throws Exception{try{a.run();}catch(IOException expected){return;}throw new AssertionError("Accepted invalid slot");}
 public static void main(String[] args)throws Exception{
  String a=HubModelSlot.derive("device-qa","qa-iki"),b=HubModelSlot.derive("device-qa","another"),c=HubModelSlot.derive("other-device","qa-iki");
  check(HubModelSlot.valid(a)&&a.equals(HubModelSlot.derive("device-qa","qa-iki"))&&!a.equals(b)&&!a.equals(c));
  check(!HubModelSlot.valid("SBR Avatar.sbrmesh3")&&!HubModelSlot.valid("../"+a));
  reject(()->HubModelSlot.derive("../device","qa-iki"));reject(()->HubModelSlot.derive("device-qa","bad\nrequest"));
  Path root=Files.createTempDirectory("slot-test");try{
   File target=root.resolve(a).toFile(),other=root.resolve(b).toFile();
   HubModelSlot.requireUnused(target,false,false);
   reject(()->HubModelSlot.requireUnused(target,true,false));reject(()->HubModelSlot.requireUnused(target,false,true));
   Files.write(target.toPath(),new byte[]{1,2,3});
   reject(()->HubModelSlot.requireUnused(target,false,false));HubModelSlot.requireUnused(other,false,false);
   check(Files.readAllBytes(target.toPath()).length==3);
   Path link=root.resolve(c);Files.createSymbolicLink(link,root.resolve("missing"));
   reject(()->HubModelSlot.requireUnused(link.toFile(),false,false));Files.delete(link);
   Files.delete(target.toPath());
  }finally{Files.delete(root);}
  System.out.println("HubModelSlotTest passed");
 }
}
