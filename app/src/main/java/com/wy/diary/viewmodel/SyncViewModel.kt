package com.wy.diary.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.wy.diary.sync.*
import com.wy.diary.data.model.LoginUiState
import com.wy.diary.data.repository.AppRepositoryLocalImpl
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import retrofit2.HttpException
import javax.inject.Inject

data class ReviewState(val busy: Boolean = false,val comparison: Comparison? = null,val message: String? = null)

@HiltViewModel
class SyncViewModel @Inject constructor(private val center: SyncCenter, private val backups: LocalSnapshots,
    private val importer: ArchiveImport, private val app: AppRepositoryLocalImpl, private val transfer: ServerTransfer) : ViewModel() {
    val pairing = MutableStateFlow(LoginUiState())
    val paired = MutableStateFlow(false)
    val serverMismatch = MutableStateFlow(false)

    internal val binding = MutableStateFlow<com.wy.diary.data.repository.ServerBinding?>(null)
    val merging = MutableStateFlow<MergePreview?>(null)
    val transferBusy = MutableStateFlow(false)
    val transferMessage = MutableStateFlow("")

    private suspend fun reloadServer() {
        binding.value = app.binding()
        serverMismatch.value = app.serverMismatch()
        paired.value = app.getToken().isNotEmpty()
    }

    fun refreshConnection() {
        viewModelScope.launch {
            try { reloadServer() }
            catch (e: CancellationException) { throw e }
            catch (_: Exception) { pairing.value = LoginUiState(error = "无法读取本机授权") }
        }
    }

    fun pair(code: String,address: String) {
        if (pairing.value.isLoading || transferBusy.value) return
        viewModelScope.launch {
            pairing.value = LoginUiState(isLoading = true)
            transferMessage.value = ""
            merging.value = null
            try {
                transfer.pair(code,address)
                reloadServer()
                pairing.value = LoginUiState(isLoginSuccess = true)
                if (!center.paused(owner.value)) center.refresh()
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { pairing.value = LoginUiState(error = pairingError(e)) }
        }
    }

    private fun serverAction(block: suspend () -> String) {
        if (transferBusy.value || pairing.value.isLoading) return
        transferBusy.value = true
        transferMessage.value = ""
        viewModelScope.launch {
            try { transferMessage.value = block() }
            catch (e: CancellationException) { throw e }
            catch (e: Exception) {
                merging.value = null
                transferMessage.value = when {
                    e is HttpException && e.code() == 401 -> "设备授权已失效，请重新配对"
                    e is IllegalStateException && e.message?.firstOrNull()?.let { it in '一'..'龥' } == true -> e.message.orEmpty()
                    else -> "未能完成操作，请检查网络、原图和可用空间后重试"
                }
            } finally {
                transferBusy.value = false
                refreshConnection()
            }
        }
    }

    fun disconnect() = serverAction {
        merging.value = null
        pairing.value = LoginUiState()
        if (transfer.disconnect()) "本机已解绑，旧服务器上的设备授权已撤销。可连接新的服务器。"
        else "本机已解绑。未能确认旧授权已撤销，请在原服务器用 device.py 核对并撤销。"
    }

    fun previewMerge() = serverAction {
        merging.value = transfer.preview()
        ""
    }

    fun confirmMerge(plan: MergePreview) = serverAction {
        transfer.confirm(plan)
        merging.value = null
        "已启用同步。内容不同的记录请在「需要处理」中比较。"
    }

    val preview = MutableStateFlow<ImportPreview?>(null)
    val importing = MutableStateFlow(false)
    val importError = MutableStateFlow<String?>(null)
    val imported = MutableStateFlow(false)

    fun cancelImport() {
        importError.value = null
        val prior = preview.value ?: return
        preview.value = null
        viewModelScope.launch(Dispatchers.IO) { prior.discard() }
    }

    fun chooseArchive(uri: android.net.Uri) = transfer {
        preview.value = importer.preview(uri)
    }

    fun confirmArchive(replace: Boolean) = transfer {
        val selected = checkNotNull(preview.value)
        importer.apply(selected,replace)
        imported.value = true
        cancelImport()
    }

    private fun transfer(action: suspend () -> Unit) {
        if (importing.value || backupBusy.value) return
        importing.value = true
        viewModelScope.launch {
            try { action() }
            catch (e: CancellationException) { throw e }
            catch (e: Exception) {
                cancelImport()
                importError.value = when {
                    e is java.util.zip.ZipException -> "无法读取 ZIP，请检查文件是否完整或已加密"
                    e is java.io.IOException -> "无法读写备份，请检查文件权限和可用空间"
                    e.message?.firstOrNull()?.let { it in '一'..'龥' } == true -> e.message
                    else -> "备份内容损坏或格式不兼容，请重新选择本机导出的 ZIP"
                }
            } finally { importing.value = false }
        }
    }

    override fun onCleared() {
        preview.value?.discard()
        super.onCleared()
    }

    val autoBackupFailure = backups.failedOwner
    val damaged = backups.damaged
    val owner = backups.accounts.stateIn(viewModelScope,SharingStarted.Eagerly,"")
    @OptIn(ExperimentalCoroutinesApi::class)
    val localCounts = owner.flatMapLatest { account ->
        if (account.isEmpty() || damaged.value) flowOf(null) else center.localCounts(account)
    }.catch { emit(null) }.stateIn(viewModelScope,SharingStarted.WhileSubscribed(0,0),null)

    val snapshotList = combine(owner,backups.changes) { account,_ ->
        if (account.isEmpty()) emptyList() else backups.list(account)
    }.stateIn(viewModelScope,SharingStarted.WhileSubscribed(0,0),emptyList())
    val backupBusy = MutableStateFlow(false)
    val backupMessage = MutableStateFlow("")
    val restored = MutableStateFlow(false)

    private fun local(action: suspend (String) -> String) {
        if (backupBusy.value || owner.value.isEmpty()) return
        val account = owner.value
        backupBusy.value = true
        backupMessage.value = ""
        viewModelScope.launch {
            try {
                val message = action(account)
                if (owner.value == account) backupMessage.value = message
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) {
                backupMessage.value = if (e is IllegalStateException && e.message?.firstOrNull()?.let { it in '一'..'龥' } == true)
                    e.message.orEmpty() else "操作未完成，请检查可用空间、备份文件及权限"
            } finally { backupBusy.value = false }
        }
    }

    fun saveSnapshot() = local {
        val result = checkNotNull(backups.save(it))
        if (result.missing == 0) "本机备份已校验" else "已备份文字，缺少 ${result.missing} 张原图"
    }

    fun restoreSnapshot(info: LocalSnapshot?) = local {
        backups.restore(it,info)
        restored.value = true
        "本机数据已恢复"
    }

    fun exportSnapshot(info: LocalSnapshot,uri: android.net.Uri) = local {
        backups.export(info,uri)
        "快照已导出，请妥善保管"
    }

    val panel = center.panel.catch { emit(null) }.stateIn(viewModelScope,SharingStarted.WhileSubscribed(0,0),null)
    val wifi = center.wifi
    val review = MutableStateFlow(ReviewState())
    private var work: Job? = null

    fun network(value: Boolean) = center.wifiOnly(value)
    @OptIn(ExperimentalCoroutinesApi::class)
    val drafts = owner.flatMapLatest { account ->
        if (account.isEmpty() || damaged.value) flowOf(emptyList()) else backups.extraDrafts(account)
    }.catch { emit(emptyList()) }.stateIn(viewModelScope,SharingStarted.WhileSubscribed(0,0),emptyList())

    fun paused(account: String) = center.paused(account)
    fun retry() = center.refresh()
    fun clear() {
        work?.cancel()
        review.value = ReviewState()
    }

    private fun run(owner: String,block: suspend () -> ReviewState) {
        if (review.value.busy) return
        review.value = ReviewState(busy = true)
        work = viewModelScope.launch {
            val result = try { block() }
            catch (e: CancellationException) { throw e }
            catch (e: Exception) {
                ReviewState(message = when {
                    e is HttpException && e.code() == 404 -> "未找到对应版本，请检查是否重复添加或服务端尚未升级"
                    e is HttpException && e.code() in listOf(401,403) -> "登录失效，请重新登录"
                    e is java.io.IOException -> "无法连接服务器，请检查网络和同步设置"
                    e is IllegalStateException && !e.message.isNullOrEmpty() && e.message!!.first() in '一'..'龥' -> e.message
                    else -> "处理失败，请检查存储空间并重新比较"
                })
            }
            review.value = if (panel.value?.owner == owner) result else ReviewState()
        }
    }

    fun compare(owner: String,issue: SyncIssue) = run(owner) {
        ReviewState(comparison = center.compare(owner,issue))
    }

    fun resolve(view: Comparison,choice: Decision) = run(view.owner) {
        center.resolve(view,choice)
        ReviewState(message = when (choice) {
            Decision.LOCAL -> "本机版本已加入同步队列"
            Decision.COPY -> "已另存副本，等待同步"
            Decision.REMOTE -> "已采用服务器版本"
        })
    }
}
