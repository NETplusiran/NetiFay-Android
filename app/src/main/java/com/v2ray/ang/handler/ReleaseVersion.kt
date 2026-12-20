package com.v2ray.ang.handler

// Keep the full tag for APK verification, including any pre-release suffix.
internal fun compareReleaseVersions(candidate: String, installed: String): Int {
    fun parts(version: String): List<Int> = version.substringBefore('-').split('.').map {
        require(it.isNotEmpty() && it.all { c -> c in '0'..'9' })
        it.toInt()
    }
    val a = parts(candidate)
    val b = parts(installed)
    for (i in 0 until maxOf(a.size, b.size)) {
        val diff = (a.getOrNull(i) ?: 0).compareTo(b.getOrNull(i) ?: 0)
        if (diff != 0) return diff
    }
    val left = candidate.substringAfter('-', "")
    val right = installed.substringAfter('-', "")
    if (left.isEmpty() || right.isEmpty()) return left.isEmpty().compareTo(right.isEmpty())
    val x = left.split('.')
    val y = right.split('.')
    for (i in 0 until minOf(x.size, y.size)) {
        val n = x[i].toIntOrNull()
        val m = y[i].toIntOrNull()
        val diff = when {
            n != null && m != null -> n.compareTo(m)
            n != null -> -1
            m != null -> 1
            else -> x[i].compareTo(y[i])
        }
        if (diff != 0) return diff
    }
    return x.size.compareTo(y.size)
}
