package chunkchanger;

import com.mojang.blaze3d.platform.InputConstants;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.server.IntegratedServer;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import org.lwjgl.glfw.GLFW;

public class PunchMod implements ClientModInitializer {
    private static final int GAP_TICKS = 12;     // 0.6 seconds between punches
    private static final int MAX_PER_GIFT = 100; // one huge gift cannot queue more than this
    private static final Path CONFIG = FabricLoader.getInstance().getConfigDir().resolve("tiktokpunch.properties");

    static final Properties settings = new Properties();
    static String status = "Not started";
    static String lastGift = "-";
    static int owed;

    private static TikTokConnection connection;
    private static int cooldown;

    @Override
    public void onInitializeClient() {
        if (Files.exists(CONFIG)) try (var in = Files.newInputStream(CONFIG)) {
            settings.load(in);
        } catch (IOException e) {
            System.err.println("[TikTokPunch] Could not read settings: " + e);
        }

        KeyMapping.Category category = KeyMapping.Category.register(Identifier.fromNamespaceAndPath("tiktokpunch", "main"));
        KeyMapping open = KeyBindingHelper.registerKeyBinding(
            new KeyMapping("key.tiktokpunch.open", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_N, category));

        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            while (open.consumeClick()) client.setScreen(new PunchScreen());
            tick(client);
        });
        ClientLifecycleEvents.CLIENT_STOPPING.register(client -> stop());
    }

    /** Accepts name, @name or a profile/live link. */
    static String cleanHandle(String text) {
        text = text.trim();
        Matcher m = Pattern.compile("@([\\w.]+)").matcher(text);
        String name = m.find() ? m.group(1) : text;
        return name.matches("[\\w.]+") ? name : "";
    }

    static void start(String handleText, String newKey) {
        String handle = cleanHandle(handleText);
        String key = newKey.isBlank() ? settings.getProperty("apiKey", "") : newKey.trim();
        if (handle.isEmpty()) { status = "Type your TikTok handle first"; return; }
        if (key.isEmpty()) { status = "Paste your Euler Stream API key first"; return; }
        stop();
        settings.setProperty("handle", handle);
        settings.setProperty("apiKey", key);
        try (var out = Files.newOutputStream(CONFIG)) {
            settings.store(out, "TikTok Punch. Contains your API key, do not share this file.");
        } catch (IOException e) {
            System.err.println("[TikTokPunch] Could not save settings: " + e);
        }

        Minecraft client = Minecraft.getInstance();
        TikTokConnection[] self = new TikTokConnection[1];
        // events arrive on network threads; hop to the game thread and ignore old sessions
        self[0] = new TikTokConnection(TikTokConnection.URL, handle, key, new TikTokConnection.Listener() {
            public void status(String text) {
                client.execute(() -> { if (connection == self[0]) status = text; });
            }

            public void gift(String user, String gift, int coins) {
                client.execute(() -> { if (connection == self[0]) receive(client, user, gift, coins); });
            }
        });
        connection = self[0];
        connection.start();
    }

    static void stop() {
        owed = 0;
        if (connection != null) {
            connection.stop();
            connection = null;
            status = "Stopped";
        }
    }

    private static void receive(Minecraft client, String user, String gift, int coins) {
        int punches = Math.min(coins, MAX_PER_GIFT);
        owed += punches;
        lastGift = user + " sent " + gift + " (" + coins + (coins == 1 ? " coin)" : " coins)");
        if (client.player != null) client.player.displayClientMessage(Component.literal(lastGift), true);
    }

    private static void tick(Minecraft client) {
        if (cooldown > 0) cooldown--;
        IntegratedServer server = client.getSingleplayerServer();
        if (owed == 0 || cooldown > 0 || server == null || client.player == null
                || client.isPaused() || !client.player.isAlive()) return;
        owed--;
        cooldown = GAP_TICKS;
        UUID id = client.player.getUUID();
        server.execute(() -> {
            ServerPlayer player = server.getPlayerList().getPlayer(id);
            if (player != null && player.isAlive()) punch(player);
        });
    }

    private static void punch(ServerPlayer player) {
        ServerLevel level = (ServerLevel) player.level();
        player.invulnerableTime = 0; // so quick punches all land
        player.hurtServer(level, level.damageSources().generic(), 1.0F); // half a heart
        double yaw = Math.toRadians(player.getYRot());
        player.setDeltaMovement(Math.sin(yaw) * 0.45, 0.36, -Math.cos(yaw) * 0.45); // knocked backwards
        player.hurtMarked = true; // sends the knockback to the client
        level.playSound(null, player.getX(), player.getY(), player.getZ(),
            SoundEvents.PLAYER_ATTACK_STRONG, SoundSource.PLAYERS, 1.0F, 1.0F);
    }
}
