package com.quilterrier.app.data.datasource

import com.quilterrier.app.data.EventGroup
import com.quilterrier.app.data.PetDao
import com.quilterrier.app.data.PetEvent
import kotlinx.coroutines.flow.Flow

/**
 * Production implementation of [EventDataSource] backed by [PetDao].
 *
 * No business logic. No Result wrapping — that belongs to the Repository.
 * Internal visibility: only [com.quilterrier.app.data.repository.EventRepository]
 * and [com.quilterrier.app.data.AppModule] may instantiate this class.
 */
internal class LocalEventDataSource(private val dao: PetDao) : EventDataSource {

    override fun observeAll(): Flow<List<PetEvent>> =
        dao.getAllEvents()

    override fun observeEventGroups(): Flow<List<EventGroup>> =
        dao.getAllEventGroups()

    override suspend fun getById(id: String): PetEvent? =
        dao.getEventById(id)

    override suspend fun getEventGroupById(id: String): EventGroup? =
        dao.getEventGroupById(id)

    override suspend fun getEventsByGroupOnce(groupId: String): List<PetEvent> =
        dao.getEventsByGroupOnce(groupId)

    override suspend fun getEventGroupsForPetOnce(petId: String): List<EventGroup> =
        dao.getEventGroupsForPetOnce(petId)

    override suspend fun getBirthdayGroupForPet(petId: String): EventGroup? =
        dao.getBirthdayGroupForPet(petId)

    override suspend fun getRepeatEventGroupsOnce(): List<EventGroup> =
        dao.getRepeatEventGroupsOnce()

    override suspend fun getEventsForRepeatGroupsOnce(): List<PetEvent> =
        dao.getEventsForRepeatGroupsOnce()

    override suspend fun getAllEventsOnce(): List<PetEvent> =
        dao.getAllEventsOnce()

    override suspend fun getAllEventGroupsOnce(): List<EventGroup> =
        dao.getAllEventGroupsOnce()

    override suspend fun insert(event: PetEvent) =
        dao.insertEvent(event)

    override suspend fun update(event: PetEvent) =
        dao.updateEvent(event)

    override suspend fun deleteById(id: String) =
        dao.deleteEventById(id)

    override suspend fun insertEventGroup(group: EventGroup) =
        dao.insertEventGroup(group)

    override suspend fun updateEventGroup(group: EventGroup) =
        dao.updateEventGroup(group)

    override suspend fun deleteEventGroupById(id: String) =
        dao.deleteEventGroupById(id)

    override suspend fun deleteEventGroupCascade(id: String) =
        dao.deleteEventGroupCascade(id)

    override suspend fun getPetNameById(petId: String): String =
        dao.getPetById(petId)?.name ?: ""

    override suspend fun getAllPetNameMap(): Map<String, String> =
        dao.getAllPetIdNames().associate { it.id to it.name }
}

