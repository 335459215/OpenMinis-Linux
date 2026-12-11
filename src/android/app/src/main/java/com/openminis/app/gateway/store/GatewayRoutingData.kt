package com.openminis.app.gateway.store

/** Immutable DB snapshot; plaintext credentials never belong in this value. */
data class GatewayRoutingData(
    val channels: List<ChannelEntity>,
    val mappings: List<ChannelMappingEntity>,
    val accounts: List<ChannelAccountEntity>,
    val models: List<ChannelModelEntity>,
)
