package com.sbr.avatar;

import android.content.Context;
import android.net.Uri;
import android.database.Cursor;
import android.provider.OpenableColumns;
import android.util.Xml;
import android.webkit.WebView;
import org.xmlpull.v1.XmlPullParser;
import org.xmlpull.v1.XmlSerializer;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

final class ModelLibrary {
    static final String MESH="builtin:mesh", DEFAULT="builtin:original", VIOLET="builtin:violet", BLUE="builtin:blue";
    static final int MAX=5*1024*1024; private static final int ASSET_MAX=512*1024;
    private static final String SVG="http://www.w3.org/2000/svg";
    private static final Set<String> TAGS=new HashSet<>(Arrays.asList("svg","g","defs","path","rect","circle","ellipse","line","polygon","polyline","linearGradient","radialGradient","stop","clipPath","image"));
    private static final Set<String> ATTRS=new HashSet<>(Arrays.asList("id","class","viewBox","width","height","x","y","x1","y1","x2","y2","cx","cy","r","rx","ry","fx","fy","fr","d","points","fill","stroke","stroke-width","stroke-linecap","stroke-linejoin","stroke-miterlimit","fill-rule","clip-rule","opacity","fill-opacity","stroke-opacity","offset","stop-color","stop-opacity","transform","gradientTransform","gradientUnits","clipPathUnits","clip-path","preserveAspectRatio","aria-label"));
    private static final Set<String> REQUIRED=new HashSet<>(Arrays.asList("head","body","eyeL","eyeR","browL","browR","mouth"));
    private static String read(InputStream in,int limit) throws IOException {
        if(in==null)throw new IOException("เปิดไฟล์ไม่ได้");
        try(InputStream src=in;ByteArrayOutputStream out=new ByteArrayOutputStream()){
            byte[] b=new byte[8192];int n;while((n=src.read(b))!=-1){if(out.size()+n>limit)throw new IOException("ไฟล์ใหญ่เกินขีดจำกัด "+(limit/1024)+" KB");out.write(b,0,n);}
            return out.toString("UTF-8");
        }
    }
    private static String asset(Context c,String name)throws IOException{return read(c.getAssets().open(name),ASSET_MAX);}
    private static File dir(Context c){File f=new File(c.getFilesDir(),"models");f.mkdirs();return f;}
    static List<String> ids(Context c){
        List<String> out=new ArrayList<>();File[] files=dir(c).listFiles((d,n)->n.matches("[\\p{L}\\p{M}\\p{N}_ .()-]{1,90}\\.(?:svg|pngt|sbrmesh|sbrv2|iki|sbrmesh3)"));
        if(files!=null){Arrays.sort(files,Comparator.comparing(File::getName));for(File f:files)if(f.isFile()&&iki(f.getName())&&BuildConfig.IKI_CREATOR_ENABLED&&!rights(c,f.getName()).isEmpty())out.add(f.getName());}return out;
    }
    static String rights(Context c,String id){return c.getSharedPreferences("assetRights",0).getString(id,"");}
    private static void recordRights(Context c,String id,String declaration,File f)throws Exception{
        if(declaration==null||declaration.trim().length()<5||declaration.length()>2000){f.delete();throw new IOException("ต้องบันทึกสิทธิ์");}
        java.security.MessageDigest digest=java.security.MessageDigest.getInstance("SHA-256");
        try(InputStream in=new FileInputStream(f)){byte[] b=new byte[8192];int n;while((n=in.read(b))!=-1)digest.update(b,0,n);}
        StringBuilder hash=new StringBuilder();for(byte b:digest.digest())hash.append(String.format(java.util.Locale.ROOT,"%02x",b&255));
        if(!c.getSharedPreferences("assetRights",0).edit().putString(id,"ผู้ใช้ยืนยันเอง: "+declaration.trim()+"\nSHA-256 ของไฟล์ที่บันทึก: "+hash+"\nวันที่บันทึก: "+System.currentTimeMillis()).commit()){f.delete();throw new IOException("บันทึกสิทธิ์ไม่ได้");}
    }
    static String label(String id){if(id==null||id.isEmpty())return "ยังไม่ได้เลือกโมเดล";if(MESH.equals(id))return "SBR Mesh · Rig Test";if(HubModelSlot.valid(id))return "SBR Avatar · "+id.substring(8,16)+" · SBR Mesh V3";if(iki(id))return id.substring(0,id.lastIndexOf('.'))+" · SBR Mesh V3";if(largeMesh(id))return id.substring(0,id.length()-6)+" · Texture V2";if(mesh(id))return id.substring(0,id.length()-8)+" · SBR Mesh";if(DEFAULT.equals(id))return "Original · Black";if(VIOLET.equals(id))return "Original · Violet";if(BLUE.equals(id))return "Original · Blue";return id.endsWith(".pngt")?id.substring(0,id.length()-5)+" · PNGTuber":id.endsWith(".svg")?id.substring(0,id.length()-4):id;}
    static boolean iki(String id){return id!=null&&(id.endsWith(".iki")||id.endsWith(".sbrmesh3"));}
    static File ikiFile(Context c,String id)throws IOException{
        if(!BuildConfig.IKI_CREATOR_ENABLED||!iki(id)||!ids(c).contains(id))throw new IOException("Iki model unavailable");
        File f=modelFile(c,id);if(f.length()<1||f.length()>(id.endsWith(".sbrmesh3")&&IkiSplitModel.isArchive(f)?IkiSplitArchive.MAX_ARCHIVE:IkiBackupGuard.MAX))throw new IOException("Iki size limit");return f;
    }
    static String importIki(Context c,Uri uri,String declaration)throws Exception{
        LibraryStorage.require(dir(c),IkiSplitArchive.MAX_ARCHIVE);
        File temp=File.createTempFile("iki-import-",".tmp",dir(c));
        try{
            try(InputStream in=c.getContentResolver().openInputStream(uri);FileOutputStream out=new FileOutputStream(temp)){
                if(in==null)throw new IOException("เปิดไฟล์ไม่ได้");
                byte[] b=new byte[65536];long total=0;int n;
                while((n=in.read(b))!=-1){if((total+=n)>IkiSplitArchive.MAX_ARCHIVE)throw new IOException("Model archive budget");out.write(b,0,n);}
                out.getFD().sync();
            }
            return storeIki(c,temp,declaration);
        }finally{temp.delete();}
    }
    static synchronized String storeIki(Context c,File source,String declaration)throws Exception{return storeIki(c,source,declaration,null,null);}
    static synchronized String storeIki(Context c,File source,String declaration,String parent,String parentHash)throws Exception{return storeIki(c,source,declaration,parent,parentHash,null);}
    static synchronized String storeIki(Context c,File source,String declaration,String parent,String parentHash,String sourceHash)throws Exception{return storeIki(c,source,declaration,parent,parentHash,sourceHash,()->true);}
    static synchronized String storeIki(Context c,File source,String declaration,String parent,String parentHash,String sourceHash,java.util.function.BooleanSupplier permitted)throws Exception{
        return storeIki(c,source,declaration,parent,parentHash,sourceHash,permitted,null);
    }
    @FunctionalInterface interface IkiCommitIntent {String beforeMove(String id,String hash)throws Exception;}
    private static String ikiRevisionMetadata(String hash,String parent,String parentHash,String sourceHash,String marker){
        String info="SBR Mesh V3 · immutable saved copy\nSHA-256: "+hash;
        if(parent!=null)info+="\nParent: "+parent+"\nParent SHA-256: "+parentHash;
        if(marker!=null)info+="\nMutation commit marker: "+marker;
        if(sourceHash!=null)info+="\nSource bundle SHA-256: "+sourceHash;
        return info;
    }
    static synchronized String storeIki(Context c,File source,String declaration,String parent,String parentHash,String sourceHash,java.util.function.BooleanSupplier permitted,IkiCommitIntent intent)throws Exception{
        return storeIki(c,source,declaration,parent,parentHash,sourceHash,permitted,intent,null);
    }
    static synchronized void requireUnusedIkiSlot(Context c,String slot)throws Exception{
        HubModelSlot.requireUnused(modelFile(c,slot),c.getSharedPreferences("assetRights",0).contains(slot),c.getSharedPreferences("meshRevisions",0).contains(slot));
    }
    static synchronized String storeIki(Context c,File source,String declaration,String parent,String parentHash,String sourceHash,java.util.function.BooleanSupplier permitted,IkiCommitIntent intent,String slot)throws Exception{
        if(slot!=null){if(intent==null||slot.equals(parent))throw new IOException("Scoped model requires distinct durable intent");requireUnusedIkiSlot(c,slot);}
        if(!BuildConfig.IKI_CREATOR_ENABLED||source.length()<1)throw new IOException("Iki size limit");
        boolean split=IkiSplitModel.isArchive(source);if(source.length()>(split?IkiSplitArchive.MAX_ARCHIVE:IkiBackupGuard.MAX))throw new IOException("Iki size limit");
        LibraryStorage.require(dir(c),0);
        if(declaration==null||declaration.trim().length()<5||declaration.length()>2000)throw new IOException("Rights declaration required");
        if(parent!=null&&(!MeshRevision.validHash(parentHash)||!parentHash.equals(runtimeRightsHash(c,parent))||!parentHash.equals(MeshRevision.hashIkiFile(ikiFile(c,parent)))))throw new IOException("Iki parent changed");
        if(sourceHash!=null)IkiLayerBundle.verified(new File(c.getFilesDir(),"iki-source-v1"),sourceHash);
        if(split){try(IkiSplitModel checked=IkiSplitModel.open(source,()->!permitted.getAsBoolean())){}}else IkiBackupGuard.validate(source);
        String id=slot;
        if(id==null){id="SBR Avatar.sbrmesh3";int i=2;while(modelFile(c,id).exists()||!rights(c,id).isEmpty()||!revisionInfo(c,id).isEmpty())id="SBR Avatar ("+(i++)+").sbrmesh3";}
        else requireUnusedIkiSlot(c,id);
        File dest=modelFile(c,id);boolean moved=false,metadataTouched=false,ok=false;
        try{
            if(!permitted.getAsBoolean()||dest.exists())throw new IOException("Publication permission or conflict");
            if(intent!=null){
                try(RandomAccessFile sync=new RandomAccessFile(source,"rw")){sync.getFD().sync();}
                String hash=MeshRevision.hashIkiFile(source),marker=intent.beforeMove(id,hash);
                if(!MeshRevision.validHash(marker)||!permitted.getAsBoolean())throw new IOException("Mutation commit permission or marker");
                // Metadata first; a process death before atomic move must not
                // make an incomplete model visible in the library.
                metadataTouched=true;recordRights(c,id,declaration,source);
                if(!hash.equals(runtimeRightsHash(c,id))||!permitted.getAsBoolean())throw new IOException("Publication verification");
                if(!c.getSharedPreferences("meshRevisions",0).edit().putString(id,ikiRevisionMetadata(hash,parent,parentHash,sourceHash,marker)).commit())throw new IOException("Revision metadata");
                if(!permitted.getAsBoolean()||dest.exists())throw new IOException("Publication permission or conflict");
                java.nio.file.Files.move(source.toPath(),dest.toPath(),java.nio.file.StandardCopyOption.ATOMIC_MOVE);moved=true;
                if(!verifiedIkiCommit(c,id,hash,parent,parentHash,sourceHash,marker,split,permitted))throw new IOException("Mutation commit readback");
            }else{
                java.nio.file.Files.move(source.toPath(),dest.toPath(),java.nio.file.StandardCopyOption.ATOMIC_MOVE);moved=true;metadataTouched=true;
                recordRights(c,id,declaration,dest);
                if(!c.getSharedPreferences("meshRevisions",0).edit().putString(id,ikiRevisionMetadata(runtimeRightsHash(c,id),parent,parentHash,sourceHash,null)).commit())throw new IOException("Revision metadata");
            }
            if(!permitted.getAsBoolean())throw new IOException("Publication permission");
            ok=true;return id;
        }finally{
            if(!ok){if(moved)dest.delete();if(metadataTouched){c.getSharedPreferences("assetRights",0).edit().remove(id).commit();c.getSharedPreferences("meshRevisions",0).edit().remove(id).commit();}}
        }
    }
    static synchronized boolean verifiedIkiCommit(Context c,String id,String hash,String parent,String parentHash,String sourceHash,String marker,boolean split,java.util.function.BooleanSupplier permitted)throws Exception{
        if(!permitted.getAsBoolean()||!MeshRevision.validHash(hash)||!MeshRevision.validHash(marker)||!iki(id))return false;
        File f=modelFile(c,id);
        if(!java.nio.file.Files.isRegularFile(f.toPath(),java.nio.file.LinkOption.NOFOLLOW_LINKS)||!revisionInfo(c,id).equals(ikiRevisionMetadata(hash,parent,parentHash,sourceHash,marker)))return false;
        return hash.equals(runtimeRightsHash(c,id))&&hash.equals(MeshRevision.hashIkiFile(f))&&IkiSplitModel.isArchive(f)==split&&permitted.getAsBoolean();
    }
    static String ikiSourceHash(Context c,String id)throws IOException{String marker="\nSource bundle SHA-256: ",info=revisionInfo(c,id);int p=info.indexOf(marker);if(p<0)return null;String hash=info.substring(p+marker.length());if(!MeshRevision.validHash(hash))throw new IOException("Invalid source metadata");return hash;}
    static boolean mesh(String id){return MESH.equals(id)||(id!=null&&id.endsWith(".sbrmesh"));}
    static boolean largeMesh(String id){return id!=null&&id.endsWith(".sbrv2");}
    static String runtimeRightsHash(Context c,String id)throws IOException{
        String note=rights(c,id),marker="\nSHA-256 ของไฟล์ที่บันทึก: ";int i=note.indexOf(marker);
        if(!note.startsWith("ผู้ใช้ยืนยันเอง: ")||i<0||note.length()<i+marker.length()+65)throw new IOException("Missing model rights");
        String hash=note.substring(i+marker.length(),i+marker.length()+64);if(!MeshRevision.validHash(hash)||note.charAt(i+marker.length()+64)!='\n')throw new IOException("Invalid model rights");return hash;
    }
    static synchronized String storeLargeMesh(Context c,String name,File source,String geometry,String declaration,java.util.function.BooleanSupplier permitted)throws Exception{
        if(declaration==null||declaration.trim().length()<5||declaration.length()>2000||!permitted.getAsBoolean())throw new IOException("Publication permission");
        if(dir(c).getUsableSpace()<RendererTextureSource.RESERVE+LargeTextureBudget.MAX_ARCHIVE)throw new IOException("Storage reserve");
        String base=name.replaceAll("[^\\p{L}\\p{M}\\p{N}_ ()-]","_").trim();if(base.isEmpty())base="Avatar";base=base.substring(0,Math.min(65,base.length()));String id=base+".sbrv2";int n=2;
        while(modelFile(c,id).exists())id=base+" ("+(n++)+").sbrv2";
        File dest=modelFile(c,id),temp=new File(dir(c),"import-"+UUID.randomUUID()+".tmp");boolean published=false,success=false;
        try{
            LargeRigTexturePack.Info info=LargeRigTexturePack.rewrite(source,temp,geometry,()->!permitted.getAsBoolean());
            LargeRigTexturePack.runtimeGeometry(info,info.geometry);String hash=LargeRigTexturePack.runtimeHash(temp);
            if(!permitted.getAsBoolean()||dest.exists())throw new IOException("Publication permission or conflict");
            java.nio.file.Files.move(temp.toPath(),dest.toPath(),java.nio.file.StandardCopyOption.ATOMIC_MOVE);published=true;
            recordRights(c,id,declaration,dest);
            if(!permitted.getAsBoolean()||!hash.equals(runtimeRightsHash(c,id)))throw new IOException("Publication verification");
            if(!c.getSharedPreferences("meshRevisions",0).edit().putString(id,"Texture V2 · experimental runtime · "+info.layers+" layers\nSHA-256: "+hash).commit())throw new IOException("Revision metadata");
            success=true;return id;
        }finally{temp.delete();if(published&&!success){delete(c,id);c.getSharedPreferences("assetRights",0).edit().remove(id).commit();}}
    }
    static boolean pngt(String id){return id!=null&&id.endsWith(".pngt");}
    static boolean custom(String id){return id!=null&&!id.isEmpty()&&!id.startsWith("builtin:");}
    private static File modelFile(Context c,String id)throws IOException{
        if(!custom(id)||!id.matches("[\\p{L}\\p{M}\\p{N}_ .()-]{1,90}\\.(?:svg|pngt|sbrmesh|sbrv2|iki|sbrmesh3)")||id.startsWith("."))throw new IOException("ชื่อโมเดลไม่ถูกต้อง");
        File f=new File(dir(c),id);if(!f.getCanonicalFile().getParentFile().equals(dir(c).getCanonicalFile()))throw new IOException("ชื่อโมเดลไม่ถูกต้อง");return f;
    }
    static synchronized boolean delete(Context c,String id)throws IOException{boolean ok=modelFile(c,id).delete();if(ok){c.getSharedPreferences("assetRights",0).edit().remove(id).apply();c.getSharedPreferences("meshRevisions",0).edit().remove(id).apply();}return ok;}
    private static String fileName(Context c,Uri uri){
        String name="Avatar";
        try(Cursor q=c.getContentResolver().query(uri,new String[]{OpenableColumns.DISPLAY_NAME},null,null,null)){if(q!=null&&q.moveToFirst()&&q.getString(0)!=null)name=q.getString(0);}catch(Exception ignored){}
        name=name.replaceFirst("(?i)\\.(svg|zip|pngt|sbrmesh)$","").replaceAll("[^\\p{L}\\p{M}\\p{N}_ ()-]","_").trim();if(name.isEmpty())name="Avatar";return name.substring(0,Math.min(65,name.length()));
    }
    static synchronized String importModel(Context c,Uri uri,String declaration)throws Exception{
        LibraryStorage.require(dir(c),MAX);
        String safe=validate(read(c.getContentResolver().openInputStream(uri),MAX));String base=fileName(c,uri),id=base+".svg";int n=2;
        while(modelFile(c,id).exists())id=base+" ("+(n++)+").svg";
        File dest=modelFile(c,id),tmp=File.createTempFile("import-",".tmp",dir(c));
        try{try(OutputStream out=new FileOutputStream(tmp)){out.write(safe.getBytes(StandardCharsets.UTF_8));}if(!tmp.renameTo(dest))throw new IOException("บันทึกโมเดลไม่ได้");}finally{tmp.delete();}
        recordRights(c,id,declaration,dest);return id;
    }
    static synchronized String importPngTuber(Context c,Uri uri,String declaration)throws Exception{
        LibraryStorage.require(dir(c),PngTuberPack.MAX_ARCHIVE);
        byte[][] images=PngTuberPack.read(c.getContentResolver().openInputStream(uri));String base=fileName(c,uri),id=base+".pngt";int n=2;
        while(modelFile(c,id).exists())id=base+" ("+(n++)+").pngt";
        File dest=modelFile(c,id),tmp=File.createTempFile("import-",".tmp",dir(c));
        try{PngTuberPack.write(images,new FileOutputStream(tmp));if(!tmp.renameTo(dest))throw new IOException("บันทึกโมเดลไม่ได้");}finally{tmp.delete();}
        recordRights(c,id,declaration,dest);return id;
    }
    static MeshImportReview reviewMesh(Context c,Uri uri)throws Exception{return MeshImportReview.prepare(fileName(c,uri),read(c.getContentResolver().openInputStream(uri),MeshPack.MAX));}
    static String editableMesh(Context c,String id)throws Exception{if(!custom(id)||!mesh(id)||!ids(c).contains(id))throw new IOException("เลือกโมเดล Mesh ที่นำเข้าแล้ว");return MeshPack.validate(read(new FileInputStream(modelFile(c,id)),MeshPack.MAX));}
    static List<String> localMeshIds(Context c){List<String> list=new ArrayList<>();for(String id:ids(c))if(custom(id)&&mesh(id))list.add(id);return list;}
    static String duplicateMesh(Context c,MeshImportReview review)throws Exception{
        for(String id:localMeshIds(c)){File file=modelFile(c,id);long len=file.length();if(len==review.fileBytes&&MeshRevision.identical(len,MeshRevision.hash(new FileInputStream(file)),review.fileBytes,review.sha256))return id;}
        return null;
    }
    static byte[][] expressionPngs(Context c,String id)throws Exception{if(!custom(id)||!pngt(id)||!ids(c).contains(id))throw new IOException("PNGTuber unavailable");return PngTuberPack.read(new FileInputStream(modelFile(c,id)));}
    static long modified(Context c,String id)throws IOException{return custom(id)?modelFile(c,id).lastModified():0;}
    static byte[] libraryPng(Context c,String id,org.json.JSONArray layers)throws Exception{
        if(!custom(id)||!ids(c).contains(id))return null;
        if(pngt(id))return PngTuberPack.read(new FileInputStream(modelFile(c,id)))[0];
        if(mesh(id)&&layers!=null){org.json.JSONObject selected=null;
            for(int i=0;i<layers.length();i++){org.json.JSONObject layer=layers.getJSONObject(i);if(selected==null)selected=layer;if("face".equals(layer.optString("kind"))){selected=layer;break;}}
            if(selected!=null){String uri=selected.getString("png");if(uri.startsWith(PngLayer.PREFIX))return Base64.getDecoder().decode(uri.substring(PngLayer.PREFIX.length()));}
        }return null;
    }
    static String revisionInfo(Context c,String id){return c.getSharedPreferences("meshRevisions",0).getString(id,"");}
    static synchronized String storeReviewedMesh(Context c,MeshImportReview review,String declaration,String parent)throws Exception{return storeReviewedMesh(c,review,declaration,parent,()->true);}
    static synchronized String storeReviewedMesh(Context c,MeshImportReview review,String declaration,String parent,java.util.function.BooleanSupplier permitted)throws Exception{
        String duplicate=duplicateMesh(c,review);if(duplicate!=null)throw new IOException("มีไฟล์เนื้อหาเดียวกันในคลังแล้ว: "+label(duplicate));
        String parentHash="";
        if(parent!=null){if(!localMeshIds(c).contains(parent))throw new IOException("ไม่พบโมเดลรุ่นก่อนหน้า");parentHash=MeshRevision.hash(new FileInputStream(modelFile(c,parent)));}
        if(!permitted.getAsBoolean())throw new IOException("Publication permission");
        String id=storeMesh(c,review.name,review.validatedData,declaration,permitted);
        try{
            String storedHash=MeshRevision.hash(new FileInputStream(modelFile(c,id)));
            if(!storedHash.equals(review.sha256))throw new IOException("ข้อมูลที่บันทึกไม่ตรงกับข้อมูลที่ตรวจ");
            String info="สำเนาในเครื่อง · Mesh V"+review.version+" · "+review.layers+" เลเยอร์\nSHA-256: "+storedHash;
            if(parent!=null)info+="\nรุ่นก่อนหน้า (ผู้ใช้ระบุ): "+label(parent)+"\nSHA-256 รุ่นก่อนหน้า: "+parentHash;
            else info+="\nไม่ได้ระบุรุ่นก่อนหน้า";
            info+="\nเวลาบันทึก: "+new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm",Locale.US).format(new java.util.Date())+"\nไม่ใช่การรับรอง Revision จาก Hub";
            if(!permitted.getAsBoolean())throw new IOException("Publication permission");
            if(!c.getSharedPreferences("meshRevisions",0).edit().putString(id,info).commit())throw new IOException("บันทึกประวัติไม่ได้");
            return id;
        }catch(Exception e){delete(c,id);throw e;}
    }
    static synchronized String storeMesh(Context c,String name,String data,String declaration)throws Exception{return storeMesh(c,name,data,declaration,()->true);}
    private static synchronized String storeMesh(Context c,String name,String data,String declaration,java.util.function.BooleanSupplier permitted)throws Exception{
        String safe=MeshPack.validate(data);LibraryStorage.require(dir(c),safe.getBytes(StandardCharsets.UTF_8).length);String base=name.replaceAll("[^\\p{L}\\p{M}\\p{N}_ ()-]","_").trim();if(base.isEmpty())base="Avatar";base=base.substring(0,Math.min(65,base.length()));String id=base+".sbrmesh";int n=2;
        while(modelFile(c,id).exists())id=base+" ("+(n++)+").sbrmesh";
        File dest=modelFile(c,id),tmp=File.createTempFile("import-",".tmp",dir(c));
        try{try(FileOutputStream out=new FileOutputStream(tmp)){out.write(safe.getBytes(StandardCharsets.UTF_8));out.getFD().sync();}if(!permitted.getAsBoolean())throw new IOException("Publication permission");if(!tmp.renameTo(dest))throw new IOException("บันทึกโมเดลไม่ได้");}finally{tmp.delete();}
        try{if(!permitted.getAsBoolean())throw new IOException("Publication permission");recordRights(c,id,declaration,dest);return id;}catch(Exception e){delete(c,id);throw e;}
    }
    static String validate(String source)throws Exception{
        String lower=source.toLowerCase(Locale.ROOT);
        if(lower.contains("<!")||lower.contains("<?")&&!lower.trim().startsWith("<?xml"))throw new IOException("ไม่อนุญาต declaration, entity หรือ comment");
        XmlPullParser p=Xml.newPullParser();p.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES,true);p.setInput(new StringReader(source));
        StringWriter out=new StringWriter();XmlSerializer ser=Xml.newSerializer();ser.setOutput(out);ser.setPrefix("",SVG);
        Set<String> ids=new HashSet<>(),groups=new HashSet<>();int depth=0,nodes=0;boolean root=false;PngLayer.Budget images=new PngLayer.Budget();
        for(int event=p.nextToken();event!=XmlPullParser.END_DOCUMENT;event=p.nextToken()){
            if(event==XmlPullParser.START_TAG){
                String tag=p.getName();if(!SVG.equals(p.getNamespace())||!TAGS.contains(tag)||++nodes>3500||++depth>32)throw new IOException("SVG มีองค์ประกอบที่ไม่รองรับ");
                if(depth==1){if(root||!tag.equals("svg")||!"0 0 260 330".equals(p.getAttributeValue(null,"viewBox")))throw new IOException("ต้องใช้ viewBox 0 0 260 330 จากแม่แบบ SBR");root=true;}else if(tag.equals("svg"))throw new IOException("ไม่รองรับ SVG ซ้อน");
                ser.startTag(SVG,tag);boolean imageHref=false;
                for(int i=0;i<p.getAttributeCount();i++){
                    String key=p.getAttributeName(i),v=p.getAttributeValue(i),ns=p.getAttributeNamespace(i);
                    if(key.equals("href")&&tag.equals("image")&&(ns==null||ns.isEmpty()||ns.equals("http://www.w3.org/1999/xlink"))){
                        if(imageHref)throw new IOException("ภาพมี href ซ้ำ");
                        imageHref=true;ser.attribute("","href",images.accept(v));continue;
                    }
                    if((ns!=null&&!ns.isEmpty())||!ATTRS.contains(key)||v.length()>65536)throw new IOException("ไม่รองรับคุณสมบัติ "+key);
                    if(key.equals("id")){if(!v.matches("[A-Za-z][A-Za-z0-9_-]{0,63}")||!ids.add(v))throw new IOException("ID ซ้ำหรือไม่ถูกต้อง");if(tag.equals("g"))groups.add(v);}
                    else if(key.equals("class")){if(!v.equals("pupil"))throw new IOException("ไม่รองรับ class นี้");}
                    else if(key.equals("fill")||key.equals("stroke")||key.equals("stop-color")||key.equals("clip-path")){
                        if(!v.matches("(?:none|#[0-9a-fA-F]{3,8}|[A-Za-z]{1,25}|url\\(#[A-Za-z][A-Za-z0-9_-]{0,63}\\))"))throw new IOException("สีหรือการอ้างอิงภายนอกไม่รองรับ");
                    }else if(!key.equals("aria-label")&&!v.matches("[A-Za-z0-9+.,%() \\t\\r\\n-]*"))throw new IOException("ค่าคุณสมบัติ SVG ไม่ถูกต้อง");
                    ser.attribute("",key,v);
                }
                if(tag.equals("image")&&!imageHref)throw new IOException("ภาพต้องฝัง PNG Base64");
            }else if(event==XmlPullParser.END_TAG){ser.endTag(SVG,p.getName());depth--;}
            else if(event==XmlPullParser.TEXT||event==XmlPullParser.IGNORABLE_WHITESPACE){if(!p.getText().trim().isEmpty())throw new IOException("ไม่รองรับข้อความใน SVG");}
            else if(event!=XmlPullParser.START_DOCUMENT)throw new IOException("ไม่อนุญาตข้อมูล XML พิเศษ");
        }
        ser.flush();if(!root||depth!=0||!groups.containsAll(REQUIRED))throw new IOException("โมเดลขาดกลุ่ม head, body, eyeL/R, browL/R หรือ mouth");
        String result=out.toString();if(result.getBytes(StandardCharsets.UTF_8).length>MAX)throw new IOException("โมเดลใหญ่เกินขนาด");return result;
    }
    private static String svgFrom(String html){return html.substring(html.indexOf("<svg"),html.indexOf("</svg>")+6);}
    static String template(Context c)throws IOException{
        String svg=svgFrom(asset(c,"avatar.html"));
        return svg.replace("M120 148 Q130 147 140 148 Q130 149 120 148Z","M120 148 Q130 140 140 148 Q130 166 120 148Z").replace("id=\"smile\"","id=\"smile\" opacity=\"0\"");
    }
    static void exportTemplate(Context c,Uri uri)throws IOException{
        try(OutputStream out=c.getContentResolver().openOutputStream(uri,"wt")){if(out==null)throw new IOException("สร้างไฟล์ไม่ได้");out.write(template(c).getBytes(StandardCharsets.UTF_8));}
    }
    static void exportModel(Context c,String id,Uri uri)throws Exception{
        if(!custom(id)){exportTemplate(c,uri);return;}
        if(iki(id)){File f=ikiFile(c,id);IkiRuntimeRenderer.verify(c,id,f);try(InputStream in=new FileInputStream(f);OutputStream out=c.getContentResolver().openOutputStream(uri,"wt")){if(out==null)throw new IOException("Output");byte[] b=new byte[65536];int n;while((n=in.read(b))!=-1)out.write(b,0,n);}return;}
        if(largeMesh(id)){
            File file=modelFile(c,id);if(!runtimeRightsHash(c,id).equals(LargeRigTexturePack.runtimeHash(file)))throw new IOException("V2 rights hash");
            try(InputStream in=new FileInputStream(file);OutputStream out=c.getContentResolver().openOutputStream(uri,"wt")){if(out==null)throw new IOException("Output");byte[] b=new byte[65536];long left=file.length();int n;while((n=in.read(b))!=-1){if(n<=0||n>left)throw new IOException("Archive changed");out.write(b,0,n);left-=n;}if(left!=0)throw new IOException("Archive changed");}
            try(InputStream in=c.getContentResolver().openInputStream(uri)){LargeWorkspace.verifyCopy(file,in,()->false);}return;
        }
        if(mesh(id)){String data=MeshPack.validate(read(new FileInputStream(modelFile(c,id)),MeshPack.MAX));try(OutputStream out=c.getContentResolver().openOutputStream(uri,"wt")){if(out==null)throw new IOException("สร้างไฟล์ไม่ได้");out.write(data.getBytes(StandardCharsets.UTF_8));}return;}
        if(pngt(id)){byte[][] images=PngTuberPack.read(new FileInputStream(modelFile(c,id)));PngTuberPack.write(images,c.getContentResolver().openOutputStream(uri,"wt"));return;}
        String svg=validate(read(new FileInputStream(modelFile(c,id)),MAX));
        try(OutputStream out=c.getContentResolver().openOutputStream(uri,"wt")){if(out==null)throw new IOException("สร้างไฟล์ไม่ได้");out.write(svg.getBytes(StandardCharsets.UTF_8));}
    }
    private static String frameSprite(String html,String options){
        // All script here is app-owned; imported ZIP contains PNG bytes only.
        String js="<script>(function(){const p=new URLSearchParams(location.search),a=document.getElementById('stage');if(!a)return;const outer=document.createElement('div');outer.style.cssText='position:absolute;inset:0;transform-origin:50% 8%';a.parentNode.insertBefore(outer,a);outer.appendChild(a);window.sbrSetView=function(z,x,y,f){const q=p.get('stream')==='1'?1:({full:1,waist:1.45,bust:1.9,face:2.6}[f]||1);outer.style.transform='translate('+x+'%,'+y+'%) scale('+(q*z/100)+')';};window.sbrSetView(Number(p.get('zoom')||100),Number(p.get('x')||0),Number(p.get('y')||0),p.get('frame')||'full');window.sbrState='loading';Promise.all(Array.from(a.querySelectorAll('img'),img=>img.decode())).then(()=>requestAnimationFrame(()=>{window.sbrState='loaded';})).catch(()=>{window.sbrState='error';});})();</script>";
        return html.replace("</body>",js+"</body>");
    }
    private static String meshPage(Context c,String validatedModel)throws IOException{return RendererHtml.mesh(asset(c,"mesh.html"),asset(c,"mesh.js"),validatedModel);}
    static String draftMonitorHtml(Context c,String model)throws Exception{return meshPage(c,MeshPack.validateDraft(model));}
    static String splitDraftMonitorHtml(Context c,RendererTexturePage page)throws IOException{return RendererHtml.splitMesh(asset(c,"mesh.html"),asset(c,"mesh.js"),page.model);}
    static String splitDraftMonitorHtml(Context c,String validatedSplitModel)throws IOException{return RendererHtml.splitMesh(asset(c,"mesh.html"),asset(c,"mesh.js"),validatedSplitModel);}
    static String benchmarkHtml(Context c,String model)throws Exception{return meshPage(c,MeshPack.validate(model));}
    static void load(Context c,WebView view,String id,boolean physics,boolean overlay)throws Exception{
        loadOptions(c,view,id,ModelDisplay.query(c,id,overlay,physics));
    }
    static void loadStream(Context c,WebView view,String id,int frame,boolean preview)throws Exception{
        loadOptions(c,view,id,"&stream=1&frame="+ModelDisplay.FRAMES[StreamGeometry.clamp(frame,0,3)]+"&zoom=100&x=0&y=0&fps="+PerformanceBudget.streamRender(preview,ModelDisplay.fps(c,id,false))+"&dpr="+(preview?1:1.5f)+"&arms=0&physics="+(c.getSharedPreferences("avatar",0).getBoolean("physics",true)?"1":"0"));
    }
    private static void loadOptions(Context c,WebView view,String id,String options)throws Exception{
        if(!iki(id)||!ids(c).contains(id))throw new IOException("เลือกโมเดล SBR Mesh V3 ก่อน");
        view.getSettings().setBlockNetworkLoads(true); // IkiRuntimeRenderer.start owns session replacement.
        IkiRuntimeRenderer.load(c,view,id,ikiFile(c,id),options);
    }
}
