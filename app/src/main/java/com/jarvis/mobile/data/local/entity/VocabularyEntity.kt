package com.jarvis.mobile.data.local.entity

import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * Custom Vocabulary Entity (Section 3.9 of JARVIS_PROJECT.md).
 * Stores technical terms, proper names, and their phonetic/misheard spoken forms
 * for post-STT text correction.
 */
@Entity(tableName = "vocabulary")
data class VocabularyEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
    val term: String,               // Correct term (e.g. "Laravel", "VS Code")
    val spokenForms: String,        // Comma-separated misheard forms (e.g. "la ra ven, lara ven, la ra vell")
    val category: String = "technical", // technical | person | place | project
    val createdAt: Long = System.currentTimeMillis()
)
