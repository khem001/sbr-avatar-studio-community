package com.sbr.avatar;
import java.io.*;
public final class LargeTextureBudgetTest {
 static int checks;
 static void ok(boolean b){if(!b)throw new AssertionError();checks++;}
 interface Action{void run()throws Exception;}
 static void reject(Action a)throws Exception{try{a.run();}catch(IOException expected){checks++;return;}throw new AssertionError();}
 static String hash(int i){return String.format("%064x",i);}
 public static void main(String[] args)throws Exception{
  LargeTextureBudget b=new LargeTextureBudget();long m=LargeTextureBudget.MIB;
  for(int i=0;i<8;i++)b.add(hash(i),2*m,1000,1000);
  ok(b.uniqueBytes==16*m&&b.uniqueCount()==8);
  reject(()->b.add(hash(8),1,1,1));reject(()->b.add(hash(0),1,1,1));
  for(int i=0;i<8;i++)b.reference(hash(i));b.finish();
  ok(b.logicalBytes==16*m&&b.logicalPixels==8000000&&!b.legacyTextureBudget());
  for(int i=0;i<8;i++)b.reference(hash(i));ok(b.logicalBytes==32*m);reject(()->b.reference(hash(0)));
  reject(()->b.reference(hash(99)));
  LargeTextureBudget p=new LargeTextureBudget();p.add(hash(1),1,2000,2000);
  for(int i=0;i<8;i++)p.reference(hash(1));reject(()->p.reference(hash(1)));
  LargeTextureBudget u=new LargeTextureBudget();u.add(hash(1),1,1,1);u.add(hash(2),1,1,1);u.reference(hash(1));reject(u::finish);
  reject(()->u.add(hash(3),16*m+1,1,1));reject(()->u.add(hash(3),1,4097,1));
  LargeTextureBudget small=new LargeTextureBudget();small.add(hash(1),1,1,1);small.reference(hash(1));small.finish();ok(small.legacyTextureBudget());
  LargeTextureBudget hd=new LargeTextureBudget();hd.add(hash(1),16*m,4096,4096);hd.reference(hash(1));hd.finish();
  ok(!hd.legacyTextureBudget()&&hd.maxWidth==4096&&hd.maxImageBytes==16*m);
  reject(()->hd.reference(hash(1)));
  LargeTextureBudget wide=new LargeTextureBudget();wide.add(hash(1),100,4096,1);wide.reference(hash(1));wide.finish();ok(!wide.legacyTextureBudget());
  System.out.println("LargeTextureBudgetTest: "+checks+" checks passed");
 }
}
