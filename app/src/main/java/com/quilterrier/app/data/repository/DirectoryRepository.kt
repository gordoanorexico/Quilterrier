package com.quilterrier.app.data.repository

import com.quilterrier.app.data.DirectoryCategory
import com.quilterrier.app.data.DirectoryEntry
import com.quilterrier.app.data.DirectoryType
import com.quilterrier.app.data.datasource.DirectoryDataSource
import com.quilterrier.app.data.result.AppResult
import com.quilterrier.app.data.result.DataError
import com.quilterrier.app.data.result.safeDbCall
import kotlinx.coroutines.flow.Flow

/**
 * Single source of truth for directory data (contacts, places).
 *
 * **Responsibilities:**
 * - Exposes reactive [Flow]s and one-shot suspend reads to the ViewModel.
 * - Wraps every write in [safeDbCall] to convert Room exceptions into typed
 *   [DataError.Database] errors instead of letting uncaught exceptions reach the UI.
 * - Encapsulates the "auto-create category" logic that is currently duplicated
 *   inside `PetViewModel.saveDirectoryEntry()`.
 *
 * **Non-responsibilities:**
 * - Does not hold UI state.
 * - Does not schedule alarms (directory entries have no associated alarms).
 * - Does not import from or know about [BackupRepository].
 */
class DirectoryRepository internal constructor(
    private val localSource: DirectoryDataSource
) {

    // ── Observe (no AppResult wrapping — Flows are inherently reactive) ───────

    fun observeCategories(): Flow<List<DirectoryCategory>> =
        localSource.observeCategories()

    fun observeEntries(): Flow<List<DirectoryEntry>> =
        localSource.observeEntries()

    fun observeEntriesByCategory(categoryId: Long): Flow<List<DirectoryEntry>> =
        localSource.observeEntriesByCategory(categoryId)

    /** Observes all categories that belong to a specific [DirectoryType]. */
    fun observeCategoriesByType(type: DirectoryType): Flow<List<DirectoryCategory>> =
        localSource.observeCategoriesByType(type)

    /**
     * Observes entries with optional type and/or category filters.
     * Passing null for either parameter disables that filter.
     */
    fun observeEntriesFiltered(
        type: DirectoryType? = null,
        categoryId: Long? = null
    ): Flow<List<DirectoryEntry>> =
        localSource.observeEntriesFiltered(type = type, categoryId = categoryId)

    // ── One-shot reads (used by BackupRepository and ViewModel lookups) ───────

    suspend fun getCategoriesOnce(): List<DirectoryCategory> =
        localSource.getCategoriesOnce()

    suspend fun getEntriesOnce(): List<DirectoryEntry> =
        localSource.getEntriesOnce()

    suspend fun getEntryById(id: Long): DirectoryEntry? =
        localSource.getEntryById(id)

    suspend fun getCategoryById(id: Long): DirectoryCategory? =
        localSource.getCategoryById(id)

    /**
     * Case-insensitive, trimmed lookup for a category by name and type.
     * Returns null if no match — callers use this to implement find-or-create.
     */
    suspend fun getCategoryByNameAndType(name: String, type: DirectoryType): DirectoryCategory? =
        localSource.getCategoryByNameAndType(name, type)

    // ── Counts (used for usage checks before deletion) ────────────────────────

    /** Number of [DirectoryEntry] rows in the given category. */
    suspend fun countEntriesForCategory(categoryId: Long): Int =
        localSource.countEntriesForCategory(categoryId)

    /** Number of tasks (all kinds) referencing a directory entry. */
    suspend fun countTasksLinkingEntry(entryId: Long): Int =
        localSource.countTasksLinkingEntry(entryId)

    /** Number of events referencing a directory entry. */
    suspend fun countEventsLinkingEntry(entryId: Long): Int =
        localSource.countEventsLinkingEntry(entryId)

    // ── Writes ────────────────────────────────────────────────────────────────

    /**
     * Inserts or updates a [DirectoryCategory].
     *
     * A [category] with `id == 0L` is treated as a new record (insert);
     * any other ID triggers an update.
     *
     * @return [AppResult.Success] carrying the persisted category's row ID.
     */
    suspend fun saveCategory(
        category: DirectoryCategory
    ): AppResult<Long, DataError.Database> = safeDbCall {
        if (category.id == 0L) {
            localSource.insertCategory(category)
        } else {
            localSource.updateCategory(category)
            category.id
        }
    }

    /**
     * Inserts or updates a [DirectoryEntry].
     *
     * If [newCategoryName] is non-null, a new [DirectoryCategory] is created
     * automatically using [entry.type] and the provided name before the entry
     * is persisted.  This consolidates the "auto-create category" logic that is
     * currently duplicated in `PetViewModel.saveDirectoryEntry()`.
     *
     * @return [AppResult.Success] carrying the persisted entry's row ID on
     *         success, or [AppResult.Error] with [DataError.Database] on failure.
     */
    suspend fun saveEntry(
        entry: DirectoryEntry,
        newCategoryName: String? = null
    ): AppResult<Long, DataError.Database> = safeDbCall {
        val resolvedCategoryId: Long = when {
            newCategoryName != null -> {
                val newCat = DirectoryCategory(
                    name = newCategoryName,
                    type = entry.type,
                    isDefault = false
                )
                localSource.insertCategory(newCat)
            }
            else -> entry.categoryId
        }
        val resolved = entry.copy(categoryId = resolvedCategoryId)
        if (resolved.id == 0L) {
            localSource.insertEntry(resolved)
        } else {
            localSource.updateEntry(resolved)
            resolved.id
        }
    }

    /**
     * Deletes a [DirectoryEntry], first nullifying all FK references to it in
     * `pet_tasks` and `pet_events` so no dangling pointers remain.
     *
     * The three steps (clear task refs → clear event refs → delete entry) run
     * inside a single [safeDbCall] so any failure surfaces as a typed
     * [DataError.Database] error.
     *
     * @return [AppResult.Success] with [Unit] on success, or
     *         [AppResult.Error] with [DataError.Database] on failure.
     */
    suspend fun deleteEntry(
        entry: DirectoryEntry
    ): AppResult<Unit, DataError.Database> = safeDbCall {
        localSource.clearTaskReferences(entry.id)
        localSource.clearEventReferences(entry.id)
        localSource.deleteEntry(entry)
    }

    /**
     * Deletes a [DirectoryCategory].
     *
     * When [force] is `false` (default) the category is deleted unconditionally;
     * Room's `CASCADE` constraint on `directory_entries.categoryId` will
     * automatically remove all child entries.
     *
     * When [force] is `true`, [LocalDirectoryDataSource.clearCategoryReferencesInEntries]
     * is called first so that the intent is explicit in the call chain (see that
     * method's KDoc for details on the current CASCADE behaviour).
     *
     * @return [AppResult.Success] with [Unit] on success, or
     *         [AppResult.Error] with [DataError.Database] on failure.
     */
    suspend fun deleteCategory(
        category: DirectoryCategory,
        force: Boolean = false
    ): AppResult<Unit, DataError.Database> = safeDbCall {
        if (force) {
            localSource.clearCategoryReferencesInEntries(category.id)
        }
        localSource.deleteCategory(category)
    }

    // ── Backup support ────────────────────────────────────────────────────────

    /**
     * Bulk-inserts categories during a backup restore.
     * Called only by `BackupRepository` / `BackupImporter`.
     * FK-safe insertion order (categories before entries) is enforced by the
     * caller.
     */
    suspend fun bulkInsertCategories(categories: List<DirectoryCategory>) {
        categories.forEach { localSource.insertCategory(it) }
    }

    /**
     * Bulk-inserts entries during a backup restore.
     * Called only by `BackupRepository` / `BackupImporter`.
     * Must be called **after** [bulkInsertCategories] for the same restore
     * operation to satisfy the `categoryId` foreign key.
     */
    suspend fun bulkInsertEntries(entries: List<DirectoryEntry>) {
        entries.forEach { localSource.insertEntry(it) }
    }
}
