package com.wy.diary.data.repository

import android.net.Uri
import com.wy.diary.data.model.*
import com.wy.diary.sync.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import java.util.UUID
import javax.inject.Inject

interface DiaryRepository {
    val accounts: Flow<String>
    val scope: CoroutineScope
    fun blank(): DiaryRecord
    suspend fun owner(): String
    suspend fun open(owner: String,slot: String): DiaryRecord
    suspend fun draft(owner: String,slot: String,record: DiaryRecord)
    suspend fun save(owner: String,slot: String,record: DiaryRecord)
    suspend fun delete(owner: String,id: String)
    fun photo(owner: String,name: String): Uri
    suspend fun importPhoto(owner: String,id: String,year: String,uri: Uri): Uri
    fun history(account: String,limit: StateFlow<Int>): Flow<DiaryHistoryUIState>
    fun detail(id: String): Flow<DiaryItem?>
    fun request()
    fun refreshIfIdle()
}

class DiaryRepositoryImpl @Inject constructor(
    private val store: JournalStore,private val sync: JournalSync
) : DiaryRepository {
    override val accounts get() = store.accounts
    override val scope get() = store.scope
    override fun request() = sync.request()
    override fun refreshIfIdle() = sync.refreshIfIdle()
    override suspend fun owner() = store.owner()
    override fun photo(owner: String,name: String): Uri = Uri.fromFile(store.media.file(owner,name))
    override suspend fun importPhoto(owner: String,id: String,year: String,uri: Uri) =
        store.media.importPhoto(owner,id,year,uri)

    override fun blank(): DiaryRecord {
        val date = getCurrentDateInfo()
        return DiaryRecord(UUID.randomUUID().toString(),date.logTime,date.logWeek,date.logLunar,"",emptyList(),
            date.createTime,"未选择地址")
    }

    override suspend fun open(owner: String,slot: String) = withContext(Dispatchers.IO) {
        store.verify(owner)
        val draft = store.dao.draft(owner,slot)
        when {
            draft != null -> store.parse(draft.body)
            slot.isNotEmpty() -> store.parse(checkNotNull(store.dao.find(owner,slot)).body)
            else -> blank()
        }
    }

    override suspend fun draft(owner: String,slot: String,record: DiaryRecord) {
        store.verify(owner)
        if (slot.isEmpty() && record.editorContent.isNullOrEmpty() && record.imageUrls.isNullOrEmpty()
            && record.address == "未选择地址") store.dao.discard(owner,slot)
        else store.dao.put(JournalDraft(owner,slot,store.gson.toJson(record)))
    }

    override suspend fun save(owner: String,slot: String,record: DiaryRecord) {
        store.save(owner,slot,record)
        sync.request()
    }
    override suspend fun delete(owner: String,id: String) = sync.delete(owner,id)

    @OptIn(ExperimentalCoroutinesApi::class)
    override fun detail(id: String) = accounts.flatMapLatest { account ->
        store.dao.watch(account,id).map { it?.let(store::item) }
    }.flowOn(Dispatchers.IO)

    @OptIn(ExperimentalCoroutinesApi::class)
    override fun history(account: String,limit: StateFlow<Int>): Flow<DiaryHistoryUIState> {
        val dao = store.dao
        // 仅在本次订阅内复用已解析的稳定行。缺图、草稿和待上传内容仍以数据库为准。
        val list = flow {
            var previous = emptyMap<String,Pair<Long,DiaryItem>>()
            var epoch: String? = null
            val rows = limit.flatMapLatest { size -> dao.observe(account,size) }
            combine(rows,dao.edits(account).distinctUntilChanged()) { entries, drafts ->
                val current = dao.cursor(account)?.epoch
                if (current != epoch) {
                    previous = emptyMap()
                    epoch = current
                }
                val edits = drafts.toHashSet()
                val next = HashMap<String,Pair<Long,DiaryItem>>(entries.size)
                val items = entries.map { row ->
                    val cached = previous[row.id]?.takeIf {
                        row.operation == null && row.problem == null && it.first == row.version
                    }
                    val item = cached?.second ?: store.item(row)
                    if (item.syncLabel == null) next[row.id] = cached ?: (row.version to item)
                    if (row.id in edits) item.copy(pendingSync = true, canDiscardLocal = false, syncLabel = "有本地草稿") else item
                }
                previous = next
                items
            }.collect { emit(it) }
        }
        return combine(list,dao.count(account),dao.waiting(account),sync.status,sync.enabledOwner) { rows,total,waiting,current,active ->
            val local = active != account
            val status = current.takeIf { it.owner == account }
            DiaryHistoryUIState(diaryItems = if (!local) rows else rows.map {
                if (it.syncLabel == "等待同步") it.copy(syncLabel = null) else it
            },totalCount = total,
                hasMoreData = total > rows.size,
                syncMessage = if (local) "" else listOfNotNull(
                    if (waiting > 0) "$waiting 篇待同步" else null,
                    status?.text?.takeIf { it.isNotEmpty() }
                ).joinToString(" · "))
        }.flowOn(Dispatchers.IO)
    }
}
