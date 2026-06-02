package com.quilterrier.app.data.backup

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import android.util.Log
import com.quilterrier.app.data.Category
import com.quilterrier.app.data.DirectoryCategory
import com.quilterrier.app.data.DirectoryEntry
import com.quilterrier.app.data.DirectoryType
import com.quilterrier.app.data.EventGroup
import com.quilterrier.app.data.Pet
import com.quilterrier.app.data.PetDao
import com.quilterrier.app.data.PetEvent
import com.quilterrier.app.data.PetSize
import com.quilterrier.app.data.PetTask
import com.quilterrier.app.data.PetType
import com.quilterrier.app.data.PetWeight
import com.quilterrier.app.data.Product
import com.quilterrier.app.data.ProductCategory
import com.quilterrier.app.data.ProductStoreLink
import com.quilterrier.app.data.RepeatMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import java.io.BufferedInputStream
import java.io.File
import java.util.zip.ZipInputStream

private const val TAG = "BackupImporter"
private const val BUFFER_SIZE = 8 * 1024 // 8 KB

/**
 * Accumulates the count of photos successfully resolved from the ZIP photo map.
 * Passed through every batch-builder so each helper can register its own hits.
 */
private class PhotoCounter(var count: Int = 0) {
    /** Returns the resolved file:// URI for [path], or null if absent. Increments [count] on a hit. */
    fun resolve(path: String?, photoMap: Map<String, String>): String? =
        path?.let { photoMap[it]?.also { count++ } }
}

/** Holds the two outputs produced by the ZIP extraction pass. */
private data class ZipContents(
    val backupJsonStr: String,
    val photoMap: Map<String, String>
)

/**
 * Restores a Quilterrier backup from a ZIP file at [inputUri] (SAF URI from OpenDocument picker).
 *
 * Insertion order respects Room foreign key constraints:
 *   Categories → Pets → EventGroups → Task templates → Task sub-tasks → Events
 *
 * All DB writes are wrapped in a single Room transaction, eliminating the O(N) SQLite
 * transaction-per-row pattern that previously caused up to 58 dropped frames on import.
 *
 * Photos are extracted from the ZIP to app private storage (context.filesDir).
 * Any missing or unreadable photo is silently skipped — the import still succeeds.
 */
object BackupImporter {

    private val json = Json {
        ignoreUnknownKeys = true  // tolerate future fields added to the format
        encodeDefaults = true
    }

    // ── Public API ────────────────────────────────────────────────────────────

    /**
     * @param context Application context.
     * @param dao     Room DAO for writing all entities.
     * @param contentResolver [ContentResolver] to open the SAF URI.
     * @param inputUri SAF URI obtained from [ActivityResultContracts.OpenDocument].
     * @return [Result.success] with [ImportStats] on success, [Result.failure] on error.
     */
    suspend fun import(
        context: Context,
        dao: PetDao,
        contentResolver: ContentResolver,
        inputUri: Uri
    ): Result<ImportStats> = withContext(Dispatchers.IO) {
        runCatching {
            // ── Pass 1: stream ZIP → backup.json text + photos copied to filesDir ──
            val (backupJsonStr, photoMap) = extractZip(context, contentResolver, inputUri)

            val backupFile = runCatching {
                json.decodeFromString(BackupFile.serializer(), backupJsonStr)
            }.getOrElse {
                error("Archivo inválido: el formato del respaldo no es compatible")
            }

            val data = backupFile.data

            // Build the type-lookup map used for legacy directoryEntryId resolution
            val directoryEntryTypes: Map<Long, DirectoryType> =
                data.directoryEntries.associate { entry ->
                    entry.id to runCatching { DirectoryType.valueOf(entry.type) }
                        .getOrDefault(DirectoryType.PERSON)
                }

            // ── Pass 2: build all entity lists (pure data transformation, zero I/O) ──
            val counter = PhotoCounter()

            val categories    = buildCategoriesBatch(data.categories)
            val pets          = buildPetsBatch(data.pets, photoMap, counter)
            val dirCategories = buildDirectoryCategoriesBatch(data.directoryCategories)
            val dirEntries    = buildDirectoryEntriesBatch(data.directoryEntries, photoMap, counter)
            val productCats   = buildProductCategoriesBatch(data.productCategories)
            val products      = buildProductsBatch(data.products, photoMap, counter)
            val storeLinks    = buildProductStoreLinksBatch(data.productStoreLinks)
            val eventGroups   = buildEventGroupsBatch(data.eventGroups)

            // Templates must precede sub-tasks in the insert order (FK: parentTaskId)
            val allTasks = data.taskTemplates + data.tasks
            val sortedTasks = allTasks.sortedWith(
                compareBy({ if (it.isTemplate) 0 else 1 }, { it.id })
            )
            val tasks   = buildTasksBatch(sortedTasks, photoMap, directoryEntryTypes, counter)
            val events  = buildEventsBatch(data.events, photoMap, directoryEntryTypes, counter)
            val weights = buildWeightsBatch(data.weights)

            // ── Pass 3: single Room transaction — O(1) SQLite transactions total ──
            dao.withTransaction {
                if (categories.isNotEmpty())    dao.insertCategories(categories)
                if (pets.isNotEmpty())          dao.insertPets(pets)
                if (dirCategories.isNotEmpty()) dao.insertDirectoryCategories(dirCategories)
                if (dirEntries.isNotEmpty())    dao.insertDirectoryEntries(dirEntries)
                if (productCats.isNotEmpty())   dao.insertProductCategories(productCats)
                if (products.isNotEmpty())      dao.insertProducts(products)
                if (storeLinks.isNotEmpty())    dao.insertProductStoreLinks(storeLinks)
                if (eventGroups.isNotEmpty())   dao.insertEventGroups(eventGroups)
                if (tasks.isNotEmpty())         dao.insertTasks(tasks)
                if (events.isNotEmpty())        dao.insertEvents(events)
                if (weights.isNotEmpty())       dao.insertWeights(weights)
            }

            ImportStats(
                petCount      = data.pets.size,
                categoryCount = data.categories.size +
                        data.directoryCategories.size +
                        data.productCategories.size,
                taskCount     = allTasks.size,
                eventCount    = data.events.size,
                photoCount    = counter.count
            )
        }
    }

    // ── ZIP extraction ────────────────────────────────────────────────────────

    /**
     * Streams the ZIP at [inputUri], copying photo/attachment entries to [context.filesDir],
     * and returns the raw `backup.json` text alongside the relative-path → file URI map.
     */
    private fun extractZip(
        context: Context,
        contentResolver: ContentResolver,
        inputUri: Uri
    ): ZipContents {
        val photoMap = mutableMapOf<String, String>()
        var backupJsonStr: String? = null

        val inputStream = contentResolver.openInputStream(inputUri)
            ?: error("No se pudo abrir el archivo de respaldo")

        ZipInputStream(BufferedInputStream(inputStream)).use { zip ->
            var entry = zip.nextEntry
            while (entry != null) {
                when {
                    entry.name == "backup.json" -> {
                        backupJsonStr = zip.bufferedReader().readText()
                    }
                    !entry.isDirectory &&
                            (entry.name.startsWith("photos/") || entry.name.startsWith("files/")) -> {
                        val safeFilename = "restored_" + entry.name.replace('/', '_')
                        val dest = when {
                            entry.name.startsWith("files/") -> {
                                val attachmentsDir =
                                    File(context.filesDir, "attachments").also { it.mkdirs() }
                                File(attachmentsDir, safeFilename)
                            }
                            else -> File(context.filesDir, safeFilename)
                        }
                        try {
                            dest.outputStream().use { out ->
                                val buf = ByteArray(BUFFER_SIZE)
                                var read: Int
                                while (zip.read(buf).also { read = it } != -1) {
                                    out.write(buf, 0, read)
                                }
                            }
                            photoMap[entry.name] = Uri.fromFile(dest).toString()
                        } catch (e: Exception) {
                            Log.w(TAG, "Error extracting photo ${entry.name}: ${e.message}")
                            dest.delete()
                        }
                    }
                }
                zip.closeEntry()
                entry = zip.nextEntry
            }
        }

        return ZipContents(
            backupJsonStr = backupJsonStr ?: error("Archivo inválido: no contiene backup.json"),
            photoMap      = photoMap
        )
    }

    // ── Legacy directory link resolution (unchanged) ─────────────────────────

    private fun resolveDirectoryEntryLinks(
        personDirectoryEntryId: Long?,
        placeDirectoryEntryId: Long?,
        legacyDirectoryEntryId: Long?,
        directoryEntryTypes: Map<Long, DirectoryType>
    ): Pair<Long?, Long?> {
        if (personDirectoryEntryId != null || placeDirectoryEntryId != null) {
            return personDirectoryEntryId to placeDirectoryEntryId
        }

        val resolvedType = legacyDirectoryEntryId?.let(directoryEntryTypes::get)
        return when (resolvedType) {
            DirectoryType.PERSON -> legacyDirectoryEntryId to null
            DirectoryType.PLACE  -> null to legacyDirectoryEntryId
            null                 -> null to null
        }
    }

    // ── Batch entity builders ─────────────────────────────────────────────────

    private fun buildCategoriesBatch(
        backupCategories: List<BackupCategory>
    ): List<Category> = backupCategories.map { cat ->
        Category(
            id              = cat.id,
            name            = cat.name,
            iconName        = cat.iconName,
            isMedicalRecord = cat.isMedicalRecord,
            isDefault       = cat.isDefault
        )
    }

    private fun buildPetsBatch(
        backupPets: List<BackupPet>,
        photoMap: Map<String, String>,
        counter: PhotoCounter
    ): List<Pet> = backupPets.map { pet ->
        Pet(
            id           = pet.id,
            name         = pet.name,
            type         = runCatching { PetType.valueOf(pet.type) }.getOrDefault(PetType.OTHER),
            colorHex     = pet.colorHex,
            birthDate    = pet.birthDate,
            microchip    = pet.microchip,
            petSize      = pet.petSize
                ?.let { runCatching { PetSize.valueOf(it) }.getOrDefault(PetSize.LARGE) }
                ?: PetSize.LARGE,
            imageUri     = counter.resolve(pet.imageRelativePath, photoMap),
            thumbnailUri = counter.resolve(pet.thumbnailRelativePath, photoMap)
        )
    }

    private fun buildDirectoryCategoriesBatch(
        backupCategories: List<BackupDirectoryCategory>
    ): List<DirectoryCategory> = backupCategories.map { category ->
        DirectoryCategory(
            id        = category.id,
            name      = category.name,
            type      = runCatching { DirectoryType.valueOf(category.type) }
                .getOrDefault(DirectoryType.PERSON),
            isDefault = category.isDefault
        )
    }

    private fun buildDirectoryEntriesBatch(
        backupEntries: List<BackupDirectoryEntry>,
        photoMap: Map<String, String>,
        counter: PhotoCounter
    ): List<DirectoryEntry> = backupEntries.map { entry ->
        DirectoryEntry(
            id         = entry.id,
            categoryId = entry.categoryId,
            type       = runCatching { DirectoryType.valueOf(entry.type) }
                .getOrDefault(DirectoryType.PERSON),
            name      = entry.name,
            phone     = entry.phone,
            email     = entry.email,
            address   = entry.address,
            latitude  = entry.latitude,
            longitude = entry.longitude,
            linkUri   = entry.linkUri,
            imageUri  = counter.resolve(entry.imageRelativePath, photoMap),
            notes     = entry.notes,
            createdAt = entry.createdAt
        )
    }

    private fun buildProductCategoriesBatch(
        backupCategories: List<BackupProductCategory>
    ): List<ProductCategory> = backupCategories.map { category ->
        ProductCategory(
            id        = category.id,
            name      = category.name,
            isDefault = category.isDefault
        )
    }

    private fun buildProductsBatch(
        backupProducts: List<BackupProduct>,
        photoMap: Map<String, String>,
        counter: PhotoCounter
    ): List<Product> = backupProducts.map { product ->
        Product(
            id          = product.id,
            categoryId  = product.categoryId,
            name        = product.name,
            brand       = product.brand,
            model       = product.model,
            linkUri     = product.linkUri,
            imageUri    = counter.resolve(product.imageRelativePath, photoMap),
            description = product.description,
            createdAt   = product.createdAt
        )
    }

    private fun buildProductStoreLinksBatch(
        backupLinks: List<BackupProductStoreLink>
    ): List<ProductStoreLink> = backupLinks.map { link ->
        ProductStoreLink(
            productId        = link.productId,
            directoryEntryId = link.directoryEntryId
        )
    }

    private fun buildEventGroupsBatch(
        backupGroups: List<BackupEventGroup>
    ): List<EventGroup> = backupGroups.map { group ->
        EventGroup(
            id          = group.id,
            petId       = group.petId,
            title       = group.title,
            categoryId  = group.categoryId,
            repeatMode  = runCatching { RepeatMode.valueOf(group.repeatMode) }
                .getOrDefault(RepeatMode.NONE),
            repeatValue = group.repeatValue,
            repeatUnit  = group.repeatUnit
        )
    }

    private fun buildTasksBatch(
        sortedTasks: List<BackupTask>,
        photoMap: Map<String, String>,
        directoryEntryTypes: Map<Long, DirectoryType>,
        counter: PhotoCounter
    ): List<PetTask> = sortedTasks.map { task ->
        val (personDirectoryEntryId, placeDirectoryEntryId) = resolveDirectoryEntryLinks(
            personDirectoryEntryId = task.personDirectoryEntryId,
            placeDirectoryEntryId  = task.placeDirectoryEntryId,
            legacyDirectoryEntryId = task.directoryEntryId,
            directoryEntryTypes    = directoryEntryTypes
        )
        PetTask(
            id                     = task.id,
            petId                  = task.petId,
            parentTaskId           = task.parentTaskId,
            isTemplate             = task.isTemplate,
            title                  = task.title,
            timestamp              = task.timestamp,
            categoryId             = task.categoryId,
            isCompleted            = task.isCompleted,
            notes                  = task.notes,
            recurrentValue         = task.recurrentValue,
            recurrentUnit          = task.recurrentUnit,
            repeatEndDate          = task.repeatEndDate,
            repeatMaxCount         = task.repeatMaxCount,
            time1Minutes           = task.time1Minutes,
            time2Minutes           = task.time2Minutes,
            time3Minutes           = task.time3Minutes,
            personDirectoryEntryId = personDirectoryEntryId,
            placeDirectoryEntryId  = placeDirectoryEntryId,
            directoryEntryId       = task.directoryEntryId,
            productId              = task.productId,
            linkUri                = task.linkUri,
            showOnLockScreen       = task.showOnLockScreen,
            photoUri               = counter.resolve(task.attachmentRelativePath, photoMap),
            attachedFileUri        = counter.resolve(task.fileRelativePath, photoMap),
            attachedFileName       = task.fileName
        )
    }

    private fun buildEventsBatch(
        backupEvents: List<BackupEvent>,
        photoMap: Map<String, String>,
        directoryEntryTypes: Map<Long, DirectoryType>,
        counter: PhotoCounter
    ): List<PetEvent> = backupEvents.map { event ->
        val (personDirectoryEntryId, placeDirectoryEntryId) = resolveDirectoryEntryLinks(
            personDirectoryEntryId = event.personDirectoryEntryId,
            placeDirectoryEntryId  = event.placeDirectoryEntryId,
            legacyDirectoryEntryId = event.directoryEntryId,
            directoryEntryTypes    = directoryEntryTypes
        )
        PetEvent(
            id                     = event.id,
            petId                  = event.petId,
            eventGroupId           = event.eventGroupId,
            title                  = event.title,
            date                   = event.date,
            timeMinutes            = event.timeMinutes,
            categoryId             = event.categoryId,
            notes                  = event.notes,
            photoUri               = counter.resolve(event.attachmentRelativePath, photoMap),
            personDirectoryEntryId = personDirectoryEntryId,
            placeDirectoryEntryId  = placeDirectoryEntryId,
            directoryEntryId       = event.directoryEntryId,
            productId              = event.productId,
            linkUri                = event.linkUri,
            reminderMinutes        = event.reminderMinutes,
            attachedFileUri        = counter.resolve(event.fileRelativePath, photoMap),
            attachedFileName       = event.fileName
        )
    }

    private fun buildWeightsBatch(
        backupWeights: List<BackupWeight>
    ): List<PetWeight> = backupWeights.map { w ->
        PetWeight(
            id    = w.id,
            petId = w.petId,
            value = w.value,
            unit  = w.unit,
            date  = w.date,
            notes = w.notes
        )
    }
}
