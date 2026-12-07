package Crazer.cubeofinterest.cointcoregto.profile;

import java.util.UUID;

/** Test-only facade representing a compatible CointCore install. */
public final class SpawnTeleportCommand {
    public static String azLinkSpawnEndpoint() {
        return "gto.main";
    }

    public static String azLinkSpawnTeleport(UUID player, UUID request, long expires) {
        return "expired";
    }
}
