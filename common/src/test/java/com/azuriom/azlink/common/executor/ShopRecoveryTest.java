package com.azuriom.azlink.common.executor;

import com.azuriom.azlink.common.AzLinkPlugin;
import com.google.gson.JsonObject;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.Signature;
import java.util.Base64;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class ShopRecoveryTest {
    @TempDir
    Path directory;

    @Test
    void verifiesTheExactBodyAndLocalServerId() throws Exception {
        KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        KeyPair key = generator.generateKeyPair();
        Path verifier = this.directory.resolve("shop-recovery.json");
        Path ticket = this.directory.resolve("payment-846-server-4.json");
        JsonObject config = new JsonObject();
        config.addProperty("public_key", Base64.getEncoder().encodeToString(key.getPublic().getEncoded()));
        config.addProperty("server_id", 4);
        write(verifier, config);
        byte[] body = "{\"version\":1,\"server_id\":4,\"payment_id\":846}".getBytes(StandardCharsets.UTF_8);
        Signature proof = Signature.getInstance("SHA256withRSA");
        proof.initSign(key.getPrivate());
        proof.update(body);
        JsonObject envelope = new JsonObject();
        envelope.addProperty("body", Base64.getEncoder().encodeToString(body));
        envelope.addProperty("signature", Base64.getEncoder().encodeToString(proof.sign()));
        write(ticket, envelope);
        assertEquals(846, ShopRecovery.readSigned(verifier, ticket).get("payment_id").getAsLong());

        config.addProperty("server_id", 9);
        write(verifier, config);
        assertThrows(IllegalArgumentException.class, () -> ShopRecovery.readSigned(verifier, ticket));
        body[body.length - 2] = '7';
        envelope.addProperty("body", Base64.getEncoder().encodeToString(body));
        write(ticket, envelope);
        assertThrows(GeneralSecurityException.class, () -> ShopRecovery.readSigned(verifier, ticket));
    }

    private static void write(Path file, JsonObject document) throws Exception {
        Files.write(file, AzLinkPlugin.getGson().toJson(document).getBytes(StandardCharsets.UTF_8));
    }
}
