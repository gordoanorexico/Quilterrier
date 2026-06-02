package com.quilterrier.app.data.backup

import kotlinx.serialization.Serializable

/**
 * Root wrapper for a Quilterrier backup ZIP.
 * The JSON file inside the ZIP always has this structure.
 *
 * [version] should be bumped whenever the schema changes so that
 * future import logic can apply the correct migrations.
 */
@Serializable
data class BackupFile(
    val version: Int = 4,
    val exportDate: String,           // ISO-8601 instant, e.g. "2026-04-13T14:30:00Z"
    val appVersion: String,           // BuildConfig.VERSION_NAME
    val dbVersion: Int = 20,
    val data: BackupData
)

@Serializable
data class BackupData(
    val pets: List<BackupPet> = emptyList(),
    val categories: List<BackupCategory> = emptyList(),
    val directoryCategories: List<BackupDirectoryCategory> = emptyList(),
    val directoryEntries: List<BackupDirectoryEntry> = emptyList(),
    val productCategories: List<BackupProductCategory> = emptyList(),
    val products: List<BackupProduct> = emptyList(),
    val productStoreLinks: List<BackupProductStoreLink> = emptyList(),
    /** Template (recurring-parent) tasks — isTemplate=true in Room. */
    val taskTemplates: List<BackupTask> = emptyList(),
    /** Visible sub-tasks and standalone tasks — isTemplate=false in Room. */
    val tasks: List<BackupTask> = emptyList(),
    val eventGroups: List<BackupEventGroup> = emptyList(),
    val events: List<BackupEvent> = emptyList(),
    val weights: List<BackupWeight> = emptyList()
)

// ──────────────────────────────────────────────────────────────────────────────
// Entity models — mirrors Room entities but decoupled from DB annotations.
// Photo fields store paths relative to the ZIP root (e.g. "photos/pets/abc_image.jpg").
// Absolute file:// URIs are never serialized.
// ──────────────────────────────────────────────────────────────────────────────

@Serializable
data class BackupPet(
    val id: String,
    val name: String,
    val type: String,                   // PetType.name()
    val colorHex: String,
    val birthDate: Long? = null,
    val microchip: String? = null,
    val petSize: String? = null,        // PetSize.name(); null in old backups → defaults to LARGE
    /** Relative path inside ZIP, e.g. "photos/pets/{id}_image.jpg". Null if no image. */
    val imageRelativePath: String? = null,
    /** Relative path inside ZIP for the thumbnail. Null if no thumbnail. */
    val thumbnailRelativePath: String? = null
)

@Serializable
data class BackupCategory(
    val id: String,
    val name: String,
    val iconName: String,
    val isMedicalRecord: Boolean = false,
    val isDefault: Boolean = false
)

@Serializable
data class BackupDirectoryCategory(
    val id: Long,
    val name: String,
    val type: String,
    val isDefault: Boolean = false
)

@Serializable
data class BackupDirectoryEntry(
    val id: Long,
    val categoryId: Long,
    val type: String,
    val name: String,
    val phone: String? = null,
    val email: String? = null,
    val address: String? = null,
    val latitude: Double? = null,
    val longitude: Double? = null,
    val linkUri: String? = null,
    val notes: String? = null,
    val createdAt: Long,
    val imageRelativePath: String? = null
)

@Serializable
data class BackupProductCategory(
    val id: Long,
    val name: String,
    val isDefault: Boolean = false
)

@Serializable
data class BackupProduct(
    val id: Long,
    val categoryId: Long,
    val name: String,
    val brand: String? = null,
    val model: String? = null,
    val linkUri: String? = null,
    val description: String? = null,
    val createdAt: Long,
    val imageRelativePath: String? = null
)

@Serializable
data class BackupProductStoreLink(
    val productId: Long,
    val directoryEntryId: Long
)

@Serializable
data class BackupTask(
    val id: String,
    val petId: String,
    val parentTaskId: String? = null,
    val isTemplate: Boolean = false,
    val title: String,
    val timestamp: Long? = null,
    val categoryId: String,
    val isCompleted: Boolean = false,
    val notes: String? = null,
    val recurrentValue: Int? = null,
    val recurrentUnit: String? = null,
    val repeatEndDate: Long? = null,
    val repeatMaxCount: Int? = null,
    val time1Minutes: Int? = null,
    val time2Minutes: Int? = null,
    val time3Minutes: Int? = null,
    val personDirectoryEntryId: Long? = null,
    val placeDirectoryEntryId: Long? = null,
    val directoryEntryId: Long? = null,
    val productId: Long? = null,
    val linkUri: String? = null,
    val showOnLockScreen: Boolean = false,
    /** Relative path inside ZIP for any attached photo. Null if no photo. */
    val attachmentRelativePath: String? = null,
    /** Relative path inside ZIP for a generic file attachment. Null if no file. */
    val fileRelativePath: String? = null,
    /** Original display name of the generic file attachment, e.g. "report.pdf". */
    val fileName: String? = null
)

@Serializable
data class BackupEventGroup(
    val id: String,
    val petId: String,
    val title: String,
    val categoryId: String,
    val repeatMode: String,             // RepeatMode.name()
    val repeatValue: Int? = null,
    val repeatUnit: String? = null
)

@Serializable
data class BackupEvent(
    val id: String,
    val petId: String,
    val eventGroupId: String? = null,
    val title: String? = null,
    val date: Long,
    val timeMinutes: Int? = null,
    val categoryId: String? = null,
    val notes: String? = null,
    val personDirectoryEntryId: Long? = null,
    val placeDirectoryEntryId: Long? = null,
    val directoryEntryId: Long? = null,
    val productId: Long? = null,
    val linkUri: String? = null,
    val reminderMinutes: Int? = null,
    /** Relative path inside ZIP for any attached photo. Null if no photo. */
    val attachmentRelativePath: String? = null,
    /** Relative path inside ZIP for a generic file attachment. Null if no file. */
    val fileRelativePath: String? = null,
    /** Original display name of the generic file attachment, e.g. "report.pdf". */
    val fileName: String? = null
)

/** Stats returned after a successful export. */
data class ExportStats(
    val petCount: Int,
    val categoryCount: Int,
    val taskCount: Int,
    val eventCount: Int,
    val photoCount: Int,
    val fileCount: Int,
    val totalBytes: Long
)

@Serializable
data class BackupWeight(
    val id: String,
    val petId: String,
    val value: Float,
    val unit: String,
    val date: Long,
    val notes: String? = null
)

/** Stats returned after a successful import. */
data class ImportStats(
    val petCount: Int,
    val categoryCount: Int,
    val taskCount: Int,
    val eventCount: Int,
    val photoCount: Int
)
