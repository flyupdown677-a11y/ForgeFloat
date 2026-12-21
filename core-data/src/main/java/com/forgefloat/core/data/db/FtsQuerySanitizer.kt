package com.forgefloat.core.data.db

/**
 * Prevents SQLite FTS4 syntax crashes from dashes, colons, quotes, or punctuation
 * inside LLM-generated tool searches like "script-read:luau".
 */
fun String.toSafeFtsQuery(): String =
    lowercase()
        .replace(Regex("[^a-z0-9_\\s]"), " ")
        .split(Regex("\\s+"))
        .filter { it.length >= 2 }
        .take(8)
        .joinToString(" OR ") { "$it*" }
