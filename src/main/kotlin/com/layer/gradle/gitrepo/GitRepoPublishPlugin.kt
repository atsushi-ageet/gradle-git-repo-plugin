package com.layer.gradle.gitrepo

import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.api.artifacts.repositories.MavenArtifactRepository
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
            project.tasks.register("publishAndPush", PublishAndPushTask::class.java) { task ->
                task.group = "publishing"
                task.description = "Publishes all publications to git repositories, then commits and pushes them."
                task.dependsOn(gitPublishTasks)
                task.publications.set(project.provider {
                    gitPublishTasks.map { publishTask ->
                        val publication = publishTask.publication
                        GitPublication(
                            gitRepositories.getValue(publishTask.repository),
                            PublishedModule(File(publishTask.repository.url), publication.groupId, publication.artifactId, publication.version),
                        )
                    }
                })
                task.onlyIf("Gradle is not offline") { !isOffline }
                task.notCompatibleWithConfigurationCache("The configuration phase must fetch and reset the git repository clones")
            }

            val publishingRepos = project.extensions.getByType(PublishingExtension::class.java).repositories
            val publishingGitRepoExt = GitRepoExtension(
                ProjectGitRepoContext(project),
                publishingRepos,
                createLocalBranch = true,
            ) { repository, localRepo -> gitRepositories[repository] = localRepo }
            (publishingRepos as? ExtensionAware)?.extensions?.add("gitRepo", publishingGitRepoExt)
            GroovyDslSupport.injectRepositoryMethods(publishingRepos, publishingGitRepoExt)
        }
    }
}
