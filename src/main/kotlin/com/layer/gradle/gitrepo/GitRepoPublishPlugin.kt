package com.layer.gradle.gitrepo

import org.eclipse.jgit.api.Git
import org.eclipse.jgit.revwalk.RevWalk
import org.eclipse.jgit.treewalk.TreeWalk
import org.gradle.api.Action
import org.gradle.api.GradleException
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.api.artifacts.repositories.MavenArtifactRepository
import org.gradle.api.execution.TaskExecutionGraph
import org.gradle.api.plugins.ExtensionAware
import org.gradle.api.publish.PublishingExtension
import org.gradle.api.publish.maven.tasks.PublishToMavenRepository
import java.io.File

class GitRepoPublishPlugin : Plugin<Project> {

    override fun apply(project: Project) {
        project.plugins.apply(GitRepoPlugin::class.java)

        project.pluginManager.withPlugin("maven-publish") {
            val gitRepositories = mutableMapOf<MavenArtifactRepository, LocalRepo>()
            val isOffline = project.gradle.startParameter.isOffline
            val gitPublishTasks = project.tasks.withType(PublishToMavenRepository::class.java)
                .matching { gitRepositories.containsKey(it.repository) }
            fun gitPublication(publishTask: PublishToMavenRepository): GitPublication {
                val publication = publishTask.publication
                return GitPublication(
                    gitRepositories.getValue(publishTask.repository),
                    PublishedModule(File(publishTask.repository.url), publication.groupId, publication.artifactId, publication.version),
                )
            }
            project.tasks.register("publishAndPush", PublishAndPushTask::class.java) { task ->
                task.group = "publishing"
                task.description = "Publishes all publications to git repositories, then commits and pushes them."
                task.dependsOn(gitPublishTasks)
                task.publications.set(project.provider { gitPublishTasks.map(::gitPublication) })
                task.onlyIf("Gradle is not offline") { !isOffline }
                task.notCompatibleWithConfigurationCache(NOT_CONFIGURATION_CACHE_COMPATIBLE)
            }
            project.gradle.taskGraph.whenReady(Action { graph ->
                val publishTasks = graph.gitPublishTasks(gitRepositories)
                publishTasks.forEach { it.notCompatibleWithConfigurationCache(NOT_CONFIGURATION_CACHE_COMPATIBLE) }
                if (isOffline) return@Action
                val publications = publishTasks.map(::gitPublication)
                publications.map { it.localRepo }.distinct().forEach(::resetToRemoteBranch)
                rejectReleasedVersions(publications)
            })

            val publishingRepos = project.extensions.getByType(PublishingExtension::class.java).repositories
            val publishingGitRepoExt = GitRepoExtension(
                ProjectGitRepoContext(project),
                publishingRepos,
                prepareOnConfiguration = false,
            ) { repository, localRepo -> gitRepositories[repository] = localRepo }
            (publishingRepos as? ExtensionAware)?.extensions?.add("gitRepo", publishingGitRepoExt)
            GroovyDslSupport.injectRepositoryMethods(publishingRepos, publishingGitRepoExt)
        }
    }

    private fun TaskExecutionGraph.gitPublishTasks(gitRepositories: Map<MavenArtifactRepository, LocalRepo>) =
        allTasks.filterIsInstance<PublishToMavenRepository>().filter { it.enabled && gitRepositories.containsKey(it.repository) }

    private fun resetToRemoteBranch(localRepo: LocalRepo) {
        GrgitHelper.ensureLocalRepo(localRepo.directory, localRepo.name, localRepo.gitUrl, localRepo.branch, true)
    }

    // Maven's file repository overwrites an existing version, so the plugin refuses to replace a release.
    private fun rejectReleasedVersions(publications: List<GitPublication>) {
        val released = publications.filter { (localRepo, module) ->
            module.isRelease && localRepo.remoteBranchContains(module.versionDir)
        }
        if (released.isEmpty()) return
        val lines = released.joinToString("\n") { (localRepo, module) ->
            "  ${module.groupId}:${module.artifactId}:${module.version} in ${localRepo.gitUrl} (${localRepo.branch})"
        }
        throw GradleException(
            "Cannot publish versions that are already released:\n$lines\n" +
                "A released version is never replaced. Change the version of the publication and publish again.",
        )
    }

    private fun LocalRepo.remoteBranchContains(file: File): Boolean = Git.open(repoDir).use { git ->
        val repository = git.repository
        val commit = checkNotNull(repository.resolve("refs/remotes/origin/$branch")) { "Remote branch origin/$branch not found" }
        RevWalk(repository).use { walk ->
            TreeWalk.forPath(repository, file.relativeTo(repoDir).invariantSeparatorsPath, walk.parseCommit(commit).tree)
                ?.use { true } ?: false
        }
    }

    private companion object {
        const val NOT_CONFIGURATION_CACHE_COMPATIBLE = "The git repository clones must be fetched and reset before publishing"
    }
}
