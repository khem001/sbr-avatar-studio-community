package com.sbr.avatar;
/** Independent tracking/render budget, gradual thermal recovery. No device benchmark assumptions. */
final class PerformanceBudget {
 // New explicit opt-in key: old presets wrote adaptive=true without consent.
 static final String ADAPTIVE_KEY="adaptivePerformanceV37";
 static final String[] NAMES={"Eco","Gaming","Smart Auto","Discord HD","Maximum"};
 static final int[] INTERVAL={100,67,33,33,16};
 static final int[] RENDER={30,30,60,60,144};
 static final int[] FPS_INDEX={0,0,1,1,4};
 static final int[] QUALITY_INDEX={0,2,2,2,3};
 private int level=0, cool=0;
 int update(int thermal, boolean adaptive){
  if(!adaptive){level=0;cool=0;return level;}
  int desired=thermal>=4?3:thermal>=3?2:thermal>=2?1:0;
  if(desired>level){level=desired;cool=0;}
  else if(desired<level){if(++cool>=5){level--;cool=0;}}
  else cool=0;
  return level;
 }
 static int interval(int requested,int level,float cost,boolean adaptive){
  int v=Math.max(16,requested);if(adaptive)v=Math.max(v,(int)Math.ceil(cost*1.10f));
  if(level>=3)v=Math.max(v,150);else if(level==2)v=Math.max(v,100);else if(level==1)v=Math.max(v,50);
  return v;
 }
 static int render(int requested,int level){return Math.max(15,Math.min(requested,level>=3?20:level==2?30:level==1?45:144));}
 // Runtime coexistence limits: do not overwrite the user's stored settings.
 static int sharedRender(int requested,int level,boolean adaptive,boolean voice){return render(adaptive&&voice?Math.min(requested,30):requested,adaptive?level:0);}
 // Recording encoder remains 30 FPS; layout preview follows the explicit preview setting.
 static int streamRender(boolean preview,int selected){return preview?render(selected,0):30;}
 static int meshPressure(boolean enabled,int level,boolean voice){return enabled?Math.min(2,Math.max(level,voice?1:0)):0;}
 static int sharedInterval(int requested,int level,float cost,boolean adaptive,boolean voice){return interval(adaptive&&voice?Math.max(requested,67):requested,adaptive?level:0,cost,adaptive);}
 static boolean allowUpper(boolean adaptive,boolean hot,boolean voice){return !adaptive||(!voice&&!hot);}
}
