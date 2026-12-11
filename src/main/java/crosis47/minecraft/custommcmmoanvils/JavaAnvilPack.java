package crosis47.minecraft.custommcmmoanvils;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.UUID;
import net.kyori.adventure.resource.ResourcePackInfo;
import net.kyori.adventure.resource.ResourcePackRequest;
import net.kyori.adventure.text.Component;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.player.PlayerResourcePackStatusEvent;

final class JavaAnvilPack implements AutoCloseable {
    static final UUID PACK_ID = UUID.fromString("0e9a5115-9aa3-4ab9-8fd5-31c70568b477");
    private static final String PACK_NAME = "custom-mcmmo-anvils-resource-pack.zip";
    private static final String PACK_PATH = "/" + PACK_NAME;
    private static final String SETTINGS_FILE = "resource-packs.yml";
    private static final int DEFAULT_PORT = 31650;
    private static final Component PROMPT = Component.text("Load the server resource pack?");

    private final CustomMcMMOAnvils plugin;
    private final URI configuredUrl;
    private final int port;
    private final boolean required;
    private final String hash;
    private final HttpServer http;
    private boolean warnedMissingHost;

    private JavaAnvilPack(CustomMcMMOAnvils plugin, URI configuredUrl, int port, boolean required,
                          String hash, HttpServer http) {
        this.plugin = plugin;
        this.configuredUrl = configuredUrl;
        this.port = port;
        this.required = required;
        this.hash = hash;
        this.http = http;
    }

    static Path export(CustomMcMMOAnvils plugin) throws IOException {
        byte[] pack;
        try (var resource = plugin.getResource("java/" + PACK_NAME)) {
            if (resource == null) {
                throw new IOException("Missing bundled Java resource pack.");
            }
            pack = resource.readAllBytes();
        }
        var dataDirectory = plugin.getDataFolder().toPath();
        var exported = dataDirectory.resolve("resource-packs").resolve(PACK_NAME);
        if (!Files.isRegularFile(exported) || !Arrays.equals(pack, Files.readAllBytes(exported))) {
            Files.createDirectories(exported.getParent());
            Files.write(exported, pack);
        }
        return exported;
    }

    static YamlConfiguration loadSettings(CustomMcMMOAnvils plugin) throws IOException {
        var settings = plugin.getDataFolder().toPath().resolve(SETTINGS_FILE);
        if (!Files.exists(settings)) {
            plugin.saveResource(SETTINGS_FILE, false);
        }
        var config = new YamlConfiguration();
        try {
            config.load(settings.toFile());
        } catch (InvalidConfigurationException e) {
            throw new IOException("Invalid " + SETTINGS_FILE, e);
        }
        return config;
    }

    static JavaAnvilPack install(CustomMcMMOAnvils plugin, Path exported, YamlConfiguration config) throws IOException {
        if (config.isSet("java") && !config.isConfigurationSection("java")) {
            throw new IllegalArgumentException("java must be a section in " + SETTINGS_FILE + ".");
        }
        requireType(config, "java.enabled", Boolean.class);
        if (!config.getBoolean("java.enabled", true)) {
            return null;
        }
        requireType(config, "java.url", String.class);
        requireType(config, "java.required", Boolean.class);
        requireType(config, "java.port", Integer.class);
        requireType(config, "java.bind-address", String.class);

        var override = config.getString("java.url", "").strip();
        URI url = override.isEmpty() ? null : URI.create(override);
        if (url != null && (!("http".equalsIgnoreCase(url.getScheme()) || "https".equalsIgnoreCase(url.getScheme()))
                || url.getHost() == null || url.getRawUserInfo() != null || url.getRawFragment() != null)) {
            throw new IllegalArgumentException("java.url must be an HTTP or HTTPS URL.");
        }
        int port = config.getInt("java.port", url == null ? DEFAULT_PORT : 0);
        if (port < 0 || port > 65535) {
            throw new IllegalArgumentException("java.port must be between 0 and 65535.");
        }
        if (port == 0 && url == null) {
            return null;
        }

        HttpServer http = null;
        var pack = Files.readAllBytes(exported);
        var hash = packHash(pack);
        if (port != 0) {
            var path = url == null ? PACK_PATH : url.getPath();
            if (!path.endsWith(PACK_PATH)) {
                throw new IllegalArgumentException("The embedded pack URL must end in " + PACK_PATH + ".");
            }
            var defaultAddress = url == null ? plugin.getServer().getIp() : "127.0.0.1";
            var address = config.getString("java.bind-address", defaultAddress).strip();
            var bind = address.isEmpty() ? new InetSocketAddress(port) : new InetSocketAddress(address, port);
            http = HttpServer.create();
            try {
                http.createContext(path, exchange -> serve(exchange, path, pack));
                http.bind(bind, 0);
                http.start();
            } catch (IOException | RuntimeException | LinkageError e) {
                http.stop(0);
                throw e;
            }
        }
        return new JavaAnvilPack(plugin, url, port, config.getBoolean("java.required", true), hash, http);
    }

    private static void requireType(YamlConfiguration config, String key, Class<?> type) {
        if (config.isSet(key) && !type.isInstance(config.get(key))) {
            throw new IllegalArgumentException(key + " must be a " + type.getSimpleName() + " in " + SETTINGS_FILE + ".");
        }
    }

    void logHosting() {
        if (http != null) {
            plugin.getLogger().info("Serving the Java resource pack over HTTP on TCP port " + port + ".");
        }
    }

    static void warnAboutLegacyPacks(CustomMcMMOAnvils plugin, YamlConfiguration config, boolean offeringPack) {
        if (config.getStringList("java.additional-packs").stream().noneMatch(path -> !path.isBlank())) {
            return;
        }
        var delivery = offeringPack
                ? "This plugin is offering only " + PACK_NAME + ". Before admitting Java players, verify that the "
                        + "offered URL serves the exact exported ZIP. If java.url is set, publish that ZIP there. "
                : "This startup did not enable Java resource pack delivery. ";
        plugin.getLogger().warning("Legacy java.additional-packs in " + SETTINGS_FILE + " is ignored. " + delivery
                + "Offer any extra assets as separate stacked Java packs and verify that they load. "
                + "Remove the legacy setting and restart after editing " + SETTINGS_FILE + ". See the README for migration steps.");
    }

    void offer(Player player, URI url) {
        var info = ResourcePackInfo.resourcePackInfo(PACK_ID, url, hash);
        player.sendResourcePacks(ResourcePackRequest.resourcePackRequest()
                .packs(info).replace(false).required(required).prompt(PROMPT).build());
    }

    void onPackStatus(PlayerResourcePackStatusEvent event) {
        if (!required) {
            return;
        }
        switch (event.getStatus()) {
            case DECLINED, FAILED_DOWNLOAD, INVALID_URL, FAILED_RELOAD -> event.getPlayer().kick(
                    Component.text("The server resource pack is required. Enable server resource packs and reconnect."));
            default -> { }
        }
    }

    URI urlFor(Player player) {
        if (configuredUrl != null) {
            return configuredUrl;
        }
        var host = player.getConnection().getVirtualHost();
        if (host != null) {
            try {
                return new URI("http", null, host.getHostString(), port, PACK_PATH, null, null);
            } catch (URISyntaxException ignored) {
                // Fall through to the same guidance as a missing hostname.
            }
        }
        if (!warnedMissingHost) {
            warnedMissingHost = true;
            plugin.getLogger().warning("Could not infer the Java pack hostname. Set java.url in " + SETTINGS_FILE + ".");
        }
        return null;
    }

    @Override
    public void close() {
        if (http != null) {
            http.stop(0);
        }
    }

    private static void serve(HttpExchange exchange, String path, byte[] pack) throws IOException {
        try (exchange) {
            if (!path.equals(exchange.getRequestURI().getPath())) {
                exchange.sendResponseHeaders(404, -1);
                return;
            }
            exchange.getResponseHeaders().set("Content-Type", "application/zip");
            exchange.getResponseHeaders().set("Cache-Control", "no-cache");
            switch (exchange.getRequestMethod()) {
                case "GET" -> {
                    exchange.sendResponseHeaders(200, pack.length);
                    exchange.getResponseBody().write(pack);
                }
                case "HEAD" -> {
                    exchange.getResponseHeaders().set("Content-Length", Integer.toString(pack.length));
                    exchange.sendResponseHeaders(200, -1);
                }
                default -> {
                    exchange.getResponseHeaders().set("Allow", "GET, HEAD");
                    exchange.sendResponseHeaders(405, -1);
                }
            }
        }
    }

    private static String packHash(byte[] pack) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-1").digest(pack));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-1 is unavailable.", e);
        }
    }
}
