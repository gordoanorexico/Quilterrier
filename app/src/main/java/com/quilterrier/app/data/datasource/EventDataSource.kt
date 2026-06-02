package com.quilterrier.app.data.datasource

import com.quilterrier.app.data.EventGroup
import com.quilterrier.app.data.PetEvent
import kotlinx.coroutines.flow.Flow

/**
 * Contract for event and event-group persistence operations.
 *
 * [LocalEventDataSource] is the production implementation backed by [PetDao].
 * Test code may supply a [FakeEventDataSource] (or any other in-memory
 * implementation) without touching the Room layer.
 *
 * Internal visibility: only [com.quilterrier.app.data.repository.EventRepository]
 * and [com.quilterrier.app.data.AppModule] may reference this interface.
 */
internal interface EventDataSource {

    // ── Flows ──────────────────────────────────────────────────────────────────

    fun observeAll(): Flow<List<PetEvent>>

    fun observeEventGroups(): Flow<List<EventGroup>>

    // ── One-shot reads ────────────────────────────────────────────────────────

    suspend fun getById(id: String): PetEvent?

    suspend fun getEventGroupById(id: String): EventGroup?

    suspend fun getEventsByGroupOnce(groupId: String): List<PetEvent>

    suspend fun getEventGroupsForPetOnce(petId: String): List<EventGroup>

    suspend fun getBirthdayGroupForPet(petId: String): EventGroup?

    /** Event groups with a repeat rule (one-shot, for DailyEventCreationWorker). */
    suspend fun getRepeatEventGroupsOnce(): List<EventGroup>

    /**
     * All events belonging to groups that have a repeat rule, fetched in a single JOIN query.
     * Used by [EventRepository.processDailyEventCreation] to eliminate the N+1
     * [getEventsByGroupOnce] calls inside the group-iteration loop.
     */
    suspend fun getEventsForRepeatGroupsOnce(): List<PetEvent>

    /** All events (one-shot, for backup export and rescheduleAll). */
    suspend fun getAllEventsOnce(): List<PetEvent>

    /** All event groups (one-shot, for backup export). */
    suspend fun getAllEventGroupsOnce(): List<EventGroup>

    // ── Event Writes ──────────────────────────────────────────────────────────

    suspend fun insert(event: PetEvent)

    suspend fun update(event: PetEvent)

    suspend fun deleteById(id: String)

    // ── Event Group Writes ────────────────────────────────────────────────────

    suspend fun insertEventGroup(group: EventGroup)

    suspend fun updateEventGroup(group: EventGroup)

    suspend fun deleteEventGroupById(id: String)

    /** Atomically deletes all events in the group and then the group itself. */
    suspend fun deleteEventGroupCascade(id: String)

    // ── Cross-entity helpers ──────────────────────────────────────────────────

    /**
     * Fetches the pet's display name by ID. Cross-entity query — lives here
     * temporarily until alarm scheduling is fully extracted from this layer.
     * Returns an empty string if the pet is not found.
     */
    suspend fun getPetNameById(petId: String): String

    /**
     * Returns a [Map]<petId, name> built from a single bulk query.
     * Use this instead of calling [getPetNameById] inside a loop.
     */
    suspend fun getAllPetNameMap(): Map<String, String>
}

