package com.quilterrier.app.data.result

/**
 * Lightweight result carrier with a **typed** error channel.
 *
 * Prefer this over [kotlin.Result] because the error type is a sealed interface
 * ([DataError]) rather than an opaque [Throwable], enabling exhaustive `when`
 * expressions at every call site.
 *
 * ```kotlin
 * when (val result = repo.saveEntry(entry)) {
 *     is AppResult.Success -> showSuccess(result.data)
 *     is AppResult.Error   -> when (result.error) {
 *         is DataError.Database.InsertConflict -> showDuplicateWarning()
 *         is DataError.Database.Unknown        -> showGenericError(result.error.cause)
 *         DataError.VirtualIdPersistenceAttempt -> logAndIgnore()
 *         else -> { /* ... */ }
 *     }
 * }
 * ```
 */
sealed class AppResult<out D, out E : DataError> {
    data class Success<out D>(val data: D) : AppResult<D, Nothing>()
    data class Error<out E : DataError>(val error: E) : AppResult<Nothing, E>()
}

// ── Chaining helpers ──────────────────────────────────────────────────────────

inline fun <D, E : DataError> AppResult<D, E>.onSuccess(
    action: (D) -> Unit
): AppResult<D, E> = also { if (it is AppResult.Success) action(it.data) }

inline fun <D, E : DataError> AppResult<D, E>.onError(
    action: (E) -> Unit
): AppResult<D, E> = also { if (it is AppResult.Error) action(it.error) }

/**
 * Unwraps the value or throws. **Use only in unit tests** — never in production
 * paths where a typed error should be surfaced to the UI instead.
 */
fun <D, E : DataError> AppResult<D, E>.getOrThrow(): D =
    when (this) {
        is AppResult.Success -> data
        is AppResult.Error   -> error("AppResult.Error: $error")
    }

// ── Room exception bridge ─────────────────────────────────────────────────────

/**
 * Converts a [kotlin.Result] (produced by [runCatching]) into an [AppResult],
 * mapping any [Throwable] thrown by Room into [DataError.Database.Unknown].
 *
 * Use this at the **Repository layer** to wrap every suspend DAO/DataSource call:
 *
 * ```kotlin
 * suspend fun deleteEntry(entry: DirectoryEntry): AppResult<Unit, DataError.Database> =
 *     runCatching { localSource.deleteEntry(entry) }.toDbResult()
 * ```
 */
fun <D> Result<D>.toDbResult(): AppResult<D, DataError.Database> = fold(
    onSuccess = { AppResult.Success(it) },
    onFailure = { AppResult.Error(DataError.Database.Unknown(it)) }
)

/**
 * Executes [block] inside a try/catch and maps any thrown exception to
 * [DataError.Database.Unknown], returning an [AppResult].
 *
 * Equivalent to `runCatching { block() }.toDbResult()` but reads more naturally
 * when the block spans multiple lines:
 *
 * ```kotlin
 * suspend fun saveEntry(...): AppResult<Long, DataError.Database> = safeDbCall {
 *     val catId = localSource.insertCategory(newCat)
 *     localSource.insertEntry(entry.copy(categoryId = catId))
 * }
 * ```
 */
suspend fun <D> safeDbCall(
    block: suspend () -> D
): AppResult<D, DataError.Database> = runCatching { block() }.toDbResult()
