package com.xploid.search;

import android.app.*;
import android.content.*;
import android.content.pm.*;
import android.database.Cursor;
import android.graphics.Color;
import android.net.Uri;
import android.os.*;
import android.speech.RecognizerIntent;
import android.view.*;
import android.view.inputmethod.InputMethodManager;
import android.widget.*;
import java.util.*;
import java.util.concurrent.*;
import java.net.*;
import java.io.*;
import org.json.*;
import org.xmlpull.v1.*;
import android.util.Xml;

public class MainActivity extends Activity {
  final ExecutorService pool=Executors.newFixedThreadPool(5);
  LinearLayout results; EditText input; TextView status; int generation=0; int pending=0; int hits=0;
  int dp(float v){return (int)(v*getResources().getDisplayMetrics().density+.5f);}
  TextView label(String t,int size){TextView v=new TextView(this);v.setText(t);v.setTextSize(size);v.setTextColor(Color.WHITE);v.setPadding(dp(8),dp(6),dp(8),dp(6));return v;}
  Button button(String t,Runnable r){Button b=new Button(this);b.setText(t);b.setAllCaps(false);b.setOnClickListener(v->r.run());return b;}
  @Override public void onCreate(Bundle b){super.onCreate(b);LinearLayout base=new LinearLayout(this);base.setOrientation(1);base.setPadding(dp(28),dp(20),dp(28),dp(16));base.setBackgroundColor(0xff080a0d);setContentView(base);
    base.addView(label("Xp Search",25));base.addView(label("Единый поиск фильмов и сериалов",16));
    LinearLayout bar=new LinearLayout(this); input=new EditText(this);input.setSingleLine(true);input.setHint("Название фильма или сериала");input.setTextColor(Color.WHITE);input.setImeOptions(3);bar.addView(input,new LinearLayout.LayoutParams(0,-2,1));bar.addView(button("Поиск",()->search()));bar.addView(button("Голос",()->voice()));bar.addView(button("История",()->history()));bar.addView(button("Источники",()->settings()));base.addView(bar);status=label("Введите название. Поиск по доступным провайдерам Android TV.",15);base.addView(status);ScrollView sc=new ScrollView(this);results=new LinearLayout(this);results.setOrientation(1);sc.addView(results);base.addView(sc,new LinearLayout.LayoutParams(-1,0,1));input.setOnEditorActionListener((v,a,e)->{search();return true;});}
  void voice(){try{Intent i=new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);i.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL,RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);i.putExtra(RecognizerIntent.EXTRA_LANGUAGE,"ru-RU");startActivityForResult(i,2);}catch(Exception e){toast("Голосовой ввод недоступен");}}
  @Override protected void onActivityResult(int r,int c,Intent d){super.onActivityResult(r,c,d);if(r==2&&c==RESULT_OK&&d!=null){ArrayList<String> a=d.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS);if(a!=null&&!a.isEmpty()){input.setText(a.get(0));search();}}}
  void toast(String s){Toast.makeText(this,s,Toast.LENGTH_LONG).show();}
  void open(Intent i){try{startActivity(i);}catch(Exception e){toast("Нет приложения для открытия результата");}}
  void web(String url){open(new Intent(Intent.ACTION_VIEW,Uri.parse(url)));}
  String enc(String s){return Uri.encode(s);}
  static class Hit {String title,detail;Intent intent;Hit(String t,String d,Intent i){title=t;detail=d;intent=i;}}
  void section(String name,List<Hit> list,String error,int g){runOnUiThread(()->{if(g!=generation)return;pending--;results.addView(label(name+(error!=null?" — "+error:" · "+list.size()),17));for(Hit h:list){results.addView(button(h.title+(h.detail.isEmpty()?"":"\n"+h.detail),()->open(h.intent)));hits++;}status.setText("Результатов: "+hits+" · Источников осталось: "+pending);});}
  interface Job{List<Hit> run() throws Exception;}
  void task(String n,int g,Job job){pending++;pool.submit(()->{try{section(n,job.run(),null,g);}catch(Exception e){section(n,Collections.emptyList(),"недоступно",g);}});}
  void search(){String q=input.getText().toString().trim();if(q.isEmpty())return;saveHistory(q);((InputMethodManager)getSystemService(INPUT_METHOD_SERVICE)).hideSoftInputFromWindow(input.getWindowToken(),0);int g=++generation;pending=0;hits=0;results.removeAllViews();status.setText("Идёт поиск…");
    SearchManager sm=(SearchManager)getSystemService(SEARCH_SERVICE);PackageManager pm=getPackageManager();LinkedHashMap<String,SearchableInfo> providers=new LinkedHashMap<>();ArrayList<ResolveInfo> acts=new ArrayList<>(pm.queryIntentActivities(new Intent(Intent.ACTION_SEARCH),PackageManager.GET_META_DATA));acts.addAll(pm.queryIntentActivities(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LEANBACK_LAUNCHER),PackageManager.GET_META_DATA));
    for(ResolveInfo ri:acts){try{SearchableInfo s=sm.getSearchableInfo(new ComponentName(ri.activityInfo.packageName,ri.activityInfo.name));if(s!=null&&s.getSuggestAuthority()!=null)providers.put(s.getSuggestAuthority(),s);}catch(Exception ignored){}}
    // Global search provider enumeration is not a public Android SDK API.
    for(SearchableInfo s:providers.values()){String n=s.getSearchActivity().getPackageName();try{n=pm.getApplicationLabel(pm.getApplicationInfo(n,0)).toString();}catch(Exception ignored){}task(n,g,()->queryProvider(s,q));}
    task("Internet Archive · открытые фильмы",g,()->archive(q));String endpoint=pref("endpoint"),key=pref("key");if(!endpoint.isEmpty())task("Torznab · ваш индексатор",g,()->torznab(endpoint,key,q));
    results.addView(label("Поиск на сайтах (переход, не подтверждение наличия)",16));results.addView(button("JustWatch · где смотреть",()->web("https://www.justwatch.com/ru/search?q="+enc(q))));results.addView(button("Кинопоиск",()->web("https://www.kinopoisk.ru/index.php?kp_query="+enc(q))));results.addView(button("YouTube",()->web("https://www.youtube.com/results?search_query="+enc(q))));status.setText("Источников в работе: "+pending+" · Провайдеров приложений: "+providers.size());}
  String col(Cursor c,String n){int i=c.getColumnIndex(n);return i<0||c.isNull(i)?"":c.getString(i);}
  List<Hit> queryProvider(SearchableInfo s,String q){ArrayList<Hit> out=new ArrayList<>();Uri.Builder b=new Uri.Builder().scheme("content").authority(s.getSuggestAuthority());if(s.getSuggestPath()!=null)b.appendEncodedPath(s.getSuggestPath());b.appendPath(SearchManager.SUGGEST_URI_PATH_QUERY);String sel=s.getSuggestSelection();if(sel==null)b.appendPath(q);try(Cursor c=getContentResolver().query(b.build(),null,sel,sel==null?null:new String[]{q},null)){if(c==null)return out;while(c.moveToNext()){String t=col(c,SearchManager.SUGGEST_COLUMN_TEXT_1);if(t.isEmpty())continue;String action=col(c,SearchManager.SUGGEST_COLUMN_INTENT_ACTION);if(action.isEmpty())action=s.getSuggestIntentAction();if(action==null||action.isEmpty())action=Intent.ACTION_SEARCH;String data=col(c,SearchManager.SUGGEST_COLUMN_INTENT_DATA);if(data.isEmpty())data=s.getSuggestIntentData();String id=col(c,SearchManager.SUGGEST_COLUMN_INTENT_DATA_ID);Intent i=new Intent(action).setComponent(s.getSearchActivity());if(data!=null&&!data.isEmpty())i.setData(id.isEmpty()?Uri.parse(data):Uri.withAppendedPath(Uri.parse(data),id));String query=col(c,SearchManager.SUGGEST_COLUMN_QUERY);i.putExtra(SearchManager.QUERY,query.isEmpty()?q:query);i.putExtra(SearchManager.USER_QUERY,q);String extra=col(c,SearchManager.SUGGEST_COLUMN_INTENT_EXTRA_DATA);if(!extra.isEmpty())i.putExtra("intent_extra_data_key",extra);out.add(new Hit(t,col(c,SearchManager.SUGGEST_COLUMN_TEXT_2),i));}}return out;}
  String fetch(String url)throws Exception{HttpURLConnection c=(HttpURLConnection)new URL(url).openConnection();c.setConnectTimeout(7000);c.setReadTimeout(10000);try(InputStream in=c.getInputStream();ByteArrayOutputStream o=new ByteArrayOutputStream()){byte[] a=new byte[8192];int n;while((n=in.read(a))!=-1){o.write(a,0,n);if(o.size()>4000000)throw new IOException("Too large");}return o.toString("UTF-8");}finally{c.disconnect();}}
  List<Hit> archive(String q)throws Exception{String query="mediatype:movies AND title:\""+q.replace("\"","")+"\" AND (licenseurl:*creativecommons.org* OR licenseurl:*publicdomain*)";JSONObject j=new JSONObject(fetch("https://archive.org/advancedsearch.php?q="+enc(query)+"&fl[]=title&fl[]=identifier&fl[]=year&rows=25&output=json"));JSONArray a=j.getJSONObject("response").getJSONArray("docs");ArrayList<Hit> out=new ArrayList<>();for(int k=0;k<a.length();k++){JSONObject x=a.getJSONObject(k);out.add(new Hit(x.optString("title"),x.optString("year"),new Intent(Intent.ACTION_VIEW,Uri.parse("https://archive.org/details/"+enc(x.getString("identifier"))))));}return out;}
  List<Hit> torznab(String endpoint,String key,String q)throws Exception{String url=Uri.parse(endpoint).buildUpon().appendQueryParameter("apikey",key).appendQueryParameter("t","search").appendQueryParameter("q",q).build().toString();XmlPullParser x=Xml.newPullParser();x.setFeature(XmlPullParser.FEATURE_PROCESS_DOCDECL,false);x.setInput(new StringReader(fetch(url)));ArrayList<Hit> out=new ArrayList<>();String title="",link="",size="";boolean item=false;int ev;while((ev=x.next())!=XmlPullParser.END_DOCUMENT){if(ev==XmlPullParser.START_TAG){String n=x.getName();if(n.equals("item")){item=true;title="";link="";size="";}else if(item&&n.equals("title"))title=x.nextText();else if(item&&n.equals("link"))link=x.nextText();else if(item&&n.equals("size"))size=x.nextText();else if(item&&n.equals("enclosure")&&link.isEmpty()){String u=x.getAttributeValue(null,"url");if(u!=null)link=u;}}else if(ev==XmlPullParser.END_TAG&&x.getName().equals("item")){item=false;if(!title.isEmpty()&&(link.startsWith("magnet:")||link.startsWith("https://")||link.startsWith("http://")))out.add(new Hit(title,size.isEmpty()?"":"Размер (байт): "+size,new Intent(Intent.ACTION_VIEW,Uri.parse(link))));}}return out;}
  ArrayList<String> readHistory(){ArrayList<String> a=new ArrayList<>();try{JSONArray j=new JSONArray(pref("history"));for(int i=0;i<j.length();i++)a.add(j.getString(i));}catch(Exception ignored){}return a;}
  void saveHistory(String q){ArrayList<String>a=readHistory();a.remove(q);a.add(0,q);while(a.size()>100)a.remove(a.size()-1);getSharedPreferences("sources",MODE_PRIVATE).edit().putString("history",new JSONArray(a).toString()).apply();}
  void history(){ArrayList<String>a=readHistory();new AlertDialog.Builder(this).setTitle("История поиска").setItems(a.toArray(new String[0]),(d,n)->{input.setText(a.get(n));search();}).setNeutralButton("Очистить",(d,w)->getSharedPreferences("sources",MODE_PRIVATE).edit().remove("history").apply()).setNegativeButton("Закрыть",null).show();}
  String pref(String k){return getSharedPreferences("sources",MODE_PRIVATE).getString(k,"");}
  void settings(){LinearLayout l=new LinearLayout(this);l.setOrientation(1);l.setPadding(dp(18),0,dp(18),0);l.addView(label("Подключайте только источники с правом распространения контента. Ключ хранится локально.",15));EditText ep=new EditText(this);ep.setHint("Torznab URL вашего сервера");ep.setText(pref("endpoint"));l.addView(ep);EditText key=new EditText(this);key.setHint("API key");key.setInputType(129);key.setText(pref("key"));l.addView(key);new AlertDialog.Builder(this).setTitle("Источники").setView(l).setNegativeButton("Отмена",null).setPositiveButton("Сохранить",(d,w)->{String u=ep.getText().toString().trim();if(!u.isEmpty()&&!u.startsWith("https://")&&!u.startsWith("http://")){toast("Нужен HTTP(S) URL");return;}getSharedPreferences("sources",MODE_PRIVATE).edit().putString("endpoint",u).putString("key",key.getText().toString().trim()).apply();}).show();}
  @Override protected void onDestroy(){generation++;pool.shutdownNow();super.onDestroy();}
}
