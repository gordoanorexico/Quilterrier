package com.quilterrier.app.data.repository

import com.quilterrier.app.data.Category
import com.quilterrier.app.data.datasource.CategoryDataSource
import com.quilterrier.app.data.result.AppResult
import com.quilterrier.app.data.result.DataError
import com.quilterrier.app.data.result.safeDbCall
import kotlinx.coroutines.flow.Flow

/**
 * Single source of truth for general task/event [Category] data.
 *
 * **Responsibilities:**
 * - Exposes a reactive [Flow] and one-shot suspend reads to [PetViewModel].
 * - Wraps every write operation in [safeDbCall] to convert Room exceptions into
 *   typed [DataError.Database] errors, enabling exhaustive error handling at
 *   every call site.
 * - Exposes [countTasksWithCategory] and [countEventsWithCategory] so the
 *   ViewModel can guard against deleting categories that are still in use.
 *   The guard logic (comparing counts > 0 and calling `onInUse()`) stays in
 *   the ViewModel — the repository only answers the count query.
 *
 * **Non-responsibilities:**
 * - Does not hold UI state.
 * - Does not know about [BackupRepository] or alarm scheduling.
 */
class CategoryRepository internal constructor(
    private val localSource: CategoryDataSource
) {

    // ── Observe (no AppResult wrapping — Flows are inherently reactive) ───────

    fun observeAll(): Flow<List<Category>> =
        localSource.observeCategories()

    // ── One-shot reads ────────────────────────────────────────────────────────

    suspend fun getAllOnce(): List<Category> =
        localSource.getAllCategoriesOnce()

    // ── Usage counts (called by ViewModel before deletion) ────────────────────

    suspend fun countTasksWithCategory(categoryId: String): Int =
        localSource.countTasksWithCategory(categoryId)

    suspend fun countEventsWithCategory(categoryId: String): Int =
        localSource.countEventsWithCategory(categoryId)

    // ── Writes ────────────────────────────────────────────────────────────────

    /**
     * Inserts a [Category] row.
     *
     * @return [AppResult.Success] with [Unit] on success.
     */
    suspend fun insert(category: Category): AppResult<Unit, DataError.Database> = safeDbCall {
        localSource.insertCategory(category)
    }

    /**
     * Updates an existing [Category] row in-place.
     *
     * @return [AppResult.Success] with [Unit] on success.
     */
    suspend fun update(category: Category): AppResult<Unit, DataError.Database> = safeDbCall {
        localSource.updateCategory(category)
    }

    /**
     * Deletes a [Category].
     *
     * The caller (ViewModel) is responsible for first checking
     * [countTasksWithCategory] and [countEventsWithCategory] and prompting
     * the user if the category is still in use.
     *
     * @return [AppResult.Success] with [Unit] on success.
     */
    suspend fun delete(category: Category): AppResult<Unit, DataError.Database> = safeDbCall {
        localSource.deleteCategory(category)
    }

    // ── Backup support ────────────────────────────────────────────────────────

    /**
     * Bulk-inserts categories during a backup restore.
     * Must be called **before** tasks or events that reference these categories
     * to satisfy FK constraints.
     */
    suspend fun bulkInsertCategories(categories: List<Category>) {
        localSource.insertCategories(categories)
    }
}
