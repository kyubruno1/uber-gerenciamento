package com.rota.copiloto.core

object VersionCheck {

    fun parseParts(version: String): List<Int> {
        val cleaned = version.trim().removePrefix("v").removePrefix("V")
            .substringBefore("-")
            .substringBefore("+")
        return cleaned.split(".")
            .mapNotNull { it.trim().toIntOrNull() }
    }

    fun isNewer(remoteTag: String, currentVersion: String): Boolean {
        val remote = parseParts(remoteTag)
        val current = parseParts(currentVersion)
        if (remote.isEmpty()) return false
        val maxLen = maxOf(remote.size, current.size)
        for (i in 0 until maxLen) {
            val r = remote.getOrElse(i) { 0 }
            val c = current.getOrElse(i) { 0 }
            if (r != c) return r > c
        }
        return false
    }
}
