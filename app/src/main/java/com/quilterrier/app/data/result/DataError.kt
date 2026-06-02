package com.quilterrier.app.data.result

/**
 * Typed error hierarchy for the data layer.
 *
 * Using a sealed interface (rather than a sealed class) allows error categories
 * to be used as intersection types in generic constraints while remaining
 * exhaustively checkable in `when` expressions.
 */
sealed interface DataError {

    // ── Room / persistence failures ───────────────────────────────────────────

    sealed interface Database : DataError {
        /** UNIQUE or PRIMARY KEY constraint violated during insert. */
        data object InsertConflict : Database

        /** A query returned null where a non-null result was expected. */
        data object NotFound : Database

        /** A foreign-key constraint was violated. */
        data object ForeignKeyViolation : Database

        /** Any other SQLite / Room exception not matched above. */
        data class Unknown(val cause: Throwable) : Database
    }

    // ── SAF / file-system (backup, photo attach) ──────────────────────────────

    sealed interface IO : DataError {
        data object PermissionDenied : IO
        data object FileNotFound : IO
        data object DiskFull : IO
        data class Unknown(val cause: Throwable) : IO
    }

    // ── Backup-specific semantic errors ───────────────────────────────────────

    sealed interface Backup : DataError {
        data object CorruptJson : Backup
        data object VersionTooNew : Backup

        /**
         * A referenced photo file was missing during export.
         * Non-fatal — logged only; the entry is still exported without the photo.
         */
        data object MissingPhotoEntry : Backup
    }

    // ── Virtual / ghost ID guard ──────────────────────────────────────────────

    /**
     * Returned when a caller attempts to persist a virtual (`virtual~`) or ghost
     * (`ghost~`) ID into Room.  These IDs are projection artifacts and do not
     * correspond to real rows; writing them would silently corrupt the database.
     *
     * Every repository write method must validate the entity ID prefix before
     * delegating to the DataSource.
     */
    data object VirtualIdPersistenceAttempt : DataError
}
