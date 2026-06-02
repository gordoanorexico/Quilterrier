package com.quilterrier.app.data.datasource

import com.quilterrier.app.data.PetDao
import com.quilterrier.app.data.Product
import com.quilterrier.app.data.ProductCategory
import com.quilterrier.app.data.ProductStoreLink
import kotlinx.coroutines.flow.Flow

/**
 * Thin wrapper around [PetDao] for product-related operations.
 *
 * **Design constraints:**
 * - `internal` visibility: only [com.quilterrier.app.data.repository.ProductRepository]
 *   may instantiate this class (via [com.quilterrier.app.data.AppModule]).
 * - No business logic. No [com.quilterrier.app.data.result.AppResult] wrapping —
 *   that responsibility belongs to the Repository layer.
 * - Returns raw Room types; any domain mapping is the Repository's concern.
 * - No `try/catch`: exceptions propagate up so the Repository can map them to
 *   a typed [com.quilterrier.app.data.result.DataError].
 */
internal class LocalProductDataSource(private val dao: PetDao) : ProductDataSource {

    // ── Flows ──────────────────────────────────────────────────────────────────

    override fun observeProductCategories(): Flow<List<ProductCategory>> =
        dao.getAllProductCategories()

    override fun observeProducts(): Flow<List<Product>> =
        dao.getAllProducts()

    override fun observeProductStoreLinks(): Flow<List<ProductStoreLink>> =
        dao.getAllProductStoreLinks()

    override fun observeProductsFiltered(categoryId: Long?): Flow<List<Product>> =
        dao.getProductsFiltered(categoryId)

    override fun observeStoreIdsForProduct(productId: Long): Flow<List<Long>> =
        dao.getStoreIdsForProduct(productId)

    // ── One-shot reads ────────────────────────────────────────────────────────

    override suspend fun getProductCategoriesOnce(): List<ProductCategory> =
        dao.getAllProductCategoriesOnce()

    override suspend fun getProductsOnce(): List<Product> =
        dao.getAllProductsOnce()

    override suspend fun getStoreLinksOnce(): List<ProductStoreLink> =
        dao.getAllProductStoreLinksOnce()

    override suspend fun getProductCategoryById(id: Long): ProductCategory? =
        dao.getProductCategoryById(id)

    /** Case-insensitive, trimmed lookup; returns null if no match. */
    override suspend fun getProductCategoryByName(name: String): ProductCategory? =
        dao.getProductCategoryByName(name)

    override suspend fun getProductById(id: Long): Product? =
        dao.getProductById(id)

    override suspend fun getStoreIdsForProductOnce(productId: Long): List<Long> =
        dao.getStoreIdsForProductOnce(productId)

    // ── Counts ────────────────────────────────────────────────────────────────

    override suspend fun countProductsWithCategory(categoryId: Long): Int =
        dao.countProductsWithCategory(categoryId)

    override suspend fun countTasksWithProduct(productId: Long): Int =
        dao.countTasksWithProduct(productId)

    override suspend fun countEventsWithProduct(productId: Long): Int =
        dao.countEventsWithProduct(productId)

    // ── Writes — ProductCategory ──────────────────────────────────────────────

    override suspend fun insertProductCategory(category: ProductCategory): Long =
        dao.insertProductCategory(category)

    override suspend fun updateProductCategory(category: ProductCategory) =
        dao.updateProductCategory(category)

    override suspend fun deleteProductCategory(category: ProductCategory) =
        dao.deleteProductCategory(category)

    // ── Writes — Product ─────────────────────────────────────────────────────

    override suspend fun insertProduct(product: Product): Long =
        dao.insertProduct(product)

    override suspend fun updateProduct(product: Product) =
        dao.updateProduct(product)

    override suspend fun deleteProduct(product: Product) =
        dao.deleteProduct(product)

    // ── Writes — ProductStoreLink ─────────────────────────────────────────────

    override suspend fun replaceProductStoreLinks(productId: Long, storeIds: List<Long>) =
        dao.replaceProductStoreLinks(productId, storeIds)

    override suspend fun deleteProductStoreLinksForProduct(productId: Long) =
        dao.deleteProductStoreLinksForProduct(productId)

    override suspend fun insertProductStoreLinks(links: List<ProductStoreLink>) =
        dao.insertProductStoreLinks(links)

    // ── Cleanup ───────────────────────────────────────────────────────────────

    override suspend fun clearTaskProductReferences(productId: Long) =
        dao.clearTaskProductReferences(productId)

    override suspend fun clearEventProductReferences(productId: Long) =
        dao.clearEventProductReferences(productId)
}
