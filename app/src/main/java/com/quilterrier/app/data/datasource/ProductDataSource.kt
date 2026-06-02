package com.quilterrier.app.data.datasource

import com.quilterrier.app.data.Product
import com.quilterrier.app.data.ProductCategory
import com.quilterrier.app.data.ProductStoreLink
import kotlinx.coroutines.flow.Flow

/**
 * Contract for product-related persistence operations.
 *
 * [LocalProductDataSource] is the production implementation backed by [PetDao].
 * Test code may supply a [FakeProductDataSource] (or any other in-memory
 * implementation) without touching the Room layer.
 *
 * Internal visibility: only [com.quilterrier.app.data.repository.ProductRepository]
 * and [com.quilterrier.app.data.AppModule] may reference this interface.
 */
internal interface ProductDataSource {

    // ── Flows ──────────────────────────────────────────────────────────────────

    fun observeProductCategories(): Flow<List<ProductCategory>>
    fun observeProducts(): Flow<List<Product>>
    fun observeProductStoreLinks(): Flow<List<ProductStoreLink>>
    fun observeProductsFiltered(categoryId: Long?): Flow<List<Product>>
    fun observeStoreIdsForProduct(productId: Long): Flow<List<Long>>

    // ── One-shot reads ────────────────────────────────────────────────────────

    suspend fun getProductCategoriesOnce(): List<ProductCategory>
    suspend fun getProductsOnce(): List<Product>
    suspend fun getStoreLinksOnce(): List<ProductStoreLink>
    suspend fun getProductCategoryById(id: Long): ProductCategory?
    suspend fun getProductCategoryByName(name: String): ProductCategory?
    suspend fun getProductById(id: Long): Product?
    suspend fun getStoreIdsForProductOnce(productId: Long): List<Long>

    // ── Counts (for usage checks and guard checks before deletion) ─────────────

    suspend fun countProductsWithCategory(categoryId: Long): Int
    suspend fun countTasksWithProduct(productId: Long): Int
    suspend fun countEventsWithProduct(productId: Long): Int

    // ── Writes — ProductCategory ──────────────────────────────────────────────

    suspend fun insertProductCategory(category: ProductCategory): Long
    suspend fun updateProductCategory(category: ProductCategory)
    suspend fun deleteProductCategory(category: ProductCategory)

    // ── Writes — Product ─────────────────────────────────────────────────────

    suspend fun insertProduct(product: Product): Long
    suspend fun updateProduct(product: Product)
    suspend fun deleteProduct(product: Product)

    // ── Writes — ProductStoreLink ─────────────────────────────────────────────

    /**
     * Atomically replaces all store links for [productId] with [storeIds].
     * Delegates to [PetDao.replaceProductStoreLinks] which wraps both operations
     * in a single `@Transaction`.
     */
    suspend fun replaceProductStoreLinks(productId: Long, storeIds: List<Long>)
    suspend fun deleteProductStoreLinksForProduct(productId: Long)
    suspend fun insertProductStoreLinks(links: List<ProductStoreLink>)

    // ── Cleanup (called before product deletion to nullify FK columns) ─────────

    /** Nullifies `productId` on all tasks referencing this product. */
    suspend fun clearTaskProductReferences(productId: Long)

    /** Nullifies `productId` on all events referencing this product. */
    suspend fun clearEventProductReferences(productId: Long)
}
