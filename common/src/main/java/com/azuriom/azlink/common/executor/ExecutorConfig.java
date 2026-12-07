package com.azuriom.azlink.common.executor;

import com.azuriom.azlink.common.utils.VersionInfo;
import com.google.gson.annotations.SerializedName;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * Local Semantic Executor config ({@code executor.json} in AzLink data directory).
 * Provider mappings intentionally omitted at this stage.
 */
public class ExecutorConfig {

    public static final int DEFAULT_PROTOCOL_VERSION = 1;
    public static final int DEFAULT_POLL_INTERVAL_SECONDS = 15;
    public static final int DEFAULT_MAX_BATCH = 20;
    public static final int DEFAULT_REQUEST_TIMEOUT_MS = 5000;

    private boolean enabled = true;

    @SerializedName("protocol_version")
    private int protocolVersion = DEFAULT_PROTOCOL_VERSION;

    @SerializedName("executor_version")
    private String executorVersion = VersionInfo.VERSION;

    @SerializedName("supported_operation_types")
    private List<String> supportedOperationTypes = defaultOperationTypes();

    @SerializedName("supported_capabilities")
    private List<String> supportedCapabilities = defaultCapabilities();

    /**
     * Parser-only: accept any capability key from the site. Never sent on the poll wire.
     */
    @SerializedName("accept_all_capabilities")
    private boolean acceptAllCapabilities;

    @SerializedName("poll_interval_seconds")
    private int pollIntervalSeconds = DEFAULT_POLL_INTERVAL_SECONDS;

    @SerializedName("max_batch")
    private int maxBatch = DEFAULT_MAX_BATCH;

    @SerializedName("request_timeout_ms")
    private int requestTimeoutMs = DEFAULT_REQUEST_TIMEOUT_MS;

    public static ExecutorConfig defaults() {
        return new ExecutorConfig();
    }

    private static List<String> defaultOperationTypes() {
        return new ArrayList<String>(Arrays.asList(
                "privilege_reconcile",
                "privilege_revoke",
                "kit_redeem",
                "group_grant",
                "group_revoke",
                "kit_credit"
        ));
    }

    private static List<String> defaultCapabilities() {
        // Capability keys match shop definitions (fly, claim_chunks). Empty in the file is filled
        // at start() with wire-safe defaults when LuckPerms is installed — never "*" or "meta:".
        return new ArrayList<String>();
    }

    public boolean isEnabled() {
        return this.enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public int getProtocolVersion() {
        return this.protocolVersion;
    }

    public String getExecutorVersion() {
        return this.executorVersion == null || this.executorVersion.isEmpty()
                ? VersionInfo.VERSION
                : this.executorVersion;
    }

    public List<String> getSupportedOperationTypes() {
        return this.supportedOperationTypes == null
                ? Collections.<String>emptyList()
                : Collections.unmodifiableList(this.supportedOperationTypes);
    }

    /** A kit-only platform must not advertise the development mock privilege/group handlers. */
    public void limitToKitOperations() {
        List<String> supported = new ArrayList<String>();
        for (String type : getSupportedOperationTypes())
            if ("kit_credit".equals(type) || "kit_redeem".equals(type)) supported.add(type);
        this.supportedOperationTypes = supported;
    }

    /** Advertise only a real installed backend, including when upgrading an existing config. */
    public void setChunkLoaderSupport(boolean supported) {
        setOperationSupport("chunk_loader_credit", supported);
    }

    public void setSpawnTeleportSupport(boolean supported) {
        setOperationSupport("spawn_teleport", supported);
    }

    private void setOperationSupport(String type, boolean supported) {
        List<String> types = new ArrayList<String>(getSupportedOperationTypes());
        types.removeAll(Collections.singleton(type));
        if (supported) types.add(type);
        this.supportedOperationTypes = types;
    }

    public List<String> getSupportedCapabilities() {
        return this.supportedCapabilities == null
                ? Collections.<String>emptyList()
                : Collections.unmodifiableList(this.supportedCapabilities);
    }

    public void setSupportedCapabilities(List<String> supportedCapabilities) {
        this.supportedCapabilities = supportedCapabilities == null
                ? new ArrayList<String>()
                : new ArrayList<String>(supportedCapabilities);
    }

    public boolean isAcceptAllCapabilities() {
        return this.acceptAllCapabilities;
    }

    public void setAcceptAllCapabilities(boolean acceptAllCapabilities) {
        this.acceptAllCapabilities = acceptAllCapabilities;
    }

    public int getPollIntervalSeconds() {
        return this.pollIntervalSeconds <= 0 ? DEFAULT_POLL_INTERVAL_SECONDS : this.pollIntervalSeconds;
    }

    public int getMaxBatch() {
        return this.maxBatch <= 0 ? DEFAULT_MAX_BATCH : this.maxBatch;
    }

    public int getRequestTimeoutMs() {
        return this.requestTimeoutMs <= 0 ? DEFAULT_REQUEST_TIMEOUT_MS : this.requestTimeoutMs;
    }
}
