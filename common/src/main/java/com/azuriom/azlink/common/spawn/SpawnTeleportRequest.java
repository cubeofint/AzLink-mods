package com.azuriom.azlink.common.spawn;

import com.azuriom.azlink.common.executor.model.ShopOperation;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;

import java.util.UUID;

public final class SpawnTeleportRequest {
    public final UUID player;
    public final UUID requestId;
    public final String endpoint;
    public final long expiresAt;

    private SpawnTeleportRequest(UUID player, UUID requestId, String endpoint, long expiresAt) {
        this.player = player;
        this.requestId = requestId;
        this.endpoint = endpoint;
        this.expiresAt = expiresAt;
    }

    public static SpawnTeleportRequest parse(ShopOperation operation) {
        try {
            JsonObject payload = operation.getPayload();
            UUID player = operation.getPlayerUuid();
            String rawId = payload.get("request_id").getAsString();
            UUID request = UUID.fromString(rawId);
            String endpoint = payload.get("endpoint").getAsString();
            JsonPrimitive deadline = payload.getAsJsonPrimitive("expires_at_unix");
            if (player == null || !request.toString().equals(rawId) || !validEndpoint(endpoint)
                    || !deadline.isNumber() || !deadline.getAsString().matches("[1-9][0-9]{0,17}")) {
                throw new IllegalArgumentException("Invalid spawn request");
            }
            return new SpawnTeleportRequest(player, request, endpoint, deadline.getAsLong());
        } catch (RuntimeException invalid) {
            throw new IllegalArgumentException("Invalid spawn request", invalid);
        }
    }

    static boolean validEndpoint(String endpoint) {
        return endpoint != null && endpoint.matches("(?:gtnh|gto|atm10)\\.[a-z0-9_-]{1,39}");
    }
}
