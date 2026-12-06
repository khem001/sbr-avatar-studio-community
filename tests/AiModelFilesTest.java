package com.sbr.avatar;
import java.io.*;
import java.net.URI;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.util.Arrays;
public final class AiModelFilesTest{
 interface Attempt{void run()throws Exception;}
 static void reject(Attempt r)throws Exception{try{r.run();}catch(Exception e){return;}throw new AssertionError("accepted invalid input");}
 static void ok(boolean b){if(!b)throw new AssertionError();}
 static AiModelFiles.Transfer listener(boolean cancel){return new AiModelFiles.Transfer(){public boolean cancelled(){return cancel;}public void progress(long n,long t){}};}
 public static void main(String[] args)throws Exception{
  byte[] sample=new byte[72];sample[0]=8;sample[1]=9;sample[2]=58;sample[3]=64;sample[68]=66;sample[69]=2;sample[70]=16;sample[71]=13;
  String hash=AiModelFiles.hex(MessageDigest.getInstance("SHA-256").digest(sample));ByteArrayOutputStream out=new ByteArrayOutputStream();
  ok(AiModelFiles.transfer(new ByteArrayInputStream(sample),out,72,100,hash,listener(false)).equals(hash));ok(Arrays.equals(sample,out.toByteArray()));
  reject(()->AiModelFiles.transfer(new ByteArrayInputStream(sample),new ByteArrayOutputStream(),71,100,null,listener(false)));
  reject(()->AiModelFiles.transfer(new ByteArrayInputStream(sample),new ByteArrayOutputStream(),73,100,null,listener(false)));
  reject(()->AiModelFiles.transfer(new ByteArrayInputStream(sample),new ByteArrayOutputStream(),-1,70,null,listener(false)));
  reject(()->AiModelFiles.transfer(new ByteArrayInputStream(sample),new ByteArrayOutputStream(),72,100,"0".repeat(64),listener(false)));
  reject(()->AiModelFiles.transfer(new ByteArrayInputStream(sample),new ByteArrayOutputStream(),72,100,null,listener(true)));
  File f=File.createTempFile("sbr-ai-test",".onnx");try{Files.write(f.toPath(),sample);AiModelFiles.envelope(f);byte[] broken=sample.clone();broken[3]=127;Files.write(f.toPath(),broken);reject(()->AiModelFiles.envelope(f));Files.write(f.toPath(),new byte[80]);reject(()->AiModelFiles.envelope(f));}finally{f.delete();}
  String rev="a".repeat(40);URI base=AiModelFiles.initialUrl("https://huggingface.co/owner/repo/resolve/"+rev+"/onnx/model.onnx");ok(base.getHost().equals("huggingface.co"));
  reject(()->AiModelFiles.initialUrl("https://huggingface.co/owner/repo/resolve/main/model.onnx"));
  reject(()->AiModelFiles.initialUrl("https://huggingface.co.evil.test/owner/repo/resolve/"+rev+"/model.onnx"));
  reject(()->AiModelFiles.initialUrl("https://huggingface.co/owner/repo/resolve/"+rev+"/../model.onnx"));
  reject(()->AiModelFiles.initialUrl("https://user@huggingface.co/owner/repo/resolve/"+rev+"/model.onnx"));
  ok(AiModelFiles.redirect(base,"https://cas-bridge.xethub.hf.co/file?signature=abc").getHost().equals("cas-bridge.xethub.hf.co"));
  reject(()->AiModelFiles.redirect(base,"https://hf.co.evil.test/file"));reject(()->AiModelFiles.redirect(base,"http://huggingface.co/file"));reject(()->AiModelFiles.redirect(base,"https://huggingface.co:8443/file"));
  ok(AiModelFiles.limit(0,8*AiModelFiles.MAX_FILE)==AiModelFiles.MAX_FILE);reject(()->AiModelFiles.limit(0,AiModelFiles.RESERVE));reject(()->AiModelFiles.limit(AiModelFiles.MAX_TOTAL,8*AiModelFiles.MAX_FILE));
  ok(AiModelFiles.role("inpaint"));ok(!AiModelFiles.role("arbitrary"));
  System.out.println("AI model transfer, hash, envelope, URL and storage checks passed");
 }
}
