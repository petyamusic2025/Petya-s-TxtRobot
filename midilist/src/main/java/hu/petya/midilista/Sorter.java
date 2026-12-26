package hu.petya.midilista;

import android.content.ContentResolver;
import android.content.ContentValues;
import android.net.Uri;
import android.os.Environment;
import android.provider.MediaStore;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.*;
import java.util.function.Consumer;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/** A listában szereplő dalok MIDI fájljait kimásolja a ZIP-ből, előadók szerinti mappákba. */
class Sorter {
    private final ContentResolver cr;
    private final Consumer<String> progress;

    Sorter(ContentResolver cr, Consumer<String> progress) {
        this.cr = cr;
        this.progress = progress;
    }

    private static boolean isMidi(String n) {
        String l = n.toLowerCase(Locale.ROOT);
        return l.endsWith(".mid") || l.endsWith(".midi") || l.endsWith(".kar") || l.endsWith(".rmi");
    }

    private static byte[] readAll(InputStream in) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[16384];
        int n;
        while ((n = in.read(buf)) > 0 && out.size() < 20_000_000) out.write(buf, 0, n);
        return out.toByteArray();
    }

    private static String base(String path) {
        return path.substring(path.lastIndexOf('/') + 1);
    }

    private static String safe(String s) {
        s = s.replaceAll("[\\\\/:*?\"<>|\\x00-\\x1f]", " ").replaceAll("\\s+", " ").trim().replaceAll("^\\.+|\\.+$", "");
        return s.length() > 90 ? s.substring(0, 90).trim() : s;
    }

    private void write(String dir, String name, byte[] data) throws IOException {
        ContentValues cv = new ContentValues();
        cv.put(MediaStore.MediaColumns.DISPLAY_NAME, name);
        cv.put(MediaStore.MediaColumns.MIME_TYPE, name.endsWith(".txt") ? "text/plain" : "application/octet-stream");
        cv.put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOCUMENTS + "/" + dir + "/");
        Uri uri = cr.insert(MediaStore.Files.getContentUri("external"), cv);
        if (uri == null) throw new IOException("Nem hozható létre: " + name);
        try (OutputStream os = cr.openOutputStream(uri)) {
            os.write(data);
        }
    }

    String run(Uri list, Uri zip) throws Exception {
        try {
            return run(list, zip, StandardCharsets.UTF_8);
        } catch (IllegalArgumentException e) {
            return run(list, zip, Charset.forName("ISO-8859-2"));
        }
    }

    private String run(Uri list, Uri zip, Charset cs) throws Exception {
        List<Matcher.Song> songs;
        try (InputStream in = cr.openInputStream(list)) {
            songs = Matcher.parse(new String(readAll(in), StandardCharsets.UTF_8));
        }
        if (songs.isEmpty()) return "A listában nem találtam „Előadó - Cím” sorokat.";

        // 1. kör: a mentés leíró fájlja (valódi nevek) és a MIDI fájlok
        progress.accept("ZIP beolvasása…");
        List<String> entries = new ArrayList<>();
        Map<String, String> real = new HashMap<>();
        try (ZipInputStream z = new ZipInputStream(cr.openInputStream(zip), cs)) {
            ZipEntry e;
            while ((e = z.getNextEntry()) != null) {
                if (isMidi(e.getName())) entries.add(e.getName());
                else if (base(e.getName()).equals("manifest.json")) {
                    JSONArray a = new JSONObject(new String(readAll(z), StandardCharsets.UTF_8)).optJSONArray("songs");
                    for (int i = 0; a != null && i < a.length(); i++) {
                        JSONObject o = a.getJSONObject(i);
                        real.put(o.optString("id"), o.optString("fname", o.optString("name")));
                    }
                }
            }
        }
        List<String> files = new ArrayList<>(), names = new ArrayList<>();
        for (String en : entries) {
            String file = base(en);
            String r = real.get(file.substring(0, file.lastIndexOf('.')));
            String full = r == null || r.isEmpty() ? file : r;
            if (!isMidi(full)) full += file.substring(file.lastIndexOf('.'));
            files.add(full);
            names.add(full.substring(0, full.lastIndexOf('.')));
        }

        progress.accept("Egyeztetés: " + songs.size() + " dal, " + names.size() + " MIDI…");
        Matcher.match(songs, names);

        String root = "MIDI_rendezett_" + new SimpleDateFormat("yyyy-MM-dd_HH-mm-ss", Locale.ROOT).format(new Date());
        Map<String, List<String[]>> targets = new HashMap<>();   // zip bejegyzés -> {mappa, fájlnév}
        Set<String> used = new HashSet<>();
        StringBuilder missing = new StringBuilder();
        int sure = 0, maybe = 0, miss = 0, total = 0;
        for (Matcher.Song s : songs) {
            boolean ok = !s.sure.isEmpty();
            List<Integer> found = ok ? s.sure : s.maybe;
            if (found.isEmpty()) {
                miss++;
                missing.append(s.artist).append(" - ").append(s.title).append('\n');
                continue;
            }
            if (ok) sure++;
            else maybe++;
            String dir = root + "/" + (ok ? "MEGVAN" : "VALOSZINU") + "/" + safe(s.artist);
            for (int i : found) {
                String file = files.get(i);
                int dot = file.lastIndexOf('.');
                String ext = file.substring(dot).toLowerCase(Locale.ROOT);
                String stem = safe(s.artist + " - " + s.title);
                if (!ok) stem += " [" + safe(file.substring(0, dot)) + "]";
                String name = stem + ext;
                for (int k = 2; !used.add((dir + "/" + name).toLowerCase(Locale.ROOT)); k++) name = stem + " (" + k + ")" + ext;
                targets.computeIfAbsent(entries.get(i), x -> new ArrayList<>()).add(new String[]{dir, name});
                total++;
            }
        }

        // 2. kör: a kiválasztott fájlok kimásolása
        int done = 0, failed = 0;
        try (ZipInputStream z = new ZipInputStream(cr.openInputStream(zip), cs)) {
            ZipEntry e;
            while ((e = z.getNextEntry()) != null) {
                List<String[]> t = targets.get(e.getName());
                if (t == null) continue;
                byte[] data = readAll(z);
                for (String[] target : t) {
                    try {
                        write(target[0], target[1], data);
                        done++;
                    } catch (Exception x) {
                        failed++;
                    }
                    if (done % 20 == 0) progress.accept("Másolás… " + done + " / " + total);
                }
            }
        }
        write(root, "hianyzik.txt", missing.toString().getBytes(StandardCharsets.UTF_8));
        return "Kész!\n\nMegvan: " + sure + " dal\nValószínű: " + maybe + " dal\nHiányzik: " + miss + " dal\n"
                + done + " MIDI fájl átmásolva" + (failed > 0 ? ", " + failed + " hiba" : "")
                + "\n\nHely: Documents/" + root;
    }
}
