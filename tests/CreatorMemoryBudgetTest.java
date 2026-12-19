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
  long weight=468065838L,system=512*m;
  ok(CreatorMemoryBudget.semanticReserve(weight,false)==4096*m);
  ok(CreatorMemoryBudget.semanticReserve(weight,true)==3072*m);
  ok(CreatorMemoryBudget.semanticReserve(600*m,true)==3600*m);
  ok(CreatorMemoryBudget.permitSemantic(system+4096*m,system,false,weight,false));
  ok(!CreatorMemoryBudget.permitSemantic(system+4096*m-1,system,false,weight,false));
  ok(CreatorMemoryBudget.permitSemantic(system+3072*m,system,false,weight,true));
  ok(!CreatorMemoryBudget.permitSemantic(system+3072*m-1,system,false,weight,true));
  ok(!CreatorMemoryBudget.permitSemantic(system+4096*m,system,true,weight,true));
  ok(!CreatorMemoryBudget.permitSemantic(Long.MAX_VALUE,0,false,Long.MAX_VALUE,true));
  ok(!CreatorMemoryBudget.permitSemantic(system,-1,false,weight,true));
  ok(CreatorMemoryBudget.semanticThreads(8,8)==8&&CreatorMemoryBudget.semanticThreads(6,4)==4);
  ok(CreatorMemoryBudget.semanticThreads(3,8)==2&&CreatorMemoryBudget.semanticThreads(1,0)==1);
  long high=4096L*4096,editor=CreatorMemoryBudget.editorReserve(high,false),restore=CreatorMemoryBudget.editorReserve(high,true);
  ok(editor==320*m&&restore==576*m);
  ok(CreatorMemoryBudget.permitEditor(system+editor,system,false,high,false));
  ok(!CreatorMemoryBudget.permitEditor(system+editor-1,system,false,high,false));
  ok(!CreatorMemoryBudget.permitEditor(system+restore,system,true,high,true));
  ok(!CreatorMemoryBudget.permitEditor(Long.MAX_VALUE,system,false,high+1,true));
  long iki=CreatorMemoryBudget.ikiHighReserve();
  ok(CreatorMemoryBudget.permitIkiHigh(system+iki,system,false));
  ok(!CreatorMemoryBudget.permitIkiHigh(system+iki-1,system,false));
  ok(!CreatorMemoryBudget.permitIkiHigh(system+iki,system,true));
  ok(!CreatorMemoryBudget.permitIkiPsdHigh(system+iki,system,false,192*m-1));
  ok(CreatorMemoryBudget.permitIkiPsdHigh(system+iki,system,false,192*m));
  CreatorMemoryBudget.Gate gate=new CreatorMemoryBudget.Gate();
  ok(gate.due(100)&&!gate.allowed());
  gate.sample(100,false);ok(!gate.due(15099)&&gate.due(15100)&&!gate.allowed());
  gate.sample(15100,true);ok(gate.allowed()&&!gate.due(20099)&&gate.due(20100));
  gate.reset();ok(gate.due(15100)&&!gate.allowed());
  System.out.println("CreatorMemoryBudgetTest: "+checks+" checks passed");
 }
}
