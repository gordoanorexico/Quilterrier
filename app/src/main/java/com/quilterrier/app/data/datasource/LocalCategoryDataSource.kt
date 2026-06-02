package com.quilterrier.app.data.datasource

import com.quilterrier.app.data.Category
import com.quilterrier.app.data.PetDao
import kotlinx.coroutines.flow.Flow

/**
 * Thin wrapper around [PetDao] for general task/event category operations.
 *
 * **Design constraints:**
 * - `internal` visibility: only [com.quilterrier.app.data.repository.CategoryRepository]
 *   may instantiate this class (via [com.quilterrier.app.data.AppModule]).
 * - No business logic. No [com.quilterrier.app.data.result.AppResult] wrapping —
 *   that responsibility belongs to the Repository layer.
 * - Returns raw Room types; any domain mapping is the Repository's concern.
 * - No `try/catch`: exceptions propagate up so the Repository can map them to
 *   a typed [com.quilterrier.app.data.result.DataError].
 */
internal class LocalCategoryDataSource(private val dao: PetDao) : CategoryDataSource {

    // ── Flows ──────────────────────────────────────────────────────────────────

    override fun observeCategories(): Flow<List<Category>> =
        dao.getAllCategories()

    // ── One-shot reads ────────────────────────────────────────────────────────

    override suspend fun getAllCategoriesOnce(): List<Category> =
        dao.getAllCategoriesOnce()

    // ── Counts ────────────────────────────────────────────────────────────────

    override suspend fun countTasksWithCategory(categoryId: String): Int =
        dao.countTasksWithCategory(categoryId)

    override suspend fun countEventsWithCategory(categoryId: String): Int =
        dao.countEventsWithCategory(categoryId)

    // ── Writes ────────────────────────────────────────────────────────────────

    override suspend fun insertCategory(category: Category) =
        dao.insertCategory(category)

    override suspend fun insertCategories(categories: List<Category>) =
        dao.insertCategories(categories)

    override suspend fun updateCategory(category: Category) =
        dao.updateCategory(category)

    override suspend fun deleteCategory(category: Category) =
        dao.deleteCategory(category)
}
