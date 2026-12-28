package com.example.data

import com.example.model.ConflictResolutionMode
import com.example.model.MemoryConflict
import com.example.model.MemoryEntry
import com.example.network.LlmNetworkClient
import com.example.viewmodel.ConflictChoice
import java.util.Locale
import java.util.UUID

/**
 * Network transport abstraction for PC memory synchronization so unit/Robolectric tests
 * can exercise the exact sync, conflict, preservation, and failure paths deterministically.
 */
interface PcMemorySyncClient {
  suspend fun pullAndMerge(
    pcHost: String,
    authToken: String,
    localEntries: List<MemoryEntry>,
  ): Result<List<MemoryEntry>>

  suspend fun commit(
    pcHost: String,
    authToken: String,
    mergedEntries: List<MemoryEntry>,
  ): Result<Unit>
}

class NetworkPcMemorySyncClient(
  private val networkClient: LlmNetworkClient = LlmNetworkClient(),
) : PcMemorySyncClient {
  override suspend fun pullAndMerge(
    pcHost: String,
    authToken: String,
    localEntries: List<MemoryEntry>,
  ): Result<List<MemoryEntry>> = networkClient.syncMemoryWithPc(pcHost, authToken, localEntries)

  override suspend fun commit(
    pcHost: String,
    authToken: String,
    mergedEntries: List<MemoryEntry>,
  ): Result<Unit> = networkClient.commitMemoryToPc(pcHost, authToken, mergedEntries)
}

data class MemorySyncSummary(
  val received: Int,
  val sent: Int,
  val conflicts: Int,
) {
  fun formatStatus(): String =
    "Синхронизировано: получено $received, отправлено $sent, конфликтов $conflicts"
}

data class PendingSyncContext(
  val receivedCount: Int,
  val totalConflicts: Int,
  val resolvedVerifiedEntries: List<MemoryEntry>,
  val localStagingSnapshot: List<MemoryEntry>,
  val remainingConflicts: List<MemoryConflict>,
)

sealed interface MemorySyncOutcome {
  data class Completed(
    val summary: MemorySyncSummary,
    val updatedEntries: List<MemoryEntry>,
  ) : MemorySyncOutcome

  data class NeedsResolution(
    val pending: PendingSyncContext,
  ) : MemorySyncOutcome

  data class Failed(
    val message: String,
  ) : MemorySyncOutcome
}

/**
 * Implements Stage 2, Part 5b memory synchronization rules from 11.6:
 * - Only verified, non-RAG entries are sent to PC.
 * - Local STAGING drafts and local RAG chunks are never sent and never deleted.
 * - On any network error (pull or commit), phone `memory.db` remains untouched.
 * - Supports `KEEP_PHONE`, `TAKE_PC`, and `KEEP_BOTH` conflict choices.
 */
class MemorySyncEngine(
  private val dbHelper: MemoryDatabaseHelper,
  private val syncClient: PcMemorySyncClient,
) {

  suspend fun performSync(
    pcHost: String,
    authToken: String,
    conflictMode: ConflictResolutionMode,
  ): MemorySyncOutcome {
    val localVerified = dbHelper.getEntriesForPcSync()
      .filter { isSyncEligible(it) }
    val localStaging = dbHelper.getAllEntries().filter {
      !ReadmeRagIndexer.isRagSource(it.source) && it.isStaging
    }
    val localStagingIds = localStaging.map { it.id }.toSet()

    val pullResult = syncClient.pullAndMerge(
      pcHost = pcHost,
      authToken = authToken,
      localEntries = localVerified,
    )

    val remoteRaw = pullResult.getOrElse { err ->
      val detail = err.message?.takeIf { it.isNotBlank() } ?: err::class.java.simpleName
      return MemorySyncOutcome.Failed("Ошибка синхронизации: $detail")
    }

    // Ignore remote RAG entries, remote staging entries, and any id colliding with local STAGING.
    val remoteEligible = remoteRaw.filter { entry ->
      isSyncEligible(entry) && entry.id !in localStagingIds
    }

    val localById = localVerified.associateBy { it.id }
    val remoteById = remoteEligible.associateBy { it.id }
    val mergedVerified = mutableListOf<MemoryEntry>()
    val conflicts = mutableListOf<MemoryConflict>()

    val allIds = (localById.keys + remoteById.keys).distinct()
    for (id in allIds) {
      val local = localById[id]
      val remote = remoteById[id]
      when {
        local != null && remote == null -> mergedVerified.add(local)
        local == null && remote != null -> mergedVerified.add(remote)
        local != null && remote != null -> {
          val sameContent = normalizeFact(local.content) == normalizeFact(remote.content) &&
            local.title.trim() == remote.title.trim()
          if (sameContent) {
            mergedVerified.add(if (local.updatedAt >= remote.updatedAt) local else remote)
          } else if (conflictMode == ConflictResolutionMode.LAST_WRITE_WINS) {
            mergedVerified.add(if (local.updatedAt >= remote.updatedAt) local else remote)
          } else {
            mergedVerified.add(local)
            conflicts.add(
              MemoryConflict(
                id = id,
                localEntry = local,
                remoteEntry = remote,
              ),
            )
          }
        }
      }
    }

    val sortedVerified = mergedVerified
      .filter { isSyncEligible(it) }
      .sortedByDescending { it.updatedAt }

    if (conflicts.isNotEmpty()) {
      // Do not mutate phone DB yet so cancelling or failing later never corrupts local memory.
      return MemorySyncOutcome.NeedsResolution(
        pending = PendingSyncContext(
          receivedCount = remoteEligible.size,
          totalConflicts = conflicts.size,
          resolvedVerifiedEntries = sortedVerified,
          localStagingSnapshot = localStaging,
          remainingConflicts = conflicts,
        ),
      )
    }

    val commitResult = syncClient.commit(
      pcHost = pcHost,
      authToken = authToken,
      mergedEntries = sortedVerified,
    )
    if (commitResult.isFailure) {
      val detail = commitResult.exceptionOrNull()?.message?.takeIf { it.isNotBlank() }
        ?: "не удалось отправить изменения"
      return MemorySyncOutcome.Failed("Ошибка отправки на ПК: $detail")
    }

    // Apply local DB update atomically only after both pull and commit succeeded.
    val preservedLocal = (sortedVerified + localStaging).sortedByDescending { it.updatedAt }
    dbHelper.replaceUserEntries(preservedLocal)
    dbHelper.setMemoryDirty(false)

    return MemorySyncOutcome.Completed(
      summary = MemorySyncSummary(
        received = remoteEligible.size,
        sent = sortedVerified.size,
        conflicts = 0,
      ),
      updatedEntries = dbHelper.getAllEntries(),
    )
  }

  suspend fun resolveConflict(
    pending: PendingSyncContext,
    conflictId: String,
    choice: ConflictChoice,
    pcHost: String,
    authToken: String,
    nowMs: Long = System.currentTimeMillis(),
  ): MemorySyncOutcome {
    val conflict = pending.remainingConflicts.firstOrNull { it.id == conflictId }
      ?: return MemorySyncOutcome.NeedsResolution(pending)

    val updatedVerified = pending.resolvedVerifiedEntries
      .filterNot { it.id == conflictId }
      .toMutableList()

    when (choice) {
      ConflictChoice.KEEP_PHONE -> {
        updatedVerified.add(conflict.localEntry.copy(updatedAt = nowMs))
      }
      ConflictChoice.TAKE_PC -> {
        updatedVerified.add(conflict.remoteEntry.copy(updatedAt = nowMs))
      }
      ConflictChoice.KEEP_BOTH -> {
        updatedVerified.add(conflict.localEntry)
        val suffix = UUID.randomUUID().toString().take(4)
        updatedVerified.add(
          conflict.remoteEntry.copy(
            id = "${conflict.remoteEntry.id}_pc_$suffix",
            title = "${conflict.remoteEntry.title} (ПК)",
            updatedAt = nowMs,
          ),
        )
      }
    }

    val sortedVerified = updatedVerified
      .filter { isSyncEligible(it) }
      .sortedByDescending { it.updatedAt }
    val remaining = pending.remainingConflicts.filterNot { it.id == conflictId }

    if (remaining.isNotEmpty()) {
      return MemorySyncOutcome.NeedsResolution(
        pending = pending.copy(
          resolvedVerifiedEntries = sortedVerified,
          remainingConflicts = remaining,
        ),
      )
    }

    val commitResult = syncClient.commit(
      pcHost = pcHost,
      authToken = authToken,
      mergedEntries = sortedVerified,
    )
    if (commitResult.isFailure) {
      val detail = commitResult.exceptionOrNull()?.message?.takeIf { it.isNotBlank() }
        ?: "не удалось отправить изменения"
      return MemorySyncOutcome.Failed("Ошибка отправки на ПК: $detail")
    }

    // Re-read current local STAGING right before writing so drafts created while resolving stay intact.
    val currentStaging = dbHelper.getAllEntries().filter {
      !ReadmeRagIndexer.isRagSource(it.source) && it.isStaging
    }
    val preservedLocal = (sortedVerified + currentStaging).sortedByDescending { it.updatedAt }
    dbHelper.replaceUserEntries(preservedLocal)
    dbHelper.setMemoryDirty(false)

    return MemorySyncOutcome.Completed(
      summary = MemorySyncSummary(
        received = pending.receivedCount,
        sent = sortedVerified.size,
        conflicts = pending.totalConflicts,
      ),
      updatedEntries = dbHelper.getAllEntries(),
    )
  }

  companion object {
    fun isSyncEligible(entry: MemoryEntry): Boolean {
      return !ReadmeRagIndexer.isRagSource(entry.source) &&
        entry.status.equals(MemoryEntry.STATUS_VERIFIED, ignoreCase = true)
    }

    fun normalizeFact(text: String): String {
      return text.trim().lowercase(Locale.ROOT).replace(Regex("\\s+"), " ")
    }
  }
}
