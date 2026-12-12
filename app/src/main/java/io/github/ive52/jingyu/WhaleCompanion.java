package io.github.ive52.jingyu;

import android.app.Activity;
import android.content.*;
import android.content.res.Configuration;
import android.graphics.*;
import android.graphics.drawable.*;
import android.net.Uri;
import android.os.Bundle;
import android.view.View;
import android.webkit.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import org.json.*;

// Both connection modes open this local-only page. Its storage belongs to one identity.
public final class WhaleCompanion extends Activity {
    private static final String ORIGIN = "https://cabin.jingyu.invalid/";
    private String scope;
    private WebView page;
    private SharedPreferences prefs;
    static void open(Activity from, String scope) {
        Intent i=new Intent(from, WhaleCompanion.class).putExtra("scope", scope);
        from.startActivity(i);
    }
    static boolean unreadLetter(Context c,String scope){return data(c,scope).getBoolean("unread",false);}
    static void openLetters(Activity from,String scope){from.startActivity(new Intent(from,WhaleCompanion.class).putExtra("scope",scope).putExtra("tab","letters"));}
    static SharedPreferences data(Context c, String scope) {
        return c.getSharedPreferences("cabin-" + java.util.UUID.nameUUIDFromBytes(scope.getBytes(StandardCharsets.UTF_8)), MODE_PRIVATE);
    }
    static long appearanceVersion(Context c,String scope) { return data(c,scope).getLong("appearance",0); }
    static int accent(Context c,String scope,int base) { return data(c,scope).getInt("tint",base); }
    private static File wall(Context c,String scope) {
        return new File(c.getFilesDir(),"cabin-wall-"+java.util.UUID.nameUUIDFromBytes(scope.getBytes(StandardCharsets.UTF_8))+".jpg");
    }
    static boolean hasWall(Context c,String scope){return wall(c,scope).isFile();}
    static Drawable backdrop(Context c,String scope) {
        File file=wall(c,scope);
        if(file.isFile()) {
            BitmapFactory.Options o=new BitmapFactory.Options();
            o.inSampleSize=1 << data(c,scope).getInt("blur",0);
            Bitmap b=BitmapFactory.decodeFile(file.toString(),o);
            if(b!=null) {BitmapDrawable d=new BitmapDrawable(c.getResources(),b); d.setFilterBitmap(true); return d;}
        }
        return null;
    }
    static void record(Context c,String scope,JSONObject usage) {
        SharedPreferences p=data(c,scope);
        synchronized(p) {
        SharedPreferences.Editor e=p.edit().putLong("requests",p.getLong("requests",0)+1);
        if(usage!=null && usage.has("total_tokens")) {
            e.putLong("tokens",p.getLong("tokens",0)+usage.optLong("total_tokens"));
            e.putLong("metered",p.getLong("metered",0)+1);
        }
        e.apply();
        }
    }
    static JSONArray list(SharedPreferences p,String key) {
        try{return new JSONArray(p.getString(key,"[]"));}catch(JSONException e){throw new IllegalStateException(e);}
    }
    static void add(SharedPreferences p,String key,String text) throws JSONException {
        synchronized(p){
            SharedPreferences.Editor editor=p.edit();
            append(p,editor,key,text);
            editor.apply();
        }
    }
    static void append(SharedPreferences p,SharedPreferences.Editor editor,String key,String text)throws JSONException{
        JSONArray rows=list(p,key);
        JSONObject row=new JSONObject().put("text",text).put("at",System.currentTimeMillis());
        rows.put(row);
        editor.putString(key,rows.toString());
    }
    @Override public void onCreate(Bundle saved) {
        super.onCreate(saved); scope=getIntent().getStringExtra("scope");
        if(scope==null){finish();return;}
        prefs=data(this,scope);
        boolean night=getSharedPreferences("connection",MODE_PRIVATE).getBoolean("dark_system_bars",false);
        int color=night?0xff112633:0xffedf5f8;
        getWindow().setStatusBarColor(color);getWindow().setNavigationBarColor(color);
        getWindow().getDecorView().setSystemUiVisibility(night?0:View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR|View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
        page=new WebView(this);setContentView(page);
        page.setBackgroundColor(color);
        page.getSettings().setJavaScriptEnabled(true);
        page.getSettings().setAllowFileAccess(false);page.getSettings().setAllowContentAccess(false);
        page.getSettings().setBlockNetworkLoads(true);
        page.setWebViewClient(new WebViewClient(){
            @Override public boolean shouldOverrideUrlLoading(WebView w,WebResourceRequest r){return true;}
            @Override public WebResourceResponse shouldInterceptRequest(WebView w,WebResourceRequest r){
                Uri u=r.getUrl();
                if("https".equals(u.getScheme()) && "cabin.jingyu.invalid".equals(u.getHost())) try {
                    switch(u.getPath()){
                        case "/": return asset("index.html","text/html");
                        case "/cabin.js": return asset("cabin.js","application/javascript");
                        case "/cabin.css": return asset("cabin.css","text/css");
                        case "/avatar": return asset("whale.svg","image/svg+xml");
                        case "/wall": if(wall(WhaleCompanion.this,scope).isFile()) return new WebResourceResponse("image/jpeg",null,new FileInputStream(wall(WhaleCompanion.this,scope)));
                    }
                } catch(IOException ignored) {}
                return new WebResourceResponse("text/plain","utf-8",new ByteArrayInputStream(new byte[0]));
            }
        });
        page.addJavascriptInterface(new Controls(),"Cabin");page.loadUrl(ORIGIN);
    }
    private WebResourceResponse asset(String name,String type)throws IOException {
        return new WebResourceResponse(type,"utf-8",getAssets().open("cabin/"+name));
    }
    private final class Controls {
        @JavascriptInterface public String state() throws JSONException {
            JSONObject o=new JSONObject();
            for(String key:new String[]{"journal","memories","posts","thoughts","letters","expenses","wishes","checks"}) o.put(key,list(prefs,key));
            for(String key:new String[]{"time","recall","autoMemory","voiceCards","replyStickers","summarize","thought","post","initiative"}) o.put(key,prefs.getBoolean(key,key.equals("time")||key.equals("recall")||key.equals("voiceCards")||key.equals("replyStickers")||key.equals("summarize")));
            o.put("phone",scope.startsWith("phone:")).put("dark",getSharedPreferences("connection",MODE_PRIVATE).getBoolean("dark_system_bars",false));
            o.put("accent",String.format(Locale.ROOT,"#%06x",prefs.getInt("tint",0xff08718a)&0xffffff)).put("wall",wall(WhaleCompanion.this,scope).isFile());
            o.put("blur",prefs.getInt("blur",0)).put("game",prefs.getString("game","pier")).put("card",prefs.getString("card",""));
            o.put("quietStart",prefs.getInt("quietStart",22)).put("quietEnd",prefs.getInt("quietEnd",8));
            for(String k:new String[]{"requests","tokens","metered"}) o.put(k,prefs.getLong(k,0));
            return o.toString();
        }
        @JavascriptInterface public String localSummary() {
            if(!scope.startsWith("phone:"))return "";
            try(PhoneHistory history=new PhoneHistory(WhaleCompanion.this)){
                return history.profile(Long.parseLong(scope.substring(6))).summary.trim();
            }catch(IllegalArgumentException|android.database.SQLException ignored){return "";}
        }
        @JavascriptInterface public void setting(String key,String val) {
            SharedPreferences.Editor e=prefs.edit();
            switch(key){
                case "tint": if(!val.matches("#[A-Fa-f0-9]{6}"))return; e.putInt(key,Color.parseColor(val));break;
                case "blur": if(!val.matches("[0-5]"))return;e.putInt(key,Integer.parseInt(val));break;
                case "quietStart": case "quietEnd": if(!val.matches("(?:[01]?[0-9]|2[0-3])"))return; e.putInt(key,Integer.parseInt(val));break;
                case "time":case "recall":case "autoMemory":case "voiceCards":case "replyStickers":case "summarize":case "thought":case "post":case "initiative":e.putBoolean(key,Boolean.parseBoolean(val));break;
                case "game":case "card":e.putString(key,val);break;
                default:return;
            }
            if(key.equals("tint")||key.equals("blur")) e.putLong("appearance",prefs.getLong("appearance",0)+1);
            synchronized(prefs){e.apply();}
            if(key.equals("post")||key.equals("initiative")) CabinVisit.schedule(WhaleCompanion.this,scope);
            if(key.equals("initiative")&&Boolean.parseBoolean(val)&&android.os.Build.VERSION.SDK_INT>=33&&checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)!=android.content.pm.PackageManager.PERMISSION_GRANTED)
                runOnUiThread(()->requestPermissions(new String[]{android.Manifest.permission.POST_NOTIFICATIONS},23));
        }
        @JavascriptInterface public void entry(String key,String value) throws JSONException {
            if(Arrays.asList("journal","memories","posts","expenses","wishes","checks").contains(key)&&!value.trim().isEmpty())add(prefs,key,value.trim());
        }
        @JavascriptInterface public void remove(String key,int index){
            if(!Arrays.asList("journal","memories","posts","thoughts","expenses","wishes").contains(key))return;
            synchronized(prefs){
                JSONArray arr=list(prefs,key); arr.remove(index);prefs.edit().putString(key,arr.toString()).apply();
            }
        }
        @JavascriptInterface public String startTab(){
            String tab=getIntent().getStringExtra("tab");
            return "letters".equals(tab)||"journal".equals(tab)||"memories".equals(tab)?tab:"home";
        }
        @JavascriptInterface public void readLetters(){prefs.edit().putBoolean("unread",false).apply();}
        @JavascriptInterface public void photo(){runOnUiThread(()->startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("image/*"),12));}
        @JavascriptInterface public void clearPhoto(){File f=wall(WhaleCompanion.this,scope);if(!f.exists()||f.delete())prefs.edit().putLong("appearance",prefs.getLong("appearance",0)+1).apply();}
        @JavascriptInterface public void close(){runOnUiThread(()->finish());}
    }
    @Override public void onBackPressed(){page.evaluateJavascript("window.back?back():false",v->{if(!"true".equals(v))finish();});}
    @Override protected void onActivityResult(int code,int result,Intent intent){
        super.onActivityResult(code,result,intent);
        if(code!=12||result!=RESULT_OK||intent==null||intent.getData()==null)return;
        Uri u=intent.getData(); File dest=wall(this,scope);
        new Thread(()->{
            try {
                BitmapFactory.Options opts=new BitmapFactory.Options();opts.inJustDecodeBounds=true;
                try(InputStream in=getContentResolver().openInputStream(u)){BitmapFactory.decodeStream(in,null,opts);}
                opts.inSampleSize=1;
                while(Math.max(opts.outWidth,opts.outHeight)/opts.inSampleSize>1920)opts.inSampleSize*=2;
                opts.inJustDecodeBounds=false; Bitmap b;
                try(InputStream in=getContentResolver().openInputStream(u)){b=BitmapFactory.decodeStream(in,null,opts);}
                if(b==null)throw new IOException();
                android.util.AtomicFile af=new android.util.AtomicFile(dest);FileOutputStream out=af.startWrite();
                try{if(!b.compress(Bitmap.CompressFormat.JPEG,87,out))throw new IOException();af.finishWrite(out);}
                catch(IOException ex){af.failWrite(out);throw ex;}finally{b.recycle();}
                prefs.edit().putLong("appearance",prefs.getLong("appearance",0)+1).apply();
                runOnUiThread(()->page.evaluateJavascript("refreshWall()",null));
            }catch(IOException | SecurityException ex){runOnUiThread(()->WhaleDialog.notice(this, "无法读取这张图片，请换一张。"));}
        },"jingyu-wallpaper").start();
    }
}