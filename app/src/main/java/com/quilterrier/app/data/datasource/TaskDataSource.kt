package com.quilterrier.app.data.datasource

import com.quilterrier.app.data.ParentCompletionCount
import com.quilterrier.app.data.PetTask
import kotlinx.coroutines.flow.Flow

/**
 * Contract for task-related persistence operations.
 *
 * [LocalTaskDataSource] is the production implementation backed by [PetDao].
 * Test code may supply a [FakeTaskDataSource] (or any other in-memory
 * implementation) without touching the Room layer.
 *
 * Internal visibility: only [com.quilterrier.app.data.repository.TaskRepository]
 * and [com.quilterrier.app.data.AppModule] may reference this interface.
 */
internal interface TaskDataSource {

    // ── Flows ──────────────────────────────────────────────────────────────────

    /** All non-template (visible) tasks. Template parents are excluded. */
    fun observeAll(): Flow<List<PetTask>>

    /** Template parent tasks that have a recurrence rule. */
    fun observeRecurringParents(): Flow<List<PetTask>>

    // ── One-shot reads ────────────────────────────────────────────────────────

    /** Raw lookup by ID — includes templates (used for editing and series resolution). */
    suspend fun getById(id: String): PetTask?

    suspend fun getSubTasksByParent(parentId: String): List<PetTask>

    suspend fun getSubTaskByParentAndTimestamp(parentId: String, timestamp: Long): PetTask?

    suspend fun getCompletedSubTasksCountByParent(parentId: String): Int

    /**
     * Batch completed-sub-task counts for all recurring parents.
     * Returns a list of [ParentCompletionCount] — one entry per parent that has at
     * least one completed sub-task. Parents with zero completed sub-tasks are absent.
     * Used by [TaskRepository.processDailyTaskCreation] to avoid N per-parent queries.
     */
    suspend fun getCompletedSubTasksCountsByAllParents(): List<ParentCompletionCount>

    /**
     * Non-template sub-tasks with timestamp in [[fromMillis], [toMillis]).
     * Used by [TaskRepository.processDailyTaskCreation] to batch-check for duplicate
     * sub-tasks instead of one query per parent × time-slot.
     */
    suspend fun getSubTasksInRange(fromMillis: Long, toMillis: Long): List<PetTask>

    /** All non-template tasks (one-shot, for backup export and rescheduleAll). */
    suspend fun getAllOnce(): List<PetTask>

    /** All template tasks that have a recurrence rule (one-shot, for DailyTaskCreationWorker). */
    suspend fun getRecurringParentsOnce(): List<PetTask>

    // ── Writes ────────────────────────────────────────────────────────────────

    suspend fun insert(task: PetTask)

    suspend fun deleteById(id: String)

    /** Delete all non-completed sub-tasks of a parent (used when editing a series). */
    suspend fun deleteSubTasksPendingByParent(parentId: String)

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

