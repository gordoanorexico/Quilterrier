package com.quilterrier.app.data.datasource

import com.quilterrier.app.data.DirectoryCategory
import com.quilterrier.app.data.DirectoryEntry
import com.quilterrier.app.data.DirectoryType
import kotlinx.coroutines.flow.Flow

/**
 * Contract for directory persistence operations.
 *
 * [LocalDirectoryDataSource] is the production implementation.
 * Test code may supply a [FakeDirectoryDataSource] (or any other
 * in-memory implementation) without touching the Room layer.
 */
internal interface DirectoryDataSource {

    // ── Flows ─────────────────────────────────────────────────────────────────

    fun observeCategories(): Flow<List<DirectoryCategory>>
    fun observeEntries(): Flow<List<DirectoryEntry>>
    fun observeEntriesByCategory(categoryId: Long): Flow<List<DirectoryEntry>>
    fun observeCategoriesByType(type: DirectoryType): Flow<List<DirectoryCategory>>
    fun observeEntriesFiltered(
        type: DirectoryType? = null,
        categoryId: Long? = null
    ): Flow<List<DirectoryEntry>>

    // ── One-shot reads ────────────────────────────────────────────────────────

    suspend fun getCategoriesOnce(): List<DirectoryCategory>
    suspend fun getEntriesOnce(): List<DirectoryEntry>
    suspend fun getEntryById(id: Long): DirectoryEntry?
    suspend fun getCategoryById(id: Long): DirectoryCategory?
    suspend fun getCategoryByNameAndType(name: String, type: DirectoryType): DirectoryCategory?

    // ── Writes ────────────────────────────────────────────────────────────────

    suspend fun insertCategory(category: DirectoryCategory): Long
    suspend fun updateCategory(category: DirectoryCategory)
    suspend fun deleteCategory(category: DirectoryCategory)
    suspend fun insertEntry(entry: DirectoryEntry): Long
    suspend fun updateEntry(entry: DirectoryEntry)
    suspend fun deleteEntry(entry: DirectoryEntry)

    // ── Reference helpers ─────────────────────────────────────────────────────

    suspend fun clearCategoryReferencesInEntries(categoryId: Long)
    suspend fun countEntriesForCategory(categoryId: Long): Int
    suspend fun countTasksLinkingEntry(entryId: Long): Int
    suspend fun countEventsLinkingEntry(entryId: Long): Int
    suspend fun clearTaskReferences(entryId: Long)
    suspend fun clearEventReferences(entryId: Long)
}
