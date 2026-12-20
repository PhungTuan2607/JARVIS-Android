package com.jarvis.mobile.domain.model

enum class MemoryType(val value: String) {
    FACT("fact"),
    PREFERENCE("preference"),
    EPISODE("episode"),
    SEMANTIC("semantic"),
    RULE("rule");

    companion object {
        fun fromValue(value: String): MemoryType {
            return entries.firstOrNull {
                it.value.equals(value, ignoreCase = true) || it.name.equals(value, ignoreCase = true)
            } ?: FACT
        }
    }
}
