package com.quilterrier.app.data.repository

import com.quilterrier.app.data.Product
import com.quilterrier.app.data.ProductCategory
import com.quilterrier.app.data.ProductStoreLink
import com.quilterrier.app.data.datasource.ProductDataSource
import com.quilterrier.app.data.result.AppResult
import com.quilterrier.app.data.result.DataError
import com.quilterrier.app.data.result.safeDbCall
import kotlinx.coroutines.flow.Flow

/**
 * Single source of truth for product data ([Product], [ProductCategory],
 * [ProductStoreLink]).
 *
 * **Responsibilities:**
 * - Exposes reactive [Flow]s and one-shot suspend reads to [PetViewModel].
 * - Wraps every write operation in [safeDbCall] to convert Room exceptions into
 *   typed [DataError.Database] errors, enabling exhaustive error handling at
 *   every call site.
 * - Encapsulates the "auto-create product category" and "replace store links"
 *   logic that previously lived inside `PetViewModel.saveProduct()`.
 *
 * **Non-responsibilities:**
 * - Does not hold UI state.
 * - Does not validate cross-repository constraints (e.g. checking that store
 *   entry IDs belong to [DirectoryType.PLACE] — that lookup stays in the
 *   ViewModel until a future phase co-locates it here).
 * - Does not know about [BackupRepository] or alarm scheduling.
 */
class ProductRepository internal constructor(
    private val localSource: ProductDataSource
) {

    // ── Observe (no AppResult wrapping — Flows are inherently reactive) ───────

    fun observeProductCategories(): Flow<List<ProductCategory>> =
        localSource.observeProductCategories()

    fun observeProducts(): Flow<List<Product>> =
        localSource.observeProducts()

    fun observeProductStoreLinks(): Flow<List<ProductStoreLink>> =
        localSource.observeProductStoreLinks()

    /** Observes products, optionally filtered by [categoryId] (null = no filter). */
    fun observeProductsFiltered(categoryId: Long?): Flow<List<Product>> =
        localSource.observeProductsFiltered(categoryId)

    /** Observes the list of directory-entry IDs linked as stores for a given product. */
    fun observeStoreIdsForProduct(productId: Long): Flow<List<Long>> =
        localSource.observeStoreIdsForProduct(productId)

    // ── One-shot reads (used by BackupRepository and ViewModel lookups) ───────

    suspend fun getProductCategoriesOnce(): List<ProductCategory> =
        localSource.getProductCategoriesOnce()

    suspend fun getProductsOnce(): List<Product> =
        localSource.getProductsOnce()

    suspend fun getStoreLinksOnce(): List<ProductStoreLink> =
        localSource.getStoreLinksOnce()

    suspend fun getProductCategoryById(id: Long): ProductCategory? =
        localSource.getProductCategoryById(id)

    suspend fun getProductById(id: Long): Product? =
        localSource.getProductById(id)

    // ── Usage counts (used for guard checks before deletion) ──────────────────

    suspend fun countProductsWithCategory(categoryId: Long): Int =
        localSource.countProductsWithCategory(categoryId)

    suspend fun countTasksWithProduct(productId: Long): Int =
        localSource.countTasksWithProduct(productId)

    suspend fun countEventsWithProduct(productId: Long): Int =
        localSource.countEventsWithProduct(productId)

    // ── Writes ────────────────────────────────────────────────────────────────

    /**
     * Inserts or updates a [ProductCategory].
     *
     * A [category] with `id == 0L` is treated as a new record (insert);
     * any other ID triggers an update.
     *
     * @return [AppResult.Success] carrying the persisted category's row ID.
     */
    suspend fun saveProductCategory(
        category: ProductCategory
    ): AppResult<Long, DataError.Database> = safeDbCall {
        if (category.id == 0L) {
            localSource.insertProductCategory(category)
        } else {
            localSource.updateProductCategory(category)
            category.id
        }
    }

    /**
     * Deletes a [ProductCategory].
     *
     * Room's `CASCADE` constraint on `products.categoryId` will automatically
     * remove all child products.  The caller (ViewModel) is responsible for
     * first checking [countProductsWithCategory] and prompting the user if
     * products would be cascade-deleted.
     *
     * @return [AppResult.Success] with [Unit] on success, or
     *         [AppResult.Error] with [DataError.Database] on failure.
     */
    suspend fun deleteProductCategory(
        category: ProductCategory
    ): AppResult<Unit, DataError.Database> = safeDbCall {
        localSource.deleteProductCategory(category)
    }

    /**
     * Inserts or updates a [Product], auto-creating the [ProductCategory] by
     * name if it does not exist yet.
     *
     * The find-or-create category lookup uses a case-insensitive, trimmed name
     * match — mirroring the behaviour of the pre-repository `saveProduct` in
     * `PetViewModel`.
     *
     * **Store-link validation:** [validStoreEntryIds] must already be filtered
     * to PLACE-type directory entries by the caller (currently the ViewModel,
     * which has access to [DirectoryRepository]).  The repository stores
     * whatever IDs it receives; it does not perform cross-repository type checks.
     *
     * @param productId   Existing product ID to update; null = new product.
     * @param categoryName Name of the product category (find-or-create).
     * @param name         Product display name (must not be blank — caller validates).
     * @param brand        Optional brand string (already trimmed by caller).
     * @param model        Optional model string (already trimmed by caller).
     * @param linkUri      Optional external link (already trimmed by caller).
     * @param imageUri     Optional image URI (already trimmed by caller).
     * @param description  Optional description (already trimmed by caller).
     * @param validStoreEntryIds  Caller-validated list of PLACE directory entry IDs
     *                            to link as stores for this product.
     * @param createdAt    Override creation timestamp; null = use current time for new records.
     * @return [AppResult.Success] carrying the saved product's row ID.
     */
    suspend fun saveProduct(
        productId: Long?,
        categoryName: String,
        name: String,
        brand: String?,
        model: String?,
        linkUri: String?,
        imageUri: String?,
        description: String?,
        validStoreEntryIds: List<Long>,
        createdAt: Long?
    ): AppResult<Long, DataError.Database> = safeDbCall {
        // Find-or-create the product category
        val existingCategory = localSource.getProductCategoryByName(categoryName)
        val categoryId = existingCategory?.id ?: localSource.insertProductCategory(
            ProductCategory(name = categoryName, isDefault = false)
        )

        // Resolve existing product (for update vs. insert decision)
        val existingProduct = productId?.let { localSource.getProductById(it) }
        val product = Product(
            id = existingProduct?.id ?: productId ?: 0L,
            categoryId = categoryId,
            name = name,
            brand = brand,
            model = model,
            linkUri = linkUri,
            imageUri = imageUri,
            description = description,
            createdAt = existingProduct?.createdAt ?: createdAt ?: System.currentTimeMillis()
        )

        val savedProductId = if (existingProduct != null) {
            localSource.updateProduct(product)
            existingProduct.id
        } else {
            val insertedId = localSource.insertProduct(product)
            // If product.id was pre-set (e.g. backup restore), preserve it; otherwise use the
            // auto-generated insertedId returned by Room.
            if (product.id != 0L) product.id else insertedId
        }

        if (savedProductId > 0L) {
            localSource.replaceProductStoreLinks(savedProductId, validStoreEntryIds)
        }

        savedProductId
    }

    /**
     * Inserts a [Product] row directly (used for backup restore or simple add).
     *
     * @return [AppResult.Success] with the new row ID.
     */
    suspend fun insertProduct(product: Product): AppResult<Long, DataError.Database> = safeDbCall {
        localSource.insertProduct(product)
    }

    /**
     * Updates an existing [Product] row in-place.
     *
     * @return [AppResult.Success] with [Unit] on success.
     */
    suspend fun updateProduct(product: Product): AppResult<Unit, DataError.Database> = safeDbCall {
        localSource.updateProduct(product)
    }

    /**
     * Deletes a [Product], atomically:
     * 1. Nullifies `productId` on all tasks that reference it.
     * 2. Nullifies `productId` on all events that reference it.
     * 3. Removes all [ProductStoreLink] rows for this product.
     * 4. Deletes the [Product] row itself.
     *
     * All four steps run inside a single [safeDbCall] so any failure surfaces
     * as a typed [DataError.Database] error.
     *
     * @return [AppResult.Success] with [Unit] on success, or
     *         [AppResult.Error] with [DataError.Database] on failure.
     */
    suspend fun deleteProduct(
        product: Product
    ): AppResult<Unit, DataError.Database> = safeDbCall {
        localSource.clearTaskProductReferences(product.id)
        localSource.clearEventProductReferences(product.id)
        localSource.deleteProductStoreLinksForProduct(product.id)
        localSource.deleteProduct(product)
    }

    // ── Backup support ────────────────────────────────────────────────────────

    /**
     * Bulk-inserts product categories during a backup restore.
     * Called only by `BackupRepository` / `BackupImporter`.
     * FK-safe insertion order (categories before products) is enforced by the caller.
     */
    suspend fun bulkInsertProductCategories(categories: List<ProductCategory>) {
        categories.forEach { localSource.insertProductCategory(it) }
    }

    /**
     * Bulk-inserts products during a backup restore.
     * Must be called **after** [bulkInsertProductCategories] for the same restore
     * operation to satisfy the `categoryId` foreign key.
     */
    suspend fun bulkInsertProducts(products: List<Product>) {
        products.forEach { localSource.insertProduct(it) }
    }

    /**
     * Bulk-inserts product store links during a backup restore.
     * Must be called **after** [bulkInsertProducts] (and after directory entries
     * have been restored) to satisfy both foreign keys.
     */
    suspend fun bulkInsertProductStoreLinks(links: List<ProductStoreLink>) {
        localSource.insertProductStoreLinks(links)
    }
}
