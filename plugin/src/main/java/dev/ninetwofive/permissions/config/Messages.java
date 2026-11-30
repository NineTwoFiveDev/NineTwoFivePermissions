package dev.ninetwofive.permissions.config;

import java.io.File;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.java.JavaPlugin;
import org.jetbrains.annotations.NotNull;

/** messages.yml, with the jar's copy as a fallback for keys the server owner has not added yet. */
public final class Messages {

    private final YamlConfiguration messages;
    private final YamlConfiguration defaults;
    private final MiniMessage miniMessage = MiniMessage.miniMessage();

    private Messages(YamlConfiguration messages, YamlConfiguration defaults) {
        this.messages = messages;
        this.defaults = defaults;
    }

    /**
     * Loads messages.yml, writing the default file first if it is missing.
     *
     * @param plugin the plugin
     * @return the messages
     */
    public static @NotNull Messages load(@NotNull JavaPlugin plugin) {
        File file = new File(plugin.getDataFolder(), "messages.yml");
        if (!file.exists()) {
            plugin.saveResource("messages.yml", false);
        }
        YamlConfiguration defaults = new YamlConfiguration();
        InputStream bundled = plugin.getResource("messages.yml");
        if (bundled != null) {
            defaults = YamlConfiguration.loadConfiguration(new InputStreamReader(bundled, StandardCharsets.UTF_8));
        }
        return new Messages(YamlConfiguration.loadConfiguration(file), defaults);
    }

    /**
     * Sends a message.
     *
     * @param to           the receiver
     * @param key          the messages.yml key
     * @param placeholders values for the message's tags
     */
    public void send(@NotNull CommandSender to, @NotNull String key, @NotNull TagResolver... placeholders) {
        String raw = messages.getString(key, defaults.getString(key, key));
        if (raw.isEmpty()) {
            return;
        }
        String prefix = messages.getString("prefix", defaults.getString("prefix", ""));
        TagResolver resolver = TagResolver.builder()
                .resolver(Placeholder.parsed("prefix", prefix))
                .resolvers(placeholders)
                .build();
        to.sendMessage(miniMessage.deserialize(raw, resolver));
    }

    /**
     * Makes a placeholder whose value is shown as plain text, so player names cannot inject formatting.
     *
     * @param name  the tag name
     * @param value the value
     * @return the placeholder
     */
    public static @NotNull TagResolver text(@NotNull String name, @NotNull Object value) {
        return Placeholder.unparsed(name, String.valueOf(value));
    }
}
