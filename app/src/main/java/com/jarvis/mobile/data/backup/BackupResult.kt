package com.jarvis.mobile.data.backup

sealed class BackupResult {
    data class Success(val counts: Map<String, Int>) : BackupResult()
    object WrongPassword : BackupResult()
    object InvalidFormat : BackupResult()
    object UnsupportedVersion : BackupResult()
    data class Error(val message: String) : BackupResult()
}
