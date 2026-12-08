package com.atasoyyazilim.ai;
import android.app.*;
import android.os.Bundle;
import android.content.*;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.text.InputType;
import android.view.*;
import android.widget.*;
import org.json.*;
import java.util.concurrent.*;
public class MainActivity extends Activity {
 private final int GREEN=Color.rgb(20,125,100), INK=0xff18332d, BG=0xfff5f8f6;
 private LinearLayout root,chat;private ScrollView scroll;private EditText input;private TextView status;private Button send,stop,newChat,settings;
 private JSONArray history=new JSONArray();private KeyVault vault;private NvidiaClient active;private boolean busy=false;private boolean thinking=true;private final ExecutorService worker=Executors.newSingleThreadExecutor();
 private int dp(float n){return (int)(n*getResources().getDisplayMetrics().density+.5f);}
 private GradientDrawable bg(int color,int radius){GradientDrawable d=new GradientDrawable();d.setColor(color);d.setCornerRadius(dp(radius));return d;}
 private TextView label(String s,int size,int color){TextView v=new TextView(this);v.setText(s);v.setTextSize(size);v.setTextColor(color);return v;}
 private Button button(String s){Button b=new Button(this);b.setText(s);b.setAllCaps(false);b.setTextColor(GREEN);return b;}
 @Override public void onCreate(Bundle state){super.onCreate(state);vault=new KeyVault(this);provisionPersonalKey();thinking=getPreferences(0).getBoolean("thinking",true);try{history=new JSONArray(getPreferences(0).getString("history","[]"));}catch(Exception ignored){} build();render();if(history.length()==0)status.setText("Başlamak için ayarlardan NVIDIA API anahtarını gir.");}
 private void provisionPersonalKey(){
  if(getPreferences(0).getBoolean("personal_key_imported",false))return;
  try(java.io.InputStream in=getAssets().open("personal.key")){
   java.io.ByteArrayOutputStream out=new java.io.ByteArrayOutputStream();
   byte[] buf=new byte[256];int n;while((n=in.read(buf))!=-1){if(out.size()+n>512)return;out.write(buf,0,n);}
   String key=out.toString("UTF-8").trim();
   if(!key.startsWith("nvapi-")||key.length()<15||key.matches(".*\\s.*"))return;
   if(vault.get().isEmpty())vault.save(key);
   getPreferences(0).edit().putBoolean("personal_key_imported",true).commit();
  }catch(Exception ignored){ /* No personal asset in public builds. */ }
 }
 private void build(){
  getWindow().setStatusBarColor(BG);getWindow().setNavigationBarColor(BG);getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR|View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
  root=new LinearLayout(this);root.setOrientation(LinearLayout.VERTICAL);root.setBackgroundColor(BG);root.setPadding(dp(16),dp(10),dp(16),dp(10));setContentView(root);
  root.setOnApplyWindowInsetsListener((v,i)->{int top=0,bottom=0;if(android.os.Build.VERSION.SDK_INT>=35){android.graphics.Insets bars=i.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout());android.graphics.Insets ime=i.getInsets(WindowInsets.Type.ime());top=bars.top;bottom=Math.max(bars.bottom,ime.bottom);}v.setPadding(dp(16),dp(10)+top,dp(16),dp(10)+bottom);return i;});
  LinearLayout top=new LinearLayout(this);top.setGravity(Gravity.CENTER_VERTICAL);LinearLayout title=new LinearLayout(this);title.setOrientation(LinearLayout.VERTICAL);TextView name=label("Atasoy AI",24,INK);name.setTypeface(null,Typeface.BOLD);title.addView(name);title.addView(label("Nemotron 3 Ultra • 550B",12,GREEN));top.addView(title,new LinearLayout.LayoutParams(0,-2,1));newChat=button("Yeni");settings=button("Ayarlar");top.addView(newChat);top.addView(settings);root.addView(top);newChat.setOnClickListener(v->newConversation());settings.setOnClickListener(v->settings());
  scroll=new ScrollView(this);scroll.setFillViewport(true);chat=new LinearLayout(this);chat.setOrientation(LinearLayout.VERTICAL);chat.setPadding(0,dp(12),0,dp(12));scroll.addView(chat);root.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
  status=label("Hazır",12,0xff52665d);root.addView(status);
  input=new EditText(this);input.setTextColor(INK);input.setHintTextColor(0xff718078);input.setHint("Bir şey sor veya kod yazdır…");input.setTextSize(16);input.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_MULTI_LINE);input.setMinLines(2);input.setMaxLines(6);input.setPadding(dp(14),dp(10),dp(14),dp(10));input.setBackground(bg(Color.WHITE,16));root.addView(input,new LinearLayout.LayoutParams(-1,-2));
  LinearLayout actions=new LinearLayout(this);actions.setGravity(Gravity.END);stop=button("Durdur");stop.setEnabled(false);send=button("Gönder ↑");send.setTextColor(Color.WHITE);send.setBackground(bg(GREEN,14));actions.addView(stop);actions.addView(send,new LinearLayout.LayoutParams(dp(112),dp(48)));root.addView(actions);send.setOnClickListener(v->submit());stop.setOnClickListener(v->{if(active!=null){active.cancel();status.setText("Durduruluyor…");stop.setEnabled(false);}});
 }
 private void settings(){
  LinearLayout box=new LinearLayout(this);box.setOrientation(LinearLayout.VERTICAL);box.setPadding(dp(22),dp(8),dp(22),0);box.addView(label("NVIDIA API anahtarın yalnızca bu cihazda şifreli tutulur. İstekler doğrudan NVIDIA’ya gider.",14,INK));EditText field=new EditText(this);field.setSingleLine();field.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD);field.setHint("nvapi-… (yeni anahtar)");field.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);box.addView(field);CheckBox mode=new CheckBox(this);mode.setText("Derin düşünme");mode.setChecked(thinking);box.addView(mode);
  AlertDialog dialog=new AlertDialog.Builder(this).setTitle("API ayarları").setView(box).setPositiveButton("Kaydet",null).setNegativeButton("Vazgeç",null).setNeutralButton("Anahtarı sil",(d,w)->{vault.clear();status.setText("API anahtarı silindi.");}).create();dialog.getWindow().setFlags(WindowManager.LayoutParams.FLAG_SECURE,WindowManager.LayoutParams.FLAG_SECURE);dialog.show();dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{String value=field.getText().toString().trim();if(!value.isEmpty()&&(!value.startsWith("nvapi-")||value.length()<15||value.matches(".*\\s.*"))){field.setError("Geçerli NVIDIA anahtarı gir");return;}try{if(!value.isEmpty())vault.save(value);thinking=mode.isChecked();getPreferences(0).edit().putBoolean("thinking",thinking).apply();field.setText("");dialog.dismiss();status.setText("Ayarlar kaydedildi. Bir mesaj göndererek test et.");}catch(Exception e){field.setError("Şifreli kayıt başarısız");}});
 }
 private void newConversation(){if(busy)return;new AlertDialog.Builder(this).setTitle("Yeni sohbet").setMessage("Bu cihazdaki mevcut sohbet silinsin mi?").setNegativeButton("Vazgeç",null).setPositiveButton("Sil ve başla",(d,w)->{history=new JSONArray();persist();render();status.setText("Hazır");}).show();}
 private void persist(){getPreferences(0).edit().putString("history",history.toString()).apply();}
 private TextView bubble(String role,String value){boolean user=role.equals("user");TextView v=label((user?"Sen":"Atasoy AI")+"\n\n"+value,16,INK);v.setTextIsSelectable(true);v.setPadding(dp(14),dp(12),dp(14),dp(12));v.setBackground(bg(user?0xffddefe6:Color.WHITE,18));LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,-2);p.setMargins(user?dp(32):0,0,user?0:dp(12),dp(12));chat.addView(v,p);return v;}
 private void render(){chat.removeAllViews();if(history.length()==0){TextView welcome=label("Bugün ne geliştirelim?\n\nKodlama, fikirler ve derin analiz için kişisel yapay zekân.",22,INK);welcome.setPadding(dp(12),dp(40),dp(12),dp(12));chat.addView(welcome);}for(int i=0;i<history.length();i++){JSONObject m=history.optJSONObject(i);if(m!=null)bubble(m.optString("role"),m.optString("content"));}scroll.post(()->scroll.fullScroll(View.FOCUS_DOWN));}
 private void state(boolean b){busy=b;send.setEnabled(!b);newChat.setEnabled(!b);settings.setEnabled(!b);stop.setEnabled(b);}
 private void submit(){if(busy)return;String prompt=input.getText().toString().trim();if(prompt.isEmpty())return;final String key;try{key=vault.get();}catch(Exception e){status.setText("Anahtar okunamadı. Yeniden kaydet.");settings();return;}if(key.isEmpty()){settings();return;}try{
   JSONArray outgoing=new JSONArray();outgoing.put(new JSONObject().put("role","system").put("content","Sen Atasoy AI adlı kişisel bir asistansın. Kullanıcının dilinde, güvenilir ve açık cevap ver."));for(int i=0;i<history.length();i++)outgoing.put(history.getJSONObject(i));outgoing.put(new JSONObject().put("role","user").put("content",prompt));
   if(history.length()==0)chat.removeAllViews();bubble("user",prompt);LinearLayout thoughtPanel=new LinearLayout(this);thoughtPanel.setOrientation(LinearLayout.VERTICAL);thoughtPanel.setPadding(dp(12),dp(6),dp(12),dp(8));thoughtPanel.setBackground(bg(0xffe5eee9,12));
   Button thoughtToggle=button("Düşünme ayrıntılarını göster ▾");TextView thoughtText=label("",13,INK);thoughtText.setTextIsSelectable(true);thoughtText.setVisibility(View.GONE);thoughtPanel.addView(thoughtToggle);thoughtPanel.addView(thoughtText);thoughtPanel.setVisibility(View.GONE);chat.addView(thoughtPanel,new LinearLayout.LayoutParams(-1,-2));thoughtToggle.setOnClickListener(v->{boolean show=thoughtText.getVisibility()!=View.VISIBLE;thoughtText.setVisibility(show?View.VISIBLE:View.GONE);thoughtToggle.setText(show?"Düşünme ayrıntılarını gizle ▴":"Düşünme ayrıntılarını göster ▾");});
   TextView answer=bubble("assistant",thinking?"Düşünüyor…":"Yanıt bekleniyor…");final boolean requestThinking=thinking;input.setText("");state(true);status.setText("NVIDIA’ya bağlanılıyor…");NvidiaClient client=new NvidiaClient();active=client;scroll.post(()->scroll.fullScroll(View.FOCUS_DOWN));
   worker.submit(()->{try{String result=client.chat(key,outgoing,requestThinking,(reasoning,content)->runOnUiThread(()->{if(!isDestroyed()&&active==client){if(!reasoning.isEmpty()){thoughtPanel.setVisibility(View.VISIBLE);thoughtText.setText(reasoning);}if(!content.isEmpty()){answer.setText("Atasoy AI\n\n"+content);status.setText("Yanıt geliyor…");}else{status.setText("Model düşünüyor…");}}}));runOnUiThread(()->{if(isDestroyed()||active!=client)return;try{history.put(new JSONObject().put("role","user").put("content",prompt));history.put(new JSONObject().put("role","assistant").put("content",result));persist();}catch(JSONException ignored){}answer.setText("Atasoy AI\n\n"+result);status.setText("Hazır");active=null;state(false);scroll.post(()->scroll.fullScroll(View.FOCUS_DOWN));});}catch(Exception e){runOnUiThread(()->{if(isDestroyed()||active!=client)return;render();if(input.getText().length()==0)input.setText(prompt);status.setText(e instanceof java.io.IOException && e.getMessage()!=null && (e.getMessage().startsWith("NVIDIA")||e.getMessage().startsWith("API")||e.getMessage().startsWith("Model")||e.getMessage().startsWith("İptal")||e.getMessage().startsWith("Bağlantı"))?e.getMessage():"Bağlantı başarısız veya durduruldu. Tekrar deneyin.");active=null;state(false);});}});
  }catch(JSONException e){status.setText("Mesaj hazırlanamadı.");}}
 @Override protected void onDestroy(){if(active!=null)active.cancel();worker.shutdownNow();super.onDestroy();}
}
