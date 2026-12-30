package de.vdrsuite.tv.core.network.dto

import kotlinx.serialization.Serializable

@Serializable
data class ContractRootDto(
    val apiVersion: String,
    val serverVersion: String,
    val supportedApiMajors: List<String>,
    val compatibilityPolicy: CompatibilityPolicyDto,
    val authentication: AuthenticationStateDto,
    val links: ContractRootLinksDto,
)

@Serializable
data class CompatibilityPolicyDto(
    val version: Int,
    val responseEvolution: String,
    val breakingChanges: String,
    val unknownRequestFields: String,
    val legacyUnversioned: String,
)

@Serializable
data class AuthenticationStateDto(
    val authenticated: Boolean,
)

@Serializable
data class ContractRootLinksDto(
    val self: String,
    val capabilities: String,
    val backends: String,
    val accounts: String,
    val devicePairings: String,
)

@Serializable
data class CapabilityDiscoveryDto(
    val apiVersion: String,
    val capabilities: List<CapabilityItemDto>,
    val compatibility: CapabilityCompatibilityDto,
    val links: CapabilityLinksDto,
)

@Serializable
data class CapabilityItemDto(
    val id: String,
    val version: Int,
    val availability: String,
)

@Serializable
data class CapabilityCompatibilityDto(
    val policyVersion: Int,
    val supportedApiMajors: List<String>,
    val responseEvolution: String,
    val breakingChanges: String,
    val unknownRequestFields: String,
    val legacyUnversioned: String,
    val lifecycle: List<String> = emptyList(),
    val deprecationHeaders: List<String> = emptyList(),
    val deprecatedAliases: List<String> = emptyList(),
)

@Serializable
data class CapabilityLinksDto(
    val self: String,
    val root: String,
)
