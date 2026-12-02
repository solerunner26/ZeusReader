package com.solerunner26.zeusreader.sync

import android.util.Base64
import com.solerunner26.zeusreader.data.local.PassageDao
import com.solerunner26.zeusreader.data.local.PassageEntity
import com.solerunner26.zeusreader.data.local.PassageFolderEntity
import com.solerunner26.zeusreader.data.local.PassageTagEntity
import kotlinx.coroutines.flow.first
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.security.MessageDigest
import javax.inject.Inject
import javax.inject.Singleton

@Serializable
data class BackupManifest(
    val mode: String,
    // Room schema is v9 (ZeusReaderDatabase.version); keep the manifest honest.
    val schemaVersion: Int = 9,
    val passageFolderCount: Int,
    val passageCount: Int,
    val passageTagCount: Int,
    val sha256: String
)

@Serializable
data class PassageBackupBundle(
    val folders: List<PassageFolderDto>,
    val passages: List<PassageDto>,
    val tags: List<PassageTagDto>
)

@Serializable
data class PassageFolderDto(
    val id: String,
    val name: String,
    val sortOrder: Int,
    val createdAt: Long,
    val updatedAt: Long,
    val deletedAt: Long? = null
)

@Serializable
data class PassageDto(
    val id: String,
    val bookId: String,
    val editionId: String? = null,
    val folderId: String? = null,
    val text: String,
    val originalText: String,
    val locatorJson: String,
    val pageLabel: String? = null,
    val chapterTitle: String? = null,
    val language: String,
    val note: String? = null,
    val createdAt: Long,
    val updatedAt: Long,
    val deletedAt: Long? = null,
    val shareCount: Int = 0
)

@Serializable
data class PassageTagDto(
    val passageId: String,
    val tag: String
)

@Singleton
class SyncAndBackupRepository @Inject constructor(
    private val passageDao: PassageDao,
    private val serverClient: PrivateServerClient,
    // Optional so plain unit tests can construct the repository without Android;
    // Hilt always provides it in the app. Without it, sync still works but
    // versions/cursor are not persisted between runs.
    private val syncState: SyncStateStore? = null
) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    suspend fun buildPassageSyncRecords(baseUrl: String = ""): List<SyncRecordDto> {
        val folders = passageDao.observeAllFoldersIncludingDeleted().first()
        val passages = passageDao.observeAllPassagesIncludingDeleted().first()
        val tags = passageDao.observeAllTags().first()
        val passageUpdatedAt = passages.associate { it.id to it.updatedAt }

        fun baseVersion(type: String, id: String): Int =
            if (baseUrl.isBlank()) 0 else syncState?.versionFor(baseUrl, type, id) ?: 0

        val out = mutableListOf<SyncRecordDto>()
        folders.forEach { f ->
            out += SyncRecordDto(
                record_type = "PassageFolder",
                record_id = f.id,
                payload_json = json.encodeToString(
                    PassageFolderDto.serializer(),
                    PassageFolderDto(f.id, f.name, f.sortOrder, f.createdAt, f.updatedAt, f.deletedAt)
                ),
                base_version = baseVersion("PassageFolder", f.id),
                updated_at_ms = f.updatedAt,
                deleted_at_ms = f.deletedAt
            )
        }
        passages.forEach { p ->
            out += SyncRecordDto(
                record_type = "Passage",
                record_id = p.id,
                edition_id = p.editionId.orEmpty(),
                payload_json = json.encodeToString(
                    PassageDto.serializer(),
                    PassageDto(
                        p.id, p.bookId, p.editionId, p.folderId, p.text, p.originalText,
                        p.locatorJson, p.pageLabel, p.chapterTitle, p.language, p.note,
                        p.createdAt, p.updatedAt, p.deletedAt, p.shareCount
                    )
                ),
                base_version = baseVersion("Passage", p.id),
                updated_at_ms = p.updatedAt,
                deleted_at_ms = p.deletedAt
            )
        }
        tags.forEach { t ->
            val recordId = "${t.passageId}::${t.tag}"
            out += SyncRecordDto(
                record_type = "PassageTag",
                record_id = recordId,
                payload_json = json.encodeToString(PassageTagDto.serializer(), PassageTagDto(t.passageId, t.tag)),
                base_version = baseVersion("PassageTag", recordId),
                // Tags have no timestamp column; borrow the passage's updated_at
                // instead of "now", which made every tag win every sync.
                updated_at_ms = passageUpdatedAt[t.passageId] ?: 0L
            )
        }
        return out
    }

    /**
     * Two-way sync: uploads local records with their stored base_versions,
     * applies everything the server returns (including tombstones and other
     * devices' edits), persists the new versions/cursor, and returns how many
     * server records were applied. Conflicts reported by the server keep the
     * server copy locally (client copy stays unsynced for a later resolution UI).
     */
    suspend fun syncWithServer(baseUrl: String, token: String, sinceMs: Long = 0L): Result<Int> {
        val local = buildPassageSyncRecords(baseUrl)
        var since = if (sinceMs != 0L) sinceMs else syncState?.sinceMs(baseUrl) ?: 0L
        var applied = 0
        var firstPage = true
        while (true) {
            val request = SyncRequestDto(
                since_ms = since,
                records = if (firstPage) local else emptyList()
            )
            val response = serverClient.sync(baseUrl, token, request).getOrElse { return Result.failure(it) }
            firstPage = false
            for (record in response.records) {
                applyServerRecord(record)
                syncState?.setVersion(baseUrl, record.record_type, record.record_id, record.version)
                applied++
            }
            val next = response.next_since_ms ?: break
            if (next <= since) break
            since = next
        }
        syncState?.setSinceMs(baseUrl, since)
        return Result.success(applied)
    }

    /** Applies one server record locally; tombstones soft/hard-delete via the payload's deleted_at. */
    suspend fun applyServerRecord(record: SyncRecordDto) {
        runCatching {
            when (record.record_type) {
                "PassageFolder" -> {
                    val f = json.decodeFromString(PassageFolderDto.serializer(), record.payload_json)
                    passageDao.upsertFolder(
                        PassageFolderEntity(f.id, f.name, f.sortOrder, f.createdAt, f.updatedAt, f.deletedAt ?: record.deleted_at_ms)
                    )
                }
                "Passage" -> {
                    val p = json.decodeFromString(PassageDto.serializer(), record.payload_json)
                    passageDao.upsertPassage(
                        PassageEntity(
                            p.id, p.bookId, p.editionId, p.folderId, p.text, p.originalText,
                            p.locatorJson, p.pageLabel, p.chapterTitle, p.language, p.note,
                            p.createdAt, p.updatedAt, p.deletedAt ?: record.deleted_at_ms, p.shareCount
                        )
                    )
                }
                "PassageTag" -> {
                    val t = json.decodeFromString(PassageTagDto.serializer(), record.payload_json)
                    if (record.deleted_at_ms != null) {
                        passageDao.deleteTag(t.passageId, t.tag)
                    } else {
                        passageDao.insertTags(listOf(PassageTagEntity(t.passageId, t.tag)))
                    }
                }
            }
        }
    }

    suspend fun exportBackupBundle(mode: String = "data_only"): Pair<BackupManifest, ByteArray> {
        val folders = passageDao.observeActiveFolders().first()
            .map { PassageFolderDto(it.id, it.name, it.sortOrder, it.createdAt, it.updatedAt, it.deletedAt) }
        val passages = passageDao.observeActivePassages().first()
            .map {
                PassageDto(
                    it.id, it.bookId, it.editionId, it.folderId, it.text, it.originalText,
                    it.locatorJson, it.pageLabel, it.chapterTitle, it.language, it.note,
                    it.createdAt, it.updatedAt, it.deletedAt, it.shareCount
                )
            }
        val tags = passageDao.observeAllTags().first()
            .map { PassageTagDto(it.passageId, it.tag) }

        val bundleBytes = json.encodeToString(
            PassageBackupBundle.serializer(),
            PassageBackupBundle(folders, passages, tags)
        ).toByteArray(Charsets.UTF_8)

        val sha256 = MessageDigest.getInstance("SHA-256")
            .digest(bundleBytes)
            .joinToString("") { "%02x".format(it) }

        val manifest = BackupManifest(
            mode = mode,
            passageFolderCount = folders.size,
            passageCount = passages.size,
            passageTagCount = tags.size,
            sha256 = sha256
        )
        return manifest to bundleBytes
    }

    suspend fun restoreBackupBundle(manifest: BackupManifest, bundleBytes: ByteArray): Boolean {
        val actualSha = MessageDigest.getInstance("SHA-256")
            .digest(bundleBytes)
            .joinToString("") { "%02x".format(it) }
        if (!actualSha.equals(manifest.sha256, ignoreCase = true)) return false

        val bundle = json.decodeFromString(PassageBackupBundle.serializer(), bundleBytes.toString(Charsets.UTF_8))
        bundle.folders.forEach { f ->
            passageDao.upsertFolder(
                PassageFolderEntity(f.id, f.name, f.sortOrder, f.createdAt, f.updatedAt, f.deletedAt)
            )
        }
        bundle.passages.forEach { p ->
            passageDao.upsertPassage(
                PassageEntity(
                    p.id, p.bookId, p.editionId, p.folderId, p.text, p.originalText,
                    p.locatorJson, p.pageLabel, p.chapterTitle, p.language, p.note,
                    p.createdAt, p.updatedAt, p.deletedAt, p.shareCount
                )
            )
        }
        if (bundle.tags.isNotEmpty()) {
            passageDao.insertTags(bundle.tags.map { PassageTagEntity(it.passageId, it.tag) })
        }
        return true
    }

    suspend fun uploadBackupToServer(baseUrl: String, token: String, mode: String = "data_only"): Result<BackupSummaryDto> {
        val (manifest, bytes) = exportBackupBundle(mode)
        val req = BackupCreateDto(
            mode = mode,
            manifest_json = json.encodeToString(BackupManifest.serializer(), manifest),
            payload_b64 = Base64.encodeToString(bytes, Base64.NO_WRAP)
        )
        return serverClient.uploadBackup(baseUrl, token, req)
    }
}
