package com.quilterrier.app.data.backup

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import android.util.Log
import com.quilterrier.app.data.PetDao
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.time.Instant
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

private const val TAG = "BackupExporter"
private const val BUFFER_SIZE = 8 * 1024 // 8 KB

/**
 * Creates a Quilterrier backup ZIP at the given [outputUri] (SAF URI from CreateDocument picker).
 *
 * ZIP structure:
 * ```
 * quilterrier_backup_YYYY-MM-DD.zip
 *   backup.json
 *   photos/
 *     pets/
 *       {petId}_image.jpg
 *       {petId}_thumb.jpg
 *     attachments/
 *       task_{taskId}.jpg
 *       event_{eventId}.jpg
 * ```
 *
 * Missing photos are silently skipped; the export is still considered successful.
 */
object BackupExporter {

    private val json = Json {
        prettyPrint = false
        encodeDefaults = true
        ignoreUnknownKeys = true
    }

    /**
     * @param context Application context (used to locate internal photo files).
     * @param dao     Room DAO for reading all entities.
     * @param contentResolver [ContentResolver] to write to the SAF URI.
     * @param outputUri SAF URI obtained from [ActivityResultContracts.CreateDocument].
     * @param appVersion Version string to embed in the backup metadata.
     * @return [Result.success] with [ExportStats] on success, [Result.failure] on error.
     */
    suspend fun export(
        context: Context,
        dao: PetDao,
        contentResolver: ContentResolver,
        outputUri: Uri,
        appVersion: String
    ): Result<ExportStats> = withContext(Dispatchers.IO) {
        runCatching {
            // 1. Read all entities from the database
            val pets = dao.getAllPetsOnce()
            val categories = dao.getAllCategoriesOnce()
            val directoryCategories = dao.getAllDirectoryCategoriesOnce()
            val directoryEntries = dao.getAllDirectoryEntriesOnce()
            val productCategories = dao.getAllProductCategoriesOnce()
            val products = dao.getAllProductsOnce()
            val productStoreLinks = dao.getAllProductStoreLinksOnce()
            val templates = dao.getAllTaskTemplatesOnce()
            val tasks = dao.getAllTasksOnce()
            val eventGroups = dao.getAllEventGroupsOnce()
            val events = dao.getAllEventsOnce()
            val weights = dao.getAllWeightsOnce()

            // 2. Map entities to backup models, assigning relative photo paths
            val backupPets = pets.map { pet ->
                BackupPet(
                    id = pet.id,
                    name = pet.name,
                    type = pet.type.name,
                    colorHex = pet.colorHex,
                    birthDate = pet.birthDate,
                    microchip = pet.microchip,
                    petSize = pet.petSize.name,
                    imageRelativePath = pet.imageUri?.let { "photos/pets/${pet.id}_image.jpg" },
                    thumbnailRelativePath = pet.thumbnailUri?.let { "photos/pets/${pet.id}_thumb.jpg" }
                )
            }

            val backupCategories = categories.map { cat ->
                BackupCategory(
                    id = cat.id,
                    name = cat.name,
                    iconName = cat.iconName,
                    isMedicalRecord = cat.isMedicalRecord,
                    isDefault = cat.isDefault
                )
            }

            val backupDirectoryCategories = directoryCategories.map { category ->
                BackupDirectoryCategory(
                    id = category.id,
                    name = category.name,
                    type = category.type.name,
                    isDefault = category.isDefault
                )
            }

            val backupDirectoryEntries = directoryEntries.map { entry ->
                BackupDirectoryEntry(
                    id = entry.id,
                    categoryId = entry.categoryId,
                    type = entry.type.name,
                    name = entry.name,
                    phone = entry.phone,
                    email = entry.email,
                    address = entry.address,
                    latitude = entry.latitude,
                    longitude = entry.longitude,
                    linkUri = entry.linkUri,
                    notes = entry.notes,
                    createdAt = entry.createdAt,
                    imageRelativePath = entry.imageUri?.let { "photos/directory/entry_${entry.id}.jpg" }
                )
            }

            val backupProductCategories = productCategories.map { category ->
                BackupProductCategory(
                    id = category.id,
                    name = category.name,
                    isDefault = category.isDefault
                )
            }

            val backupProducts = products.map { product ->
                BackupProduct(
                    id = product.id,
                    categoryId = product.categoryId,
                    name = product.name,
                    brand = product.brand,
                    model = product.model,
                    linkUri = product.linkUri,
                    description = product.description,
                    createdAt = product.createdAt,
                    imageRelativePath = product.imageUri?.let { "photos/products/product_${product.id}.jpg" }
                )
            }

            val backupProductStoreLinks = productStoreLinks.map { link ->
                BackupProductStoreLink(
                    productId = link.productId,
                    directoryEntryId = link.directoryEntryId
                )
            }

            val backupTemplates = templates.map { task ->
                BackupTask(
                    id = task.id,
                    petId = task.petId,
                    parentTaskId = task.parentTaskId,
                    isTemplate = task.isTemplate,
                    title = task.title,
                    timestamp = task.timestamp,
                    categoryId = task.categoryId,
                    isCompleted = task.isCompleted,
                    notes = task.notes,
                    recurrentValue = task.recurrentValue,
                    recurrentUnit = task.recurrentUnit,
                    repeatEndDate = task.repeatEndDate,
                    repeatMaxCount = task.repeatMaxCount,
                    time1Minutes = task.time1Minutes,
                    time2Minutes = task.time2Minutes,
                    time3Minutes = task.time3Minutes,
                    personDirectoryEntryId = task.personDirectoryEntryId,
                    placeDirectoryEntryId = task.placeDirectoryEntryId,
                    directoryEntryId = task.directoryEntryId,
                    productId = task.productId,
                    linkUri = task.linkUri,
                    showOnLockScreen = task.showOnLockScreen,
                    attachmentRelativePath = task.photoUri?.let { "photos/attachments/task_${task.id}.jpg" },
                    fileRelativePath = task.attachedFileUri?.let {
                        val ext = task.attachedFileName?.let { n -> n.substringAfterLast('.', "").let { e -> if (e.isNotEmpty()) ".$e" else "" } } ?: ""
                        "files/attachments/task_${task.id}$ext"
                    },
                    fileName = task.attachedFileName
                )
            }

            val backupTasks = tasks.map { task ->
                BackupTask(
                    id = task.id,
                    petId = task.petId,
                    parentTaskId = task.parentTaskId,
                    isTemplate = task.isTemplate,
                    title = task.title,
                    timestamp = task.timestamp,
                    categoryId = task.categoryId,
                    isCompleted = task.isCompleted,
                    notes = task.notes,
                    recurrentValue = task.recurrentValue,
                    recurrentUnit = task.recurrentUnit,
                    repeatEndDate = task.repeatEndDate,
                    repeatMaxCount = task.repeatMaxCount,
                    time1Minutes = task.time1Minutes,
                    time2Minutes = task.time2Minutes,
                    time3Minutes = task.time3Minutes,
                    personDirectoryEntryId = task.personDirectoryEntryId,
                    placeDirectoryEntryId = task.placeDirectoryEntryId,
                    directoryEntryId = task.directoryEntryId,
                    productId = task.productId,
                    linkUri = task.linkUri,
                    showOnLockScreen = task.showOnLockScreen,
                    attachmentRelativePath = task.photoUri?.let { "photos/attachments/task_${task.id}.jpg" },
                    fileRelativePath = task.attachedFileUri?.let {
                        val ext = task.attachedFileName?.let { n -> n.substringAfterLast('.', "").let { e -> if (e.isNotEmpty()) ".$e" else "" } } ?: ""
                        "files/attachments/task_${task.id}$ext"
                    },
                    fileName = task.attachedFileName
                )
            }

            val backupGroups = eventGroups.map { group ->
                BackupEventGroup(
                    id = group.id,
                    petId = group.petId,
                    title = group.title,
                    categoryId = group.categoryId,
                    repeatMode = group.repeatMode.name,
                    repeatValue = group.repeatValue,
                    repeatUnit = group.repeatUnit
                )
            }

            val backupEvents = events.map { event ->
                BackupEvent(
                    id = event.id,
                    petId = event.petId,
                    eventGroupId = event.eventGroupId,
                    title = event.title,
                    date = event.date,
                    timeMinutes = event.timeMinutes,
                    categoryId = event.categoryId,
                    notes = event.notes,
                    personDirectoryEntryId = event.personDirectoryEntryId,
                    placeDirectoryEntryId = event.placeDirectoryEntryId,
                    directoryEntryId = event.directoryEntryId,
                    productId = event.productId,
                    linkUri = event.linkUri,
                    reminderMinutes = event.reminderMinutes,
                    attachmentRelativePath = event.photoUri?.let { "photos/attachments/event_${event.id}.jpg" },
                    fileRelativePath = event.attachedFileUri?.let {
                        val ext = event.attachedFileName?.let { n -> n.substringAfterLast('.', "").let { e -> if (e.isNotEmpty()) ".$e" else "" } } ?: ""
                        "files/attachments/event_${event.id}$ext"
                    },
                    fileName = event.attachedFileName
                )
            }

            // 3. Build the backup file structure
            val backupFile = BackupFile(
                version = 5,
                exportDate = Instant.now().toString(),
                appVersion = appVersion,
                dbVersion = 20,
                data = BackupData(
                    pets = backupPets,
                    categories = backupCategories,
                    directoryCategories = backupDirectoryCategories,
                    directoryEntries = backupDirectoryEntries,
                    productCategories = backupProductCategories,
                    products = backupProducts,
                    productStoreLinks = backupProductStoreLinks,
                    taskTemplates = backupTemplates,
                    tasks = backupTasks,
                    eventGroups = backupGroups,
                    events = backupEvents,
                    weights = weights.map { w ->
                        BackupWeight(id = w.id, petId = w.petId, value = w.value,
                            unit = w.unit, date = w.date, notes = w.notes)
                    }
                )
            )

            val jsonStr = json.encodeToString(BackupFile.serializer(), backupFile)

            // 4. Write ZIP to the SAF output URI
            var photoCount = 0
            var fileCount = 0

            val outputStream = contentResolver.openOutputStream(outputUri)
                ?: error("Cannot open output stream for URI: $outputUri")

            ZipOutputStream(BufferedOutputStream(outputStream)).use { zip ->
                // 4a. Write backup.json
                zip.putNextEntry(ZipEntry("backup.json"))
                zip.write(jsonStr.toByteArray(Charsets.UTF_8))
                zip.closeEntry()

                // 4b. Write pet images
                for (pet in pets) {
                    photoCount += copyPhotoToZip(
                        context, zip, pet.imageUri,
                        "photos/pets/${pet.id}_image.jpg"
                    )
                    photoCount += copyPhotoToZip(
                        context, zip, pet.thumbnailUri,
                        "photos/pets/${pet.id}_thumb.jpg"
                    )
                }

                // 4c. Write directory entry images
                for (entry in directoryEntries) {
                    photoCount += copyPhotoToZip(
                        context, zip, entry.imageUri,
                        "photos/directory/entry_${entry.id}.jpg"
                    )
                }

                // 4d. Write product photos
                for (product in products) {
                    photoCount += copyPhotoToZip(
                        context, zip, product.imageUri,
                        "photos/products/product_${product.id}.jpg"
                    )
                }

                // 4e. Write task attachment photos
                for (task in templates + tasks) {
                    photoCount += copyPhotoToZip(
                        context, zip, task.photoUri,
                        "photos/attachments/task_${task.id}.jpg"
                    )
                }

                // 4f. Write event attachment photos
                for (event in events) {
                    photoCount += copyPhotoToZip(
                        context, zip, event.photoUri,
                        "photos/attachments/event_${event.id}.jpg"
                    )
                }

                // 4g. Write generic file attachments for tasks
                for (task in templates + tasks) {
                    if (task.attachedFileUri != null && task.attachedFileName != null) {
                        val ext = task.attachedFileName.substringAfterLast('.', "").let { e -> if (e.isNotEmpty()) ".$e" else "" }
                        fileCount += copyPhotoToZip(context, zip, task.attachedFileUri, "files/attachments/task_${task.id}$ext")
                    }
                }

                // 4h. Write generic file attachments for events
                for (event in events) {
                    if (event.attachedFileUri != null && event.attachedFileName != null) {
                        val ext = event.attachedFileName.substringAfterLast('.', "").let { e -> if (e.isNotEmpty()) ".$e" else "" }
                        fileCount += copyPhotoToZip(context, zip, event.attachedFileUri, "files/attachments/event_${event.id}$ext")
                    }
                }
            }

            // Query the actual ZIP size from the SAF descriptor — accurate and zero-cost.
            val totalBytes = contentResolver.openFileDescriptor(outputUri, "r")
                ?.use { it.statSize } ?: 0L

            ExportStats(
                petCount = pets.size,
                categoryCount = categories.size + directoryCategories.size + productCategories.size,
                taskCount = tasks.size + templates.size,
                eventCount = events.size,
                photoCount = photoCount,
                fileCount = fileCount,
                totalBytes = totalBytes
            )
        }
    }

    /**
     * Copies a photo from internal storage into the ZIP.
     * Returns 1 if a photo was written, 0 if the URI was null or the file was missing.
     * Logs a warning on missing files but does not throw.
     */
    private fun copyPhotoToZip(
        context: Context,
        zip: ZipOutputStream,
        fileUri: String?,
        entryPath: String
    ): Int {
        if (fileUri == null) return 0

        val file = uriToFile(context, fileUri) ?: run {
            Log.w(TAG, "Photo file not found for URI: $fileUri — skipping")
            return 0
        }

        if (!file.exists()) {
            Log.w(TAG, "Photo file does not exist: ${file.absolutePath} — skipping")
            return 0
        }

        return try {
            zip.putNextEntry(ZipEntry(entryPath))
            FileInputStream(file).use { input ->
                val buffer = ByteArray(BUFFER_SIZE)
                var bytesRead: Int
                while (input.read(buffer).also { bytesRead = it } != -1) {
                    zip.write(buffer, 0, bytesRead)
                }
            }
            zip.closeEntry()
            1
        } catch (e: Exception) {
            Log.e(TAG, "Error copying photo to ZIP: $entryPath", e)
            0
        }
    }

    /**
     * Converts a stored URI string (file:// or bare path) to a [File].
     * Internal storage files are stored as "file:///data/..." URIs.
     */
    private fun uriToFile(context: Context, uriString: String): File? {
        return try {
            val uri = Uri.parse(uriString)
            when {
                uri.scheme == "file" -> File(uri.path ?: return null)
                uriString.startsWith("/") -> File(uriString)
                else -> {
                    // Try resolving relative to filesDir as a last resort
                    File(context.filesDir, uriString).takeIf { it.exists() }
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Cannot parse photo URI: $uriString", e)
            null
        }
    }
}
