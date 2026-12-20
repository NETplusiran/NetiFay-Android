package com.v2ray.ang.dto

data class LocateTarget(
    val groupId: String,
    val serverGuid: String,
    val revealId: Long = 0L,
)
