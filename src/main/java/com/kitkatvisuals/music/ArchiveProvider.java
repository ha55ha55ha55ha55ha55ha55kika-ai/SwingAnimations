package com.kitkatvisuals.music;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

/**
 * Internet Archive (archive.org): полные треки без ключа и без регистрации. Здесь живут живые записи, общественное достояние
 * и независимые артисты; популярной коммерческой музыки там нет. Поиск идёт в два шага: advancedsearch находит записи,
 * затем для каждой параллельно читаются metadata (список файлов) и берутся mp3 с длительностью.
 * Формат ответов archive.org описан по документации и памяти и в игре не проверялся: если схема другая, поиск вернёт пусто или ошибку.
 */
public final class ArchiveProvider implements MusicProvider {
    private static final int ITEMS = 12;
    private static final int PER_ITEM = 5;
    private static final int MAX_TRACKS = 30;

    @Override public String name() { return "Archive"; }

    @Override public String keyLabel() { return null; }

    @Override public boolean keyRequired() { return false; }

    @Override public String keyHelp() { return ""; }

    @Override public String note() { return "Full tracks, no setup (archive.org: live, public domain)"; }

    @Override
    public List<Track> search(String query, String key) throws IOException {
        String clean = query.replaceAll("[^\\p{L}\\p{N} ]+", " ").replaceAll("\\s+", " ").trim();
        if (clean.isEmpty()) return List.of();
        String url = "https://archive.org/advancedsearch.php?q=" + Http.enc("(" + clean + ") AND mediatype:audio")
                + "&fl%5B%5D=identifier&fl%5B%5D=title&fl%5B%5D=creator&sort%5B%5D=downloads+desc&rows=" + ITEMS + "&page=1&output=json";
        JsonObject root = JsonParser.parseString(Http.get(url)).getAsJsonObject();
        JsonArray docs = root.has("response") && root.get("response").isJsonObject()
                && root.getAsJsonObject("response").has("docs") && root.getAsJsonObject("response").get("docs").isJsonArray()
                ? root.getAsJsonObject("response").getAsJsonArray("docs") : new JsonArray();

        ExecutorService pool = Executors.newFixedThreadPool(6, r -> {
            Thread t = new Thread(r, "kitkat-archive");
            t.setDaemon(true);
            return t;
        });
        List<Track> out = new ArrayList<>();
        try {
            List<Future<List<Track>>> jobs = new ArrayList<>();
            for (JsonElement el : docs) {
                if (!el.isJsonObject()) continue;
                JsonObject d = el.getAsJsonObject();
                String id = text(d.get("identifier"));
                if (id.isEmpty()) continue;
                String creator = text(d.get("creator"));
                jobs.add(pool.submit(() -> tracksOf(id, creator)));
            }
            for (Future<List<Track>> job : jobs) {
                try {
                    out.addAll(job.get(15, TimeUnit.SECONDS));
                } catch (Exception ignored) {
                    // одна недоступная запись не должна ломать весь поиск
                }
                if (out.size() >= MAX_TRACKS) break;
            }
        } finally {
            pool.shutdownNow();
        }
        return out.size() > MAX_TRACKS ? new ArrayList<>(out.subList(0, MAX_TRACKS)) : out;
    }

    /** mp3-файлы одной записи (до PER_ITEM штук). */
    private static List<Track> tracksOf(String id, String itemCreator) throws IOException {
        JsonObject meta = JsonParser.parseString(Http.get("https://archive.org/metadata/" + Http.enc(id))).getAsJsonObject();
        JsonArray files = meta.has("files") && meta.get("files").isJsonArray() ? meta.getAsJsonArray("files") : new JsonArray();
        List<Track> out = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (JsonElement el : files) {
            if (out.size() >= PER_ITEM) break;
            if (!el.isJsonObject()) continue;
            JsonObject f = el.getAsJsonObject();
            String name = text(f.get("name"));
            String lower = name.toLowerCase();
            String format = text(f.get("format"));
            if (!lower.endsWith(".mp3") || format.contains("64Kbps") || lower.contains("_64kb")) continue;
            String title = text(f.get("title"));
            if (title.isEmpty()) {
                String base = name.substring(name.lastIndexOf('/') + 1);
                title = base.substring(0, base.length() - 4);
            }
            int dur = parseLength(text(f.get("length")));
            if (!seen.add(title.toLowerCase() + "|" + dur)) continue;
            String artist = text(f.get("creator"));
            if (artist.isEmpty()) artist = text(f.get("artist"));
            if (artist.isEmpty()) artist = itemCreator;
            if (artist.isEmpty()) artist = "Internet Archive";
            String stream = "https://archive.org/download/" + Http.enc(id) + "/" + encodePath(name);
            out.add(new Track(id + "/" + name, title, artist, dur, stream, "Archive"));
        }
        return out;
    }

    /** Кодирует путь файла по сегментам: пробелы как %20, слэши остаются. */
    private static String encodePath(String path) {
        StringBuilder sb = new StringBuilder();
        for (String seg : path.split("/", -1)) {
            if (sb.length() > 0) sb.append('/');
            sb.append(URLEncoder.encode(seg, StandardCharsets.UTF_8).replace("+", "%20"));
        }
        return sb.toString();
    }

    /** «215.17» или «3:35» или «1:02:03» в секунды; 0, если не разобрать. */
    private static int parseLength(String s) {
        try {
            if (s.contains(":")) {
                int total = 0;
                for (String part : s.split(":")) total = total * 60 + (int) Double.parseDouble(part);
                return total;
            }
            return s.isEmpty() ? 0 : (int) Math.round(Double.parseDouble(s));
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    /** Строка из поля, которое archive.org может отдать и строкой, и массивом строк. */
    private static String text(JsonElement e) {
        if (e == null || e.isJsonNull()) return "";
        if (e.isJsonArray()) {
            JsonArray a = e.getAsJsonArray();
            return a.size() == 0 ? "" : text(a.get(0));
        }
        return e.isJsonPrimitive() ? e.getAsString() : "";
    }
}
