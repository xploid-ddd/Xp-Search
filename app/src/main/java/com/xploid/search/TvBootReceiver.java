package com.xploid.search;
import android.content.*;
import android.content.pm.PackageManager;
import android.util.Log;

/** Optional boot launch, subject to normal Android background activity restrictions. */
public final class TvBootReceiver extends BroadcastReceiver {
    static boolean open(Context context) {
        PackageManager pm=context.getPackageManager();
        Intent launch=pm.getLeanbackLaunchIntentForPackage("ru.kinopoisk.tv");
        if(launch==null)launch=pm.getLaunchIntentForPackage("ru.kinopoisk.tv");
        if(launch==null)return false;
        try {
            context.startActivity(launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            return true;
        } catch(RuntimeException e) {
            Log.i("XpSearch","Kinopoisk launch unavailable",e);
            return false;
        }
    }
    @Override public void onReceive(Context context,Intent intent) {
        if(!Intent.ACTION_BOOT_COMPLETED.equals(intent.getAction()))return;
        if(context.getSharedPreferences("tv_autostart",Context.MODE_PRIVATE).getBoolean("boot",false))open(context);
    }
}
