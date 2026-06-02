package com.quilterrier.app.ui.screens

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Pets
import androidx.compose.material.icons.rounded.Snooze
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.quilterrier.app.R
import com.quilterrier.app.data.AppDatabase
import com.quilterrier.app.data.Pet
import com.quilterrier.app.data.PetTask
import com.quilterrier.app.data.TaskCompletionHelper
import com.quilterrier.app.notification.AlarmScheduler
import com.quilterrier.app.notification.NotificationHelper
import com.quilterrier.app.ui.theme.QuilterrierTheme
import coil.compose.AsyncImage
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.core.graphics.toColorInt
import org.koin.android.ext.android.inject
import com.quilterrier.app.data.repository.TaskRepository

class AlarmTaskPopupActivity : ComponentActivity() {
    private val taskRepo: TaskRepository by inject()
    companion object {
        const val EXTRA_TASK_ID = "extra_task_id"
        const val EXTRA_PET_NAME = "extra_pet_name"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setShowWhenLocked(true)
        setTurnScreenOn(true)

        val taskId = intent.getStringExtra(EXTRA_TASK_ID) ?: run {
            finish()
            return
        }
        val petName = intent.getStringExtra(EXTRA_PET_NAME) ?: ""

        setContent {
            QuilterrierTheme {
                AlarmPopupDialog(
                    taskId = taskId,
                    petName = petName,
                    onComplete = { task ->
                        CoroutineScope(Dispatchers.IO).launch {
                            val dao = AppDatabase.getDatabase(this@AlarmTaskPopupActivity).petDao()
                            dao.insertTask(task.copy(isCompleted = true))
                            TaskCompletionHelper.scheduleNextOccurrence(this@AlarmTaskPopupActivity, taskRepo, task)
                            withContext(Dispatchers.Main) {
                                NotificationHelper.cancelNotification(this@AlarmTaskPopupActivity, taskId)
                                AlarmScheduler.cancel(this@AlarmTaskPopupActivity, taskId)
                                finish()
                            }
                        }
                    },
                    onSnooze = { task ->
                        val snoozeTime = System.currentTimeMillis() + 10 * 60 * 1000L
                        NotificationHelper.cancelNotification(this, taskId)
                        AlarmScheduler.scheduleSnooze(
                            context = this,
                            taskId = taskId,
                            taskTitle = task.title,
                            petId = task.petId,
                            petName = petName,
                            triggerAt = snoozeTime
                        )
                        CoroutineScope(Dispatchers.IO).launch {
                            val dao = AppDatabase.getDatabase(applicationContext).petDao()
                            val latestTask = dao.getTaskById(taskId)
                            if (latestTask != null) {
                                dao.insertTask(latestTask.copy(timestamp = snoozeTime))
                            }
                        }
                        finish()
                    },
                    onDismiss = {
                        finish()
                    }
                )
            }
        }
    }
}

@Composable
private fun AlarmPopupDialog(
    taskId: String,
    petName: String,
    onComplete: (PetTask) -> Unit,
    onSnooze: (task: PetTask) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    var task by remember { mutableStateOf<PetTask?>(null) }
    var categoryName by remember { mutableStateOf("") }
    var pet by remember { mutableStateOf<Pet?>(null) }

    LaunchedEffect(taskId) {
        val dao = AppDatabase.getDatabase(context.applicationContext).petDao()
        val loadedTask = withContext(Dispatchers.IO) { dao.getTaskById(taskId) }
        task = loadedTask
        if (loadedTask != null) {
            categoryName = withContext(Dispatchers.IO) {
                dao.getCategoryById(loadedTask.categoryId)?.name ?: loadedTask.categoryId
            }
            pet = withContext(Dispatchers.IO) { dao.getPetById(loadedTask.petId) }
        }
    }

    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(24.dp),
            shape = MaterialTheme.shapes.extraLarge,
            tonalElevation = 8.dp
        ) {
            AlarmPopupContent(
                task = task,
                petName = petName,
                categoryName = categoryName,
                pet = pet,
                onComplete = onComplete,
                onSnooze = onSnooze,
                onDismiss = onDismiss
            )
        }
    }
}

@Composable
private fun AlarmPopupContent(
    task: PetTask?,
    petName: String,
    categoryName: String,
    pet: Pet?,
    onComplete: (PetTask) -> Unit,
    onSnooze: (task: PetTask) -> Unit,
    onDismiss: () -> Unit
) {
    val petColor = remember(pet?.colorHex) {
        try { Color((pet?.colorHex ?: "#808080").toColorInt()) } catch (e: Exception) { Color.Gray }
    }

    Column(
        modifier = Modifier.padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // Header row: pet avatar + dismiss X
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                // Circular pet avatar
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(petColor),
                    contentAlignment = Alignment.Center
                ) {
                    if (pet?.imageUri != null) {
                        AsyncImage(
                            model = pet.thumbnailUri ?: pet.imageUri,
                            contentDescription = null,
                            modifier = Modifier
                                .fillMaxSize()
                                .clip(CircleShape),
                            contentScale = ContentScale.Crop
                        )
                    } else {
                        Icon(
                            Icons.Rounded.Pets,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
                Spacer(Modifier.width(8.dp))
                Text(
                    stringResource(R.string.reminder_pet, petName),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary
                )
            }
            IconButton(
                onClick = onDismiss,
                colors = IconButtonDefaults.iconButtonColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
                )
            ) {
                Icon(Icons.Rounded.Close, contentDescription = stringResource(R.string.close))
            }
        }

        // Pet-color separator line
        HorizontalDivider(
            thickness = 2.dp,
            color = petColor
        )

        // Task title
        Text(
            text = "${task?.title}",
            style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
            maxLines = 3,
            overflow = TextOverflow.Ellipsis
        )

        // Task type + formatted time
        if (task != null) {
            val timeStr = task.timestamp?.let {
                Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault())
                    .format(DateTimeFormatter.ofPattern("HH:mm · dd/MM/yyyy"))
            } ?: ""
            Text(
                text = "$categoryName  ·  $timeStr",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        Spacer(Modifier.height(4.dp))

        // Action buttons
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            OutlinedButton(
                onClick = { task?.let { onSnooze(it) } },
                modifier = Modifier.weight(1f),
                enabled = task != null,
                border = BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary)
            ) {
                Icon(Icons.Rounded.Snooze, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.snooze_10_min))
            }
            Button(
                onClick = { task?.let { onComplete(it) } },
                modifier = Modifier.weight(1f),
                enabled = task != null,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primary
                )
            ) {
                Icon(Icons.Rounded.CheckCircle, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.complete))
            }
        }
    }
}
