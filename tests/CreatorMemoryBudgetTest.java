package com.sbr.avatar;
public final class CreatorMemoryBudgetTest{
 static int checks;
 static void ok(boolean v){if(!v)throw new AssertionError();checks++;}
 public static void main(String[] args){
  long m=CreatorMemoryBudget.MIB,need=CreatorMemoryBudget.reserve(8000000);
  ok(need==64*m+64000000);
  ok(CreatorMemoryBudget.permit(200*m+need,200*m,false,8000000));
  ok(!CreatorMemoryBudget.permit(200*m+need-1,200*m,false,8000000));
  ok(!CreatorMemoryBudget.permit(2*1024*m,200*m,true,8000000));
  ok(!CreatorMemoryBudget.permit(2*1024*m,200*m,false,8000001));
  ok(!CreatorMemoryBudget.permit(100*m,200*m,false,1));
  ok(CreatorMemoryBudget.permitImport(1024*m,200*m,false));
  ok(CreatorMemoryBudget.permitImport(712*m,200*m,false));
  ok(!CreatorMemoryBudget.permitImport(712*m-1,200*m,false));
  ok(!CreatorMemoryBudget.permitImport(600*m,200*m,false));
  ok(!CreatorMemoryBudget.permitImport(1024*m,200*m,true));
  ok(!CreatorMemoryBudget.permitImport(1024*m,-1,false));
  ok(CreatorMemoryBudget.permitLarge(2048*m,200*m,false,8000000));
  ok(!CreatorMemoryBudget.permitLarge(2048*m,200*m,true,8000000));
  CreatorMemoryBudget.Gate gate=new CreatorMemoryBudget.Gate();
  ok(gate.due(100)&&!gate.allowed());
  gate.sample(100,false);ok(!gate.due(15099)&&gate.due(15100)&&!gate.allowed());
  gate.sample(15100,true);ok(gate.allowed()&&!gate.due(20099)&&gate.due(20100));
  gate.reset();ok(gate.due(15100)&&!gate.allowed());
  System.out.println("CreatorMemoryBudgetTest: "+checks+" checks passed");
 }
}
