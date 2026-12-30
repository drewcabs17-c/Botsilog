package com.botsilog.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.BroadcastReceiver;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.media.ExifInterface;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.content.res.ColorStateList;
import android.view.MotionEvent;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.LinearInterpolator;
import android.animation.ArgbEvaluator;
import android.animation.ValueAnimator;
import android.widget.FrameLayout;
import android.widget.ProgressBar;
import android.content.res.AssetFileDescriptor;
import android.media.AudioAttributes;
import android.media.MediaPlayer;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.Vibrator;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import com.google.mlkit.vision.common.InputImage;
import com.google.mlkit.vision.segmentation.subject.SubjectSegmentation;
import com.google.mlkit.vision.segmentation.subject.SubjectSegmenter;
import com.google.mlkit.vision.segmentation.subject.SubjectSegmenterOptions;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TimeZone;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Botsilog native Android app (customer + staff). No browser:
 *  native Android views only, appearance locked in the app, unaffected
 *  by browser Desktop/Mobile-site or zoom settings. Same Supabase
 *  backend as the website, so orders are shared. */
public class MainActivity extends Activity {
    static final String SUPABASE_URL = "https://ayaehiovvllrbrcjvuts.supabase.co";
    static final String ANON_KEY = "sb_publishable_guLIunWJU_SjGsKR9xYXbw_pA1u-aIK";
    static final String[] CATEGORIES = {"All","Silog Meals","Solo Meals","Sides","Add-ons","Drinks","Cold Desserts"};
    // Payment details: SAMPLE placeholders only. Owner replaces these
    // constants (and the QR graphic) with the real GCash/Bank details later.
    static final String GCASH_NUMBER = "09XX XXX XXXX (SAMPLE)";
    static final String GCASH_NAME = "BOTSILOG (SAMPLE)";
    static final String BANK_NAME = "Sample Bank (SAMPLE)";
    static final String BANK_ACCOUNT_NUMBER = "XXXX XXXX XXXX (SAMPLE)";
    static final String BANK_ACCOUNT_NAME = "BOTSILOG (SAMPLE)";
    static final String[] STATUSES = {"Pending","Preparing","Ready","Completed","Cancelled"};
    static final int CREAM = Color.parseColor("#FFF7E8");
    static final int ORANGE = Color.parseColor("#EA580C");
    static final int INK = Color.parseColor("#431407");
    static final int YELLOW = Color.parseColor("#FDE68A");
    static final int GRAY = Color.parseColor("#78716C");
    static final int GREEN = Color.parseColor("#15803D");
    static final int RED = Color.parseColor("#B91C1C");
    static final int DEEP = Color.parseColor("#9A3412");
    static final int AMBER = Color.parseColor("#F59E0B");
    static final int GLASS = Color.argb(235,255,255,255);

    final ExecutorService io = Executors.newCachedThreadPool();
    final Handler ui = new Handler(Looper.getMainLooper());
    List<JSONObject> products = new ArrayList<>();
    boolean live = false;
    String category = "All", search = "", screen = "shop";
    LinearLayout menuBox;
    LinearLayout popularBox;
    boolean homeMode=true;
    String navTab="Home";
    TextView cartBtn;
    LinearLayout cartBar; TextView cartBarText; boolean cartBarShown=false;
    HorizontalScrollView chipScroll;
    final java.util.Map<String,Button> chipBtns=new java.util.HashMap<>();

    static class CartItem {
        JSONObject product; int qty; String variant, note;
        CartItem(JSONObject p,int q,String v,String n){product=p;qty=q;variant=v;note=n;}
    }
    final LinkedHashMap<String,CartItem> cart = new LinkedHashMap<>();

    String accessToken = null;
    List<JSONObject> adminOrders=new ArrayList<>(), adminItems=new ArrayList<>(),
        adminPayments=new ArrayList<>(), adminProducts=new ArrayList<>(), adminCustomers=new ArrayList<>();
    Set<String> knownOrderIds = null;
    String adminTab = "Orders";
    LinearLayout adminContent;
    LinearLayout adminStats;
    boolean adminLoaded=false, adminLoading=false;
    final TextView[] statVals=new TextView[4];
    final java.util.Map<String,Button> adminTabBtns=new java.util.HashMap<>();
    View adminIndicator; FrameLayout adminTabsBox; LinearLayout adminTabsRow;
    LinearLayout refreshBox; TextView refreshIcon, refreshLabel; boolean refreshSpinning=false;
    boolean soundOn=true;
    int pendingCount=0; // Pending orders, shown as red badge on Staff tab
    TextView staffBadge;
    // Badge pulses while Pending orders are unseen; opening Staff marks
    // them seen (static badge); a new Pending order pulses again.
    final java.util.Set<String> pendingIds=new java.util.HashSet<>();
    final java.util.Set<String> seenPendingIds=new java.util.HashSet<>();
    ValueAnimator badgePulse;
    final BroadcastReceiver newOrderPing=new BroadcastReceiver(){
        @Override public void onReceive(Context c,Intent i){
            fetchPendingCount(); // FCM arrived while app open: refresh badge
            if("admin".equals(screen)&&accessToken!=null) loadAdmin(false);
        }
    };
    MediaPlayer chimePlayer;
    // v5.3 menu photos
    static final int REQ_PHOTO=7701;
    Bitmap pendingPhotoOriginal=null, pendingPhotoPolished=null;
    boolean pendingPhotoRemove=false, pendingUsePolished=true;
    TextView photoStatusView; ImageView photoOrigPreview, photoPolPreview, photoCurrentPreview;
    LinearLayout photoChoiceBox, photoPolCard, photoOrigCard;
    RadioGroup photoChoiceGroup; RadioButton photoPolRadio, photoOrigRadio;
    TextView photoPolCheck, photoOrigCheck;
    final java.util.Map<String,Bitmap> imageCache=new java.util.HashMap<>();
    static final String[] ADMIN_TABS={"Orders","Products","Customers","Stats"};
    static final String[] ADMIN_ICONS={"🧾","🍳","👥","📊"};
    String statsText="";
    LinearLayout savedTrackBox;
    final java.util.Map<String,LinearLayout> trackSlots=new java.util.HashMap<>();
    final java.util.Map<String,String> trackSigs=new java.util.HashMap<>();
    final java.util.Map<String,TextView> trackUpdatedViews=new java.util.HashMap<>();
    final java.util.Map<String,Runnable> trackExpiryRunnables=new java.util.HashMap<>();
    final Runnable trackPollRunnable = new Runnable(){
        @Override public void run(){
            if("track".equals(screen)){ renderSavedTrack(); ui.postDelayed(this,10000); }
        }
    };
    final Runnable pollRunnable = new Runnable(){
        @Override public void run(){
            if("admin".equals(screen) && accessToken!=null){ loadAdmin(false); ui.postDelayed(this,15000); }
        }
    };

    @Override protected void attachBaseContext(Context base){
        Configuration cfg = new Configuration(base.getResources().getConfiguration());
        cfg.fontScale = 1.0f; // lock appearance vs system font size
        super.attachBaseContext(base.createConfigurationContext(cfg));
    }
    @Override protected void onCreate(Bundle saved){
        super.onCreate(saved);
        accessToken = getSharedPreferences("botsilog",MODE_PRIVATE).getString("access_token",null);
        soundOn = getSharedPreferences("botsilog",MODE_PRIVATE).getBoolean("sound_on",true);
        ensureNotificationChannels();
        try{
            IntentFilter f=new IntentFilter("com.botsilog.app.NEW_ORDER");
            if(Build.VERSION.SDK_INT>=33) registerReceiver(newOrderPing,f,Context.RECEIVER_NOT_EXPORTED);
            else registerReceiver(newOrderPing,f);
        }catch(Exception ignored){}
        showShop(); loadProducts();
        fetchPendingCount(); // badge on open when Staff token is saved
        if(getIntent()!=null&&getIntent().getBooleanExtra("open_staff",false)) showStaff();
    }
    @Override protected void onNewIntent(Intent intent){
        super.onNewIntent(intent); setIntent(intent);
        if(intent!=null&&intent.getBooleanExtra("open_staff",false)) showStaff();
    }
    @Override protected void onActivityResult(int req,int res,Intent data){
        super.onActivityResult(req,res,data);
        if(req==REQ_PHOTO&&res==RESULT_OK&&data!=null&&data.getData()!=null) processPickedPhoto(data.getData());
    }
    @Override public void onBackPressed(){
        if("shop".equals(screen)&&homeMode) super.onBackPressed();
        else if("checkout".equals(screen)) showCart();
        else showShop(true);
    }
    @Override protected void onResume(){
        super.onResume();
        fetchPendingCount(); // e.g. returning from a tapped notification
    }
    @Override protected void onDestroy(){
        try{ unregisterReceiver(newOrderPing); }catch(Exception ignored){}
        ui.removeCallbacks(pollRunnable); ui.removeCallbacks(trackPollRunnable);
        if(chimePlayer!=null){ try{chimePlayer.release();}catch(Exception ignored){} chimePlayer=null; }
        super.onDestroy();
    }

    int dp(int v){ return Math.round(v*getResources().getDisplayMetrics().density); }
    String peso(long c){ return String.format(Locale.US,"₱%,.2f",c/100.0); }
    void autoFit(TextView v,int minSp,int maxSp){
        v.setSingleLine(true);
        if(Build.VERSION.SDK_INT>=26)
            v.setAutoSizeTextTypeUniformWithConfiguration(minSp,maxSp,1,TypedValue.COMPLEX_UNIT_SP);
    }
    // v5.1 (Drew): ONE shared NEW! sticker everywhere in the app —
    // Home Popular cards + Menu rows copy Staff Admin Products exactly.
    // Same constants, no per-screen parameters.
    static final int NEW_TOP_PAD_DP=18;   // uniform name top padding
    static final int NEW_PILL_TEXT_SP=9;
    static final int NEW_NAME_TEXT_SP=16; // same name size Home/Menu/Admin
    TextView newPill(){
        TextView pill=tv("NEW!",NEW_PILL_TEXT_SP,true,Color.WHITE);
        pill.setGravity(Gravity.CENTER); pill.setSingleLine(true); pill.setIncludeFontPadding(false);
        pill.setMinWidth(dp(44)); pill.setMinimumHeight(dp(20));
        pill.setBackground(grad(Color.parseColor("#22C55E"),GREEN,11));
        pill.setPadding(dp(7),dp(2),dp(7),dp(2)); pill.setElevation(dp(4)); pill.setRotation(-6f);
        return pill;
    }

    // Drew v4.9: NEW! sticker raised higher above the name (18dp uniform top pad,
    // pill 20dp tall => only ~2dp overlap, text no longer covered), pop/wiggle loop.
    void animateNewPill(final TextView pill){
        pill.postDelayed(new Runnable(){ public void run(){
            if(!pill.isAttachedToWindow()) return;
            pill.animate().scaleX(1.16f).scaleY(1.16f).rotation(-1f).setDuration(240)
              .withEndAction(()->pill.animate().scaleX(1f).scaleY(1f).rotation(-6f)
                .setDuration(300).withEndAction(()->animateNewPill(pill)).start()).start();
        }},2400);
    }
    // Wrap a name view so NEW! overlays above its top-left, taking no layout space.
    FrameLayout nameWithNew(TextView name,boolean isNew){
        FrameLayout wrap=new FrameLayout(this);
        wrap.setClipChildren(false); wrap.setClipToPadding(false);
        name.setPadding(0,dp(NEW_TOP_PAD_DP),0,0);
        wrap.addView(name,new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.WRAP_CONTENT));
        if(isNew){
            TextView pill=newPill();
            FrameLayout.LayoutParams lp=new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.gravity=Gravity.TOP|Gravity.START;
            lp.setMargins(-dp(3),0,0,0); pill.setLayoutParams(lp);
            wrap.addView(pill); animateNewPill(pill);
        }
        return wrap;
    }
    void compactBtn(Button b){
        b.setSingleLine(true); b.setMinWidth(0); b.setMinimumWidth(0);
        b.setMinHeight(dp(36)); b.setMinimumHeight(dp(36));
        b.setTextSize(11); autoFit(b,9,11); b.setIncludeFontPadding(false);
        b.setPadding(dp(4),dp(6),dp(4),dp(6));
    }
    void playChime(){
        // Drew's chosen sound #3: Happy Marimba Pop (exact WAV in res/raw).
        // Callers gate on soundOn (new order + toggle test), so Off stays silent.
        try{
            if(chimePlayer!=null){ try{chimePlayer.stop();}catch(Exception ignored){}
                try{chimePlayer.release();}catch(Exception ignored){} chimePlayer=null; }
            MediaPlayer mp=new MediaPlayer();
            mp.setAudioAttributes(new AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_NOTIFICATION)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build());
            AssetFileDescriptor afd=getResources().openRawResourceFd(R.raw.happy_marimba_pop);
            mp.setDataSource(afd.getFileDescriptor(),afd.getStartOffset(),afd.getLength());
            afd.close();
            mp.setOnCompletionListener(p->{ try{p.release();}catch(Exception ignored){}
                if(chimePlayer==p) chimePlayer=null; });
            mp.setOnErrorListener((p,what,extra)->{ try{p.release();}catch(Exception ignored){}
                if(chimePlayer==p) chimePlayer=null; return true; });
            chimePlayer=mp;
            mp.prepare(); mp.start();
            Vibrator vib=(Vibrator)getSystemService(Context.VIBRATOR_SERVICE);
            if(vib!=null) vib.vibrate(new long[]{0,150,80,150},-1);
        }catch(Exception ignored){}
    }
    void setSoundOn(boolean on){
        soundOn=on;
        getSharedPreferences("botsilog",MODE_PRIVATE).edit().putBoolean("sound_on",on).apply();
        PushRegistration.syncIfStaff(this);
        if(on){ requestNotificationPermission(); playChime(); } // test chime
    }
    /* Real Android notifications (not just in-app toast/sound). The app
       previously never declared/requested POST_NOTIFICATIONS nor created a
       channel, so Android had no Botsilog notification toggle to turn on.
       FCM true push (BotsilogMessagingService) covers closed-app alerts
       once the Supabase backend is deployed; polling is the fallback. */
    void ensureNotificationChannels(){
        if(Build.VERSION.SDK_INT<26) return;
        try{
            NotificationManager nm=(NotificationManager)getSystemService(Context.NOTIFICATION_SERVICE);
            if(nm==null) return;
            AudioAttributes attrs=new AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_NOTIFICATION)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build();
            // Fresh channel id (v4.2): old channel settings may be stuck
            // silent on Drew's OPPO/ColorOS and channel sound is immutable,
            // so a new id + OGG sound is the reliable fix.
            try{ nm.deleteNotificationChannel("new_orders_marimba"); }catch(Exception ignored){}
            NotificationChannel ch=new NotificationChannel("new_orders_marimba_v2",
                "New orders",NotificationManager.IMPORTANCE_HIGH);
            ch.setDescription("Botsilog new-order alerts (Happy Marimba Pop)");
            ch.setSound(Uri.parse("android.resource://"+getPackageName()+"/"+R.raw.happy_marimba_pop_ogg),attrs);
            ch.enableVibration(true); ch.setVibrationPattern(new long[]{0,150,80,150});
            nm.createNotificationChannel(ch);
            NotificationChannel silent=new NotificationChannel("new_orders_silent",
                "New orders (silent)",NotificationManager.IMPORTANCE_DEFAULT);
            silent.setDescription("Botsilog new-order alerts when sound is off in Staff");
            silent.setSound(null,null); silent.enableVibration(false);
            nm.createNotificationChannel(silent);
        }catch(Exception ignored){}
    }
    void requestNotificationPermission(){
        ensureNotificationChannels();
        if(Build.VERSION.SDK_INT>=33&&checkSelfPermission("android.permission.POST_NOTIFICATIONS")
                !=PackageManager.PERMISSION_GRANTED)
            requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"},1001);
    }
    void showNewOrderNotification(JSONObject o,int count){
        try{
            ensureNotificationChannels();
            if(Build.VERSION.SDK_INT>=33&&checkSelfPermission("android.permission.POST_NOTIFICATIONS")
                    !=PackageManager.PERMISSION_GRANTED) return;
            Intent intent=new Intent(this,MainActivity.class);
            intent.putExtra("open_staff",true);
            intent.setFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP|Intent.FLAG_ACTIVITY_SINGLE_TOP);
            PendingIntent pi=PendingIntent.getActivity(this,1002,intent,
                PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);
            String text=o.optString("order_number")+" — "+o.optString("customer_name")+
                " · "+peso(o.optLong("total_cents"))+(count>1?" (+"+(count-1)+" more)":"");
            Notification.Builder b=Build.VERSION.SDK_INT>=26
                ? new Notification.Builder(this,soundOn?"new_orders_marimba_v2":"new_orders_silent")
                : new Notification.Builder(this);
            b.setSmallIcon(R.drawable.botsilog_logo)
             .setContentTitle("Botsilog — new order! 🍳")
             .setContentText(text)
             .setStyle(new Notification.BigTextStyle().bigText(text))
             .setContentIntent(pi).setAutoCancel(true)
             .setCategory(Notification.CATEGORY_MESSAGE)
             .setVisibility(Notification.VISIBILITY_PUBLIC)
             .setNumber(Math.max(count,pendingCount));
            if(Build.VERSION.SDK_INT>=26) b.setBadgeIconType(Notification.BADGE_ICON_SMALL);
            if(Build.VERSION.SDK_INT<26){
                b.setPriority(Notification.PRIORITY_HIGH);
                if(soundOn) b.setSound(Uri.parse("android.resource://"+getPackageName()+"/"+R.raw.happy_marimba_pop_ogg));
            }
            NotificationManager nm=(NotificationManager)getSystemService(Context.NOTIFICATION_SERVICE);
            if(nm!=null) nm.notify(2001,b.build());
        }catch(Exception ignored){}
    }
    Bitmap sampleQrBitmap(){
        int n=25, size=500, cell=size/n;
        Bitmap bmp=Bitmap.createBitmap(size,size,Bitmap.Config.ARGB_8888);
        Canvas cv=new Canvas(bmp); Paint paint=new Paint();
        cv.drawColor(Color.WHITE); paint.setColor(INK);
        java.util.Random rnd=new java.util.Random(20261229L);
        for(int y=0;y<n;y++) for(int x=0;x<n;x++)
            if(rnd.nextBoolean()) cv.drawRect(x*cell,y*cell,(x+1)*cell,(y+1)*cell,paint);
        // finder squares
        int[][] corners={{0,0},{n-7,0},{0,n-7}};
        for(int[] c:corners){
            paint.setColor(INK); cv.drawRect(c[0]*cell,c[1]*cell,(c[0]+7)*cell,(c[1]+7)*cell,paint);
            paint.setColor(Color.WHITE); cv.drawRect((c[0]+1)*cell,(c[1]+1)*cell,(c[0]+6)*cell,(c[1]+6)*cell,paint);
            paint.setColor(INK); cv.drawRect((c[0]+2)*cell,(c[1]+2)*cell,(c[0]+5)*cell,(c[1]+5)*cell,paint);
        }
        paint.setColor(Color.argb(225,255,255,255));
        cv.drawRect(size*0.24f,size*0.42f,size*0.76f,size*0.58f,paint);
        paint.setColor(RED); paint.setTextAlign(Paint.Align.CENTER);
        paint.setTypeface(Typeface.DEFAULT_BOLD); paint.setTextSize(64f);
        cv.drawText("SAMPLE",size/2f,size*0.535f,paint);
        return bmp;
    }
    void toast(String m){ Toast.makeText(this,m,Toast.LENGTH_LONG).show(); }
    GradientDrawable bg(int color,int r,int stroke,int sw){
        GradientDrawable d=new GradientDrawable(); d.setColor(color); d.setCornerRadius(dp(r));
        if(sw>0) d.setStroke(dp(sw),stroke); return d;
    }
    GradientDrawable grad(int c1,int c2,int r){
        GradientDrawable d=new GradientDrawable(GradientDrawable.Orientation.TL_BR,
            new int[]{c1,c2}); d.setCornerRadius(dp(r)); return d;
    }
    RippleDrawable ripple(android.graphics.drawable.Drawable content,int rippleColor){
        return new RippleDrawable(ColorStateList.valueOf(rippleColor),content,null);
    }
    void pressFx(final View v){ /* subtle: ripple only, no scale pop */ }
    void animateIn(View v,long delay){ v.setAlpha(1f); v.setTranslationY(0f); } // no staggered pop-in
    void bounce(View v){ if(v!=null){ v.setScaleX(1f); v.setScaleY(1f); } } // no bounce
    void setScreen(View root){
        root.setAlpha(0f);
        setContentView(root);
        root.animate().alpha(1f).setDuration(180)
            .setInterpolator(new DecelerateInterpolator()).start();
    }
    void glassify(LinearLayout form){
        form.setBackground(bg(Color.argb(238,255,250,240),28,Color.argb(160,253,186,116),1));
        form.setElevation(dp(18)); form.setClipToPadding(false); form.setClipChildren(false);
    }
    AlertDialog showAnimated(AlertDialog.Builder b){
        AlertDialog d=b.show();
        if(d.getWindow()!=null){
            android.view.Window w=d.getWindow();
            w.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(Color.TRANSPARENT));
            w.setDimAmount(0.45f);
            View decor=w.getDecorView();
            decor.setAlpha(0f); decor.setTranslationY(dp(8));
            decor.animate().alpha(1f).translationY(0f).setDuration(180)
                .setInterpolator(new DecelerateInterpolator()).start();
        }
        return d;
    }
    AlertDialog showBottomSheet(AlertDialog.Builder b){
        AlertDialog d=b.show();
        if(d.getWindow()!=null){
            android.view.Window w=d.getWindow();
            w.setGravity(Gravity.BOTTOM);
            w.setLayout(ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.WRAP_CONTENT);
            w.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(Color.TRANSPARENT)); w.setDimAmount(0.45f);
            View decor=w.getDecorView();
            decor.setTranslationY(dp(40)); decor.setAlpha(0f);
            decor.animate().translationY(0f).alpha(1f).setDuration(200)
                .setInterpolator(new DecelerateInterpolator()).start();
        }
        return d;
    }
    String catEmoji(String cat){
        return "Silog Meals".equals(cat)?"\uD83C\uDF73":
            "Solo Meals".equals(cat)?"\uD83C\uDF5C":
            "Sides".equals(cat)?"\uD83E\uDD5F":
            "Add-ons".equals(cat)?"\uD83C\uDF5A":
            "Drinks".equals(cat)?"\uD83E\uDD64":"\uD83C\uDF67";
    }
    void updateStaffBadge(){
        if(staffBadge==null) return;
        boolean show=accessToken!=null&&pendingCount>0;
        staffBadge.setVisibility(show?View.VISIBLE:View.GONE);
        if(show) staffBadge.setText(pendingCount>99?"99+":String.valueOf(pendingCount));
        boolean unseen=false;
        for(String id:pendingIds) if(!seenPendingIds.contains(id)){ unseen=true; break; }
        if(show&&unseen&&!"admin".equals(screen)) startBadgePulse(); else stopBadgePulse();
    }
    void startBadgePulse(){
        if(staffBadge==null||badgePulse!=null) return;
        final TextView b=staffBadge;
        badgePulse=ValueAnimator.ofFloat(1f,1.18f);
        badgePulse.setDuration(800); badgePulse.setRepeatMode(ValueAnimator.REVERSE);
        badgePulse.setRepeatCount(ValueAnimator.INFINITE);
        badgePulse.addUpdateListener(a->{ float v=(Float)a.getAnimatedValue();
            b.setScaleX(v); b.setScaleY(v); });
        badgePulse.start();
    }
    void stopBadgePulse(){
        if(badgePulse!=null){ badgePulse.cancel(); badgePulse=null; }
        if(staffBadge!=null){ staffBadge.setScaleX(1f); staffBadge.setScaleY(1f); }
    }
    void markPendingSeen(){ seenPendingIds.addAll(pendingIds); updateStaffBadge(); }
    void setPendingIds(java.util.Collection<String> ids){
        pendingIds.clear(); if(ids!=null) pendingIds.addAll(ids);
        pendingCount=pendingIds.size();
        if("admin".equals(screen)) seenPendingIds.addAll(pendingIds);
        updateStaffBadge();
    }
    void setPendingCount(int n){ pendingCount=Math.max(n,0); updateStaffBadge(); }
    /* Lightweight Pending-count fetch for the Staff badge. Signed-out: no
       badge. Errors are ignored here; admin load handles session expiry. */
    void fetchPendingCount(){
        if(accessToken==null){ setPendingCount(0); return; }
        api("GET","/rest/v1/botsilog_orders?select=id&status=eq.Pending",null,true,new Cb(){
            public void ok(String body){
                java.util.List<String> ids=new ArrayList<>();
                for(JSONObject o:toList(body)) ids.add(o.optString("id"));
                setPendingIds(ids);
            }
            public void err(String m){ /* keep last known count */ }
        });
    }
    LinearLayout bottomNav(){
        LinearLayout nav=row();
        nav.setClipToPadding(false); nav.setClipChildren(false);
        nav.setBackgroundColor(Color.WHITE); nav.setElevation(dp(16));
        nav.setPadding(dp(8),dp(6),dp(8),dp(8));
        String[][] tabs={{"Home","\u2302"},{"Menu","\u2630"},{"Track","\u25CE"},{"Staff","\u2605"}};
        for(String[] t:tabs){
            boolean active=t[0].equals(navTab);
            LinearLayout item=col(); item.setGravity(Gravity.CENTER_HORIZONTAL);
            item.setClipToPadding(false); item.setClipChildren(false);
            item.setContentDescription(t[0]);
            item.setMinimumHeight(dp(52));
            TextView icon=tv(t[1],20,true,active?ORANGE:GRAY);
            icon.setGravity(Gravity.CENTER);
            icon.setIncludeFontPadding(false);
            // FIXED icon bounds on every tab, active or not: the active pill
            // is just a background inside the same 56x30dp box, so nothing
            // (icon, star, badge) ever shifts when switching screens.
            icon.setPadding(0,0,0,0);
            icon.setBackground(active
                ? bg(Color.parseColor("#FFEDD5"),16,Color.parseColor("#FFEDD5"),0)
                : bg(Color.TRANSPARENT,16,Color.TRANSPARENT,0));
            FrameLayout wrap=new FrameLayout(this);
            wrap.setClipToPadding(false); wrap.setClipChildren(false);
            wrap.addView(icon,new FrameLayout.LayoutParams(dp(56),dp(30),Gravity.CENTER));
            if("Staff".equals(t[0])){
                // Red Pending-count badge overlaying the star itself.
                stopBadgePulse();
                staffBadge=tv("",10,true,Color.WHITE);
                staffBadge.setGravity(Gravity.CENTER); staffBadge.setSingleLine(true);
                staffBadge.setIncludeFontPadding(false);
                staffBadge.setMinWidth(dp(18)); staffBadge.setMinimumHeight(dp(18));
                staffBadge.setPadding(dp(4),dp(1),dp(4),dp(1));
                staffBadge.setBackground(bg(Color.parseColor("#DC2626"),9,Color.WHITE,1));
                staffBadge.setElevation(dp(4));
                FrameLayout.LayoutParams blp=new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,dp(18),Gravity.TOP|Gravity.START);
                // One FIXED offset overlaying the star's left-top. The icon
                // box is identical active/inactive, so the badge pixel
                // position is the same on Home/Menu/Track/Staff.
                blp.setMargins(dp(9),-dp(5),0,0);
                wrap.addView(staffBadge,blp);
                item.addView(wrap,new LinearLayout.LayoutParams(dp(56),dp(30)));
                updateStaffBadge();
            }else item.addView(wrap,new LinearLayout.LayoutParams(dp(56),dp(30)));
            String label=t[0];
            if("Menu".equals(label)&&cartCount()>0) label="Menu ("+cartCount()+")";
            TextView lab=tv(label,12,true,active?ORANGE:GRAY);
            lab.setGravity(Gravity.CENTER); item.addView(lab);
            item.setLayoutParams(new LinearLayout.LayoutParams(0,ViewGroup.LayoutParams.WRAP_CONTENT,1f));
            item.setBackground(ripple(bg(Color.TRANSPARENT,18,Color.TRANSPARENT,0),Color.argb(45,234,88,12)));
            pressFx(item);
            if(active) animateIn(item,60);
            item.setOnClickListener(v->{
                bounce(item);
                if("Home".equals(t[0])) showShop(true);
                else if("Menu".equals(t[0])) showShop(false);
                else if("Track".equals(t[0])) showTrack();
                else showStaff();
            });
            nav.addView(item);
        }
        return nav;
    }
    TextView tv(String t,float sp,boolean bold,int color){
        TextView v=new TextView(this); v.setText(t); v.setTextSize(sp); v.setTextColor(color);
        if(bold) v.setTypeface(Typeface.DEFAULT_BOLD); return v;
    }
    Button btn(String t,int bgColor,int fg){
        Button b=new Button(this); b.setText(t); b.setTextColor(fg); b.setTextSize(14);
        b.setTypeface(Typeface.DEFAULT_BOLD); b.setAllCaps(false);
        android.graphics.drawable.Drawable base =
            bgColor==ORANGE ? grad(AMBER,ORANGE,22) :
            bgColor==GREEN ? grad(Color.parseColor("#22C55E"),GREEN,22) :
            bgColor==INK ? grad(Color.parseColor("#7C2D12"),INK,22) :
            bg(bgColor,22,Color.parseColor("#FED7AA"),1);
        b.setBackground(ripple(base,Color.argb(70,255,255,255)));
        b.setPadding(dp(16),dp(8),dp(16),dp(8));
        b.setElevation(dp(3)); b.setStateListAnimator(null);
        pressFx(b);
        return b;
    }
    EditText input(String hint,int type){
        EditText e=new EditText(this); e.setHint(hint); e.setTextSize(16); e.setTextColor(INK);
        e.setBackground(bg(GLASS,20,Color.parseColor("#FDBA74"),1)); e.setElevation(dp(3)); e.setHintTextColor(GRAY);
        e.setPadding(dp(14),dp(12),dp(14),dp(12)); e.setInputType(type);
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0,dp(4),0,dp(10)); e.setLayoutParams(lp); return e;
    }
    LinearLayout col(){ LinearLayout l=new LinearLayout(this); l.setOrientation(LinearLayout.VERTICAL); return l; }
    LinearLayout row(){ LinearLayout l=new LinearLayout(this); l.setOrientation(LinearLayout.HORIZONTAL);
        l.setGravity(Gravity.CENTER_VERTICAL); return l; }
    ScrollView scroll(View c){ ScrollView s=new ScrollView(this); s.setBackgroundColor(CREAM);
        s.setFillViewport(true); s.setSmoothScrollingEnabled(true);
        s.setOverScrollMode(View.OVER_SCROLL_NEVER);
        s.setVerticalScrollBarEnabled(false); s.addView(c); return s; }
    LinearLayout.LayoutParams mw(int top,int bottom){
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0,dp(top),0,dp(bottom)); return lp;
    }
    int cartCount(){ int n=0; for(CartItem c:cart.values()) n+=c.qty; return n; }
    long cartTotal(){ long n=0; for(CartItem c:cart.values()) n+=c.product.optLong("price_cents")*c.qty; return n; }
    List<String> choicesFor(JSONObject p){
        List<String> out=new ArrayList<>(); String d=p.optString("description","");
        Matcher m=Pattern.compile("Flavors:\\s*([^•]+)").matcher(d);
        if(m.find()){ for(String x:m.group(1).split(",")) if(!x.trim().isEmpty()) out.add(x.trim()); }
        else if(d.contains("Mild / Spicy")){ out.add("Mild"); out.add("Spicy"); }
        else if(d.contains("Marinated / Breaded")){ out.add("Marinated"); out.add("Breaded"); }
        return out;
    }
    boolean isNew(JSONObject p){ return Pattern.compile("(^|•\\s*)NEW\\b").matcher(p.optString("description","")).find(); }
    // Display description without NEW!/Flavors markers (v5.3: "NEW!"
    // leaked because \\b does not match after '!'). Flavor selector
    // still comes from choicesFor().
    String cleanDescription(String d){
        String out=d==null?"":d;
        boolean hasFlavors=out.contains("Flavors:");
        out=out.replaceAll("\\s*•\\s*Flavors:[^•]*","").replaceAll("^\\s*Flavors:[^•]*•?\\s*","");
        out=out.replaceAll("\\s*•\\s*NEW!?(?=\\s*(?:•|$))","")
               .replaceAll("^\\s*NEW!?(?=\\s*(?:•|$))\\s*•?\\s*","");
        if(hasFlavors) out=out.replaceAll("\\s*•\\s*Choices:[^•]*","")
                              .replaceAll("^\\s*Choices:[^•]*•?\\s*","");
        return out.replaceAll("\\s*•\\s*$","").replaceAll("^\\s*•\\s*","")
                  .replaceAll("\\s{2,}"," ").trim();
    }

    interface Cb{ void ok(String body); void err(String msg); }
    void api(String method,String path,JSONObject body,boolean auth,Cb cb){
        io.execute(()->{
            HttpURLConnection c=null;
            try{
                c=(HttpURLConnection)new URL(SUPABASE_URL+path).openConnection();
                c.setRequestMethod(method); c.setConnectTimeout(15000); c.setReadTimeout(20000);
                c.setRequestProperty("apikey",ANON_KEY);
                c.setRequestProperty("Content-Type","application/json");
                c.setRequestProperty("Authorization","Bearer "+(auth&&accessToken!=null?accessToken:ANON_KEY));
                if("POST".equals(method)||"PATCH".equals(method)){
                    c.setRequestProperty("Prefer","return=minimal"); c.setDoOutput(true);
                    try(OutputStream os=c.getOutputStream()){
                        os.write((body==null?"{}":body.toString()).getBytes(StandardCharsets.UTF_8)); }
                }
                int code=c.getResponseCode();
                String text=readAll(code>=200&&code<300?c.getInputStream():c.getErrorStream());
                if(code>=200&&code<300) ui.post(()->cb.ok(text));
                else{
                    String msg="Request failed ("+code+")";
                    try{ JSONObject e=new JSONObject(text);
                        msg=e.optString("message",e.optString("msg",
                            e.optString("error_description",e.optString("error",msg))));
                    }catch(Exception ignored){}
                    final String m=msg; ui.post(()->cb.err(m));
                }
            }catch(Exception e){
                ui.post(()->cb.err("Walay internet / connection problem. Check imong data or Wi-Fi, dayon sulayi balik."));
            }finally{ if(c!=null) c.disconnect(); }
        });
    }
    String readAll(InputStream in) throws Exception{
        if(in==null) return ""; StringBuilder sb=new StringBuilder();
        try(BufferedReader r=new BufferedReader(new InputStreamReader(in,StandardCharsets.UTF_8))){
            String l; while((l=r.readLine())!=null) sb.append(l); }
        return sb.toString();
    }
    List<JSONObject> toList(String json){
        List<JSONObject> out=new ArrayList<>();
        try{ JSONArray a=new JSONArray(json);
            for(int i=0;i<a.length();i++) if(a.optJSONObject(i)!=null) out.add(a.optJSONObject(i));
        }catch(Exception ignored){}
        return out;
    }

    /* -------------------------------------------------------------- shop */
    void loadProducts(){
        api("GET","/rest/v1/botsilog_products?select=*&active=eq.true&order=sort_order.asc,name.asc",null,false,new Cb(){
            public void ok(String body){
                products=new ArrayList<>();
                for(JSONObject p:toList(body)) if(!"More".equals(p.optString("category"))) products.add(p);
                live=true; if("shop".equals(screen)) renderMenu();
            }
            public void err(String m){ live=false; if("shop".equals(screen)) renderMenu(); toast(m); }
        });
    }
    LinearLayout topbar(){
        LinearLayout bar=row(); bar.setPadding(dp(12),dp(10),dp(12),dp(10));
        bar.setBackgroundColor(GLASS); bar.setElevation(dp(6));
        ImageView logo=new ImageView(this);
        logo.setImageResource(R.drawable.botsilog_logo);
        logo.setLayoutParams(new LinearLayout.LayoutParams(dp(38),dp(38)));
        logo.setBackground(bg(Color.WHITE,19,Color.parseColor("#FED7AA"),1));
        logo.setElevation(dp(3)); logo.setClipToOutline(true);
        bar.addView(logo);
        TextView name=tv(" Botsilog",18,true,INK);
        name.setLayoutParams(new LinearLayout.LayoutParams(0,ViewGroup.LayoutParams.WRAP_CONTENT,1f));
        bar.addView(name);
        cartBtn=tv(" 🛒 "+cartCount()+" ",15,true,Color.WHITE);
        cartBtn.setBackground(ripple(grad(Color.parseColor("#7C2D12"),INK,22),Color.argb(80,255,255,255))); cartBtn.setPadding(dp(12),dp(9),dp(12),dp(9)); cartBtn.setElevation(dp(4)); pressFx(cartBtn);
        cartBtn.setOnClickListener(v->showCart()); bar.addView(cartBtn);
        return bar;
    }
    void refreshCartBtn(){ if(cartBtn!=null) cartBtn.setText(" 🛒 "+cartCount()+" "); }

    // Smoothly scroll the selected category chip to the horizontal center and keep it there.
    void centerChip(boolean smooth){
        if(chipScroll==null) return;
        final HorizontalScrollView hsv=chipScroll;
        final Button chip=chipBtns.get(category);
        if(chip==null) return;
        hsv.post(()->{
            if(chipScroll!=hsv) return; // screen rebuilt since; its own centerChip will run
            View strip=hsv.getChildAt(0);
            if(strip==null||hsv.getWidth()==0) return;
            int target=chip.getLeft()-(hsv.getWidth()-chip.getWidth())/2;
            int max=Math.max(0,strip.getWidth()-hsv.getWidth());
            target=Math.max(0,Math.min(target,max)); // edge chips clamp
            if(smooth) hsv.smoothScrollTo(target,0);
            else hsv.scrollTo(target,0);
        });
    }
    void showShop(){ showShop(homeMode); }
    void showShop(boolean home){
        homeMode=home; navTab=home?"Home":"Menu";
        screen="shop"; ui.removeCallbacks(pollRunnable);
        LinearLayout root=col(); root.setBackgroundColor(CREAM);
        root.addView(topbar());
        // sticky search + chips
        LinearLayout sticky=col();
        sticky.setBackgroundColor(CREAM); sticky.setElevation(dp(4));
        sticky.setPadding(dp(14),dp(8),dp(14),dp(6)); sticky.setClipToPadding(false); sticky.setClipChildren(false);
        EditText searchBox=input("Search silog, ramen, halo halo…",InputType.TYPE_CLASS_TEXT);
        searchBox.setText(search);
        searchBox.addTextChangedListener(new TextWatcher(){
            public void beforeTextChanged(CharSequence s,int a,int b,int c){}
            public void onTextChanged(CharSequence s,int a,int b,int c){ search=s.toString(); renderMenu(); }
            public void afterTextChanged(Editable s){}
        });
        sticky.addView(searchBox);
        HorizontalScrollView hsv=new HorizontalScrollView(this); hsv.setHorizontalScrollBarEnabled(false);
        hsv.setClipToPadding(false); hsv.setClipChildren(false); hsv.setPadding(0,dp(4),0,dp(4));
        hsv.setSmoothScrollingEnabled(true); hsv.setOverScrollMode(View.OVER_SCROLL_NEVER);
        chipScroll=hsv; chipBtns.clear();
        LinearLayout chips=row(); chips.setClipToPadding(false); chips.setClipChildren(false);
        chips.setPadding(dp(2),dp(4),dp(2),dp(6));
        for(String cat:CATEGORIES){
            boolean active=cat.equals(category);
            Button chip=btn(cat,active?ORANGE:Color.WHITE,active?Color.WHITE:INK);
            chip.setMinHeight(dp(42)); chip.setMinWidth(0); chip.setMinimumWidth(0);
            chip.setSingleLine(true); chip.setIncludeFontPadding(false);
            chip.setPadding(dp(16),dp(9),dp(16),dp(9));
            LinearLayout.LayoutParams clp=new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,ViewGroup.LayoutParams.WRAP_CONTENT);
            clp.setMargins(dp(3),dp(4),dp(3),dp(6)); chip.setLayoutParams(clp);
            chip.setOnClickListener(v->{
                category=cat;
                // update chip styles in place — no screen rebuild, scroll stays put
                for(java.util.Map.Entry<String,Button> e:chipBtns.entrySet()){
                    boolean on=e.getKey().equals(category);
                    Button b=e.getValue();
                    b.setTextColor(on?Color.WHITE:INK);
                    b.setBackground(ripple(on?grad(AMBER,ORANGE,22)
                        :bg(Color.WHITE,22,Color.parseColor("#FED7AA"),1),
                        Color.argb(70,255,255,255)));
                }
                renderMenu();
                centerChip(true);
            });
            chipBtns.put(cat,chip);
            chips.addView(chip);
        }
        hsv.addView(chips); sticky.addView(hsv);
        centerChip(false); // selected chip starts centered, never resets to start
        if(!home) root.addView(sticky);

        LinearLayout body=col(); body.setPadding(dp(14),dp(4),dp(14),dp(110));
        if(home){
            // greeting header
            int hour=java.util.Calendar.getInstance(TimeZone.getTimeZone("Asia/Manila"))
                .get(java.util.Calendar.HOUR_OF_DAY);
            String greet=hour<12?"Good morning":hour<18?"Good afternoon":"Good evening";
            TextView g1=tv(greet+"! 👋",24,true,INK); body.addView(g1,mw(6,0));
            TextView g2=tv("Unsay lami karon? Order na sa Botsilog.",15,false,GRAY);
            body.addView(g2,mw(2,12));
            animateIn(g1,0); animateIn(g2,70);
            // promo banner card
            LinearLayout promo=row();
            promo.setBackground(grad(AMBER,DEEP,26)); promo.setElevation(dp(10));
            promo.setPadding(dp(18),dp(18),dp(18),dp(18));
            LinearLayout promoText=col();
            promoText.setLayoutParams(new LinearLayout.LayoutParams(0,ViewGroup.LayoutParams.WRAP_CONTENT,1f));
            promoText.addView(tv("WE ARE OPEN!",21,true,Color.WHITE));
            promoText.addView(tv("4:00 PM – 12:00 MN · Dine-in, pickup & delivery around Albuera",14,false,Color.WHITE));
            TextView orderPill=tv("Order now ›",14,true,INK);
            orderPill.setBackground(bg(YELLOW,16,YELLOW,0));
            orderPill.setPadding(dp(14),dp(7),dp(14),dp(7)); orderPill.setElevation(dp(3));
            LinearLayout.LayoutParams opl=new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,ViewGroup.LayoutParams.WRAP_CONTENT);
            opl.setMargins(0,dp(10),0,0); orderPill.setLayoutParams(opl);
            promoText.addView(orderPill);
            promo.addView(promoText);
            ImageView plogo=new ImageView(this); plogo.setImageResource(R.drawable.botsilog_logo);
            plogo.setLayoutParams(new LinearLayout.LayoutParams(dp(92),dp(92)));
            plogo.setBackground(bg(Color.WHITE,46,Color.WHITE,0)); plogo.setClipToOutline(true);
            plogo.setElevation(dp(6));
            promo.addView(plogo);
            promo.setOnClickListener(v->showShop(false)); pressFx(promo);
            body.addView(promo,mw(0,16));
            animateIn(promo,120);
            // popular / NEW
            popularBox=col(); body.addView(popularBox);
            LinearLayout locCard=row(); locCard.setBackground(ripple(bg(Color.WHITE,22,Color.parseColor("#FED7AA"),1),Color.argb(45,234,88,12)));
            locCard.setElevation(dp(7)); locCard.setPadding(dp(16),dp(16),dp(16),dp(16));
            TextView pin=tv("📍",30,false,INK); locCard.addView(pin);
            LinearLayout locText=col(); locText.setLayoutParams(new LinearLayout.LayoutParams(0,ViewGroup.LayoutParams.WRAP_CONTENT,1f));
            locText.addView(tv("Botsilog location",17,true,INK));
            locText.addView(tv("313 San Roque St., Poblacion, Albuera, Leyte\nTap to open in Google Maps ›",14,false,GRAY));
            locCard.addView(locText);
            locCard.setOnClickListener(v->{ try{ startActivity(new android.content.Intent(android.content.Intent.ACTION_VIEW,android.net.Uri.parse("https://maps.app.goo.gl/jzwFerBVLjGinbEP8?g_st=ac"))); }catch(Exception e){ toast("Dili maabli ang Maps."); } });
            pressFx(locCard); body.addView(locCard,mw(14,0)); animateIn(locCard,300);
        } else {
            popularBox=null;
            TextView mh=tv("Menu",26,true,INK); body.addView(mh,mw(6,2));
            body.addView(tv("313 San Roque St., Albuera · Mon–Sun 4pm–12mn",13,false,GRAY),mw(0,10));
            animateIn(mh,0);
        }
        menuBox=home?null:col(); if(menuBox!=null) body.addView(menuBox);
        TextView foot=tv("Botsilog · silog silog mo diha!\n313 San Roque St., Poblacion, Albuera, Leyte · Delivery available",
                13,false,Color.WHITE);
        foot.setGravity(Gravity.CENTER); foot.setBackground(grad(ORANGE,DEEP,22)); foot.setElevation(dp(6));
        foot.setPadding(dp(14),dp(16),dp(14),dp(16));
        body.addView(foot,mw(18,0));

        ScrollView sc=scroll(body);
        sc.setLayoutParams(new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,0,1f));
        root.addView(sc);
        root.addView(bottomNav());

        FrameLayout frame=new FrameLayout(this);
        frame.addView(root);
        cartBar=row();
        cartBar.setBackground(ripple(grad(AMBER,ORANGE,26),Color.argb(80,255,255,255)));
        cartBar.setElevation(dp(12));
        cartBar.setPadding(dp(20),dp(14),dp(20),dp(14));
        cartBar.setMinimumHeight(dp(52));
        cartBarText=tv("",16,true,Color.WHITE);
        cartBarText.setLayoutParams(new LinearLayout.LayoutParams(0,ViewGroup.LayoutParams.WRAP_CONTENT,1f));
        autoFit(cartBarText,12,16);
        cartBar.addView(cartBarText);
        TextView viewCart=tv("View cart ›",15,true,Color.WHITE); viewCart.setSingleLine(true);
        cartBar.addView(viewCart);
        FrameLayout.LayoutParams blp=new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.WRAP_CONTENT,Gravity.BOTTOM);
        blp.setMargins(dp(16),0,dp(16),dp(84));
        cartBar.setLayoutParams(blp);
        cartBar.setOnClickListener(v->showCart());
        pressFx(cartBar);
        frame.addView(cartBar);
        cartBarShown=false;
        setScreen(frame);
        renderMenu();
        refreshCartBar(true);
    }
    void refreshCartBar(boolean instant){
        if(cartBar==null) return;
        int n=cartCount();
        if(n>0){
            cartBarText.setText("🛒 "+n+" item"+(n>1?"s":"")+" · "+peso(cartTotal()));
            cartBar.setVisibility(View.VISIBLE);
            if(!cartBarShown){
                cartBarShown=true;
                if(instant){ cartBar.setTranslationY(0f); cartBar.setAlpha(1f); }
                else{
                    cartBar.setTranslationY(0f); cartBar.setAlpha(0f);
                    cartBar.animate().alpha(1f).setDuration(180)
                        .setInterpolator(new DecelerateInterpolator()).start();
                }
            }else if(!instant) bounce(cartBar);
        }else{
            cartBarShown=false;
            cartBar.animate().alpha(0f).setDuration(150)
                .withEndAction(()->cartBar.setVisibility(View.GONE)).start();
        }
    }

    void renderPopular(){
        if(popularBox==null) return;
        popularBox.removeAllViews();
        if(products.isEmpty()) return;
        List<JSONObject> picks=new ArrayList<>();
        for(JSONObject p:products) if(isNew(p)&&p.optInt("stock")>0) picks.add(p);
        for(JSONObject p:products){
            if(picks.size()>=8) break;
            if(!picks.contains(p)&&p.optInt("stock")>0) picks.add(p);
        }
        if(picks.isEmpty()) return;
        popularBox.addView(tv("Popular & NEW ⭐",19,true,INK),mw(14,8));
        HorizontalScrollView hsv=new HorizontalScrollView(this);
        hsv.setHorizontalScrollBarEnabled(false);
        hsv.setClipChildren(false); hsv.setClipToPadding(false);
        LinearLayout strip=row(); strip.setClipChildren(false); strip.setClipToPadding(false);
        int i=0;
        for(JSONObject p:picks){
            LinearLayout card=col();
            card.setBackground(ripple(bg(Color.WHITE,20,Color.parseColor("#FED7AA"),1),
                Color.argb(45,234,88,12)));
            card.setElevation(dp(7)); card.setClipChildren(false); card.setClipToPadding(false);
            card.setPadding(dp(14),dp(14),dp(14),dp(14));
            card.setMinimumWidth(dp(168)); card.setMinimumHeight(dp(150));
            card.addView(productThumb(p,72,34));
            TextView nm=tv(p.optString("name"),NEW_NAME_TEXT_SP,true,INK);
            nm.setMaxLines(2); card.addView(nameWithNew(nm,isNew(p)),mw(0,2));
            card.addView(tv(p.optString("category"),12,false,GRAY));
            LinearLayout pr=row();
            TextView price=tv(peso(p.optLong("price_cents")),16,true,ORANGE);
            price.setLayoutParams(new LinearLayout.LayoutParams(0,ViewGroup.LayoutParams.WRAP_CONTENT,1f));
            autoFit(price,12,16);
            pr.addView(price);
            card.addView(pr,mw(8,0));
            LinearLayout.LayoutParams clp=new LinearLayout.LayoutParams(dp(168),ViewGroup.LayoutParams.WRAP_CONTENT);
            clp.setMargins(dp(4),dp(2),dp(4),dp(10)); card.setLayoutParams(clp);
            pressFx(card);
            card.setOnClickListener(v->openDetail(p));
            strip.addView(card);
            animateIn(card,220+(i++)*70L);
        }
        hsv.addView(strip);
        popularBox.addView(hsv);
    }
    void renderMenu(){
        renderPopular();
        if(menuBox==null) return;
        menuBox.removeAllViews();
        if(!live && products.isEmpty()){
            LinearLayout load=col(); load.setGravity(Gravity.CENTER_HORIZONTAL);
            ProgressBar spinner=new ProgressBar(this);
            spinner.setIndeterminateTintList(ColorStateList.valueOf(ORANGE));
            load.addView(spinner);
            load.addView(tv("Loading menu…",16,true,INK),mw(10,2));
            load.addView(tv("Kung dugay, check imong internet dayon tap Retry.",13,false,GRAY));
            menuBox.addView(load,mw(18,10));
            for(int i=0;i<3;i++){
                LinearLayout skel=col();
                skel.setBackground(bg(Color.WHITE,20,Color.parseColor("#FED7AA"),1));
                skel.setElevation(dp(4));
                skel.setPadding(dp(18),dp(18),dp(18),dp(18));
                skel.addView(tv("▬▬▬▬▬▬▬▬",14,true,Color.parseColor("#FDBA74")));
                skel.addView(tv("▬▬▬▬▬  ·  ·  ·  ₱▬▬▬",13,false,Color.parseColor("#FED7AA")),mw(10,0));
                menuBox.addView(skel,mw(0,12));
                animateIn(skel,i*110L);
            }
            Button retry=btn("Retry",ORANGE,Color.WHITE);
            retry.setOnClickListener(v->loadProducts()); menuBox.addView(retry,mw(4,0));
            return;
        }
        String q=search.trim().toLowerCase(Locale.US);
        boolean any=false;
        for(int ci=1;ci<CATEGORIES.length;ci++){
            String cat=CATEGORIES[ci];
            if(!"All".equals(category)&&!cat.equals(category)) continue;
            List<JSONObject> items=new ArrayList<>();
            for(JSONObject p:products){
                if(!cat.equals(p.optString("category"))) continue;
                if(!q.isEmpty()&&!(p.optString("name")+" "+p.optString("description")+" "+cat)
                        .toLowerCase(Locale.US).contains(q)) continue;
                items.add(p);
            }
            if(items.isEmpty()) continue;
            any=true;
            LinearLayout head=row();
            TextView ht=tv(catEmoji(cat)+"  "+cat,20,true,INK);
            ht.setLayoutParams(new LinearLayout.LayoutParams(0,ViewGroup.LayoutParams.WRAP_CONTENT,1f));
            head.addView(ht);
            head.addView(tv(items.size()+" items",12,true,GRAY));
            menuBox.addView(head,mw(20,4));
            if("Silog Meals".equals(cat))
                menuBox.addView(tv("Served with garlic rice & fried egg",13,false,GRAY),mw(0,8));
            animateIn(head,ci*70L);
            String lastGroup=null;
            int idx=0;
            for(JSONObject p:items){
                String[] g=groupInfo(p);
                String label=p.optString("name");
                if(g!=null){
                    if(!g[0].equals(lastGroup))
                        menuBox.addView(tv(g[0].toUpperCase(Locale.US),13,true,DEEP),mw(10,6));
                    label=g[1];
                }
                lastGroup=g==null?null:g[0];
                View card=menuRow(p,label,g!=null);
                menuBox.addView(card,mw(0,10));
                animateIn(card,Math.min(idx++,10)*55L);
            }
        }
        if(!any) menuBox.addView(tv("Walay nakit-an. Sulayi lain nga search.",15,false,GRAY),mw(16,0));
    }
    String[] groupInfo(JSONObject p){
        String n=p.optString("name");
        Matcher m=Pattern.compile("^Buldak Samyang \\+ Fried Egg \\+ Spam \\((.+)\\)$").matcher(n);
        if(m.find()) return new String[]{"Buldak Samyang + Fried Egg + Spam",m.group(1)};
        m=Pattern.compile("^Pancit Canton \\((.+)\\)$").matcher(n);
        if(m.find()) return new String[]{"Pancit Canton",m.group(1)};
        if(n.matches("^(Coke|Royal|Sprite) Mismo$")) return new String[]{"Soft Drinks",n};
        return null;
    }
    View menuRow(JSONObject p,String label,boolean variant){
        int stock=p.optInt("stock");
        LinearLayout card=row();
        card.setBackground(ripple(bg(Color.WHITE,20,Color.parseColor("#FED7AA"),1),
            Color.argb(45,234,88,12)));
        card.setElevation(dp(6));
        card.setPadding(dp(14),dp(12),dp(12),dp(12)); card.setClipChildren(false); card.setClipToPadding(false);
        card.setMinimumHeight(dp(76));
        if(variant){
            LinearLayout.LayoutParams vlp=new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.WRAP_CONTENT);
            vlp.setMargins(dp(18),0,0,dp(10)); card.setLayoutParams(vlp);
        }
        card.addView(productThumb(p,56,26));
        LinearLayout main=col();
        LinearLayout.LayoutParams mlp=new LinearLayout.LayoutParams(0,ViewGroup.LayoutParams.WRAP_CONTENT,1f);
        mlp.setMargins(dp(12),0,dp(8),0); main.setLayoutParams(mlp);
        TextView name=tv(label,NEW_NAME_TEXT_SP,true,INK);
        name.setMaxLines(3);
        main.setClipChildren(false); main.setClipToPadding(false);
        main.addView(nameWithNew(name,isNew(p)));
        List<String> ch=choicesFor(p);
        if(stock<=0) main.addView(tv("Sold out",12,true,RED));
        else if(stock<=5) main.addView(tv("Only "+stock+" left",12,true,ORANGE));
        else if(!ch.isEmpty()) main.addView(tv(String.join(" · ",ch),12,false,GRAY));
        TextView rowPrice=tv(peso(p.optLong("price_cents")),17,true,ORANGE);
        autoFit(rowPrice,13,17); main.addView(rowPrice,mw(4,0));
        card.addView(main);
        Button add=btn("+",stock<=0?GRAY:ORANGE,Color.WHITE);
        add.setTextSize(22);
        add.setContentDescription("Add "+label);
        LinearLayout.LayoutParams alp=new LinearLayout.LayoutParams(dp(48),dp(48));
        add.setLayoutParams(alp);
        add.setEnabled(stock>0);
        add.setOnClickListener(v->{ bounce(add); addToCart(p,1,"",""); });
        card.addView(add);
        pressFx(card);
        card.setOnClickListener(v->{ if(stock>0) openDetail(p); else toast("Sold out na ni."); });
        return card;
    }
    void addToCart(JSONObject p,int qty,String variant,String note){
        String key=p.optString("id")+"|"+variant+"|"+note;
        CartItem existing=cart.get(key);
        if(existing!=null) existing.qty+=qty;
        else cart.put(key,new CartItem(p,qty,variant,note));
        refreshCartBtn(); bounce(cartBtn); refreshCartBar(false);
        toast("Added: "+p.optString("name")+(variant.isEmpty()?"":" ("+variant+")")+" ×"+qty+" 🛒");
    }
    void openDetail(JSONObject p){
        LinearLayout form=col(); form.setPadding(dp(22),dp(10),dp(22),dp(18)); glassify(form);
        View handle=new View(this);
        handle.setBackground(bg(Color.parseColor("#FDBA74"),3,Color.parseColor("#FDBA74"),0));
        LinearLayout.LayoutParams hlp=new LinearLayout.LayoutParams(dp(48),dp(5));
        hlp.gravity=Gravity.CENTER_HORIZONTAL; hlp.setMargins(0,0,0,dp(14));
        handle.setLayoutParams(hlp); form.addView(handle);
        form.addView(tv(catEmoji(p.optString("category"))+"  "+p.optString("category"),13,true,ORANGE));
        if(!p.optString("image_url","").isEmpty()){
            View photo=productThumb(p,190,54);
            LinearLayout.LayoutParams plp=new LinearLayout.LayoutParams(dp(190),dp(190));
            plp.gravity=Gravity.CENTER_HORIZONTAL; plp.setMargins(0,dp(8),0,dp(8));
            photo.setLayoutParams(plp); form.addView(photo);
        }
        LinearLayout detailNameCol=col();
        detailNameCol.setClipChildren(false); detailNameCol.setClipToPadding(false);
        detailNameCol.addView(nameWithNew(tv(p.optString("name"),22,true,INK),isNew(p)));
        form.addView(detailNameCol);
        String desc=cleanDescription(p.optString("description"));
        if(!desc.isEmpty()) form.addView(tv(desc,14,false,GRAY));
        form.addView(tv(peso(p.optLong("price_cents"))+" · Stock "+p.optInt("stock"),15,true,ORANGE));
        List<String> choices=choicesFor(p);
        Spinner choiceSpinner=null;
        if(!choices.isEmpty()){
            form.addView(tv("Flavor / choice",14,true,INK));
            choiceSpinner=new Spinner(this);
            choiceSpinner.setAdapter(new ArrayAdapter<>(this,android.R.layout.simple_spinner_dropdown_item,choices));
            form.addView(choiceSpinner,mw(4,10));
        }
        final int[] qty={1};
        LinearLayout qtyRow=row();
        qtyRow.addView(tv("Quantity  ",15,true,INK));
        Button minus=btn("−",Color.WHITE,INK);
        TextView qtyTv=tv(" 1 ",17,true,INK);
        Button plus=btn("+",ORANGE,Color.WHITE);
        minus.setOnClickListener(v->{ qty[0]=Math.max(1,qty[0]-1); qtyTv.setText(" "+qty[0]+" "); });
        plus.setOnClickListener(v->{ qty[0]=Math.min(Math.max(p.optInt("stock"),1),qty[0]+1);
            qtyTv.setText(" "+qty[0]+" "); });
        qtyRow.addView(minus); qtyRow.addView(qtyTv); qtyRow.addView(plus);
        form.addView(qtyRow,mw(6,6));
        EditText note=input("Note (optional)",InputType.TYPE_CLASS_TEXT);
        form.addView(note);
        final Spinner cs=choiceSpinner;
        Button addBtn=btn("Add to order · "+peso(p.optLong("price_cents")),ORANGE,Color.WHITE);
        addBtn.setTextSize(17); addBtn.setMinHeight(dp(54));
        form.addView(addBtn,mw(10,4));
        AlertDialog sheet=showBottomSheet(new AlertDialog.Builder(this).setView(form)
            .setNegativeButton("Cancel",null));
        addBtn.setOnClickListener(v->{ addToCart(p,qty[0],
            cs==null?"":String.valueOf(cs.getSelectedItem()),note.getText().toString().trim());
            sheet.dismiss(); });
    }

    /* ------------------------------------------------- cart / checkout */
    LinearLayout screenRoot(String title){
        if(title.startsWith("Track")) navTab="Track";
        else if(title.startsWith("Staff")) navTab="Staff";
        else navTab="Menu";
        LinearLayout root=col(); root.setBackgroundColor(CREAM);
        root.addView(topbar());
        LinearLayout body=col(); body.setPadding(dp(16),dp(10),dp(16),dp(24));
        TextView heading=tv(title,28,true,INK);
        body.addView(heading);
        View accent=new View(this);
        accent.setBackground(grad(AMBER,ORANGE,3));
        LinearLayout.LayoutParams alp2=new LinearLayout.LayoutParams(dp(64),dp(5));
        alp2.setMargins(0,dp(6),0,dp(10)); accent.setLayoutParams(alp2);
        body.addView(accent);
        animateIn(heading,0); animateIn(accent,70);
        ScrollView sc=scroll(body);
        sc.setLayoutParams(new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,0,1f));
        root.addView(sc);
        root.addView(bottomNav());
        cartBar=null; cartBarShown=false;
        setScreen(root);
        return body;
    }
    void showCart(){
        screen="cart";
        LinearLayout body=screenRoot("Your order 🛒");
        if(cart.isEmpty()){
            body.addView(tv("Walay sulod imong cart. Pilia sa menu una.",15,false,GRAY));
            Button back=btn("Back to menu",ORANGE,Color.WHITE);
            back.setOnClickListener(v->showShop()); body.addView(back,mw(14,0));
            return;
        }
        for(Map.Entry<String,CartItem> e:new ArrayList<>(cart.entrySet())){
            CartItem c=e.getValue();
            LinearLayout card=col();
            card.setBackground(bg(GLASS,20,Color.parseColor("#FDBA74"),1)); card.setElevation(dp(6));
            card.setPadding(dp(14),dp(12),dp(14),dp(12));
            card.addView(tv(c.product.optString("name")+
                (c.variant.isEmpty()?"":" — "+c.variant),16,true,INK));
            if(!c.note.isEmpty()) card.addView(tv("Note: "+c.note,13,false,GRAY));
            LinearLayout r=row();
            Button minus=btn("−",Color.WHITE,INK);
            TextView q=tv(" "+c.qty+" ",16,true,INK);
            Button plus=btn("+",ORANGE,Color.WHITE);
            TextView spacer=tv("",16,false,INK);
            spacer.setLayoutParams(new LinearLayout.LayoutParams(0,ViewGroup.LayoutParams.WRAP_CONTENT,1f));
            Button remove=btn("Remove",Color.WHITE,RED);
            minus.setOnClickListener(v->{ c.qty--; if(c.qty<=0) cart.remove(e.getKey()); showCart(); });
            plus.setOnClickListener(v->{ c.qty++; showCart(); });
            remove.setOnClickListener(v->{ cart.remove(e.getKey()); showCart(); });
            r.addView(minus); r.addView(q); r.addView(plus); r.addView(spacer); r.addView(remove);
            card.addView(r);
            LinearLayout priceRow=row();
            priceRow.addView(tv(peso(c.product.optLong("price_cents"))+" each",13,false,GRAY));
            TextView line=tv(peso(c.product.optLong("price_cents")*c.qty),18,true,ORANGE);
            line.setLayoutParams(new LinearLayout.LayoutParams(0,ViewGroup.LayoutParams.WRAP_CONTENT,1f));
            line.setGravity(Gravity.END); autoFit(line,13,18);
            priceRow.addView(line); card.addView(priceRow,mw(8,0));
            body.addView(card,mw(8,0));
        }
        TextView cartTotalView=tv("Total: "+peso(cartTotal()),20,true,INK);
        autoFit(cartTotalView,15,20); body.addView(cartTotalView,mw(16,4));
        body.addView(tv("Cash: tawagan ka sa Botsilog for confirmation. GCash/Bank: bayad una bag-o place order.",13,false,GRAY));
        Button checkout=btn("Checkout",ORANGE,Color.WHITE);
        checkout.setOnClickListener(v->showCheckout()); body.addView(checkout,mw(14,8));
        Button back=btn("Add more / back to menu",Color.WHITE,INK);
        back.setOnClickListener(v->showShop()); body.addView(back);
    }
    void showCheckout(){
        screen="checkout";
        LinearLayout body=screenRoot("Checkout");
        EditText name=input("Imong ngalan *",InputType.TYPE_CLASS_TEXT); body.addView(name);
        EditText phone=input("Mobile number *",InputType.TYPE_CLASS_PHONE); body.addView(phone);
        body.addView(tv("Pickup or delivery?",15,true,INK));
        RadioGroup fulfill=new RadioGroup(this); fulfill.setOrientation(RadioGroup.HORIZONTAL);
        RadioButton pickup=new RadioButton(this); pickup.setText("Pickup"); pickup.setChecked(true);
        RadioButton delivery=new RadioButton(this); delivery.setText("Delivery");
        fulfill.addView(pickup); fulfill.addView(delivery); body.addView(fulfill,mw(4,8));
        EditText address=input("Delivery address *",InputType.TYPE_CLASS_TEXT);
        address.setVisibility(View.GONE); body.addView(address);
        fulfill.setOnCheckedChangeListener((group,checkedId)->{
            boolean del=checkedId==delivery.getId();
            if(del){
                address.setVisibility(View.VISIBLE);
                address.setAlpha(0f); address.setTranslationY(-dp(6));
                address.animate().alpha(1f).translationY(0f).setDuration(200)
                    .setInterpolator(new DecelerateInterpolator()).start();
                address.requestFocus();
            }else{
                address.animate().alpha(0f).translationY(-dp(10)).setDuration(180)
                    .withEndAction(()->address.setVisibility(View.GONE)).start();
            }
        });
        body.addView(tv("Payment method",15,true,INK));
        Spinner payment=new Spinner(this);
        payment.setAdapter(new ArrayAdapter<>(this,android.R.layout.simple_spinner_dropdown_item,
            new String[]{"Cash","GCash","Bank"}));
        body.addView(payment,mw(4,6));
        TextView payInfo=tv("",14,false,INK);
        payInfo.setBackground(bg(Color.parseColor("#FFEDD5"),16,Color.parseColor("#FDBA74"),1));
        payInfo.setPadding(dp(14),dp(12),dp(14),dp(12));
        body.addView(payInfo,mw(0,8));
        EditText payRef=input("Payment reference number *",InputType.TYPE_CLASS_TEXT);
        body.addView(payRef);
        EditText note=input("Note (optional)",InputType.TYPE_CLASS_TEXT); body.addView(note);
        TextView err=tv("",14,true,RED); body.addView(err);
        TextView totalView=tv("Total: "+peso(cartTotal()),19,true,INK);
        autoFit(totalView,14,19); body.addView(totalView,mw(6,8));
        Button place=btn("Place order",ORANGE,Color.WHITE);

        final boolean[] paymentReady={false};
        Runnable refreshPaymentUi=()->{
            String pay=String.valueOf(payment.getSelectedItem()).toLowerCase(Locale.US);
            boolean online=!pay.equals("cash");
            payRef.setVisibility(online?View.VISIBLE:View.GONE);
            if(pay.equals("cash")){
                payInfo.setText("💵 Cash on pickup/delivery.\nProceed lang sa Place order — tawagan ka sa Botsilog for confirmation.");
                place.setEnabled(true); place.setAlpha(1f);
            }else if(pay.equals("gcash")){
                payInfo.setText("📱 GCash — bayad una bag-o place order.\nSAMPLE pa ni, dili pa tinuod nga QR/number.\nGCash number: "+GCASH_NUMBER+"\nAccount name: "+GCASH_NAME+"\nAmount: "+peso(cartTotal()));
                boolean ok=paymentReady[0]&&payRef.getText().toString().trim().length()>=4;
                place.setEnabled(ok); place.setAlpha(ok?1f:0.45f);
            }else{
                payInfo.setText("🏦 Bank — bayad una bag-o place order.\nSAMPLE pa ni, dili pa tinuod nga QR/account.\nBank: "+BANK_NAME+"\nAccount number: "+BANK_ACCOUNT_NUMBER+"\nAccount name: "+BANK_ACCOUNT_NAME+"\nAmount: "+peso(cartTotal()));
                boolean ok=paymentReady[0]&&payRef.getText().toString().trim().length()>=4;
                place.setEnabled(ok); place.setAlpha(ok?1f:0.45f);
            }
        };
        final Runnable[] sheetRef2=new Runnable[1];
        payInfo.setOnClickListener(v->{ if(sheetRef2[0]!=null) sheetRef2[0].run(); });
        Runnable openPaymentSheet=()->{
            String pay=String.valueOf(payment.getSelectedItem()).toLowerCase(Locale.US);
            if(pay.equals("cash")) return;
            LinearLayout form=col(); form.setPadding(dp(22),dp(12),dp(22),dp(18)); glassify(form);
            View handle=new View(this);
            handle.setBackground(bg(Color.parseColor("#FDBA74"),3,Color.parseColor("#FDBA74"),0));
            LinearLayout.LayoutParams hlp=new LinearLayout.LayoutParams(dp(48),dp(5));
            hlp.gravity=Gravity.CENTER_HORIZONTAL; hlp.setMargins(0,0,0,dp(14));
            handle.setLayoutParams(hlp); form.addView(handle);
            form.addView(tv(pay.equals("gcash")?"📱 GCash payment":"🏦 Bank payment",22,true,INK));
            TextView sample=tv("SAMPLE QR — dili pa tinuod, ayaw bayari",14,true,RED);
            sample.setGravity(Gravity.CENTER); form.addView(sample,mw(6,8));
            ImageView qr=new ImageView(this);
            qr.setImageBitmap(sampleQrBitmap());
            qr.setContentDescription("Sample QR placeholder, not a real payment QR");
            LinearLayout.LayoutParams qlp=new LinearLayout.LayoutParams(dp(220),dp(220));
            qlp.gravity=Gravity.CENTER_HORIZONTAL; qr.setLayoutParams(qlp);
            qr.setBackground(bg(Color.WHITE,18,Color.parseColor("#FDBA74"),1));
            qr.setPadding(dp(10),dp(10),dp(10),dp(10)); qr.setElevation(dp(6));
            form.addView(qr);
            String details=pay.equals("gcash")
                ? "GCash number: "+GCASH_NUMBER+"\nAccount name: "+GCASH_NAME
                : "Bank: "+BANK_NAME+"\nAccount number: "+BANK_ACCOUNT_NUMBER+"\nAccount name: "+BANK_ACCOUNT_NAME;
            TextView det=tv(details+"\nAmount to pay: "+peso(cartTotal()),16,true,INK);
            det.setGravity(Gravity.CENTER); form.addView(det,mw(12,8));
            form.addView(tv("Human bayad, isulod ang reference number:",14,false,GRAY));
            EditText sheetRef=input("Reference number *",InputType.TYPE_CLASS_TEXT);
            sheetRef.setText(payRef.getText().toString());
            form.addView(sheetRef);
            TextView sheetErr=tv("",14,true,RED); form.addView(sheetErr);
            Button confirm=btn("Done payment!",GREEN,Color.WHITE);
            form.addView(confirm,mw(8,4));
            ScrollView sheetScroll=scroll(form); sheetScroll.setBackgroundColor(Color.TRANSPARENT);
            AlertDialog dialog=showBottomSheet(new AlertDialog.Builder(this).setView(sheetScroll));
            confirm.setOnClickListener(v->{
                String ref=sheetRef.getText().toString().trim();
                if(ref.length()<4){ sheetErr.setText("Palihug isulod ang reference number."); return; }
                payRef.setText(ref); paymentReady[0]=true;
                err.setText(""); refreshPaymentUi.run(); dialog.dismiss();
                toast("Payment reference saved ✅ Pwede na mo-place order.");
            });
        };
        sheetRef2[0]=openPaymentSheet;
        payRef.addTextChangedListener(new TextWatcher(){
            public void beforeTextChanged(CharSequence s,int a,int b,int c){}
            public void onTextChanged(CharSequence s,int a,int b,int c){ refreshPaymentUi.run(); }
            public void afterTextChanged(Editable s){}
        });
        final boolean[] firstSelect={true};
        payment.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener(){
            public void onItemSelected(AdapterView<?> parent,View view,int pos,long id){
                paymentReady[0]=false;
                refreshPaymentUi.run();
                if(firstSelect[0]){ firstSelect[0]=false; return; }
                if(pos>0) ui.postDelayed(openPaymentSheet,250);
            }
            public void onNothingSelected(AdapterView<?> parent){}
        });
        refreshPaymentUi.run();

        place.setOnClickListener(v->{
            String n=name.getText().toString().trim(), ph=phone.getText().toString().trim();
            boolean isDelivery=delivery.isChecked();
            String addr=address.getText().toString().trim();
            if(cart.isEmpty()){ err.setText("Your cart is empty."); return; }
            if(n.isEmpty()){ err.setText("Palihug isulod imong ngalan."); return; }
            if(ph.replaceAll("\\D","").length()<7){ err.setText("Palihug isulod sakto nga mobile number."); return; }
            if(isDelivery&&addr.length()<5){ err.setText("Palihug isulod imong delivery address."); return; }
            if(!live){ err.setText("Offline pa. Check internet dayon sulayi balik."); return; }
            String pay=String.valueOf(payment.getSelectedItem()).toLowerCase(Locale.US);
            String ref=payRef.getText().toString().trim();
            if(!pay.equals("cash")&&(ref.length()<4||!paymentReady[0])){
                err.setText("Bayad una via "+pay.toUpperCase(Locale.US)+", isulod ang reference, ug pindota ang Done payment!");
                openPaymentSheet.run(); return;
            }
            StringBuilder noteAll=new StringBuilder(note.getText().toString().trim());
            if(pay.equals("cash")){
                if(noteAll.length()>0) noteAll.append(" · ");
                noteAll.append("Cash — tawagi customer for confirmation");
            }else{
                if(noteAll.length()>0) noteAll.append(" · ");
                noteAll.append(pay.toUpperCase(Locale.US)).append(" paid (SAMPLE flow) ref: ").append(ref);
            }
            LinkedHashMap<String,Integer> agg=new LinkedHashMap<>();
            for(CartItem c:cart.values()){
                agg.put(c.product.optString("id"),
                    (agg.containsKey(c.product.optString("id"))?agg.get(c.product.optString("id")):0)+c.qty);
                if(!c.variant.isEmpty()||!c.note.isEmpty()){
                    if(noteAll.length()>0) noteAll.append(" · ");
                    noteAll.append(c.product.optString("name"));
                    if(!c.variant.isEmpty()) noteAll.append(": ").append(c.variant);
                    if(!c.note.isEmpty()) noteAll.append(" (").append(c.note).append(")");
                    noteAll.append(" x").append(c.qty);
                }
            }
            try{
                JSONArray items=new JSONArray();
                for(Map.Entry<String,Integer> e:agg.entrySet()){
                    JSONObject it=new JSONObject();
                    it.put("product_id",e.getKey()); it.put("quantity",e.getValue());
                    items.put(it);
                }
                JSONObject bodyJson=new JSONObject();
                bodyJson.put("p_customer_name",n); bodyJson.put("p_phone",ph);
                bodyJson.put("p_fulfillment",isDelivery?"delivery":"pickup");
                bodyJson.put("p_address",addr); bodyJson.put("p_preferred_payment",pay);
                bodyJson.put("p_note",noteAll.toString()); bodyJson.put("p_items",items);
                place.setEnabled(false); place.setText("Placing order…");
                api("POST","/rest/v1/rpc/botsilog_place_order",bodyJson,false,new Cb(){
                    public void ok(String resp){
                        cart.clear();
                        String orderNum="",status="Pending"; long total=0;
                        try{ JSONObject r=new JSONObject(resp);
                            orderNum=r.optString("order_number"); status=r.optString("status");
                            total=r.optLong("total_cents"); }catch(Exception ignored){}
                        saveOrderForTracking(orderNum,ph);
                        loadProducts();
                        LinearLayout done=screenRoot("Order placed! 🎉");
                        done.addView(tv("Imong order number:",15,false,GRAY),mw(10,0));
                        done.addView(tv(orderNum,32,true,ORANGE));
                        done.addView(tv("Total: "+peso(total)+" · Status: "+status,17,true,INK),mw(8,8));
                        done.addView(tv(pay.equals("cash")
                            ? "Cash payment: tawagan ka sa Botsilog for confirmation. Na-save na imong order sa Track — ablihi bisag kanus-a aron makita kung Ready na."
                            : pay.toUpperCase(Locale.US)+" payment reference "+ref+" na-save. I-confirm sa Botsilog imong payment. Na-save na imong order sa Track — ablihi bisag kanus-a aron makita kung Ready na.",14,false,GRAY));
                        final String on=orderNum;
                        Button track=btn("Track my order",ORANGE,Color.WHITE);
                        track.setOnClickListener(x->showTrack(on,ph)); done.addView(track,mw(16,8));
                        Button home=btn("Done / back to menu",Color.WHITE,INK);
                        home.setOnClickListener(x->showShop()); done.addView(home);
                    }
                    public void err(String m){
                        place.setEnabled(true); place.setText("Place order"); refreshPaymentUi.run(); err.setText(m);
                    }
                });
            }catch(Exception e){ err.setText(e.getMessage()); }
        });
        body.addView(place,mw(8,8));
        Button back=btn("Back to cart",Color.WHITE,INK);
        back.setOnClickListener(v->showCart()); body.addView(back);
    }
    /* Saved orders persist in SharedPreferences so leaving Track (or
       closing the app) never loses the order: reopening Track auto-loads
       the saved order(s) with fresh status. Up to 5 recent, deduped. */
    List<String[]> savedOrders(){
        List<String[]> out=new ArrayList<>();
        try{
            JSONArray arr=new JSONArray(getSharedPreferences("botsilog",MODE_PRIVATE)
                .getString("saved_orders","[]"));
            for(int i=0;i<arr.length()&&out.size()<5;i++){
                JSONObject o=arr.optJSONObject(i); if(o==null) continue;
                String on=o.optString("order_number"), ph=o.optString("phone");
                long fin=o.optLong("finished_at",0);
                if(!on.isEmpty()&&!ph.isEmpty())
                    out.add(new String[]{on,ph,fin>0?String.valueOf(fin):""});
            }
        }catch(Exception ignored){}
        return out;
    }
    void storeSavedOrders(List<String[]> list){
        try{
            JSONArray arr=new JSONArray();
            for(String[] o:list){ JSONObject j=new JSONObject();
                j.put("order_number",o[0]); j.put("phone",o[1]);
                if(o.length>2&&!o[2].isEmpty()) j.put("finished_at",Long.parseLong(o[2]));
                arr.put(j); }
            getSharedPreferences("botsilog",MODE_PRIVATE).edit()
                .putString("saved_orders",arr.toString()).apply();
        }catch(Exception ignored){}
    }
    void saveOrderForTracking(String orderNumber,String phone){
        if(orderNumber==null||orderNumber.isEmpty()||phone==null||phone.isEmpty()) return;
        List<String[]> list=new ArrayList<>();
        list.add(new String[]{orderNumber,phone,""});
        for(String[] o:savedOrders())
            if(!(o[0].equals(orderNumber)&&o[1].equals(phone))&&list.size()<5) list.add(o);
        storeSavedOrders(list);
    }
    String trackKey(String[] o){ return o[0]+"|"+o[1]; }
    boolean isFinishedStatus(String status){
        return "Completed".equals(status)||"Cancelled".equals(status);
    }
    /* Completed/Cancelled orders stay visible 1 minute, then auto-remove. */
    List<String[]> pruneExpiredSavedOrders(){
        long now=System.currentTimeMillis();
        List<String[]> kept=new ArrayList<>();
        for(String[] o:savedOrders()){
            long fin=o.length>2&&!o[2].isEmpty()?Long.parseLong(o[2]):0;
            if(!(fin>0&&now-fin>=60000)) kept.add(o);
        }
        if(kept.size()!=savedOrders().size()) storeSavedOrders(kept);
        return kept;
    }
    void expireSavedOrder(final String key){
        trackExpiryRunnables.remove(key);
        List<String[]> kept=new ArrayList<>();
        for(String[] o:savedOrders()) if(!trackKey(o).equals(key)) kept.add(o);
        storeSavedOrders(kept);
        trackSigs.remove(key); trackUpdatedViews.remove(key);
        final LinearLayout slot=trackSlots.remove(key);
        if(slot!=null&&slot.getParent()!=null){
            slot.animate().alpha(0f).setDuration(450).withEndAction(()->{
                if(slot.getParent() instanceof android.view.ViewGroup)
                    ((android.view.ViewGroup)slot.getParent()).removeView(slot);
                if("track".equals(screen)&&savedOrders().isEmpty()) renderSavedTrack();
            }).start();
        }
    }
    void scheduleTrackExpiry(String[] o){
        if(o.length<=2||o[2].isEmpty()) return;
        final String key=trackKey(o);
        if(trackExpiryRunnables.containsKey(key)) return;
        long wait=Math.max(0,60000-(System.currentTimeMillis()-Long.parseLong(o[2])));
        Runnable r=()->expireSavedOrder(key);
        trackExpiryRunnables.put(key,r);
        ui.postDelayed(r,wait);
    }
    void noteTrackStatus(String[] saved,String status){
        List<String[]> list=savedOrders(); boolean changed=false;
        for(String[] o:list){
            if(!trackKey(o).equals(trackKey(saved))) continue;
            if(isFinishedStatus(status)&&(o.length<=2||o[2].isEmpty())){
                o[2]=String.valueOf(System.currentTimeMillis()); changed=true;
            }
            if(!isFinishedStatus(status)&&o.length>2&&!o[2].isEmpty()){
                o[2]=""; changed=true;
            }
            saved[2]=o[2];
        }
        if(changed) storeSavedOrders(list);
        if(saved.length>2&&!saved[2].isEmpty()) scheduleTrackExpiry(saved);
        else {
            Runnable r=trackExpiryRunnables.remove(trackKey(saved));
            if(r!=null) ui.removeCallbacks(r);
        }
    }
    String trackStatusText(String status){
        if("Ready".equals(status)) return "✅ READY NA! Kuhaa na 🎉";
        if("Preparing".equals(status)) return "🍳 Preparing — giluto na";
        if("Completed".equals(status)) return "✔ Completed — nahuman na, salamat!";
        if("Cancelled".equals(status)) return "❌ Cancelled";
        return "⏳ Pending — gihulat pa ma-confirm";
    }
    String trackUpdatedText(){
        return "Updated "+new SimpleDateFormat("h:mm a",Locale.US).format(new Date());
    }
    LinearLayout trackCard(JSONObject r,String key){
        String status=r.optString("status");
        LinearLayout card=col();
        card.setBackground(bg(GLASS,22,ORANGE,2)); card.setElevation(dp(8));
        card.setPadding(dp(16),dp(14),dp(16),dp(14));
        TextView num=tv(r.optString("order_number"),26,true,ORANGE);
        num.setGravity(Gravity.CENTER); card.addView(num);
        int bannerBg="Ready".equals(status)||"Completed".equals(status)?GREEN
            :"Cancelled".equals(status)?RED
            :"Preparing".equals(status)?Color.parseColor("#FFEDD5")
            :Color.parseColor("#FEF3C7");
        int bannerFg="Ready".equals(status)||"Completed".equals(status)||"Cancelled".equals(status)
            ?Color.WHITE:"Preparing".equals(status)?Color.parseColor("#C2410C")
            :Color.parseColor("#92400E");
        TextView banner=tv(trackStatusText(status),20,true,bannerFg);
        banner.setGravity(Gravity.CENTER);
        banner.setBackground(bg(bannerBg,14,bannerBg,0));
        banner.setPadding(dp(10),dp(12),dp(10),dp(12));
        card.addView(banner,mw(8,10));
        JSONArray items=r.optJSONArray("items");
        if(items!=null) for(int i=0;i<items.length();i++){
            JSONObject it=items.optJSONObject(i); if(it==null) continue;
            card.addView(tv(it.optInt("quantity")+" × "+it.optString("product_name")+
                " — "+peso(it.optLong("unit_price_cents")*it.optInt("quantity")),15,false,INK));
        }
        card.addView(tv("Total "+peso(r.optLong("total_cents"))+
            " · Paid "+peso(r.optLong("paid_cents"))+
            " · Balance "+peso(r.optLong("balance_cents")),16,true,ORANGE),mw(8,4));
        card.addView(tv(r.optString("fulfillment")+" · preferred payment: "+
            r.optString("preferred_payment"),13,false,GRAY));
        TextView upd=tv(trackUpdatedText(),12,false,GRAY);
        upd.setGravity(Gravity.CENTER); card.addView(upd,mw(6,2));
        trackUpdatedViews.put(key,upd);
        return card;
    }
    void renderSavedTrack(){
        final LinearLayout box=savedTrackBox;
        if(box==null||!"track".equals(screen)) return;
        List<String[]> saved=pruneExpiredSavedOrders();
        for(String[] o:saved) scheduleTrackExpiry(o);
        if(saved.isEmpty()){
            trackSlots.clear(); trackSigs.clear(); trackUpdatedViews.clear();
            if(!"track-empty".equals(box.getTag())){
                box.removeAllViews(); box.setTag("track-empty");
                box.addView(tv("Wala pa kay saved order. Pag-order nimo, automatic ma-save diri. "+
                    "Pwede pud nimo i-track manually sa ubos.",15,false,GRAY),mw(6,6));
            }
            return;
        }
        if("track-empty".equals(box.getTag())){ box.removeAllViews(); box.setTag(null); }
        /* Stable slot per saved order: silent polls only touch a slot's
           contents when its data actually changed — no screen flash. */
        java.util.Set<String> wanted=new java.util.HashSet<>();
        for(String[] o:saved) wanted.add(trackKey(o));
        for(String key:new ArrayList<>(trackSlots.keySet())){
            if(!wanted.contains(key)){
                LinearLayout slot=trackSlots.remove(key);
                trackSigs.remove(key); trackUpdatedViews.remove(key);
                if(slot!=null&&slot.getParent()==box) box.removeView(slot);
            }
        }
        for(String[] o:saved){
            final String on=o[0], ph=o[1], key=trackKey(o);
            final String[] savedEntry=o;
            LinearLayout slot=trackSlots.get(key);
            if(slot==null||slot.getParent()!=box){
                slot=col();
                slot.addView(tv(on+" — checking status…",15,false,GRAY),mw(10,0));
                box.addView(slot);
                trackSlots.put(key,slot);
            }
            final LinearLayout fslot=slot;
            try{
                JSONObject b=new JSONObject();
                b.put("p_order_number",on); b.put("p_phone",ph);
                api("POST","/rest/v1/rpc/botsilog_track_order",b,false,new Cb(){
                    public void ok(String resp){
                        if(savedTrackBox!=box) return;
                        if(resp==null||resp.trim().equals("null")||resp.trim().isEmpty()){
                            if(!"missing".equals(trackSigs.get(key))){
                                trackSigs.put(key,"missing"); fslot.removeAllViews();
                                fslot.addView(tv(on+" — wala na nakit-an ni nga order.",15,true,RED),mw(10,4));
                            }
                            return;
                        }
                        if(resp.equals(trackSigs.get(key))){
                            TextView upd=trackUpdatedViews.get(key);
                            if(upd!=null&&!trackUpdatedText().equals(upd.getText().toString()))
                                upd.setText(trackUpdatedText());
                            return;
                        }
                        try{
                            JSONObject r=new JSONObject(resp);
                            noteTrackStatus(savedEntry,r.optString("status"));
                            if(savedEntry.length>2&&!savedEntry[2].isEmpty()
                                &&System.currentTimeMillis()-Long.parseLong(savedEntry[2])>=60000){
                                expireSavedOrder(key); return;
                            }
                            trackSigs.put(key,resp);
                            fslot.removeAllViews();
                            fslot.addView(trackCard(r,key),mw(12,0));
                        }catch(Exception e){
                            if(!"bad".equals(trackSigs.get(key))){
                                trackSigs.put(key,"bad"); fslot.removeAllViews();
                                fslot.addView(tv("Dili mabasa ang tubag.",15,true,RED),mw(10,0));
                            }
                        }
                    }
                    public void err(String m){
                        if(savedTrackBox!=box) return;
                        String sig="err:"+m;
                        if(sig.equals(trackSigs.get(key))) return;
                        trackSigs.put(key,sig); fslot.removeAllViews();
                        fslot.addView(tv(on+" — "+m,15,true,RED),mw(10,4));
                    }
                });
            }catch(Exception e){
                String sig="err:"+e.getMessage();
                if(!sig.equals(trackSigs.get(key))){
                    trackSigs.put(key,sig); fslot.removeAllViews();
                    fslot.addView(tv(on+" — "+e.getMessage(),15,true,RED),mw(10,0));
                }
            }
        }
    }
    void showTrack(){ showTrack("",""); }
    void showTrack(String preOrder,String prePhone){
        screen="track";
        LinearLayout body=screenRoot("Track order");
        body.addView(tv("Imong last order ma-save diri — balik lang bisag kanus-a, "+
            "makita nimo kung Ready na.",14,false,GRAY),mw(2,4));
        trackSlots.clear(); trackSigs.clear(); trackUpdatedViews.clear();
        savedTrackBox=col(); body.addView(savedTrackBox);
        body.addView(tv("Track another order",18,true,INK),mw(16,2));
        EditText order=input("Order number (e.g. ORD-000001)",InputType.TYPE_CLASS_TEXT);
        order.setText(preOrder); body.addView(order);
        EditText phone=input("Mobile number",InputType.TYPE_CLASS_PHONE);
        phone.setText(prePhone); body.addView(phone);
        LinearLayout result=col();
        Button check=btn("Check status",ORANGE,Color.WHITE);
        check.setOnClickListener(v->{
            final String on=order.getText().toString().trim();
            final String ph=phone.getText().toString().trim();
            if(on.isEmpty()||ph.isEmpty()){
                result.removeAllViews();
                result.addView(tv("Palihug isulod ang order number + mobile number.",15,true,RED));
                return;
            }
            result.removeAllViews();
            result.addView(tv("Checking…",15,false,GRAY));
            try{
                JSONObject b=new JSONObject();
                b.put("p_order_number",on); b.put("p_phone",ph);
                api("POST","/rest/v1/rpc/botsilog_track_order",b,false,new Cb(){
                    public void ok(String resp){
                        result.removeAllViews();
                        if(resp==null||resp.trim().equals("null")||resp.trim().isEmpty()){
                            result.addView(tv("Walay order nakit-an ana nga number + mobile. Palihug check balik.",15,true,RED));
                            return;
                        }
                        String found=on;
                        try{ found=new JSONObject(resp).optString("order_number",on); }
                        catch(Exception ignored){}
                        saveOrderForTracking(found,ph);
                        result.addView(tv("✅ Na-save! Makita nimo ni pirme diri sa Track bisag mo-exit ka.",
                            15,true,GREEN));
                        renderSavedTrack();
                    }
                    public void err(String m){ result.removeAllViews();
                        result.addView(tv(m,15,true,RED)); }
                });
            }catch(Exception e){ toast(e.getMessage()); }
        });
        body.addView(check,mw(8,8));
        body.addView(result);
        Button back=btn("Back to menu",Color.WHITE,INK);
        back.setOnClickListener(v->showShop()); body.addView(back,mw(16,0));
        renderSavedTrack();
        ui.removeCallbacks(trackPollRunnable);
        ui.postDelayed(trackPollRunnable,10000);
    }

    /* ------------------------------------------------------------- staff */
    void showStaff(){
        markPendingSeen();
        requestNotificationPermission(); // Android asks "Allow notifications?"
        if(accessToken!=null){
            PushRegistration.requestRegistration(this);
            PushRegistration.syncIfStaff(this);
            showAdmin(); return;
        }
        screen="login";
        LinearLayout body=screenRoot("Staff sign in");
        body.addView(tv("Para sa Botsilog staff lang.",14,false,GRAY),mw(4,10));
        EditText email=input("Email",InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS);
        // Only prefill if this device previously signed in successfully;
        // never show the staff email to signed-out visitors/customers.
        email.setText(getSharedPreferences("botsilog",MODE_PRIVATE)
            .getString("staff_email","")); body.addView(email);
        EditText password=input("Password",
            InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD);
        body.addView(password);
        TextView err=tv("",14,true,RED); body.addView(err);
        Button login=btn("Sign in",ORANGE,Color.WHITE);
        login.setOnClickListener(v->{
            try{
                JSONObject b=new JSONObject();
                b.put("email",email.getText().toString().trim());
                b.put("password",password.getText().toString());
                login.setEnabled(false); login.setText("Signing in…");
                io.execute(()->{
                    HttpURLConnection c=null;
                    try{
                        c=(HttpURLConnection)new URL(SUPABASE_URL+"/auth/v1/token?grant_type=password").openConnection();
                        c.setRequestMethod("POST"); c.setConnectTimeout(15000); c.setReadTimeout(20000);
                        c.setRequestProperty("apikey",ANON_KEY);
                        c.setRequestProperty("Content-Type","application/json");
                        c.setDoOutput(true);
                        try(OutputStream os=c.getOutputStream()){
                            os.write(b.toString().getBytes(StandardCharsets.UTF_8)); }
                        int code=c.getResponseCode();
                        String text=readAll(code>=200&&code<300?c.getInputStream():c.getErrorStream());
                        JSONObject r=new JSONObject(text);
                        if(code>=200&&code<300&&r.has("access_token")){
                            accessToken=r.optString("access_token");
                            getSharedPreferences("botsilog",MODE_PRIVATE).edit()
                                .putString("access_token",accessToken)
                                .putString("staff_email",email.getText().toString().trim()).apply();
                            PushRegistration.requestRegistration(MainActivity.this);
                            PushRegistration.syncIfStaff(MainActivity.this);
                            ui.post(()->{ fetchPendingCount(); showAdmin(); });
                        }else{
                            String m=r.optString("error_description",r.optString("msg","Sign in failed"));
                            ui.post(()->{ login.setEnabled(true); login.setText("Sign in"); err.setText(m); });
                        }
                    }catch(Exception e){
                        ui.post(()->{ login.setEnabled(true); login.setText("Sign in");
                            err.setText("Walay internet / connection problem."); });
                    }finally{ if(c!=null) c.disconnect(); }
                });
            }catch(Exception e){ err.setText(e.getMessage()); }
        });
        body.addView(login,mw(8,8));
        Button back=btn("Back to menu",Color.WHITE,INK);
        back.setOnClickListener(v->showShop()); body.addView(back);
    }
    void logout(){
        PushRegistration.disableBeforeLogout(this);
        accessToken=null; knownOrderIds=null; adminLoaded=false;
        pendingIds.clear(); seenPendingIds.clear(); setPendingCount(0);
        getSharedPreferences("botsilog",MODE_PRIVATE).edit().remove("access_token").apply();
        ui.removeCallbacks(pollRunnable);
        toast("Signed out."); showShop();
    }
    void showAdmin(){
        screen="admin";
        LinearLayout body=screenRoot("Staff admin");
        LinearLayout head=row(); head.setClipToPadding(false); head.setClipChildren(false);
        TextView sub=tv("Auto-refresh 15s",12,false,GRAY);
        sub.setMaxLines(2); autoFit(sub,10,12);
        sub.setLayoutParams(new LinearLayout.LayoutParams(0,ViewGroup.LayoutParams.WRAP_CONTENT,1.2f));
        head.addView(sub);
        refreshBox=row(); refreshBox.setGravity(Gravity.CENTER);
        refreshBox.setBackground(ripple(bg(Color.WHITE,22,Color.parseColor("#FED7AA"),1),Color.argb(45,234,88,12)));
        refreshBox.setElevation(dp(3)); refreshBox.setClickable(true); refreshBox.setFocusable(true);
        refreshBox.setContentDescription("Refresh");
        refreshBox.setPadding(dp(4),dp(4),dp(4),dp(4));
        refreshIcon=tv("\u27F3",16,true,ORANGE); refreshIcon.setGravity(Gravity.CENTER);
        refreshIcon.setIncludeFontPadding(false);
        refreshBox.addView(refreshIcon);
        refreshLabel=tv(" Refresh",11,true,INK); refreshLabel.setSingleLine(true);
        refreshLabel.setIncludeFontPadding(false); autoFit(refreshLabel,9,11);
        refreshBox.addView(refreshLabel);
        refreshBox.setLayoutParams(new LinearLayout.LayoutParams(0,dp(38),0.85f));
        refreshBox.setOnClickListener(v->{
            // smooth tap feedback, then spin while the refresh runs
            refreshBox.animate().scaleX(0.96f).scaleY(0.96f).setDuration(90)
                .withEndAction(()->refreshBox.animate().scaleX(1f).scaleY(1f).setDuration(140).start()).start();
            loadAdmin(true);
        });
        head.addView(refreshBox);
        refreshSpinning=false;
        if(adminLoading) setRefreshing(true);
        Button out=btn("Logout",Color.WHITE,RED);
        compactBtn(out);
        LinearLayout.LayoutParams olp=new LinearLayout.LayoutParams(0,dp(38),0.85f);
        olp.setMargins(dp(6),0,0,0); out.setLayoutParams(olp);
        out.setOnClickListener(v->logout()); head.addView(out);
        body.addView(head,mw(4,8));
        LinearLayout soundRow=row();
        soundRow.setBackground(bg(GLASS,18,Color.parseColor("#FDBA74"),1));
        soundRow.setElevation(dp(3)); soundRow.setPadding(dp(14),dp(6),dp(10),dp(6));
        TextView soundLbl=tv("🔔 New-order sound",13,true,INK);
        soundLbl.setSingleLine(true); autoFit(soundLbl,11,13);
        soundLbl.setLayoutParams(new LinearLayout.LayoutParams(0,ViewGroup.LayoutParams.WRAP_CONTENT,1f));
        soundRow.addView(soundLbl);
        TextView soundState=tv(soundOn?"On":"Off",13,true,soundOn?GREEN:GRAY);
        soundState.setPadding(0,0,dp(8),0); soundRow.addView(soundState);
        Switch soundSwitch=new Switch(this);
        soundSwitch.setChecked(soundOn);
        soundSwitch.setOnCheckedChangeListener((v,on)->{
            setSoundOn(on);
            soundState.setText(on?"On":"Off");
            soundState.setTextColor(on?GREEN:GRAY);
        });
        soundRow.addView(soundSwitch);
        body.addView(soundRow,mw(0,10));
        adminStats=col(); adminStats.setClipToPadding(false); adminStats.setClipChildren(false);
        buildStatBoxes();
        body.addView(adminStats,mw(0,10));
        adminTabsBox=new FrameLayout(this);
        adminTabsBox.setBackground(bg(Color.WHITE,26,Color.parseColor("#FED7AA"),1));
        adminTabsBox.setElevation(dp(4));
        adminTabsBox.setPadding(dp(4),dp(4),dp(4),dp(4));
        adminIndicator=new View(this);
        adminIndicator.setBackground(grad(AMBER,ORANGE,22));
        adminIndicator.setElevation(0); adminIndicator.setTranslationZ(0); // BEHIND labels
        adminTabsBox.addView(adminIndicator,new FrameLayout.LayoutParams(0,dp(38)));
        LinearLayout tabs=row(); adminTabsRow=tabs;
        tabs.setClipToPadding(false); tabs.setClipChildren(false);
        tabs.setElevation(0); tabs.setTranslationZ(dp(2)); // labels/icons above indicator
        for(int i=0;i<ADMIN_TABS.length;i++){
            final String tab=ADMIN_TABS[i];
            Button t=btn(ADMIN_ICONS[i]+" "+tab,Color.WHITE,tab.equals(adminTab)?Color.WHITE:INK);
            t.setBackground(ripple(bg(Color.TRANSPARENT,22,0,0),Color.argb(45,234,88,12)));
            t.setElevation(0); t.setTranslationZ(dp(2));
            compactBtn(t);
            t.setLayoutParams(new LinearLayout.LayoutParams(0,dp(38),1f));
            adminTabBtns.put(tab,t);
            t.setOnClickListener(v->switchAdminTab(tab));
            tabs.addView(t);
        }
        adminTabsBox.addView(tabs,new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.WRAP_CONTENT));
        tabs.bringToFront(); // guarantee tapped text/icon stays visible over the pill
        body.addView(adminTabsBox,mw(0,10));
        adminTabsBox.post(()->positionAdminIndicator(false));
        adminContent=col(); body.addView(adminContent);
        if(adminLoaded){ updateStats(); renderAdminContent(false); loadAdmin(false); }
        else { adminContent.addView(tv("Loading…",15,false,GRAY)); loadAdmin(true); }
        ui.removeCallbacks(pollRunnable);
        ui.postDelayed(pollRunnable,15000);
    }
    void positionAdminIndicator(boolean animate){
        if(adminTabsBox==null||adminIndicator==null) return;
        int inner=adminTabsBox.getWidth()-adminTabsBox.getPaddingLeft()-adminTabsBox.getPaddingRight();
        if(inner<=0){ adminTabsBox.post(()->positionAdminIndicator(animate)); return; }
        int seg=inner/ADMIN_TABS.length;
        FrameLayout.LayoutParams lp=(FrameLayout.LayoutParams)adminIndicator.getLayoutParams();
        if(lp.width!=seg){ lp.width=seg; lp.height=dp(38); adminIndicator.setLayoutParams(lp); }
        int idx=0; for(int i=0;i<ADMIN_TABS.length;i++) if(ADMIN_TABS[i].equals(adminTab)) idx=i;
        float target=idx*seg;
        if(animate) adminIndicator.animate().translationX(target).setDuration(200)
            .setInterpolator(new DecelerateInterpolator()).start();
        else { adminIndicator.animate().cancel(); adminIndicator.setTranslationX(target); }
    }
    void switchAdminTab(String tab){
        if(tab.equals(adminTab)&&adminLoaded) return;
        adminTab=tab;
        for(java.util.Map.Entry<String,Button> e:adminTabBtns.entrySet()){
            final Button b=e.getValue();
            int from=b.getCurrentTextColor();
            int to=e.getKey().equals(tab)?Color.WHITE:INK;
            ValueAnimator va=ValueAnimator.ofObject(new ArgbEvaluator(),from,to);
            va.setDuration(200);
            va.addUpdateListener(a->b.setTextColor((Integer)a.getAnimatedValue()));
            va.start(); // text crossfades with the pill, always visible
        }
        if(adminTabsRow!=null) adminTabsRow.bringToFront();
        positionAdminIndicator(true); // smooth sliding pill
        if(adminLoaded) renderAdminContent(true); // instant from cache, no refetch
    }
    void setRefreshing(boolean on){
        if(refreshBox==null||refreshIcon==null) return;
        if(on){
            if(refreshSpinning) return;
            refreshSpinning=true;
            if(refreshLabel!=null) refreshLabel.setText(" Refreshing");
            spinRefreshIcon();
        }else{
            refreshSpinning=false;
            refreshIcon.animate().cancel();
            float r=refreshIcon.getRotation()%360f;
            refreshIcon.animate().rotationBy(360f-r).setDuration(220)
                .setInterpolator(new DecelerateInterpolator())
                .withEndAction(()->refreshIcon.setRotation(0f)).start();
            if(refreshLabel!=null) refreshLabel.setText(" Refresh");
        }
    }
    void spinRefreshIcon(){
        if(!refreshSpinning||refreshIcon==null) return;
        refreshIcon.animate().rotationBy(360f).setDuration(650)
            .setInterpolator(new LinearInterpolator())
            .withEndAction(this::spinRefreshIcon).start();
    }
    void loadAdmin(boolean announce){
        if(adminLoading) return; // non-blocking: one background refresh at a time
        adminLoading=true;
        if(announce) setRefreshing(true); // spin only for manual/initial refresh
        String[][] reqs={
            {"/rest/v1/botsilog_orders?select=*&order=created_at.desc&limit=500"},
            {"/rest/v1/botsilog_order_items?select=*&order=created_at.asc&limit=2000"},
            {"/rest/v1/botsilog_payments?select=*&order=paid_at.desc&limit=1000"},
            {"/rest/v1/botsilog_products?select=*&order=sort_order.asc,name.asc"},
            {"/rest/v1/botsilog_customers?select=*&order=created_at.desc&limit=500"}};
        List<List<JSONObject>> results=new ArrayList<>();
        for(int i=0;i<reqs.length;i++) results.add(null);
        final int[] done={0}; final boolean[] failed={false};
        for(int i=0;i<reqs.length;i++){
            final int idx=i;
            api("GET",reqs[i][0],null,true,new Cb(){
                public void ok(String body){
                    results.set(idx,toList(body));
                    if(++done[0]==reqs.length&&!failed[0]){
                        adminLoading=false; adminLoaded=true; setRefreshing(false);
                        adminOrders=results.get(0); adminItems=results.get(1);
                        adminPayments=results.get(2); adminProducts=results.get(3);
                        adminCustomers=results.get(4);
                        java.util.List<String> pids=new ArrayList<>();
                        for(JSONObject o:adminOrders)
                            if("Pending".equals(o.optString("status"))) pids.add(o.optString("id"));
                        setPendingIds(pids);
                        checkNewOrders();
                        products=new ArrayList<>();
                        for(JSONObject p:adminProducts)
                            if(p.optBoolean("active")&&!"More".equals(p.optString("category"))) products.add(p);
                        live=true;
                        if("admin".equals(screen)) renderAdmin();
                    }
                }
                public void err(String m){
                    if(!failed[0]){ failed[0]=true; adminLoading=false; setRefreshing(false);
                        if(m.toLowerCase(Locale.US).contains("jwt")||m.contains("401")){
                            toast("Session expired. Sign in balik."); logout();
                        }else if(announce) toast("Dili ma-load admin data: "+m);
                    }
                }
            });
        }
    }
    void checkNewOrders(){
        Set<String> ids=new HashSet<>();
        for(JSONObject o:adminOrders) ids.add(o.optString("id"));
        if(knownOrderIds!=null){
            List<JSONObject> fresh=new ArrayList<>();
            for(JSONObject o:adminOrders) if(!knownOrderIds.contains(o.optString("id"))) fresh.add(o);
            if(!fresh.isEmpty()){
                JSONObject o=fresh.get(0);
                toast("🔔 New order "+o.optString("order_number")+" — "+
                    o.optString("customer_name")+" · "+peso(o.optLong("total_cents"))+
                    (fresh.size()>1?" (+"+(fresh.size()-1)+" more)":""));
                java.util.Map<String,String> nd=new java.util.HashMap<>();
                nd.put("order_id",o.optString("id"));
                nd.put("order_number",o.optString("order_number"));
                nd.put("customer_name",o.optString("customer_name"));
                nd.put("total_display",peso(o.optLong("total_cents")));
                if(fresh.size()>1) nd.put("more_count",String.valueOf(fresh.size()-1));
                PushNotifications.showNewOrder(this,nd); // dedupes vs FCM, respects toggle
                // Channel already plays the marimba when notifications are allowed;
                // only play in-app if permission denied, to avoid double sound.
                boolean notifAllowed=Build.VERSION.SDK_INT<33||
                    checkSelfPermission("android.permission.POST_NOTIFICATIONS")==PackageManager.PERMISSION_GRANTED;
                if(soundOn&&!notifAllowed) playChime();
            }
        }
        knownOrderIds=ids;
    }
    long paidFor(String orderId){
        long n=0;
        for(JSONObject p:adminPayments) if(orderId.equals(p.optString("order_id"))) n+=p.optLong("amount_cents");
        return n;
    }
    List<JSONObject> itemsFor(String orderId){
        List<JSONObject> out=new ArrayList<>();
        for(JSONObject i:adminItems) if(orderId.equals(i.optString("order_id"))) out.add(i);
        return out;
    }
    String manilaDay(String iso){
        try{
            SimpleDateFormat in=new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss",Locale.US);
            in.setTimeZone(TimeZone.getTimeZone("UTC"));
            Date d=in.parse(iso.substring(0,Math.min(19,iso.length())));
            SimpleDateFormat out=new SimpleDateFormat("yyyy-MM-dd",Locale.US);
            out.setTimeZone(TimeZone.getTimeZone("Asia/Manila"));
            return out.format(d);
        }catch(Exception e){ return iso==null?"":iso.substring(0,Math.min(10,iso.length())); }
    }
    String todayManila(){
        SimpleDateFormat out=new SimpleDateFormat("yyyy-MM-dd",Locale.US);
        out.setTimeZone(TimeZone.getTimeZone("Asia/Manila"));
        return out.format(new Date());
    }
    void buildStatBoxes(){
        String[] labels={"💰 Collected today","🧾 Orders today","⚠️ Unpaid balances","📦 Low stock (≤5)"};
        for(int r=0;r<2;r++){
            LinearLayout rowL=row(); rowL.setClipToPadding(false); rowL.setClipChildren(false);
            for(int c=0;c<2;c++){
                LinearLayout box=col();
                box.setBackground(bg(GLASS,20,Color.parseColor("#FDBA74"),1));
                box.setElevation(dp(5)); box.setPadding(dp(12),dp(10),dp(12),dp(10));
                box.setClipToPadding(false); box.setClipChildren(false);
                TextView lab=tv(labels[r*2+c],12,true,GRAY); lab.setSingleLine(false);
                TextView val=tv("—",17,true,INK); autoFit(val,12,17);
                statVals[r*2+c]=val;
                box.addView(lab); box.addView(val);
                LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,ViewGroup.LayoutParams.WRAP_CONTENT,1f);
                lp.setMargins(c==0?0:dp(5),dp(4),c==0?dp(5):0,dp(4));
                box.setLayoutParams(lp); rowL.addView(box);
            }
            adminStats.addView(rowL);
        }
    }
    void updateStats(){
        String today=todayManila();
        long collected=0,unpaid=0; int ordersToday=0,pending=0,low=0;
        for(JSONObject p:adminPayments) if(today.equals(manilaDay(p.optString("paid_at")))) collected+=p.optLong("amount_cents");
        for(JSONObject o:adminOrders){
            if(today.equals(manilaDay(o.optString("created_at")))) ordersToday++;
            if("Pending".equals(o.optString("status"))) pending++;
            if(!"Cancelled".equals(o.optString("status")))
                unpaid+=Math.max(o.optLong("total_cents")-paidFor(o.optString("id")),0);
        }
        for(JSONObject p:adminProducts) if(p.optBoolean("active")&&p.optInt("stock")<=5) low++;
        statsText="💰 Collected today: "+peso(collected)+"\n🧾 Orders today: "+ordersToday+
            " · Pending: "+pending+"\n⚠️ Unpaid balances: "+peso(unpaid)+
            "\n📦 Low-stock items (≤5): "+low;
        // text-only update: boxes themselves never rebuild or fade
        if(statVals[0]!=null){
            statVals[0].setText(peso(collected));
            statVals[1].setText(ordersToday+" · Pending "+pending);
            statVals[2].setText(peso(unpaid));
            statVals[3].setText(String.valueOf(low));
        }
    }
    void renderAdmin(){
        if(adminContent==null) return;
        updateStats();
        renderAdminContent(false);
    }
    void renderAdminContent(boolean fade){
        if(adminContent==null) return;
        adminContent.removeAllViews();
        if("Orders".equals(adminTab)) renderAdminOrders();
        else if("Products".equals(adminTab)) renderAdminProducts();
        else if("Customers".equals(adminTab)) renderAdminCustomers();
        else {
            adminContent.addView(tv("Stats",20,true,INK));
            adminContent.addView(tv(statsText,16,false,INK),mw(8,8));
            adminContent.addView(tv("Total orders loaded: "+adminOrders.size()+
                "\nProducts: "+adminProducts.size()+"\nCustomers: "+adminCustomers.size()+
                "\nPayments: "+adminPayments.size(),15,false,GRAY));
        }
        if(fade){
            adminContent.setAlpha(0.35f);
            adminContent.animate().alpha(1f).setDuration(120)
                .setInterpolator(new DecelerateInterpolator()).start();
        } else adminContent.setAlpha(1f);
    }
    LinearLayout adminCard(){
        LinearLayout card=col();
        card.setBackground(ripple(bg(GLASS,20,Color.parseColor("#FDBA74"),1),
            Color.argb(45,234,88,12)));
        card.setElevation(dp(6)); card.setClipToPadding(false); card.setClipChildren(false);
        card.setPadding(dp(14),dp(12),dp(14),dp(12));
        return card;
    }
    int statusColor(String st){
        if("Pending".equals(st)) return AMBER;
        if("Preparing".equals(st)) return ORANGE;
        if("Ready".equals(st)) return GREEN;
        if("Completed".equals(st)) return Color.parseColor("#0F766E");
        return RED;
    }
    void renderAdminOrders(){
        if(adminOrders.isEmpty()){ adminContent.addView(tv("Walay orders pa.",15,false,GRAY)); return; }
        int oi=0;
        for(JSONObject o:adminOrders){
            long paid=paidFor(o.optString("id"));
            long bal=Math.max(o.optLong("total_cents")-paid,0);
            LinearLayout card=adminCard();
            LinearLayout titleRow=row();
            TextView oTitle=tv(o.optString("order_number")+
                ("customer".equals(o.optString("source"))?"  · Online":""),17,true,INK);
            oTitle.setLayoutParams(new LinearLayout.LayoutParams(0,ViewGroup.LayoutParams.WRAP_CONTENT,1f));
            titleRow.addView(oTitle);
            TextView pill=tv(o.optString("status"),12,true,Color.WHITE);
            int sc=statusColor(o.optString("status"));
            pill.setBackground(grad(sc,sc,14)); pill.setElevation(dp(3));
            pill.setPadding(dp(11),dp(4),dp(11),dp(4));
            titleRow.addView(pill);
            card.addView(titleRow);
            card.addView(tv(o.optString("customer_name")+" · "+o.optString("customer_phone")+
                " · "+o.optString("fulfillment")+
                (o.optString("address").isEmpty()?"":" · "+o.optString("address")),13,false,GRAY));
            if(!o.optString("note").isEmpty())
                card.addView(tv("Note: "+o.optString("note"),13,false,GRAY));
            for(JSONObject i:itemsFor(o.optString("id")))
                card.addView(tv(i.optInt("quantity")+" × "+i.optString("product_name")+
                    " — "+peso(i.optLong("unit_price_cents")*i.optInt("quantity")),14,false,INK));
            card.addView(tv("Total "+peso(o.optLong("total_cents"))+" · Paid "+peso(paid)+
                " · Balance "+peso(bal)+" · "+o.optString("preferred_payment"),14,true,ORANGE),mw(6,2));
            card.addView(tv("Tap for status / payment / delete",12,false,GRAY));
            card.setOnClickListener(v->openOrderDetail(o));
            adminContent.addView(card,mw(8,0));
            animateIn(card,Math.min(oi++,8)*60L);
        }
    }
    void openOrderDetail(JSONObject o){
        long paid=paidFor(o.optString("id"));
        long bal=Math.max(o.optLong("total_cents")-paid,0);
        LinearLayout form=col(); form.setPadding(dp(20),dp(16),dp(20),dp(16)); glassify(form);
        form.addView(tv(o.optString("order_number")+" · "+o.optString("customer_name"),19,true,INK));
        for(JSONObject i:itemsFor(o.optString("id")))
            form.addView(tv(i.optInt("quantity")+" × "+i.optString("product_name"),14,false,INK));
        form.addView(tv("Total "+peso(o.optLong("total_cents"))+" · Paid "+peso(paid)+
            " · Balance "+peso(bal),15,true,ORANGE),mw(6,8));
        form.addView(tv("Status",14,true,INK));
        Spinner status=new Spinner(this);
        status.setAdapter(new ArrayAdapter<>(this,android.R.layout.simple_spinner_dropdown_item,STATUSES));
        for(int i=0;i<STATUSES.length;i++) if(STATUSES[i].equals(o.optString("status"))) status.setSelection(i);
        form.addView(status,mw(4,8));
        Button applyStatus=btn("Update status",ORANGE,Color.WHITE);
        form.addView(applyStatus);
        EditText amount=input("Payment amount (₱)",InputType.TYPE_CLASS_NUMBER|InputType.TYPE_NUMBER_FLAG_DECIMAL);
        if(bal>0) amount.setText(String.format(Locale.US,"%.2f",bal/100.0));
        form.addView(amount,mw(12,0));
        Spinner method=new Spinner(this);
        method.setAdapter(new ArrayAdapter<>(this,android.R.layout.simple_spinner_dropdown_item,
            new String[]{"cash","gcash","bank"}));
        form.addView(method,mw(0,8));
        EditText ref=input("Reference (optional)",InputType.TYPE_CLASS_TEXT);
        form.addView(ref);
        Button pay=btn("Record payment",GREEN,Color.WHITE);
        form.addView(pay);
        Button del=btn("Delete order",Color.WHITE,RED);
        form.addView(del,mw(14,0));
        AlertDialog dialog=showAnimated(new AlertDialog.Builder(this).setView(form)
            .setNegativeButton("Close",null));
        applyStatus.setOnClickListener(v->{
            try{
                JSONObject b=new JSONObject();
                b.put("p_order_id",o.optString("id"));
                b.put("p_status",String.valueOf(status.getSelectedItem()));
                api("POST","/rest/v1/rpc/botsilog_set_order_status",b,true,new Cb(){
                    public void ok(String r){ toast("Status updated"); dialog.dismiss(); loadAdmin(true); }
                    public void err(String m){ toast(m); }
                });
            }catch(Exception e){ toast(e.getMessage()); }
        });
        pay.setOnClickListener(v->{
            try{
                double amt=Double.parseDouble(amount.getText().toString());
                JSONObject b=new JSONObject();
                b.put("order_id",o.optString("id"));
                b.put("amount_cents",Math.round(amt*100));
                b.put("method",String.valueOf(method.getSelectedItem()));
                b.put("reference",ref.getText().toString().trim());
                api("POST","/rest/v1/botsilog_payments",b,true,new Cb(){
                    public void ok(String r){ toast("Payment recorded 💸"); dialog.dismiss(); loadAdmin(true); }
                    public void err(String m){ toast(m); }
                });
            }catch(Exception e){ toast("Isulod sakto nga amount."); }
        });
        del.setOnClickListener(v->new AlertDialog.Builder(this)
            .setMessage("Delete this order? Stock will be returned.")
            .setPositiveButton("Delete",(d,w)->{
                try{
                    JSONObject b=new JSONObject(); b.put("p_order_id",o.optString("id"));
                    api("POST","/rest/v1/rpc/botsilog_delete_order",b,true,new Cb(){
                        public void ok(String r){ toast("Order deleted"); dialog.dismiss(); loadAdmin(true); }
                        public void err(String m){ toast(m); }
                    });
                }catch(Exception e){ toast(e.getMessage()); }
            }).setNegativeButton("Cancel",null).show());
    }
    void renderAdminProducts(){
        Button add=btn("+ Add product",ORANGE,Color.WHITE);
        add.setOnClickListener(v->openProductForm(null));
        adminContent.addView(add,mw(2,10));
        for(JSONObject p:adminProducts){
            LinearLayout card=adminCard();
            // v5.0 (Drew): small NEW! sticker above the name, same size/
            // style/animation as Menu tab. (Old standalone pill stretched
            // MATCH_PARENT across the whole admin card.)
            LinearLayout adminHead=row();
            adminHead.addView(productThumb(p,54,26));
            LinearLayout adminNameCol=col();
            LinearLayout.LayoutParams ancLp=new LinearLayout.LayoutParams(0,ViewGroup.LayoutParams.WRAP_CONTENT,1f);
            ancLp.setMargins(dp(10),0,0,0); adminNameCol.setLayoutParams(ancLp);
            adminNameCol.setClipChildren(false); adminNameCol.setClipToPadding(false);
            adminNameCol.addView(nameWithNew(tv(p.optString("name")+"  ·  "+p.optString("category")+
                (p.optBoolean("active")?"":"  · Inactive"),NEW_NAME_TEXT_SP,true,INK),isNew(p)));
            adminHead.addView(adminNameCol);
            card.addView(adminHead);
            card.addView(tv(peso(p.optLong("price_cents"))+" · Stock "+p.optInt("stock")+
                " · "+p.optString("sku"),13,false,GRAY));
            java.util.List<String> ch=choicesFor(p);
            if(!ch.isEmpty()) card.addView(tv("Flavors/choice: "+String.join(", ",ch),13,false,GRAY));
            card.addView(tv("Tap to edit / photo 📸 / flavors / NEW! / delete",12,false,GRAY));
            card.setOnClickListener(v->openProductForm(p));
            adminContent.addView(card,mw(8,0));
        }
    }
    void openProductForm(final JSONObject p){
        boolean isNew=p==null;
        LinearLayout form=col(); form.setPadding(dp(20),dp(16),dp(20),dp(16)); glassify(form);
        form.addView(tv(isNew?"Add product":"Edit product",20,true,INK));
        EditText name=input("Product name *",InputType.TYPE_CLASS_TEXT);
        if(!isNew) name.setText(p.optString("name")); form.addView(name,mw(10,0));
        form.addView(tv("Category",14,true,INK));
        Spinner cat=new Spinner(this);
        String[] cats={"Silog Meals","Solo Meals","Sides","Add-ons","Drinks","Cold Desserts","More"};
        cat.setAdapter(new ArrayAdapter<>(this,android.R.layout.simple_spinner_dropdown_item,cats));
        if(!isNew) for(int i=0;i<cats.length;i++) if(cats[i].equals(p.optString("category"))) cat.setSelection(i);
        form.addView(cat,mw(4,8));
        EditText price=input("Price (₱) *",InputType.TYPE_CLASS_NUMBER|InputType.TYPE_NUMBER_FLAG_DECIMAL);
        if(!isNew) price.setText(String.format(Locale.US,"%.2f",p.optLong("price_cents")/100.0));
        form.addView(price);
        EditText stock=input("Stock *",InputType.TYPE_CLASS_NUMBER);
        stock.setText(isNew?"20":String.valueOf(p.optInt("stock"))); form.addView(stock);
        EditText desc=input("Description (optional)",InputType.TYPE_CLASS_TEXT);
        if(!isNew){
            desc.setText(cleanDescription(p.optString("description","")));
        }
        form.addView(desc);
        EditText flavors=input("Flavors / choice (comma separated, optional)",InputType.TYPE_CLASS_TEXT);
        if(!isNew) flavors.setText(String.join(", ",choicesFor(p)));
        form.addView(flavors);
        form.addView(tv("Example: BangBang, Buffalo, Garlic Parmesan",12,false,GRAY));
        // v5.3 menu photo: upload -> auto polish + ML Kit background removal
        pendingPhotoOriginal=null; pendingPhotoPolished=null; pendingPhotoRemove=false; pendingUsePolished=true;
        form.addView(tv("📸 Menu photo — auto professional polish + remove background",15,true,INK),mw(10,4));
        photoCurrentPreview=new ImageView(this);
        photoCurrentPreview.setScaleType(ImageView.ScaleType.CENTER_CROP);
        photoCurrentPreview.setLayoutParams(new LinearLayout.LayoutParams(dp(110),dp(110)));
        photoCurrentPreview.setBackground(bg(Color.parseColor("#FFF7E8"),16,Color.parseColor("#FED7AA"),1));
        photoCurrentPreview.setClipToOutline(true);
        if(!isNew&&!p.optString("image_url","").isEmpty()){
            loadImageInto(p.optString("image_url"),photoCurrentPreview);
            form.addView(photoCurrentPreview,mw(4,4));
        }
        Button uploadPhoto=btn("📸 Upload / change photo",ORANGE,Color.WHITE);
        uploadPhoto.setOnClickListener(v->{
            Intent pick=new Intent(Intent.ACTION_GET_CONTENT);
            pick.setType("image/*"); pick.addCategory(Intent.CATEGORY_OPENABLE);
            try{ startActivityForResult(Intent.createChooser(pick,"Pilia ang menu photo"),REQ_PHOTO); }
            catch(Exception e){ toast("Walay gallery app nakit-an."); }
        });
        form.addView(uploadPhoto,mw(4,4));
        photoStatusView=tv(isNew?"Photo ma-save pag Add product.":"Photo ma-save pag Save product.",13,false,GRAY);
        form.addView(photoStatusView,mw(2,4));
        photoChoiceBox=col(); photoChoiceBox.setVisibility(View.GONE);
        LinearLayout previewRow=row(); previewRow.setGravity(Gravity.TOP);
        // v5.3: each preview is a big clickable card; tapping the image
        // (or anywhere on the card) selects it. Radios get real IDs and
        // live in one RadioGroup so only ONE can ever be checked
        // (programmatic RadioButtons default to id -1, which made both
        // look selected).
        photoPolCard=col(); photoOrigCard=col();
        for(LinearLayout card:new LinearLayout[]{photoPolCard,photoOrigCard}){
            card.setPadding(dp(8),dp(8),dp(8),dp(8));
            card.setElevation(dp(3));
            LinearLayout.LayoutParams clp=new LinearLayout.LayoutParams(0,ViewGroup.LayoutParams.WRAP_CONTENT,1f);
            card.setLayoutParams(clp);
        }
        LinearLayout.LayoutParams origCardLp=(LinearLayout.LayoutParams)photoOrigCard.getLayoutParams();
        origCardLp.setMargins(dp(12),0,0,0);
        photoPolCheck=tv("✓ Selected",12,true,Color.WHITE);
        photoPolCheck.setBackground(bg(GREEN,999,GREEN,0));
        photoPolCheck.setPadding(dp(10),dp(3),dp(10),dp(3));
        photoOrigCheck=tv("✓ Selected",12,true,Color.WHITE);
        photoOrigCheck.setBackground(bg(GREEN,999,GREEN,0));
        photoOrigCheck.setPadding(dp(10),dp(3),dp(10),dp(3));
        photoPolPreview=new ImageView(this); photoPolPreview.setScaleType(ImageView.ScaleType.CENTER_CROP);
        photoPolPreview.setLayoutParams(new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,dp(140)));
        photoPolPreview.setBackground(bg(Color.parseColor("#FFF7E8"),16,Color.parseColor("#FED7AA"),1));
        photoPolPreview.setClipToOutline(true);
        photoPolPreview.setContentDescription("Polished photo — tap to use polished");
        photoOrigPreview=new ImageView(this); photoOrigPreview.setScaleType(ImageView.ScaleType.CENTER_CROP);
        photoOrigPreview.setLayoutParams(new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,dp(140)));
        photoOrigPreview.setBackground(bg(Color.parseColor("#FFF7E8"),16,Color.parseColor("#FED7AA"),1));
        photoOrigPreview.setClipToOutline(true);
        photoOrigPreview.setContentDescription("Original photo — tap to use original");
        photoPolCard.addView(photoPolCheck,mw(0,6));
        photoPolCard.addView(photoPolPreview);
        photoPolCard.addView(tv("✨ Polished",14,true,GREEN),mw(6,0));
        photoOrigCard.addView(photoOrigCheck,mw(0,6));
        photoOrigCard.addView(photoOrigPreview);
        photoOrigCard.addView(tv("Original enhanced",14,true,INK),mw(6,0));
        previewRow.addView(photoPolCard); previewRow.addView(photoOrigCard);
        photoChoiceBox.addView(previewRow);
        photoChoiceGroup=new RadioGroup(this); photoChoiceGroup.setOrientation(RadioGroup.HORIZONTAL);
        photoPolRadio=new RadioButton(this); photoPolRadio.setId(View.generateViewId());
        photoPolRadio.setText("Use Polished ✨"); photoPolRadio.setTextSize(15);
        photoOrigRadio=new RadioButton(this); photoOrigRadio.setId(View.generateViewId());
        photoOrigRadio.setText("Use Original"); photoOrigRadio.setTextSize(15);
        photoChoiceGroup.addView(photoPolRadio); photoChoiceGroup.addView(photoOrigRadio);
        photoChoiceGroup.setOnCheckedChangeListener((g,checkedId)->{
            if(checkedId==photoPolRadio.getId()) selectPhotoChoice(true,false);
            else if(checkedId==photoOrigRadio.getId()) selectPhotoChoice(false,false);
        });
        photoChoiceBox.addView(photoChoiceGroup,mw(6,0));
        View.OnClickListener pickPolished=v->selectPhotoChoice(true,true);
        View.OnClickListener pickOriginal=v->selectPhotoChoice(false,true);
        photoPolCard.setOnClickListener(pickPolished);
        photoPolPreview.setOnClickListener(pickPolished);
        photoOrigCard.setOnClickListener(pickOriginal);
        photoOrigPreview.setOnClickListener(pickOriginal);
        form.addView(photoChoiceBox,mw(4,6));
        selectPhotoChoice(true,true);
        if(!isNew&&!p.optString("image_url","").isEmpty()){
            Button removePhoto=btn("Remove photo",Color.WHITE,RED);
            removePhoto.setOnClickListener(v->{
                pendingPhotoRemove=true; pendingPhotoOriginal=null; pendingPhotoPolished=null;
                photoCurrentPreview.setVisibility(View.GONE); photoChoiceBox.setVisibility(View.GONE);
                photoStatusView.setText("Photo tangtangon pag Save product.");
            });
            form.addView(removePhoto,mw(2,6));
        }
        LinearLayout newRow=row();
        newRow.addView(tv("NEW! badge  ",15,true,INK));
        Switch newSwitch=new Switch(this); newSwitch.setChecked(!isNew&&isNew(p));
        newRow.addView(newSwitch); form.addView(newRow,mw(8,0));
        LinearLayout activeRow=row();
        activeRow.addView(tv("Active (makita sa menu)  ",15,true,INK));
        Switch active=new Switch(this); active.setChecked(isNew||p.optBoolean("active"));
        activeRow.addView(active); form.addView(activeRow,mw(8,10));
        TextView err=tv("",14,true,RED); form.addView(err);
        Button save=btn(isNew?"Add product":"Save product",ORANGE,Color.WHITE); form.addView(save);
        Button del=null;
        if(!isNew){ del=btn("Delete product",Color.WHITE,RED); form.addView(del,mw(12,0)); }
        ScrollView sc=scroll(form); sc.setBackgroundColor(Color.TRANSPARENT);
        AlertDialog dialog=showAnimated(new AlertDialog.Builder(this).setView(sc)
            .setNegativeButton("Close",null));
        save.setOnClickListener(v->{
            String n=name.getText().toString().trim();
            if(n.isEmpty()){ err.setText("Palihug isulod ang product name."); return; }
            try{
                double pr=Double.parseDouble(price.getText().toString().trim());
                int st=Integer.parseInt(stock.getText().toString().trim());
                if(pr<=0||st<0) throw new NumberFormatException();
                String d=desc.getText().toString().trim();
                String fl=flavors.getText().toString().trim().replaceAll("\\s*,\\s*",", ");
                if(newSwitch.isChecked()) d=(d.isEmpty()?"":d+" • ")+"NEW!";
                if(!fl.isEmpty()) d=(d.isEmpty()?"":d+" • ")+"Flavors: "+fl;
                JSONObject b=new JSONObject();
                b.put("name",n); b.put("category",String.valueOf(cat.getSelectedItem()));
                b.put("price_cents",Math.round(pr*100)); b.put("stock",st);
                b.put("description",d); b.put("active",active.isChecked());
                if(isNew){
                    String slug=n.toLowerCase(Locale.US).replaceAll("[^a-z0-9]+","-")
                        .replaceAll("^-+|-+$","");
                    b.put("sku",slug+"-"+System.currentTimeMillis()%1000000);
                    int maxSort=0;
                    for(JSONObject q:adminProducts) maxSort=Math.max(maxSort,q.optInt("sort_order"));
                    b.put("sort_order",maxSort+1);
                    final String newId=java.util.UUID.randomUUID().toString();
                    b.put("id",newId);
                    api("POST","/rest/v1/botsilog_products",b,true,new Cb(){
                        public void ok(String r){ finishProductSave(newId,"Product added 🎉",dialog); }
                        public void err(String m){ err.setText(m); }
                    });
                }else{
                    api("PATCH","/rest/v1/botsilog_products?id=eq."+p.optString("id"),b,true,new Cb(){
                        public void ok(String r){ finishProductSave(p.optString("id"),"Product saved",dialog); }
                        public void err(String m){ err.setText(m); }
                    });
                }
            }catch(Exception e){ err.setText("Check name, price ug stock."); }
        });
        if(del!=null) del.setOnClickListener(v->new AlertDialog.Builder(this)
            .setMessage("Delete this product? Past orders keep their item names.")
            .setPositiveButton("Delete",(d,w)->
                api("DELETE","/rest/v1/botsilog_products?id=eq."+p.optString("id"),null,true,new Cb(){
                    public void ok(String r){ toast("Product deleted"); dialog.dismiss(); loadAdmin(true); }
                    public void err(String m){ toast(m); }
                })).setNegativeButton("Cancel",null).show());
    }

    /* ------------------------------------------------ menu photos (v5.3)
       Staff upload -> auto professional polish on-device: center-crop
       square, brightness/contrast/saturation, ML Kit subject
       segmentation (free, unbundled model via Google Play services,
       ~200KB app size) removes the background, composited on a clean
       cream/orange Botsilog gradient with soft shadow. Staff picks
       Original (enhanced) vs Polished. Stored in Supabase Storage
       bucket botsilog-images; URL in botsilog_products.image_url.
       Before botsilog-image-setup.sql is run, upload fails gracefully
       with a friendly setup message; menu keeps working. */
    View productThumb(JSONObject p,int sizeDp,int emojiSp){
        FrameLayout box=new FrameLayout(this);
        box.setLayoutParams(new LinearLayout.LayoutParams(dp(sizeDp),dp(sizeDp)));
        box.setBackground(bg(Color.parseColor("#FFF7E8"),Math.min(20,sizeDp/3),Color.parseColor("#FED7AA"),1));
        box.setClipToOutline(true);
        String url=p==null?"":p.optString("image_url","");
        if(url.isEmpty()){
            TextView em=tv(catEmoji(p==null?"":p.optString("category")),emojiSp,false,INK);
            em.setGravity(Gravity.CENTER);
            box.addView(em,new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.MATCH_PARENT));
        }else{
            ImageView iv=new ImageView(this);
            iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
            box.addView(iv,new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.MATCH_PARENT));
            loadImageInto(url,iv);
        }
        return box;
    }
    void loadImageInto(final String url,final ImageView iv){
        Bitmap cached=imageCache.get(url);
        if(cached!=null){ iv.setImageBitmap(cached); return; }
        io.execute(()->{
            try{
                HttpURLConnection c=(HttpURLConnection)new URL(url).openConnection();
                c.setConnectTimeout(12000); c.setReadTimeout(15000);
                Bitmap bmp=BitmapFactory.decodeStream(c.getInputStream());
                c.disconnect();
                if(bmp!=null){ imageCache.put(url,bmp); ui.post(()->iv.setImageBitmap(bmp)); }
            }catch(Exception ignored){ /* placeholder background stays */ }
        });
    }
    // Exclusive photo choice: radio + card ring + check always agree.
    void selectPhotoChoice(boolean polished,boolean syncRadio){
        pendingUsePolished=polished;
        if(syncRadio&&photoChoiceGroup!=null&&photoPolRadio!=null&&photoOrigRadio!=null){
            int want=polished?photoPolRadio.getId():photoOrigRadio.getId();
            if(photoChoiceGroup.getCheckedRadioButtonId()!=want) photoChoiceGroup.check(want);
        }
        if(photoPolCard!=null) photoPolCard.setBackground(ripple(
            bg(polished?Color.parseColor("#F0FDF4"):Color.WHITE,18,
               polished?GREEN:Color.parseColor("#FED7AA"),polished?3:1),
            Color.argb(45,22,163,74)));
        if(photoOrigCard!=null) photoOrigCard.setBackground(ripple(
            bg(!polished?Color.parseColor("#F0FDF4"):Color.WHITE,18,
               !polished?GREEN:Color.parseColor("#FED7AA"),!polished?3:1),
            Color.argb(45,22,163,74)));
        if(photoPolCheck!=null) photoPolCheck.setVisibility(polished?View.VISIBLE:View.INVISIBLE);
        if(photoOrigCheck!=null) photoOrigCheck.setVisibility(!polished?View.VISIBLE:View.INVISIBLE);
    }
    void setPhotoStatus(String msg){ if(photoStatusView!=null) ui.post(()->photoStatusView.setText(msg)); }
    void processPickedPhoto(final Uri uri){
        setPhotoStatus("✨ Polishing photo… enhance + crop");
        io.execute(()->{
            try{
                Bitmap raw=decodePicked(uri);
                if(raw==null) throw new Exception("decode");
                final Bitmap enhanced=enhanceSquare(raw);
                pendingPhotoOriginal=enhanced; pendingPhotoRemove=false;
                ui.post(()->{
                    if(photoOrigPreview!=null) photoOrigPreview.setImageBitmap(enhanced);
                    if(photoChoiceBox!=null) photoChoiceBox.setVisibility(View.VISIBLE);
                });
                setPhotoStatus("✨ Removing background… first time may download the free ML Kit model via Play services");
                segmentForeground(raw,new Cb(){
                    public void ok(String ignored){}
                    public void err(String m){}
                },enhanced);
            }catch(Exception e){
                setPhotoStatus("⚠️ Dili mabasa ang photo. Sulayi lain nga picture.");
            }
        });
    }
    Bitmap decodePicked(Uri uri) throws Exception{
        BitmapFactory.Options bounds=new BitmapFactory.Options();
        bounds.inJustDecodeBounds=true;
        try(InputStream in=getContentResolver().openInputStream(uri)){
            BitmapFactory.decodeStream(in,null,bounds);
        }
        int sample=1;
        while(bounds.outWidth/sample>1400||bounds.outHeight/sample>1400) sample*=2;
        BitmapFactory.Options opts=new BitmapFactory.Options();
        opts.inSampleSize=sample;
        Bitmap bmp;
        try(InputStream in=getContentResolver().openInputStream(uri)){
            bmp=BitmapFactory.decodeStream(in,null,opts);
        }
        if(bmp==null) return null;
        try(InputStream in=getContentResolver().openInputStream(uri)){
            ExifInterface exif=new ExifInterface(in);
            int o=exif.getAttributeInt(ExifInterface.TAG_ORIENTATION,ExifInterface.ORIENTATION_NORMAL);
            int deg=o==ExifInterface.ORIENTATION_ROTATE_90?90:o==ExifInterface.ORIENTATION_ROTATE_180?180:
                o==ExifInterface.ORIENTATION_ROTATE_270?270:0;
            if(deg!=0){
                Matrix m=new Matrix(); m.postRotate(deg);
                bmp=Bitmap.createBitmap(bmp,0,0,bmp.getWidth(),bmp.getHeight(),m,true);
            }
        }catch(Exception ignored){}
        return bmp;
    }
    Bitmap enhanceSquare(Bitmap src){
        int size=900;
        int side=Math.min(src.getWidth(),src.getHeight());
        Bitmap cropped=Bitmap.createBitmap(src,(src.getWidth()-side)/2,(src.getHeight()-side)/2,side,side);
        Bitmap out=Bitmap.createBitmap(size,size,Bitmap.Config.ARGB_8888);
        Canvas canvas=new Canvas(out);
        Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG|Paint.FILTER_BITMAP_FLAG);
        ColorMatrix cm=new ColorMatrix();
        cm.setSaturation(1.24f);
        float contrast=1.11f, brightness=10f;
        ColorMatrix cb=new ColorMatrix(new float[]{
            contrast,0,0,0,brightness, 0,contrast,0,0,brightness,
            0,0,contrast,0,brightness, 0,0,0,1,0});
        cm.postConcat(cb);
        paint.setColorFilter(new ColorMatrixColorFilter(cm));
        canvas.drawBitmap(cropped,null,new RectF(0,0,size,size),paint);
        return out;
    }
    void segmentForeground(final Bitmap raw,Cb ignored,final Bitmap enhanced){
        try{
            SubjectSegmenterOptions options=new SubjectSegmenterOptions.Builder()
                .enableForegroundBitmap().build();
            final SubjectSegmenter segmenter=SubjectSegmentation.getClient(options);
            segmenter.process(InputImage.fromBitmap(raw,0))
                .addOnSuccessListener(result->{
                    Bitmap fg=result.getForegroundBitmap();
                    if(fg==null){ photoPolishFallback(enhanced); segmenter.close(); return; }
                    io.execute(()->{
                        final Bitmap polished=compositePolished(fg);
                        pendingPhotoPolished=polished;
                        ui.post(()->{
                            if(photoPolPreview!=null) photoPolPreview.setImageBitmap(polished);
                            if(photoChoiceBox!=null) photoChoiceBox.setVisibility(View.VISIBLE);
                        });
                        setPhotoStatus("✅ Polished! Pilia Original or Polished, dayon Save product.");
                        segmenter.close();
                    });
                })
                .addOnFailureListener(e->{ photoPolishFallback(enhanced); segmenter.close(); });
        }catch(Exception e){ photoPolishFallback(enhanced); }
    }
    void photoPolishFallback(Bitmap enhanced){
        pendingPhotoPolished=enhanced;
        ui.post(()->{
            if(photoPolPreview!=null) photoPolPreview.setImageBitmap(enhanced);
            if(photoChoiceBox!=null) photoChoiceBox.setVisibility(View.VISIBLE);
        });
        setPhotoStatus("⚠️ Background removal wala ni-work ani nga photo/device (model basin nag-download pa) — enhanced original ang gamiton. Pwede ra gihapon Save, or sulayi balik / sa website.");
    }
    Bitmap compositePolished(Bitmap fgRaw){
        // v5.3: clean alpha fringe/halo + specks, crop to subject bbox,
        // zoom so subject fills ~87% of frame, shadow hugging its base.
        int size=900;
        Bitmap fg=fgRaw;
        int maxDim=1000;
        if(Math.max(fg.getWidth(),fg.getHeight())>maxDim){
            float sc=(float)maxDim/Math.max(fg.getWidth(),fg.getHeight());
            fg=Bitmap.createScaledBitmap(fg,Math.max(1,Math.round(fg.getWidth()*sc)),
                Math.max(1,Math.round(fg.getHeight()*sc)),true);
        }
        int w=fg.getWidth(),h=fg.getHeight();
        int[] px=new int[w*h];
        fg.getPixels(px,0,w,0,0,w,h);
        int[] alpha=new int[w*h];
        for(int i=0;i<w*h;i++){
            int a=Color.alpha(px[i]);
            alpha[i]=a<30?0:Math.min(255,Math.round((a-30)*1.45f));
        }
        int[] eroded=alpha.clone();
        for(int y=1;y<h-1;y++) for(int x=1;x<w-1;x++){
            int idx=y*w+x; if(alpha[idx]==0) continue;
            int mn=Math.min(Math.min(alpha[idx-1],alpha[idx+1]),
                            Math.min(alpha[idx-w],alpha[idx+w]));
            if(mn<36) eroded[idx]=Math.round(alpha[idx]*0.45f);
            else if(mn<110) eroded[idx]=Math.round(alpha[idx]*0.78f);
        }
        long[] rowMass=new long[h],colMass=new long[w]; long total=0;
        for(int i=0;i<w*h;i++) if(eroded[i]>40){
            rowMass[i/w]+=eroded[i]; colMass[i%w]+=eroded[i]; total+=eroded[i];
        }
        int y0=0,y1=h-1,x0=0,x1=w-1; long acc=0,cut=(long)(total*0.0008);
        while(y0<y1&&acc+rowMass[y0]<=cut){ acc+=rowMass[y0]; y0++; }
        acc=0; while(y1>y0&&acc+rowMass[y1]<=cut){ acc+=rowMass[y1]; y1--; }
        acc=0; while(x0<x1&&acc+colMass[x0]<=cut){ acc+=colMass[x0]; x0++; }
        acc=0; while(x1>x0&&acc+colMass[x1]<=cut){ acc+=colMass[x1]; x1--; }
        for(int i=0;i<w*h;i++)
            px[i]=Color.argb(eroded[i],Color.red(px[i]),Color.green(px[i]),Color.blue(px[i]));
        Bitmap cleaned=Bitmap.createBitmap(px,w,h,Bitmap.Config.ARGB_8888);
        int padX=Math.max(2,Math.round((x1-x0+1)*0.015f));
        int padY=Math.max(2,Math.round((y1-y0+1)*0.015f));
        int bx=Math.max(0,x0-padX),by=Math.max(0,y0-padY);
        int bw=Math.min(w-bx,x1-x0+1+padX*2),bh=Math.min(h-by,y1-y0+1+padY*2);
        Bitmap subject=Bitmap.createBitmap(cleaned,bx,by,bw,bh);

        Bitmap out=Bitmap.createBitmap(size,size,Bitmap.Config.ARGB_8888);
        Canvas canvas=new Canvas(out);
        Paint bgPaint=new Paint(Paint.ANTI_ALIAS_FLAG);
        bgPaint.setShader(new LinearGradient(0,0,size,size,
            new int[]{Color.parseColor("#FFF7E8"),Color.parseColor("#FFE8C2"),Color.parseColor("#FDBA74")},
            new float[]{0f,0.55f,1f},Shader.TileMode.CLAMP));
        canvas.drawRect(0,0,size,size,bgPaint);
        Paint glow=new Paint(Paint.ANTI_ALIAS_FLAG);
        glow.setShader(new RadialGradient(size/2f,size*0.42f,size*0.62f,
            Color.argb(215,255,255,255),Color.argb(0,255,255,255),Shader.TileMode.CLAMP));
        canvas.drawRect(0,0,size,size,glow);
        float maxSide=size*0.87f;
        float scale=Math.min(maxSide/bw,maxSide/bh);
        float dw=bw*scale,dh=bh*scale;
        float left=(size-dw)/2f, top=(size-dh)/2f-size*0.01f;
        Paint shadow=new Paint(Paint.ANTI_ALIAS_FLAG);
        shadow.setColor(Color.argb(61,124,45,18));
        shadow.setMaskFilter(new android.graphics.BlurMaskFilter(20,android.graphics.BlurMaskFilter.Blur.NORMAL));
        float shW=Math.max(size*0.20f,dw*0.80f), shH=Math.max(22f,size*0.056f);
        float shCy=top+dh+size*0.012f;
        canvas.drawOval(new RectF(size/2f-shW/2f,shCy-shH/2f,size/2f+shW/2f,shCy+shH/2f),shadow);
        Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG|Paint.FILTER_BITMAP_FLAG);
        ColorMatrix cm=new ColorMatrix(); cm.setSaturation(1.24f);
        float contrast=1.11f,brightness=10f;
        cm.postConcat(new ColorMatrix(new float[]{
            contrast,0,0,0,brightness, 0,contrast,0,0,brightness,
            0,0,contrast,0,brightness, 0,0,0,1,0}));
        paint.setColorFilter(new ColorMatrixColorFilter(cm));
        canvas.drawBitmap(subject,null,new RectF(left,top,left+dw,top+dh),paint);
        return out;
    }
    void finishProductSave(final String productId,final String okMsg,final AlertDialog dialog){
        final Bitmap chosen=pendingUsePolished&&pendingPhotoPolished!=null?pendingPhotoPolished:pendingPhotoOriginal;
        if(pendingPhotoRemove){
            try{
                JSONObject b=new JSONObject(); b.put("image_url",JSONObject.NULL);
                api("PATCH","/rest/v1/botsilog_products?id=eq."+productId,b,true,new Cb(){
                    public void ok(String r){ toast(okMsg+" · photo removed"); dialog.dismiss(); loadAdmin(true); loadProducts(); }
                    public void err(String m){ toast(okMsg+", pero photo wala natangtang: "+photoSetupHint(m)); dialog.dismiss(); loadAdmin(true); }
                });
            }catch(Exception e){ toast(okMsg); dialog.dismiss(); loadAdmin(true); }
            return;
        }
        if(chosen==null){ toast(okMsg); dialog.dismiss(); loadAdmin(true); loadProducts(); return; }
        setPhotoStatus("📤 Uploading polished photo…");
        io.execute(()->{
            try{
                ByteArrayOutputStream baos=new ByteArrayOutputStream();
                chosen.compress(Bitmap.CompressFormat.JPEG,88,baos);
                String path=productId+"/"+System.currentTimeMillis()+".jpg";
                HttpURLConnection c=(HttpURLConnection)new URL(
                    SUPABASE_URL+"/storage/v1/object/botsilog-images/"+path).openConnection();
                c.setRequestMethod("POST"); c.setConnectTimeout(15000); c.setReadTimeout(30000);
                c.setRequestProperty("apikey",ANON_KEY);
                c.setRequestProperty("Authorization","Bearer "+(accessToken!=null?accessToken:ANON_KEY));
                c.setRequestProperty("Content-Type","image/jpeg");
                c.setRequestProperty("x-upsert","true");
                c.setDoOutput(true);
                try(OutputStream os=c.getOutputStream()){ os.write(baos.toByteArray()); }
                int code=c.getResponseCode();
                String text=readAll(code>=200&&code<300?c.getInputStream():c.getErrorStream());
                c.disconnect();
                if(code<200||code>=300) throw new Exception(text.isEmpty()?"upload failed "+code:text);
                final String url=SUPABASE_URL+"/storage/v1/object/public/botsilog-images/"+path;
                ui.post(()->{
                    try{
                        JSONObject b=new JSONObject(); b.put("image_url",url);
                        api("PATCH","/rest/v1/botsilog_products?id=eq."+productId,b,true,new Cb(){
                            public void ok(String r){ toast(okMsg+" + photo saved 📸"); dialog.dismiss(); loadAdmin(true); loadProducts(); }
                            public void err(String m){ toast(okMsg+", pero photo wala: "+photoSetupHint(m)); dialog.dismiss(); loadAdmin(true); }
                        });
                    }catch(Exception e){ toast(okMsg); dialog.dismiss(); loadAdmin(true); }
                });
            }catch(final Exception e){
                ui.post(()->{ toast(okMsg+", pero photo wala: "+photoSetupHint(e.getMessage()));
                    dialog.dismiss(); loadAdmin(true); });
            }
        });
    }
    String photoSetupHint(String m){
        String s=m==null?"":m;
        if(s.toLowerCase(Locale.US).matches(".*(bucket|image_url|schema cache|column|not found|404).*"))
            return "run botsilog-image-setup.sql once in Supabase SQL Editor, then upload again.";
        return s;
    }
    void renderAdminCustomers(){
        if(adminCustomers.isEmpty()){ adminContent.addView(tv("Walay customers pa.",15,false,GRAY)); return; }
        for(JSONObject c:adminCustomers){
            int orders=0;
            for(JSONObject o:adminOrders) if(c.optString("id").equals(o.optString("customer_id"))) orders++;
            LinearLayout card=adminCard();
            card.addView(tv(c.optString("name"),16,true,INK));
            card.addView(tv(c.optString("phone")+
                (c.optString("address").isEmpty()?"":" · "+c.optString("address"))+
                " · "+orders+" order(s)",13,false,GRAY));
            Button del=btn("Delete customer",Color.WHITE,RED);
            del.setOnClickListener(v->new AlertDialog.Builder(this)
                .setMessage("Delete customer "+c.optString("name")+
                    "? Their past orders will stay, only the customer record is removed.")
                .setPositiveButton("Delete",(d,w)->
                    api("DELETE","/rest/v1/botsilog_customers?id=eq."+c.optString("id"),null,true,new Cb(){
                        public void ok(String r){ toast("Customer deleted"); loadAdmin(true); }
                        public void err(String m){ toast("Could not delete customer: "+m); }
                    })).setNegativeButton("Cancel",null).show());
            card.addView(del,mw(8,0));
            adminContent.addView(card,mw(8,0));
        }
    }
}
