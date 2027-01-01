package io.liquidshade;
import android.app.*;
import android.content.Intent;
import android.os.Build;
import java.io.*;
import dalvik.system.PathClassLoader;

/** Isolate the settings Compose runtime from the recovered, optimized panel runtime. */
public final class SettingsFactory extends AppComponentFactory {
    private static Application app;
    private static ClassLoader ui;
    @Override public Application instantiateApplication(ClassLoader cl, String name)
            throws InstantiationException, IllegalAccessException, ClassNotFoundException {
        return app = super.instantiateApplication(cl,name);
    }
    private static synchronized ClassLoader settings(ClassLoader engine) throws IOException {
        if (ui != null) return ui;
        File out = new File(app.getCodeCacheDir(), "settings-ui.apk");
        File tmp = File.createTempFile("settings-", ".apk", app.getCodeCacheDir());
        try (InputStream stream = app.getAssets().open("settings-ui.apk");
             FileOutputStream writer = new FileOutputStream(tmp)) {
            if (!tmp.setReadOnly()) throw new IOException("Read-only mode unavailable");
            byte[] buf=new byte[65536];
            for(int n;(n=stream.read(buf))!=-1;) writer.write(buf,0,n);
        }
        if (!tmp.renameTo(out)) throw new IOException("Cannot install settings resources");
        return ui = new PathClassLoader(out.getPath(),app.getApplicationInfo().nativeLibraryDir,engine.getParent());
    }
    @Override public Activity instantiateActivity(ClassLoader cl,String name,Intent intent)
            throws InstantiationException,IllegalAccessException,ClassNotFoundException {
        if (name.equals("io.liquidshade.MainActivity") && ("io.liquidshade.SHOW_PAIRING".equals(intent.getAction()) || "connect".equals(intent.getStringExtra("screen")))) name="settings.liquid.ControlSettings";
        if (!name.equals("settings.liquid.ControlSettings")) return super.instantiateActivity(cl,name,intent);
        if (Build.VERSION.SDK_INT>=31) {
            try { return super.instantiateActivity(settings(cl),name,intent); }
            catch (Exception | LinkageError e) {android.util.Log.e("ControlSettings","Settings UI unavailable",e);}
        }
        return super.instantiateActivity(cl,"io.liquidshade.MainActivity",intent);
    }

    private static String mode;
    private static java.lang.ref.WeakReference<Activity> host = new java.lang.ref.WeakReference<>(null);
    private static boolean showing;
    public static boolean child(){ return preview() || pairing(); }
    private static void close() {
        Activity a=host.get();
        if (a!=null && !a.isFinishing()) a.getWindow().getDecorView().post(a::finish);
    }
    public static void closePairing(){ if (pairing()) close(); }
    public static void previewState(Object panel) {
        if (!preview()) return;
        if (panel!=null) showing=true;
        else if (showing) close();
    }
    public static void route(Activity a) { host=new java.lang.ref.WeakReference<>(a); showing=false; mode=a.getIntent().getStringExtra("screen"); }
    public static Boolean pairing(){return "connect".equals(mode);}
    public static boolean preview(){return "preview".equals(mode);}
}
