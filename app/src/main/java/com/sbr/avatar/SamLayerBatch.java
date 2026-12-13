package com.sbr.avatar;
import android.content.Context;
import android.graphics.Bitmap;
import java.io.*;
import java.nio.file.Files;
import java.util.*;
import java.util.function.BooleanSupplier;

/** One local batch; the existing Creator receives only a complete aligned bundle. */
final class SamLayerBatch{
 static void run(Context context,Bitmap source,byte[] background,LayerPromptPlan plan,SamEmbeddingCache cache,File dest,BooleanSupplier cancel,SamMaskInference.Progress progress)throws Exception{
  int w=source.getWidth(),h=source.getHeight(),n=ImageMaskEngine.count(w,h);
  if(w!=plan.width||h!=plan.height||plan.useBackground&&(background==null||background.length!=n))throw new IOException("Source or background mask changed");
  File temp=Files.createTempDirectory(dest.getParentFile().toPath(),"sam-batch-").toFile();
  try{
   Map<String,String> manifest=new LinkedHashMap<>();Map<String,File> pngs=new HashMap<>();
   long ticket=cache.ticket(),total=0;
   for(int i=0;i<plan.layers.size();i++){
    ImageMaskEngine.check(cancel);
    LayerPromptPlan.Layer layer=plan.layers.get(i);String step=(i+1)+"/"+plan.layers.size()+" · "+layer.role;
    progress.update(step);
    byte[] mask=SamMaskInference.run(context,source,layer.xy,layer.tags,cache,ticket,cancel,msg->progress.update(step+" · "+msg));
    if(plan.useBackground)ImageMaskEngine.intersect(mask,background,cancel);
    File f=new File(temp,layer.role+".png");Bitmap out=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888);
    try{
     int[] row=new int[w];boolean visible=false,transparent=false;
     for(int y=0;y<h;y++){ImageMaskEngine.check(cancel);source.getPixels(row,0,w,0,y,w,1);ImageMaskEngine.applyRow(row,mask,y*w,w);for(int v:row){visible|=(v>>>24)>0;transparent|=(v>>>24)<255;}out.setPixels(row,0,w,0,y,w,1);}
     if(!visible||!transparent)throw new IOException("Empty or opaque layer: "+layer.role);
     try(FileOutputStream stream=new FileOutputStream(f)){if(!out.compress(Bitmap.CompressFormat.PNG,100,stream))throw new IOException("PNG encoding");stream.getFD().sync();}
    }finally{out.recycle();}
    if(f.length()>PngLayer.MAX_BYTES||(total+=f.length())>24L*1024*1024)throw new IOException("Layer PNG budget: "+layer.role);
    byte[] png=Files.readAllBytes(f.toPath());PngLayer.inspect(png);String sha=MeshRevision.hash(new ByteArrayInputStream(png));
    if(pngs.put(sha,f)!=null)throw new IOException("Identical layer output: "+layer.role);
    manifest.put(layer.role+".png",sha);
   }
   progress.update("ตรวจชุด PNG และจัดทำไฟล์ Creator");
   IkiLayerBundle.write(dest,manifest,sha->{File f=pngs.get(sha);if(f==null)throw new IOException("Missing layer");return Files.readAllBytes(f.toPath());},()->!cancel.getAsBoolean());
  }finally{cache.clear();File[] files=temp.listFiles();if(files!=null)for(File f:files)f.delete();temp.delete();}
 }
}
