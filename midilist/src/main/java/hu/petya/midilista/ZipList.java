package hu.petya.midilista;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.Charset;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.IntConsumer;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/** Kigyűjti a ZIP-ben (és a benne lévő ZIP-ekben) található MIDI/karaoke fájlok nevét. */
public class ZipList {
    public final List<String> midi = new ArrayList<>();
    /** A mentés kis leíró fájljai (json) – ezekben lehetnek a dalok valódi címei. */
    public final StringBuilder extra = new StringBuilder();
    private int entries = 0;

    public void scan(InputStream in, String prefix, Charset cs, IntConsumer progress, int depth) throws IOException {
        ZipInputStream zip = new ZipInputStream(in, cs);
        ZipEntry e;
        while ((e = zip.getNextEntry()) != null) {
            if (e.isDirectory()) continue;
            String name = e.getName();
            String low = name.toLowerCase(Locale.ROOT);
            if (low.endsWith(".mid") || low.endsWith(".midi") || low.endsWith(".kar") || low.endsWith(".rmi")) {
                midi.add(prefix + name);
            } else if (low.endsWith(".zip") && depth < 2) {
                scan(zip, prefix + name + "/", cs, progress, depth + 1);
            } else if (low.endsWith(".json") && extra.length() < 3_000_000) {
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                byte[] buf = new byte[8192];
                int n;
                while (out.size() < 2_000_000 && (n = zip.read(buf)) > 0) out.write(buf, 0, n);
                extra.append("\n--- ").append(prefix).append(name).append(" ---\n")
                        .append(new String(out.toByteArray(), "UTF-8")).append('\n');
            }
            if (++entries % 50 == 0) progress.accept(entries);
        }
    }

    public String text() {
        midi.sort(String.CASE_INSENSITIVE_ORDER);
        StringBuilder sb = new StringBuilder("MIDI fájlok: " + midi.size() + "\n\n");
        for (String s : midi) sb.append(s).append('\n');
        if (extra.length() > 0) sb.append("\n=== LEÍRÓ FÁJLOK ===\n").append(extra);
        return sb.toString();
    }
}
