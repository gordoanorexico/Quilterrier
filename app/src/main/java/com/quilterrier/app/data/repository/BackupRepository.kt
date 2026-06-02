package com.quilterrier.app.data.repository

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import com.quilterrier.app.data.PetDao
import com.quilterrier.app.data.backup.BackupExporter
import com.quilterrier.app.data.backup.BackupImporter
import com.quilterrier.app.data.backup.ExportStats
import com.quilterrier.app.data.backup.ImportStats

class BackupRepository(
    private val petDao: PetDao,
    private val petRepo: PetRepository,
    private val taskRepo: TaskRepository,
    private val eventRepo: EventRepository
) {
    suspend fun export(
        context: Context,
        contentResolver: ContentResolver,
        uri: Uri,
        appVersion: String
    ): Result<ExportStats> {
        return BackupExporter.export(
            context = context,
            dao = petDao,
            contentResolver = contentResolver,
            outputUri = uri,
            appVersion = appVersion
        )
    }

    suspend fun import(
        context: Context,
        contentResolver: ContentResolver,
        uri: Uri
    ): Result<ImportStats> {
        return BackupImporter.import(
            context = context,
            dao = petDao,
            contentResolver = contentResolver,
            inputUri = uri
        )
    }
}