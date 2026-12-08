package com.atasoyyazilim.ai;
import java.util.Locale;
final class ModelRouter {
 static int route(int selected,String prompt,boolean image){
  if(selected!=0)return selected;
  if(image)return 3;
  String s=prompt.toLowerCase(Locale.forLanguageTag("tr"));
  if(s.contains("video oluştur")||s.contains("video üret")||s.contains("video yap"))return 6;
  if(s.contains("resim oluştur")||s.contains("resim yap")||s.contains("görsel oluştur")||s.contains("görsel üret")||s.contains("resim çiz"))return 5;
  if(s.contains("proje oluştur")||s.contains("proje yap")||s.contains("zip hazırla")||s.contains("apk projesi"))return 4;
  if(s.contains("kod")||s.contains("kotlin")||s.contains("python")||s.contains("javascript"))return 2;
  return 1;
 }
 static String model(int mode){
  if(mode==2||mode==4)return "minimaxai/minimax-m3.1-flash";
  if(mode==3)return "nvidia/nemotron-3.5-super-vl-120b-a12b";
  return "nvidia/nemotron-3-ultra-550b-a55b";
 }
}
