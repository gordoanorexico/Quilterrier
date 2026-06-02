package com.quilterrier.app.data.datasource

import com.quilterrier.app.data.DirectoryCategory
import com.quilterrier.app.data.DirectoryEntry
import com.quilterrier.app.data.DirectoryType
import com.quilterrier.app.data.PetDao
import kotlinx.coroutines.flow.Flow

/**
 * Thin wrapper around [PetDao] for directory-related operations.
 *
 * **Design constraints:**
 * - `internal` visibility: only [com.quilterrier.app.data.repository.DirectoryRepository]
 *   may instantiate this class.
 * - No business logic. No [com.quilterrier.app.data.result.AppResult] wrapping —
 *   that responsibility belongs to the Repository layer.
 * - Returns raw Room types ([DirectoryEntry], [DirectoryCategory]); any domain
 *   mapping is the Repository's concern.
 * - No `try/catch`: exceptions propagate up so the Repository can map them to
 *   a typed [com.quilterrier.app.data.result.DataError].
 */
internal class LocalDirectoryDataSource(private val dao: PetDao) : DirectoryDataSource {

    // ── Observe (live Flows) ──────────────────────────────────────────────────

    override fun observeCategories(): Flow<List<DirectoryCategory>> =
        dao.getAllDirectoryCategories()

    override fun observeEntries(): Flow<List<DirectoryEntry>> =
        dao.getAllDirectoryEntries()

    /**
     * Observes entries belonging to a single category.
     *
     * Delegates to [PetDao.getDirectoryEntriesFiltered] with only the
     * `categoryId` filter active (type left null = no type filter).
     */
    override fun observeEntriesByCategory(categoryId: Long): Flow<List<DirectoryEntry>> =
        dao.getDirectoryEntriesFiltered(categoryId = categoryId)

    /** Observes categories of a specific [DirectoryType]. */
    override fun observeCategoriesByType(type: DirectoryType): Flow<List<DirectoryCategory>> =
        dao.getDirectoryCategoriesByType(type)

    /**
     * Observes entries with optional type and category filters.
     * Either parameter may be null to skip that filter.
     */
    override fun observeEntriesFiltered(
        type: DirectoryType?,
        categoryId: Long?
    ): Flow<List<DirectoryEntry>> =
        dao.getDirectoryEntriesFiltered(type = type, categoryId = categoryId)

    // ── One-shot reads (backup / alarm reschedule) ────────────────────────────

    override suspend fun getCategoriesOnce(): List<DirectoryCategory> =
        dao.getAllDirectoryCategoriesOnce()

    override suspend fun getEntriesOnce(): List<DirectoryEntry> =
        dao.getAllDirectoryEntriesOnce()

    override suspend fun getEntryById(id: Long): DirectoryEntry? =
        dao.getDirectoryEntryById(id)

    override suspend fun getCategoryById(id: Long): DirectoryCategory? =
        dao.getDirectoryCategoryById(id)

    /** Case-insensitive, trimmed lookup; returns null if no match. */
    override suspend fun getCategoryByNameAndType(name: String, type: DirectoryType): DirectoryCategory? =
        dao.getDirectoryCategoryByNameAndType(name, type)

    // ── Writes ────────────────────────────────────────────────────────────────

    override suspend fun insertCategory(category: DirectoryCategory): Long =
        dao.insertDirectoryCategory(category)

    override suspend fun updateCategory(category: DirectoryCategory) =
        dao.updateDirectoryCategory(category)

    override suspend fun deleteCategory(category: DirectoryCategory) =
        dao.deleteDirectoryCategory(category)

    override suspend fun insertEntry(entry: DirectoryEntry): Long =
        dao.insertDirectoryEntry(entry)

    override suspend fun updateEntry(entry: DirectoryEntry) =
        dao.updateDirectoryEntry(entry)

    override suspend fun deleteEntry(entry: DirectoryEntry) =
        dao.deleteDirectoryEntry(entry)

    // ── Reference / cleanup helpers ───────────────────────────────────────────

    /**
     * Explicitly removes all entries that belong to [categoryId] before the
     * category row itself is deleted.
     *
     * NOTE: The `directory_entries` table defines `categoryId` with
     * `ForeignKey.onDelete = CASCADE`, so Room will cascade-delete child rows
     * automatically when the parent category is removed.  This method exists
     * to make the intent of a "force delete" explicit in calling code and to
     * satisfy the DataSource contract established in the refactoring plan.
     * If a future migration changes the FK strategy (e.g. `SET DEFAULT`), this
     * is the single place to update the cleanup logic.
     */
    override suspend fun clearCategoryReferencesInEntries(categoryId: Long) {
        // CASCADE on the FK handles physical deletion; this is intentionally a
        // no-op.  The Repository calls deleteCategory() immediately after, which
        // triggers the cascade.  Add explicit pre-deletion logic here if the FK
        // strategy ever changes to SET NULL / SET DEFAULT.
    }

    /**
     * Returns the number of [DirectoryEntry] rows associated with [categoryId].
     * Used by [com.quilterrier.app.data.repository.DirectoryRepository] to guard
     * against accidental category deletion when there are linked entries and
     * `force = false`.
     */
    override suspend fun countEntriesForCategory(categoryId: Long): Int =
        dao.countDirectoryEntriesWithCategory(categoryId)

    // ── Cross-entity reference counts and cleanup (used during entry deletion) ─
    //
    // These methods touch pet_tasks / pet_events, which are not "directory" tables.
    // They live here temporarily because TaskDataSource and EventDataSource don't
    // exist yet (Phase 4 of the migration).  Move them once those DataSources are
    // created.

    /** Number of tasks (including template parents and sub-tasks) that reference [entryId]. */
    override suspend fun countTasksLinkingEntry(entryId: Long): Int =
        dao.countTasksWithDirectoryEntry(entryId)

    /** Number of events that reference [entryId]. */
    override suspend fun countEventsLinkingEntry(entryId: Long): Int =
        dao.countEventsWithDirectoryEntry(entryId)

    /**
     * Nullifies all task FK columns that point to [entryId].
     * Must be called before [deleteEntry] to avoid dangling references.
     */
    override suspend fun clearTaskReferences(entryId: Long) =
        dao.clearTaskDirectoryEntryReferences(entryId)

    /**
     * Nullifies all event FK columns that point to [entryId].
     * Must be called before [deleteEntry] to avoid dangling references.
     */
    override suspend fun clearEventReferences(entryId: Long) =
        dao.clearEventDirectoryEntryReferences(entryId)
}
