package com.xploid.search;

import android.accessibilityservice.AccessibilityService;
import android.content.*;
import android.content.pm.PackageManager;
import android.os.*;
import android.provider.Settings;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import java.util.Locale;

/** Opt-in, local-only TV automation. Never injects coordinates or arbitrary remote keys. */
public class TvAutostart extends AccessibilityService {
    private static final String[] PACKAGES={"ru.kinopoisk.tv","ru.kinopoisk.yandex.tv"};
    private final Handler handler=new Handler(Looper.getMainLooper());
    private boolean registered=false, pending=false, openedChannels=false;
    private int attempts=0;
    private final Runnable step=this::restoreStep;
    private final Runnable startup=this::startIfNeeded;
    static SharedPreferences prefs(Context c){return c.getSharedPreferences("tv_autostart",Context.MODE_PRIVATE);}
    static int bootCount(Context c){return Settings.Global.getInt(c.getContentResolver(),Settings.Global.BOOT_COUNT,-1);}
    static boolean isKp(CharSequence s){if(s==null)return false;for(String p:PACKAGES)if(p.contentEquals(s))return true;return false;}
    static boolean launch(Context c){
        PackageManager pm=c.getPackageManager();
        for(String p:PACKAGES){
            Intent i=pm.getLeanbackLaunchIntentForPackage(p);
            if(i==null)i=pm.getLaunchIntentForPackage(p);
            if(i==null)continue;
            try{c.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));return true;}catch(RuntimeException ignored){}
        }
        return false;
    }
    private boolean interactive(){PowerManager pm=(PowerManager)getSystemService(POWER_SERVICE);return pm!=null&&pm.isInteractive();}
    private final BroadcastReceiver receiver=new BroadcastReceiver(){
        @Override public void onReceive(Context c,Intent i){
            if(Intent.ACTION_SCREEN_OFF.equals(i.getAction())){cancel();handler.removeCallbacks(startup);}
            else if(Intent.ACTION_SCREEN_ON.equals(i.getAction())&&prefs(c).getBoolean("wake",false))scheduleStart();
        }
    };
    @Override protected void onServiceConnected(){
        super.onServiceConnected();
        if(!registered){
            IntentFilter f=new IntentFilter();f.addAction(Intent.ACTION_SCREEN_ON);f.addAction(Intent.ACTION_SCREEN_OFF);
            if(Build.VERSION.SDK_INT>=33)registerReceiver(receiver,f,Context.RECEIVER_NOT_EXPORTED);else registerReceiver(receiver,f);
            registered=true;
        }
        int count=bootCount(this);
        SharedPreferences p=prefs(this);
        if(count>=0&&count!=p.getInt("bootSeen",count)){
            p.edit().putInt("bootSeen",count).apply();
            if(p.getBoolean("boot",false)&&interactive())scheduleStart();
        }else if(count>=0&&!p.contains("bootSeen"))p.edit().putInt("bootSeen",count).apply();
    }
    private void scheduleStart(){handler.removeCallbacks(startup);handler.postDelayed(startup,3500);}
    private void cancel(){pending=false;handler.removeCallbacks(step);}
    private void startIfNeeded(){
        cancel();
        if(!interactive())return;
        if(!prefs(this).getBoolean("wake",false)&&!prefs(this).getBoolean("boot",false))return;
        AccessibilityNodeInfo root=getRootInActiveWindow();
        if(root!=null){boolean already=isKp(root.getPackageName());root.recycle();if(already)return;}
        if(!launch(this))return;
        if(prefs(this).getBoolean("resume",true)){pending=true;openedChannels=false;attempts=0;handler.postDelayed(step,2000);}
    }
    private static String norm(CharSequence t){return t==null?"":t.toString().trim().toLowerCase(Locale.ROOT).replace('ё','е').replaceAll("\\s+"," ");}
    private static String channelLabel(CharSequence t){
        if(t==null)return "";
        String s=t.toString().trim();String n=norm(s);
        for(String prefix:new String[]{"телеканал:","канал:","телеканал "})if(n.startsWith(prefix)){
            String title=s.substring(prefix.length()).trim();
            if(title.length()>0&&title.length()<=80&&!norm(title).contains("последний")&&!norm(title).contains("смотреть"))return title;
        }
        return "";
    }
    @Override public void onAccessibilityEvent(AccessibilityEvent e){
        if(e==null||!isKp(e.getPackageName())||!prefs(this).getBoolean("resume",true))return;
        if(e.getEventType()==AccessibilityEvent.TYPE_VIEW_CLICKED){
            if(!pending){
                String title=channelLabel(e.getContentDescription());
                if(title.isEmpty())for(CharSequence t:e.getText()){title=channelLabel(t);if(!title.isEmpty())break;}
                AccessibilityNodeInfo source=e.getSource();
                if(source!=null){if(title.isEmpty())title=channelLabel(source.getContentDescription());if(title.isEmpty())title=channelLabel(source.getText());source.recycle();}
                if(!title.isEmpty())prefs(this).edit().putString("lastChannel",title).apply();
            }
        }
    }
    private static boolean matches(AccessibilityNodeInfo n,String[] labels){
        String text=norm(n.getText()), desc=norm(n.getContentDescription());
        for(String label:labels)if(!label.isEmpty()&&(label.equals(text)||label.equals(desc)))return true;
        return false;
    }
    private static boolean clickNode(AccessibilityNodeInfo n){
        AccessibilityNodeInfo a=AccessibilityNodeInfo.obtain(n);
        for(int depth=0;a!=null&&depth<4;depth++){
            if(!isKp(a.getPackageName())){a.recycle();return false;}
            if(a.isVisibleToUser()&&a.isEnabled()&&a.isClickable()&&a.performAction(AccessibilityNodeInfo.ACTION_CLICK)){a.recycle();return true;}
            AccessibilityNodeInfo parent=a.getParent();a.recycle();a=parent;
        }
        if(a!=null)a.recycle();return false;
    }
    private static boolean findClick(AccessibilityNodeInfo root,String[] labels,int depth,int[] budget){
        if(root==null||depth>32||budget[0]--<=0||!isKp(root.getPackageName()))return false;
        if(root.isVisibleToUser()&&matches(root,labels)&&clickNode(root))return true;
        for(int i=0;i<root.getChildCount()&&budget[0]>0;i++){
            AccessibilityNodeInfo child=root.getChild(i);if(child==null)continue;
            boolean found=findClick(child,labels,depth+1,budget);child.recycle();if(found)return true;
        }
        return false;
    }
    private static boolean click(AccessibilityNodeInfo root,String... labels){return findClick(root,labels,0,new int[]{500});}
    private void restoreStep(){
        if(!pending||!interactive()||!prefs(this).getBoolean("resume",true)||++attempts>9){cancel();return;}
        AccessibilityNodeInfo root=getRootInActiveWindow();
        if(root!=null){
            try{
                if(isKp(root.getPackageName())){
                    if(click(root,"последний канал","последний просмотренный канал","смотреть последний канал","вернуться к последнему каналу")){cancel();return;}
                    String channel=norm(prefs(this).getString("lastChannel",""));
                    if(channel.isEmpty())channel=norm(prefs(this).getString("channel",""));
                    if(openedChannels&&!channel.isEmpty()&&click(root,channel,"телеканал: "+channel,"телеканал "+channel,"канал: "+channel)){cancel();return;}
                    if(!openedChannels&&click(root,"телеканалы","тв-каналы","тв каналы","эфирные каналы","каналы"))openedChannels=true;
                }else if(attempts>3){cancel();return;}
            }finally{root.recycle();}
        }
        handler.postDelayed(step,1500);
    }
    @Override public void onInterrupt(){cancel();handler.removeCallbacks(startup);}
    @Override public void onDestroy(){cancel();handler.removeCallbacks(startup);if(registered){unregisterReceiver(receiver);registered=false;}super.onDestroy();}
}
