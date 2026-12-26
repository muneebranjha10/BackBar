package tabs;
import android.app.*;
import android.content.*;
import android.content.pm.*;
import android.graphics.*;
import android.graphics.drawable.*;
import android.net.Uri;
import android.view.*;
import android.widget.*;
import java.util.*;
import java.io.*;

public final class Tabs {
    private static final int INK=0xfff4f7ff, MUTED=0xffb3b5bb, BLUE=0xff82c4ff, PANEL=0xff19191d;
    private final Activity a;
    private final SharedPreferences prefs;
    private final Class<?> store;
    private LinearLayout content;
    private ScrollView scroll;
    private int selected;
    private String query="";
    private final TreeMap<String,String> apps=new TreeMap<>();
    private final HashMap<String,String> labels=new HashMap<>();
    public static void show(Activity a) {
        try { new Tabs(a); }
        catch(Exception ex){android.util.Log.e("LiquidBarTabs","Manager unavailable",ex);
            new AlertDialog.Builder(a).setMessage("Unable to load settings. Please reopen Liquid Bar Tabs.").setPositiveButton("Close",(d,w)->a.finish()).show();}
    }
    Tabs(Activity host) throws Exception {
        a=host;
        store=Class.forName("wi1");
        prefs=(SharedPreferences)store.getMethod("i",Context.class).invoke(null,a);
        try(BufferedReader r=new BufferedReader(new InputStreamReader(a.getAssets().open("xposed_scope")))){
            String p;
            while((p=r.readLine())!=null){
                p=p.trim(); if(p.isEmpty()||p.startsWith("#"))continue;
                String name=p;
                try { ApplicationInfo info=a.getPackageManager().getApplicationInfo(p,0);
                    name=a.getPackageManager().getApplicationLabel(info).toString(); }catch(Exception ignored){}
                if(!name.matches("[ -~]+"))name=p;
                if(p.equals("android"))name="Android system";
                labels.put(p,name);apps.put(name.toLowerCase(Locale.ROOT)+p,p);
            }
        }
        a.setTitle("Liquid Bar Tabs");
        LinearLayout root=box(false);root.setBackgroundColor(Color.BLACK);
        root.setOnApplyWindowInsetsListener((v,i)->{
            Insets x=i.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout()|WindowInsets.Type.ime());
            v.setPadding(x.left+dp(18),x.top+dp(12),x.right+dp(18),x.bottom+dp(12));return i;});
        TextView brand=text("LIQUID BAR TABS",13,BLUE,true);brand.setLetterSpacing(.15f);root.addView(brand);
        TextView title=text("",34,INK,true);title.setPadding(0,dp(5),0,dp(10));root.addView(title);
        scroll=new ScrollView(a);scroll.setVerticalScrollBarEnabled(false);
        content=box(false);scroll.addView(content);root.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
        LinearLayout nav=box(true);nav.setPadding(dp(5),dp(5),dp(5),dp(5));nav.setBackground(bg(0xff212126,32));
        String[] names={"Apps","Settings","About"};
        for(int i=0;i<3;i++){
            final int idx=i;
            TextView item=text(names[i],15,INK,true);item.setGravity(Gravity.CENTER);
            nav.addView(item,new LinearLayout.LayoutParams(0,dp(51),1));
            item.setOnClickListener(v->{
                selected=idx;title.setText(names[idx]);content.removeAllViews();scroll.scrollTo(0,0);
                for(int j=0;j<3;j++){TextView t=(TextView)nav.getChildAt(j);
                    t.setTextColor(j==idx?BLUE:MUTED);t.setBackground(bg(j==idx?0xff07080b:0,26));t.setSelected(j==idx);}
                if(idx==0)apps();else if(idx==1)settings();else about();
                content.setAlpha(.25f);content.setTranslationY(dp(8));content.animate().alpha(1).translationY(0).setDuration(200).start();
            });
        }
        root.addView(nav);a.setContentView(root);root.requestApplyInsets();nav.getChildAt(0).performClick();
        SharedPreferences welcome=a.getSharedPreferences("tabs_welcome",0);
        if(!welcome.getBoolean("seen",false)){
            new AlertDialog.Builder(a,android.R.style.Theme_Material_Dialog_Alert).setTitle("Welcome to Liquid Bar Tabs")
            .setMessage("Created by s23_hype\n\nJoin @s23_hype on Telegram for updates and support.")
            .setPositiveButton("Open Telegram",(d,w)->telegram()).setNegativeButton("Continue",null)
            .setOnDismissListener(d->welcome.edit().putBoolean("seen",true).apply()).show();
        }
    }
    int dp(int v){return Math.round(v*a.getResources().getDisplayMetrics().density);}
    LinearLayout box(boolean row){LinearLayout l=new LinearLayout(a);l.setOrientation(row?0:1);if(row)l.setGravity(Gravity.CENTER_VERTICAL);return l;}
    GradientDrawable bg(int color,int r){GradientDrawable g=new GradientDrawable();g.setColor(color);g.setCornerRadius(dp(r));return g;}
    TextView text(String s,int size,int color,boolean bold){TextView t=new TextView(a);t.setText(s);t.setTextSize(size);t.setTextColor(color);if(bold)t.setTypeface(Typeface.DEFAULT_BOLD);return t;}
    LinearLayout card(){LinearLayout l=box(true);l.setBackground(bg(PANEL,24));l.setPadding(dp(16),dp(14),dp(14),dp(14));l.setMinimumHeight(dp(64));
        LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,-2);p.bottomMargin=dp(11);content.addView(l,p);return l;}
    void note(String s){TextView t=text(s,14,MUTED,false);t.setPadding(dp(5),dp(3),dp(5),dp(17));content.addView(t);}
    void action(String label,Runnable click){LinearLayout l=card();l.addView(text(label,17,BLUE,true),new LinearLayout.LayoutParams(0,-2,1));l.addView(text("›",24,MUTED,true));l.setOnClickListener(v->click.run());}
    void save(String key,Object val){
        try {
            synchronized(store.getDeclaredField("a").get(null)){
                SharedPreferences.Editor e=prefs.edit();
                if(val instanceof Boolean)e.putBoolean(key,(Boolean)val);else e.putFloat(key,(Float)val);
                if(!e.putLong("revision",Math.max(System.currentTimeMillis(),prefs.getLong("revision",0)+1)).commit())throw new IOException();
            }
            store.getMethod("g",Context.class).invoke(null,a.getApplicationContext());
        }catch(Exception e){android.util.Log.e("LiquidBarTabs","Sync failed",e);Toast.makeText(a,"Could not sync. Reopen the app.",1).show();}
    }
    void toggle(String title,String key,boolean def,String pkg){
        LinearLayout l=card();
        if(pkg!=null)try{ImageView icon=new ImageView(a);icon.setImageDrawable(a.getPackageManager().getApplicationIcon(pkg));l.addView(icon,dp(40),dp(40));}catch(Exception ignored){}
        LinearLayout words=box(false);if(l.getChildCount()>0)words.setPadding(dp(10),0,0,0);
        words.addView(text(title,16,INK,true));if(pkg!=null&&!title.equals(pkg))words.addView(text(pkg,12,MUTED,false));
        l.addView(words,new LinearLayout.LayoutParams(0,-2,1));
        Switch sw=new Switch(a);sw.setContentDescription(title);sw.setChecked(prefs.getBoolean(key,def));
        sw.setTrackTintList(new android.content.res.ColorStateList(new int[][]{{android.R.attr.state_checked},{}},new int[]{0xff34c759,0xff59595e}));
        sw.setThumbTintList(android.content.res.ColorStateList.valueOf(Color.WHITE));
        sw.setOnCheckedChangeListener((v,on)->save(key,on));l.addView(sw);l.setOnClickListener(v->sw.toggle());
    }
    void apps(){
        note("Choose the same apps in LSPosed. Reopen each app after changing its switch.");
        EditText search=new EditText(a);search.setSingleLine();search.setTextColor(INK);search.setHintTextColor(MUTED);search.setHint("Search apps or packages");search.setText(query);
        search.setTextSize(16);search.setBackground(null);LinearLayout bar=card();bar.addView(search,new LinearLayout.LayoutParams(0,-2,1));
        TextView clear=text("×",25,BLUE,true);clear.setGravity(Gravity.CENTER);clear.setContentDescription("Clear search");clear.setOnClickListener(v->search.setText(""));bar.addView(clear,dp(42),dp(42));
        int start=content.getChildCount();
        Runnable filter=()->{while(content.getChildCount()>start)content.removeViewAt(start);
            for(String p:apps.values())if((labels.get(p)+" "+p).toLowerCase(Locale.ROOT).contains(query.toLowerCase(Locale.ROOT)))toggle(labels.get(p),"app_"+p,true,p);
            if(content.getChildCount()==start)note("No matching apps");};
        filter.run();search.addTextChangedListener(new android.text.TextWatcher(){
            public void beforeTextChanged(CharSequence s,int i,int j,int k){}
            public void onTextChanged(CharSequence s,int i,int j,int k){}
            public void afterTextChanged(android.text.Editable e){query=e.toString();filter.run();}
        });
    }
    void slider(String title,String key,float def,int limit){
        LinearLayout c=card();c.setOrientation(1);TextView t=text("",16,INK,true);c.addView(t);
        SeekBar b=new SeekBar(a);b.setMax(limit);b.setProgress(Math.round(prefs.getFloat(key,def)));t.setText(title+"  ·  "+b.getProgress());
        b.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
            public void onProgressChanged(SeekBar s,int n,boolean u){t.setText(title+"  ·  "+n);}
            public void onStartTrackingTouch(SeekBar s){}
            public void onStopTrackingTouch(SeekBar s){save(key,(float)s.getProgress());}
        });c.addView(b,-1,dp(48));
    }
    void settings(){
        toggle("Liquid Glass","liquid_glass_enabled",true,null);
        toggle("Solid background","solid_bar_enabled",false,null);
        toggle("Outline","outline_enabled",true,null);
        slider("Blur radius","glass_blur_radius",16,48);
        note("Changes use the original settings store. Restart affected apps to apply them.");
    }
    void telegram(){try{a.startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse("https://t.me/s23_hype")));}catch(Exception e){Toast.makeText(a,"Telegram  @s23_hype",1).show();}}
    void about(){
        LinearLayout c=card();c.setOrientation(1);c.setGravity(Gravity.CENTER);
        ImageView icon=new ImageView(a);icon.setImageDrawable(a.getApplicationInfo().loadIcon(a.getPackageManager()));c.addView(icon,dp(88),dp(88));
        c.addView(text("Liquid Bar Tabs",24,INK,true));c.addView(text("Created by s23_hype",16,BLUE,true));
        action("Telegram  ·  @s23_hype",this::telegram);
        action("Contributors",()->{
            LinearLayout body=box(false);body.setGravity(Gravity.CENTER);body.setPadding(dp(24),dp(16),dp(24),dp(20));
            try(InputStream in=a.getAssets().open("freddy.webp")){
                ImageView photo=new ImageView(a);photo.setImageBitmap(BitmapFactory.decodeStream(in));photo.setScaleType(ImageView.ScaleType.CENTER_CROP);
                photo.setBackground(bg(PANEL,60));photo.setClipToOutline(true);photo.setContentDescription("Freddy");body.addView(photo,dp(112),dp(112));
            }catch(IOException ignored){}
            body.addView(text("Freddy",23,INK,true));
            TextView thanks=text("Freddy, your help made it possible for me to build Liquid Bar Tabs. Thank you so much for being part of it.\n\n— s23_hype",16,INK,false);thanks.setGravity(Gravity.CENTER);thanks.setPadding(0,dp(12),0,0);body.addView(thanks);
            new AlertDialog.Builder(a,android.R.style.Theme_Material_Dialog_Alert).setTitle("Contributors").setView(body).setPositiveButton("Done",null).show();
        });
    }
}
