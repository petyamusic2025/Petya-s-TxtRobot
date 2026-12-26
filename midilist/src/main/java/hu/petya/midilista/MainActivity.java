package hu.petya.midilista;

import android.app.Activity;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.provider.MediaStore;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

public class MainActivity extends Activity {
    private TextView info;
    private Button pick, share;
    private Uri saved;
    private Uri songList;
    private Button listBtn, sortBtn;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        int p = (int) (16 * getResources().getDisplayMetrics().density);
        root.setPadding(p, p, p, p);
        pick = new Button(this);
        pick.setText("Csak MIDI névlista készítése");
        pick.setOnClickListener(v -> startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT)
                .addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), 1));
        share = new Button(this);
        share.setText("Lista elküldése");
        share.setEnabled(false);
        share.setOnClickListener(v -> startActivity(Intent.createChooser(new Intent(Intent.ACTION_SEND)
                .setType("text/plain")
                .putExtra(Intent.EXTRA_STREAM, saved)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), "Küldés")));
        info = new TextView(this);
        info.setTextSize(15);
        info.setPadding(0, p, 0, 0);
        info.setText("Rendezés: töltsd be a dallistát (soronként „Előadó - Cím”), majd válaszd ki a mentés ZIP fájlját.");
        listBtn = new Button(this);
        listBtn.setText("1. Dallista betöltése (TXT)");
        listBtn.setOnClickListener(v -> open(2, "text/*"));
        sortBtn = new Button(this);
        sortBtn.setText("2. MIDI ZIP kiválasztása és rendezés");
        sortBtn.setEnabled(false);
        sortBtn.setOnClickListener(v -> open(3, "*/*"));
        root.addView(listBtn);
        root.addView(sortBtn);
        root.addView(pick);
        root.addView(share);
        root.addView(info);
        ScrollView sv = new ScrollView(this);
        sv.addView(root);
        setContentView(sv);
    }

    private void open(int req, String type) {
        startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT)
                .addCategory(Intent.CATEGORY_OPENABLE).setType(type), req);
    }

    private void busy(boolean on) {
        listBtn.setEnabled(!on);
        sortBtn.setEnabled(!on && songList != null);
        pick.setEnabled(!on);
        if (on) getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        else getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    }

    private void sort(Uri zip) {
        busy(true);
        info.setText("Indítás…");
        Uri list = songList;
        new Thread(() -> {
            String msg;
            try {
                if (Build.VERSION.SDK_INT < 29) msg = "Ehhez Android 10 vagy újabb kell.";
                else msg = new Sorter(getContentResolver(), m -> runOnUiThread(() -> info.setText(m))).run(list, zip);
            } catch (Throwable e) {
                msg = "Hiba: " + e.getMessage();
            }
            String m = msg;
            runOnUiThread(() -> {
                info.setText(m);
                busy(false);
            });
        }).start();
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        if (res != RESULT_OK || data == null || data.getData() == null) return;
        if (req == 2) {
            songList = data.getData();
            sortBtn.setEnabled(true);
            info.setText("Dallista betöltve. Most válaszd ki a MIDI ZIP fájlt.");
            return;
        }
        if (req == 3) {
            if (songList != null) sort(data.getData());
            return;
        }
        Uri zip = data.getData();
        pick.setEnabled(false);
        share.setEnabled(false);
        info.setText("Olvasás… (nagy fájlnál eltarthat pár percig)");
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        new Thread(() -> work(zip)).start();
    }

    private ZipList read(Uri zip, Charset cs) throws Exception {
        ZipList list = new ZipList();
        try (InputStream in = getContentResolver().openInputStream(zip)) {
            list.scan(in, "", cs, n -> runOnUiThread(() -> info.setText("Olvasás… " + n + " fájl")), 0);
        }
        return list;
    }

    private void work(Uri zip) {
        String msg;
        Uri out = null;
        try {
            ZipList list;
            try {
                list = read(zip, StandardCharsets.UTF_8);
            } catch (IllegalArgumentException badNames) {
                list = read(zip, Charset.forName("ISO-8859-2"));
            }
            String text = list.text();
            String name = "midi_lista_" + new SimpleDateFormat("HH-mm-ss", Locale.ROOT).format(new Date()) + ".txt";
            if (Build.VERSION.SDK_INT >= 29) {
                ContentResolver cr = getContentResolver();
                ContentValues cv = new ContentValues();
                cv.put(MediaStore.MediaColumns.DISPLAY_NAME, name);
                cv.put(MediaStore.MediaColumns.MIME_TYPE, "text/plain");
                cv.put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOCUMENTS + "/");
                out = cr.insert(MediaStore.Files.getContentUri("external"), cv);
                try (OutputStream os = cr.openOutputStream(out)) {
                    os.write(text.getBytes(StandardCharsets.UTF_8));
                }
                msg = list.midi.size() + " MIDI fájl.\nMentve: Documents/" + name;
            } else {
                msg = "Ehhez Android 10 vagy újabb kell.";
            }
        } catch (Exception e) {
            msg = "Hiba: " + e.getMessage();
        }
        String m = msg;
        Uri u = out;
        runOnUiThread(() -> {
            saved = u;
            info.setText(m);
            pick.setEnabled(true);
            share.setEnabled(u != null);
            getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        });
    }
}
