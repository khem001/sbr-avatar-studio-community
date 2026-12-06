package com.sbr.avatar;
import java.io.IOException;
public final class PhysicsGroupsTest {
 static void ok(boolean v){if(!v)throw new AssertionError();}
 interface Run{void run()throws Exception;}
 static void reject(Run r)throws Exception{try{r.run();}catch(IOException expected){return;}throw new AssertionError("Invalid physics group accepted");}
 public static void main(String[] args)throws Exception{
  PhysicsGroups g=new PhysicsGroups();g.accept("Hair",85,9);g.accept("Hair",85,9);ok(g.size()==1);
  reject(()->g.accept("Hair",86,9));reject(()->g.accept("Hair",85,10));
  reject(()->g.accept("bad id",85,9));reject(()->g.accept("Bad",Double.NaN,9));reject(()->g.accept("Bad",85,26));
  for(int i=0;i<31;i++)g.accept("G"+i,85,9);ok(g.size()==32);reject(()->g.accept("Overflow",85,9));g.accept("Hair",85,9);
  System.out.println("Physics group consistency, range, identity and count passed");
 }
}
