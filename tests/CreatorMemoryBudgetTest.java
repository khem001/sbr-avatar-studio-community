package com.sbr.avatar;
public final class CreatorMemoryBudgetTest{
 static int checks;
 static void ok(boolean v){if(!v)throw new AssertionError();checks++;}
 public static void main(String[] args){
  long m=CreatorMemoryBudget.MIB,need=CreatorMemoryBudget.reserve(8000000);
  ok(need==64*m+64000000);
  ok(CreatorMemoryBudget.permit(200*m+need,200*m,false,0,8000000));
  ok(!CreatorMemoryBudget.permit(200*m+need-1,200*m,false,0,8000000));
  ok(!CreatorMemoryBudget.permit(2*1024*m,200*m,true,0,8000000));
  ok(!CreatorMemoryBudget.permit(2*1024*m,200*m,false,3,8000000));
  ok(!CreatorMemoryBudget.permit(2*1024*m,200*m,false,0,8000001));
  ok(!CreatorMemoryBudget.permit(100*m,200*m,false,0,1));
  System.out.println("CreatorMemoryBudgetTest: "+checks+" checks passed");
 }
}
