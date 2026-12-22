package com.v2ray.ang.dto

import java.io.Serializable

data class SubscriptionUpdateMessage(
    val key: Int,
    val forcedUpdate: Boolean,
    val subIds: List<String> = listOf(),
    val alreadyDownloaded: Boolean = false,
    val test: Boolean = false,
    val remove: Boolean = false,
    val sort: Boolean = false
) : Serializable
