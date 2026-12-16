package chunkchanger;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.WebSocket;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/** Reads gifts from a TikTok LIVE through Euler Stream's WebSocket. Plain Java, no Minecraft. */
public final class TikTokConnection {
    public interface Listener {
        void status(String text);
        void gift(String user, String gift, int coins);
    }

    public static final String URL = "wss://ws.eulerstream.com";

    private final String address;
    private final Listener listener;
    private final HttpClient http = HttpClient.newHttpClient();
    private final ScheduledExecutorService timer = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "tiktok-punch");
        t.setDaemon(true);
        return t;
    });
    private final Map<String, Integer> streaks = new HashMap<>(); // combo gifts already counted
    private volatile boolean closed;
    private volatile WebSocket socket;

    public TikTokConnection(String base, String handle, String apiKey, Listener listener) {
        this.address = base + "/?uniqueId=" + encode(handle) + "&apiKey=" + encode(apiKey)
            + "&features.bundleEvents=true&features.schemaVersion=v2";
        this.listener = listener;
    }

    private static String encode(String s) {
        return URLEncoder.encode(s, StandardCharsets.UTF_8);
    }

    public void start() {
        timer.execute(this::connect);
    }

    public void stop() {
        closed = true;
        WebSocket open = socket;
        if (open != null) open.abort();
        timer.shutdownNow();
    }

    private void connect() {
        if (closed) return;
        listener.status("Connecting...");
        http.newWebSocketBuilder().buildAsync(URI.create(address), new Reader()).whenComplete((ws, error) -> {
            if (error != null) retry("Could not connect", 15);
        });
    }

    private void retry(String why, int seconds) {
        if (closed) return;
        listener.status(why + ". Retrying in " + seconds + "s");
        timer.schedule(this::connect, seconds, TimeUnit.SECONDS);
    }

    private void ended(int code, String reason) {
        if (closed) return;
        switch (code) {
            case 4400, 4401, 4403 -> listener.status("API key rejected. Check it and press Start again");
            case 4404 -> retry("Not live", 30);
            case 4005 -> retry("LIVE ended", 30);
            case 4429 -> retry("Too many connections", 120);
            default -> retry("Disconnected (" + code + " " + reason + ")", 15);
        }
    }

    private final class Reader implements WebSocket.Listener {
        private final StringBuilder text = new StringBuilder();

        @Override
        public void onOpen(WebSocket ws) {
            socket = ws;
            if (closed) { ws.abort(); return; }
            listener.status("Connected");
            ws.request(1);
        }

        @Override
        public CompletionStage<?> onText(WebSocket ws, CharSequence data, boolean last) {
            text.append(data);
            if (last) {
                try {
                    read(text.toString());
                } catch (RuntimeException e) {
                    System.err.println("[TikTokPunch] Unreadable message: " + e);
                }
                text.setLength(0);
            }
            ws.request(1);
            return null;
        }

        @Override
        public CompletionStage<?> onClose(WebSocket ws, int code, String reason) {
            ended(code, reason);
            return null;
        }

        @Override
        public void onError(WebSocket ws, Throwable error) {
            retry("Connection lost", 15);
        }
    }

    private void read(String json) {
        JsonObject root = JsonParser.parseString(json).getAsJsonObject();
        if (root.has("messages")) root.getAsJsonArray("messages").forEach(m -> message(m.getAsJsonObject()));
        else message(root);
    }

    private void message(JsonObject m) {
        if (closed || !"WebcastGiftMessage".equals(string(m, "type"))) return;
        JsonObject data = object(m, "data"), gift = object(data, "giftDetails"), user = object(data, "user");
        int count = Math.max(number(data, "repeatCount"), 1);
        if (number(gift, "giftType") == 1) { // combo gift: repeatCount is a running total
            String key = string(user, "userId") + "/" + string(data, "giftId") + "/" + string(data, "groupId");
            int before = streaks.getOrDefault(key, 0);
            if (number(data, "repeatEnd") != 0) streaks.remove(key);
            else streaks.put(key, Math.max(before, count));
            count = Math.max(count - before, 0);
        }
        int coins = count * number(gift, "diamondCount");
        if (coins <= 0) return;
        String name = string(user, "uniqueId");
        if (name.isEmpty()) name = string(user, "nickname");
        String giftName = string(gift, "giftName");
        listener.gift(name.isEmpty() ? "someone" : name, giftName.isEmpty() ? "a gift" : giftName, coins);
    }

    private static JsonObject object(JsonObject o, String key) {
        JsonElement e = o.get(key);
        return e != null && e.isJsonObject() ? e.getAsJsonObject() : new JsonObject();
    }

    private static String string(JsonObject o, String key) {
        JsonElement e = o.get(key);
        return e != null && e.isJsonPrimitive() ? e.getAsString() : "";
    }

    private static int number(JsonObject o, String key) {
        JsonElement e = o.get(key);
        return e != null && e.isJsonPrimitive() ? e.getAsInt() : 0;
    }
}
