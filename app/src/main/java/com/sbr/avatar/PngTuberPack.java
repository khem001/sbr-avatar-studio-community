package com.sbr.avatar;
import java.io.*;
import java.util.*;
import java.util.zip.*;
import java.nio.charset.StandardCharsets;

/** Data-only PNGTuber archive; never extracts arbitrary paths or executes imported code. */
final class PngTuberPack {
    static final int MAX_ARCHIVE=9*1024*1024;
    static final String[] NAMES={"mouth_close_eyes_open.png","mouth_close_eyes_close.png","mouth_open_eyes_open.png","mouth_open_eyes_close.png"};
    static byte[] bounded(InputStream in,int max)throws IOException{
        ByteArrayOutputStream out=new ByteArrayOutputStream();byte[] buf=new byte[8192];int n;
        while((n=in.read(buf))!=-1){if(out.size()+n>max)throw new IOException("ไฟล์ PNGTuber ใหญ่เกินกำหนด");out.write(buf,0,n);}return out.toByteArray();
    }
    static byte[][] read(InputStream input)throws IOException{
        if(input==null)throw new IOException("เปิดไฟล์ไม่ได้");
        byte[] archive;try(InputStream in=input){archive=bounded(in,MAX_ARCHIVE);}
        byte[][] images=new byte[4][];int count=0;long pixels=0;int width=-1,height=-1;
        try(ZipInputStream zip=new ZipInputStream(new ByteArrayInputStream(archive))){
            ZipEntry e;while((e=zip.getNextEntry())!=null){
                if(++count>12)throw new IOException("ZIP มีไฟล์เกินกำหนด");
                String name=e.getName();if(name.length()>160||name.startsWith("/")||name.contains("\\")||name.contains(".."))throw new IOException("ชื่อไฟล์ ZIP ไม่ปลอดภัย");
                if(e.isDirectory()){bounded(zip,0);zip.closeEntry();continue;}
                String leaf=name.substring(name.lastIndexOf('/')+1);int slot=Arrays.asList(NAMES).indexOf(leaf);
                if(slot<0||images[slot]!=null)throw new IOException("ZIP ต้องมี PNG สีหน้าสี่ไฟล์ตามชื่อในคู่มือเท่านั้น");
                byte[] data=bounded(zip,PngLayer.MAX_BYTES);
                pixels+=PngLayer.inspect(data);if(pixels>PngLayer.MAX_PIXELS)throw new IOException("จำนวนพิกเซลรวมเกิน 8 ล้าน");
                int wi=dim(data,16),he=dim(data,20);if(width<0){width=wi;height=he;}else if(width!=wi||height!=he)throw new IOException("ภาพทั้งสี่ต้องมีขนาดเท่ากัน");
                images[slot]=data;zip.closeEntry();
            }
        }
        for(byte[] image:images)if(image==null)throw new IOException("ZIP ขาดภาพสีหน้า PNG ทั้งสี่");
        return images;
    }
    private static int dim(byte[] b,int p){return ((b[p]&255)<<24)|((b[p+1]&255)<<16)|((b[p+2]&255)<<8)|(b[p+3]&255);}
    static void write(byte[][] images,OutputStream output)throws IOException{
        if(output==null)throw new IOException("บันทึกไฟล์ไม่ได้");
        try(ZipOutputStream out=new ZipOutputStream(output)){for(int i=0;i<4;i++){out.putNextEntry(new ZipEntry(NAMES[i]));out.write(images[i]);out.closeEntry();}}
    }
    static String html(byte[][] images){
        StringBuilder h=new StringBuilder("<!doctype html><html><head><meta charset=\"utf-8\"><meta name=\"viewport\" content=\"width=device-width,initial-scale=1\"><meta http-equiv=\"Content-Security-Policy\" content=\"default-src 'none'; img-src data:; script-src 'unsafe-inline'; style-src 'unsafe-inline'\"><style>html,body{margin:0;width:100%;height:100%;overflow:hidden;background:transparent}#stage{position:absolute;inset:2%;transform-origin:50% 75%;transition:transform 90ms linear}img{position:absolute;width:100%;height:100%;object-fit:contain;visibility:hidden;pointer-events:none}img.active{visibility:visible}</style></head><body><div id=\"stage\">");
        for(int i=0;i<4;i++)h.append("<img id=\"s").append(i).append("\" class=\"").append(i==0?"active":"").append("\" src=\"data:image/png;base64,").append(Base64.getEncoder().encodeToString(images[i])).append("\" alt=\"\">");
        return h.append("</div><script>let mouth=false,eyes=false,last=0;const stage=document.getElementById('stage');const clamp=(v,a,b)=>Math.min(b,Math.max(a,Number(v)||0));let trackingHeld=false;window.sbrSetTrackingHold=v=>{trackingHeld=v===true;};window.setPose=function(yaw,pitch,roll,bl,br,jaw){if(trackingHeld)return;const b=(clamp(bl,0,1)+clamp(br,0,1))/2;mouth=jaw>(mouth?0.16:0.27);eyes=b>(eyes?0.28:0.60);const next=(mouth?2:0)+(eyes?1:0);if(next!==last){document.getElementById('s'+last).classList.remove('active');document.getElementById('s'+next).classList.add('active');last=next;}stage.style.transform='translate('+clamp(yaw,-30,30)*.08+'%,'+clamp(pitch,-25,25)*.06+'%) rotate('+clamp(roll,-25,25)*.35+'deg)';};</script></body></html>").toString();
    }
}
