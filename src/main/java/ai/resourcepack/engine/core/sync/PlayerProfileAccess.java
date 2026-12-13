package ai.resourcepack.engine.core.sync;

import org.bukkit.entity.Player;

import java.net.URL;

/**
 * Reads the optional Paper player-profile texture API without linking against
 * Paper-only return types. The engine still runs on Spigot 1.19.4, where
 * Player#getPlayerProfile is not part of the API.
 */
public final class PlayerProfileAccess {

    private PlayerProfileAccess() {
    }

    /** A snapshot of the skin and cape URLs and the skin's arm model. */
    public record Textures(URL skin, URL cape, boolean slim) {
    }

    /**
     * Reads the live profile through reflection. Returns null when the server
     * has no profile API, the player has no resolved profile, or the profile
     * implementation cannot provide textures.
     */
    public static Textures read(Player player) {
        if (player == null) {
            return null;
        }
        try {
            Object profile = Player.class.getMethod("getPlayerProfile").invoke(player);
            if (profile == null) {
                return null;
            }
            // Invoke through the public Bukkit profile interfaces rather than
            // the server's implementation class, which may be package-private.
            Class<?> profileApi = Class.forName("org.bukkit.profile.PlayerProfile");
            Object textures = profileApi.getMethod("getTextures").invoke(profile);
            if (textures == null) {
                return null;
            }
            Class<?> texturesApi = Class.forName("org.bukkit.profile.PlayerTextures");
            URL skin = (URL) texturesApi.getMethod("getSkin").invoke(textures);
            URL cape = (URL) texturesApi.getMethod("getCape").invoke(textures);
            Object model = texturesApi.getMethod("getSkinModel").invoke(textures);
            return new Textures(skin, cape, "SLIM".equals(String.valueOf(model)));
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {
            return null;
        }
    }
}
