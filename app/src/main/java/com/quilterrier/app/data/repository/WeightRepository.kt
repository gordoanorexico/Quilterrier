package com.quilterrier.app.data.repository

import com.quilterrier.app.data.PetWeight
import com.quilterrier.app.data.datasource.WeightDataSource
import com.quilterrier.app.data.result.AppResult
import com.quilterrier.app.data.result.DataError
import com.quilterrier.app.data.result.safeDbCall
import kotlinx.coroutines.flow.Flow

/**
 * Single source of truth for [PetWeight] data.
 *
 * **Responsibilities:**
 * - Exposes reactive [Flow]s and one-shot suspend reads to [PetViewModel].
 * - Wraps every write operation in [safeDbCall] to convert Room exceptions into
 *   typed [DataError.Database] errors, enabling exhaustive error handling at
 *   every call site.
 *
 * **Non-responsibilities:**
 * - Does not hold UI state.
 * - Does not know about [BackupRepository] or alarm scheduling.
 */
class WeightRepository internal constructor(
    private val localSource: WeightDataSource
) {

    // ── Observe (no AppResult wrapping — Flows are inherently reactive) ───────

    /** Observes all weights across all pets (used to build latest-weight-per-pet map). */
    fun observeAll(): Flow<List<PetWeight>> =
        localSource.observeAllWeights()

    /** Observes weights for a single pet, ordered by date descending. */
    fun observeForPet(petId: String): Flow<List<PetWeight>> =
        localSource.observeWeightsForPet(petId)

    // ── One-shot reads ────────────────────────────────────────────────────────

    suspend fun getAllOnce(): List<PetWeight> =
        localSource.getAllWeightsOnce()

    // ── Writes ────────────────────────────────────────────────────────────────

    /**
     * Inserts a [PetWeight] row.
     *
     * @return [AppResult.Success] with [Unit] on success.
     */
    suspend fun insert(weight: PetWeight): AppResult<Unit, DataError.Database> = safeDbCall {
        localSource.insertWeight(weight)
    }

    /**
     * Updates an existing [PetWeight] row in-place.
     *
     * @return [AppResult.Success] with [Unit] on success.
     */
    suspend fun update(weight: PetWeight): AppResult<Unit, DataError.Database> = safeDbCall {
        localSource.updateWeight(weight)
    }

    /**
     * Deletes the weight identified by [weightId].
     *
     * @return [AppResult.Success] with [Unit] on success.
     */
    suspend fun deleteById(weightId: String): AppResult<Unit, DataError.Database> = safeDbCall {
        localSource.deleteWeightById(weightId)
    }

    // ── Backup support ────────────────────────────────────────────────────────

    /**
     * Bulk-inserts weights during a backup restore.
     * Must be called **after** the owning pets have been restored to satisfy
     * the `petId` foreign key.
     */
    suspend fun bulkInsertWeights(weights: List<PetWeight>) {
        weights.forEach { localSource.insertWeight(it) }
    }
}
