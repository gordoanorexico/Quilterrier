package com.quilterrier.app.data.datasource

import com.quilterrier.app.data.ParentCompletionCount
import com.quilterrier.app.data.PetDao
import com.quilterrier.app.data.PetTask
import kotlinx.coroutines.flow.Flow

/**
 * Production implementation of [TaskDataSource] backed by [PetDao].
 *
 * No business logic. No Result wrapping — that belongs to the Repository.
 * Internal visibility: only [com.quilterrier.app.data.repository.TaskRepository]
 * and [com.quilterrier.app.data.AppModule] may instantiate this class.
 */
internal class LocalTaskDataSource(private val dao: PetDao) : TaskDataSource {

    override fun observeAll(): Flow<List<PetTask>> =
        dao.getAllTasks()

    override fun observeRecurringParents(): Flow<List<PetTask>> =
        dao.getRecurringParentsFlow()

    override suspend fun getById(id: String): PetTask? =
        dao.getTaskById(id)

    override suspend fun getSubTasksByParent(parentId: String): List<PetTask> =
        dao.getSubTasksByParentOnce(parentId)

    override suspend fun getSubTaskByParentAndTimestamp(parentId: String, timestamp: Long): PetTask? =
        dao.getSubTaskByParentAndTimestamp(parentId, timestamp)

    override suspend fun getCompletedSubTasksCountByParent(parentId: String): Int =
        dao.getCompletedSubTasksCountByParent(parentId)

    override suspend fun getCompletedSubTasksCountsByAllParents(): List<ParentCompletionCount> =
        dao.getCompletedSubTasksCountsByAllParents()

    override suspend fun getSubTasksInRange(fromMillis: Long, toMillis: Long): List<PetTask> =
        dao.getSubTasksInRange(fromMillis, toMillis)

    override suspend fun getAllOnce(): List<PetTask> =
        dao.getAllTasksOnce()

    override suspend fun getRecurringParentsOnce(): List<PetTask> =
        dao.getRecurringParents()

    override suspend fun insert(task: PetTask) =
        dao.insertTask(task)

    override suspend fun deleteById(id: String) =
        dao.deleteTaskById(id)

    override suspend fun deleteSubTasksPendingByParent(parentId: String) =
        dao.deleteSubTasksPendingByParent(parentId)

    override suspend fun getPetNameById(petId: String): String =
        dao.getPetById(petId)?.name ?: ""

    override suspend fun getAllPetNameMap(): Map<String, String> =
        dao.getAllPetIdNames().associate { it.id to it.name }
}

