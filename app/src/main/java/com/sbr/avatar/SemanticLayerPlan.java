package com.sbr.avatar;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.function.BooleanSupplier;
import org.json.*;
/** Exact AnimeSeg palette evidence from imported maps or the local adapter.
 * Planning only, not a proof of semantic correctness or hidden geometry. */
final class SemanticLayerPlan {
 static final int SIDE=768,N=SIDE*SIDE;
 static final class Cache{
  private long epoch;private String source,model;private int width,height;private byte[] labels;
  synchronized long ticket(){return epoch;}
  synchronized byte[] get(long ticket,String sha,String key,int w,int h){
   return ticket==epoch&&sha!=null&&sha.equals(source)&&key!=null&&key.equals(model)&&w==width&&h==height&&labels!=null?labels.clone():null;
  }
  synchronized boolean put(long ticket,String sha,String key,int w,int h,byte[] value)throws IOException{
   if(ticket!=epoch||sha==null||key==null||value==null||value.length!=ImageMaskEngine.editorCount(w,h))return false;
   for(byte v:value)if((v&255)>=12)return false;
   source=sha;model=key;width=w;height=h;labels=value.clone();return true;
  }
  synchronized void clear(){epoch++;source=model=null;labels=null;width=height=0;}
 }
 static JSONObject reviewRow(JSONObject report,String role)throws Exception{
  JSONArray rows=report.getJSONArray("layers");
  for(int j=0;j<rows.length();j++){JSONObject r=rows.getJSONObject(j);if(role.equals(r.getString("role")))return r;}
  throw new IOException("Missing review role");
 }
 private static boolean roleClass(String role,int cls){
  switch(role){
   case "face":return cls==2;
   case "body":case "arm_L":case "arm_R":return cls==1||cls==10;
   case "mouth":return cls==9;
   case "nose":return cls==8;
   case "eye_L":case "eye_R":return cls==4||cls==5;
   case "brow_L":case "brow_R":return cls==6||cls==7;
   case "hair_front":case "hair_back":return cls==3;
   case "extra_body_clothes":return cls==10;
   default:return false;
  }
 }
 // The provider labels the two eyes (4/5) and brows (6/7) separately,
 // but its class numbering is not the user's character-side convention.
 // Derive the class from the existing positive prompts, never hard-code L/R.
 private static int pairedFeatureClass(LayerPromptPlan plan,byte[] labels,String role)throws IOException{
  if(!role.matches("(eye|brow)_[LR]"))return -1;
  String sibling=role.substring(0,role.length()-1)+(role.endsWith("L")?"R":"L");
  int own=-1,other=-1;
  for(LayerPromptPlan.Layer l:plan.layers){
   boolean target=l.role.equals(role);
   if(!target&&!l.role.equals(sibling))continue;
   int observed=-1;
   for(int k=0;k<l.tags.length;k++)if(l.tags[k]==1){
    int x=(int)l.xy[k*2],y=(int)l.xy[k*2+1],cls=labels[y*plan.width+x]&255;
    if(!roleClass(role,cls)||(observed>=0&&observed!=cls))throw new IOException("Ambiguous bilateral feature evidence");
    observed=cls;
   }
   if(target)own=observed;else other=observed;
  }
  if(own<0||own==other)throw new IOException("Ambiguous bilateral feature evidence");
  return own;
 }
 // Reinforce a warned prompt with a nearby solid same-class pixel.
 // Only existing roles and original prompt signs, no hidden-art guesses.
 static LayerPromptPlan repairProposal(LayerPromptPlan prior,JSONObject review,byte[] labels,String role,BooleanSupplier cancel)throws Exception{
  int w=prior.width,h=prior.height;
  boolean original=prior.originalPixels();
  int pixels=original?ImageMaskEngine.editorCount(w,h):ImageMaskEngine.count(w,h);
  int scale=(int)Math.ceil(FaceHintMath.minimumScale(w,h,original));
  if(labels==null||labels.length!=pixels||!"sbr-layer-review/1".equals(review.getString("format")))throw new IOException("Semantic repair evidence");
  if(original&&(review.optInt("width",-1)!=w||review.optInt("height",-1)!=h))throw new IOException("Repair canvas mismatch");
  JSONObject row=reviewRow(review,role);
  if(row.has("eye_split")||row.has("reconstruction")||row.getInt("positive_missing")+row.getInt("negative_retained")<=0)throw new IOException("No eligible prompt warning");
  String source=review.getString("source_sha256"),bg=review.isNull("background_sha256")?null:review.getString("background_sha256");
  prior.bind(source,bg,prior.parentHash);
  int featureClass=pairedFeatureClass(prior,labels,role);
  JSONObject json=new JSONObject(prior.boundJson(source,bg,prior.parentHash)).put("parent_bundle_sha256",review.getString("bundle_sha256"));
  JSONArray layers=json.getJSONArray("layers");int added=0;
  for(int j=0;j<layers.length();j++){
   JSONObject layer=layers.getJSONObject(j);if(!role.equals(layer.getString("role")))continue;
   JSONArray pts=layer.getJSONArray("points");int count=pts.length();
   Set<Integer> failures=failedPrompts(row,count);
   if(original&&failures==null)throw new IOException("Original-resolution repair requires exact prompt evidence");
   if(failures!=null){
    int positive=0,negative=0;
    for(int k:failures){if(pts.getJSONArray(k).getInt(2)==1)positive++;else negative++;}
    if(positive!=row.getInt("positive_missing")||negative!=row.getInt("negative_retained"))throw new IOException("Prompt evidence mismatch");
   }
   for(int k=0;k<count&&added<2&&pts.length()<SamMaskMath.MAX_POINTS;k++){
    if(failures!=null&&!failures.contains(k))continue;
    ImageMaskEngine.check(cancel);JSONArray p=pts.getJSONArray(k);int tag=p.getInt(2);
    if(tag==1&&row.getInt("positive_missing")==0||tag==0&&row.getInt("negative_retained")==0)continue;
    int x=(int)p.getDouble(0),y=(int)p.getDouble(1),cls=labels[y*w+x]&255;
    boolean targetClass=featureClass>=0?cls==featureClass:roleClass(role,cls);
    if(cls>=12||!targetClass&&tag==1||targetClass&&tag==0)continue;
    boolean found=false;
    // Preserve the same analysis-space search distances at high DPI.
    for(int dist:new int[]{6*scale,4*scale,3*scale}){
     for(int[] dir:new int[][]{{1,0},{-1,0},{0,1},{0,-1}}){
      int nx=x+dir[0]*dist,ny=y+dir[1]*dist;
      if(nx<scale||nx>=w-scale||ny<scale||ny>=h-scale)continue;
      boolean solid=true;
      for(int step=0;step<=dist&&solid;step++)if((labels[(y+dir[1]*step)*w+x+dir[0]*step]&255)!=cls)solid=false;
      for(int dy=-scale;dy<=scale&&solid;dy++)for(int dx=-scale;dx<=scale;dx++)if((labels[(ny+dy)*w+nx+dx]&255)!=cls)solid=false;
      for(int z=0;z<pts.length()&&solid;z++){JSONArray q=pts.getJSONArray(z);if(Math.hypot(nx-q.getDouble(0),ny-q.getDouble(1))<3*scale)solid=false;}
      if(solid){pts.put(new JSONArray().put(nx).put(ny).put(tag));added++;found=true;break;}
     }
     if(found)break;
    }
   }
  }
  if(added==0)throw new IOException("No additional supported repair points");
  return LayerPromptPlan.read(new ByteArrayInputStream(json.toString().getBytes(StandardCharsets.UTF_8)),w,h,original);
 }
 private static Set<Integer> failedPrompts(JSONObject row,int count)throws Exception{
  if(!row.has("prompt_count")&&!row.has("failed_prompt_indices"))return null;
  JSONArray indices=row.getJSONArray("failed_prompt_indices");
  if(row.getInt("prompt_count")!=count||count<1||count>SamMaskMath.MAX_POINTS||indices.length()>count)throw new IOException("Prompt evidence count");
  Set<Integer> out=new HashSet<>();
  for(int i=0;i<indices.length();i++){
   int k=indices.getInt(i);if(k<0||k>=count||!out.add(k))throw new IOException("Prompt evidence index");
  }
  if(out.size()!=row.getInt("positive_missing")+row.getInt("negative_retained"))throw new IOException("Prompt evidence count mismatch");
  return out;
 }
 static boolean repairImproves(JSONObject before,JSONObject after,String role)throws Exception{
  if(!before.getString("bundle_sha256").equals(after.getString("parent_bundle_sha256"))||!before.getString("source_sha256").equals(after.getString("source_sha256"))||!Objects.equals(before.optString("background_sha256"),after.optString("background_sha256")))return false;
  JSONArray rows=before.getJSONArray("layers");
  if(rows.length()!=after.getJSONArray("layers").length()||after.getInt("generated")!=1)return false;
  for(int j=0;j<rows.length();j++){
   JSONObject old=rows.getJSONObject(j),next=reviewRow(after,old.getString("role"));
   if(!role.equals(old.getString("role"))&&(!old.getString("sha256").equals(next.getString("sha256"))||
      !Objects.equals(old.optString("frame"),next.optString("frame"))))return false;
  }
  JSONObject a=reviewRow(before,role),b=reviewRow(after,role);
  int ap=a.getInt("positive_missing"),an=a.getInt("negative_retained"),bp=b.getInt("positive_missing"),bn=b.getInt("negative_retained");
  // Counts alone could hide an old correct point becoming wrong.
  // New reports identify exact failures; only a strict subset is accepted.
  Set<Integer> oldFailed=failedPrompts(a,a.optInt("prompt_count",-1));
  Set<Integer> newFailed=failedPrompts(b,b.optInt("prompt_count",-1));
  if(oldFailed!=null||newFailed!=null){
   if(oldFailed==null||newFailed==null||b.getInt("prompt_count")<a.getInt("prompt_count")||
      b.getInt("prompt_count")>a.getInt("prompt_count")+2||!oldFailed.containsAll(newFailed))return false;
  }
  long area=a.getLong("visible_pixels"),next=b.getLong("visible_pixels");
  if(bp>ap||bn>an||bp+bn>=ap+an||next*2<area||next>area*2||b.getJSONArray("warnings").toString().contains("near_full_canvas"))return false;
  Map<String,Integer> overlaps=new HashMap<>();
  JSONArray oldPairs=before.getJSONArray("paired_overlap"),newPairs=after.getJSONArray("paired_overlap");
  for(int j=0;j<oldPairs.length();j++){JSONObject p=oldPairs.getJSONObject(j);overlaps.put(p.getString("a")+"|"+p.getString("b"),p.getInt("overlap_pixels"));}
  for(int j=0;j<newPairs.length();j++){JSONObject p=newPairs.getJSONObject(j);if(p.getInt("overlap_pixels")>overlaps.getOrDefault(p.getString("a")+"|"+p.getString("b"),0))return false;}
  // A repaired eye/iris/mouth mask may lose coverage of an unchanged
  // clipped layer even while every prompt succeeds. Preserve the observed
  // coverage evidence of existing clip relationships, not a guessed order.
  if(!preservesClipCoverage(before,after))return false;
  return true;
 }
 private static boolean preservesClipCoverage(JSONObject before,JSONObject after)throws Exception{
  JSONObject old=before.optJSONObject("structure"),next=after.optJSONObject("structure");
  if(old==null)return true; // legacy report without structure evidence
  JSONArray previous=old.optJSONArray("clip_coverage");
  if(previous==null)return true;
  JSONArray current=next==null?null:next.optJSONArray("clip_coverage");
  if(current==null)return previous.length()==0;
  Map<String,JSONObject> byKey=new HashMap<>();
  for(int i=0;i<current.length();i++){
   JSONObject c=current.getJSONObject(i);
   if(byKey.put(c.getString("role")+"|"+c.getString("mask"),c)!=null)return false;
  }
  for(int i=0;i<previous.length();i++){
   JSONObject a=previous.getJSONObject(i),b=byKey.get(a.getString("role")+"|"+a.getString("mask"));
   if(b==null)return false;
   long ac=a.getLong("visible_pixels"),bc=b.getLong("visible_pixels"),ai=a.getLong("inside_pixels"),bi=b.getLong("inside_pixels");
   if(ac<1||bc<1||ai<0||bi<0||ai>ac||bi>bc||bc-bi>ac-ai||bi*ac<ai*bc)return false;
  }
  return true;
 }
 // Fixed square input matches the documented Mask2Former pipeline.
 // Explicitly composite transparent pixels against white before normalization.
 static void rgb(float[] input,int at,int argb){
  float a=(argb>>>24)/255f;
  input[at]=((((argb>>>16)&255)/255f*a+(1-a))-.485f)/.229f;
  input[N+at]=((((argb>>>8)&255)/255f*a+(1-a))-.456f)/.224f;
  input[2*N+at]=(((argb&255)/255f*a+(1-a))-.406f)/.225f;
 }
 static byte[] resizeLabels(int[] raw,int w,int h,BooleanSupplier cancel)throws IOException{
  return resizeLabels(raw,w,h,false,cancel);
 }
 static byte[] resizeLabels(int[] raw,int w,int h,boolean original,BooleanSupplier cancel)throws IOException{
  int n=original?ImageMaskEngine.editorCount(w,h):ImageMaskEngine.count(w,h);
  if(raw==null||raw.length!=N)throw new IOException("Semantic tensor shape");
  for(int i=0;i<N;i++){if((i&8191)==0)ImageMaskEngine.check(cancel);if(raw[i]<0||raw[i]>=12)throw new IOException("Semantic class out of range");}
  byte[] out=new byte[n];
  for(int y=0;y<h;y++){
   ImageMaskEngine.check(cancel);int sy=Math.min(SIDE-1,(int)((2L*y+1)*SIDE/(2L*h)));
   for(int x=0;x<w;x++){int sx=Math.min(SIDE-1,(int)((2L*x+1)*SIDE/(2L*w)));out[y*w+x]=(byte)raw[sy*SIDE+sx];}
  }
  return out;
 }
 static final int[] PALETTE={0x000000,0xffdcb4,0x6496ff,0xff0000,0x00ffff,0xffff00,0x96ff00,0x00ff64,0xff8c00,0xff0096,0xb400ff,0x808000};
 static int label(int argb)throws IOException{
  if((argb>>>24)!=255)throw new IOException("Semantic map must be opaque");
  int rgb=argb&0xffffff;for(int i=0;i<PALETTE.length;i++)if(PALETTE[i]==rgb)return i;
  throw new IOException("Unknown semantic palette color; use exact 12-class PNG without resizing/filtering");
 }
 static final class Seed{
  final int x,y,count;
  final int[] support;
  final int left,top,right,bottom;
  Seed(int x,int y,int count,int[] support,int left,int top,int right,int bottom){
   this.x=x;this.y=y;this.count=count;this.support=support;this.left=left;this.top=top;this.right=right;this.bottom=bottom;
  }
 }
 // Connected evidence: ignore disconnected specks, reject competing large
 // instances rather than seeding a centroid between two different objects.
 // The queue and visited bitset are shared across classes, bounded by canvas.
 private static final class Components{
  final int[] queue;final BitSet visited=new BitSet();
  Components(int n){queue=new int[n];}
  Seed seed(byte[] labels,int w,int h,int kind,int minY,BooleanSupplier cancel)throws IOException{
   return seed(labels,w,h,kind,minY,0,w,cancel);
  }
  Seed seed(byte[] labels,int w,int h,int kind,int minY,int minX,int maxX,BooleanSupplier cancel)throws IOException{
   Choice choice=new Choice();visit(labels,w,h,kind,minY,minX,maxX,choice::accept,cancel);return choice.result();
  }
  void visit(byte[] labels,int w,int h,int kind,int minY,int minX,int maxX,java.util.function.Consumer<Seed> accept,BooleanSupplier cancel)throws IOException{
   visited.clear();int top=Math.max(0,minY);
   for(int y=top;y<h;y++){ImageMaskEngine.check(cancel);for(int x=0;x<w;x++){
    int first=y*w+x;if(visited.get(first)||(labels[first]&255)!=kind)continue;
    int head=0,tail=1;queue[0]=first;visited.set(first);long sx=0,sy=0;
    int left=w,upper=h,right=-1,bottom=-1;
    while(head<tail){
     if((head&4095)==0)ImageMaskEngine.check(cancel);
     int at=queue[head++],px=at%w,py=at/w;sx+=px;sy+=py;
     left=Math.min(left,px);right=Math.max(right,px);upper=Math.min(upper,py);bottom=Math.max(bottom,py);
     if(px>0)tail=add(labels,kind,at-1,tail);
     if(px+1<w)tail=add(labels,kind,at+1,tail);
     if(py>top)tail=add(labels,kind,at-w,tail);
     if(py+1<h)tail=add(labels,kind,at+w,tail);
    }
    if(tail<9)continue;
    double cx=sx/(double)tail,cy=sy/(double)tail,best=Double.POSITIVE_INFINITY;int bx=-1,by=-1;
    // Candidate interior extremes of this same connected component.
    // Fixed-size scratch only; never allocate another full-size mask.
    int[] edges={-1,-1,-1,-1};
    for(int i=0;i<tail;i++){
     if((i&4095)==0)ImageMaskEngine.check(cancel);
     int at=queue[i],px=at%w,py=at/w;
     if(px==0||px==w-1||px<minX||px>=maxX||py<=top||py>=h-1)continue;
     boolean interior=true;
     for(int dy=-1;dy<=1&&interior;dy++)for(int dx=-1;dx<=1;dx++)if((labels[at+dy*w+dx]&255)!=kind){interior=false;break;}
     if(!interior)continue;
     double d=(px-cx)*(px-cx)+(py-cy)*(py-cy);
     if(d<best){best=d;bx=px;by=py;}
     if(edges[0]<0||px<edges[0]%w)edges[0]=at;
     if(edges[1]<0||px>edges[1]%w)edges[1]=at;
     if(edges[2]<0||py<edges[2]/w)edges[2]=at;
     if(edges[3]<0||py>edges[3]/w)edges[3]=at;
    }
    if(bx<0)continue;
    int[] support=new int[8];int size=0;
    for(int at:edges)if(at>=0){support[size++]=at%w;support[size++]=at/w;}
    accept.accept(new Seed(bx,by,tail,Arrays.copyOf(support,size),left,upper,right,bottom));
   }}
  }
  private int add(byte[] labels,int kind,int at,int tail){
   if(!visited.get(at)&&(labels[at]&255)==kind){visited.set(at);queue[tail++]=at;}
   return tail;
  }
 }
 // Maintain the same largest/runner-up ambiguity rule for each role.
 private static final class Choice{
  int largest,runner;Seed chosen;
  void accept(Seed s){if(s.count>largest){runner=largest;largest=s.count;chosen=s;}else runner=Math.max(runner,s.count);}
  Seed result(){return runner*4L>=largest*3L?null:chosen;}
 }
 private static boolean upperHeadSupport(Seed s,Seed a,Seed b,int span){
  double mid=(a.x+b.x)*.5,eyeY=Math.min(a.y,b.y);
  if(s.left>mid||s.right<mid||s.top>eyeY||s.bottom<eyeY-span)return false;
  if(Math.abs(s.x-mid)<=span&&s.y<=eyeY)return true;
  for(int i=0;i<s.support.length;i+=2)if(Math.abs(s.support[i]-mid)<=span&&s.support[i+1]<=eyeY&&s.support[i+1]>=eyeY-span*1.75)return true;
  return false;
 }
 private static boolean sideLock(Seed s,Seed crown,Seed a,Seed b,int span,boolean left){
  int width=s.right-s.left+1,height=s.bottom-s.top+1;
  double eyeY=Math.min(a.y,b.y);
  if(height<span*.75||width>span*.60||height<width*1.5||s.bottom<eyeY+span*.35)return false;
  // Distinct visible island, lateral to the eyes, with a nearby upper
  // endpoint. This is a role proposal, not evidence of hidden attachment.
  if(left?s.right>=a.x:s.left<=b.x)return false;
  if(s.top<crown.top||s.top>eyeY||s.top>crown.bottom+span*.20)return false;
  int gap=Math.max(0,Math.max(crown.left-s.right-1,s.left-crown.right-1));
  if(gap>span*.20)return false;
  return left?s.right>=a.x-span:s.left<=b.x+span;
 }
 private static Seed[] hairCandidates(Components components,byte[] labels,int w,int h,Seed a,Seed b,int span,BooleanSupplier cancel)throws IOException{
  Choice crown=new Choice();
  components.visit(labels,w,h,3,0,0,w,s->{if(upperHeadSupport(s,a,b,span))crown.accept(s);},cancel);
  Seed front=crown.result();if(front==null)return new Seed[]{null,null,null};
  Choice left=new Choice(),right=new Choice();
  components.visit(labels,w,h,3,0,0,w,s->{
   if(s.left==front.left&&s.top==front.top&&s.right==front.right&&s.bottom==front.bottom)return;
   if(sideLock(s,front,a,b,span,true))left.accept(s);
   if(sideLock(s,front,a,b,span,false))right.accept(s);
  },cancel);
  return new Seed[]{front,left.result(),right.result()};
 }
 private static JSONArray point(Seed s,int tag)throws JSONException{return new JSONArray().put(s.x).put(s.y).put(tag);}
 private static JSONObject role(String role,Seed yes,Seed... no)throws JSONException{
  JSONArray points=new JSONArray().put(point(yes,1));Set<String> seen=new HashSet<>();seen.add(yes.x+":"+yes.y);
  for(Seed s:no)if(s!=null&&seen.add(s.x+":"+s.y))points.put(point(s,0));
  return new JSONObject().put("role",role).put("points",points);
 }
 // Broad classes benefit from separated interior positives. Small facial
 // parts retain their original single prompt. Keep negatives and the same
 // connected-component identity; avoid a positive close to any negative.
 private static JSONObject broadRole(String role,Seed yes,int span,Seed... no)throws JSONException{
  JSONObject out=role(role,yes,no);JSONArray points=out.getJSONArray("points");
  double spacing=Math.max(8,span*.5),spacing2=spacing*spacing;
  int[] selected={yes.x,yes.y,0,0,0,0};int count=1;
  for(int turn=0;turn<2;turn++){
   int bx=0,by=0;double best=spacing2;boolean found=false;
   for(int i=0;i<yes.support.length;i+=2){
    int x=yes.support[i],y=yes.support[i+1];double distance=Double.POSITIVE_INFINITY;
    for(int j=0;j<count;j++){double dx=x-selected[2*j],dy=y-selected[2*j+1];distance=Math.min(distance,dx*dx+dy*dy);}
    for(Seed n:no)if(n!=null){double dx=x-n.x,dy=y-n.y;if(dx*dx+dy*dy<16){distance=0;break;}}
    if(distance>=spacing2&&distance>=best){best=distance;bx=x;by=y;found=true;}
   }
   if(!found)break;
   selected[2*count]=bx;selected[2*count+1]=by;count++;
   points.put(new JSONArray().put(bx).put(by).put(1));
  }
  return out;
 }
 // Combine independently sourced evidence only after matching the image,
 // canvas, side convention and visible facial regions. Preserve the
 // semantic plan if optional landmark evidence does not qualify.
 static LayerPromptPlan mergeObservedArms(LayerPromptPlan semantic,LayerPromptPlan observed,byte[] labels,BooleanSupplier cancel)throws Exception{
  return mergeObservedArms(semantic,observed,labels,false,cancel);
 }
 static LayerPromptPlan mergeObservedArms(LayerPromptPlan semantic,LayerPromptPlan observed,byte[] labels,boolean high,BooleanSupplier cancel)throws Exception{
  int w=semantic.width,h=semantic.height;
  boolean original=semantic.originalPixels();
  if(original&&!high)throw new IOException("High-resolution landmark fusion requires high Creator resources");
  long budget=original?LayerPromptPlan.ORIGINAL_WORK_PIXELS:pixelBudget(high);
  int n=original?ImageMaskEngine.editorCount(w,h):ImageMaskEngine.count(w,h);
  double scale=FaceHintMath.minimumScale(w,h,original);
  int radius=(int)Math.ceil(scale);
  if(observed==null||labels==null||labels.length!=n||observed.width!=w||observed.height!=h||semantic.sourceHash==null||
      !semantic.sourceHash.equals(observed.sourceHash)||!Objects.equals(semantic.backgroundHash,observed.backgroundHash)||semantic.parentHash!=null||observed.parentHash!=null)throw new IOException("Semantic/landmark source mismatch");
  Map<String,LayerPromptPlan.Layer> base=new LinkedHashMap<>(),other=new LinkedHashMap<>();
  for(LayerPromptPlan.Layer l:semantic.layers)base.put(l.role,l);
  for(LayerPromptPlan.Layer l:observed.layers)other.put(l.role,l);
  float[] left=base.get("eye_L").xy,right=base.get("eye_R").xy;
  double span=Math.abs(left[0]-right[0]),tolerance=Math.max(4*scale,span*.45);
  for(String name:new String[]{"eye_L","eye_R","face","mouth"}){
   ImageMaskEngine.check(cancel);
   LayerPromptPlan.Layer s=base.get(name),o=other.get(name);
   if(o==null||Math.hypot(s.xy[0]-o.xy[0],s.xy[1]-o.xy[1])>tolerance)return semantic;
  }
  List<LayerPromptPlan.Layer> accepted=new ArrayList<>();
  for(String name:new String[]{"arm_R","arm_L"}){
   ImageMaskEngine.check(cancel);
   LayerPromptPlan.Layer arm=other.get(name);if(arm==null||base.containsKey(name))continue;
   if(base.size()+accepted.size()+1>LayerPromptPlan.MAX_LAYERS||(long)n*(base.size()+accepted.size()+1)>budget)break;
   boolean valid=true;int positives=0;
   for(int j=0;j<arm.tags.length;j++)if(arm.tags[j]==1){
    int x=(int)arm.xy[2*j],y=(int)arm.xy[2*j+1];positives++;
    if(x<radius||x>=w-radius||y<radius||y>=h-radius||y<=base.get("mouth").xy[1]){valid=false;break;}
    // Both upper arm and forearm need solid skin/clothes support.
    for(int dy=-radius;dy<=radius;dy++)for(int dx=-radius;dx<=radius;dx++){
     int cls=labels[(y+dy)*w+x+dx]&255;if(cls!=1&&cls!=10)valid=false;
    }
    for(LayerPromptPlan.Layer s:base.values())for(int k=0;k<s.tags.length;k++)if(s.tags[k]==1&&Math.hypot(x-s.xy[2*k],y-s.xy[2*k+1])<4*scale)valid=false;
   }
   if(valid&&positives==2)accepted.add(arm);
  }
  if(accepted.isEmpty())return semantic;
  JSONObject merged=new JSONObject(semantic.boundJson(semantic.sourceHash,semantic.backgroundHash,null));JSONArray layers=merged.getJSONArray("layers");
  // Keep source-supported semantic positives. Exclude accepted arm
  // positives from torso/clothing prompts, with exact deduplication.
  for(int i=0;i<layers.length();i++){
   JSONObject l=layers.getJSONObject(i);String role=l.getString("role");
   if(!role.equals("body")&&!role.equals("extra_body_clothes"))continue;
   JSONArray pts=l.getJSONArray("points");
   for(LayerPromptPlan.Layer arm:accepted)for(int j=0;j<arm.tags.length;j++)if(arm.tags[j]==1)addUnique(pts,arm.xy[2*j],arm.xy[2*j+1],0);
  }
  for(LayerPromptPlan.Layer arm:accepted){
   JSONArray pts=new JSONArray();
   for(int j=0;j<arm.tags.length;j++)if(arm.tags[j]==1)addUnique(pts,arm.xy[2*j],arm.xy[2*j+1],1);
   for(LayerPromptPlan.Layer s:base.values())for(int j=0;j<s.tags.length;j++)if(s.tags[j]==1)addUnique(pts,s.xy[2*j],s.xy[2*j+1],0);
   for(LayerPromptPlan.Layer sibling:accepted)if(sibling!=arm)for(int j=0;j<sibling.tags.length;j++)if(sibling.tags[j]==1)addUnique(pts,sibling.xy[2*j],sibling.xy[2*j+1],0);
   layers.put(new JSONObject().put("role",arm.role).put("points",pts));
  }
  return LayerPromptPlan.read(new ByteArrayInputStream(merged.toString().getBytes(StandardCharsets.UTF_8)),w,h,original);
 }
 private static void addUnique(JSONArray pts,float x,float y,int tag)throws Exception{
  for(int i=0;i<pts.length();i++){
   JSONArray p=pts.getJSONArray(i);
   if(p.getDouble(0)==x&&p.getDouble(1)==y){if(p.getInt(2)!=tag)throw new IOException("Conflicting semantic/arm point");return;}
  }
  if(pts.length()>=SamMaskMath.MAX_POINTS)throw new IOException("Combined prompt budget");
  pts.put(new JSONArray().put(x).put(y).put(tag));
 }
 // Optional facial features must belong to the same visible face.
 // Retain the palette's eye/brow pairing before sorting by image x.
 private static boolean plausibleBrow(Seed brow,Seed eye,Seed other,int span){
  return brow!=null&&eye.y-brow.y>=Math.max(2,span*.04)&&eye.y-brow.y<=span*.65&&Math.abs(brow.x-eye.x)<=span*.35&&Math.abs(brow.x-eye.x)<Math.abs(brow.x-other.x)&&brow.count<=eye.count*2L;
 }
 private static boolean plausibleNose(Seed nose,Seed a,Seed b,Seed mouth,int span){
  return nose!=null&&nose.x>=a.x+span*.20&&nose.x<=b.x-span*.20&&nose.y>=Math.min(a.y,b.y)-span*.10&&nose.y<mouth.y-Math.max(2,span*.06)&&Math.abs(nose.x-mouth.x)<=span*.30&&nose.count<=Math.max(a.count,b.count)*2L;
 }
 static long pixelBudget(boolean high){return high?LayerPromptPlan.MAX_PIXELS:LayerPromptPlan.STANDARD_PIXELS;}
 private static boolean room(JSONArray layers,int pixels,long budget){
  return layers.length()<LayerPromptPlan.MAX_LAYERS&&(long)pixels*(layers.length()+1)<=budget;
 }
 static LayerPromptPlan create(byte[] labels,int w,int h,String source,String bg,boolean leftRight,boolean hairFront,BooleanSupplier cancel)throws Exception{
  return create(labels,w,h,source,bg,leftRight,hairFront,true,cancel);
 }
 static LayerPromptPlan create(byte[] labels,int w,int h,String source,String bg,boolean leftRight,boolean hairFront,boolean facialDetails,BooleanSupplier cancel)throws Exception{
  return create(labels,w,h,source,bg,leftRight,hairFront,facialDetails,false,cancel);
 }
 // Sample at pixel centers. The exact same integer mapping is used
 // when restoring the selected prompts to the original canvas.
 static int sourcePixel(int at,int small,int large){
  return Math.min(large-1,(int)((2L*at+1)*large/(2L*small)));
 }
 static LayerPromptPlan create(byte[] labels,int w,int h,String source,String bg,boolean leftRight,boolean hairFront,boolean facialDetails,boolean high,BooleanSupplier cancel)throws Exception{
  final int sourceW=w,sourceH=h;
  boolean original=ImageMaskEngine.highResolution(w,h);
  if(original&&!high)throw new IOException("High-resolution semantic plan requires high Creator resources");
  long budget=original?LayerPromptPlan.ORIGINAL_WORK_PIXELS:pixelBudget(high);
  // n is the ORIGINAL canvas work per role, not the planning grid area.
  int n=original?ImageMaskEngine.editorCount(w,h):ImageMaskEngine.count(w,h);
  if(labels==null||labels.length!=n)throw new IOException("Semantic map dimensions");
  for(int i=0;i<n;i++){if((i&65535)==0)ImageMaskEngine.check(cancel);if((labels[i]&255)>=PALETTE.length)throw new IOException("Unknown semantic class");}
  if(original){
   double scale=1024.0/Math.max(w,h);
   int pw=Math.max(1,(int)Math.round(w*scale)),ph=Math.max(1,(int)Math.round(h*scale));
   byte[] sampled=new byte[pw*ph];
   for(int y=0;y<ph;y++){
    ImageMaskEngine.check(cancel);int sy=sourcePixel(y,ph,h);
    for(int x=0;x<pw;x++)sampled[y*pw+x]=labels[sy*w+sourcePixel(x,pw,w)];
   }
   // Bound the connected-component queue by <= 1024^2, not 4096^2.
   // Native semantic evidence is already low-resolution categorical data.
   labels=sampled;w=pw;h=ph;
  }
  Components components=new Components(w*h);
  Seed face=components.seed(labels,w,h,2,0,cancel),a=components.seed(labels,w,h,4,0,cancel),b=components.seed(labels,w,h,5,0,cancel),mouth=components.seed(labels,w,h,9,0,cancel);
  if(face==null||a==null||b==null||mouth==null)throw new IOException("Map needs face, two eyes and mouth with interior pixels");
  boolean swap=a.x>b.x;
  if(swap){Seed tmp=a;a=b;b=tmp;}
  int span=b.x-a.x;
  if(span<8||Math.abs(a.y-b.y)>span*.5||mouth.y<=Math.max(a.y,b.y)||mouth.y-Math.min(a.y,b.y)>span*1.6||mouth.x<a.x||mouth.x>b.x||face.x<a.x-span*.5||face.x>b.x+span*.5||Math.abs(face.y-mouth.y)>span*1.5)throw new IOException("Ambiguous face geometry; use manual plan");
  int below=mouth.y+Math.max(3,span/5);
  // Skin also labels hands and exposed legs. Require an interior seed
  // inside the face-centered torso corridor; do not select distant islands
  // solely because their connected component is larger.
  int minX=Math.max(0,a.x-span/2),maxX=Math.min(w,b.x+span/2+1);
  Seed skin=components.seed(labels,w,h,1,below,minX,maxX,cancel),clothes=components.seed(labels,w,h,10,below,minX,maxX,cancel);
  Seed body=skin!=null?skin:clothes;
  if(body==null)throw new IOException("Map needs visible torso below face");
  Seed[] hairParts=hairFront?hairCandidates(components,labels,w,h,a,b,span,cancel):new Seed[3];
  Seed hair=hairParts[0];
  // Provider has one hair class. A head-supported front proposal and
  // separately visible lateral islands are only candidate roles. Never
  // infer rear hair from a flat map or duplicate the crown into a back role.
  boolean separateClothes=skin!=null&&clothes!=null&&(long)n*(hair!=null&&(long)n*6<=budget?7:6)<=budget;
  JSONArray layers=new JSONArray().put(broadRole("body",body,span,face,a,b,mouth,hair,separateClothes?clothes:null))
    .put(role("face",face,a,b,mouth,body,hair))
    .put(role(leftRight?"eye_R":"eye_L",a,b,mouth,face,hair))
    .put(role(leftRight?"eye_L":"eye_R",b,a,mouth,face,hair))
    .put(role("mouth",mouth,a,b,face,body,hair));
  if(hair!=null&&room(layers,n,budget)){
   layers.put(broadRole("hair_front",hair,span,face,a,b,mouth,body,clothes));
  }
  if(separateClothes){
   layers.put(broadRole("extra_body_clothes",clothes,span,skin,face,a,b,mouth,hair));
  }
  // The 12-class provider has explicit brow and nose classes. They are
  // visible-region prompts only: no iris, hidden skin or eyelash inferred.
  // Reuse the same component workspace and reject weak or misplaced art.
  if(facialDetails&&room(layers,n,budget)){
   Seed browA=components.seed(labels,w,h,swap?7:6,0,cancel),browB=components.seed(labels,w,h,swap?6:7,0,cancel);
   Seed nose=components.seed(labels,w,h,8,0,cancel);
   if(!plausibleBrow(browA,a,b,span))browA=null;
   if(!plausibleBrow(browB,b,a,span))browB=null;
   if(!plausibleNose(nose,a,b,mouth,span))nose=null;
   // Prefer the central nose before optional brows if the canvas budget
   // permits only one additional layer. No extra positive on the face
   // plate is removed; missing backing art still requires user review.
   if(nose!=null&&room(layers,n,budget))layers.put(role("nose",nose,a,b,mouth,face,hair,browA,browB));
   if(browA!=null&&room(layers,n,budget))layers.put(role(leftRight?"brow_R":"brow_L",browA,a,b,face,hair,nose,browB));
   if(browB!=null&&room(layers,n,budget))layers.put(role(leftRight?"brow_L":"brow_R",browB,a,b,face,hair,nose,browA));
   // Prevent eye extraction from following a nearby eyebrow or nose.
   // Only add negatives for admitted optional layers, never conflicting
   // with a positive. The face plate is not carved automatically.
   for(int i=0;i<layers.length();i++){
    JSONObject layer=layers.getJSONObject(i);if(!layer.getString("role").startsWith("eye_"))continue;
    JSONArray pts=layer.getJSONArray("points");
    for(int j=0;j<layers.length();j++){
     JSONObject detail=layers.getJSONObject(j);String name=detail.getString("role");
     if(!name.equals("nose")&&!name.startsWith("brow_"))continue;
     JSONArray p=detail.getJSONArray("points").getJSONArray(0);
     addUnique(pts,(float)p.getDouble(0),(float)p.getDouble(1),0);
    }
   }
  }
  // Admit optional locks after core facial/clothing roles. No extra
  // roles when the existing virtual-pixel or role budget is exhausted.
  if(hair!=null){
   JSONObject crown=null;
   for(int i=0;i<layers.length();i++)if("hair_front".equals(layers.getJSONObject(i).getString("role")))crown=layers.getJSONObject(i);
   if(crown!=null){
    List<JSONObject> locks=new ArrayList<>();
    for(int i=1;i<=2;i++){
     Seed lock=hairParts[i];if(lock==null||!room(layers,n,budget))continue;
     String side=(i==1)==leftRight?"R":"L";
     JSONObject candidate=broadRole("hair_side_"+side,lock,Math.max(4,span/2),hair,face,a,b,mouth,body,clothes);
     layers.put(candidate);locks.add(candidate);
    }
    // Mutual negative anchors use distinct original semantic components.
    // Do not cut or recolor source pixels at planning time.
    List<JSONObject> group=new ArrayList<>();group.add(crown);group.addAll(locks);
    for(JSONObject target:group)for(JSONObject other:group)if(target!=other){
     JSONArray pts=other.getJSONArray("points"),dest=target.getJSONArray("points");
     for(int j=0;j<pts.length();j++){
      JSONArray q=pts.getJSONArray(j);
      if(q.getInt(2)==1)addUnique(dest,(float)q.getDouble(0),(float)q.getDouble(1),0);
     }
    }
   }
  }
  if(original){
   for(int i=0;i<layers.length();i++){
    JSONArray points=layers.getJSONObject(i).getJSONArray("points");
    for(int j=0;j<points.length();j++){
     ImageMaskEngine.check(cancel);
     JSONArray point=points.getJSONArray(j);
     point.put(0,sourcePixel(point.getInt(0),w,sourceW));
     point.put(1,sourcePixel(point.getInt(1),h,sourceH));
    }
   }
  }
  JSONObject plan=new JSONObject().put("format","sbr-layer-prompts/2").put("width",sourceW).put("height",sourceH).put("useBackground",bg!=null)
   .put("source_sha256",source).put("background_sha256",bg==null?JSONObject.NULL:bg).put("parent_bundle_sha256",JSONObject.NULL).put("layers",layers);
  return LayerPromptPlan.read(new ByteArrayInputStream(plan.toString().getBytes(StandardCharsets.UTF_8)),sourceW,sourceH,original);
 }
}
