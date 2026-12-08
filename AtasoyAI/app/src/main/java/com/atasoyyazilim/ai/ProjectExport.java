package com.atasoyyazilim.ai;
import org.json.*;
import java.util.*;
import java.io.IOException;
final class ProjectExport {
 static byte[] fromJson(String text)throws Exception{
  String s=text.trim();if(s.startsWith("\u0060\u0060\u0060")){int first=s.indexOf('\n'),last=s.lastIndexOf("\u0060\u0060\u0060");if(first>=0&&last>first)s=s.substring(first+1,last).trim();}
  JSONArray array=new JSONObject(s).getJSONArray("files");if(array.length()>50)throw new IOException("Çok fazla proje dosyası");
  Map<String,String> files=new LinkedHashMap<>();for(int i=0;i<array.length();i++){JSONObject f=array.getJSONObject(i);String p=f.getString("path");if(files.containsKey(p))throw new IOException("Tekrarlanan proje yolu");files.put(p,f.getString("content"));}return ProjectZip.create(files);
 }
}
