package com.atasoyyazilim.ai;
import org.json.*;
import javax.net.ssl.HttpsURLConnection;
import java.net.URL;
import java.io.*;
import java.nio.charset.StandardCharsets;
final class NvidiaClient {
 static final String MODEL="nvidia/nemotron-3-ultra-550b-a55b";
 static final String ENDPOINT="https://integrate.api.nvidia.com/v1/chat/completions";
 interface Listener {void update(String reasoning, String content);}
 volatile HttpsURLConnection connection;
 volatile boolean canceled;
 void cancel(){canceled=true; HttpsURLConnection c=connection;if(c!=null)c.disconnect();}
 String chat(String key,String model,JSONArray messages,boolean thinking,Listener listener) throws Exception {
  JSONObject body=new JSONObject().put("model",model).put("messages",messages).put("stream",true).put("max_tokens",16384).put("temperature",1.0).put("top_p",0.95);
  if(model.startsWith("nvidia/nemotron-"))body.put("chat_template_kwargs",new JSONObject().put("enable_thinking",thinking));
  HttpsURLConnection c=(HttpsURLConnection)new URL(ENDPOINT).openConnection();connection=c;
  try {
   if(canceled)throw new IOException("İptal edildi");
   c.setInstanceFollowRedirects(false);c.setConnectTimeout(20000);c.setReadTimeout(180000);c.setRequestMethod("POST");c.setDoOutput(true);
   c.setRequestProperty("Authorization","Bearer "+key);c.setRequestProperty("Content-Type","application/json; charset=utf-8");c.setRequestProperty("Accept","text/event-stream");
   byte[] bytes=body.toString().getBytes(StandardCharsets.UTF_8);c.setFixedLengthStreamingMode(bytes.length);try(OutputStream out=c.getOutputStream()){out.write(bytes);}
   int status=c.getResponseCode();if(status!=200)throw new IOException(status==401||status==403?"API anahtarı geçersiz veya yetkisiz":status==429?"NVIDIA kullanım limiti doldu; sonra tekrar deneyin":"NVIDIA HTTP "+status);
   StringBuilder result=new StringBuilder(),reasoning=new StringBuilder();boolean done=false;
   String finishReason="";
   try(BufferedReader reader=new BufferedReader(new InputStreamReader(c.getInputStream(),StandardCharsets.UTF_8))){
    SseReader stream=new SseReader(reader);String data;
    while(!canceled&&(data=stream.next())!=null){
     if(data.equals("[DONE]")){done=true;break;}
     JSONObject event=new JSONObject(data);if(event.has("error"))throw new IOException("NVIDIA yanıt hatası");
     JSONArray choices=event.optJSONArray("choices");if(choices==null||choices.length()==0)continue;
     JSONObject choice=choices.getJSONObject(0);JSONObject delta=choice.optJSONObject("delta");
     if(delta!=null){
      String thought=delta.isNull("reasoning_content")?"":delta.optString("reasoning_content","");
      String piece=delta.isNull("content")?"":delta.optString("content","");
      if(!thought.isEmpty()||!piece.isEmpty()){
       reasoning.append(thought);result.append(piece);listener.update(reasoning.toString(),result.toString());
      }
     }
     if(!choice.isNull("finish_reason")){finishReason=choice.optString("finish_reason","");done=true;}
    }
   }
   if("length".equals(finishReason)){
    if(result.length()==0)throw new IOException("Model düşünme sırasında token sınırına ulaştı; daha kısa bir istek deneyin.");
    result.append("\n\n[Yanıt token sınırında kesildi.]");
   }
   if(canceled)throw new IOException("İptal edildi");if(!done)throw new IOException("Bağlantı tamamlanmadan kesildi");if(result.length()==0)throw new IOException("Model boş yanıt verdi");return result.toString();
  } finally {c.disconnect();connection=null;}
 }
}
