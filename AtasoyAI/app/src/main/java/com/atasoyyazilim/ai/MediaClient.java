package com.atasoyyazilim.ai;
import org.json.*;
import java.net.URL;
import javax.net.ssl.HttpsURLConnection;
import java.io.*;
import java.nio.charset.StandardCharsets;
import android.util.Base64;
final class MediaClient {
 static byte[] readBounded(InputStream in,int limit)throws IOException{
  if(in==null)throw new IOException("Dosya açılamadı");
  ByteArrayOutputStream out=new ByteArrayOutputStream();byte[] buf=new byte[8192];int n;while((n=in.read(buf))!=-1){if(out.size()+n>limit)throw new IOException("Dosya boyut sınırı aşıldı");out.write(buf,0,n);}return out.toByteArray();
 }
 static byte[] generate(NvidiaClient client,String key,String prompt,boolean video)throws Exception{
  JSONObject payload=new JSONObject().put("model_mode",video?"text2video":"text2image").put("prompt",prompt).put("resolution",video?"480_16_9":"720_1_1");
  if(video)payload.put("num_frames",25).put("num_inference_steps",35).put("fps",24);
  HttpsURLConnection c=(HttpsURLConnection)new URL("https://ai.api.nvidia.com/v1/cosmos/nvidia/cosmos3-nano").openConnection();client.connection=c;
  try{if(client.canceled)throw new IOException("İptal edildi");c.setInstanceFollowRedirects(false);c.setConnectTimeout(20000);c.setReadTimeout(240000);c.setRequestMethod("POST");c.setDoOutput(true);c.setRequestProperty("Authorization","Bearer "+key);c.setRequestProperty("Content-Type","application/json");c.setRequestProperty("Accept","application/json");byte[] data=payload.toString().getBytes(StandardCharsets.UTF_8);c.setFixedLengthStreamingMode(data.length);try(OutputStream out=c.getOutputStream()){out.write(data);}int code=c.getResponseCode();
  if(code==202)throw new IOException("NVIDIA üretimi kabul etti; bu sürüm asenkron sonuç almayı desteklemiyor. Otomatik tekrar yapılmadı.");
  if(code!=200)throw new IOException("NVIDIA medya HTTP "+code+(code==429?" • Kota sınırı":code==403?" • Model yetkisi yok":""));
  byte[] raw;try(InputStream in=c.getInputStream()){raw=readBounded(in,24*1024*1024);}
  if(client.canceled)throw new IOException("İptal edildi");JSONObject result=new JSONObject(new String(raw,StandardCharsets.UTF_8));String encoded=result.optString(video?"b64_video":"b64_image","");if(encoded.isEmpty())throw new IOException("NVIDIA medya çıktısı boş");if(encoded.startsWith("data:"))encoded=encoded.substring(encoded.indexOf(',')+1);return Base64.decode(encoded,Base64.DEFAULT);
  }finally{c.disconnect();client.connection=null;}
 }
}
