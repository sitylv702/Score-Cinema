package com.niteowltv.ondemand;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import kotlin.Pair;
import kotlin.Unit;
import kotlin.jvm.functions.Function0;
import org.json.JSONException;
import org.json.JSONObject;

/** Uses the viewer's existing per-episode record and the cinema player's remote-friendly menu. */
public final class EpisodeReturn {
    private static final String START = "_selectedEpisodeStart";
    private EpisodeReturn() {}

    private static JSONObject record(CinemaPlayer host, String entry) {
        try { return new JSONObject(host.episodeSetting("progress:" + entry)); }
        catch (JSONException ignored) { return new JSONObject(); }
    }
    private static boolean watched(CinemaPlayer host, String entry, JSONObject saved) {
        return saved.optBoolean("finished") || "true".equals(host.episodeSetting("watched:" + entry));
    }
    public static String label(CinemaPlayer host, JSONObject ep, String title) {
        JSONObject show = host.episodeShow();
        String ref = show.optString("type") + "|" + show.optString("id") + "|" + ep.optString("id");
        JSONObject progress = record(host, ref);
        if (watched(host, ref, progress)) return title + "   ✓ Watched";
        return progress.optLong("position") > 0 ? title + "   ↩ Return" : title;
    }
    public static void open(CinemaPlayer host, String id, JSONObject episode, String entry) {
        JSONObject saved = record(host, entry);
        long live = host.episodeLivePosition(entry);
        long position = live >= 0 ? live : saved.optLong("position");
        boolean done = watched(host, entry, saved);
        if (position <= 0 && !done) { host.startEpisode(id, episode, entry); return; }
        List<Pair<String, Function0<Unit>>> options = new ArrayList<>();
        Pair<String, Function0<Unit>> restart = choice("Start from beginning", host, id, episode, entry, 0);
        if (done) options.add(restart);
        if (position > 0) {
            long seconds = position / 1000;
            String time = seconds >= 3600
                ? String.format(Locale.US,"%d:%02d:%02d",seconds/3600,(seconds/60)%60,seconds%60)
                : String.format(Locale.US,"%d:%02d",seconds/60,seconds%60);
            options.add(choice("Return · " + time, host, id, episode, entry, position));
        }
        if (!done) options.add(restart);
        host.showEpisodeOptions(options);
    }
    private static Pair<String, Function0<Unit>> choice(String title, CinemaPlayer host, String id, JSONObject item, String ref, long position) {
        return new Pair<>(title, () -> {
            try { item.put(START, position); } catch (JSONException e) { throw new IllegalStateException(e); }
            host.startEpisode(id, item, ref);
            return Unit.INSTANCE;
        });
    }
    static long takeStart(JSONObject item, long fallback) {
        Object chosen = item.remove(START);
        return chosen instanceof Number ? Math.max(0L,((Number)chosen).longValue()) : fallback;
    }
}
