package com.sora.browser;

import android.app.Activity;
import android.app.Dialog;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.MediaStore;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStream;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.Executors;

/** V10 helpers: privacy stats/report, QR share card, reader studio JS. */
public final class SoraV14 {
    private SoraV14() {}
    private static SharedPreferences prefs(Context c) { return c.getSharedPreferences("sora", Context.MODE_PRIVATE); }
    private static String day(long t) { return new SimpleDateFormat("yyyyMMdd", Locale.US).format(new Date(t)); }

    // Blocked requests can be frequent: keep only in-memory increments and flush
    // at most every 25 events (plus explicit flush from lifecycle hooks).
    private static int pendingBlocks;
    private static final java.util.HashMap<String,Integer> pendingDomains = new java.util.HashMap<>();
    private static int pendingHttps;

    public static synchronized void recordBlocked(Context c, String host) {
        try {
            pendingBlocks++;
            String h = host == null ? "" : host.toLowerCase(Locale.US).replace("www.", "");
            if (!h.isEmpty()) pendingDomains.put(h, pendingDomains.containsKey(h) ? pendingDomains.get(h)+1 : 1);
            if (pendingBlocks >= 25) flushStats(c);
        } catch (Exception ignored) {}
    }
    public static synchronized void recordHttpsUpgrade(Context c) {
        try { pendingHttps++; if (pendingHttps >= 10) flushStats(c); } catch (Exception ignored) {}
    }
    public static synchronized void flushStats(Context c) {
        if (pendingBlocks == 0 && pendingHttps == 0) return;
        try {
            SharedPreferences p = prefs(c);
            String today = day(System.currentTimeMillis());
            JSONObject days, domains;
            try { days = new JSONObject(p.getString("privacy_days", "{}")); } catch (Exception e) { days = new JSONObject(); }
            try { domains = new JSONObject(p.getString("privacy_domains", "{}")); } catch (Exception e) { domains = new JSONObject(); }
            days.put(today, days.optLong(today, 0) + pendingBlocks);
            // Keep only the last 14 day buckets.
            List<String> old = new ArrayList<>();
            java.util.Iterator<String> it = days.keys();
            long cutoff = System.currentTimeMillis() - 14L*24*3600*1000;
            while (it.hasNext()) { String k = it.next(); try {
                long t = new SimpleDateFormat("yyyyMMdd", Locale.US).parse(k).getTime();
                if (t < cutoff) old.add(k);
            } catch (Exception e) { old.add(k); } }
            for (String k : old) days.remove(k);
            for (Map.Entry<String,Integer> e : pendingDomains.entrySet())
                domains.put(e.getKey(), domains.optLong(e.getKey(), 0) + e.getValue());
            // Cap domain map to top 80 to avoid unbounded prefs growth.
            if (domains.length() > 80) {
                List<String[]> all = sortedDomains(domains);
                JSONObject trimmed = new JSONObject();
                for (int i=0;i<Math.min(80,all.size());i++) trimmed.put(all.get(i)[0], Long.parseLong(all.get(i)[1]));
                domains = trimmed;
            }
            p.edit().putString("privacy_days", days.toString())
                    .putString("privacy_domains", domains.toString())
                    .putLong("privacy_https_upgrades", p.getLong("privacy_https_upgrades",0)+pendingHttps)
                    .apply();
        } catch (Exception ignored) {}
        pendingBlocks = 0; pendingHttps = 0; pendingDomains.clear();
    }
    private static List<String[]> sortedDomains(JSONObject domains) {
        List<String[]> all = new ArrayList<>();
        java.util.Iterator<String> it = domains.keys();
        while (it.hasNext()) { String k=it.next(); all.add(new String[]{k, String.valueOf(domains.optLong(k,0))}); }
        java.util.Collections.sort(all, (a,b)->Long.compare(Long.parseLong(b[1]), Long.parseLong(a[1])));
        return all;
    }
    public static void resetStats(Context c) {
        synchronized (SoraV14.class) { pendingBlocks=0; pendingHttps=0; pendingDomains.clear(); }
        prefs(c).edit().remove("privacy_days").remove("privacy_domains")
                .remove("privacy_https_upgrades").apply();
    }

    static class BarChart extends View {
        final List<String[]> rows; final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        BarChart(Context c, List<String[]> rows) { super(c); this.rows=rows; }
        protected void onMeasure(int w,int h){ setMeasuredDimension(MeasureSpec.getSize(w), Math.round(150*getResources().getDisplayMetrics().density)); }
        protected void onDraw(Canvas cv) {
            super.onDraw(cv);
            if (rows.isEmpty()) { paint.setColor(0x99FFFFFF); paint.setTextSize(13*getResources().getDisplayMetrics().scaledDensity);
                cv.drawText("Abhi tracker data nahi hai", 8, getHeight()/2f, paint); return; }
            long max=1; for(String[] r:rows) max=Math.max(max,Long.parseLong(r[1]));
            float d=getResources().getDisplayMetrics().density, labelW=118*d, rowH=getHeight()/Math.max(1,rows.size());
            paint.setTextSize(11.5f*getResources().getDisplayMetrics().scaledDensity);
            for(int i=0;i<rows.size();i++){
                float y=i*rowH+rowH*0.22f, bh=rowH*0.48f;
                paint.setColor(0xE6FFFFFF);
                String label=rows.get(i)[0]; if(label.length()>18) label=label.substring(0,17)+"…";
                cv.drawText(label,0,y+bh*0.78f,paint);
                float bw=(getWidth()-labelW-58*d)*Long.parseLong(rows.get(i)[1])/max;
                paint.setColor(0xFFF43F5E);
                cv.drawRoundRect(new RectF(labelW,y,labelW+Math.max(8*d,bw),y+bh),bh/2,bh/2,paint);
                paint.setColor(0xFFFFFFFF);
                cv.drawText(rows.get(i)[1],labelW+Math.max(8*d,bw)+7*d,y+bh*0.78f,paint);
            }
        }
    }

    private static int dp(Activity a,int v){return Math.round(v*a.getResources().getDisplayMetrics().density);}
    private static TextView tv(Activity a,String s,float sp,int color,boolean bold){
        TextView t=new TextView(a);t.setText(s);t.setTextSize(sp);t.setTextColor(color);
        if(bold)t.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);return t;
    }
    private static class Sheet{Dialog d;LinearLayout col;}
    private static Sheet sheet(Activity a,String title){
        Dialog d=new Dialog(a); LinearLayout root=new LinearLayout(a);
        root.setOrientation(LinearLayout.VERTICAL); root.setPadding(dp(a,20),dp(a,18),dp(a,20),dp(a,20));
        root.setBackgroundResource(R.drawable.bg_sheet);
        TextView h=tv(a,title,19,0xFFFFFFFF,true); root.addView(h);
        ScrollView sv=new ScrollView(a); LinearLayout col=new LinearLayout(a);
        col.setOrientation(LinearLayout.VERTICAL); sv.addView(col);
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,0,1); lp.topMargin=dp(a,12);
        root.addView(sv,lp); d.setContentView(root);
        if(d.getWindow()!=null){d.getWindow().setBackgroundDrawableResource(android.R.color.transparent);
            d.getWindow().setLayout(-1,-2);d.getWindow().setGravity(Gravity.BOTTOM);
            d.getWindow().addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            d.getWindow().setDimAmount(0.5f);}
        Sheet sh=new Sheet();sh.d=d;sh.col=col;return sh;
    }
    private static TextView btn(Activity a,String s,Runnable r){
        TextView b=tv(a,s,13.5f,0xFFFFFFFF,true);b.setGravity(Gravity.CENTER);
        b.setBackgroundResource(R.drawable.bg_menu_tile);b.setPadding(dp(a,14),dp(a,12),dp(a,14),dp(a,12));
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);lp.topMargin=dp(a,10);b.setLayoutParams(lp);
        b.setOnClickListener(v->{try{v.performHapticFeedback(android.view.HapticFeedbackConstants.KEYBOARD_TAP);}catch(Exception ignored){}r.run();});
        return b;
    }

    public static void showPrivacyReport(Activity a) {
        if (a==null||a.isFinishing()||a.isDestroyed()) return;
        flushStats(a);
        try {
            SharedPreferences p=prefs(a); JSONObject days,domains;
            try{days=new JSONObject(p.getString("privacy_days","{}"));}catch(Exception e){days=new JSONObject();}
            try{domains=new JSONObject(p.getString("privacy_domains","{}"));}catch(Exception e){domains=new JSONObject();}
            long today=days.optLong(day(System.currentTimeMillis()),0), week=0;
            for(int i=0;i<7;i++) week+=days.optLong(day(System.currentTimeMillis()-i*24L*3600*1000),0);
            long all=SoraAdBlocker.get(a).blockedCount();
            double savedMb=all*35.0/1024.0;
            Sheet sh=sheet(a,"Privacy Report"); Dialog d=sh.d; LinearLayout col=sh.col;
            col.addView(tv(a,"Ads & Trackers Blocked",13,0x99FFFFFF,true));
            col.addView(tv(a,"Today  "+today+"    •    7 Days  "+week+"    •    All Time  "+all,16,0xFFFFFFFF,true));
            TextView s=tv(a,String.format(Locale.US,"Estimated data saved: %.1f MB\nHTTPS upgrades: %d",savedMb,p.getLong("privacy_https_upgrades",0)),14,0xE6FFFFFF,false);
            LinearLayout.LayoutParams slp=new LinearLayout.LayoutParams(-1,-2);slp.topMargin=dp(a,12);s.setLayoutParams(slp);col.addView(s);
            TextView h=tv(a,"Top Blocked Tracker Domains",13,0x99FFFFFF,true);
            LinearLayout.LayoutParams hlp=new LinearLayout.LayoutParams(-1,-2);hlp.topMargin=dp(a,18);h.setLayoutParams(hlp);col.addView(h);
            List<String[]> top=sortedDomains(domains); if(top.size()>5)top=new ArrayList<>(top.subList(0,5));
            col.addView(new BarChart(a,top),new LinearLayout.LayoutParams(-1,dp(a,150)));
            col.addView(btn(a,"Reset Stats",()->{resetStats(a);d.dismiss();Toast.makeText(a,"Privacy stats reset ho gaye",Toast.LENGTH_SHORT).show();}));
            d.show();
        } catch(Exception e){Toast.makeText(a,"Privacy Report nahi khula",Toast.LENGTH_SHORT).show();}
    }

    public static Bitmap qrCardBitmap(String title,String url){
        Bitmap qr=SoraQr.encode(url,720); if(qr==null)return null;
        Bitmap out=Bitmap.createBitmap(900,1120,Bitmap.Config.ARGB_8888);
        Canvas c=new Canvas(out); Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setColor(0xFF0B0E17); c.drawRoundRect(new RectF(0,0,900,1120),56,56,p);
        p.setColor(0x59FFFFFF); p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(2);
        c.drawRoundRect(new RectF(2,2,898,1118),54,54,p); p.setStyle(Paint.Style.FILL);
        p.setColor(0xFFFFFFFF); p.setTextAlign(Paint.Align.CENTER); p.setFakeBoldText(true); p.setTextSize(42);
        String t=title==null||title.isEmpty()?"Sora Link":title; if(t.length()>34)t=t.substring(0,33)+"…";
        c.drawText(t,450,92,p);
        p.setFakeBoldText(false);p.setTextSize(30);p.setColor(0xB3FFFFFF);
        String domain=url; try{domain=Uri.parse(url).getHost();}catch(Exception ignored){}
        c.drawText(domain==null?"":domain,450,140,p);
        p.setColor(0xFFFFFFFF); c.drawRoundRect(new RectF(70,180,830,940),36,36,p);
        c.drawBitmap(qr,null,new RectF(90,200,810,920),null);
        p.setColor(0xE6FFFFFF);p.setTextSize(28);c.drawText("Scan with Sora Lens",450,1015,p);
        p.setColor(0x99FFFFFF);p.setTextSize(24);c.drawText("Sora Browser",450,1065,p);
        qr.recycle(); return out;
    }

    public static void showQrShare(Activity a,String title,String url){
        if(a==null||a.isFinishing()||a.isDestroyed()||url==null||!url.startsWith("http")){
            if(a!=null)Toast.makeText(a,"Pehle koi page kholo",Toast.LENGTH_SHORT).show();return;}
        Sheet sh=sheet(a,"Share QR Code");Dialog d=sh.d;LinearLayout col=sh.col;
        ImageView iv=new ImageView(a);iv.setAdjustViewBounds(true);
        col.addView(iv,new LinearLayout.LayoutParams(-1,dp(a,380)));
        final Bitmap[] holder=new Bitmap[1];
        Executors.newSingleThreadExecutor().execute(()->{
            Bitmap b=qrCardBitmap(title,url);holder[0]=b;
            a.runOnUiThread(()->{if(!a.isFinishing()&&!a.isDestroyed()&&b!=null)iv.setImageBitmap(b);});
        });
        col.addView(btn(a,"Save QR to Gallery",()->{
            if(holder[0]==null){Toast.makeText(a,"QR ban raha hai, ek second",Toast.LENGTH_SHORT).show();return;}
            Executors.newSingleThreadExecutor().execute(()->{
                boolean ok=saveBitmap(a,holder[0]);
                a.runOnUiThread(()->Toast.makeText(a,ok?"QR Pictures/Sora me save ho gaya":"QR save nahi hua",Toast.LENGTH_SHORT).show());
            });
        }));
        col.addView(btn(a,"Share Image",()->{
            if(holder[0]==null){Toast.makeText(a,"QR ban raha hai, ek second",Toast.LENGTH_SHORT).show();return;}
            Executors.newSingleThreadExecutor().execute(()->{
                try{
                    File dir=new File(a.getCacheDir(),"share");dir.mkdirs();
                    File f=new File(dir,"sora-qr.png");
                    try(OutputStream os=new FileOutputStream(f)){holder[0].compress(Bitmap.CompressFormat.PNG,100,os);}
                    Uri uri=SoraFileProvider.uriFor(f);
                    Intent i=new Intent(Intent.ACTION_SEND).setType("image/png")
                        .putExtra(Intent.EXTRA_STREAM,uri).putExtra(Intent.EXTRA_TEXT,url)
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                    i.setClipData(android.content.ClipData.newUri(a.getContentResolver(),"Sora QR",uri));
                    a.runOnUiThread(()->{try{a.startActivity(Intent.createChooser(i,"QR share karo"));}
                        catch(Exception e){Toast.makeText(a,"Share app nahi mila",Toast.LENGTH_SHORT).show();}});
                }catch(Exception e){a.runOnUiThread(()->Toast.makeText(a,"Share nahi hua",Toast.LENGTH_SHORT).show());}
            });
        }));
        d.setOnDismissListener(x->{if(holder[0]!=null&&!holder[0].isRecycled())holder[0].recycle();});
        d.show();
    }
    private static boolean saveBitmap(Context c,Bitmap b){
        try{
            String name="Sora-QR-"+System.currentTimeMillis()+".png";
            if(Build.VERSION.SDK_INT>=29){
                ContentValues v=new ContentValues();v.put(MediaStore.Images.Media.DISPLAY_NAME,name);
                v.put(MediaStore.Images.Media.MIME_TYPE,"image/png");
                v.put(MediaStore.Images.Media.RELATIVE_PATH,Environment.DIRECTORY_PICTURES+"/Sora");
                Uri uri=c.getContentResolver().insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI,v);
                if(uri==null)return false;
                try(OutputStream os=c.getContentResolver().openOutputStream(uri)){return os!=null&&b.compress(Bitmap.CompressFormat.PNG,100,os);}
            }else{
                File dir=new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES),"Sora");
                dir.mkdirs();try(OutputStream os=new FileOutputStream(new File(dir,name))){return b.compress(Bitmap.CompressFormat.PNG,100,os);}
            }
        }catch(Exception e){return false;}
    }

    public static String readerStyleJs(Context c){
        SharedPreferences p=prefs(c);
        String theme=p.getString("reader_theme","oled"), font=p.getString("reader_font_family","serif");
        int size=p.getInt("reader_font",19); float spacing=p.getFloat("reader_spacing",1.75f);
        String bg="#000000",fg="#F2F2F7";
        if("smoked".equals(theme)){bg="#10131C";fg="#E6FFFFFF";}
        else if("sepia".equals(theme)){bg="#201812";fg="#F3E2C7";}
        String family="serif".equals(font)?"Georgia,serif":"mono".equals(font)?"monospace":"system-ui,sans-serif";
        return "(function(){var r=document.getElementById('sora-reader');if(!r)return;"
            +"r.style.background='"+bg+"';r.style.color='"+fg+"';r.style.fontFamily='"+family+"';"
            +"r.style.fontSize='"+size+"px';r.style.lineHeight='"+spacing+"';"
            +"document.documentElement.style.background='"+bg+"';document.body.style.background='"+bg+"';})()";
    }
    public static String readerAutoScrollJs(float speed){
        return "(function(){if(window.__soraReaderTimer){clearInterval(window.__soraReaderTimer);window.__soraReaderTimer=null;return 'off';}"
            +"var step="+(speed*1.4f)+";window.__soraReaderTimer=setInterval(function(){window.scrollBy(0,step);"
            +"if(window.innerHeight+window.scrollY>=document.body.scrollHeight-4){clearInterval(window.__soraReaderTimer);window.__soraReaderTimer=null;}},16);"
            +"var stop=function(){if(window.__soraReaderTimer){clearInterval(window.__soraReaderTimer);window.__soraReaderTimer=null;}};"
            +"document.addEventListener('touchstart',stop,{once:true,passive:true});return 'on';})()";
    }
}
