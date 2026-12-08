package com.atasoyyazilim.ai;
import java.text.Normalizer;
import java.util.Locale;
final class ModelRouter {
 static String normalize(String prompt){
  return Normalizer.normalize(prompt.toLowerCase(Locale.forLanguageTag("tr")).replace('ı','i'),Normalizer.Form.NFD).replaceAll("\\p{M}+","").replaceAll("\\s+"," ").trim();
 }
 static boolean matches(String text,String pattern){return java.util.regex.Pattern.compile(pattern).matcher(text).find();}
 static int route(int selected,String prompt,boolean image){
  if(selected!=0)return selected;
  if(image)return 3;
  String s=normalize(prompt);
  boolean action=matches(s,"\\b(olustur|uret|yap|ciz|tasarla|hazirla|goster|create|generate|draw|design)\\w*");
  boolean visual=matches(s,"\\b(resim|gorsel|foto(graf)?|logo|afis|poster|illustrasyon|mockup|maket|image|picture)\\w*")||matches(s,"\\b(ekran|arayuz|ui|uygulama)\\w*\\s+(tasarim|tasarla)\\w*");
  boolean video=matches(s,"\\b(video|animasyon|klip)\\w*");
  boolean explanation=matches(s,"\\b(nasil|nedir|neden|anlat|acikla|ornek kod|kodunu|kod yaz|prompt yaz|prompt ver|prompt hazirla)\\w*");
  boolean code=matches(s,"\\b(kod|kotlin|python|javascript|java|html|css|typescript|programlama)\\w*");
  boolean project=matches(s,"\\b(proje|zip|apk projesi|kaynak dosya)\\w*");
  if(!explanation&&action&&video)return 6;
  if(!explanation&&action&&visual)return 5;
  if(!explanation&&action&&project)return 4;
  if(code)return 2;
  return 1;
 }
 static String model(int mode){
  if(mode==2||mode==4)return "minimaxai/minimax-m3.1-flash";
  if(mode==3)return "nvidia/nemotron-3.5-super-vl-120b-a12b";
  return "nvidia/nemotron-3-ultra-550b-a55b";
 }
 static String label(int mode){
  switch(mode){case 2:return "MiniMax • Kodlama";case 3:return "Super VL • Görsel analiz";case 4:return "MiniMax • Proje ZIP";case 5:return "Cosmos • Resim";case 6:return "Cosmos • Video";default:return "Ultra • Sohbet";}
 }
}
