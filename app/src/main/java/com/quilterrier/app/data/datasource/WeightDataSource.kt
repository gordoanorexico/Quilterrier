package com.quilterrier.app.data.datasource

import com.quilterrier.app.data.PetWeight
import kotlinx.coroutines.flow.Flow

/**
 * Contract for weight-related persistence operations.
 *
 * [LocalWeightDataSource] is the production implementation backed by [PetDao].
 * Test code may supply a [FakeWeightDataSource] (or any other in-memory
 * implementation) without touching the Room layer.
 *
 * Internal visibility: only [com.quilterrier.app.data.repository.WeightRepository]
 * and [com.quilterrier.app.data.AppModule] may reference this interface.
 */
internal interface WeightDataSource {

    // ── Flows ──────────────────────────────────────────────────────────────────

    /** Observes all weights across all pets (used to build the latest-weight-per-pet map). */
    fun observeAllWeights(): Flow<List<PetWeight>>

    /** Observes weights for a single pet, ordered by date descending. */
    fun observeWeightsForPet(petId: String): Flow<List<PetWeight>>

    // ── One-shot reads ────────────────────────────────────────────────────────

    suspend fun getAllWeightsOnce(): List<PetWeight>

    // ── Writes ────────────────────────────────────────────────────────────────

    suspend fun insertWeight(weight: PetWeight)
    suspend fun updateWeight(weight: PetWeight)
    suspend fun deleteWeightById(weightId: String)
}
