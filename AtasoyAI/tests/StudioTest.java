package com.atasoyyazilim.ai;
import java.util.*;
import java.io.*;
import java.util.zip.*;
public final class StudioTest{
 static void check(boolean b){if(!b)throw new AssertionError();}
 public static void main(String[] args)throws Exception{
  check(ModelRouter.route(0,"resim oluştur",false)==5);check(ModelRouter.route(0,"video yap",false)==6);check(ModelRouter.route(0,"proje oluştur",false)==4);check(ModelRouter.route(0,"kod yaz",false)==2);check(ModelRouter.route(0,"soru",true)==3);check(ModelRouter.route(1,"resim yap",false)==1);
  byte[] result=ProjectZip.create(Collections.singletonMap("src/main.txt","hello"));
  try(ZipInputStream z=new ZipInputStream(new ByteArrayInputStream(result))){check("src/main.txt".equals(z.getNextEntry().getName()));check("hello".equals(new String(z.readAllBytes(),java.nio.charset.StandardCharsets.UTF_8)));}
  for(String path:new String[]{"../bad","/absolute","a/../../bad",".git/config","a\\b"}){try{ProjectZip.create(Collections.singletonMap(path,"x"));throw new AssertionError("accepted "+path);}catch(IOException expected){}}
  System.out.println("PASS: 13 studio assertions");
 }
}
