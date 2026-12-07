package com.azuriom.azlink.common.spawn;

import com.azuriom.azlink.common.executor.handlers.OperationHandler;
import com.azuriom.azlink.common.executor.model.ExecutionResult;
import com.azuriom.azlink.common.executor.model.OperationResultCode;
import com.azuriom.azlink.common.executor.model.ShopOperation;
import com.azuriom.azlink.common.logger.LoggerAdapter;

import java.lang.reflect.Method;
import java.util.UUID;

/** Bridges a typed operation to CointCore's server-side save API. */
public final class ReflectiveSpawnTeleport implements OperationHandler {
    private final Method endpoint;
    private final Method move;

    private ReflectiveSpawnTeleport(Method endpoint, Method move) {
        this.endpoint = endpoint;
        this.move = move;
    }

    public static ReflectiveSpawnTeleport find(String game) {
        String className;
        switch (game) {
            case "gtnh":
                className = "coint.cluster.CommandSpawnTeleport";
                break;
            case "gto":
                className = "Crazer.cubeofinterest.cointcoregto.profile.SpawnTeleportCommand";
                break;
            case "atm10":
                className = "com.mawlee.cointcore.profile.SpawnTeleportCommand";
                break;
            default:
                return null;
        }
        try {
            Class<?> type = Class.forName(className);
            return new ReflectiveSpawnTeleport(type.getMethod("azLinkSpawnEndpoint"),
                    type.getMethod("azLinkSpawnTeleport", UUID.class, UUID.class, long.class));
        } catch (ReflectiveOperationException | LinkageError missing) {
            return null;
        }
    }

    public String capability() {
        String current = currentEndpoint();
        return current == null ? null : "profile_spawn." + current;
    }

    private String currentEndpoint() {
        try {
            String current = (String) this.endpoint.invoke(null);
            return SpawnTeleportRequest.validEndpoint(current) ? current : null;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError failed) {
            return null;
        }
    }

    @Override
    public ExecutionResult apply(ShopOperation operation, LoggerAdapter logger) {
        SpawnTeleportRequest request = SpawnTeleportRequest.parse(operation);
        if (!request.endpoint.equals(currentEndpoint())) {
            return ExecutionResult.of(OperationResultCode.FAILED, "spawn_wrong_node");
        }
        try {
            String response = (String) this.move.invoke(null, request.player, request.requestId, request.expiresAt);
            if (response != null && response.matches("moved:[1-9][0-9]{0,17}")) {
                return ExecutionResult.of(OperationResultCode.SUCCEEDED, "spawn_" + response);
            }
            if (response != null && response.matches("online|no_data|busy|wrong_node|expired|mounted|dead|cooldown|invalid_spawn|unsupported_cluster")) {
                return ExecutionResult.of(OperationResultCode.FAILED, "spawn_" + response);
            }
        } catch (ReflectiveOperationException | RuntimeException | LinkageError failed) {
            logger.warn("[ProfileSpawn] Could not confirm request " + request.requestId);
        }
        return ExecutionResult.of(OperationResultCode.UNCERTAIN, "spawn_unconfirmed");
    }
}
