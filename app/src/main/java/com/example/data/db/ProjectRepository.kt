package com.example.data.db

import kotlinx.coroutines.flow.Flow
import java.io.File

class ProjectRepository(
    private val projectDao: ProjectDao,
    private val projectsRootDir: File
) {
    val allProjects: Flow<List<ProjectEntity>> = projectDao.observeAllProjects()

    suspend fun getById(projectId: String): ProjectEntity? = projectDao.getProjectById(projectId)

    suspend fun saveProject(entity: ProjectEntity) = projectDao.upsertProject(entity)

    suspend fun markOpened(projectId: String) {
        projectDao.touchLastOpened(projectId, System.currentTimeMillis())
    }

    suspend fun deleteProject(projectId: String) {
        projectDao.deleteProjectById(projectId)
        val dir = File(projectsRootDir, projectId)
        if (dir.exists() && dir.canonicalPath.startsWith(projectsRootDir.canonicalPath)) {
            dir.deleteRecursively()
        }
    }

    suspend fun clearAllProjectsAndCaches() {
        projectDao.deleteAllProjects()
        if (projectsRootDir.exists()) {
            projectsRootDir.listFiles()?.forEach { it.deleteRecursively() }
        }
    }

    fun calculateCacheSizeBytes(): Long {
        if (!projectsRootDir.exists()) return 0L
        return projectsRootDir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
    }
}
