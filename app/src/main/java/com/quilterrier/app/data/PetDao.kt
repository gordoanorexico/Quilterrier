package com.quilterrier.app.data

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

/**
 * Lightweight projection for bulk pet-name lookups.
 * Used by DataSources to build a [Map]<petId, name> in a single query,
 * eliminating the N+1 problem in [AlarmScheduler.rescheduleAll] and the daily workers.
 */
data class PetIdName(val id: String, val name: String)

/**
 * Projection for the completed sub-task count per recurring parent.
 * Used by [TaskDataSource.getCompletedSubTasksCountsByAllParents] to batch-fetch counts
 * instead of issuing one query per parent inside a loop.
 */
data class ParentCompletionCount(
    @ColumnInfo(name = "parentId") val parentId: String,
    val count: Int
)

@Dao
interface PetDao {

    // ---------- Pets ----------

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPet(pet: Pet)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPets(pets: List<Pet>)

    @Update
    suspend fun updatePet(pet: Pet)

    @Delete
    suspend fun deletePet(pet: Pet)

    @Query("SELECT * FROM pets")
    fun getAllPets(): Flow<List<Pet>>

    @Query("SELECT * FROM pets")
    suspend fun getAllPetsOnce(): List<Pet>

    @Query("SELECT * FROM pets WHERE id = :petId")
    suspend fun getPetById(petId: String): Pet?

    /**
     * Bulk id→name projection used to build a pet-name map in one query.
     * Replaces the N+1 [getPetById] calls inside alarm-scheduling loops.
     */
    @Query("SELECT id, name FROM pets")
    suspend fun getAllPetIdNames(): List<PetIdName>

    // ---------- Tasks ----------

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertTask(task: PetTask)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertTasks(tasks: List<PetTask>)

    @Update
    suspend fun updateTask(task: PetTask)

    /** Visible tasks only — excludes hidden template parents (isTemplate=true) */
    @Query("SELECT * FROM pet_tasks WHERE isTemplate = 0")
    fun getAllTasks(): Flow<List<PetTask>>

    @Query("SELECT * FROM pet_tasks WHERE isTemplate = 0")
    suspend fun getAllTasksOnce(): List<PetTask>

    /** Raw lookup by ID — includes templates (used for editing) */
    @Query("SELECT * FROM pet_tasks WHERE id = :taskId")
    suspend fun getTaskById(taskId: String): PetTask?

    @Query("DELETE FROM pet_tasks WHERE id = :taskId")
    suspend fun deleteTaskById(taskId: String)

    /** All template (parent) tasks regardless of recurrence — used for full backup export */
    @Query("SELECT * FROM pet_tasks WHERE isTemplate = 1")
    suspend fun getAllTaskTemplatesOnce(): List<PetTask>

    /** All template (parent) tasks that have a recurrence rule — used by DailyTaskCreationWorker */
    @Query("SELECT * FROM pet_tasks WHERE isTemplate = 1 AND recurrentValue IS NOT NULL")
    suspend fun getRecurringParents(): List<PetTask>

    /** Observable recurring parents for dashboard projection of future occurrences. */
    @Query("SELECT * FROM pet_tasks WHERE isTemplate = 1 AND recurrentValue IS NOT NULL")
    fun getRecurringParentsFlow(): Flow<List<PetTask>>

    /** Sub-tasks belonging to a given parent (Flow for observation) */
    @Query("SELECT * FROM pet_tasks WHERE parentTaskId = :parentId")
    fun getSubTasksByParent(parentId: String): Flow<List<PetTask>>

    /** Sub-tasks belonging to a given parent (suspend for one-off reads) */
    @Query("SELECT * FROM pet_tasks WHERE parentTaskId = :parentId")
    suspend fun getSubTasksByParentOnce(parentId: String): List<PetTask>

    /** Duplicate-check: does a sub-task already exist at this exact timestamp? */
    @Query("SELECT * FROM pet_tasks WHERE parentTaskId = :parentId AND timestamp = :timestamp LIMIT 1")
    suspend fun getSubTaskByParentAndTimestamp(parentId: String, timestamp: Long): PetTask?

    /** Delete all non-completed sub-tasks of a parent (used when editing a series) */
    @Query("DELETE FROM pet_tasks WHERE parentTaskId = :parentId AND isCompleted = 0")
    suspend fun deleteSubTasksPendingByParent(parentId: String)

    /** Count completed sub-tasks for a parent (used for repeatMaxCount end-condition check) */
    @Query("SELECT COUNT(*) FROM pet_tasks WHERE parentTaskId = :parentId AND isCompleted = 1")
    suspend fun getCompletedSubTasksCountByParent(parentId: String): Int

    /**
     * Batch completed-sub-task counts for ALL recurring parents in a single query.
     * Replaces the N [getCompletedSubTasksCountByParent] calls in the daily task worker.
     */
    @Query(
        """
        SELECT parentTaskId AS parentId, COUNT(*) AS count
        FROM pet_tasks
        WHERE parentTaskId IS NOT NULL AND isCompleted = 1
        GROUP BY parentTaskId
        """
    )
    suspend fun getCompletedSubTasksCountsByAllParents(): List<ParentCompletionCount>

    /**
     * Non-template sub-tasks whose timestamp falls within [fromMillis, toMillis).
     * Used by the daily task worker to check for duplicate sub-tasks created today
     * without issuing one query per parent × time-slot.
     */
    @Query(
        """
        SELECT * FROM pet_tasks
        WHERE parentTaskId IS NOT NULL AND isTemplate = 0
          AND timestamp >= :fromMillis AND timestamp < :toMillis
        """
    )
    suspend fun getSubTasksInRange(fromMillis: Long, toMillis: Long): List<PetTask>

    // ---------- Categories ----------

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertCategory(category: Category)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertCategories(categories: List<Category>)

    @Update
    suspend fun updateCategory(category: Category)

    @Delete
    suspend fun deleteCategory(category: Category)

    @Query("SELECT * FROM categories ORDER BY isDefault DESC, name ASC")
    fun getAllCategories(): Flow<List<Category>>

    @Query("SELECT * FROM categories ORDER BY isDefault DESC, name ASC")
    suspend fun getAllCategoriesOnce(): List<Category>

    @Query("SELECT * FROM categories WHERE id = :id")
    suspend fun getCategoryById(id: String): Category?

    @Query("SELECT COUNT(*) FROM pet_tasks WHERE categoryId = :categoryId")
    suspend fun countTasksWithCategory(categoryId: String): Int

    // ---------- Directory Categories ----------

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertDirectoryCategory(category: DirectoryCategory): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertDirectoryCategories(categories: List<DirectoryCategory>): List<Long>

    @Update
    suspend fun updateDirectoryCategory(category: DirectoryCategory)

    @Delete
    suspend fun deleteDirectoryCategory(category: DirectoryCategory)

    @Query("SELECT * FROM directory_categories ORDER BY isDefault DESC, name ASC")
    fun getAllDirectoryCategories(): Flow<List<DirectoryCategory>>

    @Query("SELECT * FROM directory_categories ORDER BY isDefault DESC, name ASC")
    suspend fun getAllDirectoryCategoriesOnce(): List<DirectoryCategory>

    @Query("SELECT * FROM directory_categories WHERE type = :type ORDER BY isDefault DESC, name ASC")
    fun getDirectoryCategoriesByType(type: DirectoryType): Flow<List<DirectoryCategory>>

    @Query("SELECT * FROM directory_categories WHERE type = :type ORDER BY isDefault DESC, name ASC")
    suspend fun getDirectoryCategoriesByTypeOnce(type: DirectoryType): List<DirectoryCategory>

    @Query("SELECT * FROM directory_categories WHERE id = :id")
    suspend fun getDirectoryCategoryById(id: Long): DirectoryCategory?

    @Query("SELECT * FROM directory_categories WHERE TRIM(LOWER(name)) = TRIM(LOWER(:name)) AND type = :type LIMIT 1")
    suspend fun getDirectoryCategoryByNameAndType(name: String, type: DirectoryType): DirectoryCategory?

    @Query("SELECT COUNT(*) FROM directory_entries WHERE categoryId = :categoryId")
    suspend fun countDirectoryEntriesWithCategory(categoryId: Long): Int

    // ---------- Directory Entries ----------

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertDirectoryEntry(entry: DirectoryEntry): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertDirectoryEntries(entries: List<DirectoryEntry>): List<Long>

    @Update
    suspend fun updateDirectoryEntry(entry: DirectoryEntry)

    @Delete
    suspend fun deleteDirectoryEntry(entry: DirectoryEntry)

    @Query("SELECT * FROM directory_entries WHERE id = :id")
    suspend fun getDirectoryEntryById(id: Long): DirectoryEntry?

    @Query("SELECT * FROM directory_entries ORDER BY name ASC")
    fun getAllDirectoryEntries(): Flow<List<DirectoryEntry>>

    @Query("SELECT * FROM directory_entries ORDER BY name ASC")
    suspend fun getAllDirectoryEntriesOnce(): List<DirectoryEntry>

    @Query(
        """
        SELECT COUNT(*) FROM pet_tasks
        WHERE personDirectoryEntryId = :entryId
           OR placeDirectoryEntryId = :entryId
           OR directoryEntryId = :entryId
        """
    )
    suspend fun countTasksWithDirectoryEntry(entryId: Long): Int

    @Query(
        """
        SELECT COUNT(*) FROM pet_events
        WHERE personDirectoryEntryId = :entryId
           OR placeDirectoryEntryId = :entryId
           OR directoryEntryId = :entryId
        """
    )
    suspend fun countEventsWithDirectoryEntry(entryId: Long): Int

    @Query(
        """
        UPDATE pet_tasks
        SET personDirectoryEntryId = CASE WHEN personDirectoryEntryId = :entryId THEN NULL ELSE personDirectoryEntryId END,
            placeDirectoryEntryId = CASE WHEN placeDirectoryEntryId = :entryId THEN NULL ELSE placeDirectoryEntryId END,
            directoryEntryId = CASE WHEN directoryEntryId = :entryId THEN NULL ELSE directoryEntryId END
        WHERE personDirectoryEntryId = :entryId
           OR placeDirectoryEntryId = :entryId
           OR directoryEntryId = :entryId
        """
    )
    suspend fun clearTaskDirectoryEntryReferences(entryId: Long)

    @Query(
        """
        UPDATE pet_events
        SET personDirectoryEntryId = CASE WHEN personDirectoryEntryId = :entryId THEN NULL ELSE personDirectoryEntryId END,
            placeDirectoryEntryId = CASE WHEN placeDirectoryEntryId = :entryId THEN NULL ELSE placeDirectoryEntryId END,
            directoryEntryId = CASE WHEN directoryEntryId = :entryId THEN NULL ELSE directoryEntryId END
        WHERE personDirectoryEntryId = :entryId
           OR placeDirectoryEntryId = :entryId
           OR directoryEntryId = :entryId
        """
    )
    suspend fun clearEventDirectoryEntryReferences(entryId: Long)

    @Query(
        """
        SELECT * FROM directory_entries
        WHERE (:type IS NULL OR type = :type)
          AND (:categoryId IS NULL OR categoryId = :categoryId)
        ORDER BY name ASC
        """
    )
    fun getDirectoryEntriesFiltered(
        type: DirectoryType? = null,
        categoryId: Long? = null
    ): Flow<List<DirectoryEntry>>

    // ---------- Product Categories ----------

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertProductCategory(category: ProductCategory): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertProductCategories(categories: List<ProductCategory>): List<Long>

    @Update
    suspend fun updateProductCategory(category: ProductCategory)

    @Delete
    suspend fun deleteProductCategory(category: ProductCategory)

    @Query("SELECT * FROM product_categories ORDER BY isDefault DESC, name ASC")
    fun getAllProductCategories(): Flow<List<ProductCategory>>

    @Query("SELECT * FROM product_categories ORDER BY isDefault DESC, name ASC")
    suspend fun getAllProductCategoriesOnce(): List<ProductCategory>

    @Query("SELECT * FROM product_categories WHERE id = :id")
    suspend fun getProductCategoryById(id: Long): ProductCategory?

    @Query("SELECT * FROM product_categories WHERE TRIM(LOWER(name)) = TRIM(LOWER(:name)) LIMIT 1")
    suspend fun getProductCategoryByName(name: String): ProductCategory?

    @Query("SELECT COUNT(*) FROM products WHERE categoryId = :categoryId")
    suspend fun countProductsWithCategory(categoryId: Long): Int

    // ---------- Products ----------

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertProduct(product: Product): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertProducts(products: List<Product>): List<Long>

    @Update
    suspend fun updateProduct(product: Product)

    @Delete
    suspend fun deleteProduct(product: Product)

    @Query("SELECT * FROM products WHERE id = :id")
    suspend fun getProductById(id: Long): Product?

    @Query("SELECT * FROM products ORDER BY name ASC")
    fun getAllProducts(): Flow<List<Product>>

    @Query("SELECT * FROM products ORDER BY name ASC")
    suspend fun getAllProductsOnce(): List<Product>

    @Query(
        """
        SELECT * FROM products
        WHERE (:categoryId IS NULL OR categoryId = :categoryId)
        ORDER BY name ASC
        """
    )
    fun getProductsFiltered(categoryId: Long? = null): Flow<List<Product>>

    @Query("SELECT COUNT(*) FROM pet_tasks WHERE productId = :productId")
    suspend fun countTasksWithProduct(productId: Long): Int

    @Query("SELECT COUNT(*) FROM pet_events WHERE productId = :productId")
    suspend fun countEventsWithProduct(productId: Long): Int

    @Query(
        """
        UPDATE pet_tasks
        SET productId = NULL
        WHERE productId = :productId
        """
    )
    suspend fun clearTaskProductReferences(productId: Long)

    @Query(
        """
        UPDATE pet_events
        SET productId = NULL
        WHERE productId = :productId
        """
    )
    suspend fun clearEventProductReferences(productId: Long)

    // ---------- Product Store Links ----------

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertProductStoreLink(link: ProductStoreLink)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertProductStoreLinks(links: List<ProductStoreLink>)

    @Delete
    suspend fun deleteProductStoreLink(link: ProductStoreLink)

    @Query("DELETE FROM product_store_links WHERE productId = :productId")
    suspend fun deleteProductStoreLinksForProduct(productId: Long)

    @Query("SELECT * FROM product_store_links ORDER BY productId ASC, directoryEntryId ASC")
    fun getAllProductStoreLinks(): Flow<List<ProductStoreLink>>

    @Query("SELECT * FROM product_store_links ORDER BY productId ASC, directoryEntryId ASC")
    suspend fun getAllProductStoreLinksOnce(): List<ProductStoreLink>

    @Query("SELECT directoryEntryId FROM product_store_links WHERE productId = :productId ORDER BY directoryEntryId ASC")
    fun getStoreIdsForProduct(productId: Long): Flow<List<Long>>

    @Query("SELECT directoryEntryId FROM product_store_links WHERE productId = :productId ORDER BY directoryEntryId ASC")
    suspend fun getStoreIdsForProductOnce(productId: Long): List<Long>

    @Transaction
    suspend fun replaceProductStoreLinks(productId: Long, storeIds: List<Long>) {
        deleteProductStoreLinksForProduct(productId)
        if (storeIds.isNotEmpty()) {
            insertProductStoreLinks(
                storeIds.distinct().map { storeId ->
                    ProductStoreLink(productId = productId, directoryEntryId = storeId)
                }
            )
        }
    }

    // ---------- Event Groups ----------

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertEventGroup(group: EventGroup)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertEventGroups(groups: List<EventGroup>)

    @Update
    suspend fun updateEventGroup(group: EventGroup)

    @Query("DELETE FROM event_groups WHERE id = :groupId")
    suspend fun deleteEventGroupById(groupId: String)

    @Query("DELETE FROM pet_events WHERE eventGroupId = :groupId")
    suspend fun deleteEventsByGroupId(groupId: String)

    @Transaction
    suspend fun deleteEventGroupCascade(groupId: String) {
        deleteEventsByGroupId(groupId)
        deleteEventGroupById(groupId)
    }

    @Query("SELECT * FROM event_groups WHERE id = :groupId")
    suspend fun getEventGroupById(groupId: String): EventGroup?

    @Query("SELECT * FROM event_groups WHERE petId = :petId AND categoryId = 'cat_cumpleanos' LIMIT 1")
    suspend fun getBirthdayGroupForPet(petId: String): EventGroup?

    @Query("SELECT * FROM event_groups WHERE petId = :petId ORDER BY title ASC")
    fun getEventGroupsForPet(petId: String): Flow<List<EventGroup>>

    @Query("SELECT * FROM event_groups WHERE petId = :petId ORDER BY title ASC")
    suspend fun getEventGroupsForPetOnce(petId: String): List<EventGroup>

    @Query("SELECT * FROM event_groups ORDER BY title ASC")
    fun getAllEventGroups(): Flow<List<EventGroup>>

    @Query("SELECT * FROM event_groups ORDER BY title ASC")
    suspend fun getAllEventGroupsOnce(): List<EventGroup>

    @Query("SELECT * FROM event_groups WHERE repeatMode != 'NONE' ORDER BY title ASC")
    suspend fun getRepeatEventGroupsOnce(): List<EventGroup>

    /**
     * All events belonging to groups that have a repeat rule, in a single JOIN query.
     * Used by the daily event worker to avoid issuing one [getEventsByGroupOnce] call
     * per group (N+1 → 1).
     */
    @Query(
        """
        SELECT e.* FROM pet_events e
        INNER JOIN event_groups g ON e.eventGroupId = g.id
        WHERE g.repeatMode != 'NONE'
        ORDER BY e.date ASC
        """
    )
    suspend fun getEventsForRepeatGroupsOnce(): List<PetEvent>

    // ---------- Events ----------

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertEvent(event: PetEvent)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertEvents(events: List<PetEvent>)

    @Update
    suspend fun updateEvent(event: PetEvent)

    @Query("DELETE FROM pet_events WHERE id = :eventId")
    suspend fun deleteEventById(eventId: String)

    @Query("SELECT * FROM pet_events WHERE id = :eventId")
    suspend fun getEventById(eventId: String): PetEvent?

    @Query("SELECT * FROM pet_events ORDER BY date ASC")
    fun getAllEvents(): Flow<List<PetEvent>>

    @Query("SELECT * FROM pet_events")
    suspend fun getAllEventsOnce(): List<PetEvent>

    @Query("SELECT * FROM pet_events WHERE petId = :petId ORDER BY date ASC")
    fun getEventsForPet(petId: String): Flow<List<PetEvent>>

    @Query("SELECT * FROM pet_events WHERE eventGroupId = :groupId ORDER BY date ASC")
    fun getEventsByGroup(groupId: String): Flow<List<PetEvent>>

    @Query("SELECT * FROM pet_events WHERE eventGroupId = :groupId ORDER BY date ASC")
    suspend fun getEventsByGroupOnce(groupId: String): List<PetEvent>

    @Query("SELECT COUNT(*) FROM pet_events WHERE categoryId = :categoryId")
    suspend fun countEventsWithCategory(categoryId: String): Int

    // ---------- Weights ----------

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertWeight(weight: PetWeight)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertWeights(weights: List<PetWeight>)

    @Update
    suspend fun updateWeight(weight: PetWeight)

    @Query("DELETE FROM pet_weights WHERE id = :weightId")
    suspend fun deleteWeightById(weightId: String)

    @Query("SELECT * FROM pet_weights WHERE petId = :petId ORDER BY date DESC")
    fun getWeightsForPet(petId: String): Flow<List<PetWeight>>

    @Query("SELECT * FROM pet_weights WHERE petId = :petId ORDER BY date DESC LIMIT 1")
    fun getLatestWeightForPet(petId: String): Flow<PetWeight?>

    @Query("SELECT * FROM pet_weights ORDER BY date DESC")
    fun getAllWeights(): Flow<List<PetWeight>>

    @Query("SELECT * FROM pet_weights ORDER BY date DESC")
    suspend fun getAllWeightsOnce(): List<PetWeight>

    // ---------- Transaction helper ----------

    /**
     * Runs [block] inside a single Room transaction.
     * Room's generated code wraps this method body in __db.withTransaction { },
     * so every DAO call made within [block] participates in the same SQLite transaction.
     */
    @Transaction
    suspend fun withTransaction(block: suspend () -> Unit) = block()
}
