package com.quilterrier.app.data.repository

import com.quilterrier.app.data.Pet
import com.quilterrier.app.data.datasource.PetDataSource
import com.quilterrier.app.data.result.AppResult
import com.quilterrier.app.data.result.DataError
import com.quilterrier.app.data.result.safeDbCall
import kotlinx.coroutines.flow.Flow

/**
 * Single source of truth for [Pet] data.
 *
 * **Responsibilities:**
 * - Exposes a reactive [Flow] and one-shot suspend reads to [PetViewModel].
 * - Wraps every write operation in [safeDbCall] to convert Room exceptions into
 *   typed [DataError.Database] errors, enabling exhaustive error handling at
 *   every call site.
 *
 * **Non-responsibilities:**
 * - Does not hold UI state.
 * - Does not cancel alarms when a pet is deleted — Room's CASCADE FK constraints
 *   handle DB-level child-row cleanup; alarm cancellation is deferred to Phase 4.
 * - Does not look up pets by ID for task/event creation — [PetViewModel] retains
 *   that call via petDao.getPetById() until Phase 4.
 * - Does not know about [BackupRepository] or alarm scheduling.
 */
class PetRepository internal constructor(
    private val localSource: PetDataSource
) {

    // ── Observe (no AppResult wrapping — Flows are inherently reactive) ───────

    fun observeAll(): Flow<List<Pet>> =
        localSource.observePets()

    // ── One-shot reads ────────────────────────────────────────────────────────

    suspend fun getAllOnce(): List<Pet> =
        localSource.getAllPetsOnce()

    suspend fun getById(petId: String): Pet? =
        localSource.getById(petId)

    // ── Writes ────────────────────────────────────────────────────────────────

    /**
     * Inserts a [Pet] row.
     *
     * Room uses `REPLACE` conflict strategy — any existing row with the same
     * primary key will be silently replaced.
     *
     * @return [AppResult.Success] with [Unit] on success.
     */
    suspend fun insert(pet: Pet): AppResult<Unit, DataError.Database> = safeDbCall {
        localSource.insertPet(pet)
    }

    /**
     * Updates an existing [Pet] row in-place.
     *
     * @return [AppResult.Success] with [Unit] on success.
     */
    suspend fun update(pet: Pet): AppResult<Unit, DataError.Database> = safeDbCall {
        localSource.updatePet(pet)
    }

    /**
     * Deletes a [Pet].
     *
     * Room's CASCADE FK constraints on `pet_weights`, `pet_tasks`, `event_groups`,
     * and `pet_events` automatically remove all child rows at the DB level.
     * Alarm cancellation for tasks/events belonging to the deleted pet is
     * deferred to Phase 4.
     *
     * @return [AppResult.Success] with [Unit] on success.
     */
    suspend fun delete(pet: Pet): AppResult<Unit, DataError.Database> = safeDbCall {
        localSource.deletePet(pet)
    }

    // ── Backup support ────────────────────────────────────────────────────────

    /**
     * Bulk-inserts pets during a backup restore.
     * Called only by `BackupRepository` / `BackupImporter`.
     * Must be called before any tables that hold a FK to `pets.id`.
     */
    suspend fun bulkInsertPets(pets: List<Pet>) {
        pets.forEach { localSource.insertPet(it) }
    }
}
