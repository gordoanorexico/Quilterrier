package com.quilterrier.app.data.datasource

import com.quilterrier.app.data.Pet
import com.quilterrier.app.data.PetDao
import kotlinx.coroutines.flow.Flow

/**
 * Thin wrapper around [PetDao] for pet-related operations.
 *
 * **Design constraints:**
 * - `internal` visibility: only [com.quilterrier.app.data.repository.PetRepository]
 *   may instantiate this class (via [com.quilterrier.app.data.AppModule]).
 * - No business logic. No [com.quilterrier.app.data.result.AppResult] wrapping —
 *   that responsibility belongs to the Repository layer.
 * - Returns raw Room types; any domain mapping is the Repository's concern.
 * - No `try/catch`: exceptions propagate up so the Repository can map them to
 *   a typed [com.quilterrier.app.data.result.DataError].
 */
internal class LocalPetDataSource(private val dao: PetDao) : PetDataSource {

    // ── Flows ──────────────────────────────────────────────────────────────────

    override fun observePets(): Flow<List<Pet>> =
        dao.getAllPets()

    // ── One-shot reads ────────────────────────────────────────────────────────

    override suspend fun getAllPetsOnce(): List<Pet> =
        dao.getAllPetsOnce()

    override suspend fun getById(petId: String): Pet? =
        dao.getPetById(petId)

    // ── Writes ────────────────────────────────────────────────────────────────

    override suspend fun insertPet(pet: Pet) =
        dao.insertPet(pet)

    override suspend fun updatePet(pet: Pet) =
        dao.updatePet(pet)

    override suspend fun deletePet(pet: Pet) =
        dao.deletePet(pet)
}
