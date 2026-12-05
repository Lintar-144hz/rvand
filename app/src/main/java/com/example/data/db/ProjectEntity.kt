package com.example.data.db

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "projects")
data class ProjectEntity(
    @PrimaryKey val projectId: String,
    val displayName: String,
    val packageName: String,
    val versionName: String,
    val versionCode: Long,
    val minSdk: Int?,
    val targetSdk: Int?,
    val localApkPath: String,
    val fileSizeBytes: Long,
    val sha256: String,
    val dexCount: Int,
    val classCount: Int,
    val methodCount: Int,
    val nativeLibCount: Int,
    val signatureSchemes: String,
    val importedAtEpochMs: Long,
    val lastOpenedEpochMs: Long
)
