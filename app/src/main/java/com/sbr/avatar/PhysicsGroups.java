package com.sbr.avatar;
import java.io.IOException;
import java.util.*;

/** Explicit group IDs share one spring state, never a layer's displacement weight. */
final class PhysicsGroups {
 static final int MAX=32;
 private final Map<String,double[]> groups=new LinkedHashMap<>();
 void accept(String id,double stiff,double damp)throws IOException{
  if(id==null||!id.matches("[A-Za-z][A-Za-z0-9_-]{0,39}")||!Double.isFinite(stiff)||stiff<20||stiff>180||!Double.isFinite(damp)||damp<4||damp>25)throw new IOException("Invalid physics group");
  double[] old=groups.get(id);
  if(old!=null){if(old[0]!=stiff||old[1]!=damp)throw new IOException("Physics Group requires identical stiffness and damping: "+id);return;}
  if(groups.size()>=MAX)throw new IOException("สูงสุด 32 Physics Groups");groups.put(id,new double[]{stiff,damp});
 }
 int size(){return groups.size();}
}
