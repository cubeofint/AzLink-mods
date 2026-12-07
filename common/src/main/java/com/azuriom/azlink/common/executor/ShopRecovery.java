package com.azuriom.azlink.common.executor;

import com.azuriom.azlink.common.AzLinkPlugin;
import com.azuriom.azlink.common.command.CommandSender;
import com.azuriom.azlink.common.executor.ledger.LedgerEntry;
import com.azuriom.azlink.common.executor.model.OperationResultCode;
import com.azuriom.azlink.common.executor.model.OperationType;
import com.azuriom.azlink.common.executor.model.ShopOperation;
import com.azuriom.azlink.common.executor.parse.OperationParser;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.Signature;
import java.security.spec.X509EncodedKeySpec;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/** Replays an approved purchase using the same operation identities as the website. */
public final class ShopRecovery {
    private static final long MAX_TICKET_BYTES = 2L * 1024L * 1024L;

    private ShopRecovery() {
    }

    public static void run(AzLinkPlugin plugin, CommandSender sender, String file, boolean apply) {
        try {
            if (!file.matches("payment-[1-9][0-9]*-server-[1-9][0-9]*\\.json")) {
                throw new IllegalArgumentException("Expected a payment-<id>-server-<id>.json ticket");
            }
            SemanticExecutorService service = plugin.getSemanticExecutorService();
            SemanticExecutor executor = service.getExecutor();
            if (executor == null || plugin.isSpawnTeleportOnly()) {
                throw new IllegalStateException("Shop executor is unavailable on this node");
            }
            Path directory = plugin.getPlatform().getDataDirectory();
            JsonObject ticket = readSigned(directory.resolve("shop-recovery.json"),
                    directory.resolve("shop-recovery").resolve(file));
            if (!"azlink".equals(ticket.get("transport").getAsString())) {
                throw new IllegalArgumentException("This ticket requires the GTNH recovery tool");
            }

            UUID player = UUID.fromString(ticket.get("player_uuid").getAsString());
            List<ShopOperation> operations = new ArrayList<>();
            Set<String> seen = new HashSet<>();
            JsonArray input = ticket.getAsJsonArray("operations");
            for (JsonElement element : input) {
                ShopOperation operation = AzLinkPlugin.getGson().fromJson(element, ShopOperation.class);
                UUID.fromString(operation.getOperationId());
                if (!seen.add(operation.getOperationId()) || !player.equals(operation.getPlayerUuid())
                        || !isRecoveryType(operation.getOperationType())) {
                    throw new IllegalArgumentException("Invalid purchase operations in the ticket");
                }
                operations.add(operation);
            }
            if (operations.isEmpty()) {
                throw new IllegalArgumentException("The ticket contains no operations");
            }

            // Validate every pending operation before the first game change.
            if (apply) {
                OperationParser parser = new OperationParser(executor.getConfig());
                for (int index = 0; index < operations.size(); index++) {
                    ShopOperation operation = operations.get(index);
                    Optional<LedgerEntry> receipt = checkReceipt(executor, operation);
                    if (receipt.isPresent() && receipt.get().isSuccessfullyApplied()) continue;
                    if (!input.get(index).getAsJsonObject().get("may_apply").getAsBoolean()
                            || !service.supportsRecovery(operation.getOperationType())
                            || parser.validate(operation).getResultCode() != OperationResultCode.SUCCEEDED
                            || (receipt.isPresent() && receipt.get().getResultCode()
                                    != OperationResultCode.RETRYABLE_FAILED)) {
                        throw new IllegalStateException("Manual verification required for " + operation.getOperationId());
                    }
                }
            }

            sender.sendMessage("SHOPRECOVERY payment=" + ticket.get("payment_id").getAsLong()
                    + " server=" + ticket.get("server_id").getAsInt());
            for (ShopOperation operation : operations) {
                Optional<LedgerEntry> receipt = checkReceipt(executor, operation);
                String outcome;
                if (apply && receipt.isPresent() && receipt.get().isSuccessfullyApplied()) {
                    outcome = OperationResultCode.ALREADY_APPLIED.toWire();
                } else if (apply) {
                    outcome = executor.recover(operation).getResultCode().toWire();
                } else {
                    outcome = receipt.map(entry -> entry.getResultCode().toWire()).orElse("no_receipt");
                }
                sender.sendMessage(operation.getOperationId() + " " + operation.getOperationTypeRaw() + " " + outcome);
                if (apply && !"succeeded".equals(outcome) && !"already_applied".equals(outcome)) {
                    sender.sendMessage("Recovery paused. Check the game receipt before continuing.");
                    return;
                }
            }
        } catch (IOException | GeneralSecurityException | RuntimeException error) {
            sender.sendMessage("SHOPRECOVERY stopped: " + error.getMessage());
        }
    }

    static JsonObject readSigned(Path verifier, Path ticket) throws IOException, GeneralSecurityException {
        JsonObject config = readJson(verifier);
        JsonObject envelope = readJson(ticket);
        byte[] body = Base64.getDecoder().decode(envelope.get("body").getAsString());
        byte[] signature = Base64.getDecoder().decode(envelope.get("signature").getAsString());
        byte[] publicKey = Base64.getDecoder().decode(config.get("public_key").getAsString());
        Signature proof = Signature.getInstance("SHA256withRSA");
        proof.initVerify(KeyFactory.getInstance("RSA").generatePublic(new X509EncodedKeySpec(publicKey)));
        proof.update(body);
        if (!proof.verify(signature)) {
            throw new GeneralSecurityException("Invalid purchase ticket signature");
        }
        JsonObject decoded = AzLinkPlugin.getGson().fromJson(new String(body, StandardCharsets.UTF_8), JsonObject.class);
        if (decoded.get("version").getAsInt() != 1
                || decoded.get("server_id").getAsInt() != config.get("server_id").getAsInt()
                || decoded.get("payment_id").getAsLong() <= 0) {
            throw new IllegalArgumentException("Ticket does not match this server");
        }
        return decoded;
    }

    private static JsonObject readJson(Path file) throws IOException {
        if (!Files.isRegularFile(file) || Files.size(file) > MAX_TICKET_BYTES) {
            throw new IOException("Missing or oversized " + file.getFileName());
        }
        return AzLinkPlugin.getGson().fromJson(new String(Files.readAllBytes(file), StandardCharsets.UTF_8), JsonObject.class);
    }

    private static boolean isRecoveryType(OperationType type) {
        return type == OperationType.KIT_CREDIT || type == OperationType.KIT_REDEEM
                || type == OperationType.PRIVILEGE_RECONCILE || type == OperationType.GROUP_GRANT;
    }

    private static Optional<LedgerEntry> checkReceipt(SemanticExecutor executor, ShopOperation operation) {
        Optional<LedgerEntry> receipt = executor.getOperationLedger().find(operation.getOperationId());
        if (receipt.isPresent() && !operation.getPayloadHash().equals(receipt.get().getPayloadHash())) {
            throw new IllegalStateException("Receipt hash mismatch for " + operation.getOperationId());
        }
        return receipt;
    }
}
