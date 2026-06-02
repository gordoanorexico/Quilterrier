package com.quilterrier.app.data

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Immutable
enum class PetType {
    DOG, CAT, OTHER
}

@Immutable
enum class PetSize {
    LARGE, SMALL, NONE
}

@Immutable
enum class DirectoryType {
    PERSON, PLACE
}

@Entity(tableName = "pets")
@Immutable
data class Pet(
    @PrimaryKey val id: String,
    val name: String,
    val type: PetType,
    val colorHex: String,
    val photoUri: String? = null,
    val imageUri: String? = null,
    val thumbnailUri: String? = null,
    val birthDate: Long? = null,
    val microchip: String? = null,
    @ColumnInfo(defaultValue = "LARGE")
    val petSize: PetSize = PetSize.LARGE
)

@Entity(tableName = "categories")
@Immutable
data class Category(
    @PrimaryKey val id: String,
    val name: String,
    val iconName: String,
    val isMedicalRecord: Boolean = false,
    val isDefault: Boolean = false
)

@Entity(
    tableName = "directory_categories",
    indices = [Index(value = ["type"]), Index(value = ["name", "type"], unique = true)]
)
@Immutable
data class DirectoryCategory(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val type: DirectoryType,
    val isDefault: Boolean = false
)

@Entity(
    tableName = "directory_entries",
    foreignKeys = [
        ForeignKey(
            entity = DirectoryCategory::class,
            parentColumns = ["id"],
            childColumns = ["categoryId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("categoryId"), Index("type")]
)
@Immutable
data class DirectoryEntry(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val categoryId: Long,
    val type: DirectoryType,
    val name: String,
    val phone: String? = null,
    val email: String? = null,
    val address: String? = null,
    val latitude: Double? = null,
    val longitude: Double? = null,
    val linkUri: String? = null,
    val imageUri: String? = null,
    val notes: String? = null,
    val createdAt: Long
)

@Entity(
    tableName = "product_categories",
    indices = [Index(value = ["name"], unique = true)]
)
@Immutable
data class ProductCategory(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val isDefault: Boolean = false
)

@Entity(
    tableName = "products",
    foreignKeys = [
        ForeignKey(
            entity = ProductCategory::class,
            parentColumns = ["id"],
            childColumns = ["categoryId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("categoryId"), Index("name")]
)
@Immutable
data class Product(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val categoryId: Long,
    val name: String,
    val brand: String? = null,
    val model: String? = null,
    val linkUri: String? = null,
    val imageUri: String? = null,
    val description: String? = null,
    val createdAt: Long
)

@Entity(
    tableName = "product_store_links",
    primaryKeys = ["productId", "directoryEntryId"],
    foreignKeys = [
        ForeignKey(
            entity = Product::class,
            parentColumns = ["id"],
            childColumns = ["productId"],
            onDelete = ForeignKey.CASCADE
        ),
        ForeignKey(
            entity = DirectoryEntry::class,
            parentColumns = ["id"],
            childColumns = ["directoryEntryId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("directoryEntryId")]
)
@Immutable
data class ProductStoreLink(
    val productId: Long,
    val directoryEntryId: Long
)

@Entity(
    tableName = "pet_tasks",
    foreignKeys = [
        ForeignKey(
            entity = Pet::class,
            parentColumns = ["id"],
            childColumns = ["petId"],
            onDelete = ForeignKey.CASCADE
        ),
        ForeignKey(
            entity = PetTask::class,
            parentColumns = ["id"],
            childColumns = ["parentTaskId"],
            onDelete = ForeignKey.CASCADE
        ),
        ForeignKey(
            entity = DirectoryEntry::class,
            parentColumns = ["id"],
            childColumns = ["directoryEntryId"],
            onDelete = ForeignKey.SET_NULL
        ),
        ForeignKey(
            entity = Product::class,
            parentColumns = ["id"],
            childColumns = ["productId"],
            onDelete = ForeignKey.SET_NULL
        )
    ],
    indices = [
        Index("petId"),
        Index("parentTaskId"),
        Index("personDirectoryEntryId"),
        Index("placeDirectoryEntryId"),
        Index("directoryEntryId"),
        Index("productId")
    ]
)
@Immutable
data class PetTask(
    @PrimaryKey val id: String,
    val petId: String,
    /** null = standalone or template; set = this is a sub-task of the given parent */
    val parentTaskId: String? = null,
    /** true = hidden recurring-parent/template task (never shown in dashboard) */
    val isTemplate: Boolean = false,
    val title: String,
    val timestamp: Long? = null,
    val categoryId: String,
    val isCompleted: Boolean = false,
    val notes: String? = null,
    val photoUri: String? = null,
    // Recurrence config — only meaningful on template (isTemplate=true) tasks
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
    /** URI of a generic file attachment (not the photo). Stored in internal storage. */
    val attachedFileUri: String? = null,
    /** Original display name of the attached file, e.g. "report.pdf". */
    val attachedFileName: String? = null
)

// ──────────────────── Event Groups ────────────────────

/** How the group projects future/recurring events. */
@Stable
enum class RepeatMode { NONE, DEADLINE, AUTO_REPEAT }

@Entity(
    tableName = "event_groups",
    foreignKeys = [
        ForeignKey(
            entity = Pet::class,
            parentColumns = ["id"],
            childColumns = ["petId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("petId")]
)
@Immutable
data class EventGroup(
    @PrimaryKey val id: String,
    val petId: String,
    val title: String,
    val categoryId: String,
    /** How this group generates forward projections. */
    val repeatMode: RepeatMode = RepeatMode.NONE,
    /** Interval value — only meaningful when repeatMode != NONE. */
    val repeatValue: Int? = null,
    /** Interval unit: "DAYS", "MONTHS", or "YEARS". */
    val repeatUnit: String? = null
)

// ──────────────────── Pet Events ────────────────────

@Entity(
    tableName = "pet_events",
    foreignKeys = [
        ForeignKey(
            entity = Pet::class,
            parentColumns = ["id"],
            childColumns = ["petId"],
            onDelete = ForeignKey.CASCADE
        ),
        ForeignKey(
            entity = EventGroup::class,
            parentColumns = ["id"],
            childColumns = ["eventGroupId"],
            onDelete = ForeignKey.SET_NULL
        ),
        ForeignKey(
            entity = DirectoryEntry::class,
            parentColumns = ["id"],
            childColumns = ["directoryEntryId"],
            onDelete = ForeignKey.SET_NULL
        ),
        ForeignKey(
            entity = Product::class,
            parentColumns = ["id"],
            childColumns = ["productId"],
            onDelete = ForeignKey.SET_NULL
        )
    ],
    indices = [
        Index("petId"),
        Index("eventGroupId"),
        Index("personDirectoryEntryId"),
        Index("placeDirectoryEntryId"),
        Index("directoryEntryId"),
        Index("productId")
    ]
)
@Immutable
data class PetEvent(
    @PrimaryKey val id: String,
    val petId: String,
    val eventGroupId: String? = null,
    /** null when the event belongs to a group — display group.title instead. */
    val title: String? = null,
    /** Epoch millis at midnight of the event date (required). */
    val date: Long,
    /** Minutes from midnight for the event time; null = all-day event. */
    val timeMinutes: Int? = null,
    /** null when the event belongs to a group — inherits group.categoryId for display. */
    val categoryId: String? = null,
    val notes: String? = null,
    val photoUri: String? = null,
    val personDirectoryEntryId: Long? = null,
    val placeDirectoryEntryId: Long? = null,
    val directoryEntryId: Long? = null,
    val productId: Long? = null,
    val linkUri: String? = null,
    /** Minutes before the event to fire a reminder; null = no reminder. */
    val reminderMinutes: Int? = null,
    /** URI of a generic file attachment (not the photo). Stored in internal storage. */
    val attachedFileUri: String? = null,
    /** Original display name of the attached file, e.g. "report.pdf". */
    val attachedFileName: String? = null
)

// ──────────────────── Pet Weights ────────────────────

/**
 * A single weight measurement for a pet.
 * [unit] is one of "KG", "G", "LB", "OZ".
 * [date] is epoch millis at midnight of the measurement date (no time component).
 */
@Entity(
    tableName = "pet_weights",
    foreignKeys = [
        ForeignKey(
            entity = Pet::class,
            parentColumns = ["id"],
            childColumns = ["petId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("petId")]
)
@Immutable
data class PetWeight(
    @PrimaryKey val id: String,
    val petId: String,
    val value: Float,
    val unit: String,
    val date: Long,
    val notes: String? = null
)
