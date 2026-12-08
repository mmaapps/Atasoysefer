package com.atasoyyazilim.ai;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.zip.*;
final class ProjectZip {
 static byte[] create(Map<String,String> files)throws IOException{
  if(files.isEmpty()||files.size()>50)throw new IOException("Proje dosya sayısı geçersiz");
  ByteArrayOutputStream output=new ByteArrayOutputStream();long size=0;
  try(ZipOutputStream zip=new ZipOutputStream(output)){for(Map.Entry<String,String> f:files.entrySet()){
   String path=f.getKey();if(!path.matches("[A-Za-z0-9._-]+(/[A-Za-z0-9._-]+)*")||path.length()>180)throw new IOException("Güvensiz proje yolu");
   for(String part:path.split("/"))if(part.equals(".")||part.equals("..")||part.equals(".git"))throw new IOException("Güvensiz proje yolu");
   byte[] bytes=f.getValue().getBytes(StandardCharsets.UTF_8);size+=bytes.length;if(size>2*1024*1024)throw new IOException("Proje boyut sınırı");
   zip.putNextEntry(new ZipEntry(path));zip.write(bytes);zip.closeEntry();
  }}return output.toByteArray();
 }
}
