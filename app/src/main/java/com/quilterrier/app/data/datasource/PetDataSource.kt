package com.quilterrier.app.data.datasource

import com.quilterrier.app.data.Pet
import kotlinx.coroutines.flow.Flow

/**
 * Contract for pet-related persistence operations.
 *
 * [LocalPetDataSource] is the production implementation backed by [PetDao].
 * Test code may supply a [FakePetDataSource] (or any other in-memory
 * implementation) without touching the Room layer.
 *
 * Internal visibility: only [com.quilterrier.app.data.repository.PetRepository]
 * and [com.quilterrier.app.data.AppModule] may reference this interface.
 */
internal interface PetDataSource {

    // ── Flows ──────────────────────────────────────────────────────────────────

    fun observePets(): Flow<List<Pet>>

    // ── One-shot reads ────────────────────────────────────────────────────────

    suspend fun getAllPetsOnce(): List<Pet>

    suspend fun getById(petId: String): Pet?

    // ── Writes ────────────────────────────────────────────────────────────────

    suspend fun insertPet(pet: Pet)
    suspend fun updatePet(pet: Pet)
    suspend fun deletePet(pet: Pet)
}
