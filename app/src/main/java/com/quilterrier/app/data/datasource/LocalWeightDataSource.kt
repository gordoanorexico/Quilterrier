package com.quilterrier.app.data.datasource

import com.quilterrier.app.data.PetDao
import com.quilterrier.app.data.PetWeight
import kotlinx.coroutines.flow.Flow

/**
 * Thin wrapper around [PetDao] for weight-related operations.
 *
 * **Design constraints:**
 * - `internal` visibility: only [com.quilterrier.app.data.repository.WeightRepository]
 *   may instantiate this class (via [com.quilterrier.app.data.AppModule]).
 * - No business logic. No [com.quilterrier.app.data.result.AppResult] wrapping —
 *   that responsibility belongs to the Repository layer.
 * - Returns raw Room types; any domain mapping is the Repository's concern.
 * - No `try/catch`: exceptions propagate up so the Repository can map them to
 *   a typed [com.quilterrier.app.data.result.DataError].
 */
internal class LocalWeightDataSource(private val dao: PetDao) : WeightDataSource {

    // ── Flows ──────────────────────────────────────────────────────────────────

    override fun observeAllWeights(): Flow<List<PetWeight>> =
        dao.getAllWeights()

    override fun observeWeightsForPet(petId: String): Flow<List<PetWeight>> =
        dao.getWeightsForPet(petId)

    // ── One-shot reads ────────────────────────────────────────────────────────

    override suspend fun getAllWeightsOnce(): List<PetWeight> =
        dao.getAllWeightsOnce()

    // ── Writes ────────────────────────────────────────────────────────────────

    override suspend fun insertWeight(weight: PetWeight) =
        dao.insertWeight(weight)

    override suspend fun updateWeight(weight: PetWeight) =
        dao.updateWeight(weight)

    override suspend fun deleteWeightById(weightId: String) =
        dao.deleteWeightById(weightId)
}
