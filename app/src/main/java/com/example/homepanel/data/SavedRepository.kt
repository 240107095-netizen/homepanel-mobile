package com.example.homepanel.data

import com.example.homepanel.data.local.SavedTitle
import com.example.homepanel.data.local.SavedTitleDao
import com.example.homepanel.data.model.SearchResult
import com.example.homepanel.data.model.Title
import com.example.homepanel.data.model.TitleType
import kotlinx.coroutines.flow.Flow

// Сохранённое «на потом»: хранится на телефоне в Room, сервер для этого не нужен
interface SavedRepository {
    fun observeSaved(): Flow<List<SavedTitle>>
    suspend fun save(result: SearchResult)
    suspend fun save(title: Title)            // из библиотеки: нужен tmdbId, без него не сохраняем
    suspend fun unsave(tmdbId: Int, type: TitleType): SavedTitle?   // вернёт удалённую строку — для «Отменить»
    suspend fun update(title: SavedTitle)
    suspend fun delete(title: SavedTitle)
    suspend fun all(): List<SavedTitle>
    suspend fun insertAll(titles: List<SavedTitle>): Int   // сколько реально добавилось
    suspend fun restore(title: SavedTitle)   // «Отменить» после удаления — та же строка с тем же id
}

class RoomSavedRepository(private val dao: SavedTitleDao) : SavedRepository {

    override fun observeSaved(): Flow<List<SavedTitle>> = dao.observeAll()

    override suspend fun save(result: SearchResult) {
        dao.insert(
            SavedTitle(
                tmdbId = result.tmdbId,
                type = result.type,
                name = result.name,
                year = result.year,
                posterUrl = result.posterUrl,
            ),
        )
    }

    override suspend fun save(title: Title) {
        val tmdbId = title.tmdbId ?: return
        dao.insert(
            SavedTitle(
                tmdbId = tmdbId,
                type = title.type,
                name = title.name,
                year = title.year.takeIf { it > 0 },
                posterUrl = title.posterUrl,
            ),
        )
    }

    override suspend fun unsave(tmdbId: Int, type: TitleType): SavedTitle? {
        val row = dao.findByTmdb(tmdbId, type) ?: return null
        dao.delete(row)
        return row
    }

    override suspend fun update(title: SavedTitle) = dao.update(title)

    override suspend fun delete(title: SavedTitle) = dao.delete(title)

    override suspend fun all(): List<SavedTitle> = dao.getAll()

    override suspend fun insertAll(titles: List<SavedTitle>): Int = dao.insertAll(titles).count { it != -1L }

    override suspend fun restore(title: SavedTitle) {
        dao.insert(title)
    }
}
