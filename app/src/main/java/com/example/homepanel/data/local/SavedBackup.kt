package com.example.homepanel.data.local

import android.content.Context
import android.net.Uri
import com.example.homepanel.data.SavedRepository
import com.example.homepanel.data.model.TitleType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.IOException

// Сколько тайтлов добавили при импорте и сколько уже было (дубли не создаются)
data class ImportResult(val added: Int, val skipped: Int)

// Экспорт и импорт «Сохранённого» в JSON-файл. Файл выбирает пользователь в системном
// диалоге (Storage Access Framework), поэтому разрешений на память не нужно — только Uri.
interface SavedBackup {
    suspend fun export(uri: Uri): Int
    suspend fun import(uri: Uri): ImportResult
}

// Формат файла. version — чтобы потом можно было поменять формат и читать старые файлы.
@Serializable
private data class BackupFile(
    val app: String = "homepanel",
    val version: Int = 1,
    val exportedAt: Long,
    val items: List<BackupItem>,
)

// id строки базы не сохраняем: при импорте Room выдаст свои
@Serializable
private data class BackupItem(
    val tmdbId: Int,
    val type: String,
    val name: String,
    val year: Int? = null,
    val posterUrl: String? = null,
    val note: String = "",
    val watched: Boolean = false,
    val addedAt: Long = 0,
)

class FileSavedBackup(
    context: Context,
    private val repository: SavedRepository,
) : SavedBackup {

    private val resolver = context.applicationContext.contentResolver
    private val json = Json {
        prettyPrint = true          // файл можно открыть и прочитать глазами
        ignoreUnknownKeys = true
    }

    // Работа с файлом — на Dispatchers.IO, чтобы не тормозить интерфейс
    override suspend fun export(uri: Uri): Int = withContext(Dispatchers.IO) {
        val items = repository.all()
        val file = BackupFile(exportedAt = System.currentTimeMillis(), items = items.map { it.toBackup() })
        val stream = resolver.openOutputStream(uri, "wt") ?: throw IOException("Cannot open $uri")
        stream.use { it.write(json.encodeToString(BackupFile.serializer(), file).toByteArray()) }
        items.size
    }

    // Чужой или битый файл — SerializationException, экран скажет «не похоже на файл homepanel»
    override suspend fun import(uri: Uri): ImportResult = withContext(Dispatchers.IO) {
        val stream = resolver.openInputStream(uri) ?: throw IOException("Cannot open $uri")
        val text = stream.use { it.readBytes().decodeToString() }
        val file = json.decodeFromString(BackupFile.serializer(), text)
        val rows = file.items.mapNotNull { it.toEntity() }
        val added = repository.insertAll(rows)
        ImportResult(added = added, skipped = file.items.size - added)
    }

    private fun SavedTitle.toBackup() = BackupItem(
        tmdbId = tmdbId, type = type.name, name = name, year = year,
        posterUrl = posterUrl, note = note, watched = watched, addedAt = addedAt,
    )

    // Неизвестный тип (файл из будущей версии) — пропускаем строку, а не весь файл
    private fun BackupItem.toEntity(): SavedTitle? {
        val type = TitleType.entries.firstOrNull { it.name == type } ?: return null
        return SavedTitle(
            tmdbId = tmdbId, type = type, name = name, year = year, posterUrl = posterUrl,
            note = note, watched = watched, addedAt = addedAt.takeIf { it > 0 } ?: System.currentTimeMillis(),
        )
    }
}
