package com.backbar.crystal.center;

import android.content.Context;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Bundle;
import android.util.AtomicFile;
import java.io.*;

public final class Store {
    private static final String NAME = "center_style";
    public static File fontFile(Context c) { return new File(c.getNoBackupFilesDir(),"center-font"); }
    public static Bundle get(Context c) {
        Bundle b = new Bundle();
        c.getSharedPreferences(NAME,0).getAll().forEach((k,v) -> {
            if (v instanceof Integer) b.putInt(k,(Integer)v);
            if (v instanceof Boolean) b.putBoolean(k,(Boolean)v);
            if (v instanceof String) b.putString(k,(String)v);
        });
        if (fontFile(c).isFile()) b.putStringArray("fonts",new String[]{"Imported"});
        return b;
    }
    static void set(Context c,String key,Object v) {
        android.content.SharedPreferences.Editor e=c.getSharedPreferences(NAME,0).edit();
        if (v instanceof Integer) e.putInt(key,(Integer)v);
        if (v instanceof Boolean) e.putBoolean(key,(Boolean)v);
        if (v instanceof String) e.putString(key,(String)v);
        e.apply();
    }
    static Typeface font(Context c,String name) {
        if (!"Imported".equals(name)) return null;
        try { return new Typeface.Builder(fontFile(c)).build(); }
        catch (RuntimeException e) { return null; }
    }
    static synchronized void importFont(Context c,Uri uri) throws IOException {
        AtomicFile file=new AtomicFile(fontFile(c));
        try(InputStream in=c.getContentResolver().openInputStream(uri)) {
            if (in==null) throw new IOException();
            File temp=File.createTempFile("font",".tmp",c.getCacheDir());
            try {
                try(FileOutputStream out=new FileOutputStream(temp)) {
                    byte[] buf=new byte[16384];
                    int length=0;
                    for(int n;(n=in.read(buf))!=-1;) {
                        if ((length+=n)>4*1024*1024) throw new IOException();
                        out.write(buf,0,n);
                    }
                }
                if(new Typeface.Builder(temp).build()==null) throw new IOException();
                FileOutputStream dest=file.startWrite();
                try(FileInputStream src=new FileInputStream(temp)) {
                    byte[] buf=new byte[16384];
                    for(int n;(n=src.read(buf))!=-1;) dest.write(buf,0,n);
                    file.finishWrite(dest);
                } catch(IOException e) { file.failWrite(dest); throw e; }
                set(c,"font","Imported");
                set(c,"style",Cfg.CUSTOM);
            } finally { temp.delete(); }
        }
    }
}
