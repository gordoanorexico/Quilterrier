package com.quilterrier.app.data.datasource

import com.quilterrier.app.data.Category
import kotlinx.coroutines.flow.Flow

/**
 * Contract for general task/event category persistence operations.
 *
 * **Scope note:** this interface covers the [Category] model (task and event
 * categories), NOT [com.quilterrier.app.data.DirectoryCategory].
 *
 * [LocalCategoryDataSource] is the production implementation backed by [PetDao].
 * Test code may supply a [FakeCategoryDataSource] (or any other in-memory
 * implementation) without touching the Room layer.
 *
 * Internal visibility: only [com.quilterrier.app.data.repository.CategoryRepository]
 * and [com.quilterrier.app.data.AppModule] may reference this interface.
 */
internal interface CategoryDataSource {

    // ── Flows ──────────────────────────────────────────────────────────────────

    fun observeCategories(): Flow<List<Category>>

    // ── One-shot reads ────────────────────────────────────────────────────────

    suspend fun getAllCategoriesOnce(): List<Category>

    // ── Counts (for usage guards before deletion) ─────────────────────────────

    suspend fun countTasksWithCategory(categoryId: String): Int
    suspend fun countEventsWithCategory(categoryId: String): Int

    // ── Writes ────────────────────────────────────────────────────────────────

    suspend fun insertCategory(category: Category)

    /** Bulk insert — used during backup restore. */
    suspend fun insertCategories(categories: List<Category>)

    suspend fun updateCategory(category: Category)
    suspend fun deleteCategory(category: Category)
}
