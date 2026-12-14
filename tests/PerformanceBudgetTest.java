package com.sbr.avatar;
public class PerformanceBudgetTest{
 static void check(boolean x){if(!x)throw new AssertionError();}
 public static void main(String[] a){PerformanceBudget p=new PerformanceBudget();
 check(p.update(0,true)==0);check(p.update(3,true)==2);check(PerformanceBudget.render(144,2)==30);
 for(int i=0;i<4;i++)check(p.update(0,true)==2);check(p.update(0,true)==1);
 check(p.update(4,true)==3);check(p.update(4,false)==0);check(PerformanceBudget.interval(33,1,64,true)==71);
 check(PerformanceBudget.interval(16,0,64,false)==16);check(PerformanceBudget.render(30,0)==30);
 check(PerformanceBudget.sharedRender(144,0,true,true)==30);check(PerformanceBudget.sharedRender(60,0,false,false)==60);
 check(PerformanceBudget.sharedRender(60,3,true,true)==20);check(PerformanceBudget.sharedRender(15,0,true,true)==15);
 check(PerformanceBudget.sharedInterval(16,0,0,false,true)==16);check(PerformanceBudget.sharedInterval(100,0,0,true,true)==100);
 check(PerformanceBudget.sharedInterval(16,0,0,false,false)==16);check(PerformanceBudget.sharedInterval(33,3,0,true,true)==150);
 check(PerformanceBudget.allowUpper(false,false,true));check(PerformanceBudget.allowUpper(false,true,false));check(!PerformanceBudget.allowUpper(true,true,false));
 check(PerformanceBudget.sharedRender(144,3,false,true)==144);
 check(PerformanceBudget.sharedInterval(16,3,120,false,true)==16);
 check(PerformanceBudget.allowUpper(false,true,true));
 check(!PerformanceBudget.allowUpper(true,false,true));
 check(PerformanceBudget.sharedRender(144,0,true,true)==30);
 check(PerformanceBudget.meshPressure(false,3,true)==0);
 check(PerformanceBudget.meshPressure(true,0,true)==1);
 check(PerformanceBudget.meshPressure(true,3,false)==2);
 check(PerformanceBudget.meshPressure(true,0,false)==0);
 check(PerformanceBudget.streamRender(true,60)==60);
 check(PerformanceBudget.streamRender(true,144)==144);
 check(PerformanceBudget.streamRender(false,144)==30);
 System.out.println("Performance budget tests passed");}
}