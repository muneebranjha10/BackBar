// Adapted for LiquidBar from Glass Cover 1.4 under Apache-2.0. See assets/licenses/GlassCover.txt.
package com.backbar.crystal.center;

import android.app.Activity;
import android.content.*;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.view.*;
import android.widget.*;
import java.io.*;

public class CenterSettings extends Activity {
    private Editor editor;
    private CoverView preview;
    private LinearLayout column;
    private float dp;
    private int px(float v) { return (int)(v * dp); }
    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        dp = getResources().getDisplayMetrics().density;
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(0xFF07090F);
        scroll.setFitsSystemWindows(true);
        column = new LinearLayout(this);
        column.setOrientation(LinearLayout.VERTICAL);
        column.setPadding(px(18), px(18), px(18), px(32));
        scroll.addView(column);
        setContentView(scroll);

        text("Notification Center", 28);
        text("Pull down from the top left on Home or in an app. On Home the dock and icons animate as you close.", 14);
        preview = new CoverView(this, new CoverView.Host() {
            public void closed() { preview.setVisibility(View.GONE); }
            public void open(CoverView.Note n) { }
            public void dismiss(CoverView.Note n) { }
            public void torch() { }
            public void camera() { }
        });
        CoverView.Note sample = new CoverView.Note();
        sample.title = "Messages"; sample.text = "See you at eight?"; sample.when = "now";
        preview.notes.add(sample);
        preview.cfg = Cfg.read(Store.get(this));
        preview.images(null, null);
        new Thread(() -> {
            try {
                File photo = com.backbar.crystal.data.source.PinWallpaperAsset.INSTANCE.file(this);
                BitmapFactory.Options opts = new BitmapFactory.Options();
                opts.inSampleSize = 2;
                Bitmap image = BitmapFactory.decodeFile(photo.getAbsolutePath(),opts);
                if (image != null) runOnUiThread(() -> {
                    if (!isDestroyed()) preview.images(image,null);
                });
            } catch (RuntimeException ignored) { /* keep the sample */ }
        }).start();
        preview.setClipToOutline(true);
        preview.setOutlineProvider(new ViewOutlineProvider() {
            public void getOutline(View v, Outline o) { o.setRoundRect(0, 0, v.getWidth(), v.getHeight(), 36 * dp); }
        });
        preview.setEnabled(false);
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(px(260), px(563));
        plp.gravity = Gravity.CENTER_HORIZONTAL;
        plp.setMargins(0, px(14), 0, px(14));
        column.addView(preview, plp);
        preview.showOpen();

        Cfg c = preview.cfg;
        editor = new Editor(this, preview.cfg, new Editor.Listener() {
            public void change(String key, Object value) {
                Store.set(CenterSettings.this, key, value);
                editor.post(() -> changed());
            }
            public void pick(boolean image) {
                startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), 20);
            }
        });
        column.addView(editor);

        
        slider("Sheet tint", "tint", c.tint);
        slider("Animation speed", "speed", c.speed);
        slider("Left pull area (% of width)", "zone", c.zone);

    }
    @Override protected void onResume() {
        super.onResume();
        changed();
    }
    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request,result,data);
        if (request != 20 || result != RESULT_OK || data == null || data.getData() == null) return;
        new Thread(() -> {
            try {
                Store.importFont(this, data.getData());
                runOnUiThread(() -> { if (!isDestroyed()) changed(); });
            } catch (Exception e) {
                runOnUiThread(() -> Toast.makeText(this,"Choose a valid TTF or OTF under 4 MB",Toast.LENGTH_SHORT).show());
            }
        }).start();
    }

    private void text(String s, int size) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(size);
        t.setTextColor(Color.WHITE);
        t.setPadding(0, px(10), 0, px(6));
        column.addView(t);
    }

    private void changed() {
        preview.cfg = Cfg.read(Store.get(this));
        preview.custom = Store.font(this, preview.cfg.font);
        
        preview.showOpen();
        editor.update(preview.cfg);
    }

    private void put(String key, int v) { Store.set(this, key, v); changed(); }

    private void toggle(String label, String key, boolean on) {
        Switch s = new Switch(this);
        s.setText(label);
        s.setTextColor(Color.WHITE);
        s.setChecked(on);
        s.setPadding(0, px(10), 0, px(10));
        s.setOnCheckedChangeListener((v, b) -> { Store.set(this, key, b); changed(); });
        column.addView(s);
    }

    private void slider(String label, String key, int value) {
        text(label, 14);
        SeekBar s = new SeekBar(this);
        s.setMax(key.equals("zone") ? 80 : 100);
        if (key.equals("zone")) s.setMin(15);
        s.setProgress(value);
        s.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar b, int p, boolean user) {  }
            public void onStartTrackingTouch(SeekBar b) { }
            public void onStopTrackingTouch(SeekBar b) { put(key,b.getProgress()); }
        });
        column.addView(s);
    }

}
