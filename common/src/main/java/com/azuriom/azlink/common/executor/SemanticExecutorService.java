package com.azuriom.azlink.common.executor;

import com.azuriom.azlink.common.AzLinkPlugin;
import com.azuriom.azlink.common.executor.client.HttpOperationsClient;
import com.azuriom.azlink.common.executor.handlers.OperationHandler;
import com.azuriom.azlink.common.privileges.PrivilegeBackend;
import com.azuriom.azlink.common.executor.client.OperationsApiClient;
import com.azuriom.azlink.common.executor.ledger.EntitlementVersionLedger;
import com.azuriom.azlink.common.executor.ledger.JsonOperationLedger;
import com.azuriom.azlink.common.executor.model.OperationType;
import com.azuriom.azlink.common.platform.PlatformType;
import com.azuriom.azlink.common.scheduler.CancellableTask;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;

/**
 * Boots Semantic Executor: durable ledgers, poll client, scheduled poll loop.
 */
public class SemanticExecutorService {

    private com.azuriom.azlink.common.spawn.ReflectiveSpawnTeleport spawnTeleport;

    public void useSpawnTeleport(com.azuriom.azlink.common.spawn.ReflectiveSpawnTeleport backend) {
        this.spawnTeleport = backend;
    }

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    private final AzLinkPlugin plugin;
    private ExecutorConfig config;
    private SemanticExecutor executor;
    private SemanticPollTask pollTask;
    private CancellableTask scheduled;
    private Path configFile;
    private PrivilegeBackend privilegeBackend;
    private boolean luckPermsAcceptAllCapabilities;

    public SemanticExecutorService(AzLinkPlugin plugin) {
        this.plugin = plugin;
    }

    private OperationHandler kitRedeemHandler;
    private OperationHandler kitCreditHandler;
    private OperationHandler chunkLoaderHandler;

    public void useChunkLoaderHandler(OperationHandler handler) {
        this.chunkLoaderHandler = handler;
        if (this.executor != null) this.executor.useChunkLoaderHandler(handler);
    }

    /**
     * Install LuckPerms before {@link #start()}. Empty capability lists then accept every site capability.
     */
    public void useKitRedeemHandler(OperationHandler handler) {
        this.kitRedeemHandler = handler;
        if (this.executor != null) {
            this.executor.useKitRedeemHandler(handler);
        }
    }

    public void useKitCreditHandler(OperationHandler handler) {
        this.kitCreditHandler = handler;
        if (this.executor != null) {
            this.executor.useKitCreditHandler(handler);
        }
    }

    public void useLuckPerms(PrivilegeBackend backend) {
        this.privilegeBackend = backend;
        this.luckPermsAcceptAllCapabilities = backend != null;
    }

    public void start() {
        Path dataDir = this.plugin.getPlatform().getDataDirectory();
        this.configFile = dataDir.resolve("executor.json");

        try {
            this.config = loadOrCreateConfig();
            if (this.plugin.getPlatformKitPublisher() != null && this.privilegeBackend == null)
                this.config.limitToKitOperations();
            this.config.setChunkLoaderSupport(this.chunkLoaderHandler != null);
            this.config.setSpawnTeleportSupport(this.spawnTeleport != null);
            CapabilityKeys.Resolution capabilities = CapabilityKeys.resolve(
                    this.config.getSupportedCapabilities(), this.luckPermsAcceptAllCapabilities);
            this.config.setSupportedCapabilities(capabilities.getAdvertised());
            this.config.setAcceptAllCapabilities(capabilities.isAcceptAll());
            JsonOperationLedger operationLedger = JsonOperationLedger.openDefault(dataDir);
            EntitlementVersionLedger entitlementLedger = EntitlementVersionLedger.openDefault(dataDir);
            this.executor = new SemanticExecutor(this.config, operationLedger, entitlementLedger,
                    this.plugin.getLogger(), this.privilegeBackend);
            if (this.plugin.getPlatform().getPlatformType() == PlatformType.NEOFORGE
                    && Files.isRegularFile(dataDir.resolve("shop-recovery.json"))) {
                this.executor.guardUnconfirmedKitCredits();
            }
            this.executor.useKitRedeemHandler(this.kitRedeemHandler);
            this.executor.useKitCreditHandler(this.kitCreditHandler);
            this.executor.useChunkLoaderHandler(this.chunkLoaderHandler);
            this.executor.useSpawnTeleportHandler(this.spawnTeleport);
            OperationsApiClient client = new HttpOperationsClient(this.plugin, this.config);
            this.pollTask = new SemanticPollTask(this.plugin, this.executor, client, this.spawnTeleport);

            if (!this.config.isEnabled()) {
                this.plugin.getLogger().info("[SemanticExecutor] disabled via executor.json");
                return;
            }

            long intervalSec = this.config.getPollIntervalSeconds();
            long initialDelayMs = 5_000L + (long) (Math.random() * 5_000L);
            this.scheduled = this.plugin.getScheduler().scheduleAsyncRepeating(
                    this.pollTask, initialDelayMs, intervalSec * 1000L, TimeUnit.MILLISECONDS);

            boolean spawnOnly = this.plugin.isSpawnTeleportOnly();
            String mode = "spawn-only";
            if (!spawnOnly) {
                mode = this.privilegeBackend != null ? "luckperms"
                        : (this.plugin.getPlatformKitPublisher() == null ? "mock-privileges" : "kit-only");
            }
            this.plugin.getLogger().info("[SemanticExecutor] started executor " + mode + " "
                    + this.config.getExecutorVersion()
                    + " protocol=" + this.config.getProtocolVersion()
                    + " poll=" + intervalSec + "s"
                    + " max_batch=" + this.config.getMaxBatch()
                    + " chunk_loaders=" + (!spawnOnly && this.chunkLoaderHandler != null)
                    + (this.plugin.isConfigured() ? "" : " (waiting for site link)"));
        } catch (IOException e) {
            this.plugin.getLogger().error("[SemanticExecutor] failed to start", e);
        }
    }

    public void stop() {
        if (this.scheduled != null) {
            this.scheduled.cancel();
            this.scheduled = null;
        }
    }

    public SemanticExecutor getExecutor() {
        return this.executor;
    }

    public SemanticPollTask getPollTask() {
        return this.pollTask;
    }

    public ExecutorConfig getConfig() {
        return this.config;
    }

    boolean supportsRecovery(OperationType type) {
        if (this.executor == null || this.config == null || this.plugin.isSpawnTeleportOnly()) {
            return false;
        }
        return (type == OperationType.KIT_CREDIT && this.kitCreditHandler != null)
                || (type == OperationType.KIT_REDEEM && this.kitRedeemHandler != null)
                || ((type == OperationType.GROUP_GRANT || type == OperationType.PRIVILEGE_RECONCILE)
                    && this.privilegeBackend != null);
    }

    private ExecutorConfig loadOrCreateConfig() throws IOException {
        try (BufferedReader reader = Files.newBufferedReader(this.configFile)) {
            ExecutorConfig loaded = GSON.fromJson(reader, ExecutorConfig.class);
            return loaded != null ? loaded : ExecutorConfig.defaults();
        } catch (NoSuchFileException e) {
            ExecutorConfig defaults = ExecutorConfig.defaults();
            saveConfig(defaults);
            return defaults;
        }
    }

    private void saveConfig(ExecutorConfig config) throws IOException {
        Path parent = this.configFile.getParent();
        if (parent != null && !Files.isDirectory(parent)) {
            Files.createDirectories(parent);
        }
        try (BufferedWriter writer = Files.newBufferedWriter(this.configFile)) {
            GSON.toJson(config, writer);
        }
    }
}
