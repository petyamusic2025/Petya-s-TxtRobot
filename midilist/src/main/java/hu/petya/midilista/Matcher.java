package hu.petya.midilista;

import java.text.Normalizer;
import java.util.*;

/** "Előadó - Cím" lista egyeztetése MIDI fájlnevekkel, cím alapján. */
public class Matcher {
    public static final class Song {
        public final String artist, title;
        public final List<Integer> sure = new ArrayList<>(), maybe = new ArrayList<>();
        Song(String a, String t) { artist = a; title = t; }
    }

    private static final Set<String> NOISE = new HashSet<>(Arrays.asList(
            "kar", "karaoke", "mid", "midi", "live", "new", "novo", "feat", "ft", "cover", "remix", "rmx", "verzija", "ver"));
    private static final String CYR = "абвгдђежзијклљмнњопрстћуфхцчџш";
    private static final String[] LAT = {"a", "b", "v", "g", "d", "dj", "e", "z", "z", "i", "j", "k", "l", "lj", "m", "n", "nj",
            "o", "p", "r", "s", "t", "c", "u", "f", "h", "c", "c", "dz", "s"};

    static String fold(String s) {
        s = Normalizer.normalize(s, Normalizer.Form.NFC).toLowerCase(Locale.ROOT);
        StringBuilder b = new StringBuilder();
        for (char c : s.toCharArray()) {
            int i = CYR.indexOf(c);
            b.append(i >= 0 ? LAT[i] : c == 'đ' ? "dj" : String.valueOf(c));
        }
        return Normalizer.normalize(b, Normalizer.Form.NFD).replaceAll("\\p{M}", "").replace("'", "").replace("’", "")
                .replaceAll("[^a-z0-9]+", " ").trim().replace("dj", "d");
    }

    public static List<Song> parse(String text) {
        List<Song> out = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (String raw : text.replace("\uFEFF", "").split("\\r?\\n")) {
            if (raw.startsWith(" ") || raw.startsWith("=")) continue;
            String l = Normalizer.normalize(raw.trim(), Normalizer.Form.NFC);
            int i = l.indexOf(" - ");
            if (l.startsWith("Husnija Mešaljić - Hule - ")) i = "Husnija Mešaljić - Hule".length();
            if (i <= 0 || !seen.add(l)) continue;
            out.add(new Song(l.substring(0, i), l.substring(i + 3)));
        }
        return out;
    }

    private static boolean number(String s) {
        return s.matches("\\d+");
    }

    public static void match(List<Song> songs, List<String> names) {
        Set<String> artTokens = new HashSet<>();
        for (Song s : songs) for (String w : fold(s.artist).split(" ")) if (w.length() > 2) artTokens.add(w);

        int n = names.size();
        String[] folded = new String[n];
        List<List<String>> words = new ArrayList<>(), rests = new ArrayList<>();
        Map<String, List<Integer>> index = new HashMap<>();
        for (int i = 0; i < n; i++) {
            String nm = names.get(i).replace('_', ' ');
            String m = fold(nm.replaceAll("\\([^)]*\\)?|\\[[^\\]]*\\]", " "));
            if (m.isEmpty()) m = fold(nm);
            folded[i] = m;
            List<String> w = Arrays.asList(m.split(" "));
            words.add(w);
            List<String> rest = new ArrayList<>(), noArt = new ArrayList<>();
            for (String t : w) {
                if (NOISE.contains(t) || number(t)) continue;
                rest.add(t);
                if (!artTokens.contains(t)) noArt.add(t);
            }
            rests.add(rest);
            for (String form : new HashSet<>(Arrays.asList(m.replace(" ", ""), String.join("", rest), String.join("", noArt))))
                if (!form.isEmpty()) index.computeIfAbsent(form, k -> new ArrayList<>()).add(i);
        }

        for (Song s : songs) {
            String t = fold(s.title.replaceAll("\\([^)]*\\)?", ""));
            if (t.isEmpty()) t = fold(s.title);
            if (t.isEmpty()) continue;
            String key = t.replace(" ", "");
            Set<String> own = new HashSet<>(Arrays.asList(fold(s.artist).split(" ")));
            TreeSet<Integer> sure = new TreeSet<>(), maybe = new TreeSet<>();
            if (index.containsKey(key)) sure.addAll(index.get(key));
            String phrase = " " + t + " ";
            for (int i = 0; i < n; i++) {
                if (sure.contains(i)) continue;
                StringBuilder j = new StringBuilder();
                for (String x : rests.get(i)) if (!own.contains(x)) j.append(x);
                if (j.toString().equals(key)) {
                    sure.add(i);
                    continue;
                }
                String pm = " " + folded[i] + " ";
                int at = pm.indexOf(phrase);
                if (at < 0) continue;
                String left = pm.substring(0, at) + " " + pm.substring(at + phrase.length());
                boolean allArtists = true, ownArtist = false;
                for (String x : left.trim().split(" +")) {
                    if (x.isEmpty() || NOISE.contains(x) || number(x)) continue;
                    if (!artTokens.contains(x)) allArtists = false;
                    if (own.contains(x)) ownArtist = true;
                }
                if (allArtists || ownArtist) sure.add(i);
                else if (key.length() >= 12) maybe.add(i);
            }
            if (sure.isEmpty()) {
                List<Object[]> close = new ArrayList<>();
                for (String f : index.keySet()) {
                    if (2.0 * Math.min(f.length(), key.length()) / (f.length() + key.length()) < 0.86) continue;
                    double r = 2.0 * common(f, 0, f.length(), key, 0, key.length()) / (f.length() + key.length());
                    if (r >= 0.86) close.add(new Object[]{r, f});
                }
                close.sort((a, b) -> {
                    int c = Double.compare((Double) b[0], (Double) a[0]);
                    return c != 0 ? c : ((String) b[1]).compareTo((String) a[1]);
                });
                for (int k = 0; k < Math.min(3, close.size()); k++) maybe.addAll(index.get((String) close.get(k)[1]));
                if (key.length() > 12)
                    for (Map.Entry<String, List<Integer>> e : index.entrySet())
                        if (e.getKey().length() >= 12 && key.startsWith(e.getKey())) maybe.addAll(e.getValue());
            }
            s.sure.addAll(sure);
            if (sure.isEmpty()) for (int i : maybe) if (s.maybe.size() < 4) s.maybe.add(i);
        }
    }

    /** Egyező karakterek száma (mint a Python difflib). */
    private static int common(String a, int a0, int a1, String b, int b0, int b1) {
        int best = 0, bi = a0, bj = b0;
        int[] row = new int[b1 - b0 + 1];
        for (int i = a0; i < a1; i++) {
            for (int j = b1 - 1; j >= b0; j--) {
                int len = a.charAt(i) == b.charAt(j) ? row[j - b0] + 1 : 0;
                row[j - b0 + 1] = len;
                if (len > best || (len == best && len > 0 && (i - len + 1 < bi || (i - len + 1 == bi && j - len + 1 < bj)))) {
                    best = len;
                    bi = i - len + 1;
                    bj = j - len + 1;
                }
            }
        }
        if (best == 0) return 0;
        return best + common(a, a0, bi, b, b0, bj) + common(a, bi + best, a1, b, bj + best, b1);
    }
}
