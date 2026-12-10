package com.layer.gradle.gitrepo

import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.provider.ListProperty
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.TaskAction
import org.gradle.work.DisableCachingByDefault
import java.io.File

@DisableCachingByDefault(because = "Pushes to a remote git repository")
abstract class PublishAndPushTask : DefaultTask() {
    @get:Internal
    internal abstract val publications: ListProperty<GitPublication>

    @TaskAction
    fun push() {
        publications.get().groupBy({ it.localRepo }, { it.module }).forEach { (localRepo, modules) -> push(localRepo, modules) }
    }

    private fun push(localRepo: LocalRepo, modules: List<PublishedModule>) {
        val repoDir = localRepo.repoDir
        val paths = modules.flatMap { it.paths(repoDir) }.distinct()
        val message = "published artifacts for " + modules.joinToString(", ") { "${it.groupId}:${it.artifactId} ${it.version}" }
        val pushed = try {
            GrgitPublisher.commitAndPush(repoDir, localRepo.branch, paths, message, MAX_PUSH_ATTEMPTS)
        } catch (e: Exception) {
            GitRepoPlugin.localReposCache.remove(localRepo)
            throw GradleException(
                "Could not push the published artifacts to ${localRepo.gitUrl} (${localRepo.branch}): ${e.message}. " +
                    "Run the task again. The next build resets $repoDir to origin/${localRepo.branch}.",
                e,
            )
        }
        if (pushed) {
            logger.lifecycle("Pushed $message to ${localRepo.gitUrl} (${localRepo.branch})")
        } else {
            logger.lifecycle("No changes to push to ${localRepo.gitUrl} (${localRepo.branch})")
        }
    }

    private companion object {
        const val MAX_PUSH_ATTEMPTS = 3
    }
}

internal data class GitPublication(
    val localRepo: LocalRepo,
    val module: PublishedModule,
)

internal data class PublishedModule(
    val repositoryDir: File,
    val groupId: String,
    val artifactId: String,
    val version: String,
) {
    fun paths(repoDir: File): List<String> {
        val moduleDir = File(repositoryDir, "${groupId.replace('.', '/')}/$artifactId")
        val metadataFiles = moduleDir.listFiles { file -> file.name.startsWith("maven-metadata.xml") }.orEmpty()
        return (metadataFiles.toList() + File(moduleDir, version)).map { it.relativeTo(repoDir).invariantSeparatorsPath }
    }
}
