package com.quilterrier.app.data

import android.app.Application
import android.app.appsearch.SearchResults
import android.content.ContentResolver
import android.net.Uri
import androidx.compose.runtime.Immutable
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.quilterrier.app.R
import com.quilterrier.app.data.backup.ExportStats
import com.quilterrier.app.data.backup.ImportStats
import com.quilterrier.app.data.repository.BackupRepository
import com.quilterrier.app.data.repository.CategoryRepository
import com.quilterrier.app.data.repository.DirectoryRepository
import com.quilterrier.app.data.repository.EventRepository
import com.quilterrier.app.data.repository.PetRepository
import com.quilterrier.app.data.repository.ProductRepository
import com.quilterrier.app.data.repository.TaskRepository
import com.quilterrier.app.data.repository.WeightRepository
import com.quilterrier.app.data.result.DataError
import com.quilterrier.app.data.result.onError
import com.quilterrier.app.data.result.onSuccess
import com.quilterrier.app.notification.AlarmScheduler
import com.quilterrier.app.notification.DailyEventCreationWorker
import com.quilterrier.app.notification.DailyTaskCreationWorker
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters
import java.util.UUID
import kotlinx.collections.immutable.toImmutableList
import kotlinx.collections.immutable.toImmutableSet

@Immutable
data class DirectoryEntryUsage(
    val taskCount: Int,
    val eventCount: Int
) {
    val isInUse: Boolean
        get() = taskCount > 0 || eventCount > 0
}

@Immutable
data class DirectoryEntryLinks(
    val personDirectoryEntryId: Long? = null,
    val placeDirectoryEntryId: Long? = null
)

@Immutable
data class ProductUsage(
    val taskCount: Int,
    val eventCount: Int
) {
    val isInUse: Boolean
        get() = taskCount > 0 || eventCount > 0
}

class PetViewModel(
    application: Application,
    private val directoryRepo: DirectoryRepository,
    private val productRepo: ProductRepository,
    private val petRepo: PetRepository,
    private val weightRepo: WeightRepository,
    private val categoryRepo: CategoryRepository,
    private val taskRepo: TaskRepository,
    private val eventRepo: EventRepository,
    private val backupRepo: BackupRepository
) : AndroidViewModel(application) {

    // ── Snackbar / error state ────────────────────────────────────────────────

    private val _snackbarMessage = MutableStateFlow<String?>(null)
    val snackbarMessage: StateFlow<String?> = _snackbarMessage.asStateFlow()

    fun clearSnackbarMessage() { _snackbarMessage.value = null }

    /**
     * Maps a typed [DataError] to a user-facing string for display in the snackbar.
     * Only data-layer errors (from repository [AppResult.Error] results) pass through here.
     */
    private fun mapError(error: DataError): String {
        val app = getApplication<Application>()
        return when (error) {
            is DataError.Database.Unknown ->
                error.cause.localizedMessage ?: app.getString(R.string.error_operacion_bd)
            else -> app.getString(R.string.error_operacion_bd)
        }
    }

    private val _isInitialLoadComplete = MutableStateFlow(false)
    val isLoading: StateFlow<Boolean> = _isInitialLoadComplete
        .map { !it }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), true)

    val pets: StateFlow<List<Pet>> = petRepo.observeAll()
        .onEach { _isInitialLoadComplete.value = true }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    // ── Pet selection (dashboard filter) ─────────────────────────────────────

    /**
     * The pet ID explicitly chosen by the user via the dashboard chip selector.
     * `null` means "show all pets".
     */
    private val _selectedPetId = MutableStateFlow<String?>(null)

    /**
     * Clears the explicit selection. Useful when navigating away and back, or
     * when the user taps the active chip again to deselect.
     */
    fun selectPet(petId: String?) { _selectedPetId.value = petId }

    /**
     * Derived pet ID used by the dashboard to filter tasks and events.
     *
     * Rules:
     * - 0 pets → `null` (nothing to filter by)
     * - 1 pet  → always that pet's ID, regardless of [_selectedPetId]
     *            (auto-select; chip selector is hidden in this mode)
     * - 2+ pets → whatever the user has selected ([_selectedPetId]),
     *             or `null` when no chip is active (show all pets)
     */
    val effectiveSelectedPetId: StateFlow<String?> = combine(pets, _selectedPetId) { petList, selected ->
        when {
            petList.size == 1 -> petList[0].id
            petList.isEmpty() -> null
            else              -> selected
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    /** Visible tasks: standalone tasks + sub-tasks. Template parents excluded. */
    val allTasks: StateFlow<List<PetTask>> = taskRepo.observeAll()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val categories: StateFlow<List<Category>> = categoryRepo.observeAll()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val directoryCategories: StateFlow<List<DirectoryCategory>> = directoryRepo.observeCategories()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val directoryEntries: StateFlow<List<DirectoryEntry>> = directoryRepo.observeEntries()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val productCategories: StateFlow<List<ProductCategory>> = productRepo.observeProductCategories()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val products: StateFlow<List<Product>> = productRepo.observeProducts()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val productStoreLinks: StateFlow<List<ProductStoreLink>> = productRepo.observeProductStoreLinks()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val recurringParents: StateFlow<List<PetTask>> = taskRepo.observeRecurringParents()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    // ── Dashboard state (Today's tasks/events + Calendar indicators) ─────────

    private val _selectedDate = MutableStateFlow(LocalDate.now())
    val selectedDate: StateFlow<LocalDate> = _selectedDate.asStateFlow()

    fun selectDate(date: LocalDate) { _selectedDate.value = date }

    // ---------- Event Flows ----------

    val allEvents: StateFlow<List<PetEvent>> = eventRepo.observeAll()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    /** Synthetic ghost projections for DEADLINE groups — never stored in DB. */
    val ghostDeadlineEvents: StateFlow<List<PetEvent>> = eventRepo.observeGhostDeadlineEvents()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())


    val upcomingTasks: StateFlow<List<PetTask>> = allTasks
        .map { tasks ->
            tasks.filter { !it.isCompleted }
                .sortedBy { it.timestamp ?: Long.MAX_VALUE }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val pastTasks: StateFlow<List<PetTask>> = allTasks
        .map { tasks ->
            tasks.filter { it.isCompleted }
                .sortedByDescending { it.timestamp ?: 0L }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    // ---------- Event Flows (continued) ----------

    val allEventGroups: StateFlow<List<EventGroup>> = eventRepo.observeEventGroups()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    /**
     * Upcoming events (today and future) including ghost projections.
     * Ghosts that are overdue also appear here — they are not "past" real events.
     */
    val upcomingEvents: StateFlow<List<PetEvent>> = eventRepo.observeUpcomingEvents()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    /** Past events — real past occurrences only (no ghosts). */
    val pastEvents: StateFlow<List<PetEvent>> = eventRepo.observePastEvents()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    /** Latest weight per petId — used to display the weight chip on the Home tab. */
    val latestWeightByPet: StateFlow<Map<String, PetWeight?>> = weightRepo.observeAll()
        .map { weights ->
            weights.groupBy { it.petId }.mapValues { (_, list) -> list.maxByOrNull { it.date } }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyMap())

    /** Unit system preference flow (persisted via DataStore, auto-detects locale on first launch). */
    val weightUnitSystem: StateFlow<UnitSystem> = WeightUnitPreferences
        .getUnitSystemFlow(application)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), detectDefaultUnitSystem())

    // ── Search state (T2-B — moves search computation off the UI thread) ──────

    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    private val _selectedSearchCategoryId = MutableStateFlow<String?>(null)
    val selectedSearchCategoryId: StateFlow<String?> = _selectedSearchCategoryId.asStateFlow()

    fun updateSearchQuery(q: String) { _searchQuery.value = q }
    fun selectSearchCategory(id: String?) { _selectedSearchCategoryId.value = id }


    // ---------- Pet CRUD ----------

    fun addPet(name: String, color: String, imageUri: String? = null, thumbnailUri: String? = null,
               birthDate: Long? = null, microchip: String? = null, petSize: PetSize = PetSize.LARGE) {
        viewModelScope.launch {
            val petId = UUID.randomUUID().toString()
            petRepo.insert(Pet(
                id = petId, name = name, type = PetType.DOG,
                colorHex = color, imageUri = imageUri, thumbnailUri = thumbnailUri,
                birthDate = birthDate, microchip = microchip, petSize = petSize
            )).onError { _snackbarMessage.value = mapError(it) }
            eventRepo.syncBirthdayGroup(petId, name, birthDate)
        }
    }

    fun addPet(pet: Pet) {
        viewModelScope.launch {
            petRepo.insert(pet).onError { _snackbarMessage.value = mapError(it) }
        }
    }
    fun updatePet(pet: Pet) {
        viewModelScope.launch {
            petRepo.update(pet).onError { _snackbarMessage.value = mapError(it) }
            eventRepo.syncBirthdayGroup(pet.id, pet.name, pet.birthDate)
        }
    }
    fun deletePet(pet: Pet) {
        viewModelScope.launch {
            petRepo.delete(pet).onError { _snackbarMessage.value = mapError(it) }
        }
    }

    // ---------- Task CRUD ----------

    fun addTask(
        petId: String,
        title: String,
        categoryId: String,
        timestamp: Long?,
        recurrentValue: Int? = null,
        recurrentUnit: String? = null,
        repeatEndDate: Long? = null,
        repeatMaxCount: Int? = null,
        time1Minutes: Int? = null,
        time2Minutes: Int? = null,
        time3Minutes: Int? = null,
        taskId: String? = null,
        notes: String? = null,
        photoUri: String? = null,
        linkUri: String? = null,
        showOnLockScreen: Boolean = false,
        attachedFileUri: String? = null,
        attachedFileName: String? = null,
        personDirectoryEntryId: Long? = null,
        placeDirectoryEntryId: Long? = null,
        directoryEntryId: Long? = null,
        productId: Long? = null
    ) {
        viewModelScope.launch {
            val petName = taskRepo.getPetNameById(petId)
            val finalTaskId = taskId ?: UUID.randomUUID().toString()
            val resolvedLinks = resolveDirectoryEntryLinks(
                personDirectoryEntryId = personDirectoryEntryId,
                placeDirectoryEntryId = placeDirectoryEntryId,
                legacyDirectoryEntryId = directoryEntryId
            )
            val legacyDirectoryEntryId = resolvedLinks.personDirectoryEntryId
                ?: resolvedLinks.placeDirectoryEntryId
                ?: directoryEntryId

            if (recurrentValue != null && recurrentUnit != null) {
                taskRepo.saveRecurringTask(
                    petId = petId, petName = petName, title = title,
                    categoryId = categoryId, timestamp = timestamp,
                    recurrentValue = recurrentValue, recurrentUnit = recurrentUnit,
                    repeatEndDate = repeatEndDate, repeatMaxCount = repeatMaxCount,
                    time1Minutes = time1Minutes, time2Minutes = time2Minutes, time3Minutes = time3Minutes,
                    notes = notes, photoUri = photoUri,
                    linkUri = linkUri.normalizedOptionalField(),
                    showOnLockScreen = showOnLockScreen,
                    attachedFileUri = attachedFileUri, attachedFileName = attachedFileName,
                    personDirectoryEntryId = resolvedLinks.personDirectoryEntryId,
                    placeDirectoryEntryId = resolvedLinks.placeDirectoryEntryId,
                    directoryEntryId = legacyDirectoryEntryId,
                    productId = productId,
                    firstSubTaskId = finalTaskId
                )
            } else {
                val todayStart = LocalDate.now().atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
                val isCompleted = if (timestamp != null) timestamp < todayStart else false
                taskRepo.insert(
                    PetTask(
                        id = finalTaskId, petId = petId,
                        parentTaskId = null, isTemplate = false,
                        title = title, timestamp = timestamp, categoryId = categoryId,
                        isCompleted = isCompleted, notes = notes, photoUri = photoUri,
                        personDirectoryEntryId = resolvedLinks.personDirectoryEntryId,
                        placeDirectoryEntryId = resolvedLinks.placeDirectoryEntryId,
                        directoryEntryId = legacyDirectoryEntryId,
                        productId = productId,
                        linkUri = linkUri.normalizedOptionalField(),
                        showOnLockScreen = showOnLockScreen,
                        attachedFileUri = attachedFileUri, attachedFileName = attachedFileName
                    ),
                    petName
                ).onError { _snackbarMessage.value = mapError(it) }
            }
        }
    }

    fun addTask(task: PetTask) {
        viewModelScope.launch { taskRepo.insert(task).onError { _snackbarMessage.value = mapError(it) } }
    }

    fun toggleTaskCompletion(task: PetTask) {
        viewModelScope.launch {
            taskRepo.toggleCompletion(task).onError { _snackbarMessage.value = mapError(it) }
        }
    }

    suspend fun getTaskById(taskId: String): PetTask? = taskRepo.getById(taskId)

    fun deleteTask(task: PetTask) {
        viewModelScope.launch {
            taskRepo.deleteTaskWithSeries(task).onError { _snackbarMessage.value = mapError(it) }
        }
    }

    /** Entry point called by MainActivity when saving edits. taskIdToEdit is the parent's ID. */
    fun updateTaskSeries(
        petId: String,
        title: String,
        categoryId: String,
        timestamp: Long?,
        recurrentValue: Int?,
        recurrentUnit: String?,
        repeatEndDate: Long?,
        repeatMaxCount: Int?,
        time1Minutes: Int?,
        time2Minutes: Int?,
        time3Minutes: Int?,
        taskIdToEdit: String?,
        notes: String?,
        photoUri: String?,
        linkUri: String? = null,
        showOnLockScreen: Boolean = false,
        attachedFileUri: String? = null,
        attachedFileName: String? = null,
        personDirectoryEntryId: Long? = null,
        placeDirectoryEntryId: Long? = null,
        directoryEntryId: Long? = null,
        productId: Long? = null
    ) {
        viewModelScope.launch {
            val task = taskIdToEdit?.let { taskRepo.getById(it) } ?: return@launch
            // If somehow a sub-task ID was passed, resolve to parent
            val target = if (task.parentTaskId != null) taskRepo.getById(task.parentTaskId) ?: return@launch else task
            val resolvedLinks = resolveDirectoryEntryLinks(
                personDirectoryEntryId = personDirectoryEntryId ?: target.personDirectoryEntryId,
                placeDirectoryEntryId = placeDirectoryEntryId ?: target.placeDirectoryEntryId,
                legacyDirectoryEntryId = directoryEntryId ?: target.directoryEntryId
            )
            val legacyDirectoryEntryId = resolvedLinks.personDirectoryEntryId
                ?: resolvedLinks.placeDirectoryEntryId
                ?: directoryEntryId
                ?: target.directoryEntryId
            taskRepo.updateSeries(
                target = target,
                title = title,
                categoryId = categoryId,
                timestamp = timestamp,
                recurrentValue = recurrentValue,
                recurrentUnit = recurrentUnit,
                repeatEndDate = repeatEndDate,
                repeatMaxCount = repeatMaxCount,
                time1Minutes = time1Minutes,
                time2Minutes = time2Minutes,
                time3Minutes = time3Minutes,
                notes = notes,
                photoUri = photoUri,
                linkUri = linkUri.normalizedOptionalField(),
                showOnLockScreen = showOnLockScreen,
                attachedFileUri = attachedFileUri, attachedFileName = attachedFileName,
                personDirectoryEntryId = resolvedLinks.personDirectoryEntryId,
                placeDirectoryEntryId = resolvedLinks.placeDirectoryEntryId,
                legacyDirectoryEntryId = legacyDirectoryEntryId,
                productId = productId ?: target.productId
            ).onError { _snackbarMessage.value = mapError(it) }
        }
    }

    // ---------- Category management ----------

    fun addCategory(category: Category) {
        viewModelScope.launch {
            categoryRepo.insert(category).onError { _snackbarMessage.value = mapError(it) }
        }
    }
    fun updateCategory(category: Category) {
        viewModelScope.launch {
            categoryRepo.update(category).onError { _snackbarMessage.value = mapError(it) }
        }
    }

    fun deleteCategory(
        category: Category,
        onInUse: () -> Unit,
        onDeleted: () -> Unit = {}
    ) {
        viewModelScope.launch {
            val taskCount = categoryRepo.countTasksWithCategory(category.id)
            val eventCount = categoryRepo.countEventsWithCategory(category.id)
            if (taskCount > 0 || eventCount > 0) onInUse()
            else {
                categoryRepo.delete(category)
                    .onSuccess { onDeleted() }
                    .onError { _snackbarMessage.value = mapError(it) }
            }
        }
    }

    // ---------- Directory management ----------

    fun getDirectoryCategoriesByTypeFlow(type: DirectoryType) =
        directoryRepo.observeCategoriesByType(type)

    fun getDirectoryEntriesFilteredFlow(type: DirectoryType?, categoryId: Long?) =
        directoryRepo.observeEntriesFiltered(type = type, categoryId = categoryId)

    fun addDirectoryCategory(category: DirectoryCategory) {
        viewModelScope.launch {
            directoryRepo.saveCategory(category)
                .onError { _snackbarMessage.value = mapError(it) }
        }
    }

    fun updateDirectoryCategory(category: DirectoryCategory) {
        viewModelScope.launch {
            directoryRepo.saveCategory(category)
                .onError { _snackbarMessage.value = mapError(it) }
        }
    }

    fun deleteDirectoryCategory(category: DirectoryCategory, onInUse: () -> Unit) {
        viewModelScope.launch {
            val entryCount = directoryRepo.countEntriesForCategory(category.id)
            if (entryCount > 0) onInUse()
            else directoryRepo.deleteCategory(category)
                .onError { _snackbarMessage.value = mapError(it) }
        }
    }

    fun saveDirectoryEntry(
        entryId: Long? = null,
        type: DirectoryType,
        categoryName: String,
        name: String,
        phone: String? = null,
        email: String? = null,
        address: String? = null,
        latitude: Double? = null,
        longitude: Double? = null,
        linkUri: String? = null,
        imageUri: String? = null,
        notes: String? = null,
        createdAt: Long? = null
    ) {
        viewModelScope.launch {
            val normalizedName = name.trim()
            val normalizedCategoryName = categoryName.trim()
            if (normalizedName.isBlank() || normalizedCategoryName.isBlank()) return@launch

            // Find-or-create category: look up by name+type first to avoid duplicates.
            val existingCategory = directoryRepo.getCategoryByNameAndType(normalizedCategoryName, type)
            val resolvedCategoryId = existingCategory?.id ?: 0L
            // Pass newCategoryName only when a new category must be created.
            val newCategoryName = if (existingCategory == null) normalizedCategoryName else null

            val existingEntry = entryId?.let { directoryRepo.getEntryById(it) }
            val entry = DirectoryEntry(
                id = existingEntry?.id ?: entryId ?: 0L,
                categoryId = resolvedCategoryId,
                type = existingCategory?.type ?: type,
                name = normalizedName,
                phone = phone.normalizedOptionalField(),
                email = email.normalizedOptionalField(),
                address = address.normalizedOptionalField(),
                latitude = latitude,
                longitude = longitude,
                linkUri = linkUri.normalizedOptionalField(),
                imageUri = imageUri.normalizedOptionalField(),
                notes = notes.normalizedOptionalField(),
                createdAt = existingEntry?.createdAt ?: createdAt ?: System.currentTimeMillis()
            )

            directoryRepo.saveEntry(entry, newCategoryName)
                .onError { _snackbarMessage.value = mapError(it) }
        }
    }

    fun addDirectoryEntry(entry: DirectoryEntry) {
        viewModelScope.launch {
            directoryRepo.saveEntry(entry)
                .onError { _snackbarMessage.value = mapError(it) }
        }
    }

    fun updateDirectoryEntry(entry: DirectoryEntry) {
        viewModelScope.launch {
            directoryRepo.saveEntry(entry)
                .onError { _snackbarMessage.value = mapError(it) }
        }
    }

    fun deleteDirectoryEntry(entry: DirectoryEntry, onUsageResolved: (DirectoryEntryUsage) -> Unit = {}) {
        viewModelScope.launch {
            val usage = getDirectoryEntryUsage(entry.id)
            onUsageResolved(usage)
            // deleteEntry clears task/event FK references before removing the row.
            directoryRepo.deleteEntry(entry)
                .onError { _snackbarMessage.value = mapError(it) }
        }
    }

    suspend fun getDirectoryEntryUsage(entryId: Long): DirectoryEntryUsage {
        val taskCount = directoryRepo.countTasksLinkingEntry(entryId)
        val eventCount = directoryRepo.countEventsLinkingEntry(entryId)
        return DirectoryEntryUsage(taskCount = taskCount, eventCount = eventCount)
    }

    suspend fun getDirectoryCategoryById(categoryId: Long): DirectoryCategory? =
        directoryRepo.getCategoryById(categoryId)

    suspend fun getDirectoryEntryById(entryId: Long): DirectoryEntry? =
        directoryRepo.getEntryById(entryId)

    // ---------- Product management ----------

    fun getProductsFilteredFlow(categoryId: Long?) =
        productRepo.observeProductsFiltered(categoryId = categoryId)

    fun getProductStoreIdsFlow(productId: Long) =
        productRepo.observeStoreIdsForProduct(productId)

    fun addProductCategory(category: ProductCategory) {
        viewModelScope.launch {
            productRepo.saveProductCategory(category)
                .onError { _snackbarMessage.value = mapError(it) }
        }
    }

    fun updateProductCategory(category: ProductCategory) {
        viewModelScope.launch {
            productRepo.saveProductCategory(category)
                .onError { _snackbarMessage.value = mapError(it) }
        }
    }

    fun deleteProductCategory(category: ProductCategory, onInUse: () -> Unit) {
        viewModelScope.launch {
            val productCount = productRepo.countProductsWithCategory(category.id)
            if (productCount > 0) onInUse()
            else productRepo.deleteProductCategory(category)
                .onError { _snackbarMessage.value = mapError(it) }
        }
    }

    fun saveProduct(
        productId: Long? = null,
        categoryName: String,
        name: String,
        brand: String? = null,
        model: String? = null,
        linkUri: String? = null,
        imageUri: String? = null,
        description: String? = null,
        storeEntryIds: List<Long> = emptyList(),
        createdAt: Long? = null
    ) {
        viewModelScope.launch {
            val normalizedName = name.trim()
            val normalizedCategoryName = categoryName.trim()
            if (normalizedName.isBlank() || normalizedCategoryName.isBlank()) return@launch

            val placeEntryIds = directoryRepo.getEntriesOnce()
                .asSequence()
                .filter { it.type == DirectoryType.PLACE }
                .map { it.id }
                .toSet()

            val validStoreEntryIds = storeEntryIds
                .asSequence()
                .distinct()
                .filter { it in placeEntryIds }
                .toList()

            productRepo.saveProduct(
                productId = productId,
                categoryName = normalizedCategoryName,
                name = normalizedName,
                brand = brand.normalizedOptionalField(),
                model = model.normalizedOptionalField(),
                linkUri = linkUri.normalizedOptionalField(),
                imageUri = imageUri.normalizedOptionalField(),
                description = description.normalizedOptionalField(),
                validStoreEntryIds = validStoreEntryIds,
                createdAt = createdAt
            ).onError { _snackbarMessage.value = mapError(it) }
        }
    }

    fun addProduct(product: Product) {
        viewModelScope.launch {
            productRepo.insertProduct(product)
                .onError { _snackbarMessage.value = mapError(it) }
        }
    }

    fun updateProduct(product: Product) {
        viewModelScope.launch {
            productRepo.updateProduct(product)
                .onError { _snackbarMessage.value = mapError(it) }
        }
    }

    fun deleteProduct(product: Product, onUsageResolved: (ProductUsage) -> Unit = {}) {
        viewModelScope.launch {
            val usage = getProductUsage(product.id)
            onUsageResolved(usage)
            productRepo.deleteProduct(product)
                .onError { _snackbarMessage.value = mapError(it) }
        }
    }

    suspend fun getProductUsage(productId: Long): ProductUsage {
        val taskCount = productRepo.countTasksWithProduct(productId)
        val eventCount = productRepo.countEventsWithProduct(productId)
        return ProductUsage(taskCount = taskCount, eventCount = eventCount)
    }

    suspend fun getProductCategoryById(categoryId: Long): ProductCategory? =
        productRepo.getProductCategoryById(categoryId)

    suspend fun getProductById(productId: Long): Product? =
        productRepo.getProductById(productId)

    // ---------- Event CRUD ----------

    fun addEvent(
        petId: String,
        title: String?,
        categoryId: String?,
        date: Long,
        timeMinutes: Int? = null,
        eventGroupId: String? = null,
        notes: String? = null,
        photoUri: String? = null,
        reminderMinutes: Int? = null,
        eventIdToEdit: String? = null,
        attachedFileUri: String? = null,
        attachedFileName: String? = null,
        personDirectoryEntryId: Long? = null,
        placeDirectoryEntryId: Long? = null,
        directoryEntryId: Long? = null,
        productId: Long? = null,
        linkUri: String? = null
    ) {
        viewModelScope.launch {
            val petName = eventRepo.getPetNameById(petId)
            val finalId = eventIdToEdit ?: UUID.randomUUID().toString()
            val resolvedLinks = resolveDirectoryEntryLinks(
                personDirectoryEntryId = personDirectoryEntryId,
                placeDirectoryEntryId = placeDirectoryEntryId,
                legacyDirectoryEntryId = directoryEntryId
            )
            val legacyDirectoryEntryId = resolvedLinks.personDirectoryEntryId
                ?: resolvedLinks.placeDirectoryEntryId
                ?: directoryEntryId
            val event = PetEvent(
                id = finalId,
                petId = petId,
                eventGroupId = eventGroupId,
                title = title,
                date = date,
                timeMinutes = timeMinutes,
                categoryId = categoryId,
                notes = notes,
                photoUri = photoUri,
                personDirectoryEntryId = resolvedLinks.personDirectoryEntryId,
                placeDirectoryEntryId = resolvedLinks.placeDirectoryEntryId,
                directoryEntryId = legacyDirectoryEntryId,
                productId = productId,
                linkUri = linkUri.normalizedOptionalField(),
                reminderMinutes = reminderMinutes,
                attachedFileUri = attachedFileUri,
                attachedFileName = attachedFileName
            )
            if (eventIdToEdit != null) {
                eventRepo.updateEvent(event, petName).onError { _snackbarMessage.value = mapError(it) }
            } else {
                eventRepo.insertEvent(event, petName).onError { _snackbarMessage.value = mapError(it) }
            }
        }
    }

    private suspend fun resolveDirectoryEntryLinks(
        personDirectoryEntryId: Long?,
        placeDirectoryEntryId: Long?,
        legacyDirectoryEntryId: Long?
    ): DirectoryEntryLinks {
        if (personDirectoryEntryId != null || placeDirectoryEntryId != null || legacyDirectoryEntryId == null) {
            return DirectoryEntryLinks(
                personDirectoryEntryId = personDirectoryEntryId,
                placeDirectoryEntryId = placeDirectoryEntryId
            )
        }

        val legacyEntry = directoryRepo.getEntryById(legacyDirectoryEntryId)
        return when (legacyEntry?.type) {
            DirectoryType.PERSON -> DirectoryEntryLinks(personDirectoryEntryId = legacyDirectoryEntryId)
            DirectoryType.PLACE -> DirectoryEntryLinks(placeDirectoryEntryId = legacyDirectoryEntryId)
            else -> DirectoryEntryLinks()
        }
    }

    fun deleteEvent(event: PetEvent) {
        viewModelScope.launch {
            eventRepo.deleteEventById(event.id).onError { _snackbarMessage.value = mapError(it) }
        }
    }

    suspend fun getEventById(eventId: String): PetEvent? = eventRepo.getById(eventId)

    // ---------- Event Group CRUD ----------

    fun addEventGroup(
        petId: String,
        title: String,
        categoryId: String,
        repeatMode: RepeatMode = RepeatMode.NONE,
        repeatValue: Int? = null,
        repeatUnit: String? = null
    ): String {
        val groupId = UUID.randomUUID().toString()
        viewModelScope.launch {
            eventRepo.insertEventGroup(EventGroup(
                id = groupId, petId = petId, title = title, categoryId = categoryId,
                repeatMode = repeatMode, repeatValue = repeatValue, repeatUnit = repeatUnit
            )).onError { _snackbarMessage.value = mapError(it) }
        }
        return groupId
    }

    fun updateEventGroup(group: EventGroup) {
        viewModelScope.launch {
            eventRepo.updateEventGroup(group).onError { _snackbarMessage.value = mapError(it) }
        }
    }

    fun deleteEventGroup(groupId: String) {
        viewModelScope.launch {
            eventRepo.deleteEventGroupById(groupId).onError { _snackbarMessage.value = mapError(it) }
        }
    }

    fun deleteEventGroupCascade(groupId: String) {
        viewModelScope.launch {
            eventRepo.deleteEventGroupCascade(groupId).onError { _snackbarMessage.value = mapError(it) }
        }
    }

    suspend fun getEventGroupsForPetOnce(petId: String): List<EventGroup> =
        eventRepo.getEventGroupsForPetOnce(petId)

    suspend fun getEventGroupById(groupId: String): EventGroup? =
        eventRepo.getEventGroupById(groupId)

    // ---------- Weight CRUD ----------

    fun getWeightsForPetFlow(petId: String) = weightRepo.observeForPet(petId)

    fun addWeight(petId: String, value: Float, unit: String, date: Long, notes: String? = null) {
        viewModelScope.launch {
            weightRepo.insert(PetWeight(
                id = UUID.randomUUID().toString(),
                petId = petId,
                value = value,
                unit = unit,
                date = date,
                notes = notes
            )).onError { _snackbarMessage.value = mapError(it) }
        }
    }

    fun updateWeight(weight: PetWeight) {
        viewModelScope.launch {
            weightRepo.update(weight).onError { _snackbarMessage.value = mapError(it) }
        }
    }

    fun deleteWeight(weightId: String) {
        viewModelScope.launch {
            weightRepo.deleteById(weightId).onError { _snackbarMessage.value = mapError(it) }
        }
    }

    fun setWeightUnitSystem(system: UnitSystem) {
        viewModelScope.launch {
            WeightUnitPreferences.setUnitSystem(getApplication(), system)
        }
    }

    // ---------- Export / Backup ----------

    @Immutable
    sealed class ExportUiState {
        data object Idle : ExportUiState()
        data object InProgress : ExportUiState()
        data class Success(val stats: ExportStats) : ExportUiState()
        data class Error(val message: String) : ExportUiState()
    }

    private val _exportState = MutableStateFlow<ExportUiState>(ExportUiState.Idle)
    val exportState: StateFlow<ExportUiState> = _exportState.asStateFlow()

    fun startExport(contentResolver: ContentResolver, outputUri: Uri) {
        viewModelScope.launch {
            _exportState.value = ExportUiState.InProgress
            val appVersion = getApplication<Application>().packageManager
                .getPackageInfo(getApplication<Application>().packageName, 0).versionName ?: "1.0"
            val result = backupRepo.export(
                context = getApplication(),
                contentResolver = contentResolver,
                uri = outputUri,
                appVersion = appVersion
            )
            _exportState.value = result.fold(
                onSuccess = { ExportUiState.Success(it) },
                onFailure = { ExportUiState.Error(it.message ?: "Unknown error") }
            )
        }
    }

    fun resetExportState() {
        _exportState.value = ExportUiState.Idle
    }

    // ---------- Import / Restore ----------

    @Immutable
    sealed class ImportUiState {
        data object Idle : ImportUiState()
        data object InProgress : ImportUiState()
        data class Success(val stats: ImportStats) : ImportUiState()
        data class Error(val message: String) : ImportUiState()
    }

private val _importState = MutableStateFlow<ImportUiState>(ImportUiState.Idle)
    val importState: StateFlow<ImportUiState> = _importState.asStateFlow()

    fun startImport(contentResolver: ContentResolver, inputUri: Uri) {
        viewModelScope.launch {
            _importState.value = ImportUiState.InProgress
            val result = backupRepo.import(
                context = getApplication(),
                contentResolver = contentResolver,
                uri = inputUri
            )
            if (result.isSuccess) {
                // Reprogramar todas las alarmas de tareas y eventos restaurados.
                // Sin esto, las alarmas no existirían hasta el próximo reinicio del dispositivo.
                AlarmScheduler.rescheduleAll(getApplication(), taskRepo, eventRepo)
                // Re-encolar los workers diarios en caso de que la app se haya instalado de cero
                // (restauración limpia) y los workers no estuvieran programados.
                DailyTaskCreationWorker.enqueueNext(getApplication())
                DailyEventCreationWorker.enqueueNext(getApplication())
            }
            _importState.value = result.fold(
                onSuccess = { ImportUiState.Success(it) },
                onFailure = { ImportUiState.Error(it.message ?: "Unknown error") }
            )
        }
    }

    fun resetImportState() {
        _importState.value = ImportUiState.Idle
    }

    private fun String?.normalizedOptionalField(): String? = this?.trim()?.takeIf { it.isNotEmpty() }
}
