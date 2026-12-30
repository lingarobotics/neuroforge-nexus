package com.neuroforge.nexus.cicd.integration.docker;

/**
 * Negotiated read-only capability model for a Docker Engine or restricted gateway.
 * Distinguishes supported, unsupported, denied, unavailable, and unknown states so
 * missing metrics are never silently misrepresented as zero.
 */
public record DockerEngineCapabilities(
        String negotiatedApiVersion,
        CapabilityState inventoryContainers,
        CapabilityState inventoryImages,
        CapabilityState inspectContainers,
        CapabilityState inspectImages,
        CapabilityState containerStats,
        CapabilityState networkStats,
        CapabilityState blockIoStats,
        CapabilityState engineInformation,
        CapabilityState diskUsage,
        CapabilityState lifecycleEvents) {

    public enum CapabilityState {
        SUPPORTED,
        UNSUPPORTED,
        ACCESS_DENIED,
        TEMPORARILY_UNAVAILABLE,
        UNKNOWN
    }

    public static DockerEngineCapabilities defaultForApi(String apiVersion) {
        return new DockerEngineCapabilities(
                apiVersion,
                CapabilityState.SUPPORTED,
                CapabilityState.SUPPORTED,
                CapabilityState.SUPPORTED,
                CapabilityState.SUPPORTED,
                CapabilityState.SUPPORTED,
                CapabilityState.SUPPORTED,
                CapabilityState.SUPPORTED,
                CapabilityState.SUPPORTED,
                CapabilityState.SUPPORTED,
                CapabilityState.SUPPORTED);
    }
}
